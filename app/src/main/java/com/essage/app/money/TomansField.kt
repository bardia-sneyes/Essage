package com.essage.app.money

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.essage.app.bank.MoneyText

/** An amount being typed in tomans: kept as plain digits, shown as "1,240,000" or "۱٬۲۴۰٬۰۰۰". */
internal class TomansField(private val context: Context) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val plain = text.text
        val n = plain.length
        val out = StringBuilder()
        plain.forEachIndexed { i, c ->
            if (i > 0 && (n - i) % 3 == 0) out.append(',')
            out.append(c)
        }
        val shown = MoneyText.digits(context, out.toString())
        val toShown = IntArray(n + 1)
        var at = 0
        for (i in 0 until n) {
            if (i > 0 && (n - i) % 3 == 0) at++
            toShown[i] = at++
        }
        toShown[n] = at
        return TransformedText(
            AnnotatedString(shown),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int = toShown[offset.coerceIn(0, n)]
                override fun transformedToOriginal(offset: Int): Int = toShown.indexOfFirst { it >= offset }.let { if (it < 0) n else it }
            },
        )
    }

    companion object {
        /** Only digits, whichever script they are typed in, and no more than a bank would hold. */
        fun clean(text: String): String = text.mapNotNull { it.digitToIntOrNull() }.joinToString("").trimStart('0').take(13)

        fun rials(text: String): Long = (text.toLongOrNull() ?: 0L) * 10
    }
}

@Composable
internal fun rememberTomansField(): VisualTransformation {
    val context = LocalContext.current
    return remember(context) { TomansField(context) }
}
