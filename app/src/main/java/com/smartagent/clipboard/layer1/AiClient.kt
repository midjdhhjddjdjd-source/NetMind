package com.smartagent.clipboard.layer1

import com.smartagent.clipboard.security.ApiKeyProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal OpenAI-compatible chat-completions client.
 * HARD RULE: HTTPS only - any non-https base URL is rejected before a request
 * is ever built.
 */
class AiClient(
    private val keyProvider: ApiKeyProvider,
    private val model: String,
    private val baseUrl: String,
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun complete(system: String, user: String, temperature: Double = 0.1): Result<String> =
        withContext(Dispatchers.IO) {
            if (!baseUrl.startsWith("https://")) {
                return@withContext Result.failure(
                    SecurityException("Non-HTTPS endpoint rejected: $baseUrl"),
                )
            }
            val key = keyProvider.getApiKey()
                ?: return@withContext Result.failure(
                    IllegalStateException("API key not configured - set it in the app or local.properties"),
                )

            val body = buildJsonObject {
                put("model", model)
                put("temperature", temperature)
                put("stream", false)
                kotlinx.serialization.json.putJsonArray("messages") {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", system)
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", user)
                    })
                }
            }.toString()

            try {
                val request = Request.Builder()
                    .url("$baseUrl/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("HTTP ${response.code}: ${text.take(300)}"),
                        )
                    }
                    val content = json.parseToJsonElement(text).jsonObject
                        .get("choices")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject
                        ?.get("content")?.jsonPrimitive?.content
                    if (content.isNullOrBlank()) {
                        Result.failure(IOException("Empty completion content"))
                    } else {
                        Result.success(content)
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
