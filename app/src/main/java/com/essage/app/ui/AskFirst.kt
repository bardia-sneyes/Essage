package com.essage.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.delay

/**
 * A button that asks before it acts: the first [tap] opens its question, the second answers it, and
 * left alone for three seconds it goes back to rest. How both look is up to the button ([asking]).
 */
@Stable
class AskFirst internal constructor() {
    internal enum class Step {
        Rest,

        /** The question has just opened: a double tap's second tap doesn't answer it. */
        Opening,

        /** A tap does it, waiting goes back to rest. */
        Asking,

        /** Answered: the question stays up meanwhile, as the button usually leaves next. */
        Done,
    }

    internal var step by mutableStateOf(Step.Rest)

    /** The question is showing. */
    val asking: Boolean get() = step != Step.Rest

    fun tap(act: () -> Unit) {
        when (step) {
            Step.Rest -> step = Step.Opening
            Step.Asking -> {
                step = Step.Done
                act()
            }
            Step.Opening, Step.Done -> Unit
        }
    }

    fun reset() {
        step = Step.Rest
    }
}

@Composable
fun rememberAskFirst(): AskFirst {
    val ask = remember { AskFirst() }
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(ask.step) {
        when (ask.step) {
            AskFirst.Step.Rest -> Unit
            AskFirst.Step.Opening -> {
                delay(doubleTap)
                ask.step = AskFirst.Step.Asking
            }
            AskFirst.Step.Asking, AskFirst.Step.Done -> {
                // Longer for those who asked the system for more time to act.
                val timeout = accessibility?.calculateRecommendedTimeoutMillis(
                    originalTimeoutMillis = ASK_MILLIS,
                    containsText = true,
                    containsControls = true,
                ) ?: ASK_MILLIS
                delay(timeout - doubleTap)
                ask.reset()
            }
        }
    }
    return ask
}

/** How long the question waits for its answer. */
private const val ASK_MILLIS = 3_000L
