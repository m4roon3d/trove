package com.keepsakeai.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.BucketList
import com.keepsakeai.app.places.Together
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.FlowHeader
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.LogoMark
import com.keepsakeai.app.ui.components.MarkGlyph
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.components.coverIcon
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** The bucket list: everything to try, visit or watch, with who it's with and what's ticked off. */
@Composable
fun BucketScreen(viewModel: MindSpaceViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val memories by viewModel.allMemories.collectAsState()
    val all = remember(memories) { memories.filter { BucketList.canTickOff(it) }.sortedByDescending { it.createdAt } }
    var filter by remember { mutableStateOf("to do") }
    val people = remember(all) { all.flatMap { Together.people(it) }.distinctBy { it.lowercase() }.sorted() }
    val shown = all.filter { m ->
        when (filter) {
            "to do" -> !BucketList.isDone(m)
            "places" -> BucketList.isPlace(m)
            "to watch" -> BucketList.isWatch(m)
            "ticked off" -> BucketList.isDone(m)
            else -> Together.people(m).any { it.equals(filter, true) } // a person
        }
    }
    val done = all.count { BucketList.isDone(it) }

    LazyColumn(modifier, contentPadding = PaddingValues(Gap.l), verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        item {
            FlowHeader(eyebrow = "$done of ${all.size} ticked off", title = "bucket ", gradientSuffix = "list", joinSuffix = true,
                leading = { LogoMark(size = 46.dp, glyph = MarkGlyph.ORBIT) }) {
                GlassButton("close", onClick = onClose, icon = Icons.Rounded.Close)
            }
        }
        item {
            if (all.isNotEmpty()) Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(c.divider)) {
                Box(Modifier.fillMaxWidth((done.toFloat() / all.size).coerceIn(0.02f, 1f)).height(8.dp).clip(RoundedCornerShape(50)).background(Flow.Sky))
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                items(listOf("to do", "places", "to watch", "ticked off") + people.map { it }) { f ->
                    Pill(if (f in people) "with $f" else f, filter == f, { filter = f })
                }
            }
        }
        if (all.isEmpty()) item {
            Text("Say \"want to try Toit with Arun\" or \"want to watch Dune 3\" and it lands here.", fontSize = Ts.body, color = c.muted)
        }
        items(shown, key = { it.id }) { m -> BucketRow(viewModel, m) }
    }
}

@Composable
private fun BucketRow(viewModel: MindSpaceViewModel, m: MemoryEntity) {
    val c = LocalFlow.current
    val done = BucketList.isDone(m)
    GlassCard(Modifier.fillMaxWidth(), onClick = { viewModel.openMemory(m.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Flow.Indigo.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(coverIcon(m), null, tint = Flow.Indigo, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.size(Gap.m))
            Column(Modifier.weight(1f)) {
                Text(BucketList.name(m), fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = if (done) c.muted else c.text)
                val who = Together.people(m)
                val bits = listOfNotNull(
                    if (BucketList.isPlace(m) || "to try" in m.tagsCsv) (if (BucketList.spot(m) != null) "nearby reminder on" else "place") else "to watch",
                    who.takeIf { it.isNotEmpty() }?.let { "with " + it.joinToString(", ") },
                    if (done) "ticked off" else null
                )
                Text(bits.joinToString(" · "), fontSize = Ts.meta, color = c.muted)
            }
            IconButton(onClick = { viewModel.updateMemory(BucketList.withDone(m, !done)) }) {
                Icon(if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (done) "undo" else "tick off", tint = if (done) Flow.Sky else c.muted)
            }
        }
    }
}
