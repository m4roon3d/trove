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
        HOME("Home and health"),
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
        /** Money coming in for the amount you were waiting for (a claim, a deposit back). */
        CREDIT,
        /** A photo taken there or of it. */
        PHOTO,
    }

    /** Intents that aren't done once: counted check-ins (habit), money towards a target (goal), spend against a limit (budget). */
    enum class Progress { NONE, CHECKINS, AMOUNT, BUDGET }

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
        /** Comes round again this many days after it's done (unless the capture says otherwise). 365 = yearly, 30 = monthly. */
        val repeatDays: Int? = null,
        val progress: Progress = Progress.NONE,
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
        // A credit of about the amount asks "settled?" (for shares and loans owed to you).
        Kind("owe", "money owed", "settled", Group.MONEY, null, setOf(Evidence.CREDIT)),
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
        Kind("habit", "habit", "kept up", Group.GROWTH,
            """{"type": "habit", "subject": the habit (run, meditate, practise guitar), "target": times per week as a number} for a habit to build""",
            nudges = setOf(Nudge.WEEKLY), progress = Progress.CHECKINS),
        Kind("course", "finish", "finished", Group.GROWTH,
            """{"type": "course", "subject": the course or certification and where (Coursera, Udemy), "due": target date (ISO) or null} for a course to finish""",
            setOf(Evidence.EMAIL), setOf(Nudge.WEEKLY), hasDue = true),
        Kind("goal", "goal", "reached", Group.GROWTH,
            """{"type": "goal", "subject": the goal (Goa trip fund, emergency fund), "target": amount to reach in rupees, "due": by when (ISO) or null} for money the user is saving up""",
            nudges = setOf(Nudge.WEEKLY), hasDue = true, progress = Progress.AMOUNT),

        // Money, more
        Kind("invest", "invest", "invested", Group.MONEY,
            """{"type": "invest", "subject": what and where (SIP in Parag Parikh Flexi Cap, PPF, gold), "amount": number or null, "every": 30 for a monthly SIP else null} for an investment to start or make""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("fd", "deposit matures", "decided", Group.MONEY,
            """{"type": "fd", "subject": bank and deposit (ICICI FD 5L), "amount": number or null, "due": maturity date (ISO)} for a fixed or recurring deposit that matures""",
            setOf(Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("claim", "claim", "claimed", Group.MONEY,
            """{"type": "claim", "subject": what to claim (office expenses, health insurance claim), "amount": number or null, "due": deadline (ISO) or null} for money to claim back""",
            setOf(Evidence.CREDIT, Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("collect", "collect", "received", Group.MONEY,
            """{"type": "collect", "subject": what money is due in (rent deposit, refund from Amazon, salary arrears), "amount": number or null} for money the user is waiting to receive""",
            setOf(Evidence.CREDIT, Evidence.REFUND)),
        Kind("tax", "tax", "filed", Group.MONEY,
            """{"type": "tax", "subject": the task (file ITR, submit 80C proofs, pay advance tax), "due": deadline (ISO) or null} for a tax task""",
            setOf(Evidence.EMAIL, Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true, repeatDays = 365),
        Kind("budget", "budget", "kept", Group.MONEY,
            """{"type": "budget", "subject": what it's for (eating out), "category": one of "Food", "Transport", "Shopping", "Bills", "Health", "Entertainment", "Other", "target": monthly limit in rupees} for a monthly spending limit""",
            progress = Progress.BUDGET, repeatDays = 30),
        Kind("sub_review", "still using?", "kept", Group.MONEY, null, repeatDays = 30),

        // Home and health
        Kind("service", "service", "serviced", Group.HOME,
            """{"type": "service", "subject": what and who (car service at Maruti, AC service, RO filter), "due": when (ISO) or null, "every": days between services if said (180 for six months) or null} for servicing a vehicle or appliance""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true, repeatDays = 180),
        Kind("appointment", "appointment", "went", Group.HOME,
            """{"type": "appointment", "subject": with whom and what (Dr Rao dental check-up), "place": clinic or null, "due": date-time (ISO) or null} for a doctor's or other appointment to attend""",
            setOf(Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("refill", "refill", "refilled", Group.HOME,
            """{"type": "refill", "subject": what runs out (gas cylinder, thyroid tablets, water cans), "every": days it lasts or null} for something to refill or re-order regularly""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true, repeatDays = 30),
        Kind("care", "care", "done", Group.HOME,
            """{"type": "care", "subject": the pet or plant task (Bruno's rabies shot, repot the money plant), "due": when (ISO) or null, "every": days between or null} for regular pet or plant care""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true, repeatDays = 365),

        // Life admin, more
        Kind("expiry", "expires", "sorted", Group.ADMIN,
            """{"type": "expiry", "subject": what expires (driving licence, PUC, Amazon voucher), "due": expiry date (ISO)} for a date something stops being valid, including ones read off a photo of a document""",
            setOf(Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("warranty", "warranty ends", "claimed", Group.ADMIN,
            """{"type": "warranty", "subject": the product and seller, "due": the day the warranty ends (ISO; work it out from the purchase date and period)} for a product under warranty""",
            nudges = setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("document", "document", "sorted", Group.ADMIN,
            """{"type": "document", "subject": what (update Aadhaar address, link PAN, get birth certificate), "due": by when (ISO) or null} for a document to get or update""",
            setOf(Evidence.EMAIL), setOf(Nudge.BEFORE_DUE), hasDue = true),

        // People, more
        Kind("birthday", "birthday", "wished", Group.PEOPLE,
            """{"type": "birthday", "subject": "birthday" or "anniversary", "person": whose, "due": the next date (ISO)} for a birthday or anniversary""",
            nudges = setOf(Nudge.BEFORE_DUE), hasDue = true, repeatDays = 365),
        Kind("thank", "thank", "thanked", Group.PEOPLE,
            """{"type": "thank", "subject": what for, "person": who} for thanking someone""",
            nudges = setOf(Nudge.BEFORE_DUE)),
        Kind("reply", "reply", "replied", Group.PEOPLE,
            """{"type": "reply", "subject": to what (Meera's email about the flat), "person": who, "due": by when (ISO) or null} for a message or email to reply to""",
            nudges = setOf(Nudge.BEFORE_DUE), hasDue = true),
        Kind("visit", "visit", "visited", Group.PEOPLE,
            """{"type": "visit", "subject": whom or where to visit (parents in Madurai), "person": who or null, "place": city or null} for visiting someone""",
            nudges = setOf(Nudge.WEEKEND)),
        Kind("lend", "lent", "got back", Group.PEOPLE,
            """{"type": "lend", "subject": the thing (tripod, book), "person": who has it} for something the user lent out (not money)"""),
        Kind("borrow", "borrowed", "gave back", Group.PEOPLE,
            """{"type": "borrow", "subject": the thing, "person": whose it is} for something the user borrowed (not money)"""),

        // Places, more
        Kind("photograph", "photograph", "shot", Group.PLACES,
            """{"type": "photograph", "subject": what to shoot (sunrise at Nandi Hills, Yercaud lake), "place": where} for a photo the user wants to take""",
            setOf(Evidence.PHOTO), setOf(Nudge.NEARBY, Nudge.WEEKEND)),
        Kind("festival", "festival prep", "ready", Group.PLACES,
            """{"type": "festival", "subject": the prep (Diwali shopping, Pongal at home), "due": festival date (ISO) or null} for getting ready for a festival""",
            setOf(Evidence.PAYMENT), setOf(Nudge.BEFORE_DUE), hasDue = true),
    )

    private val byId = all.associateBy { it.id }
    fun of(id: String): Kind? = byId[id]
    val ids: Set<String> = byId.keys

    /** Kinds you check in on rather than finish once. */
    fun isOngoing(id: String) = of(id)?.progress.let { it == Progress.CHECKINS || it == Progress.AMOUNT || it == Progress.BUDGET }

    /** Prompt lines for kinds the capture prompt doesn't already describe. */
    fun promptLines(): String = all.mapNotNull { it.aiHint }.joinToString(";\n") { "  $it" }
}
