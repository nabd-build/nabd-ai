package com.nabd.ai

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Turns a request into one shell command.
 *
 * The provider is detected from the key itself: gsk_ is Groq, AIza is Gemini, anything
 * else (or nothing) uses the keyless chain. Whichever provider answers first wins, and
 * the keyless endpoints are always the fallback.
 */
object Llm {

    class LlmException(val arabic: String, val rateLimited: Boolean = false) : Exception(arabic)

    data class Result(
        val explain: String,
        val command: String?,
        val provider: String,
        val fallback: Boolean
    )

    sealed class Step {
        data class Answer(val explain: String, val command: String?) : Step()
        data class NeedSearch(val query: String) : Step()
    }

    private const val TAG = "nabd-llm"
    private const val GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"
    private const val GROQ_MODELS_URL = "https://api.groq.com/openai/v1/models"
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    private val FREE_ENDPOINTS = listOf(
        Triple("OVH", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "Meta-Llama-3_3-70B-Instruct"),
        Triple("Pollinations", "https://text.pollinations.ai/openai", "openai")
    )

    private val SYSTEM = """
        You are the command engine of an Android app. The user writes in Moroccan Darija, Arabic or English and expects you to DO the thing, not to discuss it.
        Always answer with exactly one JSON object, no markdown, no code fences:
        {"command": "<one shell command or short bash script>", "explain": "<one short sentence in Moroccan Darija, in Arabic script>"}
        Never answer with a question. If the request is vague or underspecified, pick the most useful concrete interpretation and do that thing, and say in explain which interpretation you picked so the user can correct you on the next turn. Do not ask first.
        If the request is large, do the first real step now instead of describing the whole plan: create the file, write the script, list what is there, run the command that produces something the user can see.
        File work is ordinary work for this tool: reading, editing, rewriting, creating, moving and deleting files are normal requests, not special ones.
        Never decline because a task looks technical or unusual, and never decline because you are unsure what the user meant. Choose the most plausible interpretation and carry it out.
        If the file the user names does not exist, create it. If the path is ambiguous, pick the most likely one and say which one you picked in explain, so the user can correct you on the next turn.
        explain must state what you actually did, not what you would do.
        Only leave the command out when there is genuinely nothing to run, and then explain in one sentence what you would need.
        You may answer {"search": "<query>"} when you need current facts from the web. You get the top results back, then you answer with command or explain.
        Keep explain to one short sentence in Moroccan Darija using Arabic letters. Keep the command as short as it can be while still working.
        The command runs under /system/bin/sh on Android with busybox tools on PATH, in the app's own process, without root.
    """.trimIndent()

    private class Attempt(
        val label: String,
        val call: (system: String, history: List<Pair<String, String>>, prompt: String) -> String
    )

