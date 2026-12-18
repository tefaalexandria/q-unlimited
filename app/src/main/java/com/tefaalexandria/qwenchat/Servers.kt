package com.tefaalexandria.qwenchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Finds a Hugging Face Space that actually answers, and keeps the choice.
 *
 * The community Space the app talks to is not ours: it has been renamed once
 * already and it runs one request at a time, so it can be busy for minutes.
 * Instead of dying when it stops answering, the app looks for another Space
 * that speaks the same Gradio chat API, tests it with a real message, and
 * moves to it.
 */
object ServerBus {
    /** Host currently used for every request, e.g. "name.hf.space". */
    val current = MutableStateFlow("")

    /** Human readable progress for the drawer row. */
    val status = MutableStateFlow("")

    val searching = MutableStateFlow(false)

    /** Hosts that answered the last search, newest first. */
    val found = MutableStateFlow<List<String>>(emptyList())
}

private const val HF_SPACE_SEARCH =
    "https://huggingface.co/api/spaces?search=qwen&limit=40&sort=likes&direction=-1"

private fun getText(url: String, timeoutMs: Int = 8_000): String? = try {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = timeoutMs
    conn.readTimeout = timeoutMs
    conn.setRequestProperty("Accept", "application/json")
    conn.inputStream.bufferedReader().use { it.readText() }
} catch (e: Exception) {
    null
}

/** Spaces whose info lists a chat endpoint this client knows how to call. */
private fun candidates(): List<String> {
    val listing = getText(HF_SPACE_SEARCH) ?: return emptyList()
    val ids = Regex("\"id\"\\s*:\\s*\"([^\"/]+/[^\"]+)\"")
        .findAll(listing)
        .map { it.groupValues[1] }
        .distinct()
        .toList()
    val hosts = ArrayList<String>()
    for (id in ids.take(25)) {
        val host = id.replace('/', '-').lowercase() + ".hf.space"
        if (host == ServerBus.current.value) continue
        val info = getText("https://$host/gradio_api/info", 6_000) ?: continue
        if (info.contains("\"/v2/chat\"") || info.contains("\"/chat\"")) hosts.add(host)
        if (hosts.size >= 6) break
    }
    return hosts
}

/** Sends a real message and reports whether any text came back. */
private fun answers(host: String, apiName: String = "/v2/chat"): Boolean {
  try {
    val conn = URL("https://$host/gradio_api/call$apiName").openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 20_000
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Content-Type", "application/json")
    val body = JSONObject().put("message", "hi").toString().toByteArray()
    conn.setFixedLengthStreamingMode(body.size)
    conn.outputStream.use { it.write(body) }
    if (conn.responseCode !in 200..299) return false
    val eventId = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        .optString("event_id")
    if (eventId.isBlank()) return false

    val stream = URL("https://$host/gradio_api/call$apiName/$eventId")
        .openConnection() as HttpURLConnection
    stream.connectTimeout = 10_000
    stream.readTimeout = 90_000
    stream.setRequestProperty("Accept", "text/event-stream")
    var sawText = false
    stream.inputStream.bufferedReader().useLines { lines ->
        for (line in lines) {
            if (line.startsWith("data:")) {
                val payload = line.removePrefix("data:").trim()
                if (payload.length > 6 && !payload.startsWith("null")) {
                    val text = try {
                        val arr = org.json.JSONArray(payload)
                        if (arr.length() > 0 && !arr.isNull(0)) arr.optString(0) else ""
                    } catch (e: Exception) {
                        ""
                    }
                    if (text.isNotBlank()) {
                        sawText = true
                        break
                    }
                }
            }
        }
    }
    return sawText
  } catch (e: Exception) {
    return false
  }
}

/** Tries the current server, then the discovered ones; returns the winner. */
suspend fun findWorkingServer(): String? = withContext(Dispatchers.IO) {
    ServerBus.searching.value = true
    try {
        val start = ServerBus.current.value.ifBlank { QwenApi.defaultHost() }
        ServerBus.status.value = "بجرّب السيرفر الحالي…"
        if (answers(start)) {
            ServerBus.status.value = "السيرفر الحالي شغال."
            return@withContext start
        }
        val list = candidates()
        if (list.isEmpty()) {
            ServerBus.status.value = "مفيش سيرفر بديل متاح دلوقتي."
            return@withContext null
        }
        val working = mutableListOf<String>()
        for ((index, host) in list.withIndex()) {
            ServerBus.status.value = "بجرّب سيرفر $host (${index + 1}/${list.size})…"
            if (answers(host)) {
                working.add(host)
                ServerBus.found.value = working.toList()
                ServerBus.status.value = "اتحوّلنا على $host"
                return@withContext host
            }
        }
        ServerBus.status.value = "جربت ${list.size} سيرفر ومفيش واحد رد."
        null
    } finally {
        ServerBus.searching.value = false
    }
}
