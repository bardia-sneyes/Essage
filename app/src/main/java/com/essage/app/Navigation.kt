package com.essage.app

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
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.essage.app.compose.NewMessageScreen
import com.essage.app.conversation.ConversationScreen
import com.essage.app.discounts.DiscountsScreen
import com.essage.app.money.MoneyListScreen
import com.essage.app.money.MoneyReviewScreen
import com.essage.app.home.HomeScreen
import com.essage.app.home.HomeTab
import com.essage.app.money.MoneyContact
import com.essage.app.money.MoneyScreen
import com.essage.app.settings.MoneyPage
import com.essage.app.settings.MoneySettingsScreen
import com.essage.core.intelligence.MoneyEntry
import com.essage.app.details.ConversationDetailsScreen
import com.essage.app.inbox.ArchivedScreen
import com.essage.app.inbox.InboxScreen
import com.essage.app.search.SearchScreen
import com.essage.app.settings.BlockedScreen
import com.essage.app.settings.ScheduledScreen
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsScreen
import com.essage.app.onboarding.SetupFlow
import com.essage.app.onboarding.SetupMode
import com.essage.app.settings.SpamFiltersScreen
import com.essage.app.starred.StarredScreen
import com.essage.app.ui.SharedContainer
import com.essage.app.ui.SharedKeys
import com.essage.core.data.StarredMessages
import com.essage.app.ui.LocalNavAnimatedScope
import com.essage.app.ui.LocalSharedTransitionScope
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

object Routes {
    const val INBOX = "inbox"
    const val CONVERSATION =
        "conversation/{threadId}?address={address}&draft={draft}&shared={shared}&focus={focus}&q={q}" +
            "&title={title}&members={members}&hidden={hidden}&brand={brand}"
    const val NEW_MESSAGE = "new?draft={draft}&shared={shared}"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val ARCHIVED = "archived"
    const val BLOCKED = "settings/blocked"
    const val SCHEDULED = "settings/scheduled"
    const val SPAM_FILTERS = "settings/spam"
    const val SETUP = "settings/setup"
    const val SETTINGS_PAGE = "settings/page/{page}?row={row}"
    const val STARRED = "starred"
    const val DISCOUNTS = "discounts"
    const val MONEY_SETTINGS = "money/settings/{page}"
    const val MONEY_LIST = "money/list/{month}/{group}?business={business}"
    const val MONEY_REVIEW = "money/review?month={month}&business={business}"
    const val DETAILS = "details/{threadId}?title={title}&members={members}&brand={brand}"

    fun moneyList(month: String, business: Boolean, group: String): String = "money/list/$month/${Uri.encode(group)}?business=$business"

    fun moneySettings(page: MoneyPage): String = "money/settings/${page.route}"

    /** Without a [month]: this one. */
    fun moneyReview(month: String? = null, business: Boolean = false): String =
        "money/review?business=$business" + month?.let { "&month=$it" }.orEmpty()

