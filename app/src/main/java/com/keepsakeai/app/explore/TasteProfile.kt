package com.keepsakeai.app.explore

import com.keepsakeai.app.data.local.MemoryEntity
import java.util.Locale

/**
 * What you like to eat and drink, learnt from your meal-out cards: what you keep going back to, what you
 * marked "loved it", and what you marked "not again". Used by Pilot and "places like this".
 */
object TasteProfile {
    const val LOVED = "loved it"
    const val NOT_AGAIN = "not again"

    data class Profile(val likes: List<String>, val avoid: List<String>, val regulars: List<Pair<String, Int>>, val meals: Int) {
        val isEmpty get() = likes.isEmpty() && regulars.isEmpty()
    }

    private val cuisines = listOf(
        "south indian", "north indian", "bengali", "chettinad", "kerala", "andhra", "mangalorean", "punjabi", "mughlai", "hyderabadi",
        "chinese", "indo-chinese", "thai", "japanese", "korean", "indonesian", "vietnamese", "italian", "mexican", "lebanese",
        "mediterranean", "continental", "american", "french", "burmese", "tibetan", "nepali",
    )
    private val things = listOf(
        "coffee", "filter coffee", "tea", "chai", "cocktails", "craft beer", "beer", "wine", "desserts", "sweets", "ice cream", "gelato",
        "bakery", "pastries", "cakes", "brunch", "breakfast", "biryani", "dosa", "idli", "thali", "pizza", "pasta", "burgers",
        "sandwiches", "ramen", "sushi", "dim sum", "momos", "kebabs", "seafood", "noodles", "street food", "vegetarian", "vegan",
    )

    private fun words(m: MemoryEntity) = "${m.title} ${m.aiSummary} ${m.tagsCsv.replace(",", " ")}".lowercase(Locale.ROOT)
    private fun tags(m: MemoryEntity) = m.tagsCsv.split(",").map { it.trim().lowercase(Locale.ROOT) }

    fun loved(m: MemoryEntity) = LOVED in tags(m)
    fun notAgain(m: MemoryEntity) = NOT_AGAIN in tags(m)

    /** Marks a card loved / not again (or clears it); the two exclude each other. */
    fun withMark(m: MemoryEntity, mark: String?): MemoryEntity {
        val rest = m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() && it.lowercase() != LOVED && it.lowercase() != NOT_AGAIN }
        return m.copy(tagsCsv = (rest + listOfNotNull(mark)).joinToString(","))
    }

    private fun isMealOut(m: MemoryEntity) = CardContext.kind(
        m.title, m.aiSummary, m.tagsCsv, m.rawContent, m.collectionName,
        hasPhotos = m.photoUrisCsv.isNotBlank(), hasPlace = m.lat != null || "Location:" in m.rawContent, fromInbox = false,
    ) == CardContext.Kind.DINING

    fun build(cards: List<MemoryEntity>): Profile {
        val meals = cards.filter { isMealOut(it) }
        val score = HashMap<String, Int>()
        meals.forEach { m ->
            val w = when { notAgain(m) -> -3; loved(m) -> 3; else -> 1 }
            val text = words(m)
            (cuisines + things).filter { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(text) }
                // "filter coffee" also says "coffee": keep only the longer one.
                .let { hits -> hits.filter { h -> hits.none { o -> o != h && o.contains(h) } } }
                .forEach { score[it] = (score[it] ?: 0) + w }
        }
        val likes = score.filter { it.value >= 2 }.entries.sortedByDescending { it.value }.map { it.key }.take(8)
        val avoid = score.filter { it.value < 0 }.entries.sortedBy { it.value }.map { it.key }.take(5)
        val regulars = meals.filterNot { notAgain(it) }
            .groupBy { CardContext.venueOf(it.title).trim().lowercase(Locale.ROOT) }
            .filter { (k, v) -> v.size >= 2 && k.length in 3..40 }
            .map { (_, v) -> CardContext.venueOf(v.first().title) to v.size }
            .sortedByDescending { it.second }.take(5)
        return Profile(likes, avoid, regulars, meals.size)
    }

    /** A few lines for Pilot and lookups; "" when there's nothing yet. */
    fun line(p: Profile): String {
        if (p.isEmpty) return ""
        return buildString {
            append("Food & drink taste (from ${p.meals} meals out):")
            if (p.likes.isNotEmpty()) append(" likes ${p.likes.joinToString(", ")}.")
            if (p.avoid.isNotEmpty()) append(" Not keen on ${p.avoid.joinToString(", ")}.")
            if (p.regulars.isNotEmpty()) append(" Regular at ${p.regulars.joinToString(", ") { "${it.first} (${it.second}×)" }}.")
        }
    }
}
