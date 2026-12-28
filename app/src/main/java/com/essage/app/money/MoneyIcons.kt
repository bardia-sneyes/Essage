package com.essage.app.money

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyGroup

/**
 * The pictures of categories and of rows about money, as strokes on the same 24-unit grid as
 * [com.essage.core.designsystem.component.Glyph]. A category stores the entry's name: never rename one.
 */
enum class MoneyIcon(internal val path: String, val label: Int = 0, internal val stroke: Float = 1.8f) {
    Cart("M3 4h2l2.5 11h10L20 7H6.5M9 19.5h.01M16 19.5h.01", R.string.money_icon_cart),
    Food("M7 3v8M4.5 3v5a2.5 2.5 0 0 0 5 0V3M7 11v10M17 3c-2 1-3 4-3 8h3zM17 3v18", R.string.money_icon_food),
    Cup("M5 8h11v7a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4zM16 10h2a2 2 0 0 1 0 5h-2M8 3v2M12 3v2", R.string.money_icon_cup),
    Bag("M5 8h14l1 12H4zM9 8a3 3 0 0 1 6 0", R.string.money_icon_bag),
    Shirt("M8 4L3 7l2 4 2-1v10h10V10l2 1 2-4-5-3a4 4 0 0 1-8 0z", R.string.money_icon_shirt),
    Car("M4 16v-4l2-5h12l2 5v4zM4 12h16M7 16v2M17 16v2", R.string.money_icon_car),
    Plane("M12 3v18M12 8L3 14v2l9-3 9 3v-2zM9 21h6", R.string.money_icon_plane),
    Home("M4 11l8-7 8 7v9h-5v-6H9v6H4z", R.string.money_icon_home),
    Bill("M6 3h12v18l-3-2-3 2-3-2-3 2zM9 8h6M9 12h6", R.string.money_icon_bill),
    Phone("M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM11 18h2", R.string.money_icon_phone),
    Heart("M12 20S4 15 4 9a4 4 0 0 1 8-1.5A4 4 0 0 1 20 9c0 6-8 11-8 11z", R.string.money_icon_heart),
    Sport("M3 10v4M6 7v10M18 7v10M21 10v4M6 12h12", R.string.money_icon_sport),
    Star("M12 4l2.4 5 5.6.8-4 3.9 1 5.5-5-2.7-5 2.7 1-5.5-4-3.9 5.6-.8z", R.string.money_icon_star),
    Gift("M4 11h16v9H4zM3 7h18v4H3zM12 7v13M12 7C9 7 7 6 7 4.5S10 2.5 12 7M12 7c3 0 5-1 5-2.5S14 2.5 12 7", R.string.money_icon_gift),
    Book("M12 6c-2-1.5-5-2-8-1.5v14c3-.5 6 0 8 1.5 2-1.5 5-2 8-1.5v-14c-3-.5-6 0-8 1.5zM12 6v14", R.string.money_icon_book),
    Child("M12 13a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 5V3M7 21c0-3 2-5 5-5s5 2 5 5M10.5 9h.01M13.5 9h.01", R.string.money_icon_child),
    Paw("M12 12c-3 0-5 3-5 5s2 3 5 3 5-1 5-3-2-5-5-5zM7 10h.01M10 6h.01M14 6h.01M17 10h.01", R.string.money_icon_paw, 2.4f),
    Tool("M14 7a4 4 0 0 1 5-4l-2.5 2.5.5 2 2 .5L21.5 5.5a4 4 0 0 1-5.5 5L8 19a2 2 0 0 1-3-3l8.5-8z", R.string.money_icon_tool),
    Person("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM5 20c0-4 3-6 7-6s7 2 7 6", R.string.money_icon_person),
    Work("M4 8h16v11H4zM9 8V5h6v3M4 13h16", R.string.money_icon_work),
    Shop("M4 10v10h16V10M3 10l2-6h14l2 6zM9 20v-6h6v6", R.string.money_icon_shop),
    Bank("M3 9l9-5 9 5zM5 9v8M10 9v8M14 9v8M19 9v8M3 20h18", R.string.money_icon_bank),
    Percent("M18 6L6 18M7.5 10a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5zM16.5 19a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z", R.string.money_icon_percent),
    Coins("M9 11c3.3 0 6-1.3 6-3S12.3 5 9 5 3 6.3 3 8s2.7 3 6 3zM3 8v8c0 1.7 2.7 3 6 3M15 14c3.3 0 6-1.3 6-3M15 8c3.3 0 6 1.3 6 3v5c0 1.7-2.7 3-6 3s-6-1.3-6-3v-5", R.string.money_icon_coins),

