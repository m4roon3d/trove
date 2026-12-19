package com.keepsakeai.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.intents.engine.IntentKinds
import com.keepsakeai.app.intents.engine.IntentMatch
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.FlowHeader
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GlassField
import com.keepsakeai.app.ui.components.LogoMark
import com.keepsakeai.app.ui.components.MarkGlyph
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** What's open: everything you mean to do, grouped, with done, snooze and dismiss. */
@Composable
fun IntentsScreen(viewModel: MindSpaceViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val all by viewModel.intents.collectAsState()
    var filter by remember { mutableStateOf("open") }
    val now = System.currentTimeMillis()
    val shown = all.filter { i ->
        when (filter) {
            "open" -> IntentMatch.isOpen(i, now)
            "snoozed" -> i.status == IntentMatch.SNOOZED && !IntentMatch.isOpen(i, now)
            "done" -> i.status == IntentMatch.DONE
            else -> true
        }
    }
    val groups = shown.groupBy { IntentKinds.of(it.kind)?.group ?: IntentKinds.Group.ADMIN }
    val openCount = all.count { IntentMatch.isOpen(it, now) }
    val needsYou = all.filter { it.suggestion != null && IntentMatch.isOpen(it, now) }

    LazyColumn(modifier, contentPadding = PaddingValues(Gap.l), verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        item {
            FlowHeader(eyebrow = "$openCount open", title = "what's ", gradientSuffix = "open", joinSuffix = true,
                leading = { LogoMark(size = 46.dp, glyph = MarkGlyph.ORBIT) }) {
                GlassButton("close", onClick = onClose, icon = Icons.Rounded.Close)
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                listOf("open", "snoozed", "done", "all").forEach { f -> Pill(f, filter == f, { filter = f }) }
            }
        }
        if (needsYou.isNotEmpty() && filter == "open") item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Did these happen?", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = LocalFlow.current.text)
                needsYou.forEach { SuggestionRow(viewModel, it) }
            }
        }
        if (shown.isEmpty()) item {
            Text(
                if (filter == "open") "Nothing open. Say things like \"need to renew my passport by March\" or \"want to try Toit with Arun\"."
                else "Nothing here.",
                fontSize = Ts.body, color = LocalFlow.current.muted
            )
        }
        IntentKinds.Group.entries.forEach { g ->
            val list = groups[g] ?: return@forEach
            item(key = "g_${g.name}") {
                Text(g.label.uppercase(), fontSize = Ts.caption, fontWeight = FontWeight.Bold, color = LocalFlow.current.muted, modifier = Modifier.padding(top = Gap.s))
            }
            items(list, key = { it.id }) { i -> IntentRow(viewModel, i) }
        }
    }
}

@Composable
private fun SuggestionRow(viewModel: MindSpaceViewModel, i: IntentEntity) {
    val c = LocalFlow.current
    Column(Modifier.padding(vertical = Gap.s)) {
        Text(i.subject, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
        Text(i.suggestion.orEmpty(), fontSize = Ts.meta, color = c.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s), modifier = Modifier.padding(top = 4.dp)) {
            Pill("yes", true, { viewModel.answerIntentSuggestion(i, true) })
            Pill("not yet", false, { viewModel.answerIntentSuggestion(i, false) })
        }
    }
}

private val REACH_KINDS = setOf("call", "meet", "birthday", "thank", "reply", "visit")

@Composable
fun IntentRow(viewModel: MindSpaceViewModel, i: IntentEntity) {
    val c = LocalFlow.current
    var menu by remember { mutableStateOf(false) }
    val done = i.status == IntentMatch.DONE
    GlassCard(Modifier.fillMaxWidth(), onClick = i.memoryId?.let { id -> { viewModel.openMemory(id) } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(i.subject, fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = if (done) c.muted else c.text)
                Text(IntentMatch.chip(i) + (i.evidence?.takeIf { done }?.let { " · $it" } ?: ""), fontSize = Ts.meta, color = c.muted, maxLines = 2)
                // "Call Amma", "meet Ravi": one tap to the phone app or WhatsApp when they're a linked contact.
                if (!done && i.kind in REACH_KINDS) {
                    val people by viewModel.entities.collectAsState()
                    val phone = i.person?.let { p -> com.keepsakeai.app.data.preferences.matchEntity(people, "person", p) }?.takeIf { it.linked }?.phone
                    com.keepsakeai.app.ui.components.ReachRow(phone, Modifier.padding(top = Gap.s))
                }
            }
            if (!done) CheckInOrDone(viewModel, i)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "more", tint = c.muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (done || i.status == IntentMatch.DISMISSED) DropdownMenuItem({ Text("reopen") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.OPEN) })
                    else {
                        DropdownMenuItem({ Text("snooze a week") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.SNOOZED, snoozeDays = 7) })
                        DropdownMenuItem({ Text("snooze a month") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.SNOOZED, snoozeDays = 30) })
                        DropdownMenuItem({ Text("dismiss") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.DISMISSED) })
                    }
                }
            }
        }
    }
}

/** On a card: its intents as chips, any "did this happen?" question, and + to add one. */
@Composable
fun IntentChips(viewModel: MindSpaceViewModel, memoryId: Long, cardTitle: String) {
    val c = LocalFlow.current
    val all by viewModel.intents.collectAsState()
    val mine = all.filter { it.memoryId == memoryId && it.status != IntentMatch.DISMISSED }
    var adding by remember { mutableStateOf(false) }
    Column {
        mine.filter { it.suggestion != null && IntentMatch.isOpen(it) }.forEach { SuggestionRow(viewModel, it) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically) {
            mine.forEach { i -> IntentChip(viewModel, i) }
            Pill("+ intent", false, { adding = true })
        }
    }
    if (adding) AddIntentDialog(onDismiss = { adding = false }, defaultSubject = cardTitle) { kind, subject, person, target ->
        viewModel.addIntent(kind, subject, memoryId, person, target); adding = false
    }
}

