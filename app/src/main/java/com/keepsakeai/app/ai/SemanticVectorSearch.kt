package com.keepsakeai.app.ai

import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt

data class ScoredMemory(
    val memory: MemoryEntity,
    val similarity: Float
)

/**
 * Hybrid On-Device Vector Search:
 * - Generates compact 128-dim local feature-hashed embeddings offline with zero network calls.
 * - Upgrades to Gemini gemini-embedding-001 (1536 dims, retrieval task types) when a Gemini key is set.
 * - Performs exact cosine similarity ranking in Kotlin over Room-stored vectors.
 */
class SemanticVectorSearch(private val keyStore: ApiKeyStore) {

    companion object {
        const val MODEL = "gemini-embedding-001"
        /** Gemini vectors are stored at this size; anything else is an older or on-device vector. */
        const val DIMS = 1536
        const val LOCAL_DIMS = 128
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** Recent query vectors, so re-running a search doesn't call Gemini again. */
    private val queryCache = object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?) = size > 60
    }

    /** Decoded card vectors by card id, keyed on a fingerprint of the stored text so an update re-decodes. */
    private val decoded = HashMap<Long, Pair<String, FloatArray>>()

    /**
     * Where to read stored vectors when cards arrive without them (lists loaded with MEMORY_LIGHT_COLUMNS).
     * Set by the app once the database is open.
     */
    interface VectorSource {
        /** Fingerprints ([sigOf]) of the stored vectors of [ids]. */
        suspend fun sigs(ids: List<Long>): Map<Long, String>
        /** The stored vectors of [ids], as text. */
        suspend fun vectors(ids: List<Long>): Map<Long, String>
    }

    var vectorSource: VectorSource? = null

    /** Same as the database's EMBEDDING_SIG_SQL: length, a colon, then the first 48 characters. */
    private fun sigOf(csv: String) = "${csv.length}:${csv.take(48)}"

    /** Lets go of decoded vectors and cached queries; they're read back from the database on the next search. */
    fun trimMemory() {
        synchronized(decoded) { decoded.clear() }
        synchronized(queryCache) { queryCache.clear() }
    }

    /**
     * Makes sure [decoded] holds the current vector for each card in [cards] that came without one. Reads the
     * vectors 100 at a time, so a search over thousands of cards never holds all their text at once.
     */
    private suspend fun loadMissing(cards: List<MemoryEntity>) {
        val src = vectorSource ?: return
        val ids = cards.filter { it.embeddingCsv.isEmpty() }.map { it.id }
        for (chunk in ids.chunked(500)) {
            val sigs = src.sigs(chunk)
            val stale = chunk.filter { id ->
                val sig = sigs[id] ?: return@filter false
                if (sig == "0:") { synchronized(decoded) { decoded.remove(id) }; false }
                else synchronized(decoded) { decoded[id]?.first != sig }
            }
            for (part in stale.chunked(100)) {
                src.vectors(part).forEach { (id, csv) ->
                    val v = decodeVector(csv)
                    synchronized(decoded) { decoded[id] = sigOf(csv) to v }
                }
            }
        }
    }

    /** "Related cards" cut-off: Gemini scores run higher than on-device ones, even for loosely related cards. */
    fun relatedThreshold(): Float = if (keyStore.geminiKey.isNotBlank()) 0.62f else 0.2f

    /** A card's vector (Gemini when possible, else on-device). */
    suspend fun embedText(text: String): FloatArray = withContext(Dispatchers.IO) {
        val geminiKey = keyStore.geminiKey
        if (geminiKey.isNotBlank()) {
            fetchGeminiEmbeddings(geminiKey, listOf(text), query = false)?.firstOrNull()?.let { return@withContext it }
        }
        computeLocalHashedEmbedding(text)
    }

    /** Gemini vectors for many cards at once (up to 100), or null on failure. */
    suspend fun embedMany(texts: List<String>): List<FloatArray>? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank() || texts.isEmpty()) null else fetchGeminiEmbeddings(key, texts.take(100), query = false)
    }

    private suspend fun embedQuery(text: String): FloatArray? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank() || text.trim().length < 3) return@withContext null
        val k = text.trim().lowercase(Locale.ROOT)
        synchronized(queryCache) { queryCache[k] }?.let { return@withContext it }
        fetchGeminiEmbeddings(key, listOf(text), query = true)?.firstOrNull()?.also { v -> synchronized(queryCache) { queryCache[k] = v } }
    }

    private fun vectorOf(mem: MemoryEntity): FloatArray {
        val csv = mem.embeddingCsv
        // Came without its vector: [loadMissing] has already put the stored one in the cache, if there is one.
        if (csv.isEmpty()) return synchronized(decoded) { decoded[mem.id]?.second } ?: FloatArray(0)
        val sig = sigOf(csv)
        synchronized(decoded) { decoded[mem.id]?.takeIf { it.first == sig }?.let { return it.second } }
        val v = decodeVector(csv)
        synchronized(decoded) { decoded[mem.id] = sig to v }
        return v
    }

    suspend fun rankMemories(
        query: String,
        memories: List<MemoryEntity>,
        topK: Int = 8
    ): List<ScoredMemory> = withContext(Dispatchers.Default) {
        if (query.isBlank() || memories.isEmpty()) return@withContext emptyList()
        loadMissing(memories)
        val gemini = embedQuery(query)
        val local = computeLocalHashedEmbedding(query)

        memories.map { mem ->
            val v = vectorOf(mem)
            val score = if (gemini != null && v.size == gemini.size) cosineSimilarity(gemini, v)
            else {
                // Not re-indexed yet: compare on-device vectors, a little discounted so they don't crowd out real matches.
                val lv = v.takeIf { it.size == LOCAL_DIMS }
                    ?: computeLocalHashedEmbedding("${mem.title} ${mem.aiSummary} ${mem.rawContent} ${mem.tagsCsv}")
                cosineSimilarity(local, lv) * if (gemini != null) 0.85f else 1f
            }
            ScoredMemory(mem, score)
        }
            .sortedByDescending { it.similarity }
            .take(topK)
    }

    fun encodeVector(vec: FloatArray): String =
        vec.joinToString(",") { String.format(Locale.US, "%.4f", it) }

    fun decodeVector(csv: String): FloatArray {
        if (csv.isBlank()) return FloatArray(0)
        return csv.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
    }

    /**
     * Deterministic 128-dim L2-normalized local embedding using word unigrams + character trigrams.
     * Works 100% offline on-device for instant semantic-ish retrieval.
     */
    fun computeLocalHashedEmbedding(text: String, dims: Int = 128): FloatArray {
        val vec = FloatArray(dims)
        val normalized = text.lowercase(Locale.US).replace(Regex("[^a-z0-9\\s]"), " ")
        val tokens = normalized.split(Regex("\\s+")).filter { it.length >= 2 }

        for (token in tokens) {
            val h1 = abs(token.hashCode()) % dims
            vec[h1] += 2.0f
            if (token.length >= 3) {
                for (i in 0..token.length - 3) {
                    val tri = token.substring(i, i + 3)
                    val hTri = abs(tri.hashCode()) % dims
                    vec[hTri] += 0.6f
                }
            }
        }

        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat()
        if (norm > 0f) {
            for (i in vec.indices) vec[i] /= norm
        }
        return vec
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom > 0f) dot / denom else 0f
    }

    private fun fetchGeminiEmbeddings(apiKey: String, texts: List<String>, query: Boolean): List<FloatArray>? = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:batchEmbedContents?key=$apiKey"
        val requests = JSONArray()
        texts.forEach { t ->
            requests.put(
                JSONObject()
                    .put("model", "models/$MODEL")
                    .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t.take(6000).ifBlank { " " }))))
                    .put("taskType", if (query) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT")
                    .put("outputDimensionality", DIMS)
            )
        }
        val req = Request.Builder().url(url).post(JSONObject().put("requests", requests).toString().toRequestBody(jsonMediaType)).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).getJSONArray("embeddings")
            if (arr.length() != texts.size) return null
            List(arr.length()) { i ->
                val values = arr.getJSONObject(i).getJSONArray("values")
                normalize(FloatArray(values.length()) { idx -> values.getDouble(idx).toFloat() })
            }
        }
    }.getOrNull()

    /** Gemini only normalises full-size vectors; smaller ones need it for cosine to behave. */
    fun normalize(v: FloatArray): FloatArray {
        val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        if (n > 0f) for (i in v.indices) v[i] /= n
        return v
    }
}
