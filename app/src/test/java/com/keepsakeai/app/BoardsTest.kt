package com.keepsakeai.app

import com.keepsakeai.app.feed.Board
import com.keepsakeai.app.feed.BoardRules
import org.junit.Assert.assertEquals
import org.junit.Test

class BoardsTest {
    @Test fun namesAndDedupes() {
        assertEquals("Bangalore cafés I loved", BoardRules.nameFor("  bangalore   cafés I loved "))
        assertEquals(32, BoardRules.nameFor("a".repeat(50)).length)
        val one = BoardRules.add(emptyList(), "things to buy", 1)
        assertEquals(1, BoardRules.add(one, "Things  to buy", 2).size)
        assertEquals(listOf("Recipes", "Things to buy"), BoardRules.add(one, "recipes", 2).map { it.name })
    }

    @Test fun keepsTwelve() {
        var list = emptyList<Board>()
        (1..15).forEach { list = BoardRules.add(list, "q$it", it.toLong()) }
        assertEquals(12, list.size)
        assertEquals("q15", list.first().query)
    }
}