    // Not offered for categories.
    Small("M12 12h.01M7 16h.01M17 16h.01M12 7h.01", stroke = 3f),
    Swap("M5 9h13l-3.5-3.5M19 15H6l3.5 3.5"),
    Back("M9 5L4 10l5 5M4 10h10a5 5 0 0 1 0 10h-3"),
    Down("M12 4v11M7 11l5 5 5-5M5 20h14"),
    Question("M9 9a3 3 0 1 1 4 2.8c-1 .5-1 1.2-1 2.2M12 18h.01"),
    Split("M12 21v-8L6 6M12 13l6-7M6 10V6h4M14 6h4v4"),
    Note("M5 4h14v16H5zM9 9h6M9 13h4"),
    Repeat("M5 11V8h13l-3-3M19 13v3H6l3 3"),
    Card("M3 6h18v12H3zM3 10h18M7 15h3"),
    Chart("M5 20v-7M12 20V5M19 20v-10", stroke = 2.4f),
    Limit("M4 16a8 8 0 0 1 16 0M12 16l4-5"),
    Bell("M6 16v-5a6 6 0 0 1 12 0v5l2 2H4zM10 21h4"),
    Calendar("M4 6h16v14H4zM4 10h16M8 3v4M16 3v4"),
    Sun("M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6L7 7M17 17l1.4 1.4M5.6 18.4L7 17M17 7l1.4-1.4"),
    Chat("M4 5h16v11H10l-4 4v-4H4z"),
    ;

    companion object {
        /** What a category can be given. */
        val offered: List<MoneyIcon> = entries.filter { it.label != 0 }

        fun of(category: MoneyCategory): MoneyIcon = category.icon?.let { name -> entries.firstOrNull { it.name == name } } ?: when (category.id) {
            "groceries" -> Cart
            "eating_out" -> Food
            "shopping" -> Bag
            "transport" -> Car
            "home" -> Home
            MoneyCategory.BILLS -> Bill
            "health" -> Heart
            "fun" -> Star
            MoneyCategory.PEOPLE -> Person
            MoneyCategory.FEES -> Bank
            "salary" -> Work
            MoneyCategory.SALES -> Shop
            "paid_back" -> Back
            MoneyCategory.INTEREST -> Percent
            "other_in" -> Down
            MoneyCategory.OWN -> Swap
            else -> if (category.side == MoneyCategory.Side.In) Coins else Star
        }

        /** For a [MoneyGroup]: its category's, or that of what has none. */
        fun ofGroup(id: String, categories: List<MoneyCategory>): MoneyIcon = when (id) {
            MoneyGroup.SMALL -> Small
            MoneyGroup.PURCHASES -> Card
            MoneyGroup.DEPOSITS -> Down
            MoneyGroup.UNKNOWN -> Question
            else -> categories.firstOrNull { it.id == id }?.let(::of) ?: Question
        }
    }
}

@Composable
fun MoneyGlyph(icon: MoneyIcon, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = EssageTheme.colors.content) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        scale(u, u, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color, style = Stroke(icon.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A category as a chip: its picture and its name. */
@Composable
internal fun CategoryTag(category: MoneyCategory, onClick: (() -> Unit)?, modifier: Modifier = Modifier, selected: Boolean? = null) {
    Tag(
        MoneyNames.category(androidx.compose.ui.platform.LocalContext.current, category),
        modifier = modifier,
        selected = selected,
        mark = { ink -> MoneyGlyph(MoneyIcon.of(category), size = 15.dp, color = ink) },
        onClick = onClick,
    )
}