@Composable
private fun IntentChip(viewModel: MindSpaceViewModel, i: IntentEntity) {
    var menu by remember { mutableStateOf(false) }
    val done = i.status == IntentMatch.DONE
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(if (done) Flow.Sky.copy(alpha = 0.18f) else Flow.Indigo.copy(alpha = 0.12f))
                .clickable { menu = true }.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text((if (done) "✓ " else "") + IntentMatch.chip(i), fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = if (done) Flow.Sky else Flow.Indigo)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (done) DropdownMenuItem({ Text("reopen") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.OPEN) })
            else {
                when (IntentKinds.of(i.kind)?.progress) {
                    IntentKinds.Progress.CHECKINS -> DropdownMenuItem({ Text("check in") }, { menu = false; viewModel.checkInIntent(i.id) })
                    IntentKinds.Progress.AMOUNT, IntentKinds.Progress.BUDGET -> Unit
                    else -> DropdownMenuItem({ Text(IntentKinds.of(i.kind)?.doneLabel ?: "done") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.DONE) })
                }
                DropdownMenuItem({ Text("snooze a week") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.SNOOZED, snoozeDays = 7) })
                DropdownMenuItem({ Text("dismiss") }, { menu = false; viewModel.setIntentStatus(i.id, IntentMatch.DISMISSED) })
            }
        }
    }
}

/** Habits check in, goals take an amount, budgets count themselves; everything else is done once. */
@Composable
private fun CheckInOrDone(viewModel: MindSpaceViewModel, i: IntentEntity) {
    var asking by remember { mutableStateOf(false) }
    when (IntentKinds.of(i.kind)?.progress) {
        IntentKinds.Progress.CHECKINS -> Pill("check in", false, { viewModel.checkInIntent(i.id) })
        IntentKinds.Progress.AMOUNT -> Pill("+ ₹", false, { asking = true })
        IntentKinds.Progress.BUDGET -> Unit
        else -> Pill(IntentKinds.of(i.kind)?.doneLabel ?: "done", false, { viewModel.setIntentStatus(i.id, IntentMatch.DONE) })
    }
    if (asking) {
        var amount by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Put towards ${i.subject}") },
            text = { GlassField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, "Amount in ₹") },
            confirmButton = { TextButton(enabled = amount.toDoubleOrNull() != null, onClick = { viewModel.checkInIntent(i.id, amount.toDouble()); asking = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AddIntentDialog(onDismiss: () -> Unit, defaultSubject: String, onAdd: (String, String, String?, Double?) -> Unit) {
    var kind by remember { mutableStateOf("todo") }
    var subject by remember { mutableStateOf(defaultSubject.take(60)) }
    var person by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an intent") },
        text = {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IntentKinds.all.filter { it.id != "sub_review" }.forEach { k -> Pill(k.label, kind == k.id, { kind = k.id }) }
                }
                Spacer(Modifier.height(Gap.s))
                GlassField(subject, { subject = it }, "What")
                Spacer(Modifier.height(Gap.s))
                GlassField(person, { person = it }, "With or for whom (optional)")
                when (IntentKinds.of(kind)?.progress) {
                    IntentKinds.Progress.CHECKINS -> { Spacer(Modifier.height(Gap.s)); GlassField(target, { target = it.filter(Char::isDigit) }, "Times a week") }
                    IntentKinds.Progress.AMOUNT -> { Spacer(Modifier.height(Gap.s)); GlassField(target, { target = it.filter(Char::isDigit) }, "Target in ₹") }
                    IntentKinds.Progress.BUDGET -> { Spacer(Modifier.height(Gap.s)); GlassField(target, { target = it.filter(Char::isDigit) }, "Monthly limit in ₹") }
                    else -> Unit
                }
            }
        },
        confirmButton = { TextButton(enabled = subject.isNotBlank(), onClick = { onAdd(kind, subject, person.ifBlank { null }, target.toDoubleOrNull()) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Home: how many things are open, and what's due soonest. */
@Composable
fun OpenIntentsCard(viewModel: MindSpaceViewModel, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val all by viewModel.intents.collectAsState()
    val now = System.currentTimeMillis()
    val open = all.filter { IntentMatch.isOpen(it, now) }
    if (open.isEmpty()) return
    val week = now + 7L * 24 * 60 * 60 * 1000
    val dueSoon = open.filter { (it.dueAt ?: Long.MAX_VALUE) <= week }.sortedBy { it.dueAt }
    val ask = open.count { it.suggestion != null }
    GlassCard(modifier.fillMaxWidth(), onClick = { viewModel.overlay.value = com.keepsakeai.app.MainActivity.OVERLAY_INTENTS }) {
        Text("${open.size} things open", fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
        Text(
            listOfNotNull(
                dueSoon.takeIf { it.isNotEmpty() }?.let { l -> "due this week: " + l.take(2).joinToString(", ") { it.subject } },
                ask.takeIf { it > 0 }?.let { "$it to confirm" },
            ).ifEmpty { listOf("tap to see what you're meaning to do") }.joinToString(" · "),
            fontSize = Ts.meta, color = c.muted, maxLines = 2
        )
    }
}

