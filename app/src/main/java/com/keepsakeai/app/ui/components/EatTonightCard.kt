package com.keepsakeai.app.ui.components

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.keepsakeai.app.agent.AgentId
import com.keepsakeai.app.agent.AgentInbox
import com.keepsakeai.app.agent.EatTonight
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import java.time.LocalDate
import java.time.LocalTime

/**
 * Evenings on home: "Where should we eat tonight?", with the people you usually go out with to tap. Hidden for the
 * day on "not tonight". Holding a name takes it off the card, or marks it as you.
 */
@Composable
fun EatTonightCard(viewModel: MindSpaceViewModel) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("eat_tonight", Context.MODE_PRIVATE) }
    val today = LocalDate.now().toString()
    var hidden by remember { mutableStateOf(prefs.getString("hidden", "") == today) }
    if (hidden || !EatTonight.inWindow(LocalTime.now()) || !remember { AgentInbox(ctx).enabled(AgentId.EAT) }) return
    val entities by viewModel.entities.collectAsState()
    LaunchedEffect(entities) { viewModel.refreshEatCompany() }
    val usual by viewModel.eatCompany.collectAsState()
    val picked = remember { mutableStateListOf<String>() }
    var removing by remember { mutableStateOf<String?>(null) }
    val c = LocalFlow.current
    GlassCard(Modifier.fillMaxWidth()) {
        Text("🍽️ Where should we eat tonight?", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
        Text("Three picks from your taste, what's open now and the weather.", fontSize = Ts.meta, color = c.muted)
        if (usual.isNotEmpty()) {
            Spacer(Modifier.height(Gap.s))
            Text("Who's coming? Tap anyone joining you, or hold a name to remove it.", fontSize = Ts.meta, color = c.muted)
            Spacer(Modifier.height(Gap.xs))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                usual.forEach { n ->
                    Pill(n, n in picked, { if (n in picked) picked.remove(n) else picked.add(n) }, onLongClick = { removing = n })
                }
            }
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            GlassButton("not tonight", onClick = { prefs.edit().putString("hidden", today).apply(); hidden = true })
            GradientButton("pick 3 places", onClick = { viewModel.eatTonight(picked.filter { it in usual }) }, modifier = Modifier.weight(1f))
        }
    }
    removing?.let { n ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Take $n off this card?") },
            text = { Text("$n won't be offered for dinner again. If it's your own name, choose \"That's me\".") },
            confirmButton = {
                TextButton(onClick = { picked.remove(n); viewModel.skipEatCompany(n, isMe = false); removing = null }) { Text("Remove") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { picked.remove(n); viewModel.skipEatCompany(n, isMe = true); removing = null }) { Text("That's me") }
                    TextButton(onClick = { removing = null }) { Text("Keep") }
                }
            },
        )
    }
}
