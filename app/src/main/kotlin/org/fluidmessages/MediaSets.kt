package org.fluidmessages

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The open chat, for Info and Message details: who it's with and the way it sends by default. */
internal data class ChatInfo(val name: String, val active: MessageProtocol)

internal val LocalChatInfo = staticCompositionLocalOf<ChatInfo?> { null }

/** A photo or video that can join a set: downloaded, not a sticker, and not a failed send (which keeps its own Retry). */
internal fun ChatLine.setMedia(): Attachment? {
    val media = media ?: return null
    if (event || media.uri == null || media.isSticker() || status.startsWith("Couldn’t")) return null
    return media.takeIf { it.kind == AttachmentKind.PHOTO || it.kind == AttachmentKind.VIDEO }
}

/** Sent or received in the same minute: by the stored time when there is one, else by the shown day and time. */
internal fun ChatLine.sameMinute(other: ChatLine): Boolean =
    if (at > 0 && other.at > 0) at / 60_000 == other.at / 60_000 else time.isNotEmpty() && day == other.day && time == other.time

/** The words a photo or video carries, if any (not just its "Photo" label). */
internal fun ChatLine.mediaWords(): String = text.takeUnless { it.isBlank() || it == media?.caption }.orEmpty()

/**
 * Photos and videos from the same person, the same way, in the same minute show together as one set.
 * Returns each set's first index mapped to all of its indexes; only runs of two or more. Only the first may have words.
 */
internal fun mediaSets(lines: List<ChatLine>, joins: (ChatLine) -> Boolean = { it.setMedia() != null }): Map<Int, List<Int>> {
    val sets = LinkedHashMap<Int, List<Int>>()
    var start = 0
    while (start < lines.size) {
        val first = lines[start]
        if (!joins(first)) { start++; continue }
        var end = start + 1
        while (end < lines.size) {
            val next = lines[end]
            if (!joins(next) || next.senderKey() != first.senderKey() || next.outgoing != first.outgoing ||
                next.format != first.format || !next.sameMinute(first) || next.mediaWords().isNotEmpty()) break
            end++
        }
        if (end - start >= 2) sets[start] = (start until end).toList()
        start = end
    }
    return sets
}

/** How a message went, in words: "Picture message (MMS)", "Matrix", and so on. */
internal fun sentWith(line: ChatLine, chat: ChatInfo?): String {
    val way = line.format ?: chat?.active ?: return ""
    return when (way) {
        MessageProtocol.SMS -> if (line.media != null) "Picture message (MMS)" else "Text message (SMS)"
        MessageProtocol.MMS -> if (line.media != null) "Picture message (MMS)" else "Group or long text (MMS)"
        MessageProtocol.RCS -> "RCS (preview)"
        else -> way.label
    }
}

/** A message's status in words: what the app shows by it, or Sent and Received when nothing is pending. */
internal fun statusWords(line: ChatLine): String = line.status.ifEmpty { if (line.outgoing) "Sent" else "Received" }

/** Several messages sent as one set: "Sending 3 of 6…" while any is on its way, else the first one's status. */
internal fun setStatus(lines: List<ChatLine>): String {
    val waiting = lines.count { it.status.startsWith("Sending") || it.status.startsWith("Queued") }
    if (waiting > 0) return "Sending ${lines.size - waiting + 1} of ${lines.size}…"
    val words = lines.map(::statusWords).distinct()
    return if (words.size == 1) words[0] else words.joinToString(" · ")
}

