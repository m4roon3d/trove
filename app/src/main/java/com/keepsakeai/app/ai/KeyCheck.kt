package com.keepsakeai.app.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Finds out what the saved Gemini key can actually do, so features never fall back
 * silently: plain answers, Google Search grounding, Google Maps grounding and embeddings.
 * Each probe is one tiny request. Results are kept (not secret) so other features can
 * ask [searchOn], [mapsOn] and [embeddingsOn] without a network call.
 */
object KeyCheck {

    data class Result(
        val keyOk: Boolean,
        val model: String?,
        val search: Boolean,
        val maps: Boolean,
        val embeddings: Boolean,
        val checkedAt: Long,
        val problem: String? = null,
    )

    const val EMBED_MODEL = "gemini-embedding-001"
    private const val PREFS = "key_check"
    private const val STALE_MS = 7L * 24 * 60 * 60 * 1000

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()

    fun load(context: Context): Result? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = p.getLong("at", 0L)
        if (at == 0L) return null
        return Result(
            keyOk = p.getBoolean("ok", false),
            model = p.getString("model", null),
            search = p.getBoolean("search", false),
            maps = p.getBoolean("maps", false),
            embeddings = p.getBoolean("embed", false),
            checkedAt = at,
            problem = p.getString("problem", null),
        )
    }

    fun clear(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()

    fun isStale(r: Result?, now: Long = System.currentTimeMillis()): Boolean = r == null || now - r.checkedAt > STALE_MS

    fun searchOn(context: Context) = load(context)?.let { it.keyOk && it.search } ?: false
    fun mapsOn(context: Context) = load(context)?.let { it.keyOk && it.maps } ?: false
    fun embeddingsOn(context: Context) = load(context)?.let { it.keyOk && it.embeddings } ?: false

    private fun save(context: Context, r: Result) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("ok", r.keyOk)
            .putString("model", r.model)
            .putBoolean("search", r.search)
            .putBoolean("maps", r.maps)
            .putBoolean("embed", r.embeddings)
            .putLong("at", r.checkedAt)
            .putString("problem", r.problem)
            .apply()
    }

    /** Runs every probe and stores the result. [lat]/[lng] steer the Maps probe when known. */
    suspend fun run(context: Context, key: String, models: List<String>, lat: Double? = null, lng: Double? = null): Result =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (key.isBlank()) {
                clear(context)
                return@withContext Result(false, null, false, false, false, now, "No key saved")
            }
            var problem: String? = null
            var model: String? = null
            for (m in models) {
                val (code, raw) = post(generateUrl(m, key), body("Reply with the single word OK.", null))
                if (code == 200) { model = m; break }
                if (code == 404 || (code == 400 && isModelGone(raw))) continue
                problem = friendlyError(code, raw)
                break
            }
            if (model == null) {
                val r = Result(false, null, false, false, false, now, problem ?: "No Gemini model answered")
                save(context, r)
                return@withContext r
            }
            val search = post(
                generateUrl(model, key),
                body("Search the web: what is the top news headline in India right now? One short line.", JSONObject().put("google_search", JSONObject()))
            ).let { (code, raw) -> searchAccepted(code, raw) }

            val mapsTool = JSONObject().put("google_maps", JSONObject())
            val mapsBody = body("Name one well-rated cafe near Lalbagh, Bengaluru. One short line.", mapsTool)
            if (lat != null && lng != null) {
                mapsBody.put(
                    "toolConfig",
                    JSONObject().put("retrievalConfig", JSONObject().put("latLng", JSONObject().put("latitude", lat).put("longitude", lng)))
                )
            }
            val maps = post(generateUrl(model, key), mapsBody).let { (code, raw) -> code == 200 && hasMapsGrounding(raw) }

            val embedBody = JSONObject()
                .put("model", "models/$EMBED_MODEL")
                .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "trove"))))
            val embeddings = post(
                "https://generativelanguage.googleapis.com/v1beta/models/$EMBED_MODEL:embedContent?key=$key", embedBody
            ).let { (code, raw) -> code == 200 && hasEmbedding(raw) }

            val r = Result(true, model, search, maps, embeddings, now, null)
            save(context, r)
            r
        }

    private fun generateUrl(model: String, key: String) =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"

    private fun body(prompt: String, tool: JSONObject?): JSONObject {
        val o = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
        )
        if (tool != null) o.put("tools", JSONArray().put(tool))
        return o
    }

    private fun post(url: String, body: JSONObject): Pair<Int, String> = runCatching {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(json)).build()
        client.newCall(req).execute().use { it.code to (it.body?.string().orEmpty()) }
    }.getOrElse { -1 to (it.localizedMessage ?: "network error") }

    // ── Pure helpers (unit-tested) ─────────────────────────────────

    fun isModelGone(raw: String) = raw.contains("model", true) && raw.contains("not", true) &&
        (raw.contains("found", true) || raw.contains("supported", true))

    private fun metadata(raw: String): JSONObject? = runCatching {
        JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("groundingMetadata")
    }.getOrNull()

    /** True when the answer came back with search grounding attached. */
    fun hasGrounding(raw: String): Boolean {
        val m = metadata(raw) ?: return false
        return (m.optJSONArray("groundingChunks")?.length() ?: 0) > 0 ||
            (m.optJSONArray("webSearchQueries")?.length() ?: 0) > 0 ||
            m.has("searchEntryPoint")
    }

    /**
     * Search is available when Google accepts the tool. The model may skip searching for an
     * easy question, so a 200 without grounding still counts; a key without access is refused.
     */
    fun searchAccepted(code: Int, raw: String): Boolean = code == 200 && (hasGrounding(raw) || !raw.contains("\"error\""))

    /** True when at least one grounding source is a Google Maps place. */
    fun hasMapsGrounding(raw: String): Boolean {
        val chunks = metadata(raw)?.optJSONArray("groundingChunks") ?: return false
        for (i in 0 until chunks.length()) if (chunks.optJSONObject(i)?.has("maps") == true) return true
        return false
    }

    fun hasEmbedding(raw: String): Boolean = runCatching {
        JSONObject(raw).getJSONObject("embedding").getJSONArray("values").length() > 0
    }.getOrDefault(false)

    /** A short, plain reason for a failed call. */
    fun friendlyError(code: Int, raw: String): String = when {
        code == -1 -> "Couldn't reach Google. Check your connection."
        raw.contains("API_KEY_INVALID", true) || raw.contains("API key not valid", true) -> "This key isn't valid"
        raw.contains("SERVICE_DISABLED", true) || raw.contains("has not been used in project", true) -> "Gemini API isn't enabled for this key's project"
        code == 403 -> "This key isn't allowed to use Gemini"
        code == 429 -> "Quota used up for now. Try again later."
        code >= 500 -> "Google had a hiccup. Try again shortly."
        else -> "Gemini said no ($code)"
    }
}
