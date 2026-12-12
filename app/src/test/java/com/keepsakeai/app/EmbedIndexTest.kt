package com.keepsakeai.app

import com.keepsakeai.app.ai.SemanticVectorSearch
import com.keepsakeai.app.worker.EmbedIndexWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbedIndexTest {
    private fun csv(n: Int) = List(n) { "0.0100" }.joinToString(",")

    @Test fun onlyGeminiSizedVectorsAreCurrent() {
        assertTrue(EmbedIndexWorker.isCurrent(csv(SemanticVectorSearch.DIMS)))
        assertFalse(EmbedIndexWorker.isCurrent(csv(128)))   // on-device
        assertFalse(EmbedIndexWorker.isCurrent(csv(768)))   // retired text-embedding-004
        assertFalse(EmbedIndexWorker.isCurrent(""))
    }
}
