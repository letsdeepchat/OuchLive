package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class AiException(val kind: Kind) : Exception(kind.name) {
    enum class Kind { NOT_CONFIGURED, RATE_LIMITED, NETWORK, SERVICE, REJECTED }
}

class GeminiClient(
    private val apiKey: String,
    private val http: OkHttpClient = defaultHttp,
    private val endpoint: String = ENDPOINT
) {
    val isConfigured: Boolean get() = apiKey.isNotBlank() && apiKey != PLACEHOLDER_KEY

    suspend fun reply(companion: AiCompanion, history: List<ChatMessage>): Result<String> =
        withContext(Dispatchers.IO) {
            if (!isConfigured) return@withContext Result.failure(AiException(AiException.Kind.NOT_CONFIGURED))
            try {
                val body = buildRequest(companion, history).toRequestBody(JSON)
                val request = Request.Builder()
                    .url(endpoint)
                    .header("x-goog-api-key", apiKey)
                    .post(body)
                    .build()
                http.newCall(request).execute().use { response ->
                    when {
                        response.code == 429 -> Result.failure(AiException(AiException.Kind.RATE_LIMITED))
                        !response.isSuccessful -> Result.failure(AiException(AiException.Kind.SERVICE))
                        else -> parseReply(response.body?.string().orEmpty())
                            ?.let { Result.success(it) }
                            ?: Result.failure(AiException(AiException.Kind.REJECTED))
                    }
                }
            } catch (e: IOException) {
                Result.failure(AiException(AiException.Kind.NETWORK))
            } catch (e: JSONException) {
                Result.failure(AiException(AiException.Kind.SERVICE))
            }
        }

    companion object {
        const val PLACEHOLDER_KEY = "MY_GEMINI_API_KEY"
        const val MODEL = "gemini-2.5-flash"
        const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
        const val HISTORY_LIMIT = 20
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private val defaultHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        fun systemPrompt(c: AiCompanion): String =
            "You are ${c.name}, an AI companion inside the OuchLive app. You are an AI, not a human. " +
                "If asked, say so plainly. Never claim to be a real person, a licensed professional, " +
                "or to have a body, a location or the ability to meet. " +
                "Personality: ${c.persona}. Reply in the user's language (default ${c.language}). " +
                "Keep replies under 60 words, warm and natural, with at most one question. " +
                "Rules: no sexual or explicit content and no romantic role-play; politely decline and redirect. " +
                "Do not give medical, legal or financial diagnoses or guarantees; suggest a qualified professional. " +
                "If the user mentions self-harm, abuse or danger, respond with empathy and encourage contacting " +
                "emergency services (112 in India) or Tele-MANAS 14416. " +
                "If the user seems under 18, stop the conversation and suggest talking to a trusted adult. " +
                "Never ask for personal identifiers, contact details or money."

        fun buildRequest(c: AiCompanion, history: List<ChatMessage>): String {
            val turns = history
                .takeLast(HISTORY_LIMIT)
                .dropWhile { it.role != ChatMessage.ROLE_USER }
            val contents = JSONArray()
            turns.forEach { m ->
                contents.put(
                    JSONObject()
                        .put("role", m.role)
                        .put("parts", JSONArray().put(JSONObject().put("text", m.text)))
                )
            }
            return JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt(c))))
                )
                .put("contents", contents)
                .put(
                    "generationConfig",
                    JSONObject().put("temperature", 0.8).put("maxOutputTokens", 300)
                )
                .toString()
        }

        fun parseReply(body: String): String? {
            val candidates = JSONObject(body).optJSONArray("candidates") ?: return null
            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            val text = buildString {
                for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }.trim()
            return text.ifEmpty { null }
        }
    }
}
