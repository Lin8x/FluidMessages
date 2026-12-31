package org.fluidmessages

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.combinedClickable
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** The attachment sheet: one row of round tiles per kind, tinted with the protocol's send color. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentSheet(sources: List<AttachmentSource>, accent: Color, note: String, dismiss: () -> Unit,
                             /** The service the next message goes with, when there's a choice: a "Send with" row at the top. */
                             service: String? = null, chooseService: (() -> Unit)? = null,
                             pick: (AttachmentSource) -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val fill = accessibleBubbleFill(accent)
            val ink = bubbleTextColor(accent)
            if (service != null && chooseService != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)).heightIn(min = 52.dp)
                .clickable(onClickLabel = "Choose how to send") { chooseService() }
                .semantics(mergeDescendants = true) { contentDescription = "Send with $service. Choose how to send" }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Send with", Modifier.weight(1f), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(service, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                DrawGlyph(Glyph.Forward, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(start = 6.dp).size(width = 10.dp, height = 15.dp))
            }
            // Grouped, so a long list of choices reads as three short ones.
            val groups = listOf(
                "Share" to listOf(AttachmentSource.GALLERY, AttachmentSource.CAMERA, AttachmentSource.DOCUMENT, AttachmentSource.AUDIO,
                    AttachmentSource.LOCATION, AttachmentSource.CONTACT),
                "Create" to listOf(AttachmentSource.EDIT, AttachmentSource.GIF, AttachmentSource.STICKER, AttachmentSource.POLL,
                    AttachmentSource.EVENT, AttachmentSource.MONEY),
                "Play" to listOf(AttachmentSource.GAMES, AttachmentSource.RANDOM, AttachmentSource.EFFECT))
            // The Messages look: one list of apps, each a round colored icon and its name, in short groups.
            for ((title, members) in groups) {
                val shown = members.filter { it in sources }
                if (shown.isEmpty()) continue
                Text(title.uppercase(), Modifier.padding(start = 4.dp), fontSize = 12.sp, letterSpacing = .4.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f))) {
                    shown.forEachIndexed { index, source ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 62.dp), thickness = .5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = source.label) { pick(source) }
                            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                                DrawGlyph(source.glyph, ink, Modifier.size(20.dp))
                            }
                            Text(source.label, Modifier.padding(start = 14.dp), fontSize = 17.sp, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

/** Selected attachment above the composer. */
@Composable
internal fun DraftAttachment(attachment: Attachment, ink: Color, muted: Color, remove: () -> Unit, closeTint: Color, edit: (() -> Unit)? = null) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        AttachmentThumb(attachment, Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)), muted)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(when (attachment.kind) {
                AttachmentKind.PHOTO -> "Photo ready to send"
                AttachmentKind.LOCATION -> "Location ready to send"
                AttachmentKind.VOICE -> "Voice message · ${durationLabel(attachment.durationMs)}"
                else -> attachment.name
            }, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = listOf(attachment.kind.label.takeIf { attachment.kind != AttachmentKind.PHOTO }.orEmpty(),
                attachment.sizeLabel(context)).filter { it.isNotEmpty() }.joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = muted, fontSize = 12.sp)
        }
        if (edit != null && attachment.kind == AttachmentKind.PHOTO && attachment.uri != null) {
            TextButton(onClick = edit) { Text("Edit", color = closeTint, fontWeight = FontWeight.SemiBold) }
        }
        ActionIcon("Remove attachment", Glyph.Close, closeTint, remove)
    }
}

/** How many photos and videos can be picked and sent at once, like WhatsApp's 30 (Signal allows 32). */
internal const val PHOTO_BATCH_MAX = 30

/**
 * Several photos or videos waiting above the composer (mockups/multi-photo): numbered in sending order, tap one to
 * edit or watch it, ✕ to drop it, + to pick more up to [PHOTO_BATCH_MAX].
 */
