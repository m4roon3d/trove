package com.keepsakeai.app.agent

import android.content.Context
import com.keepsakeai.app.MindSpaceApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The agent loop: Gemini plans, calls trove's tools, reads the results and decides the next step, until it has
 * an answer. Reading tools run at once; changing tools become proposals in the agent inbox. Capped in steps.
 */
object AgentRunner {
    data class Result(val summary: String, val actions: List<AgentAction>, val steps: List<String>, val error: String? = null)

    private val http by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build() }
    private val json = "application/json; charset=utf-8".toMediaType()

    /** Daily allowance of AI calls for agents working in the background (Pilot, which you start, isn't counted). */
    const val DAILY_BACKGROUND_CALLS = 40

    internal fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun budgetLeft(context: Context) = DAILY_BACKGROUND_CALLS - AgentInbox(context).callsToday(today())

    suspend fun run(
        context: Context,
        agent: AgentId,
        goal: String,
        background: String = "",
        maxSteps: Int = 8,
        /** Stops the same proposal coming back on a later run. */
        keyPrefix: String = agent.name,
    ): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext as MindSpaceApp
        val key = app.apiKeyStore.geminiKey
        if (key.isBlank()) return@withContext Result("", emptyList(), emptyList(), "Add a Gemini key in Settings to use agents.")
        val inbox = AgentInbox(app)
        // Jobs you start yourself (Pilot, where to eat) don't use the background agents' daily allowance.
        val counted = agent != AgentId.PILOT && agent != AgentId.EAT
        val steps = mutableListOf<String>()
        val actions = mutableListOf<AgentAction>()

        val now = SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH).format(Date())
        val system = """
            You are trove's ${agent.label} agent, working for the user inside their personal second-brain app. ${agent.about}
            Today is $now. ${runCatching { com.keepsakeai.app.context.DeviceContext.promptBlock(app) }.getOrDefault("")}
            How to work:
            - Look things up with the reading tools before you propose anything. Use ids exactly as tools return them.
            - Changing tools (add_todo, add_reminder, add_calendar_event, save_note, rename_card, close_todo, open_link) only PROPOSE:
              the user approves each one. Propose only what clearly helps, at most 6, and never the same thing twice.
            - Prefer one good save_note (a plan, comparison or list) over many small proposals.
            - Use ₹ for money. Never invent facts, prices or bookings; say when you couldn't find something.
            - Finish with a short reply for the user: what you found and what you've proposed, in plain friendly words, no headings.
        """.trimIndent()

        val contents = JSONArray().put(
            JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", if (background.isBlank()) goal else "$goal\n\nWhat trove knows:\n$background")))
        )
        val body = { JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("function_declarations", AgentTools.declarations())))
            .toString() }

        var summary = ""
        var error: String? = null
        for (step in 1..maxSteps) {
            if (counted && budgetLeft(app) <= 0) { error = "Agents have used today's allowance; they'll carry on tomorrow."; break }
            val resp = call(app, key, body()) ?: run { error = "Gemini didn't answer. Try again in a bit."; null } ?: break
            if (counted) inbox.spendCall(today())
            val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?: run { error = resp.optJSONObject("error")?.optString("message")?.take(120) ?: "No answer."; null } ?: break
            if (!content.has("role")) content.put("role", "model")
            contents.put(content)
            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optJSONObject("functionCall") }
            val text = (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
                .filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }.trim()
            if (calls.isEmpty()) { summary = text; break }

            val responses = JSONArray()
            for (c in calls) {
                val name = c.optString("name")
                val args = c.optJSONObject("args") ?: JSONObject()
                val result: String = if (AgentTools.isAction(name)) {
                    val a = AgentAction(
                        0, agent, AgentTools.describe(name, args), args.optString("why"), name, args.toString(),
                        key = "$keyPrefix:$name:" + args.toString().lowercase(Locale.ROOT).hashCode(),
                    )
                    val added = inbox.propose(a)
                    if (added == null) "Already proposed before; skip it."
                    else {
                        val ran = if (name in AgentTools.SAFE && inbox.autoApprove(agent)) runCatching {
                            val undo = AgentTools.apply(app, added)
                            inbox.update(added.id) { it.copy(status = AgentAction.DONE, undo = undo) }
                            true
                        }.getOrDefault(false) else false
                        actions += inbox.get(added.id) ?: added
                        steps += (if (ran) "did: " else "proposed: ") + added.title
                        if (ran) "Done (the user lets this agent do it)." else "Proposed to the user for approval."
                    }
                } else {
                    steps += "looked at: $name ${args.toString().take(80)}"
                    AgentTools.read(app, name, args)
                }
                responses.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", JSONObject().put("result", result))))
            }
            contents.put(JSONObject().put("role", "user").put("parts", responses))
            if (step == maxSteps) summary = text.ifBlank { "I ran out of steps; here's what I've proposed so far." }
        }

        val result = Result(summary, actions, steps, error.takeIf { summary.isBlank() && actions.isEmpty() } ?: error)
        inbox.logRun(AgentRun(System.currentTimeMillis(), agent, goal, System.currentTimeMillis(), steps, summary.ifBlank { error.orEmpty() }))
        result
    }

    /** One Gemini call with tools, trying the models trove knows work. */
    private fun call(app: MindSpaceApp, key: String, body: String): JSONObject? {
        for (model in app.mindPilotClient.geminiModels()) {
            val r = runCatching {
                http.newCall(
                    Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key")
                        .post(body.toRequestBody(json)).build()
                ).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    when {
                        resp.code == 404 -> null
                        else -> JSONObject(raw)
                    }
                }
            }.getOrNull()
            if (r != null) return r
        }
        return null
    }
}
