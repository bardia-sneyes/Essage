package com.essage.app.update

/** Why checking for, downloading or installing an update stopped. Each has its own message. */
sealed interface UpdateError {
    /** No network, or it dropped. */
    data object Offline : UpdateError

    /** GitHub's limit for unsigned-in requests (60 an hour per network); [retryAtMillis] when known. */
    data class RateLimited(val retryAtMillis: Long?) : UpdateError

    /** GitHub answered with an HTTP error. */
    data class Http(val code: Int) : UpdateError

    /** The release on GitHub doesn't have the shape Essage expects; nothing is downloaded from it. */
    data object BadRelease : UpdateError

    /** SHA256SUMS.txt has no line for the APK (or two that disagree). */
    data object NoChecksum : UpdateError

    /** The download's size or SHA-256 didn't match; it was deleted. */
    data object Corrupt : UpdateError

    /** The APK isn't Essage, isn't newer, or isn't signed with the release key; it was deleted. */
    data object NotGenuine : UpdateError

    /** Not enough room to save the download. */
    data object NoSpace : UpdateError

    /** Saving the download failed for another reason. */
    data object Storage : UpdateError

    /** The person turned down Android's install prompt. */
    data object InstallCancelled : UpdateError

    /** Android's installer refused, with its [status] (a PackageInstaller.STATUS_ code) and message. */
    data class InstallFailed(val status: Int, val message: String?) : UpdateError
}

/** An update step that failed for [error]. */
class UpdateException(val error: UpdateError, cause: Throwable? = null) : Exception(error.toString(), cause)
