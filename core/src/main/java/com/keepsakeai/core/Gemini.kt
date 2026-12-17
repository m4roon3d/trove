package com.keepsakeai.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Reads a photo with Gemini and returns its JSON answer. Tries a few model ids, since Google retires them. */
object Gemini {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val models = listOf("gemini-flash-latest", "gemini-2.5-flash", "gemini-2.0-flash")
    @Volatile private var working: String? = null

    class Failed(message: String) : Exception(message)

    /** Sends [jpeg] with [prompt], asking for JSON back. Throws [Failed] with a short reason. */
    suspend fun readPhoto(key: String, prompt: String, jpeg: ByteArray): JSONObject = withContext(Dispatchers.IO) {
        val parts = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg")
                .put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP))))
            .put(JSONObject().put("text", prompt))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0))
            .toString()
        var last = "No Gemini model answered"
        for (model in listOfNotNull(working) + models.filter { it != working }) {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toRequestBody("application/json".toMediaType())).build()
            val result = runCatching {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    when {
                        resp.code == 404 -> { last = "Model $model not found"; null }
                        resp.code == 400 && raw.contains("API key", true) -> throw Failed("The Gemini key isn't valid")
                        resp.code == 429 -> throw Failed("Gemini is busy or out of quota; try again in a minute")
                        !resp.isSuccessful -> { last = "Gemini error ${resp.code}"; null }
                        else -> {
                            val text = JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                            working = model
                            JSONObject(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
                        }
                    }
                }
            }
            result.exceptionOrNull()?.let { e ->
                if (e is Failed) throw e
                last = e.message ?: "Network error"
            }
            result.getOrNull()?.let { return@withContext it }
        }
        throw Failed(last)
    }
}
