package com.keepsakeai.app.ui.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** Something shared into trove from another app, waiting for an optional note before it's saved. */
data class PendingShare(
    val text: String?,
    val uris: List<Uri>,
    val link: String?,
    /** A hotel, homestay, flat or any place: offer to pull in its photos and videos. */
    val place: Boolean,
)

/**
 * The popup that opens when you share into trove: a preview, a note on why you're keeping it, quick context chips,
 * and for links "add photos & videos". Saving without a note works exactly as before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareNoteDialog(share: PendingShare, onSave: (note: String, wantMedia: Boolean) -> Unit, onCancel: () -> Unit) {
    val c = LocalFlow.current
    var note by remember(share) { mutableStateOf("") }
    var media by remember(share) { mutableStateOf(share.place) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(share) { runCatching { kotlinx.coroutines.delay(250); focus.requestFocus() } }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(c.base, c.baseBottom)))
                    .border(1.dp, c.glassBorder, RoundedCornerShape(28.dp))
                    .padding(Gap.l),
                verticalArrangement = Arrangement.spacedBy(Gap.m)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(size = 30.dp, halo = false)
                    Spacer(Modifier.width(Gap.s))
                    Text("save to trove", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                }

                // What's being saved.
                if (share.uris.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        items(share.uris.take(10)) { u ->
                            AsyncImage(
                                model = u, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).background(c.glass)
                            )
                        }
                    }
                } else share.text?.let { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.glass).padding(Gap.m),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (share.link != null) {
                            Icon(Icons.Rounded.Link, null, tint = Flow.Indigo, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(Gap.s))
                        }
                        Column(Modifier.weight(1f)) {
                            share.link?.let { l ->
                                Text(host(l), fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            val rest = (if (share.link != null) t.replace(share.link, "") else t).trim()
                            if (rest.isNotBlank()) Text(rest, fontSize = Ts.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                GlassField(
                    value = note, onValueChange = { note = it },
                    placeholder = if (share.place) "Add a note: shortlist for our trip, check if pets are allowed…" else "Add a note: why you're keeping this, what to do with it…",
                    singleLine = false, minLines = 2, fieldModifier = Modifier.focusRequester(focus)
                )

                // Quick context, added to the note.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalArrangement = Arrangement.spacedBy(Gap.s)) {
                    val chips = if (share.place) listOf("for a trip", "to try", "house hunting", "for a getaway", "compare later")
                    else listOf("to try", "to buy", "read later", "for work", "for a trip")
                    chips.forEach { chip ->
                        val on = note.contains(chip, ignoreCase = true)
                        Box(
                            Modifier.clip(CircleShape).background(if (on) c.chipSelected else c.glass)
                                .border(1.dp, if (on) c.chipSelected else c.glassBorder, CircleShape)
                                .clickable {
                                    note = if (on) note.replace(chip, "", ignoreCase = true).replace(Regex("""\s*·\s*$|^\s*·\s*"""), "").trim()
                                    else listOf(note.trim(), chip).filter { it.isNotBlank() }.joinToString(" · ")
                                }
                                .padding(horizontal = Gap.m, vertical = Gap.xs)
                        ) { Text(chip, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = if (on) c.onChipSelected else c.text) }
                    }
                }

                if (share.link != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("add photos & videos", fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
                            Text("from the page, plus video tours if it has none", fontSize = Ts.meta, color = c.muted)
                        }
                        Switch(checked = media, onCheckedChange = { media = it })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically) {
                    GlassButton("cancel", onClick = onCancel)
                    GradientButton(if (note.isBlank()) "save" else "save with note", onClick = { onSave(note.trim(), media) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun host(url: String): String =
    runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull() ?: url.take(40)
