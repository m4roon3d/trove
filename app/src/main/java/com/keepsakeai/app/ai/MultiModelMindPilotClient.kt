package com.keepsakeai.app.ai

import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class MultiModelMindPilotClient(private val keyStore: ApiKeyStore) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    /** Web-searched answers take longer: search, then write. */
    private val groundedClient = client.newBuilder().readTimeout(90, TimeUnit.SECONDS).build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** Whether the key can use Grounding with Google Maps (set from the Settings key check). */
    var mapsEnabled: () -> Boolean = { false }

    /** Where the phone roughly is, to steer Maps answers. */
    var here: () -> Pair<Double, Double>? = { null }

    /**
     * Analyzes any captured text, OCR screenshot, or voice transcript.
     * Falls back to deterministic local heuristics if no API key is configured.
     */
    suspend fun analyzeCapture(rawText: String, imageJpeg: ByteArray? = null, hint: String? = null, grounded: Boolean = false, at: Pair<Double, Double>? = null): AnalyzedCapture = withContext(Dispatchers.IO) {
        val geminiKey = keyStore.geminiKey
        if (geminiKey.isNotBlank()) {
            val now = java.text.SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", java.util.Locale.ENGLISH).format(java.util.Date())
            val prompt = """
                Today is $now (timezone ${java.util.TimeZone.getDefault().id}).
                {{PHOTO}}
                {{HINT}}
                Analyze this captured content and return ONLY valid JSON with keys:
                "title" (short 3-6 words),
                "summary" (1-2 crisp sentences),
                "collection" (one of: "Travel", "Study Notes", "Events", "Personal Projects", "Receipts", "Watch Later", "Journal", "General"),
                "tags" (array of 2-4 short lowercase tags),
                "expense" (null, OR object {"merchant": string, "amount": number, "currency": string, "category": one of "Food", "Transport", "Shopping", "Bills", "Health", "Entertainment", "Other"}),
                "thread" (2-4 word name of the ongoing trip, project, event or topic this belongs to, e.g. "Goa trip", "Home loan", "Spark course"; null if standalone),
                "facts" (array, at most 3, of lasting facts ABOUT THE USER that the content clearly states, as objects {"fact": short sentence, "category": one of "Profile", "Preferences", "Health", "Work", "People", "Places", "Money"}; empty array if none — never guess),
                "reminder" (null, OR {"title": short action like "Pay BESCOM bill" or "Harris Jayaraj concert", "datetime": ISO 8601 local date-time like 2026-11-28T19:00 (use 09:00 when no time is given), "has_time": true only if a start time is actually stated, "kind": "due" | "event" | "deadline" | "expiry"} when the content has a specific FUTURE date worth remembering; for posters and tickets put the venue in the summary. Use kind "expiry" for the END date of a warranty, guarantee, insurance policy, membership, subscription, passport, visa, licence or coupon, with the item in the title like "Samsung TV warranty ends"; when only a purchase date and a warranty period are given (for example 1 year), work out the end date yourself. If the content has both a payment due date and an expiry, use the payment due date).
                "entities" (array, at most 6, of specific people, places, projects or organisations named in the content, as {"name": proper name as written, "type": "person" | "place" | "project" | "org", "note": one short fact this content adds about them, e.g. "recommended Toit for dinner", "phone 98450 12345", "venue of the Dec 14 concert"}; no generic words like "bank" or "friend"; never the user themselves, so leave out the name a bill, ID, payslip, ticket or email is addressed to or signed by),
                "todos" (array, at most 4, of concrete actions the USER needs to take that the content implies, as {"text": short imperative like "Pay BESCOM bill" or "Book Goa hotel", "due": ISO date like 2026-11-28 or null}; empty if nothing is actionable),
                "product" (null, OR {"name": what it is with brand and model when visible, e.g. "Sony WH-1000XM5 wireless headphones", "brand": string or null, "model": string or null} when the capture is mainly a specific thing someone could buy: electronics, gadgets, appliances, clothes, shoes, books, toys, furniture, packaged goods or medicines. ALSO set it when the user says they want, are looking for, are thinking of getting, or are comparing such things (in a note, voice memo or link), even with no photo; when they weigh 2-3 options, join them in "name" with " vs ", e.g. "Apple Mac mini vs Apple Mac Studio", and leave brand/model null. Null for receipts, things already bought, food being eaten, places, people, services and documents),
                "intents" (array, at most 4, of things the user means to do that the content states, each one of:
                  {"type": "gift", "subject": the gift idea, "person": who it's for} for gift ideas ("Priya would love that blue scarf");
                  {"type": "owe", "subject": what for or "", "person": the other person, "amount": number or null, "direction": "owed_to_me" | "i_owe"} for money lent or borrowed ("lent Ravi 2000", "Arun owes me for dinner", "I owe Meera 500");
                  {"type": "watch", "subject": film or show title with season, "person": who to watch it with, if said} or {"type": "read", "subject": book title and author} for things to watch or read later;
                  {"type": "place_task", "subject": short task like "buy batteries", "place": where, as said, e.g. "a mall", "a pharmacy", "Phoenix Marketcity"} for things to do when at or near a kind of place or a named place;
                  {"type": "try_place", "subject": the place's name, "place": area or city if said, "person": who to go with, if said, "kind": one of "food", "cafe", "bar", "theatre", "music", "comedy", "museum", "outdoors", "shopping", "activity", "wellness", "temple"} for a named place to try or visit some day: restaurants, cafés, bakeries, bars, pubs, breweries, theatres, cinemas, gig and comedy venues, museums, galleries, parks, lakes, viewpoints, temples, bookstores, markets, shops, bowling, go-karting, gaming cafés, escape rooms, pottery or art classes, spas, salons, gyms and studios;
                  {"type": "trip", "subject": destination, "place": when, e.g. "January", or null} for a trip being planned;
                  {"type": "cancel", "subject": the service or subscription} for something to cancel;
                  {{MOREKINDS}}.
                  Dates as ISO (today is {{TODAY}}). Optional on any of them: "every" (days between repeats) and "target" (a number), only when stated.
                  Empty array if none. Don't repeat a plain reminder or to-do here unless it is one of these types).

                Captured content:
                {{RAW}}
            """.trimIndent().replace("{{MOREKINDS}}", com.keepsakeai.app.intents.engine.IntentKinds.promptLines())
                .replace("{{TODAY}}", java.time.LocalDate.now().toString()).replace("{{RAW}}", rawText.take(6000)).replace("{{HINT}}", hint.orEmpty()).replace(
                "{{PHOTO}}",
                if (imageJpeg != null) "A photo of the capture is attached. Read ALL text in it in any language (Tamil, Hindi, Kannada, handwriting, stylised poster fonts) plus visual details, and combine it with the on-device text below, which may be incomplete or garbled. Write the title and summary in English." else ""
            )

            val feature = when {
                grounded -> "sort capture + find place"
                hint != null -> "read email"
                else -> "sort capture"
            }
            val maps = grounded && at != null && mapsEnabled()
            var result = callGemini(geminiKey, prompt, grounded = grounded, feature = feature, imageJpeg = imageJpeg, maps = maps, latLng = at)
            // Search grounding isn't available on every model: fall back to a plain read.
            if (grounded && (result.isError || parseAnalyzedJson(result.content, rawText) == null)) {
                result = callGemini(geminiKey, prompt, feature = "sort capture", imageJpeg = imageJpeg)
            }
            if (!result.isError) {
                parseAnalyzedJson(result.content, rawText)?.let { return@withContext it }
            }
        }
        localHeuristicAnalyze(rawText)
    }

    /** Transcribes a voice journal (any language mix); returns null without a key or on failure. */
    /**
     * Where to buy a product in India, using Google Search: the exact model, a price range, online stores with links,
     * and shops near [near] with Google Maps links. Short markdown, or null without a Gemini key or on failure.
     */
    suspend fun whereToBuy(product: String, near: String?): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val options = product.split(Regex("\\s+vs\\.?\\s+", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }
        val prompt = if (options.size > 1) """
            I'm deciding between: ${options.joinToString(" / ") { "\"$it\"" }}. I'm in India${near?.let { ", near $it" } ?: ""}.
            Use Google Search and reply in short markdown:
            For each option, a heading **<name>** then: the current model in one line, a typical price range in INR, and
            2-3 stores to buy it as markdown links [Store name](url) (Apple Store India, Amazon.in, Flipkart, Croma,
            Reliance Digital, Imagine or similar), with the price there if you found it.
            ${if (near != null) "**Nearby**: 1-3 physical stores near $near that sell them, each as [Shop name](https://www.google.com/maps/search/?api=1&query=URL-encoded shop name and area)." else ""}
            **Which one**: two or three lines on who each suits and the main trade-off.
            No preamble. Don't invent stores or prices; leave a part out if you found nothing.
        """.trimIndent() else """
            I saw this product and may want to buy it: "$product". I'm in India${near?.let { ", near $it" } ?: ""}.
            Use Google Search and reply in short markdown with exactly these parts:
            **What it is**: the exact model and one line on what it's for.
            **Price**: a typical price range in INR right now (say if prices vary a lot).
            **Buy online**: 2-4 stores (Amazon.in, Flipkart, the brand's own store, Croma, Reliance Digital or similar) as
            markdown links [Store name](url) to the product or a search for it on that store, with the price there if you found it.
            ${if (near != null) "**Nearby**: 1-3 physical stores near $near that sell it, each as [Shop name](https://www.google.com/maps/search/?api=1&query=URL-encoded shop name and area)." else ""}
            **Tip**: one line, e.g. an older model that is better value, or what to check before buying.
            No preamble. Don't invent stores or prices; leave a part out if you found nothing.
        """.trimIndent()
        val r = callGemini(key, prompt, grounded = true, feature = "where to buy")
        if (r.isError || r.content.isBlank()) null else r.content.trim()
    }

    /**
     * Web-searched help for an intent, as short markdown: where to watch or buy a book, a trip outline, how to cancel.
     * Null without a Gemini key or on failure.
     */
    suspend fun intentLookup(type: String, subject: String, near: String?, `when`: String? = null): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val task = when (type) {
            "watch" -> """
                Where can I watch "$subject" in India right now? Use Google Search. Reply in short markdown:
                **Streaming**: the services it's on (Netflix, Prime Video, JioHotstar, SonyLIV, ZEE5 and so on) as links [Service](url),
                saying if it's included or rent/buy. **What it is**: one line, with the year and a rating if you find one.
                If it is in theatres in India now, add **In theatres**: [[showtimes: $subject]].
                If it is NOT out in India yet, add the confirmed release date as [[release: YYYY-MM-DD | theatres or the streaming service]]
                (today is ${java.time.LocalDate.now()}); leave it out if the date isn't confirmed or it's already out.
            """
            "read" -> """
                I want to read "$subject". Use Google Search. Reply in short markdown:
                **What it is**: author, year, one line on what it's about. **Buy in India**: 2-3 links [Store](url)
                (Amazon.in, Flipkart, the Kindle edition, Audible if there is an audiobook) with prices if you find them.
            """
            "trip" -> """
                I'm planning a trip to $subject${`when`?.let { " in $it" } ?: ""}, from ${near ?: "India"}. Use Google Search. Reply in short markdown:
                **Best time**: one line, and how ${`when` ?: "the season"} fits.
                **Rough budget**: per person per day in INR (budget / mid-range). **Don't miss**: 3-5 places or things, each with a
                [Google Maps](https://www.google.com/maps/search/?api=1&query=URL-encoded name and $subject) link.
                **Checklist**: 4-6 short items to book or pack.
            """
            // Asked separately so neither answer is long enough to time out.
            "trip_travel" -> """
                I'm planning a trip to $subject${`when`?.let { " in $it" } ?: ""}, from ${near ?: "India"}. Use Google Search.
                Reply in short markdown with only these two sections.
            """.trimIndent() + "\n" + com.keepsakeai.app.travel.TravelLinks.promptRule(java.time.LocalDate.now()) + "\n" + com.keepsakeai.app.travel.StayLinks.promptRule(java.time.LocalDate.now())
            "cancel" -> """
                How do I cancel my "$subject" subscription in India? Use Google Search. Reply in short markdown:
                **Steps**: 2-5 short numbered steps (app or website), with a direct link [Cancel page](url) to the account or
                cancellation page if there is one. **Good to know**: one line on refunds or when access ends.
            """
            "packing" -> """
                List 12 short things to pack for a trip to $subject${`when`?.let { " in $it" } ?: ""}, thinking of its weather then and
                what people do there. One item per line, 2 to 6 words each, no headings, numbering or extra text.
            """
            "address" -> """
                What is the full street address of "$subject"${near?.let { " in or near $it" } ?: ""}? Use Google Search.
                Reply with ONLY the address on one line (building, street, area, city, PIN), or NONE if you can't find this exact place.
            """
            "nearby" -> """
                List up to 3 real, currently open places that are "$subject" closest to $near. Use Google Search.
                Reply ONLY with JSON: [{"name": "...", "area": "neighbourhood, city"}]. No other text.
            """
            else -> return@withContext null
        }.trimIndent() + if (type != "nearby" && type != "address" && type != "packing") "\nNo preamble. Don't invent links or prices; leave a part out if you found nothing." else ""
        val r = callGemini(key, task, grounded = true, feature = "help with $type")
        if (r.isError || r.content.isBlank()) null else r.content.trim()
    }

    private val songJson = """Reply ONLY with JSON: [{"title": "...", "artist": "singer(s), and composer for film songs", "album": "film or album",
        "year": "YYYY", "language": "...", "why": "one short line on why it fits, without quoting more than four words of lyrics"}],
        up to 3, most likely first. Real, released songs only; an empty array [] if nothing fits.""".trimIndent()

    /** "Tamil song from the 90s, rain, something about the moon": up to three likely songs, checked with Google Search. */
    suspend fun findSongByWords(description: String): String? = findSongByWordsOrError(description).first

    /** The answer, or why there isn't one (no key, quota, network). */
    suspend fun findSongByWordsOrError(description: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null to "Add your Gemini key in Settings to search for songs."
        val prompt = """
            Which song is this? The user remembers: "$description".
            It may be a few remembered words (possibly misheard or transliterated from Tamil, Hindi, Kannada, Telugu or Malayalam),
            the tune, the film, the singer, a scene or when they heard it. Use Google Search to check.
        """.trimIndent() + "\n" + songJson
        val r = callGemini(key, prompt, grounded = true, feature = "find a song")
        if (r.isError) null to songError(r.content) else r.content to null
    }

    /** Plain words for what went wrong talking to Gemini. */
    private fun songError(raw: String): String = when {
        "429" in raw || "RESOURCE_EXHAUSTED" in raw -> "Gemini's free limit is used up for now. Try again in a minute."
        "Network error" in raw -> "No connection. Try again when you're online."
        "403" in raw || "API key" in raw -> "Gemini didn't accept your key. Check it in Settings."
        else -> "Gemini couldn't answer just now. Try again."
    }

    /** Playlists on the four services that fit the songs the user has saved; good ones and recent ones, none from [avoid]. */
    suspend fun playlistPicks(taste: List<String>, avoid: List<String>): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val prompt = """
            These are songs the user saved after hearing them (newest first):
            ${taste.joinToString("\n") { "- $it" }}

            First group their songs into 2 to 4 clusters by language, era and mood, each with a short name like
            "90s Hindi film duets", "Tamil melodies" or "Indie chill" (a song can sit in one cluster only; skip a cluster of one).
            Then use Google Search to find 1 or 2 real, public playlists per cluster (up to 8 in all), spread across Spotify,
            YouTube Music, JioSaavn and Apple Music (India). Mix the best-known, well-followed ones with ones that are new or
            freshly updated this month. ${if (avoid.isNotEmpty()) "Don't suggest these again: ${avoid.take(40).joinToString("; ")}." else ""}
            Reply ONLY with JSON: [{"cluster": "the cluster's short name", "service": "Spotify | YouTube Music | JioSaavn | Apple Music", "name": "exact playlist name",
            "url": "the playlist's own link if you found it, else null", "why": "one short line tying it to their songs",
            "new": true if it is new or freshly updated}]. Don't invent playlists or links.
        """.trimIndent()
        val r = callGemini(key, prompt, grounded = true, feature = "playlists for you")
        if (r.isError) null else r.content
    }

    /** A clip of music playing nearby, or the user humming/singing: what song is it? */
    suspend fun findSongByAudio(m4a: ByteArray, humming: Boolean): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null to "Add your Gemini key in Settings to search for songs."
        val what = if (humming) "the user humming or singing a song from memory (tune may be rough, words may be wrong or missing)"
            else "a song playing near the user's phone (may be noisy: a café, a car, a TV)"
        val prompt = """
            This audio is $what. Identify the song. Listen to the melody, rhythm, instruments, voice and language, and any words.
            Use Google Search to confirm what you hear. Reply ONLY with JSON:
            {"heard": "a short description of what you hear: language, voice, tempo, and up to 8 words you can make out",
             "matches": [{"title": "...", "artist": "...", "album": "film or album", "year": "YYYY", "language": "...",
                          "why": "one short line, without quoting more than four words of lyrics"}]}
            Up to 3 matches, most likely first; an empty matches array if you can't tell.
        """.trimIndent()
        val r = callGemini(key, prompt, grounded = true, feature = "what's this song", audio = m4a)
        if (r.isError) null to songError(r.content) else r.content to null
    }

    suspend fun transcribeAudio(m4a: ByteArray): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val prompt = "This is the user's spoken journal entry. Transcribe it faithfully in the language(s) spoken " +
            "(English, Tamil, Hindi, Kannada or a mix), with light punctuation and no commentary. If any of it is not in English, " +
            "add an English translation after the transcript on a new line starting with 'English:'. If nothing intelligible was said, reply with exactly: (silence)"
        val r = callGemini(key, prompt, feature = "voice journal", audio = m4a)
        if (r.isError) null else r.content.trim().takeIf { it.isNotBlank() && it != "(silence)" }
    }

    /**
     * Finds people, places, projects and organisations in older memories, in one call per batch.
     * Returns memory id → mentions. Empty without a Gemini key.
     */
    suspend fun extractEntities(memories: List<MemoryEntity>): Map<Long, List<EntityMention>> = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank() || memories.isEmpty()) return@withContext emptyMap()
        val prompt = buildString {
            append("For each numbered memory, list the specific people, places, projects or organisations it names. ")
            append("Reply with ONLY JSON: {\"items\": [{\"n\": number, \"entities\": [{\"name\": string, \"type\": \"person\"|\"place\"|\"project\"|\"org\", \"note\": short fact the memory adds}]}]}. ")
            append("Skip generic words (bank, friend, office), and never list the user themselves: leave out the name a bill, ID, payslip, ticket or email is addressed to or signed by. Use [] when none.\n\n")
            memories.forEachIndexed { i, m ->
                append("${i + 1}. ${m.title}: ${m.aiSummary} | ${m.rawContent.take(300).replace('\n', ' ')}\n")
            }
        }
        val r = callGemini(key, prompt, feature = "find people & places")
        if (r.isError) return@withContext emptyMap()
        runCatching {
            val obj = JSONObject(r.content.substring(r.content.indexOf('{'), r.content.lastIndexOf('}') + 1))
            val items = obj.getJSONArray("items")
            List(items.length()) { items.getJSONObject(it) }.mapNotNull { it2 ->
                val m = memories.getOrNull(it2.optInt("n") - 1) ?: return@mapNotNull null
                val ents = it2.optJSONArray("entities") ?: JSONArray()
                m.id to List(ents.length()) { j -> ents.getJSONObject(j) }.mapNotNull { e ->
                    e.optString("name").trim().takeIf { it.length >= 2 }?.let { EntityMention(it, e.optString("type", "person"), e.optString("note")) }
                }
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    /**
     * Sorts payee names the keyword rules couldn't place, in one Gemini call.
     * Returns name → category; empty when there's no key or the call fails.
     */
    suspend fun categorizeMerchants(names: List<String>): Map<String, String> = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank() || names.isEmpty()) return@withContext emptyMap()
        val allowed = listOf("Food", "Transport", "Shopping", "Bills", "Entertainment", "Health", "Other")
        val prompt = buildString {
            append("Classify each Indian merchant or UPI payee below into exactly one of: ")
            append(allowed.joinToString(", "))
            append(". Person names and phone-number payees are Other. ")
            append("Reply with ONLY a JSON object mapping each name exactly as given to its category.\n\n")
            names.forEach { append(it).append('\n') }
        }
        val r = callGemini(key, prompt, feature = "sort payees")
        if (r.isError) return@withContext emptyMap()
        runCatching {
            val json = r.content.substringAfter('{', "").substringBeforeLast('}', "")
            val obj = JSONObject("{$json}")
            names.mapNotNull { n -> obj.optString(n).takeIf { it in allowed }?.let { n to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    /**
     * Mind Pilot Ask Mode: queries selected AI models in parallel using saved MindSpace memories as context.
     */
    suspend fun askMindPilot(
        query: String,
        providers: Set<AiProvider>,
        memories: List<MemoryEntity>,
        agentMode: Boolean,
        deviceContext: String = "",
        moneyContext: String = "",
        factsContext: String = "",
        todosContext: String = ""
    ): List<MindPilotResponse> = coroutineScope {
        val contextBlock = if (memories.isEmpty()) {
            "No saved memories yet."
        } else {
            val df = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH)
            memories.take(12).mapIndexed { i, m ->
                "[${i + 1}] ${m.title} (${m.collectionName}, saved ${df.format(java.util.Date(m.createdAt))}): ${m.aiSummary}" +
                    m.rawContent.take(400).replace("\n", " ").let { if (it.isNotBlank() && it != m.aiSummary) " | details: $it" else "" }
            }.joinToString("\n")
        }

        val fullPrompt = if (agentMode) {
            """
            You are AI Mind Pilot in Agent Mode. Using the user's saved MindSpace context below, produce a concrete, step-by-step execution plan (including file/itinerary/action structure) to accomplish their goal.
            
            {{DEVICE}}

            What you know about the user (facts they taught trove):
            {{FACTS}}

            The user's open to-dos:
            {{TODOS}}

            The user's spending (computed by the app; trust these totals, quote amounts in ₹,
            and say when the data doesn't cover what was asked.
            Paying off a credit card bill is not spending: never list it as a spend):
            {{MONEY}}

            Saved Context:
            {{CONTEXT}}
            
            {{PLACERULE}}

            Goal: {{QUERY}}
            """.trimIndent().replace("{{DEVICE}}", deviceContext).replace("{{CONTEXT}}", contextBlock).replace("{{PLACERULE}}", PlaceMarkers.PROMPT_RULE + "\n" + com.keepsakeai.app.travel.TravelLinks.promptRule(java.time.LocalDate.now()) + "\n" + com.keepsakeai.app.travel.StayLinks.promptRule(java.time.LocalDate.now())).replace("{{QUERY}}", query).replace("{{MONEY}}", moneyContext.ifBlank { "No payments recorded." }).replace("{{FACTS}}", factsContext.ifBlank { "None yet." }).replace("{{TODOS}}", todosContext.ifBlank { "None." })
        } else {
            """
            You are trove Pilot, the user's personal assistant. Answer concisely.
            Use the device context (date, time, location) for anything time- or place-dependent,
            search the web for live information such as weather, news or opening hours,
            and use the user's saved memories when relevant. Never ask for the user's location
            if it is given below. When you use a saved memory, cite it inline by its number, like [2].
            Only cite numbers listed under Saved Context, and never invent memories.

            {{DEVICE}}

            What you know about the user (facts they taught trove):
            {{FACTS}}

            The user's open to-dos:
            {{TODOS}}

            The user's spending (computed by the app; trust these totals, quote amounts in ₹,
            and say when the data doesn't cover what was asked.
            Paying off a credit card bill is not spending: never list it as a spend):
            {{MONEY}}

            Saved Context:
            {{CONTEXT}}
            
            {{PLACERULE}}

            Question: {{QUERY}}
            """.trimIndent().replace("{{DEVICE}}", deviceContext).replace("{{CONTEXT}}", contextBlock).replace("{{PLACERULE}}", PlaceMarkers.PROMPT_RULE + "\n" + com.keepsakeai.app.travel.TravelLinks.promptRule(java.time.LocalDate.now()) + "\n" + com.keepsakeai.app.travel.StayLinks.promptRule(java.time.LocalDate.now())).replace("{{QUERY}}", query).replace("{{MONEY}}", moneyContext.ifBlank { "No payments recorded." }).replace("{{FACTS}}", factsContext.ifBlank { "None yet." }).replace("{{TODOS}}", todosContext.ifBlank { "None." })
        }

        providers.map { provider ->
            async(Dispatchers.IO) {
                when (provider) {
                    AiProvider.GEMINI -> {
                        val key = keyStore.geminiKey
                        if (key.isBlank()) localFallbackResponse(provider, query, memories, agentMode)
                        else {
                            val maps = mapsEnabled()
                            callGemini(
                                key, if (maps) MAPS_PILOT_RULE + "\n\n" + fullPrompt else fullPrompt,
                                grounded = true, maps = maps, latLng = here(), placeSources = true
                            )
                        }
                    }
                    AiProvider.OPENAI -> {
                        val key = keyStore.openAiKey
                        if (key.isBlank()) localFallbackResponse(provider, query, memories, agentMode)
                        else callOpenAi(key, fullPrompt)
                    }
                    AiProvider.PERPLEXITY -> {
                        val key = keyStore.perplexityKey
                        if (key.isBlank()) localFallbackResponse(provider, query, memories, agentMode)
                        else callPerplexity(key, fullPrompt)
                    }
                }
            }
        }.awaitAll()
    }

    /** A web-searched answer to [prompt] as written (e.g. asking for JSON). Null without a key or on error. */
    suspend fun webAnswerRaw(prompt: String, feature: String): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val r = callGemini(key, prompt, grounded = true, feature = feature)
        if (r.isError) null else r.content
    }

    /** A short web-searched answer, for agents. Null without a key or on error. */
    suspend fun webAnswer(question: String): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val r = callGemini(key, "Answer briefly and factually, with numbers and names where useful. Say if you couldn't find it.\n\n$question", grounded = true, feature = "agent web search")
        if (r.isError) null else r.content
    }

    /**
     * A Google Maps lookup for agents: real places with rating, price, hours and closed days, ending with the
     * Maps places used. Falls back to web search when the key has no Maps. Null without a key or on error.
     */
    suspend fun mapsAnswer(question: String, near: Pair<Double, Double>? = null): String? = withContext(Dispatchers.IO) {
        val key = keyStore.geminiKey
        if (key.isBlank()) return@withContext null
        val maps = mapsEnabled()
        val r = callGemini(
            key,
            "Use Google Maps. For each place give its name, area, rating, rough price (per night for stays, per person for food), " +
                "today's and weekly opening hours with any closed days, and one line on why it fits. Be brief and factual.\n\n$question",
            grounded = true, feature = "agent maps search", maps = maps, latLng = near, placeSources = true
        )
        if (r.isError) null else r.content
    }

    /** The Gemini model that last answered, so agents start with a working one. */
    fun currentGeminiModel(): String? = workingGeminiModel
    fun geminiModels(): List<String> = listOfNotNull(workingGeminiModel) + geminiModelCandidates.filter { it != workingGeminiModel }

    /**
     * Google retires Gemini model IDs regularly, so try a list of candidates and
     * remember whichever one answers. If Google's 404 names a replacement model,
     * that one is tried first.
     */
    @Volatile private var workingGeminiModel: String? = null

    private val geminiModelCandidates = listOf(
        "gemini-flash-latest",
        "gemini-3.8-flash",
        "gemini-3.7-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash",
        "gemini-2.5-flash"
    )

    private val MAPS_PILOT_RULE = """
        You can use Google Maps. For any restaurant, café, shop, venue, attraction or stay, check Google Maps for live facts:
        whether it is open now and today's hours, rating, price level and the area it's in, and say these plainly.
        For "near me" or "nearby", use the user's location. Prefer places with good ratings, and say if something is closed.
    """.trimIndent()

    /** Every outgoing AI call is reported here (provider, feature, prompt) for the activity log. */
    var auditSink: ((provider: String, feature: String, prompt: String) -> Unit)? = null

    private fun audit(provider: String, feature: String, prompt: String) {
        runCatching { auditSink?.invoke(provider, feature, prompt) }
    }

    private fun callGemini(
        apiKey: String,
        prompt: String,
        grounded: Boolean = false,
        feature: String = "ask pilot",
        imageJpeg: ByteArray? = null,
        audio: ByteArray? = null,
        maps: Boolean = false,
        latLng: Pair<Double, Double>? = null,
        placeSources: Boolean = false,
    ): MindPilotResponse {
        audit("Gemini", feature + (if (grounded) " + web search" else "") + (if (maps) " + Google Maps" else "") + (if (imageJpeg != null) " + photo" else "") + (if (audio != null) " + audio" else ""), prompt)
        val parts = JSONArray()
        listOfNotNull(imageJpeg?.let { "image/jpeg" to it }, audio?.let { "audio/mp4" to it }).forEach { (mime, bytes) ->
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", mime).put("data", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                )
            )
        }
        parts.put(JSONObject().put("text", prompt))
        val bodyObj = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
        val tools = JSONArray()
        // Live Google Search grounding: weather, news, places.
        if (grounded) tools.put(JSONObject().put("google_search", JSONObject()))
        // Google Maps grounding: venues, hours, open now, ratings (paid keys).
        if (maps) tools.put(JSONObject().put("google_maps", JSONObject()))
        if (tools.length() > 0) bodyObj.put("tools", tools)
        if (maps && latLng != null) {
            bodyObj.put(
                "toolConfig",
                JSONObject().put("retrievalConfig", JSONObject().put("latLng", JSONObject().put("latitude", latLng.first).put("longitude", latLng.second)))
            )
        }
        val bodyJson = bodyObj.toString()

        val queue = ArrayDeque<String>()
        workingGeminiModel?.let { queue.add(it) }
        geminiModelCandidates.forEach { if (it !in queue) queue.add(it) }
        val tried = mutableSetOf<String>()
        var lastError = "Gemini error: no model available"

        while (queue.isNotEmpty()) {
            val model = queue.removeFirst()
            if (!tried.add(model)) continue
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val outcome = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()
                (if (grounded) groundedClient else client).newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.code == 404 || (resp.code == 400 && raw.contains("model", ignoreCase = true) && raw.contains("not", ignoreCase = true))) {
                        Regex("""use models/([A-Za-z0-9.\-]+)""").find(raw)?.groupValues?.get(1)?.let { suggested ->
                            if (suggested !in tried) queue.addFirst(suggested)
                        }
                        lastError = "Gemini error (${resp.code}) for $model"
                        return@use null
                    }
                    if (!resp.isSuccessful) {
                        // Maps refused (model or region): keep web search and try again without it.
                        if (maps && resp.code in setOf(400, 403)) return callGemini(apiKey, prompt, grounded = grounded, feature = feature, imageJpeg = imageJpeg, audio = audio, placeSources = placeSources)
                        if (grounded && resp.code == 400) return callGemini(apiKey, prompt, grounded = false, feature = feature, imageJpeg = imageJpeg, audio = audio)
                        return MindPilotResponse(AiProvider.GEMINI, "Gemini error (${resp.code}): $raw", isError = true)
                    }
                    val candidate = JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                    val parts = candidate
                        .getJSONObject("content")
                        .getJSONArray("parts")
                    val text = buildString {
                        for (i in 0 until parts.length()) {
                            val p = parts.getJSONObject(i)
                            if (p.optBoolean("thought", false)) continue
                            append(p.optString("text"))
                        }
                    }
                    workingGeminiModel = model
                    val sources = if (placeSources) MapsSources.line(MapsSources.places(candidate)) else ""
                    MindPilotResponse(AiProvider.GEMINI, text.trim() + sources)
                }
            }.getOrElse {
                // A web search that ran out of time: answer once more without it, which is much quicker.
                if (grounded && it is java.io.InterruptedIOException) {
                    return callGemini(apiKey, prompt, grounded = false, feature = feature, imageJpeg = imageJpeg, audio = audio)
                }
                return MindPilotResponse(AiProvider.GEMINI, "Network error: ${it.localizedMessage}", isError = true)
            }
            if (outcome != null) return outcome
        }
        return MindPilotResponse(AiProvider.GEMINI, lastError, isError = true)
    }

    private fun callOpenAi(apiKey: String, prompt: String): MindPilotResponse {
        audit("ChatGPT", "ask pilot", prompt)
        val bodyJson = JSONObject()
            .put("model", "gpt-4o-mini")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        return runCatching {
            val req = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return MindPilotResponse(AiProvider.OPENAI, "OpenAI error (${resp.code})", isError = true)
                }
                val text = JSONObject(raw)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                MindPilotResponse(AiProvider.OPENAI, text.trim())
            }
        }.getOrElse {
            MindPilotResponse(AiProvider.OPENAI, "Network error: ${it.localizedMessage}", isError = true)
        }
    }

    private fun callPerplexity(apiKey: String, prompt: String): MindPilotResponse {
        audit("Perplexity", "ask pilot", prompt)
        val bodyJson = JSONObject()
            .put("model", "sonar")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        return runCatching {
            val req = Request.Builder()
                .url("https://api.perplexity.ai/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return MindPilotResponse(AiProvider.PERPLEXITY, "Perplexity error (${resp.code})", isError = true)
                }
                val text = JSONObject(raw)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                MindPilotResponse(AiProvider.PERPLEXITY, text.trim())
            }
        }.getOrElse {
            MindPilotResponse(AiProvider.PERPLEXITY, "Network error: ${it.localizedMessage}", isError = true)
        }
    }

    private fun parseAnalyzedJson(rawResponse: String, fallbackText: String): AnalyzedCapture? {
        return runCatching {
            val start = rawResponse.indexOf('{')
            val end = rawResponse.lastIndexOf('}')
            val obj = JSONObject(rawResponse.substring(start, end + 1))
            val tagsArr = obj.optJSONArray("tags") ?: JSONArray()
            val tags = List(tagsArr.length()) { idx -> tagsArr.getString(idx) }
            val expObj = obj.optJSONObject("expense")
            val expense = expObj?.let {
                DetectedExpense(
                    merchant = it.optString("merchant", "Unknown"),
                    amount = it.optDouble("amount", 0.0),
                    currency = it.optString("currency", keyStore.defaultCurrency),
                    category = it.optString("category", "Other")
                )
            }
            AnalyzedCapture(
                title = obj.optString("title", fallbackText.take(36)),
                summary = obj.optString("summary", fallbackText.take(120)),
                collection = obj.optString("collection", "General"),
                tags = tags,
                detectedExpense = expense?.takeIf { it.amount > 0.0 },
                facts = obj.optJSONArray("facts")?.let { arr ->
                    List(arr.length()) { i -> arr.optJSONObject(i) }
                        .mapNotNull { o -> o?.optString("fact")?.takeIf { it.isNotBlank() }?.let { it to o.optString("category", "Profile") } }
                        .take(3)
                } ?: emptyList(),
                thread = obj.optString("thread").takeIf { it.isNotBlank() && it != "null" },
                worthKeeping = obj.optBoolean("keep", true),
                entities = obj.optJSONArray("entities")?.let { arr ->
                    List(arr.length()) { i -> arr.optJSONObject(i) }.mapNotNull { o ->
                        o?.optString("name")?.trim()?.takeIf { it.length >= 2 }?.let { EntityMention(it, o.optString("type", "person"), o.optString("note")) }
                    }.take(6)
                } ?: emptyList(),
                todos = obj.optJSONArray("todos")?.let { arr ->
                    List(arr.length()) { i -> arr.optJSONObject(i) }.mapNotNull { o ->
                        o?.optString("text")?.trim()?.takeIf { it.length >= 3 }?.let { t ->
                            val due = runCatching {
                                java.time.LocalDate.parse(o.optString("due").take(10)).atTime(9, 0)
                                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }.getOrNull()
                            TodoSuggestion(t, due)
                        }
                    }.take(4)
                } ?: emptyList(),
                reminder = obj.optJSONObject("reminder")?.let { r ->
                    val at = runCatching {
                        java.time.LocalDateTime.parse(r.optString("datetime").take(16))
                            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }.getOrNull()
                    val title = r.optString("title")
                    if (at != null && at > System.currentTimeMillis() - 12 * 60 * 60 * 1000 && title.isNotBlank())
                        ReminderSuggestion(title.take(60), at, r.optString("kind", "event"), r.optBoolean("has_time", true)) else null
                },
                intents = obj.optJSONArray("intents")?.let { arr ->
                    List(arr.length()) { i -> arr.optJSONObject(i) }.filterNotNull().mapNotNull { o ->
                        val type = o.optString("type").trim().lowercase()
                        val subject = o.optString("subject").trim()
                        fun str(k: String) = o.optString(k).trim().takeIf { it.isNotBlank() && it != "null" }
                        if (type !in com.keepsakeai.app.intents.engine.IntentKinds.ids || type == "todo") null
                        else if (subject.isBlank() && type != "owe") null
                        else CaptureIntent(
                            type, subject.take(100), str("person")?.take(48), str("place")?.take(80),
                            o.optDouble("amount", Double.NaN).takeIf { !it.isNaN() && it > 0 },
                            str("direction"),
                            str("kind")?.lowercase()?.takeIf { it in com.keepsakeai.app.places.BucketList.KINDS },
                            str("due")?.take(25),
                            o.optInt("every", 0).takeIf { it in 1..3650 },
                            o.optDouble("target", Double.NaN).takeIf { !it.isNaN() && it > 0 },
                            str("category")?.replaceFirstChar { it.uppercase() }
                                ?.takeIf { it in listOf("Food", "Transport", "Shopping", "Bills", "Health", "Entertainment", "Other") },
                        )
                    }.take(4)
                } ?: emptyList(),
                product = obj.optJSONObject("product")?.let { p ->
                    val name = p.optString("name").trim()
                    if (name.length < 3) null
                    else ProductInfo(name.take(80), p.optString("brand").takeIf { it.isNotBlank() && it != "null" }, p.optString("model").takeIf { it.isNotBlank() && it != "null" })
                }
            )
        }.getOrNull()
    }

    private fun localHeuristicAnalyze(rawText: String): AnalyzedCapture {
        val lower = rawText.lowercase()
        val collection = when {
            listOf("flight", "hotel", "trip", "train", "bali", "itinerary").any { it in lower } -> "Travel"
            listOf("paid", "rs", "inr", "usd", "₹", "$", "receipt", "total", "upi").any { it in lower } -> "Receipts"
            listOf("youtube.com", "youtu.be", "tiktok.com").any { it in lower } -> "Watch Later"
            listOf("exam", "notes", "lecture", "study", "chapter").any { it in lower } -> "Study Notes"
            listOf("meeting", "calendar", "event", "ticket").any { it in lower } -> "Events"
            else -> "Personal Projects"
        }

        val amountRegex = Regex("""(?:₹|rs\.?|inr|\$|usd)\s*([0-9]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
        val match = amountRegex.find(rawText)
        val detectedExpense = match?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { amt ->
            val category = when {
                listOf("swiggy", "zomato", "cafe", "coffee", "food", "restaurant").any { it in lower } -> "Food"
                listOf("uber", "ola", "metro", "flight", "fuel", "cab").any { it in lower } -> "Transport"
                listOf("amazon", "flipkart", "store", "mall").any { it in lower } -> "Shopping"
                else -> "Other"
            }
            DetectedExpense(
                merchant = rawText.lineSequence().firstOrNull()?.take(24) ?: "Captured Receipt",
                amount = amt,
                currency = keyStore.defaultCurrency,
                category = category
            )
        }

        val firstLine = rawText.lineSequence().firstOrNull { it.isNotBlank() } ?: "Captured Memory"
        return AnalyzedCapture(
            title = firstLine.take(42),
            summary = rawText.trim().take(140),
            collection = collection,
            tags = listOf(collection.lowercase().replace(" ", "-"), "local-capture"),
            detectedExpense = detectedExpense
        )
    }

    private fun localFallbackResponse(
        provider: AiProvider,
        query: String,
        memories: List<MemoryEntity>,
        agentMode: Boolean
    ): MindPilotResponse {
        val matches = memories.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.rawContent.contains(query, ignoreCase = true) ||
                it.collectionName.contains(query, ignoreCase = true)
        }
        val modeNote = if (agentMode) "[Agent Mode Demo]" else "[Ask Mode Demo]"
        val contextSummary = if (matches.isNotEmpty()) {
            "Matched ${matches.size} saved memories: " + matches.take(3).joinToString("; ") { it.title }
        } else {
            "Found ${memories.size} total saved memories in local Room DB."
        }
        return MindPilotResponse(
            provider = provider,
            content = "$modeNote Add your ${provider.displayName} API key in Settings for live cloud reasoning.\n\nLocal context check: $contextSummary"
        )
    }
}
