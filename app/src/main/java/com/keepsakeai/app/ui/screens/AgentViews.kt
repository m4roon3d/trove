package com.keepsakeai.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.agent.AgentAction
import com.keepsakeai.app.agent.AgentId
import com.keepsakeai.app.agent.AgentInbox
import com.keepsakeai.app.agent.AgentRunner
import com.keepsakeai.app.agent.AgentTools
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One thing an agent wants to do or wants you to know: approve, not now, or undo once done. */
@Composable
fun AgentActionCard(a: AgentAction, onApprove: () -> Unit, onDismiss: () -> Unit, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    GlassCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Flow.Purple.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Text(a.agent.emoji, fontSize = Ts.title)
            }
            Spacer(Modifier.width(Gap.m))
            Column(Modifier.weight(1f)) {
                Text(a.agent.label.lowercase(), fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.muted)
                Text(a.title, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
                if (a.detail.isNotBlank()) Text(a.detail, fontSize = Ts.meta, color = c.muted)
            }
        }
        Spacer(Modifier.height(Gap.s))
        when (a.status) {
            AgentAction.PENDING -> Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                GlassButton(if (a.tool == "concert_interested") "not for me" else if (a.actionable) "not now" else "dismiss", onClick = onDismiss)
                // Concerts: look at the event page before deciding.
                val gigUrl = if (a.tool == "concert_interested") runCatching { org.json.JSONObject(a.args).optString("url") }.getOrNull()?.takeIf { it.startsWith("http") } else null
                if (gigUrl != null) {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    GlassButton("tickets", onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(gigUrl))) } })
                }
                // Keep in touch: WhatsApp alongside call.
                val reachPhone = if (a.tool == "reach") runCatching { org.json.JSONObject(a.args).optString("phone") }.getOrNull()?.takeIf { it.isNotBlank() } else null
                if (reachPhone != null && com.keepsakeai.app.people.ContactMatch.whatsAppNumber(reachPhone) != null) {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    GlassButton("whatsapp", onClick = { com.keepsakeai.app.people.Reach.whatsApp(ctx, reachPhone) })
                }
                if (a.actionable) GradientButton(
                    when (a.tool) { "reach" -> "call"; "open_link" -> "open"; "add_calendar_event" -> "add to calendar"; "close_todo" -> "mark done"; "rename_card" -> "rename"; "concert_interested" -> "interested"; "split_bill" -> "split it"; else -> "approve" },
                    onClick = onApprove, modifier = Modifier.weight(1f)
                ) else GradientButton("got it", onClick = onApprove, modifier = Modifier.weight(1f))
            }
            AgentAction.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✓ done", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Emerald, modifier = Modifier.weight(1f))
                if (a.undo != null) Text(
                    "undo", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onUndo).padding(horizontal = Gap.m, vertical = Gap.xs)
                )
            }
            else -> Text(if (a.status == AgentAction.UNDONE) "undone" else "dismissed", fontSize = Ts.meta, color = c.muted)
        }
    }
}

