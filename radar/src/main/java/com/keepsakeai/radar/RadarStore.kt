package com.keepsakeai.radar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Items and claims, on the phone only. */
class RadarStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("radar", Context.MODE_PRIVATE)

    fun items(): List<Item> = runCatching {
        val a = JSONArray(prefs.getString("items", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Item(
                id = o.getLong("id"), name = o.getString("name"), group = Group.of(o.optString("group")),
                kind = o.optString("kind", "warranty"), brand = o.optString("brand"), model = o.optString("model"),
                serial = o.optString("serial"), seller = o.optString("seller"), price = o.optString("price"),
                purchaseMillis = o.optLong("purchase"), endsMillis = o.optLong("ends"),
                serviceContact = o.optString("service"), notes = o.optString("notes"),
                photo = o.optString("photo").ifBlank { null },
                troveId = o.optLong("troveId", 0L).takeIf { it != 0L },
            )
        }
    }.getOrDefault(emptyList())

    private fun saveItems(list: List<Item>) {
        val a = JSONArray()
        list.forEach {
            a.put(
                JSONObject().put("id", it.id).put("name", it.name).put("group", it.group.name).put("kind", it.kind)
                    .put("brand", it.brand).put("model", it.model).put("serial", it.serial).put("seller", it.seller)
                    .put("price", it.price).put("purchase", it.purchaseMillis).put("ends", it.endsMillis)
                    .put("service", it.serviceContact).put("notes", it.notes).put("photo", it.photo ?: "")
                    .put("troveId", it.troveId ?: 0L)
            )
        }
        prefs.edit().putString("items", a.toString()).apply()
    }

    fun save(item: Item) = saveItems(items().filterNot { it.id == item.id } + item)

    fun delete(id: Long) {
        saveItems(items().filterNot { it.id == id })
        saveClaims(claims().filterNot { it.itemId == id })
    }

    fun claims(): List<Claim> = runCatching {
        val a = JSONArray(prefs.getString("claims", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Claim(o.getLong("id"), o.getLong("item"), o.getLong("at"), o.optString("type"), o.optString("ref"), o.optString("notes"), o.optString("cost"))
        }
    }.getOrDefault(emptyList())

    private fun saveClaims(list: List<Claim>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("item", it.itemId).put("at", it.atMillis).put("type", it.type)
                .put("ref", it.ref).put("notes", it.notes).put("cost", it.cost))
        }
        prefs.edit().putString("claims", a.toString()).apply()
    }

    fun claimsFor(itemId: Long) = claims().filter { it.itemId == itemId }.sortedByDescending { it.atMillis }
    fun saveClaim(c: Claim) = saveClaims(claims().filterNot { it.id == c.id } + c)
    fun deleteClaim(id: Long) = saveClaims(claims().filterNot { it.id == id })
}
