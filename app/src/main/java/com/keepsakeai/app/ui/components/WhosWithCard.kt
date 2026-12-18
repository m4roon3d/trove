package com.keepsakeai.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** "Who were you with at Jollygunj?" after an outing: tap your usual people, add a name, or say just me. */
@Composable
fun WhosWithCard(viewModel: MindSpaceViewModel, memoriesCount: Int) {
    LaunchedEffect(memoriesCount) { viewModel.refreshWhosWith() }
    val ask by viewModel.whosWith.collectAsState()
    val a = ask ?: return
    val c = LocalFlow.current
    val picked = remember(a.key) { mutableStateListOf<String>() }
    val extra = remember(a.key) { mutableStateListOf<String>() }
    var typing by remember(a.key) { mutableStateOf("") }
    GlassCard(Modifier.fillMaxWidth()) {
        Text("Who were you with at ${a.outing.venue}?", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
        Text("${a.outing.photos.size} photos. Helps your journal and splitting the bill.", fontSize = Ts.meta, color = c.muted)
        Spacer(Modifier.height(Gap.s))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            (a.suggestions + extra).distinct().forEach { n ->
                Pill(n, n in picked, { if (n in picked) picked.remove(n) else picked.add(n) })
            }
        }
        Spacer(Modifier.height(Gap.s))
        OutlinedTextField(
            value = typing, onValueChange = { typing = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Add a name", fontSize = Ts.meta) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                val n = typing.trim(); if (n.isNotBlank()) { extra.add(n); picked.add(n) }; typing = ""
            }),
        )
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            GlassButton("just me", onClick = { viewModel.answerWhosWith(a, emptyList()) })
            GlassButton("skip", onClick = { viewModel.skipWhosWith(a) })
            if (picked.isNotEmpty() || typing.isNotBlank()) GradientButton(
                "save", onClick = { viewModel.answerWhosWith(a, (picked + typing.trim()).filter { it.isNotBlank() }.distinct()) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