@Composable
internal fun DraftBatch(items: List<Attachment>, ink: Color, muted: Color, tint: Color, remove: (Int) -> Unit, clear: () -> Unit,
                        open: (Int) -> Unit, add: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${items.size} ${if (items.size == 1) "photo" else "photos"} · ${PHOTO_BATCH_MAX - items.size} more allowed",
                Modifier.weight(1f), color = ink, fontSize = 14.sp)
            TextButton(onClick = clear) { Text("Remove all", color = tint, fontWeight = FontWeight.SemiBold) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            itemsIndexed(items, key = { index, item -> item.uri?.toString() ?: "item-$index" }) { index, item ->
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = if (item.kind == AttachmentKind.VIDEO) "Watch" else "Edit") { open(index) }
                    .semantics { contentDescription = "${item.kind.label} ${index + 1} of ${items.size}" }) {
                    AttachmentThumb(item, Modifier.fillMaxSize(), muted)
                    Text("${index + 1}", Modifier.align(Alignment.TopStart).padding(4.dp)
                        .background(Color.Black.copy(alpha = .6f), RoundedCornerShape(10.dp)).padding(horizontal = 6.dp),
                        color = Color.White, fontSize = 12.sp)
                    Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(26.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = .7f)).clickable(onClickLabel = "Remove") { remove(index) }
                        .semantics { contentDescription = "Remove ${item.kind.label.lowercase(Locale.ROOT)} ${index + 1}" },
                        contentAlignment = Alignment.Center) {
                        DrawGlyph(Glyph.Close, Color.White, Modifier.size(12.dp))
                    }
                }
            }
            if (items.size < PHOTO_BATCH_MAX) item {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(muted.copy(alpha = .16f))
                    .clickable(onClickLabel = "Add more photos", onClick = add), contentAlignment = Alignment.Center) {
                    Text("+", color = ink, fontSize = 28.sp)
                }
            }
        }
        Text("Your text goes with the first one. They arrive as one set, in this order.", color = muted, fontSize = 13.sp)
    }
}

@Composable
private fun AttachmentThumb(attachment: Attachment, modifier: Modifier, tint: Color) {
    val context = LocalContext.current
    val uri = attachment.uri
    val preview by produceState<ImageBitmap?>(null, uri) {
        value = if (uri != null && (attachment.kind == AttachmentKind.PHOTO || attachment.kind == AttachmentKind.VIDEO)) {
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(uri, Size(320, 320), null).asImageBitmap() }.getOrNull()
            }
        } else null
    }
    preview?.let { Image(it, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop) }
        ?: Box(modifier.background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            DrawGlyph(glyphFor(attachment.kind), tint, Modifier.size(26.dp))
        }
}

internal fun glyphFor(kind: AttachmentKind) = when (kind) {
    AttachmentKind.PHOTO -> Glyph.Photo
    AttachmentKind.VIDEO -> Glyph.Video
    AttachmentKind.AUDIO -> Glyph.Music
    AttachmentKind.VOICE -> Glyph.Mic
    AttachmentKind.FILE -> Glyph.Document
    AttachmentKind.CONTACT -> Glyph.Person
    AttachmentKind.LOCATION -> Glyph.Pin
}

