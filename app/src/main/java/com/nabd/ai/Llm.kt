package com.nabd.ai

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Turns a request into one shell command.
 *
 * Default provider: the keyless OpenAI-compatible endpoint. If the user pasted a
 * Gemini key in settings, Gemini is used instead.
 */
object Llm {

    class LlmException(val arabic: String, val rateLimited: Boolean = false) : Exception(arabic)

    data class Result(val explain: String, val command: String?)

    /** OpenAI-compatible endpoints tried in order, no key and no account needed. */
    private val FREE_ENDPOINTS = listOf(
        "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions" to "Meta-Llama-3_3-70B-Instruct",
        "https://text.pollinations.ai/openai" to "openai"
    )
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    private val SYSTEM = """
        You turn a user request into ONE shell command, or a short bash script, for an Android phone running /system/bin/sh.
        The user writes in Moroccan Darija, Arabic, or English. Understand the intent and produce the command that does the job.
        Answer with a single JSON object and nothing else, no markdown, no code fences:
        {"command": "<the shell command or short script>", "explain": "<one short sentence in Moroccan Darija, in Arabic script, saying what it does>"}
        Keep command runnable by sh -c on Android. Join multi-line scripts with real newlines inside the string.
        explain is always one short sentence in Moroccan Darija using Arabic letters.
    """.trimIndent()

    fun ask(geminiKey: String, model: String, history: List<Pair<String, String>>, prompt: String): Result {
        val attempts = ArrayList<() -> String>()
        if (geminiKey.isNotBlank()) {
            attempts.add { callGemini(geminiKey, model, history, prompt) }
        }
        for (endpoint in FREE_ENDPOINTS) {
            attempts.add { callFree(endpoint.first, endpoint.second, history, prompt) }
        }

        var last: LlmException? = null
        for (attempt in attempts) {
            try {
                return parse(attempt())
            } catch (e: LlmException) {
                last = e
            } catch (e: Exception) {
                last = LlmException("وقع مشكل غير متوقع. عاود المحاولة.")
            }
        }
        val failure = last ?: LlmException("ما قدرناش نجيبو جواب. عاود المحاولة.")
        if (geminiKey.isNotBlank()) {
            throw LlmException(
                "ما قدرناش نجيبو جواب من Gemini ولا من السيرفر المجاني. " + failure.arabic,
                failure.rateLimited
            )
        }
        throw LlmException(
            "السيرفرات المجانية مشغولة دابا. عاود المحاولة، ولا زيد مفتاح Gemini فالإعدادات كحل أخير.",
            rateLimited = true
        )
    }

    // ---------- keyless default provider ----------

    private fun callFree(url: String, model: String, history: List<Pair<String, String>>, prompt: String): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", SYSTEM))
        for ((role, text) in history) {
            messages.put(JSONObject().put("role", openAiRole(role)).put("content", text))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))

        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)

        val res = post(url, body, null)
        if (res.first !in 200..299) {
            Log.w("nabd-llm", "free endpoint HTTP " + res.first)
            throw if (res.first == 429) {
                LlmException(
                    "السيرفر المجاني مشغول دابا (طلبات كثيرة). عاود المحاولة من بعد شوية، ولا زيد مفتاح Gemini فالإعدادات باش تخدم ديما.",
                    rateLimited = true
                )
            } else {
                LlmException(
                    "السيرفر المجاني ما جاوبش. عاود المحاولة، ولا زيد مفتاح Gemini فالإعدادات.",
                    rateLimited = true
                )
            }
        }
        val root = try {
            JSONObject(res.second)
        } catch (e: Exception) {
            throw LlmException("الرد ما كانش مفهوم. عاود المحاولة.", rateLimited = true)
        }
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            throw LlmException("الموديل ما رجعش جواب. عاود المحاولة.", rateLimited = true)
        }
        val content = choices.getJSONObject(0)
            .optJSONObject("message")
            ?.optString("content", "")
            .orEmpty()
        if (content.isBlank()) {
            throw LlmException("الموديل ما رجعش جواب. عاود المحاولة.", rateLimited = true)
        }
        return content
    }

    private fun openAiRole(role: String): String = if (role == "model") "assistant" else "user"

    // ---------- optional Gemini provider ----------

    private fun callGemini(key: String, model: String, history: List<Pair<String, String>>, prompt: String): String {
        val contents = JSONArray()
        for ((role, text) in history) {
            contents.put(
                JSONObject()
                    .put("role", if (role == "model") "model" else "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        )

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.2).put("responseMimeType", "application/json"))

        val name = model.ifBlank { Prefs.DEFAULT_MODEL }
        val res = post(GEMINI_BASE + name + ":generateContent", body, key)
        if (res.first !in 200..299) {
            Log.w("nabd-llm", "gemini HTTP " + res.first)
            val msg = when (res.first) {
                400 -> "الطلب ما تقبلش. يمكن المفتاح خاطي ولا اسم الموديل ماشي صحيح."
                401, 403 -> "مفتاح Gemini ما مقبولش. تحقق منو فالإعدادات."
                404 -> "الموديل ما لقيناهش. بدل اسم الموديل فالإعدادات."
                429 -> "وصلتي للحد ديال الطلبات فGemini. تسنى شوية وعاود."
                in 500..599 -> "سيرفر Gemini فيه مشكل دابا. عاود من بعد."
                else -> "خطأ من Gemini. عاود المحاولة."
            }
            throw LlmException(msg, rateLimited = res.first == 429)
        }
        val root = try {
            JSONObject(res.second)
        } catch (e: Exception) {
            throw LlmException("رد Gemini ما كانش مفهوم. عاود المحاولة.")
        }
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            throw LlmException("Gemini ما رجعش جواب. يمكن المحتوى تمنع. عاود صياغة الطلب.")
        }
        val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) {
            for (i in 0 until parts.length()) {
                sb.append(parts.getJSONObject(i).optString("text", ""))
            }
        }
        val text = sb.toString()
        if (text.isBlank()) throw LlmException("Gemini ما رجعش نص. عاود المحاولة.")
        return text
    }

    // ---------- shared ----------

    private fun post(urlStr: String, body: JSONObject, geminiKey: String?): Pair<Int, String> {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            if (geminiKey != null) conn.setRequestProperty("x-goog-api-key", geminiKey)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (e: Exception) {
            throw LlmException("تعذر الاتصال بالسيرفر. تحقق من الإنترنت وعاود المحاولة.", rateLimited = true)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(raw: String): Result {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```json").removePrefix("```").trim()
            val end = text.lastIndexOf("```")
            if (end >= 0) text = text.substring(0, end).trim()
        }
        val start = text.indexOf('{')
        val stop = text.lastIndexOf('}')
        if (start >= 0 && stop > start) text = text.substring(start, stop + 1)

        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw LlmException("الموديل رجع شي حاجة ما كانتش JSON. عاود المحاولة.")
        }
        val command = obj.optString("command", "").trim().ifEmpty { null }
        val explain = obj.optString("explain", "").trim()
        if (command == null && explain.isEmpty()) {
            throw LlmException("الموديل ما رجعش جواب مفهوم. عاود المحاولة.")
        }
        return Result(explain, command)
    }
}
