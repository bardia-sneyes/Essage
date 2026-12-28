package com.essage.app.money

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.app.bank.MoneyText
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.ShortMoney

/** Round steps up a chart's side, from zero past its largest value, all in one unit. */
internal class MoneyAxis(largest: Long) {
    /** In rials. */
    val step: Long = run {
        val rough = (largest / 10).coerceAtLeast(30_000) / STEPS.toDouble()
        var tens = 1L
        while (tens * 10 <= rough) tens *= 10
        10 * tens * listOf(1L, 2L, 5L, 10L).first { it * tens >= rough }
    }
    val top: Long = step * ((largest + step - 1) / step).coerceIn(1, STEPS + 1L)
    val ticks: List<Long> = (0..top / step).map { it * step }
    val unit: ShortMoney.Unit = ShortMoney.amount(top).unit

    /** "20M"; in Persian only "۲۰", as the legend says the unit. */
    fun label(context: Context, rials: Long): String {
        if (rials == 0L) return MoneyText.digits(context, "0")
        val scale = when (unit) {
            ShortMoney.Unit.One -> 1.0
            ShortMoney.Unit.Thousand -> 1e3
            ShortMoney.Unit.Million -> 1e6
            ShortMoney.Unit.Billion -> 1e9
        }
        val number = java.math.BigDecimal(rials / 10 / scale).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return MoneyText.digits(context, number) + context.getString(MoneyText.suffix(unit))
    }

    private companion object {
        const val STEPS = 3
    }
}

@Composable
private fun axisStyle(): TextStyle =
    EssageTheme.typography.caption.copy(fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.sp, color = EssageTheme.colors.contentMuted)

/** What stays behind the line that matters: last month, income. */
@Composable
internal fun quietInk(): Color = lerp(EssageTheme.colors.background, EssageTheme.colors.content, 0.34f)

/** The lines across, and what they stand for beside them. */
private fun DrawScope.grid(axis: MoneyAxis, plot: Rect, measurer: TextMeasurer, style: TextStyle, line: Color, context: Context) {
    for (tick in axis.ticks) {
        val y = plot.bottom - plot.height * tick / axis.top
        drawLine(line, Offset(plot.left, y), Offset(plot.right, y), 1.dp.toPx())
        val text = measurer.measure(axis.label(context, tick), style, maxLines = 1)
        drawText(text, topLeft = Offset(plot.right + 6.dp.toPx(), y - text.size.height / 2f))
    }
}

private fun DrawScope.plot(axis: MoneyAxis, measurer: TextMeasurer, style: TextStyle, context: Context): Rect {
    val side = axis.ticks.maxOf { measurer.measure(axis.label(context, it), style, maxLines = 1).size.width }
    val under = measurer.measure("0", style).size.height
    return Rect(3.dp.toPx(), 8.dp.toPx(), size.width - side - 6.dp.toPx(), size.height - under - 6.dp.toPx())
}

/**
 * Spending as it added up through a month ([spent], by the end of each day so far) over the month
 * before it ([before]). A finger moving along it reads any day ([onDay]; null once lifted). Time runs
 * left to right in Persian too, as on every chart of days.
 */
@Composable
internal fun PaceChart(
    spent: List<Long>,
    before: List<Long>?,
    /** Days across, whichever of the two months is longer. */
    days: Int,
    /** The day read now, from 0. */
    day: Int,
    onDay: (Int?) -> Unit,
    description: String,
    /** The date under a day's place. */
    dayLabel: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = EssageTheme.colors
    val measurer = rememberTextMeasurer()
    val style = axisStyle()
    val quiet = quietInk()
    val axis = remember(spent, before) { MoneyAxis(maxOf(spent.maxOrNull() ?: 0, before?.maxOrNull() ?: 0)) }
    val read by rememberUpdatedState(onDay)
    val last = spent.lastIndex
    Canvas(
        modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .semantics { contentDescription = description }
            .pointerInput(last, days) {
                val sideways = size.width - SIDE_GUESS.dp.toPx()
                fun at(x: Float) = (x / sideways * (days - 1)).let { Math.round(it) }.coerceIn(0, last.coerceAtLeast(0))
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Up and down still scrolls the page.
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    read(at(start.position.x))
                    horizontalDrag(start.id) {
                        it.consume()
                        read(at(it.position.x))
                    }
                    read(null)
                }
            },
    ) {
        val plot = plot(axis, measurer, style, context)
        grid(axis, plot, measurer, style, colors.lineSubtle, context)
        fun x(i: Int) = plot.left + plot.width * i / (days - 1).coerceAtLeast(1)
        fun y(rials: Long) = plot.bottom - plot.height * rials / axis.top
        for (i in listOf(0, 7, 14, 21, days - 1)) {
            val text = measurer.measure(dayLabel(i), style, maxLines = 1)
            drawText(text, topLeft = Offset((x(i) - text.size.width / 2f).coerceIn(0f, plot.right - text.size.width + 6.dp.toPx()), plot.bottom + 5.dp.toPx()))
        }
        fun line(values: List<Long>) = Path().apply {
            values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }
        }
        val round = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (before != null) drawPath(line(before), quiet, style = round)
        if (spent.isEmpty()) return@Canvas
        val main = line(spent)
        val area = Path().apply {
            addPath(main)
            lineTo(x(last), plot.bottom)
            lineTo(plot.left, plot.bottom)
            close()
        }
        drawPath(area, colors.content.copy(alpha = 0.07f))
        drawPath(main, colors.content, style = round)
        val here = day.coerceIn(0, last)
        drawLine(colors.contentMuted, Offset(x(here), plot.top), Offset(x(here), plot.bottom), 1.dp.toPx())
        val dot = Offset(x(here), y(spent[here]))
        drawCircle(colors.background, 7.dp.toPx(), dot)
        drawCircle(colors.content, 5.dp.toPx(), dot)
    }
}

