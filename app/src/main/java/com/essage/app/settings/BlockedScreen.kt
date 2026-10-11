package com.essage.app.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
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
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar(title = "Blocked numbers", onBack = onBack)
            LazyColumn(
                contentPadding = PaddingValues(
                    start = spacing.l,
                    end = spacing.l,
                    top = spacing.l,
                    bottom = spacing.xxxl + navBars.calculateBottomPadding(),
                ),
            ) {
                item(key = "add") {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                        Text(
                            "TEXTS FROM THESE SENDERS ARE DROPPED BEFORE THEY ARE STORED",
                            style = EssageTheme.typography.label,
                            color = EssageTheme.colors.contentMuted,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s),
                        ) {
                            EssageTextField(
                                value = input,
                                onValueChange = onInputChange,
                                placeholder = "Number or sender name",
                                modifier = Modifier.weight(1f),
                            )
                            EssageButton(
                                text = "Block",
                                enabled = input.isNotBlank(),
                                onClick = onBlock,
                            )
                        }
                        if (!systemList) {
                            Text(
                                "The phone's block list isn't available, so only Essage enforces these.",
                                style = EssageTheme.typography.caption,
                                color = EssageTheme.colors.contentMuted,
                            )
                        }
                    }
                }
                val list = blocked
                if (list != null && list.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "NOBODY IS BLOCKED",
                            style = EssageTheme.typography.label,
                            color = EssageTheme.colors.contentMuted,
                            modifier = Modifier.padding(top = spacing.xl),
                        )
                    }
                }
                items(list.orEmpty(), key = { it }) { address ->
                    ListRow(
                        title = address,
                        leading = { Glyph(GlyphType.Block) },
                        trailing = {
                            Tag(text = "Unblock", onClick = { onUnblock(address) })
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                    )
                }
            }
        }
        EssageSnackbarHost(
            state = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(spacing.l),
        )
    }
}
