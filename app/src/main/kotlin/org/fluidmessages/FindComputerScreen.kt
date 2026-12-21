package org.fluidmessages

import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.IntConsumer

/** Saves a connection the computer approved: its address, the pairing token, and the fingerprint. Null once saved. */
fun interface LanSaver { fun save(origin: String, token: String, fingerprint: String): String? }

/**
 * Add a computer (Settings → FluidMessages Web; mockups/pairing): computers with FluidMessages Web on this Wi-Fi, found
 * as they appear (LanPairing). This phone asks each one to connect as soon as it's found, so it shows up in the
 * computer's Connect a phone screen too, with the same six digits shown here. Clicking Connect there finishes it here.
 * Typing the computer's pairing code asks only that one. Below: scan its QR code, or enter an address.
 */
object FindComputerScreen {
    private sealed interface Status {
        data object Asking : Status
        data class Waiting(val code: String) : Status
        data class Problem(val line: String) : Status
        data object Saving : Status
        data object NotHere : Status
    }

    @JvmStatic
    fun mount(root: LinearLayout, prefs: SharedPreferences, recolor: IntConsumer, back: Runnable, scanInstead: Runnable,
              typeInstead: Runnable, saver: LanSaver, paired: Runnable) {
        val view = ComposeView(root.context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            val appearance = remember { Appearance.read(prefs) }
            SideEffect { recolor.accept(appearance.canvas) }
            AppTheme(appearance) { Page(prefs, back, scanInstead, typeInstead, saver, paired) }
        }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    @Composable
    private fun Page(prefs: SharedPreferences, back: Runnable, scanInstead: Runnable, typeInstead: Runnable, saver: LanSaver, paired: Runnable) {
        val scheme = MaterialTheme.colorScheme
        val context = LocalContext.current
        var computers by remember { mutableStateOf<List<LanPairing.Computer>>(emptyList()) }
        val statuses = remember { mutableStateMapOf<String, Status>() }
        var slow by remember { mutableStateOf(false) }
        val phone = remember { LanPairing.phoneName(Build.MANUFACTURER, Build.MODEL) }
        val gone = remember { AtomicBoolean(false) }
        val work = remember { Executors.newCachedThreadPool() }
        val main = remember { Handler(Looper.getMainLooper()) }
        val asked = remember { HashSet<String>() }
        var done by remember { mutableStateOf(false) }
        // Type a pairing code: open, what's typed, and the code being asked with (null: ask every computer).
        var typing by remember { mutableStateOf(false) }
        var typed by remember { mutableStateOf("") }
        var pairCode by remember { mutableStateOf<String?>(null) }

        // Asks one computer, then checks every two seconds until it says Connect or Not this one. A request the
        // computer forgot (restarted, or three quiet minutes) is asked again.
        fun ask(computer: LanPairing.Computer) {
            if (!asked.add(computer.key)) return
            statuses[computer.key] = Status.Asking
            val code = pairCode
            work.execute {
                var rounds = 0
                while (!gone.get() && rounds++ < 6) {
                    val secret = LanPairing.secret()
                    val reply = LanPairing.ask(computer, phone, secret, code)
                    if (reply.notHere) {
                        main.post { if (!gone.get()) statuses[computer.key] = Status.NotHere }
                        break
                    }
                    if (reply.id == null || reply.origin == null) {
                        main.post { if (!gone.get()) statuses[computer.key] = Status.Problem(reply.problem.orEmpty()) }
                        break
                    }
                    val code = LanPairing.code(computer.fingerprint, secret)
                    main.post { if (!gone.get()) statuses[computer.key] = Status.Waiting(code) }
                    var misses = 0
                    while (!gone.get()) {
                        try { Thread.sleep(2000) } catch (error: InterruptedException) { return@execute }
                        val answer = LanPairing.check(reply.origin, computer.fingerprint, reply.id, secret)
                        if (answer == null) {
                            if (++misses >= 8) {
                                main.post { if (!gone.get()) statuses[computer.key] = Status.Problem("Lost touch with ${computer.name}. Check that this phone is on the same Wi-Fi.") }
                                return@execute
                            }
                            continue
                        }
                        misses = 0
                        when (answer.state) {
                            "waiting" -> continue
                            "approved" -> {
                                val token = answer.token ?: break
                                main.post {
                                    if (gone.get()) return@post
                                    statuses[computer.key] = Status.Saving
                                    val problem = saver.save(reply.origin, token, computer.fingerprint)
                                    if (problem != null) statuses[computer.key] = Status.Problem(problem)
                                    else {
                                        // Its other addresses on the Wi-Fi stay as ways to reach it (CompanionReach).
                                        Companions.setAlternates(prefs, reply.origin, computer.origins)
                                        done = true
                                        paired.run()
                                    }
                                }
                                return@execute
                            }
                            "declined" -> {
                                main.post { if (!gone.get()) statuses[computer.key] = Status.Problem("${computer.name} said Not this one.") }
                                return@execute
                            }
                            else -> break
                        }
                    }
                }
            }
        }

        DisposableEffect(Unit) {
            val finder = LanPairing.Finder(context) { list ->
                computers = list
                list.forEach { ask(it) }
            }
            finder.start()
            main.postDelayed({ if (!gone.get()) slow = true }, 12_000)
            onDispose {
                gone.set(true)
                finder.stop()
                work.shutdownNow()
            }
        }

        Column(Modifier.fillMaxSize().padding(top = 6.dp)) {
            Row(Modifier.fillMaxWidth()) { TextButton(onClick = back::run) { Text("Back") } }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Add a computer", fontSize = 32.sp, lineHeight = 36.sp, color = scheme.onSurface, fontWeight = FontWeight.Bold)
                        Text("Open FluidMessages Web on the computer. If it’s on this Wi-Fi, it shows up here: then click Connect next to $phone on the computer.",
                            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (computers.isEmpty()) item {
                    Row(Modifier.fillMaxWidth().background(scheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Text("Looking on this Wi-Fi…", color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (computers.isEmpty() && slow) item {
                    Text("Nothing yet? Away from the computer, scan its QR code: with Reach this computer from anywhere on, that works from any network. " +
                        "In the FluidMessages Web desktop app, turn on Let my phone connect. A server you run yourself needs FLUID_BIND=0.0.0.0. " +
                        "Some Wi-Fi networks, like at work or school, keep devices apart: scan the QR code instead.",
                        color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(14.dp)).padding(14.dp))
                }
                if (typing) item {
                    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(18.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Type the pairing code", color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                        Text("It’s on the computer, under Connect a phone. It works on the same Wi-Fi.", color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(typed, { typed = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == ' ' }.take(11) },
                            Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("XXXX-XXXX") },
                            textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace))
                        val all = computers.isNotEmpty() && computers.all { statuses[it.key] == Status.NotHere }
                        if (pairCode != null && all) Text("No computer on this Wi-Fi has that code. Check it, or scan the QR code instead.",
                            color = scheme.error, style = MaterialTheme.typography.bodyMedium)
                        if (pairCode != null && computers.isEmpty()) Text("Looking for computers on this Wi-Fi…", color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        AppButton(onClick = {
                            pairCode = typed
                            asked.clear()
                            statuses.clear()
                            computers.forEach { ask(it) }
                        }, enabled = typed.count { it.isLetterOrDigit() } == 8, modifier = Modifier.heightIn(min = 48.dp)) { Text("Connect") }
                    }
                }
                items(computers.filter { statuses[it.key] != Status.NotHere }, key = { it.key }) { computer ->
                    ComputerCard(computer, statuses[computer.key], done) { asked.remove(computer.key); ask(computer) }
                }
            }
            AppButton(onClick = scanInstead::run, modifier = Modifier.fillMaxWidth().heightIn(min = 49.dp)) { Text("Scan the QR code") }
            Spacer(Modifier.height(8.dp))
            if (!typing) {
                OutlinedButton(onClick = { typing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 49.dp)) { Text("Type a pairing code") }
                Spacer(Modifier.height(8.dp))
            }
            TextButton(onClick = typeInstead::run, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Enter an address") }
        }
    }

    @Composable
    private fun ComputerCard(computer: LanPairing.Computer, status: Status?, done: Boolean, retry: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(computer.name, color = scheme.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            when (status) {
                is Status.Waiting -> {
                    Text(if (done) "Connected" else "Click Connect on this computer if it shows:", color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(status.code, fontSize = 34.sp, lineHeight = 38.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        color = scheme.onSurface, modifier = Modifier.semantics { contentDescription = "Code " + status.code.replace(" ", "") })
                    Text("If the numbers are different, don’t connect.", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                is Status.Problem -> {
                    Text(status.line, color = scheme.error, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = retry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
                }
                Status.Saving -> Text("Connecting…", color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                else -> Text("Asking to connect…", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