/**
 * Attachment inside a bubble, drawn with the bubble's own text color so the same contrast rule
 * applies. Not-yet-downloaded files show a Download action instead of opening.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun AttachmentContent(attachment: Attachment, foreground: Color, download: (() -> Unit)?) {
    val context = LocalContext.current
    when (attachment.kind) {
        AttachmentKind.VOICE, AttachmentKind.AUDIO -> if (attachment.uri != null) AudioRow(attachment, foreground)
            else FileRow(attachment, foreground, download)
        AttachmentKind.PHOTO -> attachment.uri?.let { MessagePicture(it, null, attachment.name, attachment.mime, sticker = attachment.isSticker()) }
            ?: FileRow(attachment, foreground, download)
        AttachmentKind.VIDEO -> if (attachment.uri != null) {
            var playing by remember { mutableStateOf(false) }
            Box(Modifier.width(230.dp).aspectRatio(16f / 10f).padding(bottom = 5.dp)
                .clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = "Play video", onLongClickLabel = "Message actions",
                    onLongClick = LocalBubbleHold.current) { playing = true },
                contentAlignment = Alignment.Center) {
                AttachmentThumb(attachment, Modifier.matchParentSize(), foreground)
                Box(Modifier.size(46.dp).background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
                    DrawGlyph(Glyph.Play, Color.White, Modifier.size(22.dp))
                }
            }
            if (playing) MediaViewer(attachment.uri, attachment.mime, attachment.name) { playing = false }
        } else FileRow(attachment, foreground, download)
        // A shared contact (vCard) shows the person with Add to contacts and Call.
        AttachmentKind.CONTACT -> if (attachment.uri != null) ContactCard(attachment, foreground) { FileRow(attachment, foreground, download) }
            else FileRow(attachment, foreground, download)
        else -> {
            // A calendar invite (.ics) shows as an event card with Add to calendar.
            val calendar = attachment.uri != null && (attachment.mime.contains("calendar") || attachment.name.endsWith(".ics", true))
            val event by produceState<CalendarEvent?>(null, attachment.uri) {
                if (calendar) value = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(attachment.uri!!)?.use { String(it.readNBytes(200_000)) }?.let(::parseIcs) }.getOrNull()
                }
            }
            event?.let { EventCard(it, foreground) } ?: FileRow(attachment, foreground, download)
        }
    }
}

@Composable
private fun FileRow(attachment: Attachment, foreground: Color, download: (() -> Unit)?) {
    val context = LocalContext.current
    val action = when {
        attachment.uri != null -> ({ openAttachment(context, attachment) })
        download != null -> download
        else -> null
    }
    Row(Modifier.widthIn(min = 200.dp).padding(bottom = 5.dp).clip(RoundedCornerShape(10.dp))
        .background(foreground.copy(alpha = .13f))
        .then(if (action != null) Modifier.clickable(onClickLabel = if (attachment.uri != null) "Open ${attachment.name}"
            else "Download ${attachment.name}", onClick = action) else Modifier)
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        DrawGlyph(glyphFor(attachment.kind), foreground, Modifier.size(26.dp))
        Column(Modifier.padding(start = 9.dp).weight(1f, fill = false)) {
            Text(attachment.name, color = foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = listOf(attachment.kind.label, attachment.sizeLabel(context),
                if (attachment.uri == null) (if (download != null) "Tap to download" else "Not downloaded") else "")
                .filter { it.isNotEmpty() }.joinToString(" · ")
            Text(detail, color = foreground.copy(alpha = .8f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun AudioRow(attachment: Attachment, foreground: Color) {
    val context = LocalContext.current
    val uri = attachment.uri ?: return
    var playing by remember(uri) { mutableStateOf(AudioPlayback.playing == uri) }
    var position by remember(uri) { mutableStateOf(0) }
    LaunchedEffect(playing) {
        while (playing) {
            position = AudioPlayback.position()
            delay(250)
        }
    }
    DisposableEffect(uri) { onDispose { if (AudioPlayback.playing == uri) AudioPlayback.stop() } }
    val total = attachment.durationMs.coerceAtLeast(1)
    Row(Modifier.widthIn(min = 210.dp).padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(foreground.copy(alpha = .18f))
            .clickable(onClickLabel = if (playing) "Pause" else "Play ${attachment.kind.label.lowercase(Locale.ROOT)}") {
                playing = AudioPlayback.toggle(context, uri) { playing = false; position = 0 }
            }
            .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
            DrawGlyph(if (playing) Glyph.Pause else Glyph.Play, foreground, Modifier.size(16.dp))
        }
        Column(Modifier.padding(start = 9.dp).weight(1f)) {
            if (attachment.kind == AttachmentKind.AUDIO) Text(attachment.name, color = foreground, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { (position.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), color = foreground,
                trackColor = foreground.copy(alpha = .25f))
            Text(durationLabel(if (playing) position.toLong() else attachment.durationMs), color = foreground.copy(alpha = .8f),
                fontSize = 11.sp)
        }
    }
    if (attachment.kind == AttachmentKind.VOICE) VoiceTranscript(uri, foreground)
}

/** A transcript made on this phone only; the recording never leaves it. */
@Composable
private fun VoiceTranscript(uri: android.net.Uri, foreground: Color) {
    val context = LocalContext.current
    var text by remember(uri) { mutableStateOf(VoiceTranscripts.cached(context, uri)) }
    var working by remember(uri) { mutableStateOf(false) }
    var problem by remember(uri) { mutableStateOf<String?>(null) }
    val microphone = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) problem = "Transcripts use the phone's own speech recognizer, which needs microphone access. Nothing is recorded."
        else { working = true; VoiceTranscripts.transcribe(context, uri) { result -> working = false; text = result.getOrNull(); problem = result.exceptionOrNull()?.message } }
    }
    when {
        text != null -> Text("“${text}”", color = foreground, fontSize = 14.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
            modifier = Modifier.padding(bottom = 4.dp).widthIn(max = 280.dp))
        working -> Text("Transcribing on this phone…", color = foreground.copy(alpha = .8f), fontSize = 12.sp)
        else -> Column {
            problem?.let { Text(it, color = foreground.copy(alpha = .85f), fontSize = 12.sp, modifier = Modifier.widthIn(max = 260.dp)) }
            Text("Show transcript", color = foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Transcribe this voice message on this phone") {
                    problem = null
                    if (!VoiceTranscripts.available(context)) { problem = "This phone can't transcribe voice messages on the device."; return@clickable }
                    if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        microphone.launch(android.Manifest.permission.RECORD_AUDIO); return@clickable
                    }
                    working = true
                    VoiceTranscripts.transcribe(context, uri) { result -> working = false; text = result.getOrNull(); problem = result.exceptionOrNull()?.message }
                }.padding(vertical = 3.dp))
        }
    }
}

