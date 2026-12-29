package com.essage.app.update

import org.json.JSONException
import org.json.JSONObject

/** One file attached to a GitHub release. [sha256] is GitHub's own digest of it, when it reports one. */
data class ReleaseAsset(
    val name: String,
    val size: Long,
    val downloadUrl: String,
    val sha256: String? = null,
)

/** A GitHub release, as `GET /repos/{owner}/{repo}/releases/latest` describes it. */
data class Release(
    val tag: String,
    val name: String,
    /** The release notes, in GitHub's Markdown. */
    val notes: String,
    val pageUrl: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>,
)

/** A release newer than the installed app, with the APK and the checksum file that vouches for it. */
data class UpdateOffer(
    val release: Release,
    val apk: ReleaseAsset,
    val checksums: ReleaseAsset,
    val versionName: String,
    val versionCode: Long,
)

object ReleaseJson {
    /** Reads a release; anything missing or of the wrong shape is a [UpdateError.BadRelease]. */
    fun parse(json: String): Release = try {
        val o = JSONObject(json)
        val assets = o.getJSONArray("assets")
        Release(
            tag = o.getString("tag_name"),
            name = (if (o.isNull("name")) "" else o.optString("name")).ifBlank { o.getString("tag_name") },
            notes = if (o.isNull("body")) "" else o.optString("body"),
            pageUrl = o.optString("html_url"),
            draft = o.optBoolean("draft", false),
            prerelease = o.optBoolean("prerelease", false),
            assets = (0 until assets.length()).map { i ->
                val a = assets.getJSONObject(i)
                ReleaseAsset(
                    name = a.getString("name"),
                    size = a.getLong("size"),
                    downloadUrl = a.getString("browser_download_url"),
                    sha256 = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
                )
            },
        )
    } catch (e: JSONException) {
        throw UpdateException(UpdateError.BadRelease, e)
    }
}

object UpdateOffers {
    /** The checksum file every release carries next to its APK. */
    const val CHECKSUMS = "SHA256SUMS.txt"

    private val APK_NAME = Regex("""^essage-([0-9][0-9A-Za-z.]{0,30})-([0-9]{1,10})\.apk$""")

    /** The version name and code in a release APK's name, `essage-<versionName>-<versionCode>.apk`. */
    fun parseApkName(name: String): Pair<String, Long>? {
        val match = APK_NAME.matchEntire(name) ?: return null
        return match.groupValues[1] to (match.groupValues[2].toLongOrNull() ?: return null)
    }

    /**
     * What [release] offers over the installed [installedVersionCode]: null when it is not newer, or
     * a draft or pre-release. A release that is newer but lacks exactly one APK or its checksum file,
     * or links them off GitHub over plain HTTP, is a [UpdateError.BadRelease].
     */
    fun offer(release: Release, installedVersionCode: Long): UpdateOffer? {
        if (release.draft || release.prerelease) return null
        val apks = release.assets.mapNotNull { asset -> parseApkName(asset.name)?.let { asset to it } }
        if (apks.isEmpty()) throw UpdateException(UpdateError.BadRelease)
        val newest = apks.maxBy { it.second.second }
        if (newest.second.second <= installedVersionCode) return null
        if (apks.count { it.second.second == newest.second.second } > 1) throw UpdateException(UpdateError.BadRelease)
        val checksums = release.assets.singleOrNull { it.name == CHECKSUMS } ?: throw UpdateException(UpdateError.NoChecksum)
        val apk = newest.first
        if (!apk.downloadUrl.startsWith("https://") || !checksums.downloadUrl.startsWith("https://")) {
            throw UpdateException(UpdateError.BadRelease)
        }
        if (apk.size <= 0 || apk.size > MAX_APK_BYTES) throw UpdateException(UpdateError.BadRelease)
        return UpdateOffer(release, apk, checksums, newest.second.first, newest.second.second)
    }

    /** Far above any real Essage APK; a bigger one is not what it claims to be. */
    const val MAX_APK_BYTES = 200L * 1024 * 1024
}

/** Reads `sha256sum` output: `<64 hex digits>  <file name>`, one file per line. */
object Sha256Sums {
    private val LINE = Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""")

    /** The digest listed for [fileName], in lower case; null when it is missing or listed twice differently. */
    fun expected(text: String, fileName: String): String? {
        val digests = text.lineSequence()
            .map { it.trim('\uFEFF', '\r') }
            .mapNotNull { LINE.matchEntire(it.trimEnd()) }
            .filter { it.groupValues[2].trim() == fileName }
            .map { it.groupValues[1].lowercase() }
            .toSet()
        return digests.singleOrNull()
    }
}

/** The release notes as Essage shows them: headings, bullets and paragraphs, without Markdown. */
sealed interface NoteBlock {
    val text: String

    data class Heading(override val text: String) : NoteBlock
    data class Bullet(override val text: String) : NoteBlock
    data class Paragraph(override val text: String) : NoteBlock
}

object ReleaseNotes {
    /**
     * The "what's new" part of [markdown]. It stops at the first table or at a "Verify" heading:
     * the checksums and certificate details that follow are for people checking by hand, and Essage
     * checks them itself.
     */
    fun blocks(markdown: String, maxBlocks: Int = 14): List<NoteBlock> {
        val out = mutableListOf<NoteBlock>()
        for (raw in markdown.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("|")) break
            val heading = HEADING.matchEntire(line)?.groupValues?.get(1)
                ?: BOLD_LINE.matchEntire(line)?.groupValues?.get(1)
            if (heading != null) {
                if (heading.contains("verify", ignoreCase = true)) break
                out += NoteBlock.Heading(inline(heading))
            } else {
                val bullet = BULLET.matchEntire(line)?.groupValues?.get(1)
                out += if (bullet != null) NoteBlock.Bullet(inline(bullet)) else NoteBlock.Paragraph(inline(line))
            }
            if (out.size >= maxBlocks) break
        }
        return out.filter { it.text.isNotBlank() }
    }

    /** Drops inline Markdown: images, link targets, emphasis and code marks. */
    private fun inline(text: String): String = text
        .replace(IMAGE, "")
        .replace(LINK) { it.groupValues[1] }
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")
        .trim()

    private val HEADING = Regex("""^#{1,6}\s+(.+?)\s*#*$""")
    private val BOLD_LINE = Regex("""^\*\*(.+?)\*\*:?$""")
    private val BULLET = Regex("""^[-*+]\s+(.+)$""")
    private val IMAGE = Regex("""!\[[^\]]*]\([^)]*\)""")
    private val LINK = Regex("""\[([^\]]*)]\([^)]*\)""")
}
