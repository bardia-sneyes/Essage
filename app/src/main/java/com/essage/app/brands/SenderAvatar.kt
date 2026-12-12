package com.essage.app.brands

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.AvatarLogo
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One sender's avatar: its business's logo when [brand] is set, else the initials of [name]. */
@Composable
fun SenderAvatar(
    name: String,
    brand: Brand?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accent: Boolean = false,
) {
    if (brand == null) {
        Monogram(name = name, modifier = modifier, size = size, accent = accent)
        return
    }
    val plate = Color(if (EssageTheme.colors.isDark) brand.darkArgb else brand.lightArgb)
    val path = brand.logoPath
    val image = brandLogo(path)
    val logo = remember(plate, image, path) { AvatarLogo(plate, image, initials = path == null) }
    Monogram(name = if (path == null) brand.name else name, modifier = modifier, size = size, accent = accent, logo = logo)
}

/** The logo at [path]; null without one, and until it is decoded the first time (its plain fill shows; initials would only flash by). */
@Composable
fun brandLogo(path: String?): ImageBitmap? {
    val image by produceState(path?.let(BrandLogos::cached), path) {
        if (path != null && value == null) value = withContext(Dispatchers.IO) { BrandLogos.load(path) }
    }
    return remember(image) { image?.asImageBitmap() }
}