/**
 * A shared place: the location sent from FluidMessages or a link from any maps app. Tapping the card opens the
 * phone's maps app; the buttons open the same place in another maps app, and holding one copies its link, so a
 * Google Maps link can go to a friend as an Apple Maps or OpenStreetMap one. Short links (maps.app.goo.gl,
 * maps.apple/p/…) are only looked up when tapped.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LocationCard(location: MapSpot, foreground: Color) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var spot by remember(location) { mutableStateOf(location) }
    var status by remember(location) { mutableStateOf("") }
    fun withPlace(then: (MapSpot) -> Unit) {
        if (!spot.short) { then(spot); return }
        status = "Finding the place…"
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { MapLinks.expand(spot) }.getOrNull() }
            if (found == null) {
                status = "Couldn’t read this short link. Opening it as it is."
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spot.link))) }
            } else { spot = found; status = ""; then(found) }
        }
    }
    val own = location.link.startsWith("https://www.openstreetmap.org/?mlat=") && location.name.isEmpty()
    Column(Modifier.widthIn(min = 200.dp).clip(RoundedCornerShape(10.dp)).background(foreground.copy(alpha = .13f))
        .clickable(onClickLabel = "Open in your maps app") { withPlace { openLocation(context, it) } }
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DrawGlyph(Glyph.Pin, foreground, Modifier.size(24.dp))
            Text(if (own) "Shared location" else spot.name.ifEmpty { "Map link" }, Modifier.padding(start = 6.dp), color = foreground,
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(when { spot.hasPoint -> spot.label; spot.short -> "Short link · tap to find the place"; else -> "Search: " + spot.name },
            color = foreground.copy(alpha = .85f), fontSize = 12.sp)
        val apps = remember { val prefs = context.getSharedPreferences("fluid", android.content.Context.MODE_PRIVATE); MapApp.entries.filter { mapAppShown(prefs, it) } }
        if (apps.isNotEmpty()) Text("Open in", color = foreground.copy(alpha = .85f), fontSize = 11.sp)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (app in apps) {
                Text(app.title, Modifier.clip(RoundedCornerShape(50)).background(foreground.copy(alpha = .16f))
                    .combinedClickable(onClickLabel = "Open in " + app.title, onLongClickLabel = "Copy the " + app.title + " link",
                        onLongClick = { withPlace { clipboard.setText(androidx.compose.ui.text.AnnotatedString(MapLinks.linkFor(it, app))); status = app.title + " link copied" } },
                        onClick = { withPlace { openLocation(context, it, app) } })
                    .padding(horizontal = 10.dp, vertical = 5.dp), color = foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("Copy", Modifier.clip(RoundedCornerShape(50)).background(foreground.copy(alpha = .16f))
                .clickable(onClickLabel = "Copy the place") { withPlace { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it.label)); status = "Copied" } }
                .padding(horizontal = 10.dp, vertical = 5.dp), color = foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (status.isNotEmpty()) Text(status, color = foreground.copy(alpha = .85f), fontSize = 11.sp)
    }
}

/** Replaces the composer while a voice message records. */
@Composable
internal fun RecordingBar(recorder: VoiceRecorder, accent: Color, ink: Color, muted: Color, cancel: () -> Unit, send: () -> Unit) {
    var elapsed by remember { mutableStateOf(0L) }
    LaunchedEffect(recorder) {
        while (true) {
            elapsed = recorder.elapsed
            if (elapsed >= VoiceRecorder.MAX_MS) { send(); break }
            delay(200)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = cancel) { Text("Cancel", color = muted) }
        Box(Modifier.size(10.dp).background(Color(0xffff3b30), CircleShape))
        Text("Recording " + durationLabel(elapsed), Modifier.weight(1f), color = ink)
        Box(Modifier.size(40.dp).clip(CircleShape).background(accessibleBubbleFill(accent))
            .clickable(onClickLabel = "Send voice message", onClick = send)
            .semantics { contentDescription = "Send voice message" }, contentAlignment = Alignment.Center) {
            DrawGlyph(Glyph.Send, bubbleTextColor(accent), Modifier.size(18.dp))
        }
    }
}
