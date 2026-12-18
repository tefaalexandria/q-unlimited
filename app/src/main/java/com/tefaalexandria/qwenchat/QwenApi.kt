package com.tefaalexandria.qwenchat

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

open class QwenException(message: String) : Exception(message)

/** Server explicitly lost/expired the queued request; safe to resubmit. */
class EventLostException(message: String) : QwenException(message)

/** Server closed the request without sending any text; safe to resubmit. */
class EmptyReplyException(message: String) : QwenException(message)

/** The user asked to stop generating. */
class StoppedException(message: String) : QwenException(message)

data class ReplyResult(val text: String, val tokens: Int)

/**
 * Client for the Qwen4 Hugging Face Space (Gradio queue API).
 * The /chat endpoint accepts ONLY a message: no max_tokens/temperature,
 * so the ~4096-token cap is server-side. v1.4 works around it with
 * auto-continue, and reconnects the SSE stream with the same event_id
 * instead of resubmitting the question.
 */
object QwenApi {
    /**
     * The Space id and its subdomain are two separate things: the owner can
     * rename either one and the hardcoded subdomain then stops resolving.
     * The subdomain is therefore read from the Hugging Face API once per
     * process, with the last known value as the fallback.
     */
    private const val SPACE_ID = "wskwcwtjun/Qwen4-35B-A3B"
    private const val FALLBACK_HOST = "wskwcwtjun-qwen4-35b-a3b.hf.space"
    private const val MAX_EMPTY_RETRIES = 2

    @Volatile private var resolvedHost: String? = null

    /** Set by the Stop button; checked while the reply streams in. */
    @Volatile var stopRequested: Boolean = false

    private fun base(): String = "https://${host()}/gradio_api/call"

    /** Last known host, used when nothing else is selected yet. */
    fun defaultHost(): String = FALLBACK_HOST

    private fun host(): String {
        ServerBus.current.value.takeIf { it.isNotBlank() }?.let { return it }
        resolvedHost?.let { return it }
        val found = try {
            val conn = URL("https://huggingface.co/api/spaces/$SPACE_ID")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 5_000
            conn.readTimeout = 5_000
            conn.setRequestProperty("Accept", "application/json")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            Regex("\"domain\"\\s*:\\s*\"([^\"]+\\.hf\\.space)\"")
                .find(text)?.groupValues?.get(1)
        } catch (e: Exception) {
            null
        }
        val h = found?.takeIf { it.isNotBlank() } ?: FALLBACK_HOST
        resolvedHost = h
        return h
    }
    private const val TOKEN_CAP = 4096
    private const val CAP_THRESHOLD = 4000
    private const val MAX_CONTINUATIONS = 3
    private const val MAX_RECONNECTS = 8

    fun submit(prompt: String): String {
        val conn = open("${base()}/v2/chat")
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
        if (ServerBus.current.value.isBlank()) ServerBus.current.value = host()
        return eventId
    }

    /**
     * Reads the SSE stream until the `complete` event. If the connection
     * drops mid-stream (MIUI network restriction, screen off, switch of
     * network), reconnects with the SAME event_id and backoff instead of
     * losing the reply or resubmitting the question. Partial text from
     * `generating` events is reported via onPartial so it can be saved.
     */
    fun awaitReply(eventId: String, onPartial: (String) -> Unit = {}): ReplyResult {
        var attempt = 0
        var lastPartial = ""
        while (true) {
            try {
                return readStream(eventId) { partial ->
                    if (partial.length > lastPartial.length) {
                        lastPartial = partial
                        onPartial(partial)
                    }
                }
            } catch (e: EventLostException) {
                throw e
            } catch (e: QwenException) {
                throw e
            } catch (e: Exception) {
                attempt++
                if (attempt > MAX_RECONNECTS) {
                    throw QwenException(
                        "الاتصال وقع كذا مرة والرد ما كملش. جرّب تاني، واتأكد إن التطبيق مستثنى من توفير البطارية."
                    )
                }
                val backoffMs = minOf(30_000L, 3_000L shl (attempt - 1))
                Thread.sleep(backoffMs)
            }
        }
    }

