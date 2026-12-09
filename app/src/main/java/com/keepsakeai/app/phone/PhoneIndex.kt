package com.keepsakeai.app.phone

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * One file on the phone that trove knows about: a photo, video or song from the gallery, or a document from a
 * folder you picked. Kept in its own small database so the main one (your memories) never needs a migration for it,
 * and wiping it only means trove reads the phone again.
 */
@Entity(tableName = "phone_files", indices = [Index("takenAt")])
data class PhoneFile(
    @PrimaryKey val uri: String,
    /** photo, video, audio or doc */
    val kind: String,
    val name: String,
    /** Where it lives, e.g. "DCIM/Camera" or "Download/Bills". */
    val folder: String,
    val mime: String,
    val size: Long,
    /** When it was taken (or, failing that, last changed). */
    val takenAt: Long,
    val modifiedAt: Long,
    /** media (gallery) or folder (a folder you picked) */
    val source: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val lat: Double? = null,
    val lng: Double? = null,
    /** Town or area, from the phone's geocoder. */
    val place: String? = null,
    /** Text read from the file on the phone (screenshots, PDFs, notes). */
    val text: String? = null,
    val metaDone: Boolean = false,
    val textDone: Boolean = false,
    val signalsDone: Boolean = false,
    /** 64-bit picture fingerprint: near-identical photos have nearly the same bits. */
    val hash: Long? = null,
    /** Higher is sharper; blurry photos score low. */
    val sharpness: Float? = null,
    /** What's in the picture, from on-phone image labelling ("beach, sky, people"), lower case. */
    val labels: String? = null,
    val labelsDone: Boolean = false,
)

@Dao
interface PhoneDao {
    @Query("SELECT * FROM phone_files ORDER BY takenAt DESC")
    suspend fun all(): List<PhoneFile>

    @Query("SELECT uri, modifiedAt, size FROM phone_files WHERE source = :source")
    suspend fun stamps(source: String): List<PhoneStamp>

    @Upsert
    suspend fun upsert(files: List<PhoneFile>)

    @Query("DELETE FROM phone_files WHERE uri IN (:uris)")
    suspend fun delete(uris: List<String>)

    @Query("SELECT * FROM phone_files WHERE metaDone = 0 AND kind IN ('photo', 'video') ORDER BY takenAt DESC LIMIT :limit")
    suspend fun needMeta(limit: Int): List<PhoneFile>

    @Query("SELECT * FROM phone_files WHERE signalsDone = 0 AND kind = 'photo' ORDER BY takenAt DESC LIMIT :limit")
    suspend fun needSignals(limit: Int): List<PhoneFile>

    @Query("SELECT * FROM phone_files WHERE labelsDone = 0 AND kind = 'photo' ORDER BY takenAt DESC LIMIT :limit")
    suspend fun needLabels(limit: Int): List<PhoneFile>

    @Query("SELECT * FROM phone_files WHERE textDone = 0 ORDER BY takenAt DESC LIMIT :limit")
    suspend fun needText(limit: Int): List<PhoneFile>

    /** Read places again (after photo locations were allowed). */
    @Query("UPDATE phone_files SET metaDone = 0 WHERE kind IN ('photo', 'video') AND lat IS NULL")
    suspend fun rereadPlaces()

    @Query("SELECT COUNT(*) FROM phone_files")
    suspend fun count(): Int

    @Query("DELETE FROM phone_files")
    suspend fun clear()
}

data class PhoneStamp(val uri: String, val modifiedAt: Long, val size: Long)

@Database(entities = [PhoneFile::class], version = 2, exportSchema = false)
abstract class PhoneIndexDb : RoomDatabase() {
    abstract fun dao(): PhoneDao

    companion object {
        @Volatile private var instance: PhoneIndexDb? = null

        fun get(context: Context): PhoneIndexDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, PhoneIndexDb::class.java, "phone_index.db")
                // Only a copy of what's on the phone: safe to rebuild if its shape ever changes.
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }
    }
}

/** Plain rules about files, kept apart so they can be unit-tested. */
object PhoneKinds {
    fun kindOf(mime: String, name: String): String = when {
        mime.startsWith("image/") -> "photo"
        mime.startsWith("video/") -> "video"
        mime.startsWith("audio/") -> "audio"
        name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic") -> "photo"
        name.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "mov", "3gp") -> "video"
        name.substringAfterLast('.', "").lowercase() in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac") -> "audio"
        else -> "doc"
    }

    fun isScreenshot(f: PhoneFile) = f.kind == "photo" &&
        (f.folder.contains("screenshot", true) || f.name.startsWith("Screenshot", true))

    fun fromChatApp(f: PhoneFile): Boolean {
        val p = f.folder.lowercase()
        return "whatsapp" in p || "telegram" in p || "/signal" in p || p.startsWith("signal")
    }

    /** Taken with the phone's own camera (not saved from a chat, the web or a screenshot). */
    fun fromCamera(f: PhoneFile): Boolean {
        val p = f.folder.lowercase()
        return (f.kind == "photo" || f.kind == "video") && !isScreenshot(f) && !fromChatApp(f) &&
            ("dcim" in p || "camera" in p || p.isBlank())
    }

    fun isDownload(f: PhoneFile) = f.folder.contains("download", true)

    /** Worth reading the text of: screenshots, documents, and pictures that came through a chat app. */
    fun wantsText(f: PhoneFile) = f.kind == "doc" || isScreenshot(f) || (f.kind == "photo" && fromChatApp(f))
}