    fun details(threadId: Long, title: String? = null, members: Int = 0, brand: String? = null): String = buildString {
        append("details/").append(threadId)
        val query = listOfNotNull(
            title?.let { "title=" + Uri.encode(it) },
            "members=$members".takeIf { members > 0 },
            brand?.let { "brand=" + Uri.encode(it) },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    /**
     * [addresses] are a fallback for threads the provider can't describe yet (a brand-new group).
     * [shared] moves the pictures parked in [PendingShare] into the composer.
     * [focus] is a message key to scroll to and flash; [searchQuery] is highlighted in the bubbles.
     * [title] and [members] are what the caller already shows, so the header (and the shared
     * element flying into it) is right on the first frame instead of after the thread loads.
     * [brand] is the id of the listed business the caller shows, for the same reason.
     * [showHidden] opens the thread with the texts the spam filters hide already showing.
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
        showHidden: Boolean = false,
        brand: String? = null,
    ): String = buildString {
        append("conversation/").append(threadId)
        val query = listOfNotNull(
            addresses.takeIf { it.isNotEmpty() }?.let { "address=" + Uri.encode(it.joinToString(ADDRESS_SEPARATOR)) },
            draft?.let { "draft=" + Uri.encode(capDraft(it)) },
            "shared=true".takeIf { shared },
            focus?.let { "focus=" + Uri.encode(it) },
            searchQuery?.let { "q=" + Uri.encode(it) },
            title?.let { "title=" + Uri.encode(it) },
            "members=$members".takeIf { members > 0 },
            "hidden=true".takeIf { showHidden },
            brand?.let { "brand=" + Uri.encode(it) },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    /** A settings page; [row] is a row on it that search found, scrolled to and flashed. */
    fun settingsPage(page: SettingsPage, row: String? = null): String =
        "settings/page/${page.route}" + (row?.let { "?row=" + Uri.encode(it) } ?: "")

    fun newMessage(draft: String? = null, shared: Boolean = false): String = buildString {
        append("new")
        val query = listOfNotNull(
            draft?.let { "draft=" + Uri.encode(capDraft(it)) },
            "shared=true".takeIf { shared },
        )
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    /**
     * Route arguments are saved in the back stack's Bundle, which must stay well under the 1 MB
     * transaction limit, so a huge shared article can't ride along whole.
     */
    internal fun capDraft(text: String): String {
        if (text.length <= MAX_DRAFT_IN_ROUTE) return text
        val cut = if (text[MAX_DRAFT_IN_ROUTE - 1].isHighSurrogate()) MAX_DRAFT_IN_ROUTE - 1 else MAX_DRAFT_IN_ROUTE
        return text.substring(0, cut)
    }

    fun addresses(arg: String?): List<String> =
        arg?.split(ADDRESS_SEPARATOR)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    // Phone numbers and sender ids never contain a comma.
    private const val ADDRESS_SEPARATOR = ","

    internal const val MAX_DRAFT_IN_ROUTE = 5000
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun EssageNavHost(
    app: EssageApp,
    launch: LaunchRequest?,
    onLaunchHandled: (LaunchRequest) -> Unit,
) {
    val nav = rememberNavController()
    val reduced = EssageTheme.reducedMotion

    LaunchedEffect(launch) {
        if (launch == null) return@LaunchedEffect
        handleLaunch(app, nav, launch)
        onLaunchHandled(launch)
    }

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavHost(
                navController = nav,
                startDestination = Routes.INBOX,
                // New message grows out of the inbox's button (SharedContainer) instead of sliding in:
                // the screen fades inside the growing container while the inbox stays put beneath.
                enterTransition = {
                    when {
                        reduced -> EnterTransition.None
                        targetState.isNewMessage -> fadeIn(EssageMotion.crossfade())
                        else -> slideIn(AnimatedContentTransitionScope.SlideDirection.Start)
                    }
                },
                exitTransition = {
                    when {
                        reduced -> ExitTransition.None
                        targetState.isNewMessage -> ExitTransition.KeepUntilTransitionsFinished
                        else -> slideOut(AnimatedContentTransitionScope.SlideDirection.Start)
                    }
                },
                popEnterTransition = {
                    when {
                        reduced || initialState.isNewMessage -> EnterTransition.None
                        else -> slideIn(AnimatedContentTransitionScope.SlideDirection.End)
                    }
                },
                popExitTransition = {
                    when {
                        reduced -> ExitTransition.None
                        initialState.isNewMessage -> fadeOut(EssageMotion.snappy())
                        else -> slideOut(AnimatedContentTransitionScope.SlideDirection.End)
                    }
                },
                predictivePopEnterTransition = { _ ->
                    if (reduced || initialState.isNewMessage) EnterTransition.None else predictiveEnter()
                },
                predictivePopExitTransition = { edge ->
                    when {
                        reduced -> ExitTransition.None
                        initialState.isNewMessage -> fadeOut(EssageMotion.snappy())
                        else -> predictiveExit(edge)
                    }
                },
            ) {
                destinations(app, nav)
            }
        }
    }
}

/**
 * Pops one screen. A second tap while the first pop is still animating would otherwise pop the
 * inbox too and leave the NavHost empty, so only the settled top screen with one below it pops.
 */
private fun NavHostController.back() {
    val settled = currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
    if (settled && previousBackStackEntry != null) popBackStack()
}

/**
 * Opens [route] from a tap. A second tap while the first screen is still animating in (the
 * current entry is no longer settled) would stack a duplicate, so it is ignored.
 */
private fun NavHostController.open(route: String, builder: NavOptionsBuilder.() -> Unit = {}) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route, builder)
}

private fun NavHostController.openConversation(conversation: Conversation, showHidden: Boolean = false) {
    open(
        Routes.conversation(
            threadId = conversation.threadId,
            // A fallback for a thread the provider can't describe (a draft to a number never texted).
            addresses = if (conversation.snippet.isEmpty()) conversation.recipients.map { it.address } else emptyList(),
            title = conversation.title,
            members = conversation.recipients.size,
            showHidden = showHidden,
            brand = conversation.brand?.id,
        ),
    )
}

