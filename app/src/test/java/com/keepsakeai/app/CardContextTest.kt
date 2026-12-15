package com.keepsakeai.app

import com.keepsakeai.app.explore.CardContext
import com.keepsakeai.app.explore.CardContext.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class CardContextTest {
    private fun k(title: String, summary: String = "", tags: String = "", raw: String = "", photos: Boolean = true, place: Boolean = true, intents: Set<String> = emptySet(), collection: String? = null) =
        CardContext.kind(title, summary, tags, raw, collection, photos, place, fromInbox = false, intentKinds = intents)

    @Test fun foodPhotosAtAVenueAreDining() {
        assertEquals(Kind.DINING, k("Bengali Desserts at Jollygunj in JP Nagar", "traditional Bengali sweets including baked rasgulla", "desserts,bengali sweets,jp nagar"))
        assertEquals(Kind.DINING, k("Savoury Bun at Beanlore Jayanagar", "a golden baked bun at Beanlore Coffee Roasters"))
        assertEquals(Kind.DINING, k("Nasi Goreng at Cafe Petriqor", "chicken nasi goreng", place = false))
    }

    @Test fun productsStillGetWhereToBuy() {
        assertEquals(Kind.PRODUCT, k("Sony WH-1000XM6", "wireless headphones", "product,electronics", place = false))
        assertEquals(Kind.PRODUCT, k("Mac mini vs Mac Studio", "thinking of buying one", photos = false, place = false))
        assertEquals(Kind.PRODUCT, k("Desserts", intents = setOf("buy")))
    }

    @Test fun otherKinds() {
        assertEquals(Kind.PLACE, k("Decor at Jollygunj, J P Nagar", "retro murals and vintage artwork"))
        assertEquals(Kind.WATCH, k("Dune Part Three", intents = setOf("watch"), photos = false, place = false))
        assertEquals(Kind.RECIPE, k("Mysore pak", "recipe with ghee", raw = "Ingredients: 1 cup besan", photos = false, place = false))
        assertEquals(Kind.OTHER, k("Swiggy receipt", "food order", collection = "Receipts"))
        assertEquals(Kind.OTHER, k("Passport scan", "document", place = false))
    }

    @Test fun venueFromTitle() {
        assertEquals("Jollygunj", CardContext.venueOf("Bengali Desserts at Jollygunj in JP Nagar"))
        assertEquals("Cafe Petriqor", CardContext.venueOf("Nasi Goreng at Cafe Petriqor"))
        assertEquals("Toit", CardContext.venueOf("Toit"))
        assertEquals("Jollygunj", CardContext.venueOf("Lunch Spread in Jollygunj, JP Nagar"))
        assertEquals("Jollygunj", CardContext.venueOf("Decor at Jollygunj, J P Nagar"))
    }
}