/** The agents hub: what's waiting, what's done, which agents are on, and what they did lately. */
fun LazyStaggeredGridScope.agentItems(viewModel: MindSpaceViewModel) {
    item(key = "agents_head", span = StaggeredGridItemSpan.FullLine) {
        val context = LocalContext.current
        val c = LocalFlow.current
        val busy by viewModel.agentsBusy.collectAsState()
        val actions by viewModel.agentActions.collectAsState()
        LaunchedEffect(Unit) { viewModel.refreshAgents() }
        val pending = actions.filter { it.status == AgentAction.PENDING }
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✨", fontSize = Ts.lead)
                Spacer(Modifier.width(Gap.s))
                Column(Modifier.weight(1f)) {
                    Text("trove's agents", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                    Text(
                        if (pending.isEmpty()) "Nothing waiting. They look twice a day, and when something happens."
                        else "${pending.size} waiting for your OK. Nothing changes until you approve.",
                        fontSize = Ts.meta, color = c.muted
                    )
                }
            }
            Spacer(Modifier.height(Gap.m))
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically) {
                GradientButton(if (busy) "looking…" else "look now", onClick = { viewModel.runAgentsNow() }, enabled = !busy, icon = Icons.Rounded.AutoAwesome, modifier = Modifier.weight(1f))
                if (pending.count { it.tool !in AgentTools.NEEDS_SCREEN } > 1) GlassButton("approve all", onClick = { viewModel.approveAllAgents(context, pending) })
            }
            if (busy) {
                Spacer(Modifier.height(Gap.s))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Flow.Purple, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(Gap.s))
                    Text("Agents are reading your money, notes, trips and people…", fontSize = Ts.meta, color = c.muted)
                }
            }
            Spacer(Modifier.height(Gap.xs))
            Text("${AgentRunner.budgetLeft(context).coerceAtLeast(0)} of ${AgentRunner.DAILY_BACKGROUND_CALLS} AI calls left for today's background work", fontSize = Ts.caption, color = c.muted)
        }
    }

    item(key = "agents_list", span = StaggeredGridItemSpan.FullLine) {
        val context = LocalContext.current
        val c = LocalFlow.current
        val actions by viewModel.agentActions.collectAsState()
        val pending = actions.filter { it.status == AgentAction.PENDING }
        val recent = actions.filter { it.status != AgentAction.PENDING }.take(12)
        Column(verticalArrangement = Arrangement.spacedBy(Gap.s)) {
            pending.forEach { a ->
                AgentActionCard(a, { viewModel.approveAgent(context, a) }, { viewModel.dismissAgent(a) }, { viewModel.undoAgent(context, a) })
            }
            if (recent.isNotEmpty()) {
                Spacer(Modifier.height(Gap.s))
                Text("lately", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.muted)
                recent.forEach { a ->
                    AgentActionCard(a, { viewModel.approveAgent(context, a) }, { viewModel.dismissAgent(a) }, { viewModel.undoAgent(context, a) })
                }
            }
        }
    }

    item(key = "agents_settings", span = StaggeredGridItemSpan.FullLine) {
        val context = LocalContext.current
        val c = LocalFlow.current
        @Suppress("UNUSED_VARIABLE") val tick by viewModel.agentActions.collectAsState()
        val inbox = remember { AgentInbox(context) }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("your agents", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
            Text("\"do it\" lets an agent add to-dos, reminders and notes, rename cards and close to-dos without asking. You can undo anything.", fontSize = Ts.meta, color = c.muted)
            Spacer(Modifier.height(Gap.s))
            AgentId.entries.forEach { id ->
                var on by remember(id) { mutableStateOf(inbox.enabled(id)) }
                var auto by remember(id) { mutableStateOf(inbox.autoApprove(id)) }
                Column(Modifier.fillMaxWidth().padding(vertical = Gap.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(id.emoji, fontSize = Ts.title)
                        Spacer(Modifier.width(Gap.s))
                        Column(Modifier.weight(1f)) {
                            Text(id.label, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
                            Text(id.about, fontSize = Ts.caption, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(checked = on, onCheckedChange = { on = it; viewModel.setAgentEnabled(id, it) })
                    }
                    if (on && id != AgentId.PILOT && id != AgentId.EAT) Row(Modifier.padding(start = 30.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("do safe things without asking", fontSize = Ts.meta, color = c.muted, modifier = Modifier.weight(1f))
                        Switch(checked = auto, onCheckedChange = { auto = it; viewModel.setAgentAuto(id, it) })
                    }
                }
            }
        }
    }

    item(key = "agents_log", span = StaggeredGridItemSpan.FullLine) {
        val c = LocalFlow.current
        val runs by viewModel.agentRuns.collectAsState()
        if (runs.isNotEmpty()) GlassCard(Modifier.fillMaxWidth()) {
            Text("what they did", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
            Spacer(Modifier.height(Gap.s))
            val fmt = remember { SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH) }
            runs.take(8).forEach { r ->
                var open by remember(r.id) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = !open }.padding(vertical = Gap.xs)) {
                    Text("${r.agent.emoji} ${r.agent.label} · ${fmt.format(Date(r.at))}", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text(r.summary.ifBlank { r.goal }, fontSize = Ts.meta, color = c.muted, maxLines = if (open) 30 else 2, overflow = TextOverflow.Ellipsis)
                    if (open && r.steps.isNotEmpty()) r.steps.forEach { s -> Text("· $s", fontSize = Ts.caption, color = c.muted) }
                }
            }
        }
    }
}

/** On home, when agents have something waiting. */
@Composable
fun AgentsHomeCard(viewModel: MindSpaceViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val actions by viewModel.agentActions.collectAsState()
    LaunchedEffect(Unit) { viewModel.refreshAgents() }
    val pending = actions.filter { it.status == AgentAction.PENDING }
    if (pending.isEmpty()) return
    GlassCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✨", fontSize = Ts.lead)
            Spacer(Modifier.width(Gap.s))
            Column(Modifier.weight(1f)) {
                Text(if (pending.size == 1) "1 suggestion from your agents" else "${pending.size} suggestions from your agents", fontSize = Ts.body, fontWeight = FontWeight.Bold, color = c.text)
                Text(pending.take(2).joinToString(" · ") { it.title }, fontSize = Ts.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text("›", fontSize = Ts.lead, color = c.muted)
        }
    }
}
