package com.essage.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.essage.app.R
import com.essage.app.onboarding.SetupCard
import com.essage.app.onboarding.SetupStep
import com.essage.app.ui.BarSearchButton
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.glideToStart
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.launch

/**
 * The first screen of Settings: a search field, the setup card while steps are left, a warning
 * when Essage isn't the SMS app, then one row per [SettingsPage], the starred and scheduled
 * lists, and About. A category whose settings need attention says so in its row.
 */
@Composable
internal fun SettingsRootContent(
    settings: AppSettings,
    system: SettingsSystem,
    actions: SettingsActions,
    onBack: () -> Unit,
    /** Setup steps skipped and still undone; the card on top shows while there are any. */
    setupPending: List<SetupStep> = emptyList(),
    /** A newer Essage is out on GitHub: the About row says so. */
    updateAvailable: Boolean = false,
    initialQuery: String = "",
) {
    val spacing = EssageTheme.spacing
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val results = rememberSearchResults(query, system, starred = actions.onOpenStarred != null)
    val listState = rememberLazyListState()
    // The field (the second item) is wholly under the bar, which then offers search itself.
    val searchInBar by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val reduced = EssageTheme.reducedMotion
    LargeTitleScaffold(
        title = stringResource(R.string.set_title),
        onBack = onBack,
        imeAware = true,
        listState = listState,
        actions = {
            BarSearchButton(
                shown = searchInBar,
                label = stringResource(R.string.set_search),
                onClick = {
                    scope.launch {
                        listState.glideToStart(reduced)
                        searchFocus.requestFocus()
                        keyboard?.show()
                    }
                },
            )
        },
    ) { stagger ->
        item(key = "search") {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.set_search),
                focusRequester = searchFocus,
                modifier = with(stagger) { Modifier.enter("search", 1) }
                    .padding(horizontal = spacing.gutter)
                    .padding(bottom = spacing.m),
            )
        }
        if (query.isNotBlank()) {
            item(key = "results") {
                Column(Modifier.padding(horizontal = spacing.gutter)) {
                    if (results.isEmpty()) {
                        Text(
                            text = stringResource(R.string.set_search_none, query.trim()),
                            style = EssageTheme.typography.label,
                            color = EssageTheme.colors.contentMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = spacing.l),
                        )
                    } else {
                        GroupCard {
                            results.forEachIndexed { i, hit ->
                                CardRow(
                                    title = hit.title,
                                    subtitle = hit.where,
                                    leading = { PageIcon(hit.entry.page, hit.entry.key) },
                                    trailing = { Chevron() },
                                    onClick = { open(hit.entry, actions) },
                                    divider = i > 0,
                                    subtitleMaxLines = 2,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (setupPending.isNotEmpty()) {
                item(key = "setup") {
                    Box(Modifier.padding(bottom = spacing.sectionGap).animateItem()) {
                        SetupCard(pending = setupPending, onContinue = actions.onOpenSetup, onDismiss = actions.onDismissSetup)
                    }
                }
            }
            if (!system.isDefault) {
                item(key = "not-default") {
                    NoticeCard(
                        text = stringResource(R.string.set_not_default_notice),
                        glyph = GlyphType.Compose,
                        modifier = Modifier.padding(horizontal = spacing.gutter).padding(bottom = spacing.m).animateItem(),
                    ) {
                        EssageButton(text = stringResource(R.string.set_make_default), style = EssageButtonStyle.Accent, onClick = actions.onMakeDefault)
                    }
                }
            }
            item(key = "pages") {
                Column(with(stagger) { Modifier.enter("pages", 2) }.padding(horizontal = spacing.gutter)) {
                    GroupCard {
                        val warning = codesWarning(settings, system)
                        listOf(
                            SettingsPage.Appearance, SettingsPage.Messages, SettingsPage.Codes, SettingsPage.Money,
                            SettingsPage.Spam, SettingsPage.Privacy, SettingsPage.Storage,
                        ).forEachIndexed { i, page ->
                            val warn = if (page == SettingsPage.Codes) warning else null
                            CardRow(
                                title = stringResource(page.title),
                                subtitle = warn ?: stringResource(page.summary),
                                subtitleColor = if (warn != null) EssageTheme.colors.danger else EssageTheme.colors.contentMuted,
                                leading = { PageIcon(page) },
                                trailing = { Chevron() },
                                onClick = { actions.onOpenPage(page, null) },
                                divider = i > 0,
                            )
                        }
                    }
                }
            }
            item(key = "lists") {
                SettingsGroup(stringResource(R.string.set_your_messages)) {
                    GroupCard {
                        actions.onOpenStarred?.let { open ->
                            CardRow(
                                title = stringResource(R.string.set_starred),
                                subtitle = stringResource(R.string.set_starred_detail),
                                leading = { MessageIconTile(MessageGlyph.Star, hue = 0.3f) },
                                trailing = { Chevron() },
                                onClick = open,
                            )
                        }
                        CardRow(
                            title = stringResource(R.string.set_scheduled_messages),
                            subtitle = stringResource(R.string.set_scheduled_messages_detail),
                            leading = { IconTile(GlyphType.Clock, hue = 0.55f) },
                            trailing = { Chevron() },
                            onClick = actions.onOpenScheduled,
                            divider = actions.onOpenStarred != null,
                        )
                    }
                }
            }
            item(key = "about") {
                SettingsGroup(null) {
                    GroupCard {
                        CardRow(
                            title = stringResource(SettingsPage.About.title),
                            subtitle = if (system.version.isNotEmpty()) {
                                stringResource(R.string.set_version, system.version)
                            } else {
                                stringResource(SettingsPage.About.summary)
                            },
                            leading = { PageIcon(SettingsPage.About) },
                            trailing = {
                                if (updateAvailable) Tag(text = stringResource(R.string.upd_badge), accent = true) else Chevron()
                            },
                            onClick = { actions.onOpenPage(SettingsPage.About, null) },
                        )
                    }
                }
            }
        }
    }
}

/** Why the codes page needs a look, shown in its row instead of the summary; null when all is well. */
@Composable
private fun codesWarning(settings: AppSettings, system: SettingsSystem): String? = when {
    settings.anyPopup && !system.canOverlay -> stringResource(R.string.set_page_codes_needs_permission)
    settings.anyPopup && !system.batteryUnrestricted -> stringResource(R.string.set_page_codes_battery)
    else -> null
}

/** The tile for a page's row (and for search hits on it); [key] picks the starred and scheduled lists. */
@Composable
internal fun PageIcon(page: SettingsPage?, key: String? = null) {
    when (page) {
        SettingsPage.Appearance -> IconTile(GlyphType.Sparkle, hue = 0f)
        SettingsPage.Messages -> IconTile(GlyphType.Send, hue = 0.15f)
        SettingsPage.Codes -> IconTile(GlyphType.Copy, hue = 0.3f)
        SettingsPage.Money -> IconTile(GlyphType.Wallet, hue = 0.38f)
        SettingsPage.Spam -> IconTile(GlyphType.Block, hue = 0.45f)
        SettingsPage.Privacy -> MessageIconTile(MessageGlyph.Lock, hue = 0.55f)
        SettingsPage.Storage -> IconTile(GlyphType.Archive, hue = 0.65f)
        SettingsPage.About -> MessageIconTile(MessageGlyph.Info, hue = 0.75f)
        null -> if (key == SettingsIndex.STARRED) MessageIconTile(MessageGlyph.Star, hue = 0.3f) else IconTile(GlyphType.Clock, hue = 0.55f)
    }
}

/** A search hit: the row's [title] and [where] it lives (its page, or the page's summary for a page). */
internal data class SearchHit(val entry: SettingEntry, val title: String, val where: String)

@Composable
private fun rememberSearchResults(query: String, system: SettingsSystem, starred: Boolean): List<SearchHit> {
    val resources = LocalContext.current.resources
    // The configuration is a key so a language change re-reads the strings.
    val configuration = LocalConfiguration.current
    val index = remember(system, starred, configuration) {
        SettingsIndex.entries(system, starred).map { entry ->
            val title = resources.getString(entry.title)
            val detail = entry.detail?.let(resources::getString).orEmpty()
            Triple(entry, "$title $detail", SearchHit(entry, title, whereOf(entry, detail, resources)))
        }
    }
    return remember(index, query) {
        if (query.isBlank()) {
            emptyList()
        } else {
            // Rows whose title matches come before rows found only by their description.
            index.filter { (_, text, _) -> SettingsSearch.matches(query, text) }
                .sortedBy { (_, _, hit) -> if (SettingsSearch.matches(query, hit.title)) 0 else 1 }
                .map { it.third }
        }
    }
}

private fun whereOf(entry: SettingEntry, detail: String, resources: android.content.res.Resources): String = when {
    entry.page == null -> detail
    entry.key == "page" -> detail
    else -> resources.getString(entry.page.title)
}

private fun open(entry: SettingEntry, actions: SettingsActions) {
    val page = entry.page
    when {
        page != null -> actions.onOpenPage(page, entry.key.takeIf { it != "page" })
        entry.key == SettingsIndex.STARRED -> actions.onOpenStarred?.invoke()
        else -> actions.onOpenScheduled()
    }
}
