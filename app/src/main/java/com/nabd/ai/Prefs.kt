package com.nabd.ai

import android.content.Context

class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("nabd_prefs", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("gemini_key", "").orEmpty()
        set(value) {
            sp.edit().putString("gemini_key", value).apply()
        }

    var autoRun: Boolean
        get() = sp.getBoolean("auto_run", true)
        set(value) {
            sp.edit().putBoolean("auto_run", value).apply()
        }

    var model: String
        get() = sp.getString("gemini_model", DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL }
        set(value) {
            sp.edit().putString("gemini_model", value).apply()
        }

    var groqModel: String
        get() = sp.getString("groq_model", "").orEmpty()
        set(value) {
            sp.edit().putString("groq_model", value).apply()
        }

    val usingGemini: Boolean
        get() = apiKey.isNotBlank()

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
    }
}
