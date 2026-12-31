package org.fluidmessages

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/**
 * Haptics, in Themes and appearance → Motion and sound. The sounds themselves moved to Settings → Sounds and
 * notifications; [openSounds] goes there. Theme changes never touch either.
 */
@Composable
internal fun FeedbackOptions(prefs: SharedPreferences, motion: Int, openSounds: (() -> Unit)? = null) {
    val view = LocalView.current
    var haptics by remember { mutableStateOf(MessageFeedback.haptics(prefs)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeDropdown("Send haptics", haptics, listOf(Choice("off", "Off"), Choice("soft", "Soft tick"),
            Choice("tap", "Tap"), Choice("confirm", "Confirmation"), Choice("long", "Long press")), motion) {
            haptics = it
            prefs.edit().putString("sendHaptics", it).apply()
        }
        TextButton(onClick = { MessageFeedback.vibrate(view, prefs) }) { Text("Test haptics") }
        if (openSounds != null) {
            PreferenceText("Message sounds", "Send and receive sounds, their volume, and notifications are in Settings → Sounds and notifications.",
                Modifier.padding(vertical = 4.dp))
            TextButton(onClick = openSounds) { Text("Open Sounds and notifications") }
        }
    }
}

@Composable
internal fun ToneDropdown(prefs: SharedPreferences, receive: Boolean, motion: Int) {
    ToneChooser(prefs, receive, motion, if (receive) "Receive chime" else "Outgoing sound", MessageFeedback.selection(prefs, receive)) {
        prefs.edit().putString(MessageFeedback.toneKey(receive), it).apply()
    }
}

/**
 * One sound choice: Silent, the device default, Fluid's own, or any tone on the device (Android's tone picker, which
 * also lets you add your own audio file). With [usualLabel], "" means "use the usual sound" (a chat's own sounds,
 * ChatSounds). Picking one plays it. Used by Settings → Sounds and notifications and by chat details → Sounds.
 */
@Composable
internal fun ToneChooser(prefs: SharedPreferences, receive: Boolean, motion: Int, label: String, initial: String,
                         usualLabel: String? = null, save: (String) -> Unit) {
    val context = LocalContext.current
    var tone by remember(receive, initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf(false) }
    fun pick(choice: String) {
        tone = choice
        error = false
        save(choice)
        // A preview of the new choice, at the in-app volume.
        if (choice.isEmpty()) MessageFeedback.play(context, prefs, receive) else MessageFeedback.play(context, prefs, choice, receive)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pick(MessageFeedback.fromPicker(result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)))
        }
    }
    val choices = buildList {
        if (usualLabel != null) add(Choice("", usualLabel))
        add(Choice(MessageFeedback.SILENT, "Silent"))
        add(Choice(MessageFeedback.DEFAULT, "Device default"))
        add(Choice(MessageFeedback.FLUID, if (receive) "Soft chime" else "Soft swoosh"))
        add(Choice(MessageFeedback.CLASSIC, if (receive) "Classic chime" else "Classic swish"))
        add(Choice("picker", "Choose a device tone or file"))
    }
    // A tone from the device, or a FluidMessages Web sound (pop, ding…) chosen on a computer, which plays the usual sound here.
    val fallback = if (tone.startsWith("tone:")) "Selected device tone" else "FluidMessages Web's $tone · the usual sound here"
    ThemeDropdown(label, tone, choices, motion, fallback = fallback) {
        if (it == "picker") {
            val current = tone.ifEmpty { MessageFeedback.selection(prefs, receive) }
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, label)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, MessageFeedback.toneUri(context, current, receive))
            try { picker.launch(intent) } catch (_: ActivityNotFoundException) { error = true }
        } else pick(it)
    }
    if (error) Text("A device tone picker is unavailable.", color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall)
}
