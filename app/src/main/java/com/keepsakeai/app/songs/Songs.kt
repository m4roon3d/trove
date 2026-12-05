package com.keepsakeai.app.songs

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Recording a clip, asking Gemini, and keeping a song as a card with a "listen" intent. */
object Songs {
    const val MAX_SECONDS = 30

    fun clipFile(context: Context) = File(File(context.cacheDir, "songs").apply { mkdirs() }, "clip_${System.currentTimeMillis()}.m4a")

    /** Mono AAC, good enough to recognise music; 30 seconds is about 200 KB. */
    fun recorder(context: Context, file: File): MediaRecorder {
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(44100)
        r.setAudioEncodingBitRate(64000)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        return r
    }

    /** Clip → songs. [humming] tells Gemini it's the user's voice, not a recording. Falls back to a words search on what it heard. */
    suspend fun identify(app: MindSpaceApp, clip: ByteArray, humming: Boolean): List<Song> = identifyOrError(app, clip, humming).first

    /** Songs, or why there are none: a Gemini problem is said as such, not as "couldn't place it". */
    suspend fun identifyOrError(app: MindSpaceApp, clip: ByteArray, humming: Boolean): Pair<List<Song>, String?> {
        val (raw, error) = app.mindPilotClient.findSongByAudio(clip, humming)
        if (error != null) return emptyList<Song>() to error
        val songs = SongFind.parse(raw)
        if (songs.isNotEmpty()) return songs to null
        val heard = SongFind.heard(raw) ?: return emptyList<Song>() to null
        val (raw2, error2) = app.mindPilotClient.findSongByWordsOrError(heard)
        return SongFind.parse(raw2) to error2
    }

    /** Keeps the song: a card in Music, tagged song and "to listen", plus a listen intent. Returns the card's id. */
    suspend fun save(app: MindSpaceApp, song: Song, via: String, shared: Pair<String, String>? = null): Long {
        val dao = app.database.dao()
        val now = System.currentTimeMillis()
        // Saved already (a double tap, or Save in the notification and in the app): open that one instead.
        dao.getAllMemories().firstOrNull { SongFind.isSong(it) && it.title == song.label.take(80) }?.let { return it.id }
        val here = runCatching { com.keepsakeai.app.context.DeviceContext.currentLatLng(app) }.getOrNull()
        val day = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH).format(Date(now))
        val place = here?.let { runCatching { com.keepsakeai.app.context.DeviceContext.placeNameAt(app, it.first, it.second) }.getOrNull() }
        val id = dao.insertMemory(
            MemoryEntity(
                title = song.label.take(80),
                rawContent = SongFind.cardText(song, via, listOfNotNull(place?.let { "near $it" }, "on $day").joinToString(", "), shared),
                aiSummary = SongFind.summary(song, via),
                collectionName = SongFind.COLLECTION,
                source = CaptureSource.TEXT_NOTE,
                tagsCsv = listOf(SongFind.TAG, "to listen", song.language.lowercase()).filter { it.isNotBlank() }.joinToString(","),
                lat = here?.first, lng = here?.second,
            )
        )
        runCatching { com.keepsakeai.app.intents.engine.IntentEngine.add(app, "listen", song.label, id) }
        return id
    }
}