/** The bank's text behind a movement. */
private fun NavHostController.openBankText(entry: MoneyEntry) = open(
    Routes.conversation(
        threadId = entry.threadId,
        addresses = listOf(entry.address).filter { it.isNotBlank() },
        focus = StarredMessages.keyOf(entry.messageId, false),
        showHidden = true,
    ),
)

/** The settings of who a shop or card belongs to, where the rule for their payments is. */
private fun NavHostController.openContact(contact: MoneyContact) =
    open(Routes.details(contact.threadId, contact.title, 1, contact.brand?.id)) { launchSingleTop = true }

/** Which side of the first screen shows, kept on its own entry so a launch can choose it. */
private const val HOME_TAB = "home_tab"

/** The movement the label editor opens for, from a bank's card. */
private const val EDIT_MOVEMENT = "edit_movement"

/** Back to the first screen, on [tab]. */
private fun NavHostController.home(tab: HomeTab, edit: String? = null) {
    popBackStack(Routes.INBOX, inclusive = false)
    val kept = getBackStackEntry(Routes.INBOX).savedStateHandle
    kept[HOME_TAB] = tab.name
    kept[EDIT_MOVEMENT] = edit
}

private fun NavGraphBuilder.destinations(app: EssageApp, nav: NavHostController) {
    screen(Routes.INBOX) { entry ->
        val tab by entry.savedStateHandle.getStateFlow(HOME_TAB, HomeTab.Messages.name).collectAsStateWithLifecycle()
        val editing by entry.savedStateHandle.getStateFlow<String?>(EDIT_MOVEMENT, null).collectAsStateWithLifecycle()
        val financials by remember(app) {
            app.money.available(app.inbox.lists.filterNotNull().map { lists -> (lists.pinned + lists.inbox + lists.archived).map { it.conversation } })
        }.collectAsStateWithLifecycle(initialValue = app.money.wasAvailable)
        val toLabel by remember(app) {
            app.money.toLabel.catch { e -> Log.w("Navigation", "Could not count what waits for a label", e) }
        }.collectAsStateWithLifecycle(initialValue = 0)
        HomeScreen(
            tab = HomeTab.valueOf(tab),
            onTab = { entry.savedStateHandle[HOME_TAB] = it.name },
            financials = financials,
            toLabel = toLabel,
            messages = { docked, onSelecting ->
                InboxScreen(
                    onOpenConversation = { conversation, showHidden -> nav.openConversation(conversation, showHidden) },
                    onNewMessage = { nav.open(Routes.newMessage()) },
                    onOpenSettings = { nav.open(Routes.SETTINGS) },
                    onOpenSearch = { nav.open(Routes.SEARCH) },
                    onOpenArchived = { nav.open(Routes.ARCHIVED) },
                    onOpenDiscounts = { nav.open(Routes.DISCOUNTS) },
                    docked = docked,
                    onSelecting = onSelecting,
                )
            },
            money = {
                MoneyScreen(
                    onOpenGroup = { month, business, group -> nav.open(Routes.moneyList(month, business, group)) },
                    onReview = { month, business -> nav.open(Routes.moneyReview(month, business)) },
                    onOpenSettings = { nav.open(Routes.settingsPage(SettingsPage.Money)) },
                    onOpenText = nav::openBankText,
                    onOpenContact = nav::openContact,
                    editing = editing,
                    onEdited = { entry.savedStateHandle[EDIT_MOVEMENT] = null },
                )
            },
        )
    }
    screen(Routes.ARCHIVED) {
        ArchivedScreen(
            onBack = nav::back,
            onOpenConversation = { nav.openConversation(it) },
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
            navArgument("hidden") {
                type = NavType.BoolType
                defaultValue = false
            },
            optionalString("brand"),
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
            brandHint = args?.getString("brand")?.let(app.brands::loaded),
            showHidden = args?.getBoolean("hidden") ?: false,
            onBack = nav::back,
            onForward = { text, attachments ->
                // Always replace what was parked before, like a share from another app.
                PendingShare.put(attachments)
                nav.open(Routes.newMessage(text.ifEmpty { null }, shared = attachments.isNotEmpty()))
            },
            onOpenDetails = { threadId, title, members, brand ->
                nav.open(Routes.details(threadId, title, members, brand?.id)) { launchSingleTop = true }
            },
            onOpenContact = nav::openContact,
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
            optionalString("brand"),
        ),
    ) { entry ->
        val args = entry.arguments
        val scope = rememberCoroutineScope()
        // One thread lookup at a time: tapping a member twice would open the thread twice.
        var lookup by remember { mutableStateOf<Job?>(null) }
        ConversationDetailsScreen(
            threadId = args?.getLong("threadId") ?: -1L,
            titleHint = args?.getString("title"),
            membersHint = args?.getInt("members") ?: 0,
            brandHint = args?.getString("brand")?.let(app.brands::loaded),
            onBack = nav::back,
            onMessage = { address ->
                if (lookup?.isActive != true) lookup = scope.launch {
                    val threadId = try {
                        app.telephony.repository.threadIdFor(listOf(address))
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w("Navigation", "No thread for a group member", e)
                        return@launch
                    }
                    nav.open(Routes.conversation(threadId, listOf(address)))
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
        SharedContainer(SharedKeys.NEW_MESSAGE) { container ->
            Box(container.fillMaxSize()) {
                NewMessageScreen(
                    onBack = nav::back,
                    onOpenConversation = { threadId, addresses ->
                        nav.open(Routes.conversation(threadId, addresses, draft, shared)) {
                            popUpTo(Routes.NEW_MESSAGE) { inclusive = true }
                        }
                    },
                )
            }
        }
    }
    screen(Routes.SEARCH) {
        SearchScreen(
            onBack = nav::back,
            onOpenConversation = { threadId, title, focus, query, brand ->
                nav.open(Routes.conversation(threadId, focus = focus, searchQuery = query, title = title, brand = brand?.id))
            },
        )
    }
    screen(Routes.SETTINGS) {
        SettingsScreen(
            onBack = nav::back,
            onOpenBlocked = { nav.open(Routes.BLOCKED) },
            onOpenScheduled = { nav.open(Routes.SCHEDULED) },
            onOpenPage = { page, row -> nav.open(Routes.settingsPage(page, row)) },
            onOpenSpamFilters = { nav.open(Routes.SPAM_FILTERS) },
            onOpenStarred = { nav.open(Routes.STARRED) },
            onOpenSetup = { nav.open(Routes.SETUP) },
        )
    }
    screen(
        Routes.SETTINGS_PAGE,
        arguments = listOf(navArgument("page") { type = NavType.StringType }, optionalString("row")),
    ) { entry ->
        val page = SettingsPage.fromRoute(entry.arguments?.getString("page"))
        if (page == null) {
            LaunchedEffect(Unit) { nav.back() }
        } else {
            SettingsScreen(
                page = page,
                focusRow = entry.arguments?.getString("row"),
                onBack = nav::back,
                onOpenBlocked = { nav.open(Routes.BLOCKED) },
                onOpenScheduled = { nav.open(Routes.SCHEDULED) },
                onOpenSpamFilters = { nav.open(Routes.SPAM_FILTERS) },
                onOpenMoneyPage = { nav.open(Routes.moneySettings(it)) },
            )
        }
    }
    screen(Routes.SETUP) {
        SetupFlow(mode = SetupMode.Resume, onDone = nav::back)
    }
    screen(Routes.STARRED) {
        StarredScreen(
            onBack = nav::back,
            onOpenMessage = { message, brand ->
                nav.open(
                    Routes.conversation(
                        threadId = message.threadId,
                        addresses = listOf(message.address).filter { it.isNotBlank() },
                        focus = StarredMessages.keyOf(message.messageId, message.isMms),
                        title = brand?.name ?: message.title.ifEmpty { null },
                        brand = brand?.id,
                    ),
                )
            },
        )
    }
    screen(Routes.DISCOUNTS) {
        DiscountsScreen(
            onBack = nav::back,
            onOpenText = { offer ->
                nav.open(
                    Routes.conversation(
                        threadId = offer.threadId,
                        addresses = listOf(offer.address).filter { it.isNotBlank() },
                        focus = offer.messageKey,
                        title = offer.sender,
                        // The text may be one the spam filters hide.
                        showHidden = true,
                        brand = offer.senderBrand?.id,
                    ),
                )
            },
        )
    }
    screen(Routes.MONEY_SETTINGS, arguments = listOf(navArgument("page") { type = NavType.StringType })) { entry ->
        val page = MoneyPage.entries.firstOrNull { it.route == entry.arguments?.getString("page") }
        if (page == null) LaunchedEffect(Unit) { nav.back() } else MoneySettingsScreen(page, onBack = nav::back)
    }
    screen(
        route = Routes.MONEY_LIST,
        arguments = listOf(navArgument("month") { type = NavType.StringType }, navArgument("group") { type = NavType.StringType }, business()),
    ) { entry ->
        MoneyListScreen(
            month = entry.arguments?.getString("month").orEmpty(),
            business = entry.arguments?.getBoolean("business") == true,
            group = entry.arguments?.getString("group").orEmpty(),
            onBack = nav::back,
            onOpenText = nav::openBankText,
            onOpenContact = nav::openContact,
        )
    }
    screen(route = Routes.MONEY_REVIEW, arguments = listOf(optionalString("month"), business())) { entry ->
        MoneyReviewScreen(
            month = entry.arguments?.getString("month"),
            business = entry.arguments?.getBoolean("business") == true,
            onBack = nav::back,
            onOpenText = nav::openBankText,
            onOpenContact = nav::openContact,
        )
    }
    screen(Routes.BLOCKED) {
        BlockedScreen(onBack = nav::back)
    }
    screen(Routes.SPAM_FILTERS) {
        SpamFiltersScreen(onBack = nav::back)
    }
    screen(Routes.SCHEDULED) {
        val scope = rememberCoroutineScope()
        var lookup by remember { mutableStateOf<Job?>(null) }
        ScheduledScreen(
            onBack = nav::back,
            onOpenConversation = { addresses ->
                if (lookup?.isActive != true) lookup = scope.launch {
                    val threadId = try {
                        app.telephony.repository.threadIdFor(addresses)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w("Navigation", "No thread for ${addresses.size} address(es)", e)
                        return@launch
                    }
                    nav.open(Routes.conversation(threadId, addresses))
                }
            },
        )
    }
}

private val NavBackStackEntry.isNewMessage: Boolean get() = destination.route == Routes.NEW_MESSAGE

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

private fun business(): NamedNavArgument = navArgument("business") {
    type = NavType.BoolType
    defaultValue = false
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
        LaunchRequest.Discounts -> nav.navigate(Routes.DISCOUNTS) {
            popUpTo(Routes.INBOX)
            launchSingleTop = true
        }
        // Android keeps the icon's shortcut there also while Financials is off: it leads to the switch.
        LaunchRequest.Financials -> if (app.money.enabled) {
            nav.home(HomeTab.Financials)
        } else {
            nav.navigate(Routes.settingsPage(SettingsPage.Money)) {
                popUpTo(Routes.INBOX)
                launchSingleTop = true
            }
        }
        // Money may have been turned off since the card that led here.
        is LaunchRequest.MoneyEdit -> nav.home(HomeTab.Financials, edit = launch.key)
        LaunchRequest.MoneyReview -> if (app.money.enabled) {
            nav.navigate(Routes.moneyReview()) {
                popUpTo(Routes.INBOX)
                launchSingleTop = true
            }
        }
        is LaunchRequest.ShareToThread -> {
            // Always replace what was parked before, so an abandoned share never resurfaces.
            PendingShare.put(launch.attachments)
            nav.navigate(Routes.conversation(launch.threadId, draft = launch.body, shared = launch.attachments.isNotEmpty())) {
                popUpTo(Routes.INBOX)
            }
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
                // A newer launch cancelled this one; it must not navigate or report itself handled.
                if (e is CancellationException) throw e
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
// The screen below comes from the start side: the left, or the right in right-to-left (Persian).
private fun AnimatedContentTransitionScope<NavBackStackEntry>.predictiveEnter(): EnterTransition =
    slideIntoContainer(
        AnimatedContentTransitionScope.SlideDirection.End,
        animationSpec = EssageMotion.transition<IntOffset>(),
        initialOffset = { it / 6 },
    ) + fadeIn(EssageMotion.snappy())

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
    slideIntoContainer(direction, animationSpec = EssageMotion.transition<IntOffset>(), initialOffset = { it / 3 }) +
        fadeIn(EssageMotion.snappy())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideOut(
    direction: AnimatedContentTransitionScope.SlideDirection,
): ExitTransition =
    slideOutOfContainer(direction, animationSpec = EssageMotion.transition<IntOffset>(), targetOffset = { it / 3 }) +
        fadeOut(EssageMotion.snappy())
