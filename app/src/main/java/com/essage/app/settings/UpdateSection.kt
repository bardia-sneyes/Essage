package com.essage.app.settings

import android.content.pm.PackageInstaller
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.Chevron
import com.essage.app.ui.IconTile
import com.essage.app.ui.MessageGlyph
import com.essage.app.update.GitHubReleases
import com.essage.app.update.NoteBlock
import com.essage.app.update.ReleaseNotes
import com.essage.app.update.UpdateError
import com.essage.app.update.UpdatePhase
import com.essage.app.update.UpdateSupport
import com.essage.app.update.UpdateUi
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme

/** What the updates card's buttons do. */
class UpdateActions(
    val onCheck: () -> Unit = {},
    val onDownload: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onInstall: () -> Unit = {},
    val onAllowInstall: () -> Unit = {},
    val onContinueInstall: () -> Unit = {},
    val onAutoCheckChange: (Boolean) -> Unit = {},
)

/**
 * The updates card on About: what's installed and when GitHub was last asked; a newer release
 * with what's new and one button through download, checks and install; the weekly check; and
 * the releases page. Test builds and copies signed with another key explain why they can't update.
 */
@Composable
internal fun UpdateCard(ui: UpdateUi, autoCheck: Boolean, packageName: String, actions: UpdateActions, onOpenLink: (String) -> Unit) {
    val support = ui.support ?: return
    if (support != UpdateSupport.Supported) {
        CardRow(
            title = stringResource(R.string.upd_title),
            subtitle = if (support == UpdateSupport.TestBuild) {
                stringResource(R.string.upd_test_build, packageName)
            } else {
                stringResource(R.string.upd_other_key)
            },
            modifier = Modifier.rowFlash("updates"),
            leading = { IconTile(GlyphType.Sparkle, hue = 0.2f) },
        )
        ReleasesRow(onOpenLink)
        return
    }
    val offer = ui.offer
    val context = LocalContext.current
    CardRow(
        title = when {
            offer != null -> stringResource(R.string.upd_available, offer.versionName)
            ui.lastChecked != null && !ui.checking -> stringResource(R.string.upd_up_to_date)
            else -> stringResource(R.string.upd_check)
        },
        subtitle = when {
            offer != null -> stringResource(R.string.upd_available_detail, ui.currentVersion, Formatter.formatShortFileSize(context, offer.apk.size))
            ui.checking -> stringResource(R.string.upd_checking)
            ui.lastChecked != null -> stringResource(
                R.string.upd_checked_at,
                ui.currentVersion,
                DateUtils.getRelativeTimeSpanString(ui.lastChecked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
            )
            else -> stringResource(R.string.upd_never_checked, ui.currentVersion)
        },
        modifier = Modifier.rowFlash("updates"),
        leading = { IconTile(GlyphType.Sparkle, hue = 0.2f) },
        trailing = if (offer == null && !ui.checking) ({ Tag(text = stringResource(R.string.upd_check_now), onClick = actions.onCheck) }) else null,
        onClick = if (offer == null && !ui.checking) actions.onCheck else null,
    )
    val spacing = EssageTheme.spacing
    val body = Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding)
    if (ui.checking) LoadingBar(body, delayMillis = 0)
    if (offer != null) {
        val notes = ReleaseNotes.blocks(offer.release.notes)
        if (notes.isNotEmpty()) WhatsNew(notes, body)
        Column(body, verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            when (val phase = ui.phase) {
                UpdatePhase.Idle -> EssageButton(text = stringResource(R.string.upd_download), style = EssageButtonStyle.Accent, onClick = actions.onDownload)
                is UpdatePhase.Downloading -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                        Note(
                            stringResource(
                                R.string.upd_downloading,
                                Formatter.formatShortFileSize(context, phase.done),
                                Formatter.formatShortFileSize(context, phase.total),
                            ),
                            Modifier.weight(1f),
                        )
                        Tag(text = stringResource(R.string.upd_cancel), onClick = actions.onCancel)
                    }
                    ProgressBar(if (phase.total > 0) phase.done.toFloat() / phase.total else 0f)
                }
                UpdatePhase.Verifying -> {
                    Note(stringResource(R.string.upd_verifying))
                    LoadingBar(delayMillis = 0)
                }
                UpdatePhase.Ready -> {
                    Note(stringResource(R.string.upd_ready))
                    EssageButton(text = stringResource(R.string.upd_install), style = EssageButtonStyle.Accent, onClick = actions.onInstall)
                }
                UpdatePhase.NeedsPermission -> {
                    Note(stringResource(R.string.upd_permission))
                    EssageButton(text = stringResource(R.string.upd_allow), style = EssageButtonStyle.Accent, onClick = actions.onAllowInstall)
                }
                is UpdatePhase.Installing -> {
                    Note(stringResource(R.string.upd_installing))
                    if (phase.confirming) EssageButton(text = stringResource(R.string.upd_continue_install), style = EssageButtonStyle.Outline, onClick = actions.onContinueInstall)
                }
            }
        }
    }
    ui.error?.let { error -> Note(updateErrorText(error), body, danger = error != UpdateError.InstallCancelled) }
    SwitchCardRow(
        key = "auto_update",
        title = stringResource(R.string.upd_auto),
        detail = stringResource(R.string.upd_auto_detail),
        glyph = GlyphType.Clock,
        hue = 0.4f,
        checked = autoCheck,
        onCheckedChange = actions.onAutoCheckChange,
        divider = true,
    )
    ReleasesRow(onOpenLink)
}

