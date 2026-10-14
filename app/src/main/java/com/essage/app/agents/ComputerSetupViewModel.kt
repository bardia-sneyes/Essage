package com.essage.app.agents

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.agents.AgentDraft
import com.essage.core.agents.AgentHub
import com.essage.core.agents.AgentKind
import com.essage.core.agents.AgentStore
import com.essage.core.agents.Computer
import com.essage.core.agents.TailnetGuard
import com.essage.core.agents.server.Offer
import com.essage.core.agents.server.ScanResult
import com.essage.core.agents.server.ServerScripts
import com.essage.core.agents.server.ServerSetup
import com.essage.core.agents.server.SetupOutcome
import com.essage.core.agents.server.SetupStep
import com.essage.core.agents.server.SshAuth
import com.essage.core.agents.server.SshException
import com.essage.core.agents.server.SshKeys
import com.essage.core.agents.server.SshLink
import com.essage.core.agents.server.SshTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the set-up flow is. */
sealed interface SetupStage {
    /** The computer's address and the account to sign in as. */
    data object Address : SetupStage

    /** Signing in; [checkUrl] when Tailscale asks the user to confirm in the browser first. */
    data class SigningIn(val checkUrl: String? = null) : SetupStage

    /** Tailscale SSH isn't on there: the password, once. */
    data object Password : SetupStage

    data object Scanning : SetupStage

    /** What was found; the user picks what to set up. */
    data object Choose : SetupStage

    /** Setting the chosen agents up, one after another. */
    data object Working : SetupStage

    data object Done : SetupStage
}

/** One agent going through setup, as its card shows it. */
data class SetupItem(
    val offer: Offer,
    val steps: List<SetupStep> = emptyList(),
    val outcome: SetupOutcome? = null,
    /** The agent saved for it, to open its chat. */
    val agentId: Long? = null,
    val skipped: Boolean = false,
) {
    val waitingForConfirm: Boolean get() = outcome is SetupOutcome.NeedsConfirm
    val ready: Boolean get() = outcome is SetupOutcome.Ready
    val failed: Boolean get() = outcome is SetupOutcome.Failed
}

/**
 * Settings > Agents > Set up a computer: signs in over Tailscale SSH (or a password once, to add
 * Essage's own key), scans the computer, sets the chosen agents up and saves them.
 */