/** The rows of Message details (and the message half of a photo's Info). */
internal fun messageInfoRows(context: Context, line: ChatLine, chat: ChatInfo?, brief: Boolean = false): List<Pair<String, String>> {
    val way = sentWith(line, chat)
    val protocol = line.format ?: chat?.active
    val carrier = protocol == MessageProtocol.SMS || protocol == MessageProtocol.MMS || protocol == MessageProtocol.RCS
    val whenText = if (line.at > 0) {
        val date = java.util.Date(line.at)
        java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(date) + " · " +
            java.text.DateFormat.getTimeInstance(if (brief) java.text.DateFormat.SHORT else java.text.DateFormat.MEDIUM).format(date)
    } else listOf(line.day.ifEmpty { "Today" }, line.time).filter(String::isNotEmpty).joinToString(" · ")
    return buildList {
        if (!brief) add("Direction" to if (line.outgoing) "Outgoing" else "Incoming")
        add("Status" to statusWords(line))
        add((if (line.outgoing) "Sent" else "Received") to whenText)
        add((if (line.outgoing) "Sent with" else "Came by") to way)
        if (line.outgoing) chat?.name?.let { add("To" to it) } else add("From" to (line.author ?: chat?.name.orEmpty()))
        when {
            line.encrypted -> add("Encrypted" to "Yes · encrypted by FluidMessages")
            carrier -> add("Encrypted" to "No · texts and picture messages aren’t encrypted")
        }
        if (line.expires > 0) add("Disappears" to java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT).format(java.util.Date(line.expires)))
        if (!brief) line.media?.let { media ->
            add("Attachment" to listOf(media.kind.label, media.name.takeIf { it != media.kind.label }.orEmpty(), media.sizeLabel(context))
                .filter(String::isNotEmpty).joinToString(" · "))
        }
    }
}

