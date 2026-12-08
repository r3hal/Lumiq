package app.lumiq.update

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class ReleaseAsset(
    val name: String,
    val size: Long,
    val downloadUrl: String,
    val digest: String?,
)

data class AvailableUpdate(
    val versionCode: Int,
    val versionName: String,
    val tag: String,
    val notes: String,
    val apk: ReleaseAsset,
    val checksum: ReleaseAsset?,
)

object UpdateLogic {
    const val APK_NAME = "Lumiq-android.apk"
    const val CHECKSUM_NAME = "$APK_NAME.sha256"

    private val tagPattern = Regex("^android-b(\\d{1,9})$")
    private val namePattern = Regex("^Lumiq (\\S+) \\(build \\d+\\)$")
    private val sha256Pattern = Regex("^[0-9a-f]{64}$")

    fun versionCodeFromTag(tag: String): Int? = tagPattern.matchEntire(tag.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun newestUpdate(json: String, currentVersionCode: Int): AvailableUpdate? {
        val releases = JSONArray(json)
        var best: AvailableUpdate? = null
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name")
            val code = versionCodeFromTag(tag) ?: continue
            if (code <= currentVersionCode || (best != null && code <= best.versionCode)) continue
            val assets = assets(release)
            val apk = assets.firstOrNull { it.name == APK_NAME } ?: continue
            best = AvailableUpdate(
                versionCode = code,
                versionName = namePattern.matchEntire(release.optString("name").trim())?.groupValues?.get(1) ?: "build $code",
                tag = tag,
                notes = release.optString("body").takeUnless { release.isNull("body") }.orEmpty().trim(),
                apk = apk,
                checksum = assets.firstOrNull { it.name == CHECKSUM_NAME },
            )
        }
        return best
    }

    private fun assets(release: JSONObject): List<ReleaseAsset> {
        val array = release.optJSONArray("assets") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val a = array.optJSONObject(i) ?: return@mapNotNull null
            val url = a.optString("browser_download_url")
            if (!url.startsWith("https://")) return@mapNotNull null
            ReleaseAsset(
                name = a.optString("name"),
                size = a.optLong("size", -1),
                downloadUrl = url,
                digest = if (a.isNull("digest")) null else a.optString("digest"),
            )
        }
    }

    fun sha256FromDigest(digest: String?): String? {
        val value = digest?.trim() ?: return null
        if (!value.startsWith("sha256:", ignoreCase = true)) return null
        return value.substring(7).lowercase(Locale.US).takeIf { sha256Pattern.matches(it) }
    }

    fun sha256FromChecksumFile(text: String): String? {
        val first = text.trim().lineSequence().firstOrNull()?.trim() ?: return null
        val hex = first.split(Regex("\\s+")).first().lowercase(Locale.US)
        return hex.takeIf { sha256Pattern.matches(it) }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
}
