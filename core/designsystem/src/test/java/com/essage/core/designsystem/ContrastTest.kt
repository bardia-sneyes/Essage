package com.essage.core.designsystem

import androidx.compose.ui.graphics.Color
import com.essage.core.designsystem.theme.DarkEssageColors
import com.essage.core.designsystem.theme.EssageColors
import com.essage.core.designsystem.theme.LightEssageColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Every text/background pairing the components use, the subtle text level too, must pass WCAG AA (4.5:1). */
class ContrastTest {

    @Test
    fun darkTheme_textPairsPassAA() = assertPairs(DarkEssageColors)

    @Test
    fun lightTheme_textPairsPassAA() = assertPairs(LightEssageColors)

    private fun assertPairs(c: EssageColors) {
        val pairs = mapOf(
            "content on background" to (c.content to c.background),
            "content on surface" to (c.content to c.surface),
            "content on surfaceRaised" to (c.content to c.surfaceRaised),
            "contentMuted on background" to (c.contentMuted to c.background),
            "contentMuted on surface" to (c.contentMuted to c.surface),
            "onAccent on accent" to (c.onAccent to c.accent),
            "accentText on background" to (c.accentText to c.background),
            "danger on background" to (c.danger to c.background),
            "onDanger on danger" to (c.onDanger to c.danger),
            "background on content" to (c.background to c.content),
            // The primary sheen: its text must read on every stop.
            "onAccent on brandStart" to (c.onAccent to c.brandStart),
            "onAccent on brandMid" to (c.onAccent to c.brandMid),
            "onAccent on brandEnd" to (c.onAccent to c.brandEnd),
            "contentMuted on surfaceRaised" to (c.contentMuted to c.surfaceRaised),
            // The quietest text level sits on the same surfaces, incoming bubbles included.
            "contentSubtle on background" to (c.contentSubtle to c.background),
            "contentSubtle on surface" to (c.contentSubtle to c.surface),
            "contentSubtle on surfaceRaised" to (c.contentSubtle to c.surfaceRaised),
            "contentSubtle on incoming" to (c.contentSubtle to c.incoming),
        )
        pairs.forEach { (name, pair) ->
            val ratio = contrast(pair.first, pair.second)
            assertTrue("$name is %.2f:1 (dark=${c.isDark})".format(ratio), ratio >= 4.5)
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun channel(v: Float): Double {
            val c = v.toDouble()
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