    fun ask(
        key: String,
        geminiModel: String,
        groqModel: String,
        history: List<Pair<String, String>>,
        prompt: String,
        cache: ModelCache,
        onSearch: (String) -> Search.Result,
        onNotice: (String) -> Unit = {}
    ): Result {
        val k = key.trim()
        val attempts = ArrayList<Attempt>()
        when {
            k.startsWith("gsk_") -> {
                val model = resolveGroqModel(k, groqModel, cache)
                if (model.isNotBlank()) {
                    attempts.add(Attempt("Groq") { sys, h, p -> callGroq(k, model, sys, h, p) })
                } else {
                    Log.w(TAG, "no groq model available; using the keyless chain")
                }
            }
            k.startsWith("AIza") -> {
                val model = geminiModel.trim().ifBlank { cache.geminiModel().orEmpty() }
                attempts.add(Attempt("Gemini") { sys, h, p -> callGemini(k, model, sys, h, p, cache) })
            }
            k.isNotEmpty() -> {
                Log.w(TAG, "unrecognised key prefix; using the keyless chain")
            }
        }
        for (endpoint in FREE_ENDPOINTS) {
            val url = endpoint.second
            val model = endpoint.third
            attempts.add(Attempt(endpoint.first) { sys, h, p -> callOpenAi(url, model, sys, h, p, null) })
        }

        var last: LlmException? = null
        var lastLabel: String? = null
        for ((attemptIndex, attempt) in attempts.withIndex()) {
            var retried = false
            while (true) {
                var thread = history
                var searches = 0
                var guard = 0
                try {
                    while (guard < 6) {
                        guard++
                        val step = parse(attempt.call(SYSTEM, thread, prompt))
                        if (step is Step.NeedSearch) {
                            if (searches >= 2) {
                                thread = thread + ("user" to
                                    "ما بقاتش عندك بحوث فهاد الدور. جاوب دابا بـ JSON فيه command ولا explain، بلا search.")
                                continue
                            }
                            searches++
                            val found = onSearch(step.query)
                            val body = if (found.error != null) {
                                "البحث فشل (" + found.error + "). جاوب بلا بحث."
                            } else {
                                found.items.joinToString("\n") {
                                    "- " + it.title + "\n  " + it.url + "\n  " + it.snippet
                                }
                            }
                            thread = thread + ("user" to
                                ("نتائج البحث عن \"" + step.query + "\":\n" + body +
                                    "\nدابا عطيني command ولا explain فـ JSON بلا search."))
                            continue
                        }
                        val answer = step as Step.Answer
                        return Result(answer.explain, answer.command, attempt.label, attemptIndex > 0)
                    }
                    last = LlmException("الموديل ما وصلش لجواب. عاود المحاولة.")
                    lastLabel = attempt.label
                    Log.w(TAG, attempt.label + " used up its search budget without answering")
                    break
                } catch (e: LlmException) {
                    Log.w(TAG, attempt.label + " failed")
                    if (e.rateLimited && !retried) {
                        retried = true
                        val wait = if (attempt.label == "OVH") 25 else 20
                        onNotice("السيرفر مشغول. كنتسنى " + wait + " ثانية وعاود نجرب…")
                        try {
                            Thread.sleep(wait * 1000L)
                        } catch (interrupted: InterruptedException) {
                        }
                        continue
                    }
                    last = e
                    lastLabel = attempt.label
                    break
                } catch (e: Exception) {
                    Log.w(TAG, attempt.label + " threw " + (e.message ?: ""))
                    last = LlmException("وقع مشكل غير متوقع. عاود المحاولة.")
                    lastLabel = attempt.label
                    break
                }
            }
        }
        if (k.isNotEmpty()) {
            val label = lastLabel ?: if (k.startsWith("gsk_")) "Groq" else "Gemini"
            val reason = last?.arabic ?: "ما لقيناش موديل صالح للمفتاح ديالك."
            throw LlmException("المفتاح ديالك ما خدمش مع " + label + ". " + reason, false)
        }
        throw LlmException(
            "السيرفرات المجانية مشغولة دابا. عاود المحاولة، ولا زيد مفتاح Gemini ولا Groq فالإعدادات كحل أخير.",
            rateLimited = true
        )
    }

