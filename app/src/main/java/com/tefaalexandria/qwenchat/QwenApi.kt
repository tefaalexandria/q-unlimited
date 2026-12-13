package com.tefaalexandria.qwenchat

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

class QwenException(message: String) : Exception(message)

/**
 * Client for the Qwen4 Hugging Face Space (Gradio queue API).
 * Step 1: POST /gradio_api/call/v2/chat {"message": ...} -> {"event_id": ...}
 * Step 2: GET  /gradio_api/call/chat/{event_id} -> SSE stream, final
 *         `data: ["<reply>", null]` payload carries the reply text.
 */
object QwenApi {
    private const val BASE = "https://wskwcwtjun-qwen4-35b-a3b.hf.space/gradio_api/call"

    fun submit(prompt: String): String {
        val conn = open("$BASE/v2/chat")
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("message", prompt).toString().toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(body.size)
        conn.outputStream.use { it.write(body) }
        val code = conn.responseCode
        val text = readAll(conn, code)
        if (code !in 200..299) {
            throw QwenException("السيرفر رد بخطأ ($code). جرّب تاني بعد شوية.")
        }
        val eventId = try {
            JSONObject(text).optString("event_id")
        } catch (e: Exception) { "" }
        if (eventId.isBlank()) throw QwenException("السيرفر ما بعتش رقم للطلب. جرّب تاني.")
        return eventId
    }

    /** Blocks reading the SSE stream until the final reply arrives. */
    fun awaitReply(eventId: String): String {
        val conn = open("$BASE/chat/$eventId")
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "text/event-stream")
        val code = conn.responseCode
        if (code !in 200..299) {
            readAll(conn, code)
            throw QwenException("السيرفر رد بخطأ ($code) أثناء انتظار الرد. جرّب تاني.")
        }
        var lastData: String? = null
        var sawError = false
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line!!.trim()
                when {
                    l.startsWith("event:") -> {
                        if (l.contains("error")) sawError = true
                    }
                    l.startsWith("data:") -> {
                        val payload = l.removePrefix("data:").trim()
                        if (payload.isNotEmpty() && payload != "null") lastData = payload
                    }
                }
            }
        }
        if (sawError && lastData == null) {
            throw QwenException("حصل خطأ عند السيرفر أثناء توليد الرد. جرّب تاني.")
        }
        val data = lastData ?: throw QwenException("الرد وصل فاضي. جرّب تاني.")
        val reply = try {
            val arr = JSONArray(data)
            if (arr.length() > 0 && !arr.isNull(0)) arr.optString(0) else ""
        } catch (e: Exception) {
            data
        }
        val cleaned = stripStats(reply).trim()
        if (cleaned.isEmpty()) throw QwenException("الرد وصل فاضي. جرّب تاني.")
        return cleaned
    }

    fun ask(prompt: String, onEventId: (String) -> Unit = {}): String {
        try {
            val eventId = submit(prompt)
            onEventId(eventId)
            return awaitReply(eventId)
        } catch (e: QwenException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw QwenException("الطلب خد وقت طويل قوي وانقطع. جرّب تاني، ولو السؤال طويل قصّره شوية.")
        } catch (e: UnknownHostException) {
            throw QwenException("مفيش اتصال بالإنترنت أو السيرفر مش متاح. اتأكد من النت وجرّب تاني.")
        } catch (e: Exception) {
            throw QwenException("حصلت مشكلة في الاتصال: ${e.message ?: "خطأ غير معروف"}. جرّب تاني.")
        }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 30_000
        conn.readTimeout = 10 * 60_000 // replies can take ~5 minutes
        conn.instanceFollowRedirects = true
        return conn
    }

    private fun readAll(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    /** Remove the trailing "*⚡ N tokens · T s · R tok/s*" stats block. */
    private fun stripStats(text: String): String {
        var t = text
        val stats = Regex("""(?s)\n*-{3,}\s*\n?\*[^*]*tokens[^*]*\*\s*$""")
        t = stats.replace(t, "")
        val stats2 = Regex("""(?s)\n?\*[^*]*tokens[^*]*tok/s[^*]*\*\s*$""")
        t = stats2.replace(t, "")
        return t
    }
}
