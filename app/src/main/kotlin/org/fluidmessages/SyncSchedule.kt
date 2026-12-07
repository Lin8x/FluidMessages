package org.fluidmessages

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * The Sync schedule, in Settings → FluidMessages Web and Settings → Battery and sync: how often this phone syncs while
 * FluidMessages is closed (SyncPolicy.closedSeconds) and while it's open (SyncPolicy.FOREGROUND), each a dropdown
 * with Custom for any number of seconds, minutes, or hours. Under 15 minutes runs in ProtocolService (WebWait);
 * 15 minutes or more is the background job (SyncJob); Off stops both.
 */
internal object SyncSchedule {
    const val CLOSED = "While FluidMessages is closed"
    const val OPEN = "While FluidMessages is open"
    const val MOBILE = "Sync on mobile data"
    const val MOBILE_DETAIL = "Off: syncs wait for Wi-Fi. Sending works anywhere."

    /** "Instantly", "Every 5 minutes", "Every 90 seconds": for any number of seconds. */
    fun every(seconds: Int): String {
        if (seconds == SyncPolicy.INSTANTLY) return "Instantly"
        for ((size, unit) in listOf(3600 to "hour", 60 to "minute", 1 to "second")) {
            if (seconds % size == 0) {
                val count = seconds / size
                return "Every " + if (count == 1) unit else "$count ${unit}s"
            }
        }
        return "Every $seconds seconds"
    }

    fun closedLabel(seconds: Int) = when (seconds) {
        SyncPolicy.OFF -> "Only while FluidMessages is open"
        SyncPolicy.INSTANTLY -> "Instantly (default)"
        else -> every(seconds)
    }

    fun openLabel(seconds: Int) = when (seconds) {
        0 -> "Only when I send something"
        20 -> "Every 20 seconds (default)"
        else -> every(seconds)
    }

    fun closedDetail(seconds: Int) = when {
        seconds == SyncPolicy.INSTANTLY -> "Keeps a quiet connection open, so texts written on the web go out in seconds. " +
            "It shows as the Staying connected notification."
        seconds == SyncPolicy.OFF -> "Nothing syncs until you open FluidMessages. Texts written on the web wait."
        seconds < SyncPolicy.LOOP_UNDER -> "Under 15 minutes, FluidMessages keeps running with the Staying connected " +
            "notification. More often uses more battery."
        else -> "Android may run it a little late to save battery."
    }

    /** The Settings row's summary. */
    fun summary(closed: Int) = when (closed) {
        SyncPolicy.OFF -> "Checks only while FluidMessages is open"
        SyncPolicy.INSTANTLY -> "Syncs instantly when closed"
        else -> "Checks " + every(closed).lowercase() + " when closed"
    }

    /** [seconds] from the Custom fields, kept within 1 second ([least]) to a day. */
    fun custom(count: String, unit: Int, least: Int = 1) =
        ((count.trim().toIntOrNull() ?: 1).coerceAtLeast(1).toLong() * unit).coerceIn(least.toLong(), 86_400L).toInt()

    fun unitOf(seconds: Int) = when {
        seconds > 0 && seconds % 3600 == 0 -> 3600
        seconds > 0 && seconds % 60 == 0 -> 60
        else -> 1
    }

    /** The schedule changed: the background job, ProtocolService, and the waiting connections follow it. */
    fun apply(context: Context) {
        SyncJob.reschedule(context)
        DirectProtocols.restart(context)
        WebWait.ensure(context)
    }

    /** Both dropdowns, for a card's padded column. */
    @Composable
    fun Fields(prefs: SharedPreferences, context: Context, motion: Int, detail: @Composable (String) -> Unit) {
        var closed by remember { mutableStateOf(SyncPolicy.closedSeconds(prefs)) }
        var open by remember { mutableStateOf(SyncPolicy.foregroundSeconds(prefs)) }
        // Typing a custom number changes it on each digit: the job and connections follow once typing settles.
        var changes by remember { mutableStateOf(0) }
        LaunchedEffect(changes) {
            if (changes == 0) return@LaunchedEffect
            kotlinx.coroutines.delay(700)
            apply(context)
        }
        Interval(CLOSED, closed, SyncPolicy.CLOSED_CHOICES.toList(), ::closedLabel, motion, least = 5) {
            closed = it
            SyncPolicy.setClosed(prefs, it)
            changes++
        }
        detail(closedDetail(closed))
        Spacer(Modifier.height(6.dp))
        Interval(OPEN, open, SyncPolicy.FOREGROUND_CHOICES.toList(), ::openLabel, motion, least = 1) {
            open = it
            prefs.edit().putInt(SyncPolicy.FOREGROUND, it).apply()
            WebWait.visible(context, true)
        }
        detail(if (open == SyncPolicy.INSTANTLY) "Keeps a quiet connection open while you’re looking at your chats."
        else "Gets new messages from FluidMessages Web while you’re looking at your chats.")
    }

    /** A dropdown of [presets] plus Custom, which shows a number and a unit below it. */
    @Composable
    private fun Interval(label: String, seconds: Int, presets: List<Int>, words: (Int) -> String, motion: Int, least: Int,
                         changed: (Int) -> Unit) {
        var customOpen by remember { mutableStateOf(seconds !in presets) }
        var unit by remember { mutableStateOf(unitOf(seconds)) }
        var count by remember { mutableStateOf(if (seconds > 0) (seconds / unitOf(seconds)).toString() else "10") }
        val selected = if (customOpen) "custom" else seconds.toString()
        val options = presets.map { Choice(it.toString(), words(it)) } +
            Choice("custom", if (customOpen) "Custom · " + every(seconds).replaceFirstChar { it.lowercase() } else "Custom…")
        ThemeDropdown(label, selected, options, motion) { key ->
            if (key == "custom") {
                customOpen = true
                changed(custom(count, unit, least))
            } else {
                customOpen = false
                changed(key.toInt())
            }
        }
        if (customOpen) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Every", color = MaterialTheme.colorScheme.onSurface)
                OutlinedTextField(count, { typed ->
                    count = typed.filter(Char::isDigit).take(5)
                    if (count.isNotEmpty()) changed(custom(count, unit, least))
                }, Modifier.width(96.dp), singleLine = true, label = { Text("How many") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Box(Modifier.weight(1f)) {
                    ThemeDropdown("Unit", unit.toString(),
                        listOf(Choice("1", "seconds"), Choice("60", "minutes"), Choice("3600", "hours")), motion) {
                        unit = it.toInt()
                        changed(custom(count, unit, least))
                    }
                }
            }
        }
    }
}
