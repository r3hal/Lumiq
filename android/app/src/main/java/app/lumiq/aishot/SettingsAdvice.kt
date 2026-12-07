package app.lumiq.aishot

import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Camera-settings advice for AI Shot on a camera whose exposure the app can set (a Sony over Wi-Fi).
 * The AI sees the view, what the photographer wants to shoot, and the values this camera, lens and mode
 * allow right now; it may only pick from those values. Mirrors Focal/AIShot/SettingsAdvice.swift and
 * ai-server/src/advice.js.
 */
enum class ShotIntent(val key: String, val label: String, val brief: String) {
    Auto("auto", "Auto", "Work out what the photo is about and set the camera for that."),
    Portrait("portrait", "Portrait", "A portrait: blurred background with a wide aperture, sharp eyes, natural skin tones."),
    Motion("motion", "Motion", "Something moving: a fast shutter speed (1/500 s or faster) to freeze it; raise ISO if needed."),
    Landscape("landscape", "Landscape", "A landscape: sharp from front to back (about f/8 to f/11) at the lowest clean ISO."),
    Night("night", "Night", "Low light, handheld: the widest aperture, a shutter speed that is still safe handheld (about 1/60 s), then raise ISO."),
    Detail("detail", "Detail", "A close-up detail: enough depth of field (about f/5.6 to f/8) and a shutter fast enough to avoid shake."),
}

enum class AdviceSetting(val key: String, val title: String) {
    Iso("iso", "ISO"),
    Aperture("aperture", "Aperture"),
    Shutter("shutter", "Shutter"),
    WhiteBalance("white_balance", "White balance"),
    Compensation("compensation", "Exposure"),
}

/** What the AI may choose from: the settings the app can change right now, each with its allowed values. */
data class SettingsContext(
    val intent: ShotIntent,
    /** The camera's exposure mode as it reports it, e.g. "Aperture" or "Program Auto". */
    val mode: String?,
    val current: Map<AdviceSetting, String>,
    /** Only settings the camera lets the app write now; values are exact camera tokens. */
    val options: Map<AdviceSetting, List<String>>,
    /** Settings the camera has but does not let the app change in this mode (e.g. aperture in Program Auto). */
    val locked: Set<AdviceSetting> = emptySet(),
)

data class SettingChange(val setting: AdviceSetting, val from: String?, val to: String) {
    val label get() = SettingsAdviceLogic.display(setting, to)
}

data class SettingsAdvice(
    val scene: String,
    val changes: List<SettingChange>,
    val why: String,
    /** Dial letter (M, A, S or P) when the current mode keeps a needed setting locked. */
    val modeHint: String?,
) {
    val isEmpty get() = changes.isEmpty() && modeHint == null
}

object SettingsAdviceLogic {
    val SCENES = listOf("portrait", "motion", "landscape", "night", "detail", "general")
    private val MODES = mapOf("M" to "Manual", "A" to "Aperture", "S" to "Shutter", "P" to "Program Auto")

