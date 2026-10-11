package com.essage.app

import android.net.Uri
import android.util.Log
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.essage.app.catalog.CatalogScreen
import com.essage.app.compose.NewMessageScreen
import com.essage.app.conversation.ConversationScreen
import com.essage.app.inbox.InboxScreen
import com.essage.app.settings.SettingsScreen
import com.essage.core.designsystem.theme.EssageMotion

object Routes {
    const val INBOX = "inbox"
    const val CONVERSATION = "conversation/{threadId}?address={address}&draft={draft}"
    const val NEW_MESSAGE = "new?draft={draft}"
    const val SETTINGS = "settings"
    const val CATALOG = "catalog"

    fun conversation(threadId: Long, address: String? = null, draft: String? = null): String = buildString {
        append("conversation/").append(threadId)
        val query = listOfNotNull(
            address?.let { "address=" + Uri.encode(it) },
            draft?.let { "draft=" + Uri.encode(it) },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    fun newMessage(draft: String? = null): String =
        if (draft == null) "new" else "new?draft=" + Uri.encode(draft)
}

@Composable
fun EssageNavHost(
    app: EssageApp,
    launch: LaunchRequest?,
    onLaunchHandled: () -> Unit,
) {
    val nav = rememberNavController()

    LaunchedEffect(launch) {
        if (launch == null) return@LaunchedEffect
        handleLaunch(app, nav, launch)
        onLaunchHandled()
    }

    NavHost(
        navController = nav,
        startDestination = Routes.INBOX,
        enterTransition = { slideIn(AnimatedContentTransitionScope.SlideDirection.Start) },
        exitTransition = { slideOut(AnimatedContentTransitionScope.SlideDirection.Start) },
        popEnterTransition = { slideIn(AnimatedContentTransitionScope.SlideDirection.End) },
        popExitTransition = { slideOut(AnimatedContentTransitionScope.SlideDirection.End) },
    ) {
        composable(Routes.INBOX) {
            InboxScreen(
                onOpenConversation = { nav.navigate(Routes.conversation(it)) },
                onNewMessage = { nav.navigate(Routes.newMessage()) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(
            route = Routes.CONVERSATION,
            arguments = listOf(
                navArgument("threadId") { type = NavType.LongType },
                navArgument("address") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("draft") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val args = entry.arguments
            ConversationScreen(
                threadId = args?.getLong("threadId") ?: -1L,
                address = args?.getString("address"),
                initialDraft = args?.getString("draft"),
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            route = Routes.NEW_MESSAGE,
            arguments = listOf(
                navArgument("draft") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val draft = entry.arguments?.getString("draft")
            NewMessageScreen(
                onBack = { nav.popBackStack() },
                onOpenConversation = { threadId, address ->
                    nav.navigate(Routes.conversation(threadId, address, draft)) {
                        popUpTo(Routes.NEW_MESSAGE) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenCatalog = { nav.navigate(Routes.CATALOG) },
            )
        }
        composable(Routes.CATALOG) {
            val settings by app.settings.settings.collectAsStateWithLifecycle()
            CatalogScreen(
                themeMode = settings.themeMode,
                onThemeModeChange = { mode -> app.settings.update { it.copy(themeMode = mode) } },
                dynamicColor = settings.dynamicColor,
                onDynamicColorChange = { on -> app.settings.update { it.copy(dynamicColor = on) } },
            )
        }
    }
}

private suspend fun handleLaunch(app: EssageApp, nav: NavHostController, launch: LaunchRequest) {
    when (launch) {
        is LaunchRequest.OpenThread -> nav.navigate(Routes.conversation(launch.threadId)) {
            popUpTo(Routes.INBOX)
        }
        is LaunchRequest.Compose -> {
            if (launch.addresses.isEmpty()) {
                nav.navigate(Routes.newMessage(launch.body)) { popUpTo(Routes.INBOX) }
                return
            }
            val threadId = try {
                app.telephony.repository.threadIdFor(launch.addresses)
            } catch (e: Exception) {
                Log.w("Navigation", "No thread for ${launch.addresses.size} address(es)", e)
                nav.navigate(Routes.newMessage(launch.body)) { popUpTo(Routes.INBOX) }
                return
            }
            nav.navigate(Routes.conversation(threadId, launch.addresses.first(), launch.body)) {
                popUpTo(Routes.INBOX)
            }
        }
    }
}

// Hard horizontal slide on a spring, with a quick fade so the outgoing screen never lingers.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideIn(
    direction: AnimatedContentTransitionScope.SlideDirection,
): EnterTransition =
    slideIntoContainer(direction, animationSpec = EssageMotion.standard<IntOffset>(), initialOffset = { it / 3 }) +
        fadeIn(EssageMotion.snappy())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideOut(
    direction: AnimatedContentTransitionScope.SlideDirection,
): ExitTransition =
    slideOutOfContainer(direction, animationSpec = EssageMotion.standard<IntOffset>(), targetOffset = { it / 3 }) +
        fadeOut(EssageMotion.snappy())
