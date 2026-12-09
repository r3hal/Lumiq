package app.lumiq.aishot

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiq.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

enum class ShotOutcome(val wire: String) {
    Taken("taken"),
    NewShot("new_shot"),
    Cancelled("cancelled"),
    Lost("lost"),
}

data class ShotResult(
    val model: String,
    val technique: String,
    val subject: String,
    val aiZoom: Double,
    val startZoom: Double,
    val crop: Double,
    val aspect: Double,
    val outcome: ShotOutcome,
    val reachedReady: Boolean,
    val secondsToReady: Double?,
    val userZoom: Double?,
)

object LearningLogic {
    fun feedbackJson(result: ShotResult, session: String, app: String): String = JSONObject()
        .put("session", session)
        .put("model", result.model.take(40))
        .put("technique", result.technique)
        .put("subject", result.subject.take(60))
        .put("aiZoom", round(result.aiZoom))
        .put("startZoom", round(result.startZoom))
        .put("crop", round(result.crop))
        .put("aspect", round(result.aspect))
        .put("outcome", result.outcome.wire)
        .put("reachedReady", result.reachedReady)
        .apply { result.secondsToReady?.let { put("secondsToReady", round(it)) } }
        .apply { result.userZoom?.let { put("userZoom", round(it)) } }
        .put("app", app.take(24))
        .toString()

    fun parseGuidance(body: String): List<String> {
        val array = runCatching { JSONObject(body).optJSONArray("guidance") }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optString(i).replace(Regex("[\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(160).ifEmpty { null }
        }.take(5)
    }

    private fun round(v: Double) = String.format(Locale.US, "%.3f", v).toDouble()
}

class AIShotLearning(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("learning", Context.MODE_PRIVATE)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val base = BuildConfig.LEARNING_URL.trimEnd('/')
    private val session = UUID.randomUUID().toString()

    val isAvailable: Boolean get() = base.startsWith("https://")

    var consent by mutableStateOf(if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else null); private set
    val needsConsent: Boolean get() = isAvailable && consent == null

    @Volatile var guidance: List<String> = emptyList(); private set

    fun updateConsent(value: Boolean) {
        consent = value
        prefs.edit().putBoolean(KEY, value).apply()
    }

    fun refreshGuidance() {
        if (!isAvailable) return
        io.launch {
            runCatching {
                val c = app.lumiq.net.InternetRoute.open(URL("$base/v1/guidance"))
                c.connectTimeout = 6_000; c.readTimeout = 8_000
                try {
                    if (c.responseCode == 200) guidance = LearningLogic.parseGuidance(c.inputStream.bufferedReader().use { it.readText() })
                } finally { c.disconnect() }
            }
        }
    }

    fun report(result: ShotResult) {
        if (!isAvailable || consent != true) return
        val body = LearningLogic.feedbackJson(result, session, BuildConfig.VERSION_NAME)
        io.launch {
            runCatching {
                val c = app.lumiq.net.InternetRoute.open(URL("$base/v1/feedback"))
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 6_000; c.readTimeout = 8_000
                c.setRequestProperty("Content-Type", "application/json")
                try {
                    c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    c.responseCode
                } finally { c.disconnect() }
            }
        }
    }

    fun dispose() = io.cancel()

    private companion object {
        const val KEY = "aiShot.shareResults"
    }
}
