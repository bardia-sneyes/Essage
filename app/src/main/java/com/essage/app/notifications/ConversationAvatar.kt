package com.essage.app.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import com.essage.core.designsystem.component.avatarGradient
import com.essage.core.designsystem.component.initialsOf
import kotlin.math.roundToInt

/** What a conversation's avatar shows: the same initials and gray gradient as the in-app Monogram. */
data class AvatarSpec(
    val initials: String,
    val startArgb: Int,
    val endArgb: Int,
)

/**
 * The monochrome initial avatar as an adaptive icon bitmap, for shortcuts, Person icons and
 * bubbles. Adaptive icons are 108dp squares of which only the inner 72dp is guaranteed to show
 * (the launcher or SystemUI masks the rest), so the gradient bleeds to the edges and the initials
 * are sized from the safe zone.
 */
object ConversationAvatar {
    const val ADAPTIVE_SIZE_DP = 108
    const val SAFE_ZONE_DP = 72

    /** Initials height as a share of the safe zone, matching Monogram's proportions. */
    private const val INITIALS_RATIO = 17f / 44f

    fun spec(label: String): AvatarSpec {
        val (start, end) = avatarGradient(label)
        return AvatarSpec(initialsOf(label), start.toArgb(), end.toArgb())
    }

    /** Text size, in px, of the initials on an adaptive bitmap [sizePx] wide. */
    fun initialsTextSize(sizePx: Int): Float = sizePx * SAFE_ZONE_DP / ADAPTIVE_SIZE_DP.toFloat() * INITIALS_RATIO

    /** Draws [spec] on a square bitmap [sizePx] wide: full-bleed gradient, white centered initials. */
    fun render(spec: AvatarSpec, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val size = sizePx.toFloat()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size, size, spec.startArgb, spec.endArgb, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size, size, fill)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE
            textAlign = Paint.Align.CENTER
            textSize = initialsTextSize(sizePx)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        // Center on the glyphs' visual middle, not the baseline.
        val baseline = size / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(spec.initials, size / 2f, baseline, text)
        return bitmap
    }

    fun icon(context: Context, label: String): IconCompat {
        val px = (ADAPTIVE_SIZE_DP * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        return IconCompat.createWithAdaptiveBitmap(render(spec(label), px))
    }

    /** The other side of a conversation as the system sees it: name, avatar and a stable key. */
    fun person(key: String, label: String, icon: IconCompat?): Person =
        Person.Builder()
            .setKey(key)
            .setName(label)
            .setIcon(icon)
            .build()

    private const val WHITE = 0xFFFFFFFF.toInt()
}
