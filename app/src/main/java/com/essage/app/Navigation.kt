package com.essage.app

import com.essage.app.agents.AgentChatScreen
import com.essage.app.agents.AgentEditorScreen
import com.essage.app.agents.AgentsScreen
import com.essage.app.agents.ComputerSetupScreen
import android.net.Uri
import android.util.Log
import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.essage.app.compose.NewMessageScreen
import com.essage.app.conversation.ConversationScreen
import com.essage.app.details.ConversationDetailsScreen
import com.essage.app.inbox.ArchivedScreen
import com.essage.app.inbox.InboxScreen
import com.essage.app.search.SearchScreen
import com.essage.app.settings.BlockedScreen
import com.essage.app.settings.ScheduledScreen
import com.essage.app.settings.SettingsScreen
import com.essage.app.settings.SpamFiltersScreen
import com.essage.app.starred.StarredScreen
import com.essage.core.data.StarredMessages
import com.essage.app.ui.LocalNavAnimatedScope
import com.essage.app.ui.LocalSharedTransitionScope
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.launch

object Routes {
    const val INBOX = "inbox"
    const val CONVERSATION =
        "conversation/{threadId}?address={address}&draft={draft}&shared={shared}&focus={focus}&q={q}" +
            "&title={title}&members={members}"
    const val NEW_MESSAGE = "new?draft={draft}&shared={shared}"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val ARCHIVED = "archived"
    const val BLOCKED = "settings/blocked"
    const val SCHEDULED = "settings/scheduled"
    const val SPAM_FILTERS = "settings/spam"
    const val STARRED = "starred"
    const val AGENT = "agent/{agentId}"
    const val AGENTS = "settings/agents"
    const val AGENT_EDIT = "settings/agents/edit?id={id}"
    const val COMPUTER_SETUP = "settings/agents/computer?id={id}"
    const val DETAILS = "details/{threadId}?title={title}&members={members}"