    /** Added to the AI Shot prompt when the camera's settings can be set. */
    fun prompt(c: SettingsContext): String {
        val lines = StringBuilder()
        lines.append("\nThis view comes from a camera in exposure mode \"${c.mode ?: "unknown"}\". The photographer is shooting: ${c.intent.brief}\n")
        lines.append("Also recommend camera settings for this photo. Choose each value ONLY from its list (exact text). ")
        lines.append("Leave a setting out to keep it as it is; only change what helps.\n")
        for ((setting, values) in c.options) {
            val now = c.current[setting]?.let { " (now: $it)" } ?: ""
            lines.append("- ${setting.key}: ${values.joinToString(", ", "[", "]") { "\"$it\"" }}$now\n")
        }
        val locked = c.locked.filter { it !in c.options }
        if (locked.isNotEmpty()) {
            lines.append("These cannot be changed in the current mode: ${locked.joinToString { it.key }}. ")
            lines.append("If one of them matters for this photo, set \"mode\" to the dial letter that allows it (M, A, S or P); otherwise null.\n")
        }
        lines.append(
            "Add to the JSON: \"scene\": \"${SCENES.joinToString("|")}\", \"settings\": {${c.options.keys.joinToString(", ") { "\"${it.key}\": \"...\"" }}}, " +
                "\"mode\": null, \"why\": \"why these settings, max 12 words\"",
        )
        return lines.toString()
    }

    /** The advice in a model's (or the Lumiq server's) JSON answer, checked against what the camera allows. */
    fun parse(root: JSONObject, c: SettingsContext): SettingsAdvice? {
        val settings = root.optJSONObject("settings")
        val changes = mutableListOf<SettingChange>()
        if (settings != null) {
            for ((setting, options) in c.options) {
                if (!settings.has(setting.key) || settings.isNull(setting.key)) continue
                val value = match(setting, settings.opt(setting.key), options) ?: continue
                val now = c.current[setting]
                if (now != null && now == value) continue
                changes += SettingChange(setting, now, value)
            }
        }
        val letter = root.optString("mode", "").trim().uppercase(Locale.ROOT).takeIf { it in MODES }
        val modeHint = letter?.takeIf { !sameMode(it, c.mode) }
        val scene = root.optString("scene", "").trim().lowercase(Locale.ROOT).takeIf { it in SCENES } ?: "general"
        val why = AIShotLogic.clean(root.optString("why", ""), 90)
        val advice = SettingsAdvice(scene, changes, why, modeHint)
        return if (settings == null && letter == null) null else advice
    }

    private fun sameMode(letter: String, mode: String?): Boolean {
        val m = mode?.lowercase(Locale.ROOT) ?: return false
        return when (letter) {
            "M" -> m.startsWith("manual")
            "A" -> m.startsWith("aperture")
            "S" -> m.startsWith("shutter")
            "P" -> m.startsWith("program")
            else -> false
        }
    }

    /** The allowed value the AI meant, or null. Never returns anything outside [options]. */
    fun match(setting: AdviceSetting, raw: Any?, options: List<String>): String? {
        if (raw == null || options.isEmpty()) return null
        val text = raw.toString().trim()
        if (text.isEmpty()) return null
        options.firstOrNull { it == text }?.let { return it }
        return when (setting) {
            AdviceSetting.Compensation -> {
                val wanted = number(text) ?: return null
                options.mapNotNull { o -> number(o)?.let { o to it } }
                    .minByOrNull { abs(it.second - wanted) }?.takeIf { abs(it.second - wanted) < 0.2 }?.first
            }
            AdviceSetting.Aperture -> {
                val wanted = number(text.lowercase(Locale.ROOT).removePrefix("f/").removePrefix("f")) ?: return null
                options.firstOrNull { o -> number(o)?.let { abs(it - wanted) < 0.01 } == true }
            }
            else -> {
                val key = normalize(setting, text)
                options.firstOrNull { normalize(setting, it) == key }
            }
        }
    }

    private fun normalize(setting: AdviceSetting, text: String): String {
        var t = text.lowercase(Locale.ROOT).replace('″', '"').replace('”', '"').replace("''", "\"").replace(" ", "")
        when (setting) {
            AdviceSetting.Iso -> t = t.removePrefix("iso")
            AdviceSetting.Shutter -> { t = t.removeSuffix("sec").removeSuffix("s"); if (t.endsWith("\"")) t = t.dropLast(1) }
            else -> Unit
        }
        return t
    }

    private fun number(text: String): Double? = text.trim().removeSuffix("EV").removeSuffix("ev").trim().replace("+", "").toDoubleOrNull()

    /** How a value is shown to the photographer. */
    fun display(setting: AdviceSetting, value: String): String = when (setting) {
        AdviceSetting.Aperture -> "f/$value"
        AdviceSetting.Iso -> if (value.equals("auto", true)) "ISO auto" else "ISO $value"
        AdviceSetting.Shutter -> if (value.endsWith("\"")) value.dropLast(1) + " s" else "$value s"
        AdviceSetting.Compensation -> "${if (value.startsWith("-") || value.startsWith("+")) value else "+$value"} EV"
        AdviceSetting.WhiteBalance -> value
    }

    /** Exposure compensation as an allowed-value token. */
    fun evToken(ev: Double): String = String.format(Locale.US, "%+.1f", ev).let { if (it == "-0.0") "+0.0" else it }

    fun modeName(letter: String) = MODES[letter] ?: letter
}