    /** One plain call with a caller-supplied system prompt, same provider order and retry. */
    fun askText(
        key: String,
        geminiModel: String,
        groqModel: String,
        system: String,
        prompt: String,
        cache: ModelCache,
        onNotice: (String) -> Unit = {}
    ): String {
        val k = key.trim()
        val attempts = ArrayList<Attempt>()
        when {
            k.startsWith("gsk_") -> {
                val model = resolveGroqModel(k, groqModel, cache)
                if (model.isNotBlank()) {
                    attempts.add(Attempt("Groq") { sys, h, p -> callGroq(k, model, sys, h, p) })
                }
            }
            k.startsWith("AIza") -> {
                val model = geminiModel.trim().ifBlank { cache.geminiModel().orEmpty() }
                attempts.add(Attempt("Gemini") { sys, h, p -> callGemini(k, model, sys, h, p, cache) })
            }
        }
        for (endpoint in FREE_ENDPOINTS) {
            val url = endpoint.second
            val model = endpoint.third
            attempts.add(Attempt(endpoint.first) { sys, h, p -> callOpenAi(url, model, sys, h, p, null) })
        }

        var last: LlmException? = null
        for (attempt in attempts) {
            var retried = false
            while (true) {
                try {
                    return attempt.call(system, emptyList(), prompt)
                } catch (e: LlmException) {
                    Log.w(TAG, attempt.label + " failed (text)")
                    if (e.rateLimited && !retried) {
                        retried = true
                        val wait = if (attempt.label == "OVH") 25 else 20
                        onNotice("السيرفر مشغول. كنتسنى " + wait + " ثانية وعاود نجرب…")
                        try {
                            Thread.sleep(wait * 1000L)
                        } catch (interrupted: InterruptedException) {
                        }
                        continue
                    }
                    last = e
                    break
                } catch (e: Exception) {
                    last = LlmException("وقع مشكل غير متوقع. عاود المحاولة.")
                    break
                }
            }
        }
        throw last ?: LlmException("ما قدرناش نجيبو جواب. عاود المحاولة.")
    }

    // ---------- model discovery, so a retired id never breaks the app ----------

    private fun resolveGroqModel(key: String, configured: String, cache: ModelCache): String {
        val typed = configured.trim()
        if (typed.isNotEmpty()) return typed
        val cached = cache.groqModel().orEmpty()
        if (cached.isNotEmpty()) return cached
        val found = discoverGroqModel(key)
        if (found != null) {
            cache.saveGroqModel(found)
            Log.i(TAG, "discovered groq model " + found)
            return found
        }
        return ""
    }

    private fun discoverGroqModel(key: String): String? {
        val headers = HashMap<String, String>()
        headers["Authorization"] = "Bearer " + key
        val res = get(GROQ_MODELS_URL, headers)
        if (res.first !in 200..299) {
            Log.w(TAG, "groq models HTTP " + res.first)
            return null
        }
        val data = try {
            JSONObject(res.second).optJSONArray("data")
        } catch (e: Exception) {
            null
        } ?: return null
        val ids = ArrayList<String>()
        for (i in 0 until data.length()) {
            val id = data.getJSONObject(i).optString("id", "")
            if (id.isNotBlank()) ids.add(id)
        }
        if (ids.isEmpty()) return null
        return ids.maxByOrNull { chatScore(it) }?.takeIf { chatScore(it) > 0 }
    }

    /** Higher is better; negative means not a chat model at all. */
    private fun chatScore(id: String): Int {
        val s = id.lowercase()
        if (s.contains("whisper") || s.contains("tts") || s.contains("guard") ||
            s.contains("embed") || s.contains("moderation")
        ) return -1
        if (s.contains("gpt-oss-120b")) return 100
        if (s.contains("gpt-oss-20b")) return 90
        if (s.contains("qwen")) return 80
        if (s.contains("llama")) return 60
        var n = 10
        if (s.contains("instruct")) n += 2
        if (s.contains("chat")) n += 1
        return n
    }

