package com.essage.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.essage.app.R
import com.essage.app.brands.BrandsUi
import com.essage.app.money.MoneyState
import com.essage.app.update.UpdateUi
import com.essage.app.conversation.SimChoice
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.Chevron
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.NoticeCard
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode

/**
 * One group on a settings page: a label (or none) over a card. [rows] are the keys of the rows
 * inside, so search can scroll to the group holding the row it found.
 */
internal class PageGroup(
    val key: String,
    val label: String?,
    val rows: Set<String> = emptySet(),
    val card: Boolean = true,
    val content: @Composable () -> Unit,
)

/** One settings page: its groups in order, scrolled to the one holding [focusRow] (which flashes). */
@Composable
internal fun SettingsPageContent(
    page: SettingsPage,
    settings: AppSettings,
    system: SettingsSystem,
    actions: SettingsActions,
    onBack: () -> Unit,
    focusRow: String? = null,
    /** The backup and restore controls, on the storage page. */
    backupSection: @Composable () -> Unit = {},
    /** Updates from GitHub, on About; null leaves the card out. */
    updates: UpdateUi? = null,
    updateActions: UpdateActions = UpdateActions(),
    /** The list behind "Business names and logos", on the messages page. */
    brands: BrandsUi = BrandsUi(),
    /** The accounts and categories on the money page; null until they are read. */
    money: MoneyState? = null,
) {
    val groups = when (page) {
        SettingsPage.Appearance -> appearanceGroups(settings, system, actions)
        SettingsPage.Messages -> messagesGroups(settings, system, actions, brands)
        SettingsPage.Codes -> codesGroups(settings, system, actions)
        SettingsPage.Money -> moneyGroups(settings, actions, money)
        SettingsPage.Spam -> spamGroups(settings, actions)
        SettingsPage.Privacy -> privacyGroups(settings, system, actions)
        SettingsPage.Storage -> storageGroups(settings, actions, backupSection)
        SettingsPage.About -> aboutGroups(settings, system, actions, updates, updateActions)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(focusRow) {
        val index = groups.indexOfFirst { focusRow != null && focusRow in it.rows }
        // The large title is the list's first item.
        if (index > 0) listState.scrollToItem(index + 1)
    }
    val flash = rememberRowFlash(focusRow)
    LargeTitleScaffold(title = stringResource(page.title), onBack = onBack, listState = listState) { stagger ->
        groups.forEachIndexed { i, group ->
            item(key = group.key) {
                Box(with(stagger) { Modifier.enter(group.key, i + 1) }) {
                    ProvideRowFlash(flash) {
                        SettingsGroup(group.label) {
                            if (group.card) GroupCard { group.content() } else group.content()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun appearanceGroups(settings: AppSettings, system: SettingsSystem, actions: SettingsActions): List<PageGroup> {
    val onUpdate = actions.onUpdate
    return listOf(
        PageGroup("appearance", null, setOf("theme", "text_size", "language")) {
            val spacing = EssageTheme.spacing
            ChoiceCardRow(
                key = "theme",
                title = stringResource(R.string.set_theme),
                detail = stringResource(R.string.set_theme_detail),
                glyph = GlyphType.Sparkle,
                hue = 0f,
                options = ThemeMode.entries.map { it to themeLabel(it) },
                selected = settings.themeMode,
                onSelect = { mode -> onUpdate { it.copy(themeMode = mode) } },
            )
            ChoiceCardRow(
                key = "text_size",
                title = stringResource(R.string.set_text_size),
                detail = stringResource(R.string.set_text_size_detail),
                glyph = GlyphType.Compose,
                hue = 0.2f,
                options = TextSize.entries.map { it to textSizeLabel(it) },
                selected = settings.textSize,
                onSelect = { step -> onUpdate { it.copy(textSize = step) } },
                divider = true,
            )
            TextSizePreview(Modifier.padding(start = spacing.cardPadding, end = spacing.cardPadding, bottom = spacing.cardPadding))
            system.language?.let { language ->
                ChoiceCardRow(
                    key = "language",
                    title = stringResource(R.string.set_language),
                    detail = stringResource(R.string.set_language_detail),
                    glyph = GlyphType.Compose,
                    hue = 0.3f,
                    options = AppLanguage.entries.map { it to languageLabel(it) },
                    selected = language,
                    onSelect = actions.onLanguageChange,
                    divider = true,
                )
            }
        },
    )
}

@Composable
private fun messagesGroups(settings: AppSettings, system: SettingsSystem, actions: SettingsActions, brands: BrandsUi): List<PageGroup> {
    val onUpdate = actions.onUpdate
    return listOf(
        PageGroup("messages", null, setOf("delivery_reports", "auto_download_mms", "link_previews", "default_sim")) {
            val spacing = EssageTheme.spacing
            SwitchCardRow(
                key = "delivery_reports",
                title = stringResource(R.string.set_delivery_reports),
                detail = stringResource(R.string.set_delivery_reports_detail),
                glyph = GlyphType.Read,
                hue = 0.1f,
                checked = settings.deliveryReports,
                onCheckedChange = { on -> onUpdate { it.copy(deliveryReports = on) } },
            )
            SwitchCardRow(
                key = "auto_download_mms",
                title = stringResource(R.string.set_auto_download_mms),
                detail = stringResource(R.string.set_auto_download_mms_detail),
                glyph = GlyphType.Image,
                hue = 0.25f,
                checked = settings.autoDownloadMms,
                onCheckedChange = { on -> onUpdate { it.copy(autoDownloadMms = on) } },
                divider = true,
            )
            ChoiceCardRow(
                key = "link_previews",
                title = stringResource(R.string.set_link_previews),
                detail = stringResource(R.string.set_link_previews_detail),
                glyph = GlyphType.Image,
                hue = 0.28f,
                options = LinkPreviews.entries.map { it to linkPreviewsLabel(it) },
                selected = settings.linkPreviews,
                onSelect = { choice -> onUpdate { it.copy(linkPreviews = choice) } },
                divider = true,
            )
            val sims = system.sims
            if (sims.size > 1) {
                // A saved SIM that was removed falls back to the system choice.
                val preferred = settings.preferredSubscriptionId.takeIf { id -> sims.any { it.subscriptionId == id } } ?: -1
                val simSlot = stringResource(R.string.conv_sim_slot)
                ChoiceCardRow(
                    key = "default_sim",
                    title = stringResource(R.string.set_default_sim),
                    detail = stringResource(R.string.set_default_sim_detail),
                    glyph = GlyphType.Send,
                    hue = 0.4f,
                    options = listOf(-1 to stringResource(R.string.set_option_system)) +
                        sims.map { sim -> sim.subscriptionId to "${SimChoice.slotLabel(sim) { slot -> simSlot.format(slot) }} · ${sim.label}" },
                    selected = preferred,
                    onSelect = { id -> onUpdate { it.copy(preferredSubscriptionId = id) } },
                    divider = true,
                )
            }
        },
        PageGroup("business-names", null, setOf("business_names")) {
            BusinessNamesSection(
                checked = settings.businessNames,
                ui = brands,
                onCheckedChange = { on -> onUpdate { it.copy(businessNames = on) } },
                onRetry = actions.onRetryBrands,
            )
        },
    )
}

@Composable
private fun codesGroups(settings: AppSettings, system: SettingsSystem, actions: SettingsActions): List<PageGroup> {
    val onUpdate = actions.onUpdate
    val notice: PageGroup? = when {
        settings.anyPopup && !system.canOverlay -> PageGroup("notice", null, card = false) {
            NoticeCard(text = stringResource(R.string.set_overlay_notice), glyph = GlyphType.Sparkle) {
                EssageButton(text = stringResource(R.string.set_allow_popup), style = EssageButtonStyle.Accent, onClick = actions.onAllowOverlay)
            }
        }
        settings.anyPopup && !system.batteryUnrestricted -> PageGroup("notice", null, card = false) {
            NoticeCard(text = stringResource(R.string.set_battery_notice), glyph = GlyphType.Clock) {
                EssageButton(text = stringResource(R.string.set_allow_battery), style = EssageButtonStyle.Accent, onClick = actions.onAllowBattery)
            }
        }
        else -> null
    }
    return listOfNotNull(
        notice,
        PageGroup("popup", stringResource(R.string.set_group_popup), setOf("code_popup", "test_popup")) {
            SwitchCardRow(
                key = "code_popup",
                title = stringResource(R.string.set_code_popup),
                detail = stringResource(R.string.set_code_popup_detail),
                glyph = GlyphType.Sparkle,
                hue = 0.3f,
                checked = settings.otpOverlay,
                onCheckedChange = { on -> onUpdate { it.copy(otpOverlay = on) } },
            )
            if (system.canOverlay) {
                CardRow(
                    title = stringResource(R.string.set_test_popup),
                    subtitle = stringResource(R.string.set_test_popup_detail),
                    modifier = Modifier.rowFlash("test_popup"),
                    leading = { IconTile(GlyphType.Check, hue = 0.6f) },
                    trailing = { Chevron() },
                    onClick = actions.onTestPopup,
                    divider = true,
                )
            }
        },
        PageGroup("bank", stringResource(R.string.set_group_bank), setOf("bank_cards", "bank_minimum", "test_bank_card")) {
            SwitchCardRow(
                key = "bank_cards",
                title = stringResource(R.string.set_bank_cards),
                detail = stringResource(R.string.set_bank_cards_detail),
                glyph = GlyphType.Sparkle,
                hue = 0.15f,
                checked = settings.bankCards,
                onCheckedChange = { on -> onUpdate { it.copy(bankCards = on) } },
            )
            ChoiceCardRow(
                key = "bank_minimum",
                title = stringResource(R.string.set_bank_minimum),
                detail = stringResource(R.string.set_bank_minimum_detail),
                glyph = GlyphType.Mute,
                hue = 0.25f,
                options = BankMinimum.entries.map { it to bankMinimumLabel(it) },
                selected = settings.bankMinimum,
                onSelect = { choice -> onUpdate { it.copy(bankMinimum = choice) } },
                divider = true,
            )
            if (system.canOverlay) {
                CardRow(
                    title = stringResource(R.string.set_test_bank_card),
                    subtitle = stringResource(R.string.set_test_bank_card_detail),
                    modifier = Modifier.rowFlash("test_bank_card"),
                    leading = { IconTile(GlyphType.Check, hue = 0.35f) },
                    trailing = { Chevron() },
                    onClick = actions.onTestBankCard,
                    divider = true,
                )
            }
        },
        PageGroup("copying", stringResource(R.string.set_group_copying), setOf("auto_copy", "clear_clipboard")) {
            SwitchCardRow(
                key = "auto_copy",
                title = stringResource(R.string.set_auto_copy),
                detail = stringResource(R.string.set_auto_copy_detail),
                glyph = GlyphType.Copy,
                hue = 0.4f,
                checked = settings.otpAutoCopy,
                onCheckedChange = { on -> onUpdate { it.copy(otpAutoCopy = on) } },
            )
            ChoiceCardRow(
                key = "clear_clipboard",
                title = stringResource(R.string.set_clear_clipboard),
                detail = stringResource(R.string.set_clear_clipboard_detail),
                glyph = GlyphType.Clock,
                hue = 0.55f,
                options = ClipboardClear.entries.map { it to clipboardClearLabel(it) },
                selected = settings.otpClearClipboard,
                onSelect = { choice -> onUpdate { it.copy(otpClearClipboard = choice) } },
                divider = true,
            )
        },
        PageGroup("codes-privacy", stringResource(R.string.set_group_codes_privacy), setOf("hide_codes_lock", "codes_out_of_inbox", "delete_old_codes")) {
            SwitchCardRow(
                key = "hide_codes_lock",
                title = stringResource(R.string.set_hide_codes_lock),
                detail = stringResource(R.string.set_hide_codes_lock_detail),
                glyph = GlyphType.Mute,
                hue = 0.5f,
                checked = settings.otpHideOnLockScreen,
                onCheckedChange = { on -> onUpdate { it.copy(otpHideOnLockScreen = on) } },
            )
            SwitchCardRow(
                key = "codes_out_of_inbox",
                title = stringResource(R.string.set_codes_out_of_inbox),
                detail = stringResource(R.string.set_codes_out_of_inbox_detail),
                glyph = GlyphType.Archive,
                hue = 0.7f,
                checked = settings.otpHideFromInbox,
                onCheckedChange = { on -> onUpdate { it.copy(otpHideFromInbox = on) } },
                divider = true,
            )
            ChoiceCardRow(
                key = "delete_old_codes",
                title = stringResource(R.string.set_delete_old_codes),
                detail = stringResource(R.string.set_delete_old_codes_detail),
                glyph = GlyphType.Trash,
                hue = 0.65f,
                options = CodeAutoDelete.entries.map { it to codeAutoDeleteLabel(it) },
                selected = settings.otpAutoDelete,
                onSelect = { choice -> onUpdate { it.copy(otpAutoDelete = choice) } },
                divider = true,
            )
        },
        PageGroup("troubleshooting", stringResource(R.string.set_group_troubleshooting), setOf("popup_log")) {
            CardRow(
                title = stringResource(R.string.set_popup_log),
                subtitle = stringResource(R.string.set_popup_log_detail),
                modifier = Modifier.rowFlash("popup_log"),
                leading = { IconTile(GlyphType.Copy, hue = 0.75f) },
                onClick = actions.onCopyPopupLog,
            )
        },
    )
}

@Composable
private fun spamGroups(settings: AppSettings, actions: SettingsActions): List<PageGroup> = listOf(
    PageGroup("lists", null, setOf("spam_filters", "blocked_numbers")) {
        actions.onOpenSpamFilters?.let { open ->
            CardRow(
                title = stringResource(R.string.set_spam_filters),
                subtitle = stringResource(R.string.set_spam_filters_detail),
                modifier = Modifier.rowFlash("spam_filters"),
                leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                trailing = { Chevron() },
                onClick = open,
            )
        }
        CardRow(
            title = stringResource(R.string.set_blocked_numbers),
            subtitle = stringResource(R.string.set_blocked_numbers_detail),
            modifier = Modifier.rowFlash("blocked_numbers"),
            leading = { IconTile(GlyphType.Block) },
            trailing = { Chevron() },
            onClick = actions.onOpenBlocked,
            divider = actions.onOpenSpamFilters != null,
        )
    },
    PageGroup("spam-cleanup", stringResource(R.string.set_section_cleanup), setOf("delete_spam")) {
        ChoiceCardRow(
            key = "delete_spam",
            title = stringResource(R.string.set_delete_spam),
            detail = stringResource(R.string.set_delete_spam_detail),
            glyph = GlyphType.Block,
            hue = 0.35f,
            options = SpamAutoDelete.entries.map { it to spamAutoDeleteLabel(it) },
            selected = settings.spamAutoDelete,
            onSelect = { choice -> actions.onUpdate { it.copy(spamAutoDelete = choice) } },
        )
    },
)

@Composable
private fun privacyGroups(settings: AppSettings, system: SettingsSystem, actions: SettingsActions): List<PageGroup> {
    val onUpdate = actions.onUpdate
    val onAppLockChange = actions.onAppLockChange ?: { on -> onUpdate { it.copy(appLock = on) } }
    val canLock = system.canLock || settings.appLock
    return listOf(
        PageGroup("lock", null, setOf("app_lock", "lock_again")) {
            CardRow(
                title = stringResource(R.string.set_app_lock),
                subtitle = stringResource(if (canLock) R.string.set_app_lock_detail else R.string.set_app_lock_needs_screen_lock),
                modifier = Modifier.rowFlash("app_lock"),
                leading = { MessageIconTile(MessageGlyph.Lock, hue = 0.15f) },
                trailing = { EssageSwitch(checked = settings.appLock, onCheckedChange = onAppLockChange, enabled = canLock) },
                checked = settings.appLock,
                onCheckedChange = onAppLockChange,
                enabled = canLock,
            )
            if (settings.appLock) {
                ChoiceCardRow(
                    key = "lock_again",
                    title = stringResource(R.string.set_lock_again),
                    detail = stringResource(R.string.set_lock_again_detail),
                    glyph = GlyphType.Clock,
                    hue = 0.2f,
                    options = LockAfter.entries.map { it to lockAfterLabel(it) },
                    selected = settings.lockAfter,
                    onSelect = { choice -> onUpdate { it.copy(lockAfter = choice) } },
                    divider = true,
                )
            }
        },
        PageGroup("notifications", stringResource(R.string.set_group_notifications), setOf("notification_text")) {
            ChoiceCardRow(
                key = "notification_text",
                title = stringResource(R.string.set_notification_text),
                detail = stringResource(R.string.set_notification_text_detail),
                glyph = GlyphType.Mute,
                hue = 0.25f,
                options = NotificationPreview.entries.map { it to notificationPreviewLabel(it) },
                selected = settings.notificationPreview,
                onSelect = { choice -> onUpdate { it.copy(notificationPreview = choice) } },
            )
        },
    )
}

@Composable
private fun storageGroups(settings: AppSettings, actions: SettingsActions, backupSection: @Composable () -> Unit): List<PageGroup> {
    var confirmOld by remember { mutableStateOf<OldMessagesAutoDelete?>(null) }
    confirmOld?.let { choice ->
        ConfirmDialog(
            title = stringResource(R.string.set_delete_old_title, oldMessagesLabel(choice).lowercase()),
            message = stringResource(R.string.set_delete_old_message),
            confirmLabel = stringResource(R.string.set_delete),
            onConfirm = {
                confirmOld = null
                actions.onUpdate { it.copy(oldMessagesAutoDelete = choice) }
            },
            onDismiss = { confirmOld = null },
        )
    }
    return listOf(
        PageGroup("backup", stringResource(R.string.set_section_backup), setOf("backup", "backup_media", "analysis_export")) {
            Box(Modifier.rowFlash("backup").padding(EssageTheme.spacing.cardPadding)) { backupSection() }
        },
        PageGroup("storage-cleanup", stringResource(R.string.set_section_cleanup), setOf("delete_old_messages")) {
            ChoiceCardRow(
                key = "delete_old_messages",
                title = stringResource(R.string.set_delete_old_messages),
                detail = stringResource(R.string.set_delete_old_messages_detail),
                glyph = GlyphType.Trash,
                hue = 0.45f,
                options = OldMessagesAutoDelete.entries.map { it to oldMessagesLabel(it) },
                selected = settings.oldMessagesAutoDelete,
                onSelect = { choice ->
                    if (choice == OldMessagesAutoDelete.Off) actions.onUpdate { it.copy(oldMessagesAutoDelete = choice) } else confirmOld = choice
                },
            )
        },
    )
}

@Composable
private fun aboutGroups(
    settings: AppSettings,
    system: SettingsSystem,
    actions: SettingsActions,
    updates: UpdateUi?,
    updateActions: UpdateActions,
): List<PageGroup> = listOfNotNull(
    updates?.takeIf { it.support != null }?.let { ui ->
        PageGroup("updates", stringResource(R.string.upd_title), setOf("updates", "auto_update")) {
            UpdateCard(
                ui = ui,
                autoCheck = settings.autoUpdateCheck,
                packageName = LocalContext.current.packageName,
                actions = updateActions,
                onOpenLink = actions.onOpenLink,
            )
        }
    },
    PageGroup("default", stringResource(R.string.set_section_default), setOf("default_app")) {
        val isDefault = system.isDefault
        CardRow(
            title = stringResource(if (isDefault) R.string.set_is_default else R.string.set_not_default),
            subtitle = stringResource(if (isDefault) R.string.set_is_default_detail else R.string.set_not_default_detail),
            modifier = Modifier.rowFlash("default_app"),
            leading = { IconTile(if (isDefault) GlyphType.Check else GlyphType.Compose, hue = 0.7f) },
            // When it isn't, the button under the row says what to do; a tag would only squeeze the title.
            trailing = if (isDefault) ({ Tag(text = stringResource(R.string.set_tag_default), accent = true) }) else null,
        )
        if (!isDefault) {
            EssageButton(
                text = stringResource(R.string.set_make_default),
                style = EssageButtonStyle.Accent,
                onClick = actions.onMakeDefault,
                modifier = Modifier.padding(start = CardRowTextStart, end = EssageTheme.spacing.cardPadding, bottom = EssageTheme.spacing.cardPadding),
            )
        }
    },
    PageGroup("creator", stringResource(R.string.about_made_by), setOf("creator", "github", "linkedin")) {
        val openLabel = stringResource(R.string.set_open_link)
        CardRow(
            title = stringResource(R.string.about_creator_name),
            subtitle = stringResource(R.string.about_creator_role),
            modifier = Modifier.rowFlash("creator"),
            leading = { MessageIconTile(MessageGlyph.Person, hue = 0.1f) },
        )
        CardRow(
            title = stringResource(R.string.about_github),
            subtitle = AboutLinks.GITHUB_LABEL,
            modifier = Modifier.rowFlash("github"),
            leading = { MessageIconTile(MessageGlyph.Link, hue = 0.3f) },
            trailing = { Chevron() },
            onClick = { actions.onOpenLink(AboutLinks.GITHUB) },
            onClickLabel = openLabel,
            divider = true,
        )
        CardRow(
            title = stringResource(R.string.about_linkedin),
            subtitle = AboutLinks.LINKEDIN_LABEL,
            modifier = Modifier.rowFlash("linkedin"),
            leading = { MessageIconTile(MessageGlyph.Link, hue = 0.5f) },
            trailing = { Chevron() },
            onClick = { actions.onOpenLink(AboutLinks.LINKEDIN) },
            onClickLabel = openLabel,
            divider = true,
        )
    },
    PageGroup("version", null, card = false) {
        Text(
            text = stringResource(R.string.set_version, system.version),
            style = EssageTheme.typography.caption,
            color = EssageTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    },
)

/** Where Essage's creator can be found; opened in the browser from About. */
internal object AboutLinks {
    const val GITHUB = "https://github.com/bardia-sneyes"
    const val GITHUB_LABEL = "github.com/bardia-sneyes"
    const val LINKEDIN = "https://www.linkedin.com/in/bardia-hamedmohseni/"
    const val LINKEDIN_LABEL = "linkedin.com/in/bardia-hamedmohseni"
}
