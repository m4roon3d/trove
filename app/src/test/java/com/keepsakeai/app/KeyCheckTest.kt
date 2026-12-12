package com.keepsakeai.app

import com.keepsakeai.app.ai.KeyCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyCheckTest {
    private val plain = """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
    private val searched = """{"candidates":[{"content":{"parts":[{"text":"12 Dec"}]},
        "groundingMetadata":{"webSearchQueries":["date today India"],"groundingChunks":[{"web":{"uri":"https://x","title":"x"}}]}}]}"""
    private val mapped = """{"candidates":[{"content":{"parts":[{"text":"Third Wave"}]},
        "groundingMetadata":{"groundingChunks":[{"maps":{"uri":"https://maps.google.com/?cid=1","title":"Third Wave Coffee"}}]}}]}"""

    @Test fun plainAnswerIsNotGrounded() {
        assertFalse(KeyCheck.hasGrounding(plain))
        assertFalse(KeyCheck.hasMapsGrounding(plain))
    }

    @Test fun searchGroundingIsSeen() {
        assertTrue(KeyCheck.hasGrounding(searched))
        assertFalse(KeyCheck.hasMapsGrounding(searched))
    }

    @Test fun mapsGroundingIsSeen() {
        assertTrue(KeyCheck.hasMapsGrounding(mapped))
    }

    @Test fun searchCountsWhenToolAcceptedEvenIfModelSkippedIt() {
        assertTrue(KeyCheck.searchAccepted(200, plain))
        assertTrue(KeyCheck.searchAccepted(200, searched))
        assertFalse(KeyCheck.searchAccepted(400, """{"error":{"message":"Search grounding is not supported"}}"""))
        assertFalse(KeyCheck.searchAccepted(429, "{}"))
    }

    @Test fun embeddingNeedsValues() {
        assertTrue(KeyCheck.hasEmbedding("""{"embedding":{"values":[0.1,0.2]}}"""))
        assertFalse(KeyCheck.hasEmbedding("""{"error":{"code":404}}"""))
        assertFalse(KeyCheck.hasEmbedding("not json"))
    }

    @Test fun errorsReadPlainly() {
        assertEquals("This key isn't valid", KeyCheck.friendlyError(400, """{"error":{"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}"""))
        assertEquals("Quota used up for now. Try again later.", KeyCheck.friendlyError(429, "{}"))
        assertEquals("Couldn't reach Google. Check your connection.", KeyCheck.friendlyError(-1, "timeout"))
    }

    @Test fun retiredModelIsRecognised() {
        assertTrue(KeyCheck.isModelGone("models/gemini-3.5-flash is not found for API version v1beta"))
        assertFalse(KeyCheck.isModelGone("API key not valid"))
    }

    @Test fun staleAfterAWeek() {
        val r = KeyCheck.Result(true, "m", true, true, true, checkedAt = 0L)
        assertTrue(KeyCheck.isStale(r, now = 8L * 24 * 60 * 60 * 1000))
        assertFalse(KeyCheck.isStale(r, now = 1000L))
        assertTrue(KeyCheck.isStale(null))
    }
}
