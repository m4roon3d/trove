package com.keepsakeai.radar

import com.keepsakeai.core.Gemini
import java.time.LocalDate

/** Gemini reads a bill, invoice, warranty card or policy and fills in an item. */
object RadarAi {
    private val prompt = """This photo is an invoice, bill, warranty card, insurance policy, membership card or ID document from India.
Pull out what's needed to track when its cover or validity ends. Today is ${LocalDate.now()}.
Answer JSON only:
{"name": short name like "Samsung 55in TV", "Car insurance (HDFC Ergo)", "Passport" or "Gym membership",
 "group": "HOME" | "VEHICLE" | "INSURANCE" | "IDS" | "PLANS" | "OTHER",
 "kind": "warranty" for a product's warranty, "renewal" for insurance, IDs, licences, PUC, memberships and plans,
 "brand": string or "", "model": string or "", "serial": serial or IMEI or policy number or "",
 "seller": shop, dealer or insurer or "", "price": amount with currency or "",
 "purchase_date": "YYYY-MM-DD" or null,
 "end_date": "YYYY-MM-DD" when the end or expiry date is written, else null,
 "warranty_months": number when only a period is given (e.g. 12), else null,
 "service_contact": customer care phone, email or website if printed, else ""}"""

    suspend fun read(key: String, jpeg: ByteArray, base: Item): Item {
        val o = Gemini.readPhoto(key, prompt, jpeg)
        fun s(k: String) = o.optString(k).takeIf { it != "null" }.orEmpty().trim()
        fun date(k: String) = s(k).takeIf { it.length == 10 }?.let { runCatching { Radar.at9(LocalDate.parse(it)) }.getOrNull() }
        val purchase = date("purchase_date")
        val months = o.optInt("warranty_months", 0)
        val end = date("end_date") ?: if (purchase != null && months > 0) Radar.endFrom(purchase, months) else null
        val name = s("name").ifBlank { base.name }
        return base.copy(
            name = name,
            group = if (s("group").isNotBlank()) Group.of(s("group")) else Radar.guessGroup(name),
            kind = s("kind").takeIf { it == "warranty" || it == "renewal" } ?: base.kind,
            brand = s("brand").ifBlank { base.brand }, model = s("model").ifBlank { base.model },
            serial = s("serial").ifBlank { base.serial }, seller = s("seller").ifBlank { base.seller },
            price = s("price").ifBlank { base.price },
            purchaseMillis = purchase ?: base.purchaseMillis, endsMillis = end ?: base.endsMillis,
            serviceContact = s("service_contact").ifBlank { base.serviceContact },
        )
    }
}