    fun details(threadId: Long, title: String? = null, members: Int = 0): String = buildString {
        append("details/").append(threadId)
        val query = listOfNotNull(
            title?.let { "title=" + Uri.encode(it) },
            "members=$members".takeIf { members > 0 },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    fun agent(id: Long) = "agent/$id"

    /** [id] null: a new agent. */
    fun agentEdit(id: Long? = null) = if (id == null) "settings/agents/edit" else "settings/agents/edit?id=$id"

    /** Setting agents up on a computer; [id] scans one set up before again. */
    fun computerSetup(id: Long? = null) = if (id == null) "settings/agents/computer" else "settings/agents/computer?id=$id"

    /**
     * [addresses] are a fallback for threads the provider can't describe yet (a brand-new group).
     * [shared] moves the pictures parked in [PendingShare] into the composer.
     * [focus] is a message key to scroll to and flash; [searchQuery] is highlighted in the bubbles.
     * [title] and [members] are what the caller already shows, so the header (and the shared
     * element flying into it) is right on the first frame instead of after the thread loads.
     */
    fun conversation(
        threadId: Long,
        addresses: List<String> = emptyList(),
        draft: String? = null,
        shared: Boolean = false,
        focus: String? = null,
        searchQuery: String? = null,
        title: String? = null,
        members: Int = 0,
    ): String = buildString {
        append("conversation/").append(threadId)
        val query = listOfNotNull(
            addresses.takeIf { it.isNotEmpty() }?.let { "address=" + Uri.encode(it.joinToString(ADDRESS_SEPARATOR)) },
            draft?.let { "draft=" + Uri.encode(it) },
            "shared=true".takeIf { shared },
            focus?.let { "focus=" + Uri.encode(it) },
            searchQuery?.let { "q=" + Uri.encode(it) },
            title?.let { "title=" + Uri.encode(it) },
            "members=$members".takeIf { members > 0 },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    fun newMessage(draft: String? = null, shared: Boolean = false): String = buildString {
        append("new")
        val query = listOfNotNull(
            draft?.let { "draft=" + Uri.encode(it) },
            "shared=true".takeIf { shared },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    fun addresses(arg: String?): List<String> =
        arg?.split(ADDRESS_SEPARATOR)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    // Phone numbers and sender ids never contain a comma.
    private const val ADDRESS_SEPARATOR = ","
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun EssageNavHost(
    app: EssageApp,
    launch: LaunchRequest?,
    onLaunchHandled: () -> Unit,
) {
    val nav = rememberNavController()
    val reduced = EssageTheme.reducedMotion

    LaunchedEffect(launch) {
        if (launch == null) return@LaunchedEffect
        handleLaunch(app, nav, launch)
        onLaunchHandled()
    }

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavHost(
                navController = nav,
                startDestination = Routes.INBOX,
                enterTransition = { if (reduced) EnterTransition.None else slideIn(AnimatedContentTransitionScope.SlideDirection.Start) },
                exitTransition = { if (reduced) ExitTransition.None else slideOut(AnimatedContentTransitionScope.SlideDirection.Start) },
                popEnterTransition = { if (reduced) EnterTransition.None else slideIn(AnimatedContentTransitionScope.SlideDirection.End) },
                popExitTransition = { if (reduced) ExitTransition.None else slideOut(AnimatedContentTransitionScope.SlideDirection.End) },
                predictivePopEnterTransition = { _ -> if (reduced) EnterTransition.None else predictiveEnter() },
                predictivePopExitTransition = { edge -> if (reduced) ExitTransition.None else predictiveExit(edge) },
            ) {
                destinations(app, nav)
            }
        }
    }
}

private fun NavHostController.openConversation(conversation: Conversation) {
    navigate(
        Routes.conversation(
            threadId = conversation.threadId,
            // A fallback for a thread the provider can't describe (a draft to a number never texted).
            addresses = if (conversation.snippet.isEmpty()) conversation.recipients.map { it.address } else emptyList(),
            title = conversation.title,
            members = conversation.recipients.size,
        ),
    )
}

private fun NavGraphBuilder.destinations(app: EssageApp, nav: NavHostController) {
    screen(Routes.INBOX) {
        InboxScreen(
            onOpenConversation = nav::openConversation,
            onNewMessage = { nav.navigate(Routes.newMessage()) },
            onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            onOpenSearch = { nav.navigate(Routes.SEARCH) },
            onOpenArchived = { nav.navigate(Routes.ARCHIVED) },
            onOpenAgent = { id -> nav.navigate(Routes.agent(id)) },
            onEditAgent = { id -> nav.navigate(Routes.agentEdit(id)) },
        )
    }
    screen(
        route = Routes.AGENT,
        arguments = listOf(navArgument("agentId") { type = NavType.LongType }),
    ) { entry ->
        AgentChatScreen(
            agentId = entry.arguments?.getLong("agentId") ?: -1L,
            onBack = { nav.popBackStack() },
            onEditAgent = { id -> nav.navigate(Routes.agentEdit(id)) },
        )
    }
    screen(Routes.AGENTS) {
        AgentsScreen(
            onBack = { nav.popBackStack() },
            onOpenAgent = { id -> nav.navigate(Routes.agentEdit(id)) },
            onAddAgent = { nav.navigate(Routes.agentEdit()) },
            onSetUpComputer = { id -> nav.navigate(Routes.computerSetup(id)) },
        )
    }
    screen(
        route = Routes.COMPUTER_SETUP,
        arguments = listOf(
            navArgument("id") {
                type = NavType.LongType
                defaultValue = -1L
            },
        ),
    ) { entry ->
        ComputerSetupScreen(
            computerId = entry.arguments?.getLong("id")?.takeIf { it >= 0 },
            onBack = { nav.popBackStack() },
            onOpenAgent = { id -> nav.navigate(Routes.agent(id)) { popUpTo(Routes.COMPUTER_SETUP) { inclusive = true } } },
            onAddByAddress = { nav.navigate(Routes.agentEdit()) { popUpTo(Routes.COMPUTER_SETUP) { inclusive = true } } },
        )
    }
    screen(
        route = Routes.AGENT_EDIT,
        arguments = listOf(
            navArgument("id") {
                type = NavType.LongType
                defaultValue = -1L
            },
        ),
    ) { entry ->
        val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
        AgentEditorScreen(
            agentId = id,
            onBack = { nav.popBackStack() },
            onSaved = { saved, isNew ->
                if (isNew) {
                    // A new agent opens straight into its chat; back returns to where "Add" was tapped.
                    nav.navigate(Routes.agent(saved)) { popUpTo(Routes.AGENT_EDIT) { inclusive = true } }
                } else {
                    nav.popBackStack()
                }
            },
            onSetUpComputer = { nav.navigate(Routes.computerSetup()) { popUpTo(Routes.AGENT_EDIT) { inclusive = true } } },
            onDeleted = {
                // Leave the editor and a chat of the agent that is gone.
                nav.popBackStack(Routes.AGENT_EDIT, inclusive = true)
                if (nav.currentDestination?.route == Routes.AGENT) nav.popBackStack()
            },
        )
    }
    screen(Routes.ARCHIVED) {
        ArchivedScreen(
            onBack = { nav.popBackStack() },
            onOpenConversation = nav::openConversation,
        )
    }
    screen(
        route = Routes.CONVERSATION,
        arguments = listOf(
            navArgument("threadId") { type = NavType.LongType },
            optionalString("address"),
            optionalString("draft"),
            navArgument("shared") {
                type = NavType.BoolType
                defaultValue = false
            },
            optionalString("focus"),
            optionalString("q"),
            optionalString("title"),
            navArgument("members") {
                type = NavType.IntType
                defaultValue = 0
            },
        ),
    ) { entry ->
        val args = entry.arguments
        ConversationScreen(
            threadId = args?.getLong("threadId") ?: -1L,
            addresses = Routes.addresses(args?.getString("address")),
            initialDraft = args?.getString("draft"),
            withShared = args?.getBoolean("shared") ?: false,
            focusKey = args?.getString("focus"),
            searchQuery = args?.getString("q"),
            titleHint = args?.getString("title"),
            membersHint = args?.getInt("members") ?: 0,
            onBack = { nav.popBackStack() },
            onForward = { text, attachments ->
                // Always replace what was parked before, like a share from another app.
                PendingShare.put(attachments)
                nav.navigate(Routes.newMessage(text.ifEmpty { null }, shared = attachments.isNotEmpty()))
            },
            onOpenDetails = { threadId, title, members ->
                nav.navigate(Routes.details(threadId, title, members)) { launchSingleTop = true }
            },
        )
    }
    screen(
        route = Routes.DETAILS,
        arguments = listOf(
            navArgument("threadId") { type = NavType.LongType },
            optionalString("title"),
            navArgument("members") {
                type = NavType.IntType
                defaultValue = 0
            },
        ),
    ) { entry ->
        val args = entry.arguments
        val scope = rememberCoroutineScope()
        ConversationDetailsScreen(
            threadId = args?.getLong("threadId") ?: -1L,
            titleHint = args?.getString("title"),
            membersHint = args?.getInt("members") ?: 0,
            onBack = { nav.popBackStack() },
            onMessage = { address ->
                scope.launch {
                    val threadId = try {
                        app.telephony.repository.threadIdFor(listOf(address))
                    } catch (e: Exception) {
                        Log.w("Navigation", "No thread for a group member", e)
                        return@launch
                    }
                    nav.navigate(Routes.conversation(threadId, listOf(address)))
                }
            },
            onDeleted = {
                if (!nav.popBackStack(Routes.INBOX, inclusive = false)) nav.navigate(Routes.INBOX)
            },
        )
    }
    screen(
        route = Routes.NEW_MESSAGE,
        arguments = listOf(
            optionalString("draft"),
            navArgument("shared") {
                type = NavType.BoolType
                defaultValue = false
            },
        ),
    ) { entry ->
        val draft = entry.arguments?.getString("draft")
        val shared = entry.arguments?.getBoolean("shared") ?: false
        NewMessageScreen(
            onBack = { nav.popBackStack() },
            onOpenConversation = { threadId, addresses ->
                nav.navigate(Routes.conversation(threadId, addresses, draft, shared)) {
                    popUpTo(Routes.NEW_MESSAGE) { inclusive = true }
                }
            },
        )
    }
    screen(Routes.SEARCH) {
        SearchScreen(
            onBack = { nav.popBackStack() },
            onOpenConversation = { threadId, title, focus, query ->
                nav.navigate(Routes.conversation(threadId, focus = focus, searchQuery = query, title = title))
            },
        )
    }
    screen(Routes.SETTINGS) {
        SettingsScreen(
            onBack = { nav.popBackStack() },
            onOpenBlocked = { nav.navigate(Routes.BLOCKED) },
            onOpenScheduled = { nav.navigate(Routes.SCHEDULED) },
            onOpenSpamFilters = { nav.navigate(Routes.SPAM_FILTERS) },
            onOpenStarred = { nav.navigate(Routes.STARRED) },
            onOpenAgents = { nav.navigate(Routes.AGENTS) },
        )
    }
    screen(Routes.STARRED) {
        StarredScreen(
            onBack = { nav.popBackStack() },
            onOpenMessage = { message ->
                nav.navigate(
                    Routes.conversation(
                        threadId = message.threadId,
                        addresses = listOf(message.address).filter { it.isNotBlank() },
                        focus = StarredMessages.keyOf(message.messageId, message.isMms),
                        title = message.title.ifEmpty { null },
                    ),
                )
            },
        )
    }
    screen(Routes.BLOCKED) {
        BlockedScreen(onBack = { nav.popBackStack() })
    }
    screen(Routes.SPAM_FILTERS) {
        SpamFiltersScreen(onBack = { nav.popBackStack() })
    }
    screen(Routes.SCHEDULED) {
        val scope = rememberCoroutineScope()
        ScheduledScreen(
            onBack = { nav.popBackStack() },
            onOpenConversation = { addresses ->
                scope.launch {
                    val threadId = try {
                        app.telephony.repository.threadIdFor(addresses)
                    } catch (e: Exception) {
                        Log.w("Navigation", "No thread for ${addresses.size} address(es)", e)
                        return@launch
                    }
                    nav.navigate(Routes.conversation(threadId, addresses))
                }
            },
        )
    }
}

/** A destination that exposes its AnimatedContent scope to shared elements inside it. */
private fun NavGraphBuilder.screen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(route = route, arguments = arguments) { entry ->
        CompositionLocalProvider(LocalNavAnimatedScope provides this) {
            content(entry)
        }
    }
}

private fun optionalString(name: String): NamedNavArgument = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

private suspend fun handleLaunch(app: EssageApp, nav: NavHostController, launch: LaunchRequest) {
    when (launch) {
        is LaunchRequest.OpenThread -> nav.navigate(Routes.conversation(launch.threadId)) {
            popUpTo(Routes.INBOX)
        }
        is LaunchRequest.OpenAgent -> nav.navigate(Routes.agent(launch.agentId)) {
            popUpTo(Routes.INBOX)
        }
        is LaunchRequest.Compose -> {
            val shared = launch.attachments.isNotEmpty()
            // Always replace what was parked before, so an abandoned share never resurfaces.
            PendingShare.put(launch.attachments)
            if (launch.addresses.isEmpty()) {
                nav.navigate(Routes.newMessage(launch.body, shared)) { popUpTo(Routes.INBOX) }
                return
            }
            val threadId = try {
                app.telephony.repository.threadIdFor(launch.addresses)
            } catch (e: Exception) {
                Log.w("Navigation", "No thread for ${launch.addresses.size} address(es)", e)
                nav.navigate(Routes.newMessage(launch.body, shared)) { popUpTo(Routes.INBOX) }
                return
            }
            nav.navigate(Routes.conversation(threadId, launch.addresses, launch.body, shared)) {
                popUpTo(Routes.INBOX)
            }
        }
    }
}

// Predictive back: while the finger drags, the top screen shrinks and drifts away from the edge it
// was grabbed at, and the screen below slides in from a short parallax offset. The system seeks
// these by gesture progress, then finishes them on release or springs them back on cancel.
private fun predictiveEnter(): EnterTransition =
    slideInHorizontally(EssageMotion.transition()) { -it / 6 } + fadeIn(EssageMotion.snappy())

private fun predictiveExit(swipeEdge: Int): ExitTransition {
    val towardRight = swipeEdge == BackEventCompat.EDGE_LEFT
    return scaleOut(EssageMotion.transition(), targetScale = 0.9f) +
        slideOutHorizontally(EssageMotion.transition()) { if (towardRight) it / 5 else -it / 5 } +
        fadeOut(EssageMotion.transition())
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
