package com.essage.app.settings

import android.util.Log
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.conversation.isolateAlways
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.UNDO_WINDOW_MILLIS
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
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything blocked (system list and Essage's own), with unblock and a field to add one. */
@Composable
fun BlockedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.essageApp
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
    // A provider probe, so not on the main thread; assume the list exists until it says otherwise.
    val systemList by produceState(true, blocking) { value = withContext(Dispatchers.IO) { blocking.isSystemListAvailable() } }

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
            val shown = isolateAlways(address)
            run(resources.getString(R.string.set_couldnt_block, shown)) {
                if (blocking.block(address)) {
                    input = ""
                    snackbar.show(resources.getString(R.string.set_blocked_done, shown))
                } else {
                    snackbar.show(resources.getString(R.string.set_couldnt_block, shown), tone = SnackbarTone.Danger)
                }
            }
        },
        onUnblock = { address ->
            val shown = isolateAlways(address)
            run(resources.getString(R.string.set_couldnt_unblock, shown)) {
                blocking.unblock(address)
                if (snackbar.show(resources.getString(R.string.set_unblocked_done, shown), resources.getString(R.string.set_undo), UNDO_WINDOW_MILLIS)) {
                    val failure = resources.getString(R.string.set_couldnt_block, shown)
                    run(failure) { if (!blocking.block(address)) snackbar.show(failure, tone = SnackbarTone.Danger) }
                }
            }
        },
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
    val gutter = Modifier.padding(horizontal = EssageTheme.spacing.gutter)
    LargeTitleScaffold(
        title = stringResource(R.string.set_blocked_title),
        subtitle = stringResource(R.string.set_blocked_subtitle),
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
                        placeholder = stringResource(R.string.set_sender_placeholder),
                        shape = EssageTheme.shapes.pill,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (input.isNotBlank()) onBlock() }),
                        modifier = Modifier.weight(1f),
                    )
                    EssageButton(
                        text = stringResource(R.string.set_block),
                        style = EssageButtonStyle.Accent,
                        enabled = input.isNotBlank(),
                        onClick = onBlock,
                    )
                }
                if (!systemList) {
                    Text(
                        stringResource(R.string.set_blocked_no_system_list),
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
                    title = stringResource(R.string.set_blocked_empty_title),
                    detail = stringResource(R.string.set_blocked_empty_detail),
                    glyph = GlyphType.Block,
                    modifier = with(stagger) { Modifier.enter("empty", 2) },
                )
            }
        }
        if (!list.isNullOrEmpty()) {
            item(key = "list") {
                Column(with(stagger) { Modifier.enter("list", 2) }.then(gutter)) {
                    CardLabel(stringResource(R.string.set_blocked_senders), trailing = localDigits(list.size))
                    val unblock = stringResource(R.string.set_unblock)
                    GroupCard(Modifier.animateContentSize(EssageMotion.standard<IntSize>().orSnap(EssageTheme.reducedMotion))) {
                        list.forEachIndexed { index, address ->
                            key(address) {
                                CardRow(
                                    title = address,
                                    leading = { IconTile(GlyphType.Block) },
                                    trailing = { Tag(text = unblock, onClick = { onUnblock(address) }, selectable = false) },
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