    private fun readStream(eventId: String, onPartial: (String) -> Unit): ReplyResult {
        val conn = open("${base()}/chat/$eventId")
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "text/event-stream")
        val code = conn.responseCode
        if (code == 404) {
            readAll(conn, code)
            throw EventLostException("الطلب القديم ضاع من السيرفر.")
        }
        if (code !in 200..299) {
            readAll(conn, code)
            throw QwenException("السيرفر رد بخطأ ($code) أثناء انتظار الرد. جرّب تاني.")
        }
        var lastData: String? = null
        var currentEvent = ""
        var sawComplete = false
        var sawError = false
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                if (stopRequested) throw StoppedException("اتوقف بناءً على طلبك.")
                val l = line!!.trim()
                when {
                    l.startsWith("event:") -> {
                        currentEvent = l.removePrefix("event:").trim()
                        if (currentEvent.contains("error")) sawError = true
                        if (currentEvent.contains("complete")) sawComplete = true
                    }
                    l.startsWith("data:") -> {
                        val payload = l.removePrefix("data:").trim()
                        // The Space answers a lost/expired event with
                        // `event: error` and the text "404: Not Found"
                        // instead of an HTTP 404. Treat it as lost so the
                        // caller resubmits instead of reconnecting forever.
                        if (currentEvent.contains("error") && payload.contains("404")) {
                            throw EventLostException("الطلب القديم ضاع من السيرفر.")
                        }
                        if (payload.isNotEmpty() && payload != "null") {
                            lastData = payload
                            if (currentEvent.contains("generating")) {
                                extractText(payload)?.let { onPartial(stripStats(it).trim()) }
                            }
                        }
                    }
                }
            }
        }
        if (!sawComplete) {
            // Stream ended without completion: connection dropped.
            // Signal reconnect (handled by awaitReply) unless server errored.
            if (sawError && lastData == null) {
                throw QwenException("حصل خطأ عند السيرفر أثناء توليد الرد. جرّب تاني.")
            }
            throw java.io.IOException("stream ended before complete")
        }
        val data = lastData ?: throw EmptyReplyException("الرد وصل فاضي. جرّب تاني.")
        val reply = extractText(data) ?: data
        val tokens = parseTokens(reply)
        val cleaned = stripStats(reply).trim()
        if (cleaned.isEmpty()) throw EmptyReplyException("الرد وصل فاضي. جرّب تاني.")
        return ReplyResult(cleaned, tokens)
    }

    private fun extractText(data: String): String? = try {
        val arr = JSONArray(data)
        if (arr.length() > 0 && !arr.isNull(0)) arr.optString(0) else null
    } catch (e: Exception) {
        null
    }

    /** Token count from the trailing stats block, e.g. "*⚡ 4096 tokens · 210 s · 19 tok/s*". */
    private fun parseTokens(text: String): Int {
        val m = Regex("""(\d[\d,]*)\s*tokens""").findAll(text).lastOrNull() ?: return 0
        return m.groupValues[1].replace(",", "").toIntOrNull() ?: 0
    }

    /**
     * Full ask with auto-continue: when a reply hits the server token cap,
     * ask the model to continue from where it stopped and stitch the parts
     * into one message.
     */
    fun askFull(
        prompt: String,
        onEventId: (String) -> Unit = {},
        onPartial: (String) -> Unit = {}
    ): String {
        var attempt = 0
        while (true) {
            try {
                return askOnce(prompt, onEventId, onPartial)
            } catch (e: EmptyReplyException) {
                // The Space runs one request at a time on CPU; under load it
                // closes a queued request with no text. Retry a couple of
                // times before showing an error.
                if (attempt >= MAX_EMPTY_RETRIES) throw e
                attempt++
                Thread.sleep(4_000L * attempt)
            }
        }
    }

    private fun askOnce(
        prompt: String,
        onEventId: (String) -> Unit,
        onPartial: (String) -> Unit
    ): String {
        try {
            var eventId = submit(prompt)
            onEventId(eventId)
            var result = awaitReply(eventId, onPartial)
            val full = StringBuilder(result.text)
            var continuations = 0
            while (result.tokens >= CAP_THRESHOLD && continuations < MAX_CONTINUATIONS) {
                continuations++
                val tail = full.toString().takeLast(2000)
                val continuePrompt =
                    "ده آخر جزء من ردك اللي فات واتقطع عشان وصل لحد الطول:\n" +
                    "---\n" + tail + "\n---\n" +
                    "كمّل الرد من حيث وقفت بالظبط، من غير ما تعيد أي جزء اتكتب قبل كده، " +
                    "ومن غير مقدمات. ابدأ التكملة مباشرة."
                eventId = submit(continuePrompt)
                onEventId(eventId)
                val base = full.toString()
                result = awaitReply(eventId) { partial ->
                    onPartial(base + "\n" + partial)
                }
                full.append("\n").append(result.text)
            }
            return full.toString().trim()
        } catch (e: QwenException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw QwenException("الطلب خد وقت طويل قوي وانقطع. جرّب تاني، ولو السؤال طويل قصّره شوية.")
        } catch (e: UnknownHostException) {
            resolvedHost = null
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
