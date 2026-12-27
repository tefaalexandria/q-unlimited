package com.tefaalexandria.qwenchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Finds a Hugging Face Space that actually answers, and keeps the choice.
 *
 * The community Spaces the app talks to are not ours: they sleep, run out of
 * GPU quota, get renamed or turn into image/audio demos. So the app asks
 * Hugging Face several different questions, keeps a curated list of Spaces that
 * are known to speak the Gradio chat API, and only trusts a Space after it has
 * answered a real message.
 */
object ServerBus {
    /** Host currently used for every request, e.g. "name.hf.space". */
    val current = MutableStateFlow("")

    /** Human readable progress for the drawer row. */
    val status = MutableStateFlow("")

    val searching = MutableStateFlow(false)

    /** Hosts that answered the last search, newest first. */
    val found = MutableStateFlow<List<String>>(emptyList())

    /** host -> did it answer a real message the last time it was checked. */
    val alive = MutableStateFlow<Map<String, Boolean>>(emptyMap())
}

/**
 * One search term is not enough any more: "qwen" returns mostly image, video
 * and speech Spaces, so a single search finds almost no chat server. Each term
 * below is merged with the others, deduplicated, and only Gradio Spaces are
 * kept.
 */
private val SEARCHES = listOf(
    "qwen chat", "qwen", "chat", "chatbot", "assistant",
    "llm", "gemma", "deepseek", "mistral", "instruct"
)

/**
 * Curated fallback: Spaces that were serving the Gradio chat API when this list
 * was last checked. They are tried before a fresh search, so the app still has
 * somewhere to go when Hugging Face returns nothing usable.
 */
private val KNOWN_SPACES = listOf(
    "sandeshawate6055-qwen-q4-chat.hf.space",
    "sakalti-qwenchat.hf.space",
    "mxderncultxre-gemma4-31b-uncensored-assistant.hf.space",
    "huggingface-projects-gemma-4-12b-it.hf.space",
    "huggingface-projects-gemma-4-31b-it.hf.space",
    "huggingface-projects-gemma-4-e4b-it.hf.space",
    "huggingface-projects-gemma-4-26b-a4b-it.hf.space",
    "markpaulm-gemma-4-31b-it-abliterated.hf.space",
    "akhaliq-deepseek-v4-pro.hf.space",
    "akhaliq-apertus-8b-instruct-2509.hf.space",
    "darwinanim8or-mistral-chat.hf.space",
    "shampi-qwen-uncensored-chat.hf.space",
    "dima123e-deepseek-ai-deepseek-r1.hf.space",
    "denis6969-qwen-1-5b-chat.hf.space",
    "sitammeur-gemma-llamacpp.hf.space",
    "vinayhajare-mistraltalk.hf.space",
    "essentialai-rnj-1-instruct-space.hf.space",
    "limegreenpeper1-chat-qwen-qwen3-8-27b-fp8.hf.space"
)

private const val SEARCH_LIMIT = 60
private const val MAX_CANDIDATES = 120
private const val MAX_TESTS = 12

private fun getText(url: String, timeoutMs: Int = 10_000): String? = try {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = timeoutMs
    conn.readTimeout = timeoutMs
    conn.setRequestProperty("Accept", "application/json")
    conn.setRequestProperty("User-Agent", "Q-unlimited/1.20")
    conn.inputStream.bufferedReader().use { it.readText() }
} catch (e: Exception) {
    null
}

/** Hosts of the Gradio Spaces one search term returns, most liked first. */
private fun searchHosts(term: String): List<String> {
    val query = URLEncoder.encode(term, "UTF-8")
    val listing = getText(
        "https://huggingface.co/api/spaces?search=$query" +
            "&limit=$SEARCH_LIMIT&sort=likes&direction=-1&full=true"
    ) ?: return emptyList()
    val hosts = ArrayList<String>()
    try {
        val arr = JSONArray(listing)
        for (i in 0 until arr.length()) {
            val space = arr.optJSONObject(i) ?: continue
            if (space.optString("sdk") != "gradio") continue
            // The subdomain is not derived from the id: an owner can set both
            // separately, and guessing it is why dead hosts used to be tested.
            val sub = space.optString("subdomain").trim()
            if (sub.isBlank()) continue
            hosts.add(sub.lowercase() + ".hf.space")
        }
    } catch (e: Exception) {
        return emptyList()
    }
    return hosts
}

/** Every candidate host from every search term, deduplicated, current one first. */
private fun candidates(): List<String> {
    val merged = LinkedHashMap<String, Boolean>()
    for (term in SEARCHES) {
        for (host in searchHosts(term)) {
            merged[host] = true
            if (merged.size >= MAX_CANDIDATES) break
        }
        if (merged.size >= MAX_CANDIDATES) break
    }
    val skip = ServerBus.current.value
    return merged.keys.filter { it != skip }
}

/** Keeps only the hosts whose /gradio_api/info lists a chat endpoint. */
private fun chatCapable(hosts: List<String>): List<String> {
    if (hosts.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(8)
    return try {
        val tasks = hosts.map { host -> Callable { host to GradioChat.hasChat(host) } }
        pool.invokeAll(tasks).mapNotNull { future ->
            val pair = try {
                future.get()
            } catch (e: Exception) {
                null
            }
            if (pair != null && pair.second) pair.first else null
        }
    } finally {
        pool.shutdown()
    }
}

/** Sends a real message and reports whether any text came back. */
private fun answers(host: String): Boolean = try {
    val model = AiModel(
        id = host,
        name = host,
        family = "",
        host = host,
        kind = ModelKind.GRADIO
    )
    GradioChat.ask(model, "hi", {}, 45_000).isNotBlank()
} catch (e: Exception) {
    false
}

/** Tries the current server, then the curated list, then the discovered ones. */
suspend fun findWorkingServer(): String? = withContext(Dispatchers.IO) {
    ServerBus.searching.value = true
    try {
        val start = ServerBus.current.value.ifBlank { QwenApi.defaultHost() }
        ServerBus.status.value = "بجرّب السيرفر الحالي…"
        if (answers(start)) {
            ServerBus.alive.value = ServerBus.alive.value + (start to true)
            ServerBus.status.value = "السيرفر الحالي شغال."
            return@withContext start
        }
        ServerBus.alive.value = ServerBus.alive.value + (start to false)

        ServerBus.status.value = "بدوّر على سيرفرات شات…"
        val discovered = chatCapable(candidates())
        val ordered = (KNOWN_SPACES + discovered)
            .distinct()
            .filter { it != start }
            .take(MAX_TESTS)
        if (ordered.isEmpty()) {
            ServerBus.status.value = "مفيش سيرفر شات متاح دلوقتي."
            return@withContext null
        }
        val working = ArrayList<String>()
        for ((index, host) in ordered.withIndex()) {
            ServerBus.status.value = "بجرّب سيرفر $host (${index + 1}/${ordered.size})…"
            val ok = answers(host)
            ServerBus.alive.value = ServerBus.alive.value + (host to ok)
            if (ok) {
                working.add(host)
                ServerBus.found.value = working.toList()
                ServerBus.status.value = "اتحوّلنا على $host"
                return@withContext host
            }
        }
        ServerBus.status.value = "جربت ${ordered.size} سيرفر ومفيش واحد رد."
        null
    } finally {
        ServerBus.searching.value = false
    }
}
