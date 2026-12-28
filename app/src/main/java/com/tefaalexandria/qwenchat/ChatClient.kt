package com.tefaalexandria.qwenchat

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * One client for every model in the catalog, whatever wire format its Space
 * speaks: the OpenAI chat-completions API for llama.cpp servers, and the
 * Gradio queue API for the demos. Replies stream, so the UI can show text as
 * it arrives.
 */
object ChatClient {

    /** False for a model whose provider needs a key the user has not entered. */
    fun usable(model: AiModel): Boolean =
        model.keyProvider == null || ProviderKeys.has(model.keyProvider)

    /** The key for this model: a built-in anonymous one, or the user's own. */
    private fun keyFor(model: AiModel): String? =
        model.apiKey ?: ProviderKeys.key(model.keyProvider)

    /** How many times one model is asked before the app gives up on it. */
    private const val ATTEMPTS = 3

    /**
     * Asks a model, and does not take a bad answer lying down: an empty body, a
     * dropped connection or a hung request is retried a couple of times with a
     * short backoff before the failure reaches the screen. A reply that is only
     * whitespace counts as a failure, which is what the servers behind these
     * Spaces send when their queue drops a request.
     */
    fun ask(model: AiModel, prompt: String, onPartial: (String) -> Unit = {}): String {
        var last: Exception? = null
        for (attempt in 1..ATTEMPTS) {
            try {
                val text = askOnce(model, prompt, onPartial)
                if (text.isNotBlank()) return text
                last = EmptyReplyException("الرد وصل فاضي. جرّب تاني.")
            } catch (e: StoppedException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
            // Clear whatever half-answer the failed attempt left on screen.
            onPartial("")
            if (attempt < ATTEMPTS) {
                // AI Horde answers a burst with 429 ("2 per 1 second"); give it
                // room instead of burning the attempts in a second.
                val rateLimited = last?.message?.contains("(429)") == true
                Thread.sleep(if (rateLimited) 2_500L * attempt else 700L * attempt)
            }
        }
        throw last ?: EmptyReplyException("الرد وصل فاضي. جرّب تاني.")
    }

    /**
     * The order a request walks when a model refuses or dies: the chosen model
     * first, then the other models with the providers interleaved, uncensored
     * before censored, so one dead provider never leaves the app with nothing.
     */
    fun failoverChain(start: AiModel): List<AiModel> {
        // A provider whose key the user has not entered is not a fallback: it
        // would only ever answer 401.
        val uncensored = ModelCatalog.all.filter { !it.censored && it.id != start.id && usable(it) }
        val censored = ModelCatalog.all.filter { it.censored && it.id != start.id && usable(it) }
        // Round-robin across providers so two entries from the same host are
        // never tried back to back.
        fun interleave(list: List<AiModel>): List<AiModel> {
            val byHost = LinkedHashMap<String, ArrayDeque<AiModel>>()
            list.forEach { byHost.getOrPut(it.host) { ArrayDeque() }.addLast(it) }
            val out = ArrayList<AiModel>()
            while (byHost.values.any { it.isNotEmpty() }) {
                byHost.values.forEach { q -> q.removeFirstOrNull()?.let { out.add(it) } }
            }
            return out
        }
        val head = if (usable(start)) listOf(start) else emptyList()
        return head + interleave(uncensored) + interleave(censored)
    }

    private fun askOnce(model: AiModel, prompt: String, onPartial: (String) -> Unit): String =
        when (model.kind) {
            ModelKind.OPENAI -> askOpenAi(model, prompt, onPartial)
            ModelKind.GRADIO -> GradioChat.ask(model, prompt, onPartial)
        }

    /** Cheap reachability probe for the model list: does this server answer at all? */
    fun ping(model: AiModel): Boolean {
        if (!usable(model)) return false
        return try {
            when (model.kind) {
                ModelKind.OPENAI -> {
                    val url = model.modelsUrl ?: "https://${model.host}/v1/models"
                    val c = open(url, 6_000, 8_000)
                    c.requestMethod = "GET"
                    keyFor(model)?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                    c.responseCode in 200..299
                }
                ModelKind.GRADIO -> GradioChat.hasChat(model.host)
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Real check for the model list: sends a short message and reports whether
     * text came back. Slower than [ping], so the list shows ping first.
     */
    fun probe(model: AiModel): Boolean {
        if (!usable(model)) return false
        return try {
            when (model.kind) {
                ModelKind.OPENAI -> askOpenAi(model, "hi", {}, 25_000)
                ModelKind.GRADIO -> GradioChat.ask(model, "hi", {}, 45_000)
            }.isNotBlank()
        } catch (e: Exception) {
            false
        }
    }

    private fun open(url: String, connectMs: Int, readMs: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Q-unlimited/1.10")
        return c
    }

    // ---------------------------------------------------------------- OpenAI

    private fun askOpenAi(
        model: AiModel,
        prompt: String,
        onPartial: (String) -> Unit,
        readMs: Int = 180_000
    ): String {
        val body = JSONObject()
            .put("model", model.wireModel ?: "q-unlimited")
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            )
            .put("max_tokens", 1024)
            .put("temperature", 0.7)
            .put("stream", true)

        val url = model.baseUrl ?: "https://${model.host}/v1/chat/completions"
        val conn = open(url, 15_000, readMs)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Accept", "text/event-stream")
        keyFor(model)?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.outputStream.use { it.write(bytes) }

        val code = conn.responseCode
        if (code !in 200..299) {
            val detail = (conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw QwenException(errorText(code, detail))
        }

        val text = StringBuilder()
        val reasoning = StringBuilder()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            var sawStream = false
            while (reader.readLine().also { line = it } != null) {
                if (QwenApi.stopRequested) throw StoppedException("اتوقف بناءً على طلبك.")
                val l = line!!.trim()
                if (l.startsWith("data:")) {
                    sawStream = true
                    val payload = l.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    if (payload.isEmpty()) continue
                    val choice = try {
                        JSONObject(payload).optJSONArray("choices")?.optJSONObject(0)
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message")
                    var piece = delta?.optString("content").orEmpty()
                    // Some llama.cpp servers open the stream with a "null" token.
                    if (piece == "null" && text.isEmpty()) piece = ""
                    // Some keyless providers (LLM7, OVH) put the whole answer
                    // in "reasoning" or "reasoning_content" and leave content empty.
                    val think = delta?.optString("reasoning_content").orEmpty()
                        .ifBlank { delta?.optString("reasoning").orEmpty() }
                    if (think.isNotEmpty()) reasoning.append(think)
                    if (piece.isNotEmpty()) {
                        text.append(piece)
                        onPartial(text.toString())
                    }
                } else if (!sawStream && l.startsWith("{")) {
                    // A server that ignored stream=true answers with one JSON body.
                    val choice = try {
                        JSONObject(l).optJSONArray("choices")?.optJSONObject(0)
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    val msg = choice.optJSONObject("message")
                    text.append(msg?.optString("content").orEmpty())
                    reasoning.append(msg?.optString("reasoning_content").orEmpty())
                    onPartial(text.toString())
                }
            }
        }

        val answer = text.toString().trim()
            .ifEmpty { reasoning.toString().trim() }
        if (answer.isEmpty()) throw EmptyReplyException("الرد وصل فاضي. جرّب تاني.")
        return answer
    }

    private fun errorText(code: Int, detail: String): String {
        val message = try {
            JSONObject(detail).optString("error").ifBlank {
                JSONObject(detail).optJSONObject("error")?.optString("message").orEmpty()
            }
        } catch (e: Exception) {
            ""
        }
        val short = message.ifBlank { detail.take(160) }
        return "السيرفر رد بخطأ ($code)." + if (short.isBlank()) " جرّب تاني بعد شوية." else " $short"
    }
}

/**
 * The Gradio queue API: submit the message, then read the event stream until
 * the server sends the last chunk. Works with the newer named-parameter chat
 * endpoints and with the older positional `data` ones.
 */
object GradioChat {

    private val infoCache = ConcurrentHashMap<String, JSONObject>()

    fun info(host: String): JSONObject? {
        infoCache[host]?.let { return it }
        return try {
            val conn = URL("https://$host/gradio_api/info").openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Q-unlimited/1.10")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).also { infoCache[host] = it }
        } catch (e: Exception) {
            null
        }
    }

    fun ask(
        model: AiModel,
        prompt: String,
        onPartial: (String) -> Unit,
        readTimeoutMs: Int = 120_000
    ): String {
        val info = info(model.host) ?: throw QwenException("مش قادر أوصل للسيرفر ده. جرّب تاني.")
        val endpoints = info.optJSONObject("named_endpoints") ?: JSONObject()
        val api = pick(endpoints, model.api)
            ?: throw QwenException("السيرفر ده مش بيدعم الشات.")
        val eventId = submit(model.host, api, payload(api, endpoints.optJSONObject(api), prompt))
        return stream(model.host, api, eventId, onPartial, readTimeoutMs)
    }

    /** True when the Space's info lists an endpoint this client can chat with. */
    fun hasChat(host: String): Boolean {
        val info = info(host) ?: return false
        val endpoints = info.optJSONObject("named_endpoints") ?: return false
        return pick(endpoints, null) != null
    }

    /** Named endpoints of a Space, in the order they should be tried. */
    private fun pick(endpoints: JSONObject, hint: String?): String? {
        val names = endpoints.keys().asSequence().toList()
        if (names.isEmpty()) return null
        hint?.let { h -> if (names.contains(h)) return h }
        if (names.contains("/v2/chat")) return "/v2/chat"
        val chatty = names.filter { name ->
            val params = endpoints.optJSONObject(name)?.optJSONArray("parameters")
            params != null && (0 until params.length()).any { i ->
                params.optJSONObject(i)?.optString("parameter_name") in CHAT_PARAMS
            }
        }
        return chatty.firstOrNull { it.contains("chat") } ?: chatty.firstOrNull()
    }

    private fun payload(api: String, endpoint: JSONObject?, prompt: String): JSONObject {
        if (api == "/v2/chat") return JSONObject().put("message", prompt)
        val data = JSONArray()
        val params = endpoint?.optJSONArray("parameters")
        if (params != null) {
            for (i in 0 until params.length()) {
                val p = params.optJSONObject(i) ?: continue
                val name = p.optString("parameter_name")
                val type = p.optJSONObject("type")?.optString("type").orEmpty()
                if (name in CHAT_PARAMS) {
                    data.put(prompt)
                    continue
                }
                // gr.State inputs are not part of the request payload.
                if (type.isEmpty()) continue
                val default = p.opt("parameter_default")
                data.put(if (default == null) JSONObject.NULL else default)
            }
        }
        return JSONObject().put("data", data)
    }

    private fun submit(host: String, api: String, payload: JSONObject): String {
        val conn = URL("https://$host/gradio_api/call$api").openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", "Q-unlimited/1.10")
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw QwenException("السيرفر رد بخطأ ($code). جرّب تاني بعد شوية.")
        val eventId = try {
            JSONObject(body).optString("event_id")
        } catch (e: Exception) {
            ""
        }
        if (eventId.isBlank()) throw QwenException("السيرفر ما بعتش رقم للطلب. جرّب تاني.")
        return eventId
    }

    private fun stream(
        host: String,
        api: String,
        eventId: String,
        onPartial: (String) -> Unit,
        readTimeoutMs: Int = 120_000
    ): String {
        val conn = URL("https://$host/gradio_api/call$api/$eventId")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("Accept", "text/event-stream")
        conn.setRequestProperty("User-Agent", "Q-unlimited/1.10")
        if (conn.responseCode !in 200..299) {
            throw QwenException("السيرفر رد بخطأ (${conn.responseCode}) أثناء انتظار الرد.")
        }
        var last = ""
        var failure: String? = null
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                if (QwenApi.stopRequested) throw StoppedException("اتوقف بناءً على طلبك.")
                val l = line!!.trim()
                if (!l.startsWith("data:")) continue
                val data = l.removePrefix("data:").trim()
                if (data.isEmpty() || data == "null") continue
                val parsed = parse(data)
                parsed.error?.let { failure = it }
                if (parsed.text.length > last.length) {
                    last = parsed.text
                    onPartial(last)
                }
            }
        }
        val answer = stripStats(last).trim()
        if (answer.isEmpty()) {
            throw QwenException(failure ?: "الرد وصل فاضي. جرّب تاني.")
        }
        return answer
    }

    /** Drop the Space's trailing "*⚡ 232 tokens · 16.6 s · 14 tok/s*" block. */
    private fun stripStats(text: String): String {
        var t = text
        t = Regex("""(?s)\n*-{3,}\s*\n?\*[^*]*tokens[^*]*\*\s*$""").replace(t, "")
        t = Regex("""(?s)\n?\*[^*]*tokens[^*]*tok/s[^*]*\*\s*$""").replace(t, "")
        return t
    }

    private class Parsed(val text: String, val error: String?)

    private fun parse(data: String): Parsed = try {
        when (val value = JSONTokener(data).nextValue()) {
            is JSONArray -> valueOf(value.opt(0))
            is JSONObject -> valueOf(value)
            is String -> Parsed(value, null)
            else -> Parsed("", null)
        }
    } catch (e: Exception) {
        Parsed("", null)
    }

    private fun valueOf(value: Any?): Parsed = when (value) {
        is String -> Parsed(value, null)
        is JSONObject -> {
            val error = value.optString("error")
            if (error.isNotBlank() && error != "null") Parsed("", error)
            else Parsed(
                value.optString("content")
                    .ifBlank { value.optString("text") }
                    .ifBlank { value.optString("message") },
                null
            )
        }
        is JSONArray -> valueOf(value.opt(0))
        else -> Parsed("", null)
    }

    private val CHAT_PARAMS = listOf("message", "prompt", "question", "text", "query")
}
