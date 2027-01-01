package `in`.smkt.vimana.data.ask

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class GeminiAnswer(val text: String, val sources: List<Pair<String, String>>)

/** Minimal Gemini generateContent client. The key goes only in the x-goog-api-key header and is never logged. */
class GeminiClient(
    private val key: () -> String?,
    private val baseUrl: String = "https://generativelanguage.googleapis.com",
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build(),
) {
    suspend fun generate(model: String, system: String, prompt: String, webSearch: Boolean, json: Boolean = false): GeminiAnswer = withContext(Dispatchers.IO) {
        if (!isModelName(model)) throw GeminiException(MODEL_NAME_RULE)
        val k = key() ?: throw GeminiException("No Gemini API key saved")
        val body = buildJsonObject {
            putJsonObject("system_instruction") { putJsonArray("parts") { add(buildJsonObject { put("text", system) }) } }
            putJsonArray("contents") { add(buildJsonObject { put("role", "user"); putJsonArray("parts") { add(buildJsonObject { put("text", prompt) }) } }) }
            if (webSearch) putJsonArray("tools") { add(buildJsonObject { putJsonObject("google_search") {} }) }
            putJsonObject("generationConfig") {
                put("temperature", 0.2)
                if (json) put("responseMimeType", "application/json")
            }
        }.toString()
        val req = Request.Builder().url("$baseUrl/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", k).post(body.toRequestBody("application/json".toMediaType())).build()
        var attempt = 0
        while (true) {
            attempt++
            val (code, text) = try {
                http.newCall(req).execute().use { r -> r.code to r.body.string() }
            } catch (e: IOException) {
                if (attempt < MAX_ATTEMPTS) { delay(backoff(attempt)); continue }
                throw GeminiException("Network error: ${e.javaClass.simpleName}", e)
            }
            if (code in 200..299) return@withContext parse(text)
            // Overload and server errors are usually brief: retry with backoff before giving up.
            if (code in RETRYABLE && attempt < MAX_ATTEMPTS) { delay(backoff(attempt)); continue }
            throw GeminiException(errorMessage(code, text))
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    /** Sends a ready request to the Decisions API (a separate endpoint from generateContent) and returns the reply body. */
    suspend fun decide(body: String): String = withContext(Dispatchers.IO) {
        val k = key() ?: throw GeminiException("No Gemini API key saved")
        val req = Request.Builder().url("$baseUrl/v1beta/decisions")
            .header("x-goog-api-key", k).post(body.toRequestBody("application/json".toMediaType())).build()
        val (code, text) = try {
            decisions.newCall(req).execute().use { r -> r.code to r.body.string() }
        } catch (e: IOException) {
            throw GeminiException("Network error: ${e.javaClass.simpleName}", e)
        }
        // No retries: this is optional and runs inside a refresh, and the next refresh asks again.
        when (code) {
            in 200..299 -> text
            404 -> throw GeminiException("Gemini Decision 2 is not available for this key")
            in RETRYABLE - RATE_LIMITED -> throw GeminiException("Gemini is busy ($code)")
            else -> throw GeminiException(errorMessage(code, text))
        }
    }

    private val decisions by lazy { http.newBuilder().readTimeout(DECISION_TIMEOUT_S, TimeUnit.SECONDS).build() }

    /**
     * Checks the key and model without using generation capacity (a metadata read), so a busy
     * model does not make a valid key look invalid. Returns null when both are fine.
     */
    suspend fun validate(model: String): String? = withContext(Dispatchers.IO) {
        if (!isModelName(model)) return@withContext MODEL_NAME_RULE
        val k = key() ?: return@withContext "No Gemini API key entered"
        fun get(path: String): Pair<Int, String> =
            http.newCall(Request.Builder().url("$baseUrl/v1beta/$path").header("x-goog-api-key", k).get().build()).execute().use { it.code to it.body.string() }
        try {
            val (code, body) = get("models/$model")
            when {
                code in 200..299 -> null
                code == 404 -> {
                    val names = runCatching { modelNames(get("models?pageSize=200").second) }.getOrDefault(emptyList())
                    "Model \"$model\" was not found for this key." + if (names.isNotEmpty()) " Available: " + names.take(8).joinToString() else ""
                }
                else -> errorMessage(code, body)
            }
        } catch (e: IOException) { "Network error: ${e.javaClass.simpleName}" }
    }

    companion object {
        const val MODEL_NAME_RULE = "Model names use only letters, digits, dots and dashes, for example gemini-3.8-flash"
        private val MODEL_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")

        /** A model name is placed in the request path, so only plain id characters are allowed (no slashes, ? or #). */
        fun isModelName(m: String) = MODEL_NAME.matches(m)

        private const val MAX_ATTEMPTS = 4
        private const val RATE_LIMITED = 429
        private const val DECISION_TIMEOUT_S = 20L
        private val RETRYABLE = setOf(429, 500, 502, 503, 504)
        private fun backoff(attempt: Int) = 1500L * (1L shl (attempt - 1)) // 1.5s, 3s, 6s

        /** Text-generation model ids from a models.list response, flash models first. */
        fun modelNames(json: String): List<String> =
            ((Json.parseToJsonElement(json).jsonObject["models"] as? JsonArray).orEmpty()).mapNotNull { m ->
                val o = m as? JsonObject ?: return@mapNotNull null
                val methods = (o["supportedGenerationMethods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                if ("generateContent" !in methods) return@mapNotNull null
                o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")
            }.filter { it.startsWith("gemini") }.sortedBy { if ("flash" in it) 0 else 1 }

        fun errorMessage(code: Int, body: String): String {
            val msg = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
            return when (code) {
                400, 401, 403 -> "Gemini rejected the request ($code)" + (msg?.let { ": $it" } ?: ". Check the API key and model in Settings.")
                404 -> "Gemini model not found. Check the model name in Settings."
                429 -> "Gemini rate limit or quota reached. Try again later."
                500, 502, 503, 504 -> "Gemini is busy or temporarily unavailable ($code) after several retries. Try again in a minute, or choose another model in Settings."
                else -> "Gemini error $code" + (msg?.let { ": $it" } ?: "")
            }
        }

        /** A reply that is not the expected JSON is a [GeminiException], so callers fall back instead of failing. */
        fun parse(json: String): GeminiAnswer =
            try { read(json) } catch (e: IllegalArgumentException) { throw GeminiException("Gemini sent an unreadable reply", e) }

        private fun read(json: String): GeminiAnswer {
            val root = Json.parseToJsonElement(json).jsonObject
            val cand = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
                ?: throw GeminiException("Gemini returned no answer" + ((root["promptFeedback"] as? JsonObject)?.get("blockReason")?.let { " (blocked: ${it.jsonPrimitive.content})" } ?: ""))
            val text = (cand["content"] as? JsonObject)?.get("parts")?.jsonArray
                ?.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }?.joinToString("")?.trim()
            if (text.isNullOrEmpty()) throw GeminiException("Gemini returned an empty answer")
            val sources = ((cand["groundingMetadata"] as? JsonObject)?.get("groundingChunks") as? JsonArray).orEmpty().mapNotNull { ch ->
                val web = (ch as? JsonObject)?.get("web") as? JsonObject ?: return@mapNotNull null
                val uri = web["uri"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                (web["title"]?.jsonPrimitive?.contentOrNull ?: uri) to uri
            }.distinctBy { it.second }
            return GeminiAnswer(text, sources)
        }
    }
}
