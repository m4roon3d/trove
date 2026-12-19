package com.keepsakeai.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.material3.Text
import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.people.PickPhoneContact
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** On a person's page when they aren't linked yet: which contact they are, or "not in contacts". Asked once. */
@Composable
fun ContactLinkCard(viewModel: MindSpaceViewModel, e: Entity) {
    if (e.type != "person" || e.contact != null) return
    val c = LocalFlow.current
    val options = remember(e.key, e.contact) { viewModel.contactOptions(e.key) }
    val pick = rememberLauncherForActivityResult(PickPhoneContact()) { uri -> uri?.let { viewModel.addPickedContact(it, linkTo = e.key) } }
    GlassCard(Modifier.fillMaxWidth()) {
        Text("Is ${e.name.split(" ").first()} in your contacts?", fontSize = Ts.title, color = c.text)
        Spacer(Modifier.height(Gap.s))
        if (options.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                items(options, key = { it.key }) { o -> Pill(o.name, false, { viewModel.linkContact(e.key, o) }) }
            }
            Spacer(Modifier.height(Gap.s))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            GlassButton("choose contact", onClick = { pick.launch(Unit) }, icon = Icons.Rounded.Contacts)
            GlassButton("not in contacts", onClick = { viewModel.notInContacts(e.key) }, tint = c.muted)
        }
    }
}

/** A person's contact photo when linked (and contacts are allowed), else their initial. */
@Composable
fun PersonAvatar(e: Entity, size: androidx.compose.ui.unit.Dp, fallback: androidx.compose.ui.graphics.Brush, fontSize: androidx.compose.ui.unit.TextUnit = Ts.title) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val photo = remember(e.contact) {
        if (e.linked) com.keepsakeai.app.people.ContactsBook.byKey(ctx, e.contact)?.photo else null
    }
    val shape = androidx.compose.foundation.shape.CircleShape
    if (photo != null) {
        coil.compose.AsyncImage(
            model = photo, contentDescription = e.name,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape)
        )
    } else {
        androidx.compose.foundation.layout.Box(
            Modifier.size(size).clip(shape).background(fallback),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) { Text(e.name.take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White, fontSize = fontSize, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold) }
    }
}

/** Call and WhatsApp for someone with a number. Both open the phone's own apps. */
@Composable
fun ReachRow(phone: String?, modifier: Modifier = Modifier) {
    if (phone.isNullOrBlank()) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
        GlassButton("call", onClick = { com.keepsakeai.app.people.Reach.dial(ctx, phone) }, icon = Icons.Rounded.Call)
        if (com.keepsakeai.app.people.ContactMatch.whatsAppNumber(phone) != null)
            GlassButton("whatsapp", onClick = { com.keepsakeai.app.people.Reach.whatsApp(ctx, phone) }, icon = Icons.Rounded.Chat)
    }
}