/** One month of [MonthsChart]. */
internal class MonthBars(val spent: Long, val income: Long?, val label: String, val spoken: String)

/** Months side by side: what was spent, beside it what came in, across them the [usual] one. A tap opens a month. */
@Composable
internal fun MonthsChart(months: List<MonthBars>, usual: Long?, description: String, onMonth: (Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = EssageTheme.colors
    val measurer = rememberTextMeasurer()
    val style = axisStyle()
    val quiet = quietInk()
    val axis = remember(months, usual) { MoneyAxis(months.maxOfOrNull { maxOf(it.spent, it.income ?: 0) } ?: 0) }
    val open by rememberUpdatedState(onMonth)
    // Twelve names don't fit; every third one does, counted from the latest.
    val every = if (months.size > 7) 3 else 1
    Canvas(
        modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .semantics {
                contentDescription = description
                customActions = months.mapIndexed { i, month ->
                    CustomAccessibilityAction(month.spoken) {
                        open(i)
                        true
                    }
                }
            }
            .pointerInput(months.size) {
                detectTapGestures { at -> open((at.x / (size.width - SIDE_GUESS.dp.toPx()) * months.size).toInt().coerceIn(months.indices)) }
            },
    ) {
        if (months.isEmpty()) return@Canvas
        val plot = plot(axis, measurer, style, context)
        grid(axis, plot, measurer, style, colors.lineSubtle, context)
        val slot = plot.width / months.size
        val two = months.any { it.income != null }
        val gap = 2.dp.toPx()
        val bar = minOf(if (two) (slot * 0.62f - gap) / 2 else slot * 0.5f, 16.dp.toPx())
        fun bar(left: Float, rials: Long, color: Color) {
            if (rials <= 0) return
            val top = plot.bottom - (plot.height * rials / axis.top).coerceAtLeast(2.dp.toPx())
            val r = CornerRadius(minOf(4.dp.toPx(), bar / 2))
            drawPath(Path().apply { addRoundRect(RoundRect(Rect(Offset(left, top), Size(bar, plot.bottom - top)), topLeft = r, topRight = r)) }, color)
        }
        months.forEachIndexed { i, month ->
            val middle = plot.left + slot * (i + 0.5f)
            val left = middle - if (two) bar + gap / 2 else bar / 2
            bar(left, month.spent, colors.content)
            month.income?.let { bar(left + bar + gap, it, quiet) }
            if ((months.lastIndex - i) % every == 0) {
                val text = measurer.measure(month.label, style, maxLines = 1)
                drawText(text, topLeft = Offset((middle - text.size.width / 2f).coerceIn(0f, size.width - text.size.width), plot.bottom + 5.dp.toPx()))
            }
        }
        if (usual != null && usual <= axis.top) {
            val y = plot.bottom - plot.height * usual / axis.top
            drawLine(
                colors.contentMuted, Offset(plot.left, y), Offset(plot.right, y), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
        }
    }
}

/** What a chart's lines are, and at the end the unit of its numbers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChartLegend(series: List<Pair<LegendMark, String>>, unit: String, modifier: Modifier = Modifier) {
    val style = EssageTheme.typography.caption
    val muted = EssageTheme.colors.contentMuted
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s)) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
            series.forEach { (mark, name) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val ink = when (mark) {
                        LegendMark.Main -> EssageTheme.colors.content
                        LegendMark.Quiet -> quietInk()
                        LegendMark.Dashed -> muted
                    }
                    Canvas(Modifier.size(14.dp, 3.dp)) {
                        val dash = if (mark == LegendMark.Dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
                        drawLine(ink, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), if (dash == null) size.height else 1.5.dp.toPx(), pathEffect = dash)
                    }
                    Text(name, style = style, color = muted, maxLines = 1)
                }
            }
        }
        Text(unit, style = style, color = muted, maxLines = 1)
    }
}

internal enum class LegendMark { Main, Quiet, Dashed }

/** How much of a month's limit is used; red once it is past. */
@Composable
internal fun LimitMeter(used: Long, limit: Long, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val colors = EssageTheme.colors
    val part = if (limit <= 0) 1f else (used.toFloat() / limit).coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(height).background(colors.content.copy(alpha = 0.10f), CircleShape)) {
        Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(if (used > limit) colors.danger else colors.content, CircleShape))
    }
}

/** "Tomans" beside a chart; in Persian "میلیون تومان", as its numbers don't say it. */
internal fun axisUnit(context: Context, axis: MoneyAxis): String =
    listOf(MoneyText.scale(context, axis.unit), context.getString(com.essage.app.R.string.bank_unit)).filter { it.isNotEmpty() }.joinToString(" ")

private val ChartHeight = 156.dp

/** About the room the numbers beside a chart take; only for telling which day a finger is on. */
private const val SIDE_GUESS = 34
