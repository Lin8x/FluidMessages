package org.fluidmessages

import android.content.Context
import android.content.SharedPreferences
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/**
 * Settings → FluidMessages Web once the phone is linked (mockups/linked-devices): every computer and server it syncs
 * to. Built for any number: the first page is a summary with counts, the few that need attention, and a row that
 * opens the full list, which has search, filters, sort, Select, and Test all and Add pinned at the bottom. Each one
 * opens to its own page with Test connection, step by step.
 */
internal object LinkedComputers {
    /** What the pages ask MainActivity to do: its pairing flows and pages. */
    interface Actions {
        fun list()
        fun detail(id: String)
        fun add()
        fun findOnWifi()
        fun scanCode()
        /** Checks the address and link code answer, then adds it. Returns what went wrong, or null. Off the main thread. */
        fun addByAddress(origin: String, token: String, pin: String): String?
        fun editFirst()
        fun differences()
        fun removed(nothingLeft: Boolean)
        fun syncNow()
    }

    private val GREEN = Color(0xFF1FA463)
    private val AMBER = Color(0xFFE0A526)
    private val RED = Color(0xFFE5484D)

    // Test all, shared by the pages while it runs: each one waiting (null), worked, or failed, and the totals.
    private val tests = mutableStateMapOf<String, Boolean?>()
    private var sweepDone by mutableIntStateOf(0)
    private var sweepTotal by mutableIntStateOf(0)
    private var sweepBad by mutableIntStateOf(0)
    private var revision by mutableIntStateOf(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listQuery by mutableStateOf("")
    private var listFilter by mutableStateOf("all")
    private var listSort by mutableStateOf("problems")

    private fun mount(root: LinearLayout, prefs: SharedPreferences, content: @Composable () -> Unit) {
        val view = ComposeView(root.context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent { AppTheme(remember { Appearance.read(prefs) }) { content() } }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    @JvmStatic fun mountHome(root: LinearLayout, prefs: SharedPreferences, differences: Int, actions: Actions) =
        mount(root, prefs) { Home(prefs, differences, actions) }

    @JvmStatic fun mountList(root: LinearLayout, prefs: SharedPreferences, actions: Actions) = mount(root, prefs) { FullList(prefs, actions) }

    @JvmStatic fun mountDetail(root: LinearLayout, prefs: SharedPreferences, id: String, actions: Actions) =
        mount(root, prefs) { Detail(prefs, id, actions) }

    @JvmStatic fun mountAdd(root: LinearLayout, prefs: SharedPreferences, actions: Actions) = mount(root, prefs) { Add(actions) }

    @JvmStatic fun title(prefs: SharedPreferences, id: String): String =
        Companions.all(prefs).firstOrNull { it.id == id }?.let { Companions.label(prefs, it) } ?: "Computer"

    private data class Row(val link: Companions.Link, val name: String, val status: Companions.Status, val state: Companions.State)

    private fun rows(prefs: SharedPreferences): List<Row> = Companions.all(prefs).map {
        val status = Companions.status(prefs, it.id)
        Row(it, Companions.label(prefs, it), status, Companions.state(status))
    }

    private fun ago(time: Long): String {
        val minutes = ((System.currentTimeMillis() - time) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 1440 -> "${minutes / 60} h ago"
            else -> "${minutes / 1440} d ago"
        }
    }

    private fun whenWords(row: Row): String = when {
        row.state == Companions.State.DOWN -> row.status.error.ifBlank { "Can’t be reached" } +
            (if (row.status.lastOk > 0) " · last synced " + ago(row.status.lastOk) else "")
        row.status.lastOk == 0L -> "Not synced yet"
        else -> "Synced " + ago(row.status.lastOk)
    }

    private fun color(state: Companions.State) = when (state) {
        Companions.State.OK -> GREEN
        Companions.State.STALE -> AMBER
        Companions.State.DOWN -> RED
    }

    /** Test all, or the ones picked: four at a time, one progress bar, problems counted as they come. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun testMany(context: Context, links: List<Companions.Link>) {
        if (links.isEmpty()) return
        sweepTotal = links.size
        sweepDone = 0
        sweepBad = 0
        links.forEach { tests[it.id] = null }
        val lanes = Dispatchers.IO.limitedParallelism(4)
        for (link in links) scope.launch {
            val ok = withContext(lanes) { runCatching { SyncJob.test(context.applicationContext, link) { _, _, _ -> } }.getOrDefault(false) }
            tests[link.id] = ok
            sweepDone++
            if (!ok) sweepBad++
            revision++
        }
    }

    @Composable
    private fun Page(content: LazyListScope.() -> Unit) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }

    @Composable
    private fun Card(content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(MaterialTheme.colorScheme.surfaceContainer), content = content)
    }

    @Composable
    private fun Dot(color: Color) { Box(Modifier.size(10.dp).background(color, CircleShape)) }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Summary(all: List<Row>) {
        val scheme = MaterialTheme.colorScheme
        val ok = all.count { it.state == Companions.State.OK } + 1
        val stale = all.count { it.state == Companions.State.STALE }
        val down = all.count { it.state == Companions.State.DOWN }
        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your messages are on ${all.size + 1} devices", color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for ((count, tint) in listOf(ok to GREEN, stale to AMBER, down to RED)) {
                        if (count > 0) Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(tint))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((count, tint, words) in listOf(Triple(ok, GREEN, "up to date"), Triple(stale, AMBER, "behind"), Triple(down, RED, "can’t be reached"))) {
                        if (count == 0) continue
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Dot(tint)
                            Text("$count $words", color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Text("Including this phone", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    @Composable
    private fun Sweep(showFailed: (() -> Unit)?) {
        if (sweepTotal == 0) return
        val scheme = MaterialTheme.colorScheme
        val finished = sweepDone >= sweepTotal
        Card {
            Column(Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (finished) "Tested $sweepTotal" else "Testing $sweepDone of $sweepTotal…", color = scheme.onSurface,
                    style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { sweepDone / sweepTotal.toFloat() }, Modifier.fillMaxWidth(), color = GREEN)
                if (finished) {
                    Text(if (sweepBad == 0) "All $sweepTotal work." else "${sweepTotal - sweepBad} work · $sweepBad can’t be reached",
                        color = if (sweepBad == 0) GREEN else RED, fontWeight = FontWeight.SemiBold)
                    if (sweepBad > 0 && showFailed != null) OutlinedButton(onClick = showFailed) { Text("Show the $sweepBad that failed") }
                } else if (sweepBad > 0) Text("$sweepBad problem${if (sweepBad == 1) "" else "s"} so far", color = scheme.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun LinkRow(row: Row, picked: Boolean?, tap: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        val tested = tests.containsKey(row.link.id)
        val result = tests[row.link.id]
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = if (picked != null) Role.Checkbox else Role.Button, onClick = tap)
            .background(if (picked == true) GREEN.copy(alpha = .12f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (picked != null) Checkbox(checked = picked, onCheckedChange = null)
            if (tested && result == null) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp) else Dot(color(row.state))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.name, Modifier.weight(1f, fill = false), color = scheme.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    if (row.link.primary) Text("Settings", Modifier.border(1.dp, scheme.outlineVariant, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
                Text(whenWords(row), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            when {
                tested && result == true -> Text("✓", color = GREEN, fontWeight = FontWeight.Bold)
                tested && result == false -> Text("✕", color = RED, fontWeight = FontWeight.Bold)
                picked == null -> Text("›", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
            }
        }
    }

    @Composable
    private fun Home(prefs: SharedPreferences, differences: Int, actions: Actions) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        val all = remember(revision) { rows(prefs) }
        val needs = all.filter { it.state != Companions.State.OK }.sortedBy { it.state != Companions.State.DOWN }
        Page {
            item { Summary(all) }
            item { Sweep { listFilter = "problems"; actions.list() } }
            item {
                Card {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { actions.list() }
                        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Computers and servers", color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                            Text("${all.size} connected · search, sort, and manage", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${all.size}", Modifier.background(scheme.surfaceContainerHighest, CircleShape).padding(horizontal = 10.dp, vertical = 2.dp),
                            color = scheme.onSurface, style = MaterialTheme.typography.labelLarge)
                        Text("›", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { actions.add() }
                        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("+  Add another computer or server", color = GREEN, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // Only what needs you, at most three, so this page stays short with any number.
            if (needs.isNotEmpty()) item {
                Column {
                    Text("Needs attention", Modifier.padding(start = 12.dp, bottom = 7.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                    Card {
                        needs.take(3).forEachIndexed { index, row ->
                            if (index > 0) HorizontalDivider(color = scheme.outlineVariant)
                            LinkRow(row, null) { actions.detail(row.link.id) }
                        }
                        if (needs.size > 3) {
                            HorizontalDivider(color = scheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { listFilter = "problems"; actions.list() }
                                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("See all ${needs.size}", color = GREEN, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            item {
                val motion = remember { Appearance.read(prefs).speed }
                var mobile by remember { mutableStateOf(!SyncPolicy.wifiOnly(prefs)) }
                Column {
                    Text("Sync schedule", Modifier.padding(start = 12.dp, bottom = 7.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                    Card {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SyncSchedule.Fields(prefs, context, motion) {
                                Text(it, Modifier.padding(horizontal = 3.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider(color = scheme.outlineVariant)
                        Toggle(SyncSchedule.MOBILE, SyncSchedule.MOBILE_DETAIL, mobile) {
                            mobile = it
                            prefs.edit().putBoolean(SyncPolicy.WIFI_ONLY, !it).apply()
                            SyncJob.reschedule(context)
                        }
                    }
                }
            }
            if (differences > 0) item {
                Button(onClick = { actions.differences() }, Modifier.fillMaxWidth()) {
                    Text("Choose what to keep ($differences ${if (differences == 1) "difference" else "differences"})")
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { testMany(context, all.map { it.link }) }) { Text("Test all ${all.size}") }
                    OutlinedButton(onClick = { actions.syncNow() }) { Text("Sync now") }
                }
            }
            item {
                Text("Each sync goes to every one, a few at a time, so if this phone or a computer breaks, the others still have your texts, " +
                    "photos, calls, and contacts. A text written on any of them goes out once. Settings come from the one marked Settings.",
                    Modifier.padding(horizontal = 4.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    @Composable
    private fun FullList(prefs: SharedPreferences, actions: Actions) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        val all = remember(revision) { rows(prefs) }
        var selecting by remember { mutableStateOf(false) }
        val picked = remember { mutableStateListOf<String>() }
        var confirmRemove by remember { mutableStateOf(false) }
        val words = listQuery.trim().lowercase()
        val rank = mapOf(Companions.State.DOWN to 0, Companions.State.STALE to 1, Companions.State.OK to 2)
        val byName = Comparator<Row> { a, b -> NaturalOrder.compare(a.name, b.name) }
        val shown = all.filter { row ->
            (words.isEmpty() || (row.name + " " + row.link.origin).lowercase().contains(words)) && when (listFilter) {
                "problems" -> row.state != Companions.State.OK
                "internet" -> row.link.origin.startsWith("https")
                "home" -> row.link.origin.startsWith("http:")
                else -> true
            }
        }.sortedWith(when (listSort) {
            "name" -> byName
            "recent" -> compareByDescending<Row> { it.status.lastOk }.then(byName)
            else -> compareBy<Row> { rank[it.state] }.then(byName)
        })
        Column(Modifier.fillMaxSize()) {
            // Search, filters, and sort stay at the top; the list scrolls under them.
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(listQuery, { listQuery = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search ${all.size} by name or address") }, shape = CircleShape)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((key, label) in listOf("all" to "All ${all.size}", "problems" to "Problems ${all.count { it.state != Companions.State.OK }}",
                            "home" to "Home network", "internet" to "https://")) {
                        FilterChip(listFilter == key, { listFilter = key }, { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${shown.size} shown", Modifier.weight(1f), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    val sorts = listOf("problems" to "Problems first", "recent" to "Last synced", "name" to "Name")
                    TextButton(onClick = { listSort = sorts[(sorts.indexOfFirst { it.first == listSort } + 1) % sorts.size].first }) {
                        Text("Sort: " + sorts.first { it.first == listSort }.second)
                    }
                    TextButton(onClick = { selecting = !selecting; picked.clear(); confirmRemove = false }) { Text(if (selecting) "Done" else "Select") }
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Sweep { listFilter = "problems" } }
                if (shown.isEmpty()) item {
                    Text(if (words.isEmpty()) "None here" else "No matches for “${listQuery.trim()}”", Modifier.padding(16.dp), color = scheme.onSurfaceVariant)
                }
                items(shown, key = { it.link.id }) { row ->
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainer)) {
                        LinkRow(row, if (selecting) row.link.id in picked else null) {
                            if (selecting) { if (row.link.id in picked) picked.remove(row.link.id) else picked.add(row.link.id) }
                            else actions.detail(row.link.id)
                        }
                    }
                }
            }
            // Pinned at the bottom however long the list: Test all and Add, or what to do with the ones picked.
            HorizontalDivider(color = scheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selecting) {
                    Text("${picked.size} selected", Modifier.weight(1f), color = scheme.onSurfaceVariant, maxLines = 1)
                    TextButton(onClick = { shown.forEach { if (it.link.id !in picked) picked.add(it.link.id) } }) { Text("All shown") }
                    Button(onClick = {
                        val chosen = all.filter { it.link.id in picked }.map { it.link }
                        selecting = false
                        picked.clear()
                        testMany(context, chosen)
                    }, enabled = picked.isNotEmpty()) { Text("Test") }
                    TextButton(onClick = {
                        if (!confirmRemove) { confirmRemove = true; return@TextButton }
                        Companions.remove(prefs, picked.toList())
                        SyncJob.reschedule(context)
                        picked.clear()
                        selecting = false
                        confirmRemove = false
                        revision++
                        if (Companions.all(prefs).isEmpty()) actions.removed(true)
                    }, enabled = picked.isNotEmpty()) { Text(if (confirmRemove) "Tap to remove ${picked.size}" else "Remove", color = RED) }
                } else {
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { testMany(context, all.map { it.link }) }) { Text("Test all") }
                    Button(onClick = { actions.add() }) { Text("+ Add") }
                }
            }
        }
    }

    private data class Step(val ok: Boolean, val text: String, val detail: String)

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Detail(prefs: SharedPreferences, id: String, actions: Actions) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        var tick by remember { mutableIntStateOf(0) }
        val row = remember(tick, revision) { rows(prefs).firstOrNull { it.link.id == id } }
        val steps = remember { mutableStateListOf<Step>() }
        var testing by remember { mutableStateOf(false) }
        var verdict by remember { mutableStateOf<Boolean?>(null) }
        var confirmRemove by remember { mutableStateOf(false) }
        if (row == null) { LaunchedEffect(Unit) { actions.list() }; return }
        Page {
            item {
                Card {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Dot(color(row.state))
                        Column {
                            Text(whenWords(row), color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                            Text(row.link.origin, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Button(onClick = {
                    steps.clear()
                    verdict = null
                    testing = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                SyncJob.test(context.applicationContext, row.link) { ok, text, detail -> scope.launch { steps.add(Step(ok, text, detail)) } }
                            }.getOrDefault(false)
                        }
                        delay(50)
                        verdict = ok
                        testing = false
                        tick++
                    }
                }, enabled = !testing) { Text("Test connection") }
            }
            if (steps.isNotEmpty() || testing) item {
                Card {
                    Column(Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (step in steps) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (step.ok) "✓" else "✕", color = if (step.ok) GREEN else RED, fontWeight = FontWeight.Bold)
                            Column {
                                Text(step.text, color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                                if (step.detail.isNotBlank()) Text(step.detail, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (testing) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("Checking…", color = scheme.onSurfaceVariant)
                        }
                        verdict?.let {
                            Text(if (it) "Everything works. ${row.name} gets your texts, photos, and calls." else "Fix the step marked ✕, then test again.",
                                color = if (it) GREEN else RED, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item {
                Card {
                    Toggle("Browser messaging", "Texts, photos, and calls sync here, and texts written here go out from this phone", row.link.messaging) {
                        Companions.setMessaging(prefs, id, it)
                        tick++
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                    Toggle("Settings come from here", if (row.link.primary) "Themes and chat settings match this one. To change it, turn this on for another one"
                        else "Themes and chat settings match this one. Only one can be on", row.link.primary, enabled = !row.link.primary) {
                        if (it) {
                            Companions.makePrimary(prefs, id)
                            revision++
                            actions.syncNow()
                            actions.detail(Companions.PRIMARY)
                        }
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (row.link.primary) OutlinedButton(onClick = { actions.editFirst() }) { Text("Edit address and link code") }
                    TextButton(onClick = {
                        if (!confirmRemove) { confirmRemove = true; return@TextButton }
                        Companions.remove(prefs, listOf(id))
                        SyncJob.reschedule(context)
                        revision++
                        actions.removed(Companions.all(prefs).isEmpty())
                    }) { Text(if (confirmRemove) "Tap again to remove ${row.name}" else "Remove ${row.name}", color = RED) }
                }
            }
        }
    }

    @Composable
    private fun Toggle(label: String, hint: String, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
        val scheme = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, role = Role.Switch) { change(!on) }
            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Text(hint, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Switch(on, null, enabled = enabled)
        }
    }

    @Composable
    private fun Add(actions: Actions) {
        val scheme = MaterialTheme.colorScheme
        // Opened from Add a computer's Enter an address, so the form is open from the start.
        var typing by remember { mutableStateOf(true) }
        var address by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var problem by remember { mutableStateOf<String?>(null) }
        var checking by remember { mutableStateOf(false) }
        val choices = listOf<Triple<String, String, () -> Unit>>(
            Triple("Find on this Wi-Fi", "You click Connect on the computer") { actions.findOnWifi() },
            Triple("Scan QR code", "It shows when you choose Connect your phone") { actions.scanCode() },
            Triple("Enter address and link code", "For a server elsewhere, like https://messages.example.net") { typing = true })
        Page {
            item {
                Text("Open FluidMessages Web on the other computer, or the server in Docker, and go to Settings → Phone and other devices → " +
                    "Connect your phone. There’s no limit; the ones you have stay connected.", Modifier.padding(horizontal = 4.dp),
                    color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Card {
                    choices.forEachIndexed { index, (title, hint, run) ->
                        if (index > 0) HorizontalDivider(color = scheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { run() }
                            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(title, color = scheme.onSurface, style = MaterialTheme.typography.titleMedium)
                                Text(hint, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            if (typing) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(address, { address = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Address") },
                        placeholder = { Text("https://messages.example.net") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    if (CompanionAddress.plain(address)) Text(CompanionAddress.PLAIN_WARNING, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(token, { token = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Link code") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(pin, { pin = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Certificate fingerprint (optional)") }, singleLine = true)
                    problem?.let { Text(it, color = RED, style = MaterialTheme.typography.bodyMedium) }
                    Button(onClick = {
                        checking = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { actions.addByAddress(address, token, pin) }
                            checking = false
                            if (result == null) { revision++; actions.list() } else problem = result
                        }
                    }, enabled = !checking && address.isNotBlank() && token.isNotBlank()) { Text(if (checking) "Checking…" else "Add") }
                }
            }
        }
    }

    /** Names with numbers in number order: "Backup PC 3" before "Backup PC 24". */
    internal object NaturalOrder : Comparator<String> {
        private val parts = Regex("\\d+|\\D+")
        override fun compare(a: String, b: String): Int {
            val left = parts.findAll(a.lowercase()).map { it.value }.toList()
            val right = parts.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(left.size, right.size)) {
                val x = left[i]
                val y = right[i]
                val result = if (x[0].isDigit() && y[0].isDigit()) x.length.compareTo(y.length).takeIf { it != 0 } ?: x.compareTo(y) else x.compareTo(y)
                if (result != 0) return result
            }
            return left.size.compareTo(right.size)
        }
    }
}
