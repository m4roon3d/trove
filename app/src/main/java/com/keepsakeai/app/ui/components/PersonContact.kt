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
import androidx.compose.material.icons.rounded.Contacts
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
