package com.nabd.ai

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * DuckDuckGo lite. The endpoint, the user agent and the parser all live here, so
 * changing the search source is a one-line edit.
 */
object Search {

    data class Item(val title: String, val url: String, val snippet: String)

    data class Result(val items: List<Item>, val error: String?)

    private const val ENDPOINT = "https://lite.duckduckgo.com/lite/?q="
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val ANCHOR = Regex(
        "<a[^>]*class=['\"][^'\"]*result-link[^'\"]*['\"][^>]*>(.*?)</a>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val HREF = Regex("href=['\"]([^'\"]+)['\"]")
    private val SNIPPET = Regex(
        "<td[^>]*class=['\"][^'\"]*result-snippet[^'\"]*['\"][^>]*>(.*?)</td>",
        RegexOption.DOT_MATCHES_ALL
    )

    fun search(query: String, limit: Int = 5): Result {
        return try {
            val conn = URL(ENDPOINT + URLEncoder.encode(query, "UTF-8")).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 25000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            conn.setRequestProperty("Accept-Language", "ar,en;q=0.8")
            val code = conn.responseCode
            if (code != 200) {
                Result(emptyList(), "HTTP " + code)
            } else {
                val html = conn.inputStream.use { it.bufferedReader().readText() }
                val items = parse(html, limit)
                if (items.isEmpty()) Result(emptyList(), "ما لقينا حتى نتيجة") else Result(items, null)
            }
        } catch (e: Exception) {
            Result(emptyList(), "تعذر الاتصال")
        }
    }

    fun parse(html: String, limit: Int): List<Item> {
        val snippets = SNIPPET.findAll(html).map { clean(it.groupValues[1]) }.toList()
        val out = ArrayList<Item>()
        for (match in ANCHOR.findAll(html)) {
            if (out.size >= limit) break
            val tag = match.groupValues[0]
            val href = HREF.find(tag)?.groupValues?.get(1).orEmpty()
            val title = clean(match.groupValues[1])
            if (href.isBlank() || title.isBlank()) continue
            out.add(Item(title, href, snippets.getOrElse(out.size) { "" }))
        }
        return out
    }

    private fun clean(raw: String): String = raw
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#x27;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