@Composable
private fun ReleasesRow(onOpenLink: (String) -> Unit) = CardRow(
    title = stringResource(R.string.upd_all_releases),
    subtitle = GitHubReleases.RELEASES_PAGE.removePrefix("https://"),
    leading = { MessageIconTile(MessageGlyph.Link, hue = 0.6f) },
    trailing = { Chevron() },
    onClick = { onOpenLink(GitHubReleases.RELEASES_PAGE) },
    onClickLabel = stringResource(R.string.set_open_link),
    divider = true,
)

@Composable
private fun WhatsNew(notes: List<NoteBlock>, modifier: Modifier) {
    val spacing = EssageTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            stringResource(R.string.upd_whats_new),
            style = EssageTheme.typography.label,
            fontWeight = FontWeight.SemiBold,
        )
        // The notes are written in one language (English so far): lay them out in its direction,
        // whatever the app's, so an English list in Persian Essage still reads left to right.
        val rtl = notes.any { block -> block.text.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT } } }
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            NoteBlocks(notes)
        }
    }
}

@Composable
private fun NoteBlocks(notes: List<NoteBlock>) {
    val spacing = EssageTheme.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        notes.forEach { block ->
            when (block) {
                is NoteBlock.Heading -> Text(
                    block.text,
                    style = EssageTheme.typography.label,
                    fontWeight = FontWeight.SemiBold,
                    color = EssageTheme.colors.contentMuted,
                    modifier = Modifier.padding(top = spacing.xs),
                )
                is NoteBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text("•", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                    Text(block.text, style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                }
                is NoteBlock.Paragraph -> Text(block.text, style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
            }
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier, danger: Boolean = false) = Text(
    text = text,
    style = EssageTheme.typography.label,
    color = if (danger) EssageTheme.colors.danger else EssageTheme.colors.contentMuted,
    modifier = modifier,
)

@Composable
private fun ProgressBar(fraction: Float) {
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(shape)
            .background(colors.lineSubtle)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f) },
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .clip(shape)
                .background(colors.accent),
        )
    }
}

@Composable
internal fun updateErrorText(error: UpdateError): String = when (error) {
    UpdateError.Offline -> stringResource(R.string.upd_err_offline)
    is UpdateError.RateLimited -> error.retryAtMillis?.let {
        stringResource(
            R.string.upd_err_rate_limited,
            DateUtils.formatDateTime(LocalContext.current, it, DateUtils.FORMAT_SHOW_TIME),
        )
    } ?: stringResource(R.string.upd_err_rate_limited_later)
    is UpdateError.Http -> stringResource(R.string.upd_err_server, error.code)
    UpdateError.BadRelease -> stringResource(R.string.upd_err_bad_release)
    UpdateError.NoChecksum -> stringResource(R.string.upd_err_no_checksum)
    UpdateError.Corrupt -> stringResource(R.string.upd_err_corrupt)
    UpdateError.NotGenuine -> stringResource(R.string.upd_err_not_genuine)
    UpdateError.NoSpace -> stringResource(R.string.upd_err_no_space)
    UpdateError.Storage -> stringResource(R.string.upd_err_storage)
    UpdateError.InstallCancelled -> stringResource(R.string.upd_err_install_cancelled)
    is UpdateError.InstallFailed -> when (error.status) {
        PackageInstaller.STATUS_FAILURE_STORAGE -> stringResource(R.string.upd_err_install_storage)
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> stringResource(R.string.upd_err_install_incompatible)
        PackageInstaller.STATUS_FAILURE_BLOCKED -> stringResource(R.string.upd_err_install_blocked)
        PackageInstaller.STATUS_FAILURE_CONFLICT -> stringResource(R.string.upd_err_install_conflict)
        else -> stringResource(R.string.upd_err_install_failed)
    }
}
