package com.keepsakeai.app.ui

import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import android.app.Application
import android.net.Uri
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.ai.AiProvider
import com.keepsakeai.app.ai.MindPilotResponse
import com.keepsakeai.app.ai.ScoredMemory
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.DigestSuggestionEntity
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.capture.UpiSmsInboxScanner
import com.keepsakeai.app.context.DeviceContext
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.PendingUpiTransactionEntity
import com.keepsakeai.app.data.local.PersonalFactEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.finance.FinanceGuard
import com.keepsakeai.app.data.preferences.KeepReminder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.keepsakeai.app.ui.spend.spendDigest
import com.keepsakeai.app.ui.spend.isMoneyQuestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [savedState] keeps the cards you had open, so if Android closes trove in the background to free memory,
 * coming back reopens them instead of starting from the home screen.
 */
class MindSpaceViewModel(
    application: Application,
    private val savedState: androidx.lifecycle.SavedStateHandle,
) : AndroidViewModel(application) {

    private val app = application as MindSpaceApp
    private val dao = app.database.dao()

    val selectedCollection = MutableStateFlow<String?>(null)
    val searchQuery = MutableStateFlow("")
    val semanticResults = MutableStateFlow<List<ScoredMemory>>(emptyList())
    val isCapturing = MutableStateFlow(false)
    val statusMessage = MutableStateFlow<String?>(null)

    val allMemories = dao.observeAllMemories()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val collections = dao.observeCollections()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val filteredMemories: StateFlow<List<MemoryEntity>> =
        combine(allMemories, selectedCollection) { list, col ->
            if (col == null) list else list.filter { it.collectionName == col }
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val expenses: StateFlow<List<ExpenseEntity>> = dao.observeAllExpenses()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Money that only moved between own accounts. Kept, but never counted as spending. */
    val transfers: StateFlow<List<ExpenseEntity>> = dao.observeTransfers()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Deposits, funds and other money put away. Kept, but never counted as spending. */
    val investments: StateFlow<List<ExpenseEntity>> = dao.observeInvestments()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val guard by lazy { FinanceGuard(dao, com.keepsakeai.app.data.preferences.MoneyPrefs(app)) }

    val pendingUpi: StateFlow<List<PendingUpiTransactionEntity>> = dao.observePendingUpi()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val suggestions: StateFlow<List<DigestSuggestionEntity>> = dao.observeLatestSuggestions()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Mind Pilot state
    val selectedProviders = MutableStateFlow(setOf(AiProvider.GEMINI, AiProvider.OPENAI))
    val agentModeEnabled = MutableStateFlow(false)
    val useMemoryContext = MutableStateFlow(true)
    val isAskingPilot = MutableStateFlow(false)
    val pilotResponses = MutableStateFlow<List<MindPilotResponse>>(emptyList())
    /** Memories handed to Pilot for the current answer, by id (for citation chips). */
    val pilotSources = MutableStateFlow<Map<Long, MemoryEntity>>(emptyMap())
    val currentPlace = MutableStateFlow<String?>(null)
    /** Memory pages open on top of everything; back steps through related memories. */
    val memoryStack = MutableStateFlow<List<Long>>(savedState.get<LongArray>(KEY_MEMORY_STACK)?.toList().orEmpty())
    init {
        viewModelScope.launch { memoryStack.collect { savedState[KEY_MEMORY_STACK] = it.toLongArray() } }
    }
    fun openMemory(id: Long) { memoryStack.value = memoryStack.value + id }
    fun closeMemory() { memoryStack.value = memoryStack.value.dropLast(1) }
    fun closeAllMemories() { memoryStack.value = emptyList() }

    fun observeMemory(id: Long) = dao.observeMemory(id)

    /** Memories closest in meaning, with same-thread memories first. */
    suspend fun relatedTo(m: MemoryEntity): List<MemoryEntity> {
        val all = dao.getRecentMemories(400).filter { it.id != m.id }
        val sameThread = all.filter { m.threadKey.isNotBlank() && m.threadKey != "General" && it.threadKey == m.threadKey }.take(4)
        val similar = app.vectorSearch.rankMemories("${m.title} ${m.aiSummary} ${m.tagsCsv.replace(',', ' ')}", all, topK = 8)
            .filter { it.similarity > app.vectorSearch.relatedThreshold() }.map { it.memory }
        return (sameThread + similar).distinctBy { it.id }.take(6)
    }

    fun updateMemory(m: MemoryEntity) {
        viewModelScope.launch {
            val vec = app.vectorSearch.embedText("${m.title} ${m.aiSummary} ${m.rawContent.take(500)} ${m.tagsCsv}")
            dao.updateMemory(m.copy(embeddingCsv = app.vectorSearch.encodeVector(vec)))
            statusMessage.value = "Saved changes"
            refreshWidget()
            // Ticked off, unticked or "with someone" on the card: keep the intents engine in step.
            runCatching { com.keepsakeai.app.intents.engine.IntentEngine.reconcile(app, force = true) }
        }
    }

    /** Names the place a memory was kept at: rewrites its Location line, and files it under Places. */
    /** Pins a bucket-list place to where it really is, from a name or address you type. */
    fun setSpot(m: MemoryEntity, where: String, onDone: (Boolean) -> Unit = {}) {
        val clean = where.trim()
        if (clean.length < 3) return
        viewModelScope.launch {
            val name = com.keepsakeai.app.places.BucketList.name(m)
            val at = com.keepsakeai.app.intents.IntentActions.findSpot(app, if (clean.contains(name, true)) clean else "$name, $clean", null)
                ?: DeviceContext.coordsFor(app, clean)
            if (at == null) { statusMessage.value = "Couldn't find that. Try the street and area."; onDone(false); return@launch }
            dao.updateMemory(m.copy(rawContent = com.keepsakeai.app.places.BucketList.withSpot(m.rawContent, at.first, at.second, clean)))
            com.keepsakeai.app.intents.PlaceAlerts.sync(app, afterMs = 1500)
            statusMessage.value = "Nearby reminder set for $name"
            onDone(true)
        }
    }

    fun setPlace(m: MemoryEntity, name: String) {
        val clean = name.trim()
        if (clean.length < 2) return
        viewModelScope.launch {
            val coords = (m.lat to m.lng).let { (a, b) -> if (a != null && b != null) a to b else null }
                ?: com.keepsakeai.app.places.NearHere.parseCoords(m.rawContent)
                ?: DeviceContext.coordsFor(app, clean)
            val raw = com.keepsakeai.app.places.PlaceTag.withPlace(m.rawContent, clean, coords?.first, coords?.second)
            val vec = app.vectorSearch.embedText("${m.title} ${m.aiSummary} $clean ${m.tagsCsv}")
            dao.updateMemory(m.copy(rawContent = raw, lat = coords?.first, lng = coords?.second, embeddingCsv = app.vectorSearch.encodeVector(vec)))
            entityStore.addMention("place", clean, m.title.take(80), m.id, m.createdAt)
            entities.value = entityStore.all()
            statusMessage.value = "Place set to $clean"
        }
    }

    /** Full-screen overlay currently shown ("review", "ai_log") or null. */
    val overlay = MutableStateFlow<String?>(null)

    val aiLogs = dao.observeAiAuditLogs().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun clearAiLogs() { viewModelScope.launch { dao.clearAiAuditLogs() } }

    /** A question to pre-fill in Pilot (set from Spend, widget or reminders). */
    val pilotDraft = MutableStateFlow<String?>(null)

    // ── Pilot about one card ─────────────────────────────────────
    /** The card Pilot is being asked about (shown as a chip in Pilot), or null. */
    val pilotFocus = MutableStateFlow<MemoryEntity?>(null)
    /** The question behind the answers on screen, for saving them. */
    val pilotLastQuestion = MutableStateFlow("")
    /** Card ids being re-summarised, for a spinner on the button. */
    val refreshingSummary = MutableStateFlow<Set<Long>>(emptySet())

    /** Open Pilot to ask your own questions about [m]; answers can then be added to it. */
    fun askAbout(m: MemoryEntity) {
        pilotFocus.value = m
        pilotResponses.value = emptyList()
        closeAllMemories()
        pilotDraft.value = ""   // switches to Pilot; a blank draft asks nothing
    }

    private fun today() = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date())

    private suspend fun saveWithEmbedding(m: MemoryEntity) {
        val vec = app.vectorSearch.embedText(com.keepsakeai.app.explore.Explorations.embedText(m.title, m.aiSummary, m.rawContent, m.tagsCsv))
        dao.updateMemory(m.copy(embeddingCsv = app.vectorSearch.encodeVector(vec)))
    }

    /** Adds a Pilot answer, with its question, to the end of a card (the focused one unless [targetId] is given). */
    fun addPilotAnswerToCard(resp: MindPilotResponse, targetId: Long? = null) {
        val id = targetId ?: pilotFocus.value?.id ?: return
        viewModelScope.launch {
            val card = dao.observeMemory(id).first() ?: return@launch
            val answer = com.keepsakeai.app.explore.Explorations.clean(com.keepsakeai.app.ai.PlaceMarkers.parse(resp.content).text)
            val q = pilotLastQuestion.value.ifBlank { "Explored with Pilot" }
            val updated = card.copy(rawContent = com.keepsakeai.app.explore.Explorations.add(card.rawContent, com.keepsakeai.app.explore.Explorations.Item(today(), q, answer)))
            saveWithEmbedding(updated)
            if (pilotFocus.value?.id == id) pilotFocus.value = updated
            statusMessage.value = "Added to ${card.title}"
        }
    }

    /** Keeps a Pilot answer as a memory of its own. */
    fun savePilotAnswerAsMemory(resp: MindPilotResponse) {
        viewModelScope.launch {
            val answer = com.keepsakeai.app.explore.Explorations.clean(com.keepsakeai.app.ai.PlaceMarkers.parse(resp.content).text)
            val q = pilotLastQuestion.value.ifBlank { "Pilot answer" }
            val m = MemoryEntity(
                title = q.replace(Regex("\\s+"), " ").trim().take(70),
                rawContent = "Asked Pilot: $q\n\n$answer",
                aiSummary = answer.replace(Regex("[#*_`>]"), "").replace(Regex("\\s+"), " ").take(220),
                collectionName = "Pilot answers",
                source = CaptureSource.TEXT_NOTE,
                tagsCsv = "pilot",
            )
            val vec = app.vectorSearch.embedText("${m.title} ${m.aiSummary} ${answer.take(600)}")
            dao.insertMemory(m.copy(embeddingCsv = app.vectorSearch.encodeVector(vec)))
            statusMessage.value = "Saved as a memory"
        }
    }

    /** Card ids with a price lookup running. */
    val checkingPrices = MutableStateFlow<Set<Long>>(emptySet())

    /** Looks up where to buy the product on this card again (one AI call with web search). */
    fun checkPrices(m: MemoryEntity) {
        if (m.id in checkingPrices.value) return
        checkingPrices.value = checkingPrices.value + m.id
        viewModelScope.launch {
            val product = com.keepsakeai.app.explore.Explorations.whereToBuyProduct(m.rawContent) ?: m.title
            val near = com.keepsakeai.app.places.PlaceTag.shortPlace(m.rawContent)
            val ok = runCatching { pipeline.findWhereToBuy(m.id, product, near) }.getOrDefault(false)
            checkingPrices.value = checkingPrices.value - m.id
            statusMessage.value = if (ok) "Prices updated" else "Couldn't look up prices right now"
        }
    }

    /** Food & drink taste from meal-out cards, cached for 10 minutes. */
    private var tasteCache: Pair<Long, String>? = null
    suspend fun tasteLine(): String {
        tasteCache?.takeIf { System.currentTimeMillis() - it.first < 600_000L }?.let { return it.second }
        val line = withContext(Dispatchers.Default) {
            com.keepsakeai.app.explore.TasteProfile.line(com.keepsakeai.app.explore.TasteProfile.build(dao.getRecentMemories(1500)))
        }
        tasteCache = System.currentTimeMillis() to line
        return line
    }

    /** "loved it" / "not again" on a meal out (tapping the same one again clears it). */
    fun markTaste(m: MemoryEntity, mark: String) {
        val tp = com.keepsakeai.app.explore.TasteProfile
        val current = when { tp.loved(m) -> tp.LOVED; tp.notAgain(m) -> tp.NOT_AGAIN; else -> null }
        updateMemory(tp.withMark(m, if (current == mark) null else mark))
        tasteCache = null
    }

    /** A card's next-step lookup (what's good here, places like this, where to watch…), kept on the card. */
    fun runCardAction(m: MemoryEntity, a: com.keepsakeai.app.explore.CardContext.Action) {
        if (a.id == "buy") { checkPrices(m); return }
        if (a.id == "cook") { addIntent("cook", m.title, m.id); return }
        val label = a.lookup ?: return
        if (m.id in checkingPrices.value) return
        checkingPrices.value = checkingPrices.value + m.id
        viewModelScope.launch {
            val cc = com.keepsakeai.app.explore.CardContext
            val area = com.keepsakeai.app.places.PlaceTag.shortPlace(m.rawContent)
            val taste = if (a.lookup == cc.LIKE_THIS) tasteLine() else ""
            val q = cc.prompt(a, m.title, m.aiSummary, area) + if (taste.isNotBlank()) "\nTheir taste: $taste Prefer places that fit it." else ""
            val near = if (m.lat != null && m.lng != null) m.lat to m.lng else null
            val answer = runCatching {
                if (cc.usesMaps(a)) app.mindPilotClient.mapsAnswer(q, near) else app.mindPilotClient.webAnswer(q)
            }.getOrNull()
            checkingPrices.value = checkingPrices.value - m.id
            if (answer.isNullOrBlank()) { statusMessage.value = "Couldn't look that up right now"; return@launch }
            val fresh = dao.observeMemory(m.id).first() ?: return@launch
            val date = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date())
            val subject = if (cc.usesMaps(a)) cc.venueOf(m.title) else m.title
            val raw = com.keepsakeai.app.explore.Explorations.setLookup(
                fresh.rawContent, date, label, subject,
                com.keepsakeai.app.explore.Explorations.clean(com.keepsakeai.app.ai.PlaceMarkers.parse(answer).text)
            )
            saveWithEmbedding(fresh.copy(rawContent = raw))
            statusMessage.value = "Added to the card"
        }
    }

    /** Removes one saved exploration from a card. */
    fun removeExploration(m: MemoryEntity, index: Int) {
        viewModelScope.launch { saveWithEmbedding(m.copy(rawContent = com.keepsakeai.app.explore.Explorations.remove(m.rawContent, index))) }
    }

    /** Rewrites a card's summary so it covers what was explored too (one AI call). */
    fun refreshSummary(m: MemoryEntity) {
        if (m.id in refreshingSummary.value) return
        refreshingSummary.value = refreshingSummary.value + m.id
        viewModelScope.launch {
            val text = "${m.title}\n\n${m.rawContent}"
            val fresh = runCatching { app.mindPilotClient.analyzeCapture(text).summary }.getOrNull()?.trim().orEmpty()
            refreshingSummary.value = refreshingSummary.value - m.id
            if (fresh.length < 20) { statusMessage.value = "Couldn't refresh the summary right now"; return@launch }
            saveWithEmbedding(m.copy(aiSummary = fresh))
            statusMessage.value = "Summary refreshed"
        }
    }

    /** Memories kept within a few hundred metres of where the phone is now. */
    val nearHere = MutableStateFlow<List<com.keepsakeai.app.places.NearHere.Hit>>(emptyList())

    fun refreshNearHere() {
        viewModelScope.launch {
            if (!DeviceContext.hasLocationPermission(app)) { nearHere.value = emptyList(); return@launch }
            val here = DeviceContext.currentLatLng(app) ?: return@launch
            val hits = withContext(Dispatchers.IO) {
                // Older memories only carry GPS inside their saved text: fill the columns in once.
                dao.getAllMemories().filter { it.lat == null && "Location:" in it.rawContent }.forEach { m ->
                    com.keepsakeai.app.places.NearHere.parseCoords(m.rawContent)?.let { dao.setMemoryCoords(m.id, it.first, it.second) }
                }
                com.keepsakeai.app.places.NearHere.nearby(dao.getAllMemories(), here.first, here.second)
            }
            nearHere.value = hits
        }
    }

    fun refreshPlace() {
        viewModelScope.launch { currentPlace.value = DeviceContext.currentPlace(app) }
    }

    // ── Boards: searches you keep ─────────────────────────────
    private val boardStore = com.keepsakeai.app.feed.BoardStore(app)
    val boards = MutableStateFlow(boardStore.all())

    fun saveBoard(query: String) {
        boardStore.add(query); boards.value = boardStore.all()
        statusMessage.value = "Kept as a board"
    }

    fun removeBoard(id: Long) { boardStore.remove(id); boards.value = boardStore.all() }

    /** A WhatsApp chat export: only the lines about plans, dates, places and bookings go to the AI, and become one card. */
    fun importWhatsAppChat(label: String?, text: String) {
        viewModelScope.launch {
            val name = com.keepsakeai.app.chat.WhatsAppChat.chatName(label)
            val picked = withContext(Dispatchers.Default) {
                com.keepsakeai.app.chat.WhatsAppChat.pick(com.keepsakeai.app.chat.WhatsAppChat.parse(text), java.time.LocalDateTime.now())
            }
            if (picked.isEmpty()) { statusMessage.value = "Nothing about plans or dates in that chat lately"; return@launch }
            isCapturing.value = true
            val saved = runCatching {
                pipeline.save(com.keepsakeai.app.chat.WhatsAppChat.text(name, picked), CaptureSource.SHARE_SHEET, hint = com.keepsakeai.app.chat.WhatsAppChat.HINT)
            }.getOrNull()
            isCapturing.value = false
            statusMessage.value = if (saved?.memoryId != null) "Kept the plans from your chat" + (name?.let { " with $it" } ?: "") else "Couldn't read that chat"
            saved?.memoryId?.let { openMemory(it) }
        }
    }

    fun runSemanticSearch(query: String) {
        searchQuery.value = query
        if (query.isBlank()) {
            semanticResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            // "yesterday", "today", "this week" narrow the search to that stretch of time, imports included.
            val (window, rest) = com.keepsakeai.app.feed.DateWindows.detect(query)
            if (window == null) {
                val all = dao.getRecentMemories(3000)
                semanticResults.value = app.vectorSearch.rankMemories(query, all, topK = 10)
            } else {
                val r = com.keepsakeai.app.feed.DateWindows.range(window, System.currentTimeMillis())
                val pool = dao.memoriesBetween(r.first, r.last + 1)
                // Date words alone list everything from then, newest first, with no match score.
                semanticResults.value = if (rest.isBlank()) pool.map { ScoredMemory(it, -1f) }
                else app.vectorSearch.rankMemories(rest, pool, topK = 30)
            }
        }
    }

    private val pipeline = com.keepsakeai.app.capture.CapturePipeline(app)

    // ── Sharing in from other apps ─────────────────────────────

    /** Something shared into trove, waiting in the note popup. */
    val pendingShare = MutableStateFlow<com.keepsakeai.app.ui.components.PendingShare?>(null)

    /** The note typed in the share popup; applies to what's saved from that share. */
    private var shareNote: String? = null
    private var shareNoteAt = 0L
    private fun activeNote(): String? = shareNote?.takeIf { System.currentTimeMillis() - shareNoteAt < 10 * 60_000L }

    fun offerShare(text: String?, uris: List<Uri>) {
        val link = text?.let { com.keepsakeai.app.capture.LinkContentExtractor.extractFirstUrl(it) }
        pendingShare.value = com.keepsakeai.app.ui.components.PendingShare(
            text = text?.takeIf { it.isNotBlank() }, uris = uris, link = link,
            place = link != null && com.keepsakeai.app.capture.PlaceMedia.looksLikePlace(link, text.orEmpty()),
        )
    }

    /** Saves a share with its note; [wantMedia] pulls in the place's photos and videos afterwards. */
    fun saveShareText(share: com.keepsakeai.app.ui.components.PendingShare, note: String, wantMedia: Boolean) {
        val text = share.text ?: return
        // "compare these" in a note: the shortlist comparer looks once the card is saved.
        if (Regex("""\bcompare\b""", RegexOption.IGNORE_CASE).containsMatchIn(note)) viewModelScope.launch {
            kotlinx.coroutines.delay(45_000)
            com.keepsakeai.app.agent.AgentWork.runNow(app, com.keepsakeai.app.agent.AgentId.COMPARE)
        }
        val source = if (text.contains("http")) CaptureSource.LINK_CAPTURE else CaptureSource.SHARE_SHEET
        setShareNote(note)
        captureText(text, source, wantMedia = wantMedia || (share.link != null && com.keepsakeai.app.capture.PlaceMedia.noteAsksForMedia(note)))
    }

    fun setShareNote(note: String) {
        shareNote = note.ifBlank { null }
        shareNoteAt = System.currentTimeMillis()
    }

    private fun clearShareNote() { shareNote = null }

    /** Bumped when a card gains photos or videos, so an open card shows them. */
    val placeMediaTick = MutableStateFlow(0)
    val placeMediaBusy = MutableStateFlow<Long?>(null)

    /** Finds the photos and videos of the place a card links to, and adds them to the card. */
    fun addPlaceMedia(memoryId: Long, quiet: Boolean = false) {
        if (placeMediaBusy.value == memoryId) return
        viewModelScope.launch {
            val m = dao.getMemoryById(memoryId) ?: return@launch
            placeMediaBusy.value = memoryId
            if (!quiet) statusMessage.value = "Finding photos and videos…"
            val found = runCatching { com.keepsakeai.app.capture.PlaceMedia.find(m.sourceUrl, m.title) }.getOrNull()
            val have = m.photoUrisCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val files = if (found != null && have.size < 8) com.keepsakeai.app.capture.PlaceMedia.download(app, found.images, memoryId, 8 - have.size) else emptyList()
            if (files.isNotEmpty()) dao.getMemoryById(memoryId)?.let { latest ->
                dao.updateMemory(latest.copy(photoUrisCsv = (latest.photoUrisCsv.split(",").map { it.trim() }.filter { it.isNotBlank() } + files).joinToString(",")))
            }
            val vids = found?.videos.orEmpty()
            if (vids.isNotEmpty()) com.keepsakeai.app.capture.PlaceMedia.saveVideos(app, memoryId, vids)
            placeMediaBusy.value = null
            placeMediaTick.value++
            statusMessage.value = when {
                files.isEmpty() && vids.isEmpty() -> "Couldn't find photos or videos for this one"
                vids.isEmpty() -> "Added ${files.size} photo${if (files.size > 1) "s" else ""}"
                files.isEmpty() -> "Added ${vids.size} video${if (vids.size > 1) "s" else ""}"
                else -> "Added ${files.size} photo${if (files.size > 1) "s" else ""} and ${vids.size} video${if (vids.size > 1) "s" else ""}"
            }
        }
    }

    fun captureText(text: String, source: CaptureSource = CaptureSource.TEXT_NOTE, url: String? = null, photoUri: String? = null, wantMedia: Boolean = false) {
        if (text.isBlank()) return
        viewModelScope.launch {
            try { captureTextNow(text, source, url, photoUri, wantMedia) } finally { clearShareNote() }
        }
    }

    private suspend fun captureTextNow(text: String, source: CaptureSource, url: String?, photoUri: String?, wantMedia: Boolean) {
        run {
            // A song shared from Shazam, Spotify, YouTube Music, JioSaavn, Apple Music…: the same card trove's song search makes.
            if (source == CaptureSource.LINK_CAPTURE || source == CaptureSource.SHARE_SHEET) {
                // A Google search shared from the results page (share.google/…): a song search becomes a song card.
                val link = com.keepsakeai.app.capture.LinkContentExtractor.extractFirstUrl(text)
                if (link != null && (com.keepsakeai.app.capture.LinkContentExtractor.isGoogleShortLink(link) ||
                        com.keepsakeai.app.capture.LinkContentExtractor.googleQuery(link) != null)) {
                    isCapturing.value = true
                    val target = withContext(Dispatchers.IO) {
                        if (com.keepsakeai.app.capture.LinkContentExtractor.isGoogleShortLink(link)) com.keepsakeai.app.capture.LinkContentExtractor.resolveShortLink(link) ?: link else link
                    }
                    val q = com.keepsakeai.app.capture.LinkContentExtractor.googleQuery(target)
                    val song = q?.let { query ->
                        val cleaned = com.keepsakeai.app.songs.SongShare.songQuery(query)
                        if (cleaned != null) runCatching { com.keepsakeai.app.songs.SongShare.resolve(app, com.keepsakeai.app.songs.SongShare.Shared("Google", target, cleaned)) }.getOrNull()
                        else runCatching { com.keepsakeai.app.songs.SongFind.parse(app.mindPilotClient.findSongByWordsOrError(query).first).firstOrNull() }
                            .getOrNull()?.takeIf { com.keepsakeai.app.songs.SongShare.searchIsSong(query, it) }
                    }
                    isCapturing.value = false
                    if (song != null) {
                        val id = com.keepsakeai.app.songs.Songs.save(app, song, "on Google", "Google" to target)
                        statusMessage.value = "Saved ${song.title} to listen"
                        openMemory(id)
                        return
                    }
                    if (q != null) { saveCaptureAsSongIfItIs("Google search: $q\n$target", source, target, photoUri, shared = "Google" to target); return }
                }
                val shared = com.keepsakeai.app.songs.SongShare.detect(text)
                if (shared != null) {
                    isCapturing.value = true
                    statusMessage.value = "Looking up that song…"
                    val song = runCatching { com.keepsakeai.app.songs.SongShare.resolve(app, shared) }.getOrNull()
                    isCapturing.value = false
                    if (song != null) {
                        val id = com.keepsakeai.app.songs.Songs.save(app, song, "on ${shared.service}", shared.url?.let { shared.service to it })
                        statusMessage.value = "Saved ${song.title} to listen"
                        openMemory(id)
                        return
                    }
                }
            }
            val id = if (source == CaptureSource.LINK_CAPTURE || source == CaptureSource.SHARE_SHEET) saveCaptureAsSongIfItIs(text, source, url, photoUri)
            else saveCaptureResult(text, source, url, photoUri)?.memoryId
            if (wantMedia && id != null) addPlaceMedia(id)
        }
    }

    /**
     * Saves a share as usual; then, if what was saved is about one song, swaps it for a song card, so a song looks the
     * same however it arrived (trove's song search, Shazam, a music app, Google, a friend's message).
     */
    private suspend fun saveCaptureAsSongIfItIs(text: String, source: CaptureSource, url: String?, photoUri: String?, shared: Pair<String, String>? = null): Long? {
        val saved = saveCaptureResult(text, source, url, photoUri) ?: return null
        val a = saved.analyzed
        val song = runCatching {
            com.keepsakeai.app.songs.SongShare.fromCapture(app, text, a.title, a.summary, a.tags.joinToString(","))
        }.getOrNull() ?: return saved.memoryId
        val link = shared ?: com.keepsakeai.app.capture.LinkContentExtractor.extractFirstUrl(text)?.let { "Open the shared link" to it }
        val id = com.keepsakeai.app.songs.Songs.save(app, song, "shared with trove", link)
        saved.memoryId?.let { old -> dao.getMemoryById(old)?.let { m -> if (m.id != id) { dao.deleteMemory(m); entityStore.forgetMemory(m.id) } } }
        statusMessage.value = "Saved ${song.title} to listen"
        openMemory(id)
        return null
    }

    private suspend fun saveCapture(
        text: String, source: CaptureSource, url: String? = null, photoUri: String? = null,
        geo: com.keepsakeai.app.capture.GeoTag? = null, quiet: Boolean = false,
    ): Boolean = saveCaptureResult(text, source, url, photoUri, geo, quiet) != null

    private suspend fun saveCaptureResult(
        text: String, source: CaptureSource, url: String? = null, photoUri: String? = null,
        geo: com.keepsakeai.app.capture.GeoTag? = null, quiet: Boolean = false,
        hint: String? = null, extraPhotos: List<String> = emptyList(), aiImage: ByteArray? = null,
    ): com.keepsakeai.app.capture.CapturePipeline.Saved? {
        isCapturing.value = true
        // A note typed when sharing: kept on the card and steers how it's read.
        val note = activeNote()
        val withNote = if (note != null) "$text\n\nMy note: $note" else text
        val fullHint = listOfNotNull(hint, note?.let { NOTE_HINT }).joinToString("\n").ifBlank { null }
        val saved = runCatching { pipeline.save(withNote, source, url, photoUri, hint = fullHint, geo = geo, extraPhotos = extraPhotos, aiImage = aiImage) }.getOrNull()
        isCapturing.value = false
        if (saved == null) {
            statusMessage.value = "Couldn't save that. Try again."
            return null
        }
        val analyzed = saved.analyzed
        entities.value = entityStore.all()
        todos.value = todoStore.all()
        reminders.value = reminderStore.all()
        refreshWidget()
        if (!quiet) statusMessage.value = when {
            analyzed.reminder != null -> "Saved · found a date: ${analyzed.reminder.title}"
            saved.todosAdded > 0 -> "Saved · added ${saved.todosAdded} to-do${if (saved.todosAdded > 1) "s" else ""}"
            analyzed.facts.isNotEmpty() -> "Saved · learned ${analyzed.facts.size} new thing${if (analyzed.facts.size > 1) "s" else ""} about you"
            else -> "Saved to ${analyzed.collection}"
        }
        return saved
    }

    // ── Facts ────────────────────────────────────────────────────
    val facts: StateFlow<List<PersonalFactEntity>> = dao.observePersonalFacts()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun addFact(text: String, category: String = "Profile") {
        if (text.isBlank()) return
        viewModelScope.launch { dao.insertFact(PersonalFactEntity(fact = text.trim(), category = category)) }
    }

    fun togglePin(fact: PersonalFactEntity) {
        viewModelScope.launch { dao.insertFact(fact.copy(pinned = !fact.pinned)) }
    }

    fun deleteFact(fact: PersonalFactEntity) {
        viewModelScope.launch { dao.deleteFact(fact) }
    }

    // ── People, places & projects ────────────────────────────────
    private val entityStore = com.keepsakeai.app.data.preferences.EntityStore(app)
    val entities = MutableStateFlow(entityStore.all())
    val openEntityKey = MutableStateFlow<String?>(null)
    val isBackfilling = MutableStateFlow(false)
    val contactsAllowed = MutableStateFlow(com.keepsakeai.app.people.ContactsBook.allowed(app))

    fun backfilledCount(): Int = entityStore.backfilled.size

    init {
        // Once: people and businesses that only came from bank, UPI or receipt messages are removed. Their payments stay in Spend.
        viewModelScope.launch {
            if (!entityStore.payeesPruned) runCatching {
                val byId = dao.getAllMemories().associateBy { it.id }
                entityStore.replaceAll { com.keepsakeai.app.people.PayeeRules.prune(it, byId, keep = { e -> e.added || e.linked }) }
                entityStore.payeesPruned = true
                entities.value = entityStore.all()
            }
            linkContacts()
        }
    }

    fun hideEntity(key: String) {
        entityStore.hide(key)
        entities.value = entityStore.all()
        openEntityKey.value = null
    }

    // ── Contacts: linked, never imported ─────────────────────────

    /** With contacts permission: links people whose name matches exactly one contact, and refreshes linked numbers and birthdays. */
    fun linkContacts(fresh: Boolean = false) {
        contactsAllowed.value = com.keepsakeai.app.people.ContactsBook.allowed(app)
        if (!contactsAllowed.value) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val book = com.keepsakeai.app.people.ContactsBook.all(app, fresh)
            if (book.isEmpty()) return@launch
            entityStore.all().filter { it.type == "person" }.forEach { e ->
                when {
                    e.linked -> book.firstOrNull { it.key == e.contact }?.let { c ->
                        if (c.phone != e.phone || c.birthday != e.birthday) entityStore.link(e.key, c.key, c.phone, c.birthday)
                    }
                    e.contact == null -> (com.keepsakeai.app.people.ContactMatch.match(e.name, book) as? com.keepsakeai.app.people.ContactMatch.One)
                        ?.let { entityStore.link(e.key, it.contact.key, it.contact.phone, it.contact.birthday) }
                }
            }
            entities.value = entityStore.all()
        }
    }

    /** Contacts that might be [key] when the name matches more than one. */
    fun contactOptions(key: String): List<com.keepsakeai.app.people.PhoneContact> {
        val e = entities.value.firstOrNull { it.key == key } ?: return emptyList()
        if (e.contact != null || !contactsAllowed.value) return emptyList()
        return (com.keepsakeai.app.people.ContactMatch.match(e.name, com.keepsakeai.app.people.ContactsBook.all(app)) as? com.keepsakeai.app.people.ContactMatch.Many)?.options.orEmpty()
    }

    fun linkContact(key: String, c: com.keepsakeai.app.people.PhoneContact) {
        val full = com.keepsakeai.app.people.ContactsBook.byKey(app, c.key) ?: c
        entityStore.link(key, full.key, full.phone, full.birthday)
        entities.value = entityStore.all()
    }

    fun notInContacts(key: String) {
        entityStore.link(key, com.keepsakeai.app.data.preferences.Entity.NO_CONTACT)
        entities.value = entityStore.all()
    }

    fun unlinkContact(key: String) {
        entityStore.unlink(key)
        entities.value = entityStore.all()
    }

    /** Someone picked with Android's contact picker: added to People (or linked, if already there) and opened. */
    fun addPickedContact(uri: android.net.Uri, linkTo: String? = null) {
        val c = com.keepsakeai.app.people.ContactsBook.fromPick(app, uri) ?: run { statusMessage.value = "Couldn't read that contact"; return }
        val bday = com.keepsakeai.app.people.ContactsBook.byKey(app, c.key)?.birthday
        val key = if (linkTo != null) { entityStore.link(linkTo, c.key, c.phone, bday); linkTo } else {
            entityStore.addPerson(c.name, c.key, c.phone).also { k -> if (bday != null) entityStore.link(k, c.key, c.phone, bday) }
        }
        entities.value = entityStore.all()
        openEntityKey.value = key
    }

    /** Finds people, places and projects in memories saved before this feature existed. */
    fun backfillEntities() {
        if (isBackfilling.value) return
        viewModelScope.launch {
            isBackfilling.value = true
            val done = entityStore.backfilled
            val todo = dao.getRecentMemories(300).filter { m ->
                m.id !in done && listOf("person", "place", "org", "project").any { com.keepsakeai.app.people.PayeeRules.keepMention(it, m) }
            }.take(90)
            var found = 0
            todo.chunked(15).forEach { batch ->
                val result = app.mindPilotClient.extractEntities(batch)
                batch.forEach { m ->
                    result[m.id].orEmpty().filter { e -> com.keepsakeai.app.people.PayeeRules.keepMention(e.type, m) }
                        .forEach { e -> entityStore.addMention(e.type, e.name, e.note, m.id, m.createdAt); found++ }
                }
                entityStore.backfilled = entityStore.backfilled + batch.map { it.id }
                entities.value = entityStore.all()
            }
            isBackfilling.value = false
            statusMessage.value = if (todo.isEmpty()) "All memories already scanned" else "Found $found mentions in ${todo.size} memories"
        }
    }

    // ── To-dos ───────────────────────────────────────────────────
    private val todoStore = com.keepsakeai.app.data.preferences.TodoStore(app)
    val todos = MutableStateFlow(todoStore.all())

    fun addTodo(text: String, due: Long? = null) {
        todoStore.add(text, due)
        todos.value = todoStore.all()
    }

    fun toggleTodo(id: Long) {
        todoStore.toggle(id)
        todos.value = todoStore.all()
        val nowDone = todos.value.firstOrNull { it.id == id }?.done == true
        if (nowDone) silenceTodoReminder(id) else reviveTodoReminder(id)
    }

    fun deleteTodo(id: Long) {
        val gone = todos.value.firstOrNull { it.id == id }
        todoStore.remove(id)
        todos.value = todoStore.all()
        silenceTodoReminder(id, gone)
    }

    fun setTodoDue(id: Long, due: Long?) {
        todoStore.update(id) { it.copy(due = due) }
        todos.value = todoStore.all()
        // A to-do's reminder shares its id: move it with the new date, or drop it when the date is cleared.
        val r = reminderStore.all().firstOrNull { it.id == id } ?: return
        if (due == null) silenceTodoReminder(id)
        else if (r.status == "scheduled") {
            val moved = r.copy(atMillis = due)
            reminderStore.add(moved)
            reminders.value = reminderStore.all()
            com.keepsakeai.app.worker.ReminderWorker.stop(app, id)
            if (moved.isUpcoming()) com.keepsakeai.app.worker.ReminderWorker.schedule(app, moved)
        }
    }

    /** Ticked off or deleted: no more nudges, and any already showing go away. */
    private fun silenceTodoReminder(id: Long, todo: com.keepsakeai.app.data.preferences.Todo? = todos.value.firstOrNull { it.id == id }) {
        com.keepsakeai.app.worker.ReminderWorker.stop(app, id)
        // Its own reminder, plus any found elsewhere for the same thing on the same day (the bank's SMS, the email).
        val own = reminderStore.all().firstOrNull { it.id == id }
        val probe = own ?: todo?.let { t -> t.due?.let { KeepReminder(id = id, title = t.text, atMillis = it, kind = "due", memoryId = 0L) } }
        dismissWithTwins(id, probe)
    }

    /** Dismisses reminder [id] and its live twins, stopping their nudges and clearing what's already showing. */
    private fun dismissWithTwins(id: Long, probe: KeepReminder?) {
        val live = probe?.copy(status = "suggested")
        val ids = reminderStore.all().filter { it.status != "dismissed" && (it.id == id || (live != null && com.keepsakeai.app.data.preferences.ReminderTwins.twins(it, live))) }.map { it.id }
        ids.forEach { rid ->
            com.keepsakeai.app.worker.ReminderWorker.stop(app, rid)
            reminderStore.update(rid) { it.copy(status = "dismissed", notifyAt = 0L) }
        }
        if (ids.isNotEmpty()) reminders.value = reminderStore.all()
    }

    /** Un-ticked: bring its reminder back if it had one and the date is still ahead. */
    private fun reviveTodoReminder(id: Long) {
        val t = todos.value.firstOrNull { it.id == id } ?: return
        val r = reminderStore.all().firstOrNull { it.id == id } ?: return
        val back = r.copy(status = "scheduled", atMillis = t.due ?: r.atMillis)
        if (!back.isUpcoming()) return
        reminderStore.add(back)
        reminders.value = reminderStore.all()
        scheduleReminder(back)
    }

    /** Turns a dated to-do into a reminder (day before and on the day, 9am). */
    fun remindTodo(t: com.keepsakeai.app.data.preferences.Todo) {
        val due = t.due ?: return
        val r = KeepReminder(id = t.id, title = t.text, atMillis = due, kind = "due", memoryId = t.memoryId ?: 0L, hasTime = false)
        // The to-do's own reminder takes over from any found for the same thing, so it buzzes once and goes quiet when ticked off.
        reminderStore.replaceTwins(r).forEach { com.keepsakeai.app.worker.ReminderWorker.stop(app, it.id) }
        scheduleReminder(r)
    }

    // ── Morning brief & voice journal ────────────────────────────
    private val nudgePrefs = com.keepsakeai.app.data.preferences.NudgePrefs(app)
    fun markViewed(id: Long) = nudgePrefs.markViewed(id)

    // ── Daily review ─────────────────────────────────────────────
    val reviewed = MutableStateFlow(nudgePrefs.reviewed)

    fun reviewKeep(m: MemoryEntity) { nudgePrefs.markReviewed(m.id); reviewed.value = nudgePrefs.reviewed }

    fun reviewToDo(m: MemoryEntity) {
        todoStore.add(m.title, null, m.id)
        todos.value = todoStore.all()
        reviewKeep(m)
    }

    fun reviewDelete(m: MemoryEntity) { deleteMemory(m); reviewKeep(m) }

    /** Asks the home hub to switch view (e.g. "TODOS" from the brief). */
    val hubRequest = MutableStateFlow<String?>(null)
    /** Set by the Capture widget's "note" button: open home with the keyboard on the note box. */
    val focusNote = MutableStateFlow(false)

    /** idle → transcribing → saved(transcript) | failed(message) */
    val journalState = MutableStateFlow<String>("idle")
    val journalTranscript = MutableStateFlow<String?>(null)

    fun saveJournal(file: java.io.File) {
        viewModelScope.launch {
            journalState.value = "transcribing"
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
            if (bytes == null || bytes.size < 2000) {
                journalState.value = "failed:That was too short to hear anything."
                return@launch
            }
            if (app.apiKeyStore.geminiKey.isBlank()) {
                journalState.value = "failed:Add your Gemini key in Settings to use the voice journal."
                return@launch
            }
            val text = app.mindPilotClient.transcribeAudio(bytes)
            if (text == null) {
                journalState.value = "failed:Couldn't make that out. Try again somewhere quieter?"
                return@launch
            }
            val date = java.text.SimpleDateFormat("EEEE d MMMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date())
            journalTranscript.value = text
            captureText("Voice journal · $date\n\n$text", CaptureSource.VOICE_MEMO)
            journalState.value = "saved"
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    // ── Song search ──
    /** "idle", "searching", or "none:<message>" when nothing fit. */
    val songState = MutableStateFlow("idle")
    val songResults = MutableStateFlow<List<com.keepsakeai.app.songs.Song>>(emptyList())
    /** How the current results were found, for the saved card: "by description", "by listening", "by humming". */
    private var songVia = "by description"

    fun findSongByWords(text: String) {
        if (text.isBlank()) return
        if (app.apiKeyStore.geminiKey.isBlank()) { songState.value = "none:Add your Gemini key in Settings to search for songs."; return }
        viewModelScope.launch {
            songState.value = "searching"; songResults.value = emptyList(); songVia = "by description"
            val (raw, error) = runCatching { app.mindPilotClient.findSongByWordsOrError(text.trim()) }.getOrElse { null to "Something went wrong. Try again." }
            val songs = com.keepsakeai.app.songs.SongFind.parse(raw)
            songResults.value = songs
            songState.value = when {
                error != null -> "none:$error"
                songs.isEmpty() -> "none:Nothing fitted. Try a few more words, the film, or the singer."
                else -> "idle"
            }
        }
    }

    fun identifySongClip(file: java.io.File, humming: Boolean) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
            withContext(Dispatchers.IO) { file.delete() }
            if (bytes == null || bytes.size < 4000) { songState.value = "none:That was too short to hear anything."; return@launch }
            if (app.apiKeyStore.geminiKey.isBlank()) { songState.value = "none:Add your Gemini key in Settings to search for songs."; return@launch }
            songState.value = "searching"; songResults.value = emptyList(); songVia = if (humming) "by humming" else "by listening"
            val (songs, error) = withContext(Dispatchers.IO) {
                runCatching { com.keepsakeai.app.songs.Songs.identifyOrError(app, bytes, humming) }.getOrElse { emptyList<com.keepsakeai.app.songs.Song>() to "Something went wrong. Try again." }
            }
            songResults.value = songs
            songState.value = when {
                error != null -> "none:$error"
                songs.isEmpty() && humming -> "none:Couldn't place the tune. Hum a little longer, or add any words you remember above."
                songs.isEmpty() -> "none:Couldn't place it. Get closer to the speaker, or describe it in words."
                else -> "idle"
            }
        }
    }

    /** Guesses from the last background listen, when its notification opened the song screen. */
    fun loadLastSongs() {
        playlists.value = com.keepsakeai.app.songs.PlaylistPicks.picks(app)
        val at = com.keepsakeai.app.songs.SongStore.lastAt(app)
        if (System.currentTimeMillis() - at < 30 * 60_000L && songResults.value.isEmpty()) {
            songResults.value = com.keepsakeai.app.songs.SongStore.last(app); songVia = "by listening"
        }
    }

    val playlists = MutableStateFlow(com.keepsakeai.app.songs.PlaylistPicks.picks(app))
    val playlistsLoading = MutableStateFlow(false)

    /** Fresh picks now (they also come once a day by themselves). */
    fun refreshPlaylists() {
        if (playlistsLoading.value) return
        viewModelScope.launch {
            playlistsLoading.value = true
            val picks = withContext(Dispatchers.IO) { runCatching { com.keepsakeai.app.worker.PlaylistWorker.refresh(app) }.getOrNull() }
            playlistsLoading.value = false
            when {
                picks == null -> statusMessage.value = "Save a couple of songs first (and add your Gemini key)"
                picks.isEmpty() -> statusMessage.value = "No new playlists right now. Try again later"
                else -> playlists.value = picks
            }
        }
    }

    fun saveSong(song: com.keepsakeai.app.songs.Song) {
        viewModelScope.launch {
            val id = com.keepsakeai.app.songs.Songs.save(app, song, songVia)
            statusMessage.value = "Saved to listen"
            openMemory(id)
        }
    }

    fun resetJournal() {
        journalState.value = "idle"
        journalTranscript.value = null
    }

    // ── Pull to refresh ──────────────────────────────────────────
    val isRefreshing = MutableStateFlow(false)

    fun refreshAll(scanSms: Boolean = false) {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            val started = System.currentTimeMillis()
            reminders.value = reminderStore.all()
            todos.value = todoStore.all()
            entities.value = entityStore.all()
            linkContacts(fresh = true)
            refreshPlace()
            refreshCalendar()
            if (emailStore.all().isNotEmpty()) com.keepsakeai.app.worker.EmailSyncWorker.runNow(app)
            if (scanSms && androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_SMS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) scanSmsInboxForUpi(7)
            refreshWidget()
            // Let the spinner be seen; refreshing that ends instantly feels broken.
            val elapsed = System.currentTimeMillis() - started
            if (elapsed < 650) kotlinx.coroutines.delay(650 - elapsed)
            isRefreshing.value = false
        }
    }

    // ── Reminders found in captures ──────────────────────────────
    private val reminderStore = com.keepsakeai.app.data.preferences.ReminderStore(app)
    val reminders = MutableStateFlow(reminderStore.all())

    // Keep the Today and Coming up widgets in step when to-dos or reminders change in the app.
    init {
        viewModelScope.launch {
            kotlinx.coroutines.flow.merge(todos.map { 0 }, reminders.map { 1 }).drop(2).collectLatest {
                kotlinx.coroutines.delay(1500)
                runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
            }
        }
    }

    fun scheduleReminder(r: KeepReminder) {
        val at = com.keepsakeai.app.worker.ReminderWorker.schedule(app, r).first()
        reminderStore.update(r.id) { it.copy(status = "scheduled", notifyAt = at) }
        reminders.value = reminderStore.all()
        statusMessage.value = "I'll remind you " + java.text.SimpleDateFormat("EEE d MMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(at))
    }

    val expiryScanning = MutableStateFlow(false)

    /** Reads saved text for "warranty valid till 12 Mar 2027" style lines and adds an expiry reminder. No AI, no cost. */
    fun scanForExpiries() {
        if (expiryScanning.value) return
        expiryScanning.value = true
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = reminderStore.all().filter { it.kind == com.keepsakeai.app.expiry.Expiries.KIND }.map { it.memoryId }.toSet()
            val found = withContext(kotlinx.coroutines.Dispatchers.Default) {
                dao.getAllMemories().filter { it.id !in existing && it.source != CaptureSource.UPI_MESSAGE }.mapNotNull { m ->
                    com.keepsakeai.app.expiry.Expiries.find(m.title + "\n" + m.aiSummary + "\n" + m.rawContent, now)?.let { m to it }
                }
            }
            found.forEach { (m, at) ->
                reminderStore.add(KeepReminder(id = now + m.id, title = m.title.take(50) + " ends", atMillis = at, kind = com.keepsakeai.app.expiry.Expiries.KIND, memoryId = m.id, hasTime = false))
            }
            reminders.value = reminderStore.all()
            expiryScanning.value = false
            statusMessage.value = if (found.isEmpty()) "No warranty or expiry dates found in older saves" else "Found ${found.size} expiry date" + (if (found.size == 1) "" else "s")
        }
    }

    /** ✕ on a card: that reminder and its twins go, so a hidden duplicate doesn't pop up in its place. */
    fun dismissReminder(r: KeepReminder) = dismissWithTwins(r.id, r)

    fun captureImageUri(uri: Uri, source: CaptureSource = CaptureSource.CAMERA_SCAN) = captureMediaUris(listOf(uri), source)

    /** Photos and videos from the gallery or share sheet, one after another (keeps Gemini under its rate limit). */
    // ── Intents engine ──
    val intents: StateFlow<List<com.keepsakeai.app.data.local.IntentEntity>> = dao.observeIntents()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun setIntentStatus(id: Long, status: String, note: String = "you", snoozeDays: Int? = null) {
        viewModelScope.launch {
            val until = snoozeDays?.let { System.currentTimeMillis() + it * 24L * 60 * 60 * 1000 }
            com.keepsakeai.app.intents.engine.IntentEngine.setStatus(app, id, status, note, until)
            statusMessage.value = when (status) {
                com.keepsakeai.app.intents.engine.IntentMatch.DONE -> "Done"
                com.keepsakeai.app.intents.engine.IntentMatch.DISMISSED -> "Dismissed"
                com.keepsakeai.app.intents.engine.IntentMatch.SNOOZED -> "Snoozed for $snoozeDays days"
                else -> "Reopened"
            }
        }
    }

    /** "Paid Toit… tick it off?": yes closes it with that evidence, no clears the question. */
    fun answerIntentSuggestion(i: com.keepsakeai.app.data.local.IntentEntity, yes: Boolean) {
        viewModelScope.launch {
            if (yes) com.keepsakeai.app.intents.engine.IntentEngine.setStatus(app, i.id, com.keepsakeai.app.intents.engine.IntentMatch.DONE, i.suggestion.orEmpty())
            else com.keepsakeai.app.intents.engine.IntentEngine.setSuggestion(app, i.id, null)
        }
    }

    fun addIntent(kind: String, subject: String, memoryId: Long?, person: String? = null, target: Double? = null) {
        if (subject.isBlank()) return
        viewModelScope.launch {
            com.keepsakeai.app.intents.engine.IntentEngine.add(app, kind, subject, memoryId, person, target = target)
            statusMessage.value = "Added"
        }
    }

    /** A habit done today, or money put towards a goal. */
    fun checkInIntent(id: Long, amount: Double? = null) {
        viewModelScope.launch {
            com.keepsakeai.app.intents.engine.IntentEngine.checkIn(app, id, amount)
            statusMessage.value = amount?.let { "Added ${com.keepsakeai.app.intents.engine.IntentMatch.rupees(it)}" } ?: "Checked in"
        }
    }

    /** Adds photos to a card (an "after" photo for something ticked off, say). */
    fun addPhotos(m: MemoryEntity, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val added = uris.mapNotNull { u -> withContext(Dispatchers.IO) { com.keepsakeai.app.capture.ImagePrep.importToSnaps(app, u) }?.toString() }
            if (added.isEmpty()) { statusMessage.value = "Couldn't add that photo."; return@launch }
            val current = dao.getMemoryById(m.id) ?: m
            val all = (current.photoUrisCsv.split(",").map { it.trim() }.filter { it.isNotBlank() } + added).distinct()
            dao.updateMemory(current.copy(photoUrisCsv = all.joinToString(",")))
            statusMessage.value = if (added.size == 1) "Photo added" else "${added.size} photos added"
        }
    }

    /** Several photos shared at once wait here while you choose: one card, or a card each. */
    val albumChoice = MutableStateFlow<Pair<List<Uri>, CaptureSource>?>(null)

    fun captureMediaUris(uris: List<Uri>, source: CaptureSource = CaptureSource.CAMERA_SCAN) {
        if (uris.isEmpty()) return
        if (uris.size > 1) { albumChoice.value = uris to source; return }
        viewModelScope.launch { try { saveMedia(uris.first(), source, quiet = false) } finally { clearShareNote() } }
    }

    fun chooseAlbum(asOneCard: Boolean) {
        val (uris, source) = albumChoice.value ?: return
        albumChoice.value = null
        viewModelScope.launch {
            statusMessage.value = "Reading ${uris.size} items…"
            val items = uris.mapNotNull { prepMedia(it) }
            if (items.isEmpty()) { statusMessage.value = "Couldn't read those."; return@launch }
            val group = com.keepsakeai.app.capture.MediaBatch.groupSpot(items.map { it.tag })
                ?.let { g -> g.copy(place = g.place ?: withContext(Dispatchers.IO) { com.keepsakeai.app.capture.MediaMeta.address(app, g.lat!!, g.lng!!) }?.ifBlank { null }) }
            if (asOneCard) {
                val collage = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.ImagePrep.collage(app, items.map { it.local }) }
                val text = com.keepsakeai.app.capture.MediaBatch.albumText(items.map { it.text }, items.count { it.video })
                val saved = saveCaptureResult(
                    text, source, photoUri = items.first().local.toString(), geo = group ?: items.first().tag, quiet = true,
                    hint = com.keepsakeai.app.capture.MediaBatch.ALBUM_HINT, extraPhotos = items.drop(1).map { it.local.toString() }, aiImage = collage
                )
                statusMessage.value = if (saved != null) "Saved ${items.size} as one card" else "Couldn't save that. Try again."
            } else {
                var ok = 0
                var firstTitle: String? = null
                items.forEachIndexed { i, item ->
                    statusMessage.value = "Saving ${i + 1} of ${items.size}…"
                    val geo = com.keepsakeai.app.capture.MediaBatch.placeFor(item.tag, group)
                    val sameOuting = group != null && com.keepsakeai.app.capture.MediaBatch.sameOuting(item.tag, group)
                    val saved = saveCaptureResult(
                        item.text, source, photoUri = item.local.toString(), geo = geo, quiet = true,
                        hint = firstTitle?.takeIf { sameOuting }?.let { com.keepsakeai.app.capture.MediaBatch.followHint(it) }
                    )
                    if (saved != null) { ok++; if (firstTitle == null && sameOuting) firstTitle = saved.analyzed.title }
                }
                statusMessage.value = "Saved $ok of ${items.size}"
            }
            clearShareNote()
        }
    }

    private data class Prepped(val local: Uri, val tag: com.keepsakeai.app.capture.GeoTag?, val text: String, val video: Boolean)

    /** A shared photo or video, copied in, with its GPS/time and readable text. */
    private suspend fun prepMedia(uri: Uri): Prepped? {
        val type = runCatching { app.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (type.startsWith("video/")) {
            val (tag, durationMs) = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.MediaMeta.readVideo(app, uri) }
            val strip = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.MediaMeta.videoStrip(app, uri) } ?: return null
            val length = durationMs?.let { val sec = it / 1000; " · %d:%02d".format(sec / 60, sec % 60) }.orEmpty()
            return Prepped(Uri.fromFile(strip), tag, "Video$length (three frames: start, middle and end)", video = true)
        }
        val local = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.ImagePrep.importToSnaps(app, uri) } ?: return null
        val tag = local.path?.let { java.io.File(it) }?.takeIf { it.exists() }?.let { com.keepsakeai.app.capture.MediaMeta.readPhoto(it) }
        val ocr = runCatching { app.ocrProcessor.extractTextFromUri(local) }.getOrDefault("")
        return Prepped(local, tag, ocr.ifBlank { "Photo" }, video = false)
    }

    private suspend fun saveMedia(uri: Uri, source: CaptureSource, quiet: Boolean): Boolean {
        val type = runCatching { app.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (type.startsWith("video/")) {
            isCapturing.value = true
            val (tag, durationMs) = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.MediaMeta.readVideo(app, uri) }
            val strip = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.MediaMeta.videoStrip(app, uri) }
            if (strip == null) {
                isCapturing.value = false
                statusMessage.value = "Couldn't read that video."
                return false
            }
            val length = durationMs?.let { val sec = it / 1000; " · %d:%02d".format(sec / 60, sec % 60) }.orEmpty()
            return saveCapture("Video$length (the photo shows three frames: start, middle and end)", source,
                photoUri = Uri.fromFile(strip).toString(), geo = tag, quiet = quiet)
        }
        isCapturing.value = true
        val local = withContext(Dispatchers.IO) { com.keepsakeai.app.capture.ImagePrep.importToSnaps(app, uri) } ?: uri
        val ocrText = runCatching { app.ocrProcessor.extractTextFromUri(local) }.getOrDefault("")
        // Even with no readable (Latin) text, Gemini can still read the photo itself.
        return saveCapture(ocrText.ifBlank { "Photo" }, source, photoUri = local.toString(), quiet = quiet)
    }

    /** Set by the widget / app shortcut so lens opens the camera straight away. */
    val autoCamera = MutableStateFlow(false)

    fun addManualExpense(merchant: String, amount: Double, category: String) {
        viewModelScope.launch {
            dao.insertExpense(
                ExpenseEntity(
                    merchant = merchant.ifBlank { "Manual Expense" },
                    amount = amount,
                    currency = app.apiKeyStore.defaultCurrency,
                    category = category,
                    sourceMethod = "Manual"
                )
            )
            runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onPayment(app, merchant, amount, System.currentTimeMillis()) }
            todos.value = todoStore.all(); reminders.value = reminderStore.all()
            refreshWidget()
        }
    }

    fun deleteMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            dao.deleteMemory(memory)
            entityStore.forgetMemory(memory.id)
            entities.value = entityStore.all()
            runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
        }
    }

    fun toggleProvider(provider: AiProvider) {
        val current = selectedProviders.value.toMutableSet()
        if (provider in current && current.size > 1) current.remove(provider)
        else current.add(provider)
        selectedProviders.value = current
    }

    // ── Agents ─────────────────────────────

    val agentActions = MutableStateFlow<List<com.keepsakeai.app.agent.AgentAction>>(emptyList())
    val agentRuns = MutableStateFlow<List<com.keepsakeai.app.agent.AgentRun>>(emptyList())
    val agentsBusy = MutableStateFlow(false)
    /** What Pilot's agent mode proposed for the last goal. */
    val pilotProposals = MutableStateFlow<List<com.keepsakeai.app.agent.AgentAction>>(emptyList())

    fun refreshAgents() {
        val inbox = com.keepsakeai.app.agent.AgentInbox(app)
        agentActions.value = inbox.all().sortedByDescending { it.createdAt }
        agentRuns.value = inbox.runs()
        pilotProposals.value = pilotProposals.value.mapNotNull { p -> inbox.get(p.id) }
    }

    /** Runs what an agent proposed. [context] is the screen, for actions that open another app. */
    fun approveAgent(context: android.content.Context, a: com.keepsakeai.app.agent.AgentAction) {
        viewModelScope.launch {
            val inbox = com.keepsakeai.app.agent.AgentInbox(app)
            if (!a.actionable) {
                inbox.update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.DONE) }
            } else runCatching { com.keepsakeai.app.agent.AgentTools.apply(context, a) }
                .onSuccess { undo -> inbox.update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.DONE, undo = undo) } }
                .onFailure { statusMessage.value = "Couldn't do that: ${it.message?.take(60)}" }
            todos.value = todoStore.all(); reminders.value = reminderStore.all()
            refreshAgents()
            refreshWidget()
        }
    }

    /** Approves every waiting action that doesn't need to open another app. */
    fun approveAllAgents(context: android.content.Context, list: List<com.keepsakeai.app.agent.AgentAction>) {
        viewModelScope.launch {
            val inbox = com.keepsakeai.app.agent.AgentInbox(app)
            var n = 0
            list.filter { it.status == com.keepsakeai.app.agent.AgentAction.PENDING && it.tool !in com.keepsakeai.app.agent.AgentTools.NEEDS_SCREEN }.forEach { a ->
                if (!a.actionable) { inbox.update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.DONE) }; return@forEach }
                runCatching { com.keepsakeai.app.agent.AgentTools.apply(context, a) }
                    .onSuccess { undo -> n++; inbox.update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.DONE, undo = undo) } }
            }
            if (n > 0) statusMessage.value = "Done: $n"
            todos.value = todoStore.all(); reminders.value = reminderStore.all()
            refreshAgents()
            refreshWidget()
        }
    }

    fun dismissAgent(a: com.keepsakeai.app.agent.AgentAction) {
        com.keepsakeai.app.agent.AgentInbox(app).update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.DISMISSED) }
        refreshAgents()
    }

    fun undoAgent(context: android.content.Context, a: com.keepsakeai.app.agent.AgentAction) {
        viewModelScope.launch {
            runCatching { com.keepsakeai.app.agent.AgentTools.undo(context, a) }
            com.keepsakeai.app.agent.AgentInbox(app).update(a.id) { it.copy(status = com.keepsakeai.app.agent.AgentAction.UNDONE) }
            todos.value = todoStore.all(); reminders.value = reminderStore.all()
            refreshAgents()
            refreshWidget()
            statusMessage.value = "Undone"
        }
    }

    fun setAgentEnabled(a: com.keepsakeai.app.agent.AgentId, on: Boolean) {
        com.keepsakeai.app.agent.AgentInbox(app).setEnabled(a, on); refreshAgents()
    }

    fun setAgentAuto(a: com.keepsakeai.app.agent.AgentId, on: Boolean) {
        com.keepsakeai.app.agent.AgentInbox(app).setAutoApprove(a, on); refreshAgents()
    }

    /** Runs the background agents now, here, so you see what they find. */
    fun runAgentsNow(only: com.keepsakeai.app.agent.AgentId? = null) {
        if (agentsBusy.value) return
        viewModelScope.launch {
            agentsBusy.value = true
            val before = com.keepsakeai.app.agent.AgentInbox(app).pending().size
            runCatching { withContext(Dispatchers.IO) { com.keepsakeai.app.agent.AgentWork.runAll(app, only) } }
            val after = com.keepsakeai.app.agent.AgentInbox(app).pending().size
            agentsBusy.value = false
            refreshAgents()
            statusMessage.value = if (after > before) "${after - before} new suggestion${if (after - before > 1) "s" else ""}" else "Nothing new right now"
        }
    }

    private val eatPrefs get() = app.getSharedPreferences("eat_tonight", android.content.Context.MODE_PRIVATE)

    /** The people offered on the "Where should we eat tonight?" card. Never the user, nor anyone they removed from it. */
    val eatCompany = MutableStateFlow<List<String>>(emptyList())

    fun refreshEatCompany() {
        viewModelScope.launch {
            eatCompany.value = withContext(Dispatchers.IO) {
                val money = com.keepsakeai.app.data.preferences.MoneyPrefs(app)
                val self = listOfNotNull(
                    money.payeeName.ifBlank { null },
                    money.upiId.ifBlank { null },
                    com.keepsakeai.app.people.ContactsBook.ownerName(app),
                ) + runCatching { dao.getFacts() }.getOrDefault(emptyList())
                    .mapNotNull { com.keepsakeai.app.people.EatCompany.nameFromFact(it.fact) } +
                    eatPrefs.getStringSet("me", emptySet()).orEmpty()
                val outings = dao.getRecentMemories(1500).flatMap { com.keepsakeai.app.places.Together.people(it) }
                com.keepsakeai.app.people.EatCompany.usual(
                    outings, entityStore.all(), self, eatPrefs.getStringSet("skip", emptySet()).orEmpty()
                )
            }
        }
    }

    /** Takes a name off the dinner card for good. [isMe] also treats it as one of the user's own names. */
    fun skipEatCompany(name: String, isMe: Boolean) {
        val key = if (isMe) "me" else "skip"
        eatPrefs.edit().putStringSet(key, eatPrefs.getStringSet(key, emptySet()).orEmpty() + name).apply()
        eatCompany.value = eatCompany.value - name
        refreshEatCompany()
    }

    /** Bumped to bring the Pilot tab forward with an answer on its way. */
    val showPilot = MutableStateFlow(0)

    /**
     * "Where should we eat tonight?": three picks from your taste, who you're with, what's open now and the weather.
     * Runs as a Pilot job, so the answer and its proposals show in Pilot.
     */
    fun eatTonight(with: List<String> = emptyList()) {
        if (isAskingPilot.value) return
        val question = "Where should we eat tonight?" + if (with.isNotEmpty()) " (with ${with.joinToString(", ")})" else ""
        pilotLastQuestion.value = question
        showPilot.value++
        viewModelScope.launch {
            isAskingPilot.value = true
            pilotProposals.value = emptyList()
            pilotSources.value = emptyMap()
            val r = com.keepsakeai.app.agent.AgentRunner.run(
                app, com.keepsakeai.app.agent.AgentId.EAT, com.keepsakeai.app.agent.EatTonight.prompt(with, java.time.LocalTime.now()),
                maxSteps = 7, keyPrefix = "eat:${System.currentTimeMillis()}",
            )
            pilotResponses.value = listOf(
                com.keepsakeai.app.ai.MindPilotResponse(
                    com.keepsakeai.app.ai.AiProvider.GEMINI,
                    r.summary.ifBlank { r.error ?: "I couldn't find picks right now." },
                    isError = r.summary.isBlank() && r.actions.isEmpty(),
                )
            )
            pilotProposals.value = r.actions
            isAskingPilot.value = false
        }
    }

    fun runMindPilot(query: String) {
        if (query.isBlank()) return
        // Agent mode: Pilot works through the job with trove's tools and proposes what to do.
        if (agentModeEnabled.value && com.keepsakeai.app.agent.AgentInbox(app).enabled(com.keepsakeai.app.agent.AgentId.PILOT)) {
            val focus = pilotFocus.value
            pilotLastQuestion.value = query.trim()
            viewModelScope.launch {
                isAskingPilot.value = true
                pilotProposals.value = emptyList()
                pilotSources.value = emptyMap()
                val r = com.keepsakeai.app.agent.AgentRunner.run(
                    app, com.keepsakeai.app.agent.AgentId.PILOT, query.trim(),
                    background = focus?.let { "The user is asking about their saved card #${it.id} \"${it.title}\"." }.orEmpty(),
                    maxSteps = 10, keyPrefix = "pilot:${System.currentTimeMillis()}",
                )
                pilotResponses.value = listOf(
                    com.keepsakeai.app.ai.MindPilotResponse(
                        com.keepsakeai.app.ai.AiProvider.GEMINI,
                        r.summary.ifBlank { r.error ?: "I couldn't finish that one." },
                        isError = r.summary.isBlank() && r.actions.isEmpty(),
                    )
                )
                pilotProposals.value = r.actions
                refreshAgents()
                isAskingPilot.value = false
            }
            return
        }
        val focus = pilotFocus.value
        pilotLastQuestion.value = query.trim()
        viewModelScope.launch {
            isAskingPilot.value = true
            val ranked = if (useMemoryContext.value) {
                val all = dao.getRecentMemories(1500)
                val topSemantic = app.vectorSearch.rankMemories(query, all, topK = 8).map { it.memory }
                topSemantic.ifEmpty { all.take(10) }
            } else {
                emptyList()
            }
            // Asking about one card: it goes first, as [1], whatever the memory setting.
            val contextMemories = if (focus != null) {
                listOf(dao.observeMemory(focus.id).first() ?: focus) + ranked.filter { it.id != focus.id }.take(7)
            } else ranked
            val used = contextMemories.take(12)
            pilotSources.value = used.associateBy { it.id }
            pilotResponses.value = app.mindPilotClient.askMindPilot(
                query = if (focus != null) "This is about my saved memory \"${focus.title}\" (memory [1]). $query" else query,
                providers = selectedProviders.value,
                memories = contextMemories,
                agentMode = agentModeEnabled.value,
                deviceContext = DeviceContext.promptBlock(app) + "\n" +
                    withContext(Dispatchers.IO) { com.keepsakeai.app.calendar.CalendarReader.promptBlock(app) },
                todosContext = todoStore.all().filter { !it.done }.take(30).joinToString("\n") { t ->
                    "- ${t.text}" + (t.due?.let { d -> " (due " + java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.ENGLISH).format(java.util.Date(d)) + ")" } ?: "")
                },
                factsContext = dao.getFacts().sortedByDescending { it.pinned }.take(25)
                    .joinToString("\n") { "- ${it.fact}${if (it.pinned) " (important)" else ""}" } +
                    runCatching { "\n\n" + com.keepsakeai.app.intents.engine.IntentEngine.pilotContext(app) }.getOrDefault("") +
                    runCatching { tasteLine().let { if (it.isBlank()) "" else "\n\n$it" } }.getOrDefault(""),
                moneyContext = withContext(Dispatchers.Default) {
                    spendDigest(
                        expenses.value.ifEmpty { dao.observeAllExpenses().first() },
                        com.keepsakeai.app.data.preferences.MoneyPrefs(app).budgets,
                        includeRows = isMoneyQuestion(query)
                    )
                }
            )
            pilotResponses.value = pilotResponses.value.map { r ->
                if (r.isError) r else r.copy(
                    cited = Regex("""\[(\d{1,2})]""").findAll(r.content)
                        .mapNotNull { m -> used.getOrNull(m.groupValues[1].toInt() - 1)?.id }
                        .distinct().toList()
                )
            }
            isAskingPilot.value = false
        }
    }


    fun approvePendingUpi(item: PendingUpiTransactionEntity, categoryOverride: String = item.suggestedCategory) {
        viewModelScope.launch {
            // An email or another message may have saved this payment while it waited for review.
            // Not for a "possible duplicate": approving it is you saying "keep both".
            val keepBoth = item.bankOrApp.endsWith(com.keepsakeai.app.finance.DupeCheck.MAYBE_MARK)
            if (!keepBoth && guard.expenseExists(item.amount, item.utrRef, item.receivedAt, text = item.rawMessage)) {
                dao.deletePendingUpi(item)
                refreshWidget()
                return@launch
            }
            if (item.type == TxnType.INVESTMENT || item.type == TxnType.TRANSFER) {
                // Filed under Investments or Transfers, never as spending.
                guard.saveTransfer(item)
                if (item.suggestedCategory == "Card bill") {
                    runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCardBillPaid(app, item.amount, item.receivedAt) }
                    todos.value = todoStore.all(); reminders.value = reminderStore.all()
                }
                dao.deletePendingUpi(item)
                refreshWidget()
                return@launch
            }
            dao.insertExpense(
                ExpenseEntity(
                    merchant = item.merchant,
                    amount = item.amount,
                    currency = item.currency,
                    category = categoryOverride,
                    notes = com.keepsakeai.app.finance.DupeCheck.notesFor(guard.refOf(item), com.keepsakeai.app.finance.DupeCheck.balance(item.rawMessage), guard.cleanSource(item.bankOrApp)),
                    sourceMethod = guard.cleanSource(item.bankOrApp).let { if (" · " in it) it else "UPI · $it" },
                    timestamp = item.receivedAt,
                    type = item.type
                )
            )
            if (item.type == TxnType.EXPENSE) {
                runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onPayment(app, item.merchant, item.amount, item.receivedAt) }
                todos.value = todoStore.all(); reminders.value = reminderStore.all()
            }
            if (item.type == TxnType.TRANSFER) {
                // A transfer is bookkeeping, not something to remember: no receipt memory and no card.
                dao.deletePendingUpi(item)
                refreshWidget()
                return@launch
            }
            val embed = app.vectorSearch.embedText("UPI receipt ${item.merchant} ${item.currency} ${item.amount} $categoryOverride ${item.rawMessage}")
            dao.insertMemory(
                MemoryEntity(
                    title = "${item.merchant} — ${item.currency} ${item.amount}",
                    rawContent = item.rawMessage,
                    aiSummary = "Approved payment via ${item.bankOrApp} ($categoryOverride).",
                    collectionName = "Receipts",
                    source = CaptureSource.UPI_MESSAGE,
                    tagsCsv = "upi,receipt,${categoryOverride.lowercase()}",
                    embeddingCsv = app.vectorSearch.encodeVector(embed),
                    createdAt = item.receivedAt
                )
            )
            dao.deletePendingUpi(item)
            refreshWidget()
        }
    }

    fun dismissPendingUpi(item: PendingUpiTransactionEntity) {
        rememberDismissed(item)
        viewModelScope.launch { dao.deletePendingUpi(item); refreshWidget() }
    }

    fun approveAllPendingUpi() {
        viewModelScope.launch {
            pendingUpi.value.filterNot { it.bankOrApp.endsWith(com.keepsakeai.app.finance.DupeCheck.MAYBE_MARK) }.forEach { approvePendingUpi(it) } // possible duplicates wait for you
        }
    }

    val isScanningSms = MutableStateFlow(false)

    /**
     * Replays the SMS inbox for the last [days] days into the Pending approval queue, skipping anything already seen.
     * [recover]: bring back payments that were cleared or dismissed from the queue (they're skipped otherwise); anything
     * already approved, or still waiting, is still skipped.
     */
    /** Matches each card-bill debit SMS to its saved payment (same amount, within a day and a half) and files it as a card bill. */
    private suspend fun fileCardBills(cardDebits: List<UpiSmsInboxScanner.ScannedDebit>): Int {
        if (cardDebits.isEmpty()) return 0
        var fixed = 0
        val all = dao.getAllExpenses()
        val used = HashSet<Long>()
        // The same SMS is often stored twice: one payment per amount and card within a few minutes.
        val distinct = cardDebits.sortedBy { it.item.receivedAt }.fold(mutableListOf<UpiSmsInboxScanner.ScannedDebit>()) { acc, sd ->
            if (acc.none { com.keepsakeai.app.finance.CardBills.samePayment(it.item.amount, it.parsed.toAccount, it.item.receivedAt, sd.item.amount, sd.parsed.toAccount, sd.item.receivedAt, 15L * 60_000) }) acc += sd
            acc
        }
        distinct.forEach { sd ->
            val item = sd.item
            val near = all.filter { kotlin.math.abs(it.amount - item.amount) < 1.0 && kotlin.math.abs(it.timestamp - item.receivedAt) <= 36L * 3_600_000 }
            val match = near.firstOrNull { it.id !in used }
            // Already matched to an earlier copy of this payment: nothing to add.
            if (match == null && near.isNotEmpty()) return@forEach
            if (match != null) {
                used += match.id
                val isBill = match.type == TxnType.TRANSFER && com.keepsakeai.app.finance.TransferMatcher.isCardBill("${match.merchant} ${match.category}")
                if (!isBill) { dao.insertExpense(match.copy(merchant = sd.parsed.merchant, category = "Card bill", type = TxnType.TRANSFER)); fixed++ }
            } else if (upiKey(item) !in dismissedUpiKeys()) {
                guard.saveTransfer(item.copy(merchant = sd.parsed.merchant, suggestedCategory = "Card bill", type = TxnType.TRANSFER)); fixed++
            }
        }
        return fixed
    }

    /** Parcels on their way (from the last SMS read): shown on home. */
    val deliveries = MutableStateFlow<List<com.keepsakeai.app.capture.Deliveries.Update>>(emptyList())

    /**
     * Each card statement becomes "Pay credit card XX3092 · ₹45,701" on its due date (9 am, reminded the day before),
     * unless a payment of at least the minimum to that card came after the statement.
     */
    private suspend fun fileStatements(list: List<Pair<com.keepsakeai.app.finance.CardStatement.Statement, Long>>): Int {
        if (list.isEmpty()) return 0
        val zone = java.time.ZoneId.systemDefault()
        val paid = dao.getAllExpenses().filter { com.keepsakeai.app.finance.TransferMatcher.isCardBill("${it.merchant} ${it.category}") }
        var added = 0
        list.groupBy { "${it.first.card}|${it.first.dueDate}" }.values.map { it.maxBy { p -> p.second } }.forEach { (st, at) ->
            val due = st.dueDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            if (due < System.currentTimeMillis() - 86_400_000L) return@forEach
            val settled = paid.any { p ->
                p.timestamp >= at && p.amount + 1 >= (st.minDue ?: st.totalDue) &&
                    (st.card == null || p.merchant.contains(st.card))
            }
            if (settled) return@forEach
            val title = "Pay credit card" + (st.card?.let { " XX$it" } ?: "") + " · " + com.keepsakeai.app.intents.engine.IntentMatch.rupees(st.totalDue)
            val id = due + (st.card?.toLongOrNull() ?: 0L)
            if (reminderStore.all().any { it.id == id }) return@forEach
            val r = KeepReminder(id = id, title = title, atMillis = due, kind = "due", memoryId = 0L, status = "scheduled", hasTime = false)
            val kept = reminderStore.add(r)
            if (kept.id == r.id) { runCatching { com.keepsakeai.app.worker.ReminderWorker.schedule(app, r) }; added++ }
        }
        return added
    }

    /** Removes repeated card-bill payments (same card, same amount to the paisa, within a day and a half); keeps the first. */
    private suspend fun dedupeCardBills(): Int {
        val bills = dao.getAllExpenses().filter {
            it.type == TxnType.TRANSFER && com.keepsakeai.app.finance.TransferMatcher.isCardBill("${it.merchant} ${it.category}")
        }.sortedBy { it.id }
        val extra = com.keepsakeai.app.finance.CardBills.repeats(bills.map { com.keepsakeai.app.finance.CardBills.Row(it.id, it.amount, it.merchant, it.timestamp) })
        bills.filter { it.id in extra }.forEach { dao.deleteExpense(it) }
        return extra.size
    }

    private var lastAutoSmsScan = 0L

    /** Quietly reads the last few days of SMS when home opens (at most every 10 minutes), so payments show up on their own. */
    fun autoScanSms() {
        if (androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_SMS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSmsScan < 10 * 60_000) return
        lastAutoSmsScan = now
        viewModelScope.launch { runCatching { withContext(Dispatchers.IO) { dedupeCardBills() } } }
        val p = app.getSharedPreferences("sms_auto", android.content.Context.MODE_PRIVATE)
        val deep = !p.getBoolean("card_bills_v1", false)
        if (deep) p.edit().putBoolean("card_bills_v1", true).apply()
        // Once after this update: four months back, so earlier card bills are filed properly.
        scanSmsInboxForUpi(days = if (deep) 120 else 4, quiet = true)
    }

    fun scanSmsInboxForUpi(days: Int = 30, recover: Boolean = false, quiet: Boolean = false) {
        if (isScanningSms.value) return
        viewModelScope.launch {
            isScanningSms.value = true
            try { scanSmsBody(days, recover, quiet) } finally { isScanningSms.value = false }
        }
    }

    private suspend fun scanSmsBody(days: Int, recover: Boolean, quiet: Boolean) {
        run {
            val scan = withContext(Dispatchers.IO) { UpiSmsInboxScanner.scanInbox(app, days) }
            // Card bills paid, first: the payment is a transfer, not spending, but it still ticks off "Pay credit card bill"
            // and stops its reminders. Safe to repeat, so the last few days are always checked.
            val recentCut = System.currentTimeMillis() - 4L * 86_400_000
            val cardDebits = scan.debits.filter { it.parsed.category == "Card bill" }
            var cardTicked = 0
            var cardPaid: Pair<Double, Long>? = null
            cardDebits.filter { it.item.receivedAt >= recentCut }.forEach { sd ->
                cardTicked += com.keepsakeai.app.intents.engine.IntentEngine.onCardBillPaid(app, sd.item.amount, sd.item.receivedAt, sd.parsed.toAccount)
                if (cardPaid == null) cardPaid = sd.item.amount to sd.item.receivedAt
            }
            scan.cardPayments.filter { it.at >= recentCut }.forEach { cp ->
                cardTicked += com.keepsakeai.app.intents.engine.IntentEngine.onCardBillPaid(app, cp.payment.amount, cp.at, cp.payment.card)
                if (cardPaid == null) cardPaid = cp.payment.amount to cp.at
            }
            // Card bills already saved by older versions may sit as spending (counted twice) or under a name that doesn't
            // say "card bill". File each as a card bill, or add it when it was never saved.
            val billsFixed = withContext(Dispatchers.IO) { fileCardBills(cardDebits) }
            if (billsFixed > 0) statusMessage.value = "Filed $billsFixed credit card bill payment${if (billsFixed > 1) "s" else ""} (not counted as spending)"
            // Card statements: a reminder to pay by the due date, unless that bill is already paid.
            val billsDue = withContext(Dispatchers.IO) { fileStatements(scan.statements) }
            // Parcels arriving today or tomorrow, or delivered today.
            deliveries.value = com.keepsakeai.app.capture.Deliveries.current(scan.deliveries, java.time.LocalDate.now())
            runCatching { com.keepsakeai.app.widget.GlanceSources.saveParcels(app, deliveries.value) }
            if (cardDebits.isNotEmpty() || scan.cardPayments.isNotEmpty() || billsDue > 0) { todos.value = todoStore.all(); reminders.value = reminderStore.all() }
            val cardNote = if (cardTicked > 0) cardPaid?.let { (amt, at) ->
                val day = java.text.SimpleDateFormat("d MMM", java.util.Locale.ENGLISH).format(java.util.Date(at))
                "Card bill of ${com.keepsakeai.app.intents.engine.IntentMatch.rupees(amt)} paid on $day: ticked off".also { statusMessage.value = it }
            } else null
            val found = scan.debits.map { it.item }
            val dismissed = dismissedUpiKeys()
            var added = 0
            val fresh = mutableListOf<PendingUpiTransactionEntity>()
            // Learn the user's own accounts and record credits first, so a debit can be matched to its credit.
            guard.learnAccounts(scan.accounts)
            guard.backfill(scan.debits.map { it.item }) // older payments get their reference and balance first
            scan.credits.forEach { (credit, at) -> guard.noteCredit(credit, at); runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCredit(app, credit.amount, at) } }
            scan.deposits.forEach { (d, at) -> com.keepsakeai.app.finance.Deposits.remember(app, d, at) }
            var filedAsTransfers = 0
            scan.cardPayments.forEach { cp ->
                // The card company's confirmation: list it under "not counted as spending" unless the bank's debit for it is there.
                val debitSeen = cardDebits.any { kotlin.math.abs(it.item.amount - cp.payment.amount) < 1.0 && kotlin.math.abs(it.item.receivedAt - cp.at) < 3L * 86_400_000 }
                if (!debitSeen && !guard.seenMessage(cp.raw, cp.at, exactTime = true) && !guard.isDuplicate(cp.payment.amount, null, cp.at, wide = true, text = cp.raw)) {
                    guard.saveTransfer(
                        PendingUpiTransactionEntity(
                            merchant = "Credit card bill" + (cp.payment.card?.let { " XX$it" } ?: ""), amount = cp.payment.amount, currency = "INR",
                            suggestedCategory = "Card bill", bankOrApp = "Card · payment received", utrRef = null, rawMessage = cp.raw,
                            receivedAt = cp.at, type = TxnType.TRANSFER
                        )
                    )
                    filedAsTransfers++
                }
            }
            scan.debits.forEach { sd ->
                val item = sd.item
                if (!recover && (upiKey(item) in dismissed || guard.seenMessage(item.rawMessage, item.receivedAt, exactTime = true))) return@forEach
                val verdict = guard.verdict(item.amount, item.utrRef, item.receivedAt, item.rawMessage, merchant = item.merchant, source = item.bankOrApp)
                if (verdict == com.keepsakeai.app.finance.DupeCheck.Verdict.SAME) { guard.nameGenericCopy(item); return@forEach }
                val maybe = verdict == com.keepsakeai.app.finance.DupeCheck.Verdict.MAYBE
                val type = guard.classify(sd.parsed, item.receivedAt)
                if (maybe) {
                    // Can't tell if this is a copy of one already saved: you decide (keep both, or drop it).
                    fresh.add(item.copy(type = type, bankOrApp = item.bankOrApp + com.keepsakeai.app.finance.DupeCheck.MAYBE_MARK))
                } else if (type == TxnType.TRANSFER || type == TxnType.INVESTMENT) {
                    // Money between your own accounts needs no review: file it under Transfers.
                    guard.saveTransfer(item.copy(type = type))
                    filedAsTransfers++
                } else {
                    fresh.add(item.copy(type = type))
                }
            }
            // Let AI sort payees the keyword rules couldn't place.
            val unknown = fresh.filter { it.suggestedCategory == "Other" && !it.merchant.endsWith(" payment") }
                .map { it.merchant }.distinct().take(80)
            val aiCats = if (unknown.isEmpty()) emptyMap() else app.mindPilotClient.categorizeMerchants(unknown)
            fresh.forEach { item ->
                dao.insertPendingUpi(aiCats[item.merchant]?.let { item.copy(suggestedCategory = it) } ?: item)
                added++
            }
            // Brought back: no longer dismissed, so they stay in the queue.
            if (recover && fresh.isNotEmpty()) forgetDismissed(fresh.map(::upiKey).toSet())
            isScanningSms.value = false
            refreshWidget()
            val transferNote = if (filedAsTransfers > 0) "$filedAsTransfers moved to transfers" else ""
            if (quiet) {
                if (added > 0) statusMessage.value = "$added new payment${if (added > 1) "s" else ""} from your messages to review"
                return@run
            }
            statusMessage.value = when {
                recover && added > 0 -> "Brought back $added payment${if (added > 1) "s" else ""} to review"
                recover -> "Nothing to bring back: every payment in your messages is already approved or waiting"
                found.isEmpty() -> "No UPI payments found in the last $days days"
                added == 0 && filedAsTransfers == 0 -> "All ${found.size} payments already imported"
                added == 0 -> "Nothing new to review. $transferNote"
                else -> "Found $added new payment${if (added > 1) "s" else ""} to review" + if (transferNote.isNotEmpty()) " · $transferNote" else ""
            }
            cardNote?.let { statusMessage.value = it + " · " + statusMessage.value }
        }
    }

    val importedCount: StateFlow<Int> = dao.observeImportedCount()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    /** Removes every payment that came from messages (approved + waiting) so a clean re-import is possible. */
    fun removeImportedPayments() {
        viewModelScope.launch {
            val n = dao.deleteImportedExpenses()
            dao.deleteUpiMemories()
            dao.clearPendingUpi()
            app.getSharedPreferences("upi_prefs", android.content.Context.MODE_PRIVATE).edit().remove("dismissed").apply()
            runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
            statusMessage.value = "Removed $n imported payment${if (n == 1) "" else "s"}"
        }
    }

    /** When the review queue was last cleared, while it can still be undone; 0 when there's nothing to undo. */
    val lastClearedAt = MutableStateFlow(clearedSnapshotAt())

    private fun clearedPrefs() = app.getSharedPreferences("upi_prefs", android.content.Context.MODE_PRIVATE)

    private fun clearedSnapshotAt(): Long =
        clearedPrefs().getLong("cleared_at", 0L).takeIf { System.currentTimeMillis() - it < 14L * 24 * 60 * 60 * 1000 } ?: 0L

    /** Clears the review queue, keeping a copy for 14 days so it can be undone. */
    fun clearPendingUpi() {
        viewModelScope.launch {
            val items = pendingUpi.value
            if (items.isEmpty()) return@launch
            val arr = org.json.JSONArray(items.map { p ->
                org.json.JSONObject().put("merchant", p.merchant).put("amount", p.amount).put("currency", p.currency)
                    .put("category", p.suggestedCategory).put("source", p.bankOrApp).put("utr", p.utrRef ?: "")
                    .put("raw", p.rawMessage).put("at", p.receivedAt).put("type", p.type)
            })
            clearedPrefs().edit().putString("cleared", arr.toString()).putLong("cleared_at", System.currentTimeMillis()).apply()
            items.forEach { rememberDismissed(it) }
            dao.clearPendingUpi()
            lastClearedAt.value = clearedSnapshotAt()
            statusMessage.value = "Cleared ${items.size} to review · you can undo this in Spend"
        }
    }

    /** Puts the last cleared queue back, exactly as it was. */
    fun undoClearPendingUpi() {
        viewModelScope.launch {
            val arr = runCatching { org.json.JSONArray(clearedPrefs().getString("cleared", "[]")) }.getOrNull() ?: return@launch
            val waiting = pendingUpi.value.map(::upiKey).toSet()
            val items = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                PendingUpiTransactionEntity(
                    merchant = o.getString("merchant"), amount = o.getDouble("amount"), currency = o.optString("currency", "INR"),
                    suggestedCategory = o.optString("category", "Other"), bankOrApp = o.optString("source"),
                    utrRef = o.optString("utr").ifBlank { null }, rawMessage = o.optString("raw"),
                    receivedAt = o.getLong("at"), type = o.optString("type", TxnType.EXPENSE),
                )
            }.filterNot { upiKey(it) in waiting }
            items.forEach { dao.insertPendingUpi(it) }
            forgetDismissed(items.map(::upiKey).toSet())
            clearedPrefs().edit().remove("cleared").remove("cleared_at").apply()
            lastClearedAt.value = 0L
            refreshWidget()
            statusMessage.value = "Brought back ${items.size} payment${if (items.size == 1) "" else "s"} to review"
        }
    }

    private fun forgetDismissed(keys: Set<String>) {
        clearedPrefs().edit().putStringSet("dismissed", dismissedUpiKeys() - keys).apply()
    }

    /** Move a payment out of spending (or back in). The change sticks; transfers stay listed under Transfers. */
    fun setExpenseTransfer(expense: ExpenseEntity, transfer: Boolean) {
        viewModelScope.launch {
            dao.setExpenseType(expense.id, if (transfer) TxnType.TRANSFER else TxnType.EXPENSE)
            var alsoMoved = 0
            if (transfer) {
                // Remember the payee, and move its other imported payments too.
                guard.rememberTransferPayee(expense.merchant)
                val key = com.keepsakeai.app.finance.TransferMatcher.payeeKey(expense.merchant)
                dao.getAllExpenses().filter {
                    it.id != expense.id && it.type == TxnType.EXPENSE && !it.sourceMethod.equals("Manual", true) &&
                        com.keepsakeai.app.finance.TransferMatcher.payeeKey(it.merchant) == key
                }.forEach { dao.setExpenseType(it.id, TxnType.TRANSFER); alsoMoved++ }
            } else {
                guard.forgetTransferPayee(expense.merchant)
            }
            refreshWidget()
            statusMessage.value = when {
                transfer && alsoMoved > 0 -> "Moved ${expense.merchant} and $alsoMoved more to transfers. Future ones will go there too."
                transfer -> "Moved ${expense.merchant} to transfers. Future ones will go there too."
                else -> "${expense.merchant} counts as spending again"
            }
        }
    }

    /** What a tidy-up found. Transfers are already moved (reversible); duplicates wait here for the user's go-ahead. */
    data class CleanupPlan(val duplicates: List<com.keepsakeai.app.finance.DuplicateFinder.Dupe>, val transfersMoved: Int)

    val cleanupPlan = MutableStateFlow<CleanupPlan?>(null)
    val isCleaning = MutableStateFlow(false)

    /**
     * One pass over what's already saved: re-read the SMS inbox to learn credits and own accounts, move payments that
     * were transfers between own accounts out of spending, and list payments saved twice.
     */
    fun startCleanup(days: Int = 90) {
        if (isCleaning.value) return
        viewModelScope.launch {
            isCleaning.value = true
            val before = dao.countTransfers()
            val scan = withContext(Dispatchers.IO) { UpiSmsInboxScanner.scanInbox(app, days) }
            guard.learnAccounts(scan.accounts)
            // Give older payments their message's reference and balance, so same-amount ones aren't taken for copies.
            guard.backfill(scan.debits.map { it.item })
            scan.credits.forEach { (credit, at) -> guard.noteCredit(credit, at); runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCredit(app, credit.amount, at) } }
            scan.deposits.forEach { (d, at) -> com.keepsakeai.app.finance.Deposits.remember(app, d, at) }
            // Deposits, funds and the like: out of spending and review, into Investments.
            val invested = moveInvestments()
            scan.debits.forEach { sd ->
                val item = sd.item
                if (guard.classify(sd.parsed, item.receivedAt) != TxnType.TRANSFER) return@forEach
                val from = item.receivedAt - 5 * 60_000
                val to = item.receivedAt + 5 * 60_000
                val utr = item.utrRef
                // Not saved yet (for example the bank email never arrived)? File it as a transfer now.
                if (!guard.isDuplicate(item.amount, utr, item.receivedAt, text = item.rawMessage)) guard.saveTransfer(item.copy(type = TxnType.TRANSFER))
                if (utr != null) {
                    dao.markExpenseTransferByNote("UTR: $utr")
                    dao.markPendingTransferByUtr(utr)
                } else {
                    dao.markExpenseTransferByAmount(item.amount, from, to, 0)
                    dao.markPendingTransferByAmount(item.amount, from, to, 0)
                }
            }
            // Own name or payees you marked: bank emails and receipts carry no account details to match on.
            dao.getAllExpenses().filter { it.type == TxnType.EXPENSE && !it.sourceMethod.equals("Manual", true) }
                .filter { guard.typeForMerchant(it.merchant, it.category + " " + it.notes) == TxnType.TRANSFER }
                .forEach { dao.setExpenseType(it.id, TxnType.TRANSFER) }
            val moved = (dao.countTransfers() - before).coerceAtLeast(0)
            // Approved payments keep their SMS as a receipt memory with the same time: lets tidy-up spot re-posted copies.
            val messages = dao.getAllMemories().filter { it.source == CaptureSource.UPI_MESSAGE }.associate { it.createdAt to it.rawContent }
            val dupes = com.keepsakeai.app.finance.DuplicateFinder.find(dao.getAllExpenses(), messages)
            isCleaning.value = false
            refreshWidget()
            if (dupes.isEmpty()) {
                val parts = listOfNotNull(
                    if (moved > 0) "$moved moved to transfers" else null,
                    if (invested > 0) "$invested moved to investments" else null,
                )
                statusMessage.value = if (parts.isEmpty()) "Tidy-up done: nothing to fix" else "Tidy-up done: " + parts.joinToString(", ") + ", no duplicates found"
            } else {
                cleanupPlan.value = CleanupPlan(dupes, moved)
            }
        }
    }

    /** Moves saved and waiting payments that are really investments into Investments. Returns how many moved. */
    private suspend fun moveInvestments(): Int {
        var n = 0
        val messages = dao.getAllMemories().filter { it.source == CaptureSource.UPI_MESSAGE }.associate { it.createdAt to it.rawContent }
        dao.getAllExpenses().filter { it.type == TxnType.EXPENSE && !it.sourceMethod.equals("Manual", true) }.forEach { e ->
            val text = "${e.merchant} ${e.category} ${e.notes} ${messages[e.timestamp].orEmpty()}"
            if (com.keepsakeai.app.finance.InvestmentMatcher.isInvestment(text)) {
                dao.setExpenseType(e.id, TxnType.INVESTMENT)
                val label = com.keepsakeai.app.finance.InvestmentMatcher.label(text, e.merchant)
                if (label != e.merchant) dao.setExpenseMerchant(e.id, label)
                n++
            }
        }
        dao.observePendingUpi().first().filter { com.keepsakeai.app.finance.InvestmentMatcher.isInvestment("${it.rawMessage} ${it.merchant}") }.forEach { p ->
            guard.saveTransfer(p.copy(type = TxnType.INVESTMENT))
            dao.deletePendingUpi(p)
            n++
        }
        return n
    }

    /** Changes a saved payment's category; with [allFromMerchant], every payment from that merchant, and future ones. */
    fun setExpenseCategory(expense: ExpenseEntity, category: String, allFromMerchant: Boolean) {
        viewModelScope.launch {
            if (allFromMerchant) {
                val n = dao.setCategoryForMerchant(expense.merchant, category)
                com.keepsakeai.app.data.preferences.MoneyPrefs(app).rememberCategory(expense.merchant, category)
                statusMessage.value = "$n ${expense.merchant} payment${if (n == 1) "" else "s"} now in ${category.lowercase()}"
            } else {
                dao.setExpenseCategory(expense.id, category)
                statusMessage.value = "Moved to ${category.lowercase()}"
            }
            refreshWidget()
        }
    }

    /** Move a payment into Investments (or back into spending). */
    fun setExpenseInvestment(expense: ExpenseEntity, investment: Boolean) {
        viewModelScope.launch {
            dao.setExpenseType(expense.id, if (investment) TxnType.INVESTMENT else TxnType.EXPENSE)
            refreshWidget()
            statusMessage.value = if (investment) "Moved ${expense.merchant} to investments" else "${expense.merchant} counts as spending again"
        }
    }

    fun applyCleanup() {
        val plan = cleanupPlan.value ?: return
        cleanupPlan.value = null
        viewModelScope.launch {
            plan.duplicates.forEach { dao.deleteExpense(it.remove) }
            // And the receipt memory each removed copy made.
            val gone = plan.duplicates.map { it.remove.timestamp }.toSet()
            dao.getAllMemories().filter { it.source == CaptureSource.UPI_MESSAGE && it.createdAt in gone }.forEach { dao.deleteMemory(it) }
            refreshWidget()
            statusMessage.value = "Removed ${plan.duplicates.size} duplicate${if (plan.duplicates.size == 1) "" else "s"}" +
                if (plan.transfersMoved > 0) " and moved ${plan.transfersMoved} to transfers" else ""
        }
    }

    fun dismissCleanup() {
        val plan = cleanupPlan.value
        cleanupPlan.value = null
        if (plan != null && plan.transfersMoved > 0) statusMessage.value = "Moved ${plan.transfersMoved} to transfers. Duplicates kept."
    }

    fun setPendingTransfer(item: PendingUpiTransactionEntity, transfer: Boolean) {
        viewModelScope.launch { dao.setPendingType(item.id, if (transfer) TxnType.TRANSFER else TxnType.EXPENSE) }
    }

    fun deleteExpense(expense: ExpenseEntity) {
        viewModelScope.launch {
            dao.deleteExpense(expense)
            statusMessage.value = "Deleted ${expense.merchant}"
            refreshWidget()
        }
    }

    // ── Weather (Open-Meteo, ECMWF) ────────────────────────────────
    val weather = MutableStateFlow(com.keepsakeai.app.weather.WeatherRepo.cached(app))
    private var weatherJob: kotlinx.coroutines.Job? = null

    /** Fresh weather when the last is over 30 minutes old or the phone moved; [force] fetches now. */
    val weatherAlerts = MutableStateFlow(com.keepsakeai.app.weather.WeatherRepo.alerts(app, weather.value))
    val weatherAlertsOn = MutableStateFlow(com.keepsakeai.app.weather.WeatherRepo.alertsOn(app))

    fun refreshWeather(force: Boolean = false) {
        if (weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            com.keepsakeai.app.weather.WeatherRepo.refresh(app, force)?.let { weather.value = it }
            runCatching { com.keepsakeai.app.weather.WeatherRepo.refreshOfficial(app) }
            weatherAlerts.value = withContext(Dispatchers.IO) { com.keepsakeai.app.weather.WeatherRepo.alerts(app, weather.value) }
            runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
        }
    }

    val weatherSummaryOn = MutableStateFlow(com.keepsakeai.app.worker.WeatherSummaryWorker.enabled(app))
    val weatherSummaryHour = MutableStateFlow(com.keepsakeai.app.worker.WeatherSummaryWorker.hour(app))

    fun setWeatherSummary(on: Boolean, hour: Int = weatherSummaryHour.value) {
        com.keepsakeai.app.worker.WeatherSummaryWorker.set(app, on, hour)
        weatherSummaryOn.value = on
        weatherSummaryHour.value = hour
    }

    fun setWeatherAlerts(on: Boolean) {
        com.keepsakeai.app.weather.WeatherRepo.setAlertsOn(app, on)
        weatherAlertsOn.value = on
        if (on) com.keepsakeai.app.worker.WeatherAlertWorker.schedule(app) else com.keepsakeai.app.worker.WeatherAlertWorker.cancel(app)
    }

    // ── Phone files: search, albums, lost & found, tidy-up ────────
    /** What trove has read off the phone (on the phone only), and what it made of it. */
    data class PhoneState(
        val files: List<com.keepsakeai.app.phone.PhoneFile> = emptyList(),
        val albums: List<com.keepsakeai.app.phone.PhoneAlbums.Album> = emptyList(),
        val atRisk: List<com.keepsakeai.app.phone.PhoneCare.AtRisk> = emptyList(),
        val tidy: List<com.keepsakeai.app.phone.PhoneCare.TidyGroup> = emptyList(),
        val bin: List<com.keepsakeai.app.phone.PhoneScanner.BinItem> = emptyList(),
        val storage: List<com.keepsakeai.app.phone.PhoneCare.Slice> = emptyList(),
        val expiring: List<com.keepsakeai.app.phone.PhoneCare.Expiring> = emptyList(),
        val onThisDay: List<Pair<Int, List<com.keepsakeai.app.phone.PhoneFile>>> = emptyList(),
        val loaded: Boolean = false,
    )

    val phone = MutableStateFlow(PhoneState())
    val phoneStatus = MutableStateFlow("")
    /** Set from the home search's "see all on your phone". */
    val phoneQuery = MutableStateFlow("")
    private var phoneJob: kotlinx.coroutines.Job? = null

    /** Reads the index and works out albums and suggestions (no scanning). */
    fun loadPhone() {
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { com.keepsakeai.app.phone.PhoneIndexDb.get(app).dao().all() }
            val bin = withContext(Dispatchers.IO) { com.keepsakeai.app.phone.PhoneScanner.binned(app) }
            val trips = withContext(Dispatchers.IO) {
                dao.getAllMemories().mapNotNull { m ->
                    com.keepsakeai.app.travel.Trips.tripFor(app, m)?.let { t ->
                        if (t.start != null && t.end != null) com.keepsakeai.app.phone.PhoneAlbums.KnownTrip(t.destination, t.start, t.end) else null
                    }
                }
            }
            val now = System.currentTimeMillis()
            phone.value = withContext(Dispatchers.Default) {
                PhoneState(
                    files = files,
                    albums = com.keepsakeai.app.phone.PhoneAlbums.build(files, trips),
                    atRisk = com.keepsakeai.app.phone.PhoneCare.atRisk(files),
                    tidy = com.keepsakeai.app.phone.PhoneCare.tidy(files, now),
                    bin = bin,
                    storage = com.keepsakeai.app.phone.PhoneCare.storage(files),
                    expiring = com.keepsakeai.app.phone.PhoneCare.expiring(files, now),
                    onThisDay = com.keepsakeai.app.phone.PhoneAlbums.onThisDay(files, java.time.LocalDate.now()),
                    loaded = true,
                )
            }
        }
    }

    /** Reads the phone again (new photos, picked folders), then a batch of places, text and picture signals. */
    fun refreshPhone() {
        if (phoneJob?.isActive == true) return
        phoneJob = viewModelScope.launch {
            var lastStep = ""
            com.keepsakeai.app.phone.PhoneScanner.run(app, budget = 250) { step ->
                phoneStatus.value = step
                // Show what's ready so far whenever a new step starts.
                if (step != lastStep) { lastStep = step; loadPhone() }
            }
            phoneStatus.value = ""
            loadPhone()
        }
    }

    /** Photo locations were just allowed: read places again for photos that had none. */
    fun relocatePhone() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { com.keepsakeai.app.phone.PhoneIndexDb.get(app).dao().rereadPlaces() }
            refreshPhone()
        }
    }

    fun addPhoneFolder(tree: Uri) {
        com.keepsakeai.app.phone.PhoneFolders.add(app, tree)
        refreshPhone()
    }

    fun addPhoneFiles(uris: List<Uri>) {
        com.keepsakeai.app.phone.PhoneFolders.addFiles(app, uris)
        refreshPhone()
    }

    fun removePhoneFolder(tree: Uri) {
        com.keepsakeai.app.phone.PhoneFolders.remove(app, tree)
        viewModelScope.launch {
            phoneJob?.join()
            com.keepsakeai.app.phone.PhoneScanner.run(app, budget = 0)
            loadPhone()
        }
    }

    /** Deletes files read with All files access (only those; the caller has confirmed). */
    fun deletePhoneFiles(files: List<com.keepsakeai.app.phone.PhoneFile>) {
        viewModelScope.launch {
            val gone = withContext(Dispatchers.IO) {
                files.filter { com.keepsakeai.app.phone.PhoneCare.canDelete(it) }.count { f ->
                    runCatching { Uri.parse(f.uri).path?.let { java.io.File(it).delete() } == true }.getOrDefault(false)
                }
            }
            statusMessage.value = if (gone > 0) "Deleted $gone file${if (gone > 1) "s" else ""}" else "Couldn't delete those files"
            refreshPhone()
        }
    }

    /** A document's end date found on the phone becomes an expiry in trove (shows in the expiries hub, with its alerts). */
    fun remindPhoneExpiry(e: com.keepsakeai.app.phone.PhoneCare.Expiring) {
        val title = "${e.what}: ${e.file.name.substringBeforeLast('.').take(40)} ends"
        val r = KeepReminder(id = e.endsAt + e.file.uri.hashCode(), title = title, atMillis = e.endsAt,
            kind = com.keepsakeai.app.expiry.Expiries.KIND, memoryId = 0L, hasTime = false)
        reminderStore.add(r, force = true)
        reminders.value = reminderStore.all()
        statusMessage.value = "Added to expiries"
    }

    /** Keep a phone photo or video as a trove memory (goes through the usual capture: places, text, AI summary). */
    fun keepPhoneFiles(files: List<com.keepsakeai.app.phone.PhoneFile>) {
        val media = files.filter { it.kind == "photo" || it.kind == "video" }.map { Uri.parse(it.uri) }
        if (media.isNotEmpty()) captureMediaUris(media.take(10), CaptureSource.SHARE_SHEET)
        else statusMessage.value = "trove keeps photos and videos; open documents in their own app"
    }

    // ── Phone calendar (read-only) ───────────────────────────────
    /** Events from today to two weeks ahead, for the brief, the Today card and the home screen. */
    val calendarEvents = MutableStateFlow<List<com.keepsakeai.app.calendar.CalEvent>>(emptyList())

    fun refreshCalendar() {
        viewModelScope.launch {
            // Deleted or dismissed in the calendar: follow it here first.
            val synced = withContext(Dispatchers.IO) { runCatching { com.keepsakeai.app.calendar.CalendarSync.run(app) }.getOrNull() }
            if (synced != null && (synced.dismissed > 0 || synced.ticked > 0)) {
                reminders.value = reminderStore.all(); todos.value = todoStore.all(); refreshWidget()
            }
            val start = com.keepsakeai.app.ui.spend.startOfDay(System.currentTimeMillis())
            calendarEvents.value = withContext(Dispatchers.IO) {
                com.keepsakeai.app.calendar.CalendarReader.events(app, start, start + 14L * 24 * 60 * 60 * 1000)
            }
            refreshAgenda()
        }
    }

    // ── Who were you with? (after an outing) ─────────────────────
    val whosWith = MutableStateFlow<com.keepsakeai.app.places.WhosWith.Ask?>(null)
    private val whosPrefs get() = app.getSharedPreferences("whos_with", android.content.Context.MODE_PRIVATE)

    fun refreshWhosWith() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            whosWith.value = withContext(Dispatchers.IO) {
                val all = dao.getRecentMemories(1500)
                com.keepsakeai.app.places.WhosWith.pending(
                    all.filter { now - it.createdAt < 4 * 86_400_000L }, all, calendarEvents.value,
                    whosPrefs.getStringSet("done", emptySet()).orEmpty(), now
                )
            }
        }
    }

    private fun doneWhosWith(key: String) {
        whosPrefs.edit().putStringSet("done", (whosPrefs.getStringSet("done", emptySet()).orEmpty() + key).toList().takeLast(200).toSet()).apply()
        whosWith.value = null
    }

    /** Names the people (or "just me") on every card of the outing; split & settle then gets a look. */
    fun answerWhosWith(ask: com.keepsakeai.app.places.WhosWith.Ask, names: List<String>) {
        doneWhosWith(ask.key)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                com.keepsakeai.app.places.WhosWith.tagged(ask.outing.cards.mapNotNull { dao.getMemoryById(it.id) }, names).forEach { dao.updateMemory(it) }
            }
            if (names.isNotEmpty()) {
                runCatching { com.keepsakeai.app.agent.AgentWork.runNow(app, com.keepsakeai.app.agent.AgentId.SPLIT) }
                statusMessage.value = "With ${names.joinToString(", ")}"
            }
            refreshWhosWith()
        }
    }

    fun skipWhosWith(ask: com.keepsakeai.app.places.WhosWith.Ask) { doneWhosWith(ask.key); refreshWhosWith() }

    // ── Agenda: calendar and trove together, day by day ──────────
    val agenda = MutableStateFlow<List<com.keepsakeai.app.agenda.Agenda.Day>>(emptyList())

    fun refreshAgenda() {
        viewModelScope.launch {
            val trips = withContext(Dispatchers.IO) {
                runCatching { dao.getRecentMemories(1500).mapNotNull { com.keepsakeai.app.travel.Trips.tripFor(app, it) } }.getOrDefault(emptyList())
            }
            val open = withContext(Dispatchers.IO) { dao.openIntents() }
            agenda.value = withContext(Dispatchers.Default) {
                com.keepsakeai.app.agenda.Agenda.build(
                    java.time.LocalDate.now(), 14, calendarEvents.value, reminderStore.all(), todoStore.all(), open,
                    trips, weather.value?.days.orEmpty(),
                )
            }
        }
    }

    /** "done" on an agenda line: ticks the to-do, closes the intent, or dismisses the reminder. */
    fun agendaDone(i: com.keepsakeai.app.agenda.Agenda.Item) {
        when {
            i.todoId != null -> toggleTodo(i.todoId)
            i.intentId != null -> setIntentStatus(i.intentId, com.keepsakeai.app.intents.engine.IntentMatch.DONE)
            i.reminderId != null -> reminderStore.all().firstOrNull { it.id == i.reminderId }?.let { dismissReminder(it) }
        }
        viewModelScope.launch { kotlinx.coroutines.delay(400); refreshAgenda() }
    }

    init { refreshCalendar() }

    // ── Email (receipts, orders, tickets, bills) ─────────────────
    private val emailStore = com.keepsakeai.app.email.EmailStore(app)
    val emailAccounts = MutableStateFlow(emailStore.all())
    val emailSyncing: StateFlow<Boolean> = androidx.work.WorkManager.getInstance(app)
        .getWorkInfosByTagFlow(com.keepsakeai.app.worker.EmailSyncWorker.TAG)
        .map { list -> list.any { it.state == androidx.work.WorkInfo.State.RUNNING } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // When a sync finishes, show what it found.
        viewModelScope.launch {
            var was = false
            emailSyncing.collect { now ->
                if (was && !now) {
                    emailAccounts.value = emailStore.all()
                    todos.value = todoStore.all()
                    reminders.value = reminderStore.all()
                    entities.value = entityStore.all()
                }
                was = now
            }
        }
    }

    /** Checks the details with a real sign-in, then saves and starts the first read. Returns an error or null. */
    suspend fun connectEmail(address: String, password: String, provider: com.keepsakeai.app.email.MailProvider, host: String, port: Int): String? {
        val addr = address.trim().lowercase()
        val pw = password.replace(Regex("""\s"""), "")
        if (!addr.contains('@') || pw.isBlank()) return "Enter your email address and app password."
        if (host.isBlank()) return "Enter your mail server (IMAP host)."
        val err = withContext(Dispatchers.IO) {
            runCatching { com.keepsakeai.app.email.MailReader.test(host.trim(), port, addr, pw) }.exceptionOrNull()
        }
        if (err != null) return err.message?.takeIf { err is com.keepsakeai.app.email.MailAuthException }
            ?: "Couldn't connect to ${host.trim()}. Check the server and your internet."
        val id = addr.replace(Regex("[^a-z0-9]"), "_")
        app.apiKeyStore.setEmailPassword(id, pw)
        emailStore.upsert(com.keepsakeai.app.email.EmailAccount(id, addr, provider, host.trim(), port))
        emailAccounts.value = emailStore.all()
        com.keepsakeai.app.worker.EmailSyncWorker.schedule(app)
        com.keepsakeai.app.worker.EmailSyncWorker.runNow(app)
        return null
    }

    fun syncEmailNow() = com.keepsakeai.app.worker.EmailSyncWorker.runNow(app)

    fun disconnectEmail(id: String) {
        emailStore.remove(id)
        app.apiKeyStore.setEmailPassword(id, null)
        emailAccounts.value = emailStore.all()
        com.keepsakeai.app.worker.EmailSyncWorker.schedule(app)
    }

    /** Deletes every memory and payment that came from email. */
    suspend fun removeEmailImports(): Int {
        val n = dao.deleteEmailMemories()
        dao.deleteEmailExpenses()
        emailAccounts.value.forEach { a -> emailStore.update(a.id) { it.copy(kept = 0) } }
        emailAccounts.value = emailStore.all()
        refreshWidget()
        return n
    }

    fun refreshWidget() {
        viewModelScope.launch {
            runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
            runCatching { com.keepsakeai.app.notify.MoneyWatch.check(app) }
        }
    }

    private fun upiKey(item: PendingUpiTransactionEntity) = item.utrRef ?: "${item.amount}@${item.receivedAt}"

    private fun dismissedUpiKeys(): Set<String> =
        app.getSharedPreferences("upi_prefs", android.content.Context.MODE_PRIVATE)
            .getStringSet("dismissed", emptySet()).orEmpty()

    private fun rememberDismissed(item: PendingUpiTransactionEntity) {
        val prefs = app.getSharedPreferences("upi_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putStringSet("dismissed", dismissedUpiKeys() + upiKey(item)).apply()
    }

    fun refreshDailySuggest() {
        viewModelScope.launch {
            val recent = dao.getRecentMemories(10)
            dao.clearSuggestions()
            dao.insertSuggestion(
                DigestSuggestionEntity(
                    headline = "Mind Suggest Daily Brief",
                    body = if (recent.isEmpty()) "Capture a note, link, or receipt to activate daily insights."
                    else "Active across ${recent.map { it.collectionName }.distinct().joinToString(", ")}.",
                    actionLabel = "Ask Mind Pilot"
                )
            )
            runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
        }
    }
}

/** For a capture that came with the user's own note (after "My note:"). */
private const val NOTE_HINT = "The user added a note when saving this, after \"My note:\". It's in their own words and matters most: " +
    "let it shape the title, collection and tags, keep its meaning in the summary, and act on what it asks " +
    "(a reminder, a to-do, a trip or plan this belongs to)."

/** Saved-state key for the cards that are open, in order. */
private const val KEY_MEMORY_STACK = "memory_stack"
