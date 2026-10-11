package com.essage.app.settings

import android.util.Log
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.ScreenGutter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Everything blocked (system list and Essage's own), with unblock and a field to add one. */
@Composable
fun BlockedScreen(onBack: () -> Unit) {
    val app = LocalContext.current.essageApp
    val blocking = app.data.blocking
    val flow = remember(blocking) {
        blocking.blocked().catch { e ->
            Log.w("Blocked", "Could not read the block list", e)
            emit(emptyList())
        }
    }
    val blocked by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    var input by rememberSaveable { mutableStateOf("") }
    val systemList = remember(blocking) { blocking.isSystemListAvailable() }

    fun run(failure: String, action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e("Blocked", failure, e)
                snackbar.show(failure, tone = SnackbarTone.Danger)
            }
        }
    }

    BlockedContent(
        blocked = blocked,
        systemList = systemList,
        input = input,
        onInputChange = { input = it },
        onBlock = {
            val address = input.trim()
            run("Couldn't block $address") {
                if (blocking.block(address)) {
                    input = ""
                    snackbar.show("Blocked $address")
                } else {
                    snackbar.show("Couldn't block $address", tone = SnackbarTone.Danger)
                }
            }
        },
        onUnblock = { address -> run("Couldn't unblock $address") { blocking.unblock(address) } },
        snackbar = snackbar,
        onBack = onBack,
    )
}

/** The add field and the block list ([blocked] null while loading). */
@Composable
internal fun BlockedContent(
    blocked: List<String>?,
    systemList: Boolean,
    input: String,
    onInputChange: (String) -> Unit,
    onBlock: () -> Unit,
    onUnblock: (String) -> Unit,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val gutter = Modifier.padding(horizontal = ScreenGutter)
    LargeTitleScaffold(
        title = "Blocked",
        subtitle = "Texts from these senders are dropped before they're stored",
        onBack = onBack,
        imeAware = true,
        overlay = { EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        item(key = "add") {
            Column(
                with(stagger) { Modifier.enter("add", 1) }.then(gutter).padding(top = spacing.s),
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    EssageTextField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = "Number or sender name",
                        shape = EssageTheme.shapes.pill,
                        modifier = Modifier.weight(1f),
                    )
                    EssageButton(
                        text = "Block",
                        style = EssageButtonStyle.Accent,
                        enabled = input.isNotBlank(),
                        onClick = onBlock,
                    )
                }
                if (!systemList) {
                    Text(
                        "The phone's block list isn't available, so only Essage enforces these.",
                        style = EssageTheme.typography.caption,
                        color = EssageTheme.colors.contentMuted,
                        modifier = Modifier.padding(horizontal = spacing.xs),
                    )
                }
            }
        }
        val list = blocked
        if (list != null && list.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = "Nobody is blocked",
                    detail = "Block a sender here or from a conversation's menu",
                    glyph = GlyphType.Block,
                    modifier = with(stagger) { Modifier.enter("empty", 2) },
                )
            }
        }
        if (!list.isNullOrEmpty()) {
            item(key = "list") {
                Column(with(stagger) { Modifier.enter("list", 2) }.then(gutter)) {
                    CardLabel("Blocked senders", trailing = list.size.toString())
                    GroupCard(Modifier.animateContentSize(EssageMotion.standard<IntSize>().orSnap(EssageTheme.reducedMotion))) {
                        list.forEachIndexed { index, address ->
                            key(address) {
                                CardRow(
                                    title = address,
                                    leading = { IconTile(GlyphType.Block) },
                                    trailing = { Tag(text = "Unblock", onClick = { onUnblock(address) }) },
                                    divider = index > 0,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