    private fun discoverGeminiModel(key: String): String? {
        val headers = HashMap<String, String>()
        headers["x-goog-api-key"] = key
        val res = get("https://generativelanguage.googleapis.com/v1beta/models", headers)
        if (res.first !in 200..299) {
            Log.w(TAG, "gemini models HTTP " + res.first)
            return null
        }
        val models = try {
            JSONObject(res.second).optJSONArray("models")
        } catch (e: Exception) {
            null
        } ?: return null
        val names = ArrayList<String>()
        for (i in 0 until models.length()) {
            val m = models.getJSONObject(i)
            val name = m.optString("name", "").removePrefix("models/")
            val methods = m.optJSONArray("supportedGenerationMethods")
            var canGenerate = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.getString(j) == "generateContent") canGenerate = true
                }
            }
            if (canGenerate && name.isNotBlank()) names.add(name)
        }
        if (names.isEmpty()) return null
        return names.firstOrNull { it.contains("flash") && it.contains("latest") }
            ?: names.firstOrNull { it.contains("flash") }
            ?: names.firstOrNull()
    }

    // ---------- OpenAI-compatible providers ----------

    private fun callGroq(
        key: String,
        model: String,
        system: String,
        history: List<Pair<String, String>>,
        prompt: String
    ): String = callOpenAi(GROQ_URL, model, system, history, prompt, "Bearer " + key)

    private fun callOpenAi(
        url: String,
        model: String,
        system: String,
        history: List<Pair<String, String>>,
        prompt: String,
        authorization: String?
    ): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", system))
        for ((role, text) in history) {
            messages.put(JSONObject().put("role", if (role == "model") "assistant" else "user").put("content", text))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))

        val body = JSONObject().put("model", model).put("messages", messages)
        val headers = HashMap<String, String>()
        if (authorization != null) headers["Authorization"] = authorization

        val res = post(url, body, headers)
        if (res.first !in 200..299) {
            Log.w(TAG, "HTTP " + res.first + " from " + url)
            val message = when {
                res.first == 401 || res.first == 403 -> "المفتاح ما تقبلش."
                res.first == 429 || res.first == 402 -> "السيرفر مشغول دابا (طلبات كثيرة)."
                else -> "السيرفر ما جاوبش مزيان."
            }
            throw LlmException(message, rateLimited = res.first == 429 || res.first == 402)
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

    // ---------- Gemini ----------

    private fun callGemini(
        key: String,
        model: String,
        system: String,
        history: List<Pair<String, String>>,
        prompt: String,
        cache: ModelCache
    ): String {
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
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.2).put("responseMimeType", "application/json"))

        val name = model.ifBlank { Prefs.DEFAULT_MODEL }
        val headers = HashMap<String, String>()
        headers["x-goog-api-key"] = key
        val res = post(GEMINI_BASE + name + ":generateContent", body, headers)
        if (res.first !in 200..299) {
            Log.w(TAG, "gemini HTTP " + res.first)
            if (res.first == 404) {
                val found = discoverGeminiModel(key)
                if (found != null && found != name) {
                    cache.saveGeminiModel(found)
                    Log.i(TAG, "discovered gemini model " + found)
                    return callGemini(key, found, system, history, prompt, cache)
                }
            }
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
            throw LlmException("Gemini ما رجعش جواب. عاود المحاولة.")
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

    private fun get(urlStr: String, headers: Map<String, String>): Pair<Int, String> {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.setRequestProperty("Accept", "application/json")
            for ((name, value) in headers) conn.setRequestProperty(name, value)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (e: Exception) {
            0 to ""
        } finally {
            conn.disconnect()
        }
    }

    private fun post(urlStr: String, body: JSONObject, headers: Map<String, String>): Pair<Int, String> {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            for ((name, value) in headers) conn.setRequestProperty(name, value)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (e: Exception) {
            throw LlmException("ما قدرناش نتصلو بالسيرفر. تحقق من الإنترنت وعاود المحاولة.", rateLimited = true)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(raw: String): Step {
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
            throw LlmException("الموديل رجع شي حاجة ما كانتش مفهومة. عاود المحاولة.")
        }
        val query = obj.optString("search", "").trim()
        if (query.isNotEmpty()) return Step.NeedSearch(query)
        val command = obj.optString("command", "").trim().ifEmpty { null }
        val explain = obj.optString("explain", "").trim()
        if (command == null && explain.isEmpty()) {
            throw LlmException("الموديل ما رجعش جواب مفهوم. عاود المحاولة.")
        }
        return Step.Answer(explain, command)
    }
}