/**
 * Photos and videos sent together, as one bubble: two side by side, three as one wide and two below, four or more as
 * a grid with "+N" on the last tile. Tap a tile to flip through them all; hold for Message details, Save all, or
 * Show one by one (each as its own message again, for Reply, React, Forward, and Delete).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaSetBubble(lines: List<ChatLine>, reactions: List<String>, palette: Palette, bubbleColor: Color, expand: () -> Unit) {
    val context = LocalContext.current
    val chat = LocalChatInfo.current
    val scope = rememberCoroutineScope()
    val first = lines.first()
    var viewing by remember { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val fill = accessibleBubbleFill(bubbleColor)
    val ink = bubbleTextColor(bubbleColor)
    val round = palette.appearance.radius.dp
    val words = first.mediaWords()
    val open = { index: Int -> viewing = index }
    val hold = { menu = true }
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = if (first.outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(horizontalAlignment = if (first.outgoing) Alignment.End else Alignment.Start) {
            Column(Modifier.width(252.dp).clip(RoundedCornerShape(round)).background(fill).padding(3.dp)
                .semantics { contentDescription = "${lines.size} photos and videos" }) {
                val gap = Arrangement.spacedBy(3.dp)
                val tile = RoundedCornerShape(maxOf(4.dp, round - 3.dp))
                when (lines.size) {
                    2 -> Row(horizontalArrangement = gap) {
                        SetTile(lines, 0, Modifier.weight(1f).aspectRatio(.8f), tile, 0, open, hold)
                        SetTile(lines, 1, Modifier.weight(1f).aspectRatio(.8f), tile, 0, open, hold)
                    }
                    3 -> Column(verticalArrangement = gap) {
                        SetTile(lines, 0, Modifier.fillMaxWidth().aspectRatio(1.7f), tile, 0, open, hold)
                        Row(horizontalArrangement = gap) {
                            SetTile(lines, 1, Modifier.weight(1f).aspectRatio(1f), tile, 0, open, hold)
                            SetTile(lines, 2, Modifier.weight(1f).aspectRatio(1f), tile, 0, open, hold)
                        }
                    }
                    else -> Column(verticalArrangement = gap) {
                        for (row in 0..1) Row(horizontalArrangement = gap) {
                            for (column in 0..1) {
                                val index = row * 2 + column
                                SetTile(lines, index, Modifier.weight(1f).aspectRatio(1f), tile,
                                    if (index == 3) lines.size - 4 else 0, open, hold)
                            }
                        }
                    }
                }
                if (words.isNotEmpty()) Text(words, Modifier.padding(horizontal = 9.dp, vertical = 6.dp), color = ink, fontSize = 16.sp)
            }
            val meta = listOf(first.time, if (first.outgoing) setStatus(lines) else "", "${lines.size} items")
                .filter(String::isNotEmpty).joinToString(" · ")
            Text(meta, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = palette.muted, fontSize = 12.sp)
            if (reactions.isNotEmpty()) Text(reactions.joinToString(" "), Modifier.padding(horizontal = 6.dp), fontSize = 15.sp)
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Message details") }, onClick = { menu = false; details = true })
                DropdownMenuItem(text = { Text("Save all to this phone") }, onClick = {
                    menu = false
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            lines.count { line -> line.setMedia()?.let { saveToPhone(context, it.uri!!, it.mime, it.name) } != null }
                        }
                        android.widget.Toast.makeText(context, if (saved == lines.size) "Saved all ${lines.size}"
                            else "Saved $saved of ${lines.size}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                })
                DropdownMenuItem(text = { Text("Show one by one") }, onClick = { menu = false; expand() })
            }
        }
    }
    viewing?.let { start ->
        MediaViewer(lines.mapNotNull { line -> line.setMedia()?.let { ViewerItem(it.uri!!, it.mime, it.name, null, line) } }, start) { viewing = null }
    }
    if (details) FormPage(
        onDismissRequest = { details = false },
        title = { Text("Message details") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val rows = messageInfoRows(context, first, chat).filter { it.first != "Attachment" && it.first != "Status" }
                DetailRows(listOf("Status" to if (first.outgoing) setStatus(lines) else "Received", "Items" to "${lines.size} in this set") + rows,
                    palette.ink, palette.muted)
                Text("Each item", fontWeight = FontWeight.SemiBold, color = palette.ink)
                lines.forEachIndexed { index, line ->
                    val media = line.setMedia() ?: return@forEachIndexed
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))) { Thumb(media, Modifier.fillMaxSize()) }
                        Column(Modifier.padding(start = 10.dp)) {
                            Text("${index + 1}. ${media.kind.label}" + media.sizeLabel(context).let { if (it.isEmpty()) "" else " · $it" },
                                color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(listOf(statusWords(line), line.time).filter(String::isNotEmpty).joinToString(" · "), color = palette.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { details = false }) { Text("Done") } },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SetTile(lines: List<ChatLine>, index: Int, modifier: Modifier, shape: RoundedCornerShape, more: Int,
                    open: (Int) -> Unit, hold: () -> Unit) {
    val line = lines[index]
    val media = line.setMedia() ?: return
    val sending = line.status.startsWith("Sending") || line.status.startsWith("Queued")
    val video = media.kind == AttachmentKind.VIDEO
    Box(modifier.clip(shape).background(Color.Gray.copy(alpha = .2f))
        .combinedClickable(onClickLabel = "View", onLongClickLabel = "Message actions", onLongClick = hold) { open(index) }
        .semantics { contentDescription = "${media.kind.label} ${index + 1} of ${lines.size}" }, contentAlignment = Alignment.Center) {
        Thumb(media, Modifier.fillMaxSize().alpha(if (sending) .55f else 1f))
        if (video) {
            Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
                DrawGlyph(Glyph.Play, Color.White, Modifier.size(18.dp))
            }
            if (media.durationMs > 0) Text("%d:%02d".format(media.durationMs / 60_000, media.durationMs / 1000 % 60),
                Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = .5f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, fontSize = 11.sp)
        }
        if (sending) CircularProgressIndicator(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(16.dp), color = Color.White, strokeWidth = 2.dp)
        if (more > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
            Text("+$more", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Thumb(media: Attachment, modifier: Modifier) {
    val context = LocalContext.current
    val uri = media.uri ?: return
    val picture by produceState<ImageBitmap?>(null, uri) { value = withContext(Dispatchers.IO) { MediaThumbs.load(context, uri, media.mime, 480) } }
    picture?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}
