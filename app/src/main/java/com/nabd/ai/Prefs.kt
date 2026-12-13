package com.nabd.ai

import android.content.Context

class Prefs(context: Context) : ModelCache {

    private val sp = context.getSharedPreferences("nabd_prefs", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("gemini_key", "").orEmpty()
        set(value) {
            sp.edit().putString("gemini_key", value).apply()
        }

    // Off by default in the redesigned build: the app may show a command, but nothing runs
    // on its own until the user turns this on.
    var autoRun: Boolean
        get() = sp.getBoolean("auto_run", false)
        set(value) {
            sp.edit().putBoolean("auto_run", value).apply()
        }

    var model: String
        get() = sp.getString("gemini_model", DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL }
        set(value) {
            sp.edit().putString("gemini_model", value).apply()
        }

    var confirmDestructive: Boolean
        get() = sp.getBoolean("confirm_destructive", true)
        set(value) {
            sp.edit().putBoolean("confirm_destructive", value).apply()
        }

    var groqModel: String
        get() = sp.getString("groq_model", "").orEmpty()
        set(value) {
            sp.edit().putString("groq_model", value).apply()
        }

    /**
     * The redesigned build keeps automatic shell execution off. An install that already had it
     * on keeps that preference across an upgrade, so it is switched off exactly once, on the
     * first launch of this version, and the user can turn it back on afterwards.
     */
    fun resetAutoRunOnce() {
        if (sp.getBoolean("auto_run_reset_v17", false)) return
        sp.edit()
            .putBoolean("auto_run", false)
            .putBoolean("auto_run_reset_v17", true)
            .apply()
    }

    val usingGemini: Boolean
        get() = apiKey.isNotBlank()

    override fun groqModel(): String? = sp.getString("groq_cache", null)
    override fun saveGroqModel(id: String) {
        sp.edit().putString("groq_cache", id).apply()
    }

    override fun geminiModel(): String? = sp.getString("gemini_cache", null)
    override fun saveGeminiModel(id: String) {
        sp.edit().putString("gemini_cache", id).apply()
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
    }
}
