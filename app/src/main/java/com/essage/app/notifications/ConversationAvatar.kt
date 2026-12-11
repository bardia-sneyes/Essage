package com.essage.app.notifications

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import com.essage.app.brands.BrandLogos
import com.essage.core.designsystem.component.avatarGradient
import com.essage.core.designsystem.component.initialsOf
import com.essage.core.designsystem.component.inkOn
import com.essage.core.telephony.Brand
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

    /** Draws [spec] on a square bitmap [sizePx] wide: full-bleed gradient, centered initials in [inkArgb]. */
    fun render(spec: AvatarSpec, sizePx: Int, inkArgb: Int = WHITE): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val size = sizePx.toFloat()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size, size, spec.startArgb, spec.endArgb, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size, size, fill)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkArgb
            textAlign = Paint.Align.CENTER
            textSize = initialsTextSize(sizePx)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        // Center on the glyphs' visual middle, not the baseline.
        val baseline = size / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(spec.initials, size / 2f, baseline, text)
        return bitmap
    }

    /** The avatar of [label], or the logo of [brand] when the conversation is with a listed business. */
    fun icon(context: Context, label: String, brand: Brand? = null): IconCompat {
        val px = (ADAPTIVE_SIZE_DP * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        return IconCompat.createWithAdaptiveBitmap(bitmap(context, label, brand, px))
    }

    /** [icon]'s picture, [sizePx] wide. Reads the logo from disk the first time: call off the main thread. */
    fun bitmap(context: Context, label: String, brand: Brand?, sizePx: Int): Bitmap {
        if (brand == null) return render(spec(label), sizePx)
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val plate = if (night) brand.darkArgb else brand.lightArgb
        val logo = brand.logoPath?.let(BrandLogos::load)
            ?: return render(AvatarSpec(initialsOf(brand.name), plate, plate), sizePx, inkOn(Color(plate)).toArgb())
        return render(logo, plate, sizePx)
    }

    /** [logo], laid out to fill a circle, inside the safe zone of a square filled with [plateArgb]. */
    fun render(logo: Bitmap, plateArgb: Int, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(plateArgb)
        val side = sizePx * SAFE_ZONE_DP / ADAPTIVE_SIZE_DP.toFloat()
        val inset = (sizePx - side) / 2f
        canvas.drawBitmap(logo, null, RectF(inset, inset, inset + side, inset + side), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return bitmap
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
