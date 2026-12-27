package com.keepsakeai.app.people

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale

/** A phone contact as trove sees it. Nothing is copied into trove: people only keep [key] and read the rest live. */
data class PhoneContact(
    val key: String,
    val name: String,
    val phone: String? = null,
    val photo: String? = null,
    /** "MM-dd" */
    val birthday: String? = null,
)

/** Which contact a name in your notes means. Pure and unit-tested. */
object ContactMatch {
    sealed interface Result
    data class One(val contact: PhoneContact) : Result
    data class Many(val options: List<PhoneContact>) : Result
    data object None : Result

    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun match(name: String, contacts: List<PhoneContact>): Result {
        val n = norm(name)
        if (n.length < 3) return None
        val exact = contacts.filter { norm(it.name) == n }
        if (exact.size == 1) return One(exact.first())
        if (exact.size > 1) return Many(exact.take(5))
        // "Ravi" ↔ "Ravi Kumar", "Ravi Kumar" ↔ "Ravi Kumar Iyer": whole-word prefix either way.
        val near = contacts.filter { c ->
            val cn = norm(c.name)
            cn.length >= 3 && (cn.startsWith("$n ") || n.startsWith("$cn "))
        }
        return when (near.size) {
            0 -> None
            1 -> One(near.first())
            else -> Many(near.take(5))
        }
    }

    /** A contact's birthday as "MM-dd", from "1990-05-17", "--05-17" or "17/05/1990". */
    fun birthday(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        Regex("^(?:\\d{4}|-)-(\\d{1,2})-(\\d{1,2})").find(s)?.let { m ->
            return fmt(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        Regex("^(\\d{1,2})[/.](\\d{1,2})(?:[/.]\\d{2,4})?$").find(s)?.let { m ->
            return fmt(m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }
        return null
    }

    private fun fmt(month: Int, day: Int) = if (month in 1..12 && day in 1..31) "%02d-%02d".format(month, day) else null

    /** Digits for a WhatsApp link: a 10-digit Indian mobile gets 91 in front. */
    fun whatsAppNumber(phone: String?): String? {
        val d = phone?.filter { it.isDigit() }.orEmpty().trimStart('0')
        return when {
            d.length == 10 -> "91$d"
            d.length in 11..15 -> d
            else -> null
        }
    }
}

/** Reads contacts on the phone. Only with READ_CONTACTS, except [fromPick] which uses the picker's one-off grant. */
object ContactsBook {
    fun allowed(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    @Volatile private var cache: Pair<Long, List<PhoneContact>>? = null

    /** Everyone with a phone number, with photo and birthday. Kept for a few minutes. */
    fun all(ctx: Context, fresh: Boolean = false): List<PhoneContact> {
        if (!allowed(ctx)) return emptyList()
        val now = System.currentTimeMillis()
        cache?.takeIf { !fresh && now - it.first < 5 * 60_000 }?.let { return it.second }
        val list = runCatching { read(ctx) }.getOrDefault(emptyList())
        cache = now to list
        return list
    }

    /** The phone owner's own name from the "Me" card in contacts, when there is one and contacts are allowed. */
    fun ownerName(ctx: Context): String? {
        if (!allowed(ctx)) return null
        return runCatching {
            ctx.contentResolver.query(
                ContactsContract.Profile.CONTENT_URI, arrayOf(ContactsContract.Profile.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null }
        }.getOrNull()
    }

    fun byKey(ctx: Context, key: String?): PhoneContact? = key?.let { k -> all(ctx).firstOrNull { it.key == k } }

    private fun read(ctx: Context): List<PhoneContact> {
        val cr = ctx.contentResolver
        val byId = linkedMapOf<Long, PhoneContact>()
        cr.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                val have = byId[id]
                if (have == null || c.getInt(5) == 1) {
                    byId[id] = PhoneContact(c.getString(1) ?: continue, name, c.getString(3), c.getString(4))
                }
            }
        }
        cr.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.CommonDataKinds.Event.START_DATE),
            "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?",
            arrayOf(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val bd = ContactMatch.birthday(c.getString(1)) ?: continue
                byId[id]?.let { byId[id] = it.copy(birthday = bd) }
            }
        }
        return byId.values.toList()
    }

    /** The contact chosen in Android's picker (a phone-number row), readable without any permission. */
    fun fromPick(ctx: Context, uri: Uri): PhoneContact? = runCatching {
        ctx.contentResolver.query(
            uri,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            ), null, null, null
        )?.use { c ->
            if (!c.moveToFirst()) null
            else PhoneContact(c.getString(0) ?: return@use null, c.getString(1) ?: return@use null, c.getString(2))
        }
    }.getOrNull()
}

/** Android's own contact picker, limited to people with a number. Needs no permission: trove only sees the one picked. */
class PickPhoneContact : androidx.activity.result.contract.ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit) =
        android.content.Intent(android.content.Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: android.content.Intent?): Uri? =
        intent?.data.takeIf { resultCode == android.app.Activity.RESULT_OK }
}

/** Hands off to the phone's own apps: trove never places a call or sends a message itself. */
object Reach {
    /** Opens the default phone app with the number filled in; you press call. No CALL_PHONE permission. */
    fun dial(ctx: Context, phone: String) = runCatching {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /** Opens the WhatsApp chat with this number. */
    fun whatsApp(ctx: Context, phone: String): Boolean {
        val n = ContactMatch.whatsAppNumber(phone) ?: return false
        return runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://wa.me/$n"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }
}
