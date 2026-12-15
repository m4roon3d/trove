package com.keepsakeai.app.explore

/**
 * What a card is about, so its detail page offers the right next steps: a meal out gets "what's good here" and
 * "places like this", a thing you want gets "where to buy", a film gets "where to watch", and so on.
 * Open intents on the card win; then the card's tags and words.
 */
object CardContext {
    enum class Kind { DINING, PRODUCT, PLACE, WATCH, READ, RECIPE, OTHER }

    /** One next step on a card. [label] is the button; [lookup] the saved answer's label (null = no AI lookup). */
    data class Action(val id: String, val label: String, val lookup: String?)

    private val food = Regex(
        "(?i)\\b(food|dish|dishes|meal|lunch|dinner|breakfast|brunch|snacks?|desserts?|sweets?|cake|pastr(y|ies)|ice cream|gelato|" +
            "coffee|latte|cappuccino|espresso|chai|tea|cocktails?|mocktails?|beers?|wine|drinks?|platter|thali|biryani|dosa|idli|" +
            "pizza|pasta|burger|sandwich(es)?|noodles|ramen|sushi|curry|kebabs?|tikka|momos?|rasgulla|bun|bread|canap[eé]s?|nasi goreng|menu)\\b"
    )
    private val venue = Regex("(?i)\\b(caf[eé]|restaurant|bistro|bar|pub|brewery|bakery|diner|eatery|kitchen|roasters?|dhaba|lounge|tavern|patisserie|creamery)\\b")
    private val recipe = Regex("(?i)\\b(recipe|ingredients|how to make|method:|preheat|tbsp|tsp)\\b")
    private val wantsToBuy = Regex("(?i)\\b(looking for|want to buy|wanna buy|planning to buy|thinking of (?:buying|getting)|shopping for|buy(?:ing)? an?|compare|vs\\.?)\\b")

    fun kind(
        title: String, summary: String, tagsCsv: String, raw: String, collection: String?,
        hasPhotos: Boolean, hasPlace: Boolean, fromInbox: Boolean, intentKinds: Set<String> = emptySet(),
    ): Kind {
        when {
            intentKinds.any { it == "buy" || it == "gift" } -> return Kind.PRODUCT
            "watch" in intentKinds -> return Kind.WATCH
            "read" in intentKinds -> return Kind.READ
            "cook" in intentKinds -> return Kind.RECIPE
        }
        val tags = tagsCsv.split(",").map { it.trim().lowercase() }
        val text = "$title $summary ${tagsCsv.replace(",", " ")}"
        if ("product" in tags) return Kind.PRODUCT
        if (collection == "Receipts" || fromInbox) return Kind.OTHER
        if (recipe.containsMatchIn("$text ${raw.take(800)}") && !hasPlace) return Kind.RECIPE
        if (food.containsMatchIn(text) && (hasPlace || venue.containsMatchIn(text) || "try_place" in intentKinds)) return Kind.DINING
        if ("try_place" in intentKinds || (hasPlace && hasPhotos) || venue.containsMatchIn(title)) return Kind.PLACE
        if (wantsToBuy.containsMatchIn("$text ${raw.take(600)}")) return Kind.PRODUCT
        return Kind.OTHER
    }

    const val BUY = "Where to buy"
    const val GOOD_HERE = "What's good here"
    const val LIKE_THIS = "Places like this nearby"
    const val AT_HOME = "Make it at home"
    const val WATCH_ON = "Where to watch"
    const val READ_ON = "Where to read"

    fun actions(k: Kind): List<Action> = when (k) {
        Kind.DINING -> listOf(Action("good", "what's good here", GOOD_HERE), Action("like", "places like this nearby", LIKE_THIS), Action("home", "make it at home", AT_HOME))
        Kind.PLACE -> listOf(Action("good", "what's good here", GOOD_HERE), Action("like", "places like this nearby", LIKE_THIS))
        Kind.PRODUCT -> listOf(Action("buy", "find where to buy", BUY))
        Kind.WATCH -> listOf(Action("watch", "where to watch", WATCH_ON))
        Kind.READ -> listOf(Action("read", "where to read or buy it", READ_ON))
        Kind.RECIPE -> listOf(Action("cook", "add to cook list", null))
        Kind.OTHER -> emptyList()
    }

    /** The venue's name from a title like "Bengali desserts at Jollygunj in JP Nagar". */
    fun venueOf(title: String): String =
        Regex("(?i)\\b(?:at|@)\\s+(.+?)(?:\\s+in\\s+.+|,.*)?$").find(title)?.groupValues?.get(1)?.trim()?.ifBlank { null }
            ?: Regex("(?i)\\bin\\s+([^,]+),").find(title)?.groupValues?.get(1)?.trim()?.ifBlank { null }
            ?: title

    /** The question for a lookup. [area] is the card's place, when known. */
    fun prompt(a: Action, title: String, summary: String, area: String?): String {
        val venue = venueOf(title)
        val where = area?.let { " in $it" } ?: ""
        return when (a.lookup) {
            GOOD_HERE -> "For $venue$where: what it's known for and the dishes or drinks people recommend most, price for two, today's opening hours and the best time to go. Keep it short."
            LIKE_THIS -> "Find 4 well-rated places$where similar to $venue (same kind of food, drinks or vibe: $summary). For each: name, area, rating, price for two and what to order."
            AT_HOME -> "The user enjoyed this: $summary. Pick the main dish or drink and give a short, reliable home recipe (ingredients with amounts, then steps), Indian kitchen friendly."
            WATCH_ON -> "Where can someone in India watch \"$title\" right now (streaming service, rent/buy, or in theatres), and the price if any?"
            READ_ON -> "Where can someone in India read or buy \"$title\" (Kindle, Audible, paperback price on Amazon.in/Flipkart, library apps)?"
            else -> "$title"
        }
    }

    /** Lookups that are about real places use Google Maps. */
    fun usesMaps(a: Action) = a.lookup == GOOD_HERE || a.lookup == LIKE_THIS
}
