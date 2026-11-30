package org.fluidmessages

import android.content.SharedPreferences
import android.widget.LinearLayout
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp

/**
 * Chat details → Sounds: this chat's own send and new-message sounds (ChatSounds), laid out like Settings → Sounds and
 * notifications: the same choices, a device tone or your own file, and buttons to hear each one.
 */
internal object ChatSoundsPage {
    @JvmStatic
    fun mount(root: LinearLayout, prefs: SharedPreferences, address: String, openSounds: Runnable) {
        val view = ComposeView(root.context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            val appearance = remember { Appearance.read(prefs) }
            AppTheme(appearance) { Page(prefs, address, appearance.speed, openSounds) }
        }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    }
}

@Composable
private fun Page(prefs: SharedPreferences, address: String, motion: Int, openSounds: Runnable) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    // Bumped by "Use the usual sounds", so both choices show it again.
    var reset by remember { mutableIntStateOf(0) }
    val own = remember(reset) { ChatSounds.read(prefs, address) }
    fun save(receive: Boolean, value: String) {
        val now = ChatSounds.read(prefs, address)
        val choice = value.ifEmpty { null }
        ChatSounds.write(prefs, address, if (receive) ChatSounds.Choice(now.send, choice) else ChatSounds.Choice(choice, now.receive))
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            PreferencesCard("Sound effects") {
                key(reset) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToneChooser(prefs, false, motion, "Outgoing sound", own.send ?: "", "The usual sound") { save(false, it) }
                        ToneChooser(prefs, true, motion, "Receive chime", own.receive ?: "", "The usual sound") { save(true, it) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { MessageFeedback.play(context, prefs, ChatSounds.send(prefs, address), false) },
                                modifier = Modifier.weight(1f)) { Text("Hear send") }
                            TextButton(onClick = { MessageFeedback.play(context, prefs, ChatSounds.receive(prefs, address), true) },
                                modifier = Modifier.weight(1f)) { Text("Hear receive") }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(start = 15.dp), color = scheme.outlineVariant)
                TextButton(onClick = {
                    ChatSounds.write(prefs, address, ChatSounds.Choice(null, null))
                    reset++
                }, modifier = Modifier.padding(horizontal = 6.dp)) { Text("Use the usual sounds") }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("The usual sounds, the volume, and notifications are in Settings → Sounds and notifications. This chat's sounds sync with FluidMessages Web.",
                    color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = openSounds::run) { Text("Open Sounds and notifications") }
            }
        }
    }
}
