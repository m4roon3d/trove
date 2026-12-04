package com.keepsakeai.app.intents.engine

/**
 * Every kind of intent trove understands. Each says what the AI should pull out of a capture, what reminds you,
 * and what evidence can close it. Adding a kind = adding an entry here (plus a handler only if it needs one).
 */
object IntentKinds {
    enum class Group(val label: String) {
        ENJOY("Watch, read and listen"),
        PLACES("Places and trips"),
        SHOP("Buying"),
        MONEY("Money"),
        PEOPLE("People"),
        ADMIN("Life admin"),
        GROWTH("Learning and making"),
    }

    /** What can tell trove it's done. */
    enum class Evidence {
        /** A payment whose merchant matches the subject (Toit, Croma, BESCOM). */
        PAYMENT,
        /** Money coming back (a refund). */
        REFUND,
        /** A booking or confirmation email that mentions the subject. */
        EMAIL,
        /** A calendar event with the person. */
        CALENDAR,
    }

    /** What reminds you. */
    enum class Nudge { NONE, BEFORE_DUE, NEARBY, RELEASE, WEEKEND, CALENDAR, MORNING_OF, WEEKLY }

    data class Kind(
        val id: String,
        val label: String,
        val doneLabel: String,
        val group: Group,
        /** The line the capture prompt uses to ask for this kind; null when the prompt already has it. */
        val aiHint: String?,
        val evidence: Set<Evidence> = emptySet(),
        val nudges: Set<Nudge> = emptySet(),
        /** Ask for a date in the prompt and keep it as the due date. */
        val hasDue: Boolean = false,
    )

    val all: List<Kind> = listOf(
        // Watch, read and listen
        Kind("watch", "watch", "watched", Group.ENJOY, null, nudges = setOf(Nudge.RELEASE, Nudge.WEEKEND, Nudge.CALENDAR)),
        Kind("read", "read", "read", Group.ENJOY, null),
        Kind("listen", "listen", "listened", Group.ENJOY,
            """{"type": "listen", "subject": podcast, album or artist} for something to listen to later"""),
        // Places and trips
        Kind("try_place", "try", "been there", Group.PLACES, null, setOf(Evidence.PAYMENT), setOf(Nudge.NEARBY, Nudge.CALENDAR)),
        Kind("trip", "trip", "back home", Group.PLACES, null, setOf(Evidence.EMAIL), setOf(Nudge.MORNING_OF)),
        Kind("place_task", "errand", "done", Group.PLACES, null, nudges = setOf(Nudge.NEARBY)),
        Kind("event", "go to", "went", Group.PLACES,
            """{"type": "event", "subject": the event, "place": venue or null, "due": its date (ISO) or null} for an event the user plans to attend (concert, wedding, match, talk)""",
            setOf(Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        // Buying
        Kind("buy", "buy", "bought", Group.SHOP,
            """{"type": "buy", "subject": the product, "amount": budget or price if said, else null} for something the user wants to buy""",
            setOf(Evidence.PAYMENT)),
        Kind("gift", "gift", "given", Group.SHOP, null),
        Kind("return_item", "return", "returned", Group.SHOP,
            """{"type": "return_item", "subject": what to return and where it's from, "due": last day to return (ISO) or null} for something to return or get refunded""",
            setOf(Evidence.REFUND), setOf(Nudge.BEFORE_DUE), hasDue = true),
        // Money
        Kind("owe", "money owed", "settled", Group.MONEY, null),
        Kind("pay_bill", "pay", "paid", Group.MONEY,
            """{"type": "pay_bill", "subject": the bill (e.g. "BESCOM electricity", "credit card"), "amount": number or null, "due": due date (ISO) or null} for a bill to pay""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("cancel", "cancel", "cancelled", Group.MONEY, null, setOf(Evidence.EMAIL)),
        Kind("renew", "renew", "renewed", Group.ADMIN,
            """{"type": "renew", "subject": what to renew (passport, car insurance, driving licence, domain), "due": expiry date (ISO) or null} for something that expires and needs renewing""",
            setOf(Evidence.PAYMENT, Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        // Life admin
        Kind("book", "book", "booked", Group.ADMIN,
            """{"type": "book", "subject": what to book (doctor's appointment, train tickets, haircut, service), "due": by when (ISO) or null} for something to book""",
            setOf(Evidence.EMAIL, Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("follow_up", "follow up", "done", Group.ADMIN,
            """{"type": "follow_up", "subject": what to follow up on (job application, insurance claim, reply), "person": with whom or null, "due": by when (ISO) or null} for something to chase""",
            nudges = setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("todo", "to do", "done", Group.ADMIN, null, nudges = setOf(Nudge.BEFORE_DUE)),
        // People
        Kind("call", "call", "called", Group.PEOPLE,
            """{"type": "call", "subject": what about, "person": who, "due": when (ISO) or null} for calling or messaging someone""",
            nudges = setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("meet", "meet", "met", Group.PEOPLE,
            """{"type": "meet", "subject": what for (catch up, dinner), "person": who} for meeting up with someone""",
            setOf(Evidence.CALENDAR), setOf(Nudge.CALENDAR)),
        // Learning and making
        Kind("learn", "learn", "learnt", Group.GROWTH,
            """{"type": "learn", "subject": the skill, course or topic} for something to learn or practise""",
            nudges = setOf(Nudge.WEEKLY)),
        Kind("cook", "cook", "cooked", Group.GROWTH,
            """{"type": "cook", "subject": the dish or recipe} for a recipe to try""",
            nudges = setOf(Nudge.WEEKEND)),
    )

    private val byId = all.associateBy { it.id }
    fun of(id: String): Kind? = byId[id]
    val ids: Set<String> = byId.keys

    /** Prompt lines for kinds the capture prompt doesn't already describe. */
    fun promptLines(): String = all.mapNotNull { it.aiHint }.joinToString(";\n") { "  $it" }
}
