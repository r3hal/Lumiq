package app.lumiq.aishot

import android.content.Context
import app.lumiq.BuildConfig

class AIShotConfig(context: Context) {
    init {
        context.applicationContext.deleteSharedPreferences("aishot")
    }

    fun geminiKey(): String? = BuildConfig.BUILT_IN_GEMINI_KEY.trim().ifEmpty { null }

    fun groqKey(): String? = BuildConfig.BUILT_IN_GROQ_KEY.trim().ifEmpty { null }

    val isConfigured: Boolean get() = geminiKey() != null
}