class ComputerSetupViewModel(
    computerId: Long?,
    private val store: AgentStore,
    private val hub: AgentHub,
    private val bridge: () -> ByteArray,
    private val allowLocal: Boolean,
) : ViewModel() {
    var stage by mutableStateOf<SetupStage>(SetupStage.Address)
        private set
    var host by mutableStateOf("")
        private set
    var user by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set

    /** What went wrong at the current stage, for the user. */
    var error by mutableStateOf<String?>(null)
        private set
    var offers by mutableStateOf<List<Offer>>(emptyList())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var folder by mutableStateOf(ServerSetup.DEFAULT_FOLDER)
        private set
    var items by mutableStateOf<List<SetupItem>>(emptyList())
        private set

    /** Offer ids already set up on this computer before (a second scan). */
    var existing by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The computer runs macOS (install hints differ). */
    var isMac by mutableStateOf(false)
        private set

    /** The computer's own name, once signed in. */
    var computerName by mutableStateOf("")
        private set

    private var link: SshLink? = null
    private var setup: ServerSetup? = null
    private var savedComputer: Long? = computerId
    private var key: String? = null
    private var job: Job? = null
    private var confirmation: CompletableDeferred<Boolean>? = null

    init {
        if (computerId != null) {
            viewModelScope.launch {
                val computer = withContext(Dispatchers.IO) { store.computer(computerId) } ?: return@launch
                host = computer.host
                user = computer.user
                connect()
            }
        }
    }

    fun editHost(value: String) {
        host = value
        error = null
    }

    fun editUser(value: String) {
        user = value
        error = null
    }

    fun editPassword(value: String) {
        password = value
        error = null
    }

    fun editFolder(value: String) {
        folder = value
    }

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }

    /** Signs in (Tailscale SSH first), then scans. */
    fun connect(onAddressError: (String) -> Unit = {}) {
        val target = target(onAddressError) ?: return
        val withPassword = stage == SetupStage.Password && password.isNotEmpty()
        job?.cancel()
        error = null
        stage = SetupStage.SigningIn()
        job = viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                try {
                    val known = store.readComputers().firstOrNull { it.host == target.host && it.user == target.user && it.port == target.port }
                    val auths = buildList {
                        known?.let { store.computerKey(it.id) }?.let { add(SshAuth.Key(it)) }
                        add(SshAuth.Tailnet)
                        if (withPassword) add(SshAuth.Password(password))
                    }
                    Result.success(
                        SshLink.open(target, auths, known?.hostKey?.ifEmpty { null }, allowLocal) { banner ->
                            checkUrl(banner)?.let { url -> viewModelScope.launch { stage = SetupStage.SigningIn(url) } }
                        },
                    )
                } catch (e: SshException) {
                    Result.failure(e)
                }
            }
            val failure = opened.exceptionOrNull() as? SshException
            if (failure != null) {
                when {
                    failure.reason == SshException.Reason.AuthFailed -> {
                        if (withPassword) error = failure.message
                        stage = SetupStage.Password
                    }
                    else -> {
                        error = failure.message
                        stage = SetupStage.Address
                    }
                }
                return@launch
            }
            link?.close()
            link = opened.getOrThrow()
            password = ""
            scan()
        }
    }

    /** Looks at what's on the computer, and saves it (with Essage's key) the first time. */
    fun scan() {
        val link = link ?: return connect()
        job?.cancel()
        error = null
        stage = SetupStage.Scanning
        job = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val scan = ScanResult.parse(link.sh(ServerScripts.scan).out)
                    // Essage's own key, so the next sign-in needs neither Tailscale SSH nor a password.
                    val pair = SshKeys.generate("essage")
                    val installed = link.run(SshKeys.installCommand(pair.publicLine)).ok
                    val name = scan.hostname.substringBefore('.').ifBlank { link.target.host.substringBefore('.') }
                    val computer = Computer(
                        name = savedComputer?.let { store.computer(it)?.name } ?: name,
                        host = link.target.host,
                        port = link.target.port,
                        user = link.target.user,
                        hostKey = link.hostKey,
                        signIn = if (link.auth is SshAuth.Tailnet) Computer.SignIn.Tailnet else Computer.SignIn.Key,
                        os = scan.os,
                        arch = scan.arch,
                    )
                    // Keep a key that already works; a new one only replaces it once installed.
                    val keep = if (link.auth is SshAuth.Key) null else pair.privateKey.takeIf { installed }
                    val id = store.saveComputer(computer, keep)
                    savedComputer = id
                    key = keep
                    Result.success(Triple(scan, id, computer.name))
                } catch (e: SshException) {
                    Result.failure(e)
                }
            }
            val (scan, computerId, name) = result.getOrElse {
                error = it.message
                stage = SetupStage.Address
                return@launch
            }
            computerName = name
            isMac = scan.isMac
            val setup = ServerSetup(link, scan, bridge, allowLocal).also { setup = it }
            offers = setup.offers()
            val already = withContext(Dispatchers.IO) { store.readAgents().filter { it.computerId == computerId } }
            existing = offers.filter { offer -> already.any { it.kind == offer.kind && (offer.kind != AgentKind.OpenAi || it.baseUrl.endsWith(":${offer.port}")) } }
                .map { it.id }.toSet()
            selected = offers.filter { it.canSetUp && it.id !in existing }.map { it.id }.toSet()
            stage = SetupStage.Choose
        }
    }

    /** Sets the selected agents up, one by one, saving each that ends up working. */
    fun setUpSelected() {
        val setup = setup ?: return
        val computerId = savedComputer ?: return
        val chosen = offers.filter { it.id in selected && it.canSetUp }
        if (chosen.isEmpty()) return
        items = chosen.map { SetupItem(it) }
        stage = SetupStage.Working
        job?.cancel()
        job = viewModelScope.launch {
            for (offer in chosen) runOne(setup, computerId, offer)
            stage = SetupStage.Done
            hub.refresh()
        }
    }

    /** Runs one agent's setup again after it failed. */
    fun retry(offerId: String) {
        val setup = setup ?: return
        val computerId = savedComputer ?: return
        val offer = items.firstOrNull { it.offer.id == offerId }?.offer ?: return
        update(offerId) { SetupItem(offer) }
        stage = SetupStage.Working
        job?.cancel()
        job = viewModelScope.launch {
            runOne(setup, computerId, offer)
            stage = SetupStage.Done
            hub.refresh()
        }
    }

    /** The user's answer to Claude Code's development channel warning. */
    fun confirm(ok: Boolean) {
        confirmation?.complete(ok)
    }

    private suspend fun runOne(setup: ServerSetup, computerId: Long, offer: Offer) {
        val progress: (SetupStep) -> Unit = { step ->
            viewModelScope.launch {
                update(offer.id) { item ->
                    val others = item.steps.filter { it.kind != step.kind }
                    val index = item.steps.indexOfFirst { it.kind == step.kind }
                    val steps = if (index >= 0) item.steps.toMutableList().also { it[index] = step } else others + step
                    item.copy(steps = steps)
                }
            }
        }
        var outcome = withContext(Dispatchers.IO) { setup.setUp(offer, folder, progress) }
        if (outcome is SetupOutcome.NeedsConfirm) {
            update(offer.id) { it.copy(outcome = outcome) }
            val answer = CompletableDeferred<Boolean>().also { confirmation = it }
            if (!answer.await()) {
                update(offer.id) { it.copy(outcome = null, skipped = true, steps = it.steps.filter { s -> s.kind != SetupStep.Kind.Confirm }) }
                return
            }
            val pending = outcome
            update(offer.id) { it.copy(outcome = null, steps = it.steps.map { s -> if (s.kind == SetupStep.Kind.Confirm) s.copy(state = SetupStep.State.Done) else s }) }
            outcome = withContext(Dispatchers.IO) { setup.confirmClaude(pending, progress) }
        }
        val agentId = (outcome as? SetupOutcome.Ready)?.let { ready -> withContext(Dispatchers.IO) { save(computerId, ready) } }
        update(offer.id) { it.copy(outcome = outcome, agentId = agentId) }
    }

    /** Saves a set-up agent, updating the one already there for the same agent on this computer. */
    private fun save(computerId: Long, ready: SetupOutcome.Ready): Long {
        val url = "http://127.0.0.1:${ready.port}"
        val kind = ready.offer.kind
        val before = store.readAgents().firstOrNull { it.computerId == computerId && it.kind == kind && (kind != AgentKind.OpenAi || it.baseUrl == url) }
        val name = ready.name
        return if (before != null) {
            store.update(
                before.id,
                AgentDraft(before.name, kind, url, before.model.ifBlank { ready.model }, before.systemPrompt, computerId),
                ready.token.orEmpty(),
            )
            before.id
        } else {
            store.add(AgentDraft(name, kind, url, ready.model, "", computerId), ready.token)
        }
    }

    private fun update(offerId: String, change: (SetupItem) -> SetupItem) {
        items = items.map { if (it.offer.id == offerId) change(it) else it }
    }

    private fun target(onError: (String) -> Unit): SshTarget? {
        val typed = host.trim().removePrefix("ssh://").substringAfter('@')
        val name = typed.substringBefore(':').trim()
        val port = typed.substringAfter(':', "22").toIntOrNull() ?: 22
        val account = user.trim().ifEmpty { host.trim().substringBefore('@', "").trim() }
        if (name.isEmpty() || TailnetGuard.normalize(name) == null) {
            onError("address")
            return null
        }
        if (account.isEmpty()) {
            onError("user")
            return null
        }
        return SshTarget(name, account, port)
    }

    override fun onCleared() {
        confirmation?.complete(false)
        val open = link
        link = null
        // Closing waits on the network; never on the main thread.
        if (open != null) Thread { runCatching { open.close() } }.start()
    }

    companion object {
        private val URL = Regex("https://[^\\s\"'<>]+")

        /** The sign-in link in a Tailscale SSH check-mode banner. */
        fun checkUrl(banner: String): String? = URL.find(banner)?.value?.trimEnd('.', ',', ')')
    }
}
