package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.ai.SemanticVectorSearch
import com.keepsakeai.app.explore.Explorations
import java.util.concurrent.TimeUnit

/**
 * Brings every card onto Gemini embeddings: cards with an on-device vector, or one from the retired
 * text-embedding-004, are re-embedded 50 at a time. Quick no-op once everything is indexed.
 */
class EmbedIndexWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MindSpaceApp
        if (app.apiKeyStore.geminiKey.isBlank()) return Result.success()
        val dao = app.database.dao()
        // Just the ids, picked in the database: this runs at every start, and reading every card with its vector
        // would hold thousands of vectors in memory at once. Cards are read 50 at a time below.
        val todo = dao.memoryIdsNeedingEmbedding(SemanticVectorSearch.DIMS)
        val prefs = app.getSharedPreferences("embed_index", Context.MODE_PRIVATE)
        prefs.edit().putInt("left", todo.size).apply()
        var left = todo.size
        for (ids in todo.chunked(50)) {
            val batch = ids.mapNotNull { dao.getMemoryById(it) }
            if (batch.isEmpty()) { left -= ids.size; continue }
            val vecs = app.vectorSearch.embedMany(batch.map { Explorations.embedText(it.title, it.aiSummary, it.rawContent, it.tagsCsv) })
                ?: return Result.retry()
            batch.zip(vecs).forEach { (m, v) ->
                // Re-read so an edit made meanwhile isn't overwritten.
                val fresh = dao.getMemoryById(m.id) ?: return@forEach
                dao.updateMemory(fresh.copy(embeddingCsv = app.vectorSearch.encodeVector(v)))
            }
            left -= ids.size
            prefs.edit().putInt("left", left).apply()
        }
        prefs.edit().putLong("done_at", System.currentTimeMillis()).apply()
        return Result.success()
    }

    companion object {
        private const val NAME = "embed_index"

        /** A stored vector is current when it has Gemini's size. */
        fun isCurrent(csv: String): Boolean = csv.isNotBlank() && csv.count { it == ',' } + 1 == SemanticVectorSearch.DIMS

        /** How many cards are still waiting, or 0. */
        fun left(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getInt("left", 0)

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<EmbedIndexWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                    .build()
            )
        }
    }
}
