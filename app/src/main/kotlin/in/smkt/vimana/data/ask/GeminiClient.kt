package `in`.smkt.vimana.data.ask

import kotlinx.coroutines.Dispatchers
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

class GeminiException(message: String) : Exception(message)

data class GeminiAnswer(val text: String, val sources: List<Pair<String, String>>)

/** Minimal Gemini generateContent client. The key goes only in the x-goog-api-key header and is never logged. */
class GeminiClient(
    private val key: () -> String?,
    private val baseUrl: String = "https://generativelanguage.googleapis.com",
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build(),
) {
    suspend fun generate(model: String, system: String, prompt: String, webSearch: Boolean): GeminiAnswer = withContext(Dispatchers.IO) {
        val k = key() ?: throw GeminiException("No Gemini API key saved")
        val body = buildJsonObject {
            putJsonObject("system_instruction") { putJsonArray("parts") { add(buildJsonObject { put("text", system) }) } }
            putJsonArray("contents") { add(buildJsonObject { put("role", "user"); putJsonArray("parts") { add(buildJsonObject { put("text", prompt) }) } }) }
            if (webSearch) putJsonArray("tools") { add(buildJsonObject { putJsonObject("google_search") {} }) }
            putJsonObject("generationConfig") { put("temperature", 0.2) }
        }.toString()
        val req = Request.Builder().url("$baseUrl/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", k).post(body.toRequestBody("application/json".toMediaType())).build()
        val text = try {
            http.newCall(req).execute().use { r ->
                val s = r.body.string()
                if (!r.isSuccessful) throw GeminiException(errorMessage(r.code, s))
                s
            }
        } catch (e: IOException) { throw GeminiException("Network error: ${e.javaClass.simpleName}") }
        parse(text)
    }

    companion object {
        fun errorMessage(code: Int, body: String): String {
            val msg = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
            return when (code) {
                400, 401, 403 -> "Gemini rejected the request ($code)" + (msg?.let { ": $it" } ?: ". Check the API key and model in Settings.")
                404 -> "Gemini model not found. Check the model name in Settings."
                429 -> "Gemini rate limit or quota reached. Try again later."
                else -> "Gemini error $code" + (msg?.let { ": $it" } ?: "")
            }
        }

        fun parse(json: String): GeminiAnswer {
            val root = Json.parseToJsonElement(json).jsonObject
            val cand = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
                ?: throw GeminiException("Gemini returned no answer" + ((root["promptFeedback"] as? JsonObject)?.get("blockReason")?.let { " (blocked: ${(it as JsonPrimitive).content})" } ?: ""))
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
