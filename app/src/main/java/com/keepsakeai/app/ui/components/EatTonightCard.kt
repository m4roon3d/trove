package com.keepsakeai.app.ui.components

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

/** Evenings on home: "Where should we eat tonight?", with your usual people to tap. Hidden for the day on "not tonight". */
@Composable
fun EatTonightCard(viewModel: MindSpaceViewModel) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("eat_tonight", Context.MODE_PRIVATE) }
    val today = LocalDate.now().toString()
    var hidden by remember { mutableStateOf(prefs.getString("hidden", "") == today) }
    if (hidden || !EatTonight.inWindow(LocalTime.now()) || !remember { AgentInbox(ctx).enabled(AgentId.EAT) }) return
    val entities by viewModel.entities.collectAsState()
    val usual = remember(entities) {
        entities.filter { it.type == "person" && !it.hidden }.sortedByDescending { it.memoryIds.size + if (it.linked) 2 else 0 }
            .take(5).map { it.name.split(" ").first() }.distinct()
    }
    val picked = remember { mutableStateListOf<String>() }
    val c = LocalFlow.current
    GlassCard(Modifier.fillMaxWidth()) {
        Text("🍽️ Where should we eat tonight?", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
        Text("Three picks from your taste, what's open now and the weather.", fontSize = Ts.meta, color = c.muted)
        if (usual.isNotEmpty()) {
            Spacer(Modifier.height(Gap.s))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                usual.forEach { n -> Pill(n, n in picked, { if (n in picked) picked.remove(n) else picked.add(n) }) }
            }
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            GlassButton("not tonight", onClick = { prefs.edit().putString("hidden", today).apply(); hidden = true })
            GradientButton("pick 3 places", onClick = { viewModel.eatTonight(picked.toList()) }, modifier = Modifier.weight(1f))
        }
    }
}
