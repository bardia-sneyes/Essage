package com.essage.app.attachments

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.essage.app.R
import com.essage.app.util.ByteSize
import com.essage.core.telephony.AttachmentCheck
import com.essage.core.telephony.AttachmentRules
import com.essage.core.telephony.OutgoingAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything behind the composer's attachment sheet and microphone: the system pickers and
 * camera, runtime permissions, the size check against the carrier's MMS limit, voice recording
 * and location. Lives as long as the conversation screen; see [rememberAttachmentController].
 */
class AttachmentController internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val subscriptionId: () -> Int,
    private val current: () -> List<OutgoingAttachment>,
    private val onAdd: (List<OutgoingAttachment>) -> Unit,
    private val onInsertText: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onNotice: (String) -> Unit,
) {
    /** Whether the attachment sheet is open. */
    var sheetOpen by mutableStateOf(false)

    internal val recorder = VoiceRecorder(context)
    internal lateinit var recordingState: State<VoiceRecording?>
    val recording: VoiceRecording? get() = recordingState.value

    /** Plays voice notes and reads parts for the bubbles. */
    val media = AndroidAttachmentMedia(context, scope)

    /** Sizes measured so far, so the next check knows how much room is left. */
    private val sizes = HashMap<Uri, Long?>()

    internal lateinit var launch: Launchers

    internal class Launchers(
        val gallery: () -> Unit,
        val camera: (Uri) -> Unit,
        val video: (Uri) -> Unit,
        val file: () -> Unit,
        val contact: () -> Unit,
        val permission: (Array<String>, PendingAction) -> Unit,
    )

    internal enum class PendingAction { Contact, Voice, Microphone, Location }

    internal var captureUri: String? = null

    fun pick(source: AttachmentSource) {
        sheetOpen = false
        try {
            when (source) {
                AttachmentSource.Gallery -> launch.gallery()
                AttachmentSource.Camera -> CaptureFiles.newCaptureUri(context, video = false).let {
                    captureUri = it.toString()
                    launch.camera(it)
                }
                AttachmentSource.Video -> CaptureFiles.newCaptureUri(context, video = true).let {
                    captureUri = it.toString()
                    launch.video(it)
                }
                AttachmentSource.File -> launch.file()
                AttachmentSource.Contact -> withPermission(arrayOf(Manifest.permission.READ_CONTACTS), PendingAction.Contact)
                AttachmentSource.Voice -> withPermission(arrayOf(Manifest.permission.RECORD_AUDIO), PendingAction.Voice)
                AttachmentSource.Location -> withPermission(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    PendingAction.Location,
                )
            }
        } catch (e: ActivityNotFoundException) {
            onError(context.getString(R.string.media_no_app))
        }
    }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun withPermission(permissions: Array<String>, action: PendingAction) {
        if (permissions.any(::granted)) run(action) else launch.permission(permissions, action)
    }

    internal fun onPermissionResult(action: PendingAction, results: Map<String, Boolean>) {
        if (results.values.any { it }) {
            run(action)
        } else {
            onError(
                context.getString(
                    when (action) {
                        PendingAction.Contact -> R.string.media_allow_contacts
                        PendingAction.Voice, PendingAction.Microphone -> R.string.media_allow_microphone
                        PendingAction.Location -> R.string.media_allow_location
                    },
                ),
            )
        }
    }

    private fun run(action: PendingAction) {
        when (action) {
            PendingAction.Contact -> launch.contact()
            PendingAction.Voice -> startVoice(locked = true)
            // The finger that asked has long let go: say how it works instead.
            PendingAction.Microphone -> onNotice(context.getString(R.string.media_mic_ready))
            PendingAction.Location -> shareLocation()
        }
    }

    // region Results

    internal fun onGallery(uris: List<Uri>) {
        if (uris.isEmpty()) return
        add(uris.map { OutgoingAttachment(it, context.contentResolver.getType(it) ?: "image/jpeg") })
    }

    internal fun onCaptured(ok: Boolean, video: Boolean) {
        val uri = captureUri?.let(Uri::parse)
        captureUri = null
        if (!ok || uri == null) return
        add(listOf(OutgoingAttachment(uri, if (video) "video/mp4" else "image/jpeg", uri.lastPathSegment)))
    }

    internal fun onDocument(uri: Uri?) {
        if (uri == null) return
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Not persistable: still readable while the app runs, which covers sending now.
        }
        val type = context.contentResolver.getType(uri) ?: "application/octet-stream"
        add(listOf(OutgoingAttachment(uri, type)))
    }

    internal fun onContact(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val card = ContactReader.read(context, uri)
            if (card == null) {
                onError(context.getString(R.string.media_cant_read_contact))
                return@launch
            }
            val file = CaptureFiles.writeVCard(context, card)
            add(listOf(OutgoingAttachment(file, VCard.MIME, VCard.fileName(card))))
        }
    }

    // endregion

    /** Adds what fits the carrier's limit; anything too large is refused with its size. */
    fun add(items: List<OutgoingAttachment>) {
        scope.launch {
            val max = withContext(Dispatchers.IO) { AttachmentRules.maxMessageBytes(context, subscriptionId()) }
            var attached = attachedBytes(current())
            val accepted = ArrayList<OutgoingAttachment>()
            for (item in items) {
                val (size, name) = CaptureFiles.describe(context, item.uri)
                val bytes = size ?: CaptureFiles.sizeOf(context, item.uri)
                sizes[item.uri] = bytes
                when (val check = AttachmentRules.check(item.contentType, bytes, max, attached)) {
                    AttachmentCheck.Fits -> {
                        accepted += if (item.name == null && name != null) item.copy(name = name) else item
                        attached += AttachmentRules.attachedBytes(listOf(item.contentType to bytes))
                    }
                    is AttachmentCheck.TooLarge -> onError(tooLargeMessage(item.name ?: name, check) { id, args -> context.getString(id, *args) })
                }
            }
            if (accepted.isNotEmpty()) onAdd(accepted)
        }
    }

    private suspend fun attachedBytes(list: List<OutgoingAttachment>): Long =
        AttachmentRules.attachedBytes(
            list.map { it.contentType to (sizes[it.uri] ?: CaptureFiles.sizeOf(context, it.uri).also { size -> sizes[it.uri] = size }) },
        )

    // region Voice

    /** Starts a voice note: held on the mic button, or hands-free ([locked]) from the sheet. */
    fun startVoice(locked: Boolean = false) {
        if (recorder.isRecording) return
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            launch.permission(arrayOf(Manifest.permission.RECORD_AUDIO), if (locked) PendingAction.Voice else PendingAction.Microphone)
            return
        }
        media.pause()
        val max = AttachmentRules.maxMessageBytes(context, subscriptionId())
        val used = AttachmentRules.attachedBytes(current().map { it.contentType to sizes[it.uri] })
        val seconds = AttachmentRules.maxVoiceSeconds(max, used)
        if (seconds < 2) {
            onError(context.getString(R.string.media_no_room_voice))
            return
        }
        val started = recorder.start(scope, seconds, locked) { note -> keep(note, atLimit = true) }
        if (!started) onError(context.getString(R.string.media_mic_unavailable))
    }

    /** Finger lifted (or Done): keeps the note in the composer. */
    fun finishVoice() {
        if (!recorder.isRecording) return
        keep(recorder.stop(), atLimit = false)
    }

    fun cancelVoice() {
        recorder.cancel()
    }

    /**
     * The activity is being recreated (rotation): this controller goes with it, so the note so
     * far is handed straight to the composer instead of being thrown away. [onAdd] is called
     * directly because a coroutine on [scope] would be cancelled with the old screen; the note
     * was already limited to fit the message when it started.
     */
    private fun keepVoiceForRecreation() {
        val note = recorder.stop() ?: return
        val uri = CaptureFiles.uriFor(context, note.file)
        sizes[uri] = note.file.length()
        onAdd(listOf(OutgoingAttachment(uri, VoiceNote.MIME, note.file.name)))
    }

    /** Leaving the screen mid-recording: kept across a configuration change, otherwise discarded. */
    internal fun endVoiceOnLeaving(changingConfigurations: Boolean) {
        if (!recorder.isRecording) return
        if (changingConfigurations) keepVoiceForRecreation() else cancelVoice()
    }

    private fun keep(note: VoiceNote?, atLimit: Boolean) {
        if (note == null) {
            onNotice(context.getString(R.string.media_hold_to_record_hint))
            return
        }
        if (atLimit) onNotice(context.getString(R.string.media_voice_at_limit))
        val uri = CaptureFiles.uriFor(context, note.file)
        sizes[uri] = note.file.length()
        add(listOf(OutgoingAttachment(uri, VoiceNote.MIME, note.file.name)))
    }

    // endregion

    private fun shareLocation() {
        scope.launch {
            onNotice(context.getString(R.string.media_finding_location))
            val location = try {
                CurrentLocation.get(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (location == null) {
                onError(context.getString(R.string.media_location_failed))
            } else {
                onInsertText(LocationText.build(location.latitude, location.longitude))
            }
        }
    }

    internal fun dispose(changingConfigurations: Boolean = false) {
        endVoiceOnLeaving(changingConfigurations)
        media.release()
    }

    companion object {
        /** [text] resolves a string resource with its format args (a Context's getString in the app). */
        fun tooLargeMessage(name: String?, check: AttachmentCheck.TooLarge, text: (id: Int, args: Array<out Any>) -> String): String {
            val what = name?.takeIf { it.isNotBlank() } ?: text(R.string.media_this_file, emptyArray())
            return if (check.limitBytes <= 0) {
                text(R.string.media_file_no_room, arrayOf(what))
            } else {
                text(R.string.media_file_too_large, arrayOf(what, ByteSize.format(check.sizeBytes), ByteSize.format(check.limitBytes)))
            }
        }
    }
}

/** Sets up the pickers and permission prompts for an [AttachmentController]. */
@Composable
fun rememberAttachmentController(
    maxPictures: Int,
    subscriptionId: () -> Int,
    current: () -> List<OutgoingAttachment>,
    onAdd: (List<OutgoingAttachment>) -> Unit,
    onInsertText: (String) -> Unit,
    onError: (String) -> Unit,
    onNotice: (String) -> Unit,
): AttachmentController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember {
        AttachmentController(context, scope, subscriptionId, current, onAdd, onInsertText, onError, onNotice)
    }
    controller.recordingState = controller.recorder.state.collectAsState()
    // The camera may outlive this process; remember where it was told to write.
    var captureUri by rememberSaveable { mutableStateOf<String?>(null) }
    if (controller.captureUri == null && captureUri != null) controller.captureUri = captureUri
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxPictures.coerceAtLeast(2))) {
        controller.onGallery(it)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        captureUri = null
        controller.onCaptured(ok, video = false)
    }
    val video = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        captureUri = null
        controller.onCaptured(ok, video = true)
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { controller.onDocument(it) }
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { controller.onContact(it) }
    val permissions: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>> =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val action = pending?.let { name -> AttachmentController.PendingAction.entries.firstOrNull { it.name == name } }
            pending = null
            if (action != null) controller.onPermissionResult(action, results)
        }
    controller.launch = AttachmentController.Launchers(
        gallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        camera = {
            captureUri = it.toString()
            camera.launch(it)
        },
        video = {
            captureUri = it.toString()
            video.launch(it)
        },
        file = { file.launch(arrayOf("*/*")) },
        contact = { contact.launch(null) },
        permission = { names, action ->
            pending = action.name
            permissions.launch(names)
        },
    )
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // Leaving the app mid-recording throws the note away (rotation keeps it); playback pauses.
        controller.endVoiceOnLeaving(context.findActivity()?.isChangingConfigurations == true)
        controller.media.pause()
    }
    DisposableEffect(controller) {
        onDispose { controller.dispose(context.findActivity()?.isChangingConfigurations == true) }
    }
    return controller
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
