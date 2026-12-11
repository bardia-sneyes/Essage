package com.essage.app.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.app.brands.BrandsError
import com.essage.app.brands.BrandsUi
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.IconTile
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme

/** The "Business names and logos" switch and, while it is on, how the list it needs is doing. */
@Composable
internal fun BusinessNamesSection(checked: Boolean, ui: BrandsUi, onCheckedChange: (Boolean) -> Unit, onRetry: () -> Unit) {
    SwitchCardRow(
        key = "business_names",
        title = stringResource(R.string.set_business_names),
        detail = stringResource(R.string.set_business_names_detail),
        glyph = GlyphType.Sparkle,
        hue = 0.6f,
        checked = checked,
        onCheckedChange = onCheckedChange,
    )
    if (!checked) return
    val error = ui.error
    val known = ui.known
    when {
        ui.loading && known == null -> {
            CardRow(
                title = stringResource(R.string.brands_loading),
                leading = { IconTile(GlyphType.Clock, hue = 0.7f) },
                divider = true,
            )
            LoadingBar(
                Modifier.padding(start = CardRowTextStart, end = EssageTheme.spacing.cardPadding, bottom = EssageTheme.spacing.cardPadding),
                delayMillis = 0,
            )
        }
        error != null -> CardRow(
            title = stringResource(if (known == null) R.string.brands_failed else R.string.brands_check_failed),
            subtitle = stringResource(
                when (error) {
                    BrandsError.Offline -> R.string.brands_err_offline
                    BrandsError.Storage -> R.string.brands_err_storage
                    BrandsError.BadList -> R.string.brands_err_bad
                },
            ),
            leading = { IconTile(GlyphType.Clock, hue = 0.7f) },
            trailing = { Tag(text = stringResource(R.string.brands_retry), onClick = onRetry) },
            onClick = onRetry,
            divider = true,
        )
        known != null -> CardRow(
            title = pluralStringResource(R.plurals.brands_known, known, known),
            subtitle = ui.updatedAt?.let {
                stringResource(
                    R.string.brands_checked,
                    DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                )
            },
            leading = { IconTile(GlyphType.Check, hue = 0.7f) },
            divider = true,
        )
    }
}
