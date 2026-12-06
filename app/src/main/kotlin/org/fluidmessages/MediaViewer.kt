package org.fluidmessages

import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Set by a chat: opens the photo editor on a picture, so any photo in the chat can be edited and sent back. */
internal val LocalEditPicture = androidx.compose.runtime.staticCompositionLocalOf<((Uri) -> Unit)?> { null }

/** A decoded picture: a still bitmap, or an animated GIF/WebP that plays. */
internal class DecodedMedia(val still: ImageBitmap?, val animated: Drawable?, val width: Int, val height: Int) {
    val ratio: Float get() = if (height <= 0) 1f else width.toFloat() / height
}

internal object MediaDecoding {
    /** Decodes a picture at most [longest] pixels on its longest side. GIFs and animated WebPs stay animated. */
    fun decode(context: Context, uri: Uri, longest: Int): DecodedMedia? = try {
        val resource = if (uri.scheme == "android.resource" && uri.authority == context.packageName) uri.lastPathSegment?.toIntOrNull() else null
        val source = when {
            resource != null -> ImageDecoder.createSource(context.resources, resource)
            uri.scheme == "file" -> ImageDecoder.createSource(File(uri.path!!))
            else -> ImageDecoder.createSource(context.contentResolver, uri)
        }
        var w = 0
        var h = 0
        val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val scale = (longest.toFloat() / maxOf(info.size.width, info.size.height)).coerceAtMost(1f)
            w = (info.size.width * scale).toInt().coerceAtLeast(1)
            h = (info.size.height * scale).toInt().coerceAtLeast(1)
            decoder.setTargetSize(w, h)
        }
        when (drawable) {
            is AnimatedImageDrawable -> DecodedMedia(null, drawable, w, h)
            is BitmapDrawable -> DecodedMedia(drawable.bitmap.asImageBitmap(), null, w, h)
            else -> DecodedMedia(null, drawable, w, h)
        }
    } catch (_: Exception) { null }
}

/** Pictures and GIFs linked in messages, downloaded once into a private cache. HTTPS only, 15 MB at most. */
/**
 * Links in messages come from other people, so pictures and previews are only fetched from public addresses:
 * never this phone, the home network, or carrier-internal ones a sender could use to probe what's around you.
 */
internal object PublicHosts {
    fun allowed(url: URL): Boolean {
        if (!NetworkGate.internetAllowed()) return false  // Nearby only: no internet at all.
        if (url.protocol != "https" || url.host.isNullOrEmpty()) return false
        // Through Tor the name isn't looked up here (no DNS leak); Tor's exits can't reach your network anyway.
        if (TorRoute.on()) return !TorRoute.localHost(url.host)
        val addresses = runCatching { java.net.InetAddress.getAllByName(url.host) }.getOrNull() ?: return false
        return addresses.isNotEmpty() && addresses.all { public(it) }
    }

    private fun public(address: java.net.InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress) return false
        val bytes = address.address
        if (bytes.size == 4) {
            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            if (first == 0 || first >= 224 || first == 100 && second in 64..127 || first == 192 && second == 0 && (bytes[2].toInt() and 0xFF) == 0 ||
                first == 198 && second in 18..19) return false
        } else if (bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC) return false // Unique local (fc00::/7).
        return true
    }
}

internal object RemoteMedia {
    private const val LIMIT = 15L * 1024 * 1024

    fun cached(context: Context, url: String): File = File(File(context.cacheDir, "remote-media").apply { mkdirs() }, hash(url))

    fun fetch(context: Context, url: String): File? {
        if (!url.startsWith("https://")) return null
        val file = cached(context, url)
        if (file.isFile && file.length() > 0) return file
        return try {
            // Redirects are followed by hand so every hop is checked.
            var target = URL(url)
            var connection: HttpsURLConnection
            var hops = 0
            while (true) {
                if (!PublicHosts.allowed(target)) return null
                connection = TorRoute.open(target) as HttpsURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("Accept", "image/*, video/*")
                connection.instanceFollowRedirects = false
                val code = connection.responseCode
                if (code !in 300..399) break
                val next = connection.getHeaderField("Location")
                connection.disconnect()
                if (next == null || ++hops > 4) return null
                target = URL(target, next)
            }
            try {
                if (connection.responseCode !in 200..299) return null
                val type = connection.contentType.orEmpty()
                if (!type.startsWith("image/") && !type.startsWith("video/")) return null
                if (connection.contentLengthLong > LIMIT) return null
                val partial = File(file.path + ".part")
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > LIMIT) { partial.delete(); return null }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (partial.renameTo(file)) file else null
            } finally { connection.disconnect() }
        } catch (_: Exception) { null }
    }

    /** Old downloads are cleared so the cache doesn't grow without end. */
    fun trim(context: Context) {
        val files = File(context.cacheDir, "remote-media").listFiles() ?: return
        var total = files.sumOf { it.length() }
        for (file in files.sortedBy { it.lastModified() }) {
            if (total < 80L * 1024 * 1024) break
            total -= file.length()
            file.delete()
        }
    }

    private fun hash(url: String) = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
}

/** Draws a decoded picture, animating GIFs. */
@Composable
internal fun MediaPicture(media: DecodedMedia, modifier: Modifier, crop: Boolean, description: String) {
    val animated = media.animated
    if (animated != null) {
        AndroidView(factory = { context ->
            ImageView(context).apply {
                scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                contentDescription = description
            }
        }, modifier = modifier, update = { view ->
            if (view.drawable !== animated) {
                view.setImageDrawable(animated)
                (animated as? AnimatedImageDrawable)?.start()
            }
        })
    } else media.still?.let {
        Image(it, description, modifier, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
    }
}

/**
 * A photo or GIF in a message, sized to its own shape. Tap it to open the full-screen viewer.
 * [uri] is a local picture; [url] is a picture linked in the message text, downloaded first.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessagePicture(uri: Uri?, url: String?, description: String, mime: String = "image/*", maxWidth: Int = 230, sticker: Boolean = false) {
    val context = LocalContext.current
    var viewing by remember { mutableStateOf(false) }
    val media by produceState<DecodedMedia?>(null, uri, url) {
        value = withContext(Dispatchers.IO) {
            val local = uri ?: url?.let { RemoteMedia.fetch(context, it)?.let(Uri::fromFile) }
            local?.let { MediaDecoding.decode(context, it, 1000) }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    val ratio = (media?.ratio ?: 1.4f).coerceIn(.62f, 1.9f)
    val box = Modifier.padding(bottom = 5.dp).width(if (sticker) 150.dp else maxWidth.dp).aspectRatio(if (sticker) 1f else ratio).clip(shape)
        .background(if (sticker) Color.Transparent else Color.Gray.copy(alpha = .18f))
        .combinedClickable(onClickLabel = "View full screen", onLongClickLabel = "Message actions",
            onLongClick = LocalBubbleHold.current) { viewing = true }
        .semantics { contentDescription = description }
    Box(box, contentAlignment = Alignment.Center) {
        val decoded = media
        if (decoded != null) MediaPicture(decoded, Modifier.fillMaxSize(), crop = !sticker, description = description)
        else Text("Loading…", color = Color.Gray, fontSize = 12.sp)
        if (decoded?.animated != null && !sticker) Text("GIF", Modifier.align(Alignment.BottomStart).padding(7.dp)
            .background(Color.Black.copy(alpha = .5f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
    if (viewing) {
        val local = uri ?: url?.let { Uri.fromFile(RemoteMedia.cached(context, it)) }
        if (local != null) MediaViewer(local, mime, description, url) { viewing = false }
    }
}

/** One photo, GIF, or video in the viewer. [line] is the message it came in, for Info; null for one not sent yet. */
internal data class ViewerItem(val uri: Uri, val mime: String, val title: String, val link: String? = null, val line: ChatLine? = null)

/** The message a picture or video belongs to, so its viewer's Info can show how it was sent; set by each bubble. */
internal val LocalMessageLine = staticCompositionLocalOf<ChatLine?> { null }

/** Opens the message's menu when a picture, video, or set inside the bubble is held; set by each bubble. */
internal val LocalBubbleHold = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The full-screen viewer for photos, GIFs, and videos: pinch or double-tap to zoom, drag to look around,
 * swipe down to close, swipe up (or Info) for details. Share and Open with hand it to another app.
 */
@Composable
internal fun MediaViewer(uri: Uri, mime: String, title: String, link: String? = null, dismiss: () -> Unit) =
    MediaViewer(listOf(ViewerItem(uri, mime, title, link, LocalMessageLine.current)), 0, dismiss)

/** The viewer over several items (a set of photos and videos sent together): swipe sideways or use ‹ › to flip. */
@Composable
internal fun MediaViewer(items: List<ViewerItem>, start: Int, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat = LocalChatInfo.current
    val pager = rememberPagerState(start.coerceIn(0, maxOf(0, items.size - 1))) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val entrance = remember { Animatable(.92f) }
    val dismissDrag = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(220)) }
    LaunchedEffect(pager.currentPage) { zoomed = false }
    val item = items[pager.currentPage.coerceIn(0, items.size - 1)]
    val video = item.mime.startsWith("video/")
    Dialog(onDismissRequest = { if (info) info = false else dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val fade = (1f - kotlin.math.abs(dismissDrag.value) / 900f).coerceIn(.2f, 1f)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fade))) {
            HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer {
                scaleX = entrance.value
                scaleY = entrance.value
                translationY = dismissDrag.value
                alpha = entrance.value
            }, userScrollEnabled = !zoomed && items.size > 1, key = { "$it:${items[it].uri}" }) { page ->
                ViewerPage(items[page], page == pager.currentPage, { zoomed = it }, dismiss,
                    drag = { dy -> scope.launch { dismissDrag.snapTo(dismissDrag.value + dy) } },
                    release = {
                        scope.launch {
                            when {
                                dismissDrag.value > 220f -> dismiss()
                                dismissDrag.value < -140f -> { info = true; dismissDrag.animateTo(0f, tween(180)) }
                                else -> dismissDrag.animateTo(0f, tween(180))
                            }
                        }
                    })
            }
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ViewerButton("Close", "✕") { dismiss() }
                Spacer(Modifier.weight(1f))
                val editPicture = LocalEditPicture.current
                if (editPicture != null && !video) {
                    ViewerButton("Edit this picture", "Edit") { dismiss(); editPicture(item.uri) }
                    Spacer(Modifier.width(6.dp))
                }
                ViewerButton("Details", "Info") { info = !info }
                Spacer(Modifier.width(6.dp))
                val saveScope = rememberCoroutineScope()
                ViewerButton("Save to this phone", "Save") {
                    saveScope.launch {
                        val saved = withContext(Dispatchers.IO) { saveToPhone(context, item.uri, item.mime, item.title) }
                        android.widget.Toast.makeText(context, saved ?: "Couldn't save it", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                Spacer(Modifier.width(6.dp))
                ViewerButton("Share", "Share") { shareMedia(context, item.uri, item.mime, item.link) }
                Spacer(Modifier.width(6.dp))
                ViewerButton("Open with another app", "Open") { openMedia(context, item.uri, item.mime) }
            }
            if (items.size > 1) {
                // ‹ › work on every page, videos included, where the player takes the swipe.
                if (pager.currentPage > 0) ViewerButton("Previous", "‹", Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                    scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                }
                if (pager.currentPage < items.size - 1) ViewerButton("Next", "›", Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) {
                    scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                }
                Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items.indices.forEach { index ->
                            Box(Modifier.size(6.dp).background(Color.White.copy(alpha = if (index == pager.currentPage) 1f else .3f), CircleShape))
                        }
                    }
                    Text("${pager.currentPage + 1} of ${items.size}", Modifier.padding(top = 6.dp), color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
                }
            }
            if (info) MediaInfoSheet(item, chat, pager.currentPage, items.size, Modifier.align(Alignment.BottomCenter)) { info = false }
        }
    }
}

@Composable
private fun ViewerPage(item: ViewerItem, current: Boolean, zoomed: (Boolean) -> Unit, dismiss: () -> Unit,
                       drag: (Float) -> Unit, release: () -> Unit) {
    val context = LocalContext.current
    val video = item.mime.startsWith("video/")
    if (video) {
        if (current) AndroidView(factory = { viewContext ->
            VideoView(viewContext).apply {
                setVideoURI(item.uri)
                setMediaController(MediaController(viewContext).also { it.setAnchorView(this) })
                setOnPreparedListener { it.isLooping = false; start() }
            }
        }, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val frame by produceState<ImageBitmap?>(null, item.uri) { value = withContext(Dispatchers.IO) { MediaThumbs.load(context, item.uri, item.mime, 900) } }
            frame?.let { Image(it, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        return
    }
    val media by produceState<DecodedMedia?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { MediaDecoding.decode(context, item.uri, 2600) }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(current) { if (!current) { scale = 1f; offset = Offset.Zero } }
    Box(Modifier.fillMaxSize().graphicsLayer {
        scaleX = scale
        scaleY = scale
        translationX = offset.x
        translationY = offset.y
    }.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { point ->
            if (scale > 1.05f) { scale = 1f; offset = Offset.Zero; zoomed(false) }
            else { scale = 2.5f; offset = (Offset(size.width / 2f, size.height / 2f) - point) * 1.5f; zoomed(true) }
        }, onTap = { if (scale <= 1.05f) dismiss() })
    }.pointerInput(Unit) {
        // Two fingers or zoomed in: zoom and pan. One finger, not zoomed: up and down drag (close or Info),
        // while sideways is left to the pager.
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var vertical = false
            var total = Offset.Zero
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.count { it.pressed }
                if (pressed >= 2 || scale > 1.01f) {
                    val next = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                    scale = next
                    offset = if (next <= 1.01f) Offset.Zero else offset + event.calculatePan()
                    zoomed(next > 1.01f)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                } else if (pressed == 1) {
                    val pan = event.calculatePan()
                    total += pan
                    if (!vertical && kotlin.math.abs(total.y) > viewConfiguration.touchSlop && kotlin.math.abs(total.y) > kotlin.math.abs(total.x) * 1.2f) vertical = true
                    if (vertical) { drag(pan.y); event.changes.forEach { it.consume() } }
                }
            } while (event.changes.any { it.pressed })
            if (vertical) release()
        }
    }, contentAlignment = Alignment.Center) {
        val decoded = media
        if (decoded != null) MediaPicture(decoded, Modifier.fillMaxSize(), crop = false, description = item.title)
        else Text("Loading…", color = Color.White.copy(alpha = .7f))
    }
}

/** Info: what the item is (file, type, size, dimensions, length, when taken) and how its message went. */
@Composable
private fun MediaInfoSheet(item: ViewerItem, chat: ChatInfo?, index: Int, count: Int, modifier: Modifier, close: () -> Unit) {
    val context = LocalContext.current
    val facts by produceState<List<Pair<String, String>>>(emptyList(), item.uri) {
        value = withContext(Dispatchers.IO) { MediaThumbs.facts(context, item.uri, item.mime, item.title) }
    }
    val video = item.mime.startsWith("video/")
    val rows = buildList {
        val line = item.line
        if (line != null) addAll(messageInfoRows(context, line, chat, brief = true)) else add("Status" to "Not sent yet")
        if (count > 1) add("In a set" to "${index + 1} of $count")
        addAll(facts)
    }
    Column(modifier.fillMaxWidth().fillMaxHeight(.66f).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        .background(Color(0xFF1B201E)).pointerInput(Unit) {
            detectVerticalDragGestures { change, amount -> if (amount > 18f) { change.consume(); close() } }
        }.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(Color.White.copy(alpha = .3f), RoundedCornerShape(2.dp)))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (video) "Video details" else "Photo details", Modifier.weight(1f), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            ViewerButton("Hide details", "Done") { close() }
        }
        DetailRows(rows, Color.White, Color.White.copy(alpha = .62f))
    }
}

/** Label and value rows, as in Info and Message details. */
@Composable
internal fun DetailRows(rows: List<Pair<String, String>>, ink: Color, muted: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.filter { it.second.isNotEmpty() }.forEach { (label, value) ->
            Row {
                Text(label, Modifier.width(112.dp), color = muted, fontSize = 14.sp)
                Text(value, Modifier.weight(1f), color = ink, fontSize = 14.sp)
            }
        }
    }
}

/** Thumbnails and file facts for photos and videos, read on a background thread. */
internal object MediaThumbs {
    fun load(context: Context, uri: Uri, mime: String, longest: Int): ImageBitmap? = if (mime.startsWith("video/")) runCatching {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(0) ?: return@runCatching null
            val scale = (longest.toFloat() / maxOf(frame.width, frame.height)).coerceAtMost(1f)
            android.graphics.Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1),
                (frame.height * scale).toInt().coerceAtLeast(1), true).asImageBitmap()
        } finally { retriever.release() }
    }.getOrNull() else MediaDecoding.decode(context, uri, longest)?.let { it.still ?: (it.animated as? BitmapDrawable)?.bitmap?.asImageBitmap()
        ?: it.animated?.let { drawable -> android.graphics.Bitmap.createBitmap(it.width, it.height, android.graphics.Bitmap.Config.ARGB_8888)
            .also { bitmap -> drawable.setBounds(0, 0, it.width, it.height); drawable.draw(android.graphics.Canvas(bitmap)) }.asImageBitmap() } }

    fun facts(context: Context, uri: Uri, mime: String, title: String): List<Pair<String, String>> {
        val resolver = context.contentResolver
        var name = ""
        var size = -1L
        if (uri.scheme == "file") uri.path?.let { File(it) }?.let { name = it.name; size = it.length() }
        else runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) { name = it.getString(0).orEmpty(); size = if (it.isNull(1)) -1 else it.getLong(1) }
            }
        }
        if (size < 0) size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1
        val video = mime.startsWith("video/")
        var width = 0
        var height = 0
        var length = ""
        var taken = ""
        if (video) runCatching {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                fun read(key: Int) = retriever.extractMetadata(key)
                width = read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = read(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) { val w = width; width = height; height = w }
                length = read(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let(::clockLength).orEmpty()
                taken = read(android.media.MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::videoDate).orEmpty()
            } finally { retriever.release() }
        } else {
            runCatching {
                resolver.openInputStream(uri)?.use {
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeStream(it, null, options)
                    width = options.outWidth; height = options.outHeight
                }
            }
            runCatching {
                resolver.openInputStream(uri)?.use {
                    val exif = android.media.ExifInterface(it)
                    val turned = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) in 5..8
                    if (turned) { val w = width; width = height; height = w }
                    taken = (exif.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(android.media.ExifInterface.TAG_DATETIME))?.let(::exifDate).orEmpty()
                }
            }
        }
        val type = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.uppercase()
            ?.let { "$it ${if (video) "video" else "picture"}" } ?: mime
        return listOf("File" to name.ifEmpty { title }, "Type" to type,
            "Size" to if (size >= 0) android.text.format.Formatter.formatShortFileSize(context, size) else "",
            "Dimensions" to if (width > 0 && height > 0) "$width × $height" else "", "Length" to length, "Taken" to taken)
    }

    private fun clockLength(millis: Long): String {
        val seconds = millis / 1000
        return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun show(date: java.util.Date) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(date)

    private fun exifDate(value: String): String = runCatching {
        show(java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US).parse(value)!!)
    }.getOrDefault("")

    private fun videoDate(value: String): String = runCatching {
        val parsed = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss.SSS'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(value)!!
        if (parsed.time < 86_400_000L * 365) "" else show(parsed)  // 1904 and 1970 mean "not recorded".
    }.getOrDefault("")
}

@Composable
private fun ViewerButton(label: String, text: String, modifier: Modifier = Modifier, click: () -> Unit) {
    Box(modifier.clip(CircleShape).background(Color.White.copy(alpha = .16f)).clickable(onClickLabel = label, onClick = click)
        .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A content:// address other apps can open; private files are passed through the app's file provider. */
internal fun shareable(context: Context, uri: Uri): Uri =
    if (uri.scheme == "file") AttachmentFiles.uri(context, File(uri.path!!)) else uri

/**
 * Copies a picture, GIF, video, or file into the phone's shared storage (Pictures, Movies, Music, or Downloads, in a
 * FluidMessages folder), where the gallery and file apps see it. No storage permission is needed for this on Android 10+.
 * Returns where it went, for a short message, or null if it couldn't be saved.
 */
internal fun saveToPhone(context: Context, uri: Uri, mime: String, title: String): String? = runCatching {
    val resolver = context.contentResolver
    val type = mime.ifEmpty { resolver.getType(uri) ?: "application/octet-stream" }
    val (collection, folder, place) = when {
        type.startsWith("image/") -> Triple(android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY),
            android.os.Environment.DIRECTORY_PICTURES, "Pictures")
        type.startsWith("video/") -> Triple(android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY),
            android.os.Environment.DIRECTORY_MOVIES, "Movies")
        type.startsWith("audio/") -> Triple(android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY),
            android.os.Environment.DIRECTORY_MUSIC, "Music")
        else -> Triple(android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY),
            android.os.Environment.DIRECTORY_DOWNLOADS, "Downloads")
    }
    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
    val base = title.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifEmpty { "FluidMessages" }.take(60)
    val name = if (extension != null && !base.lowercase().endsWith(".$extension")) "$base.$extension" else base
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type)
        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "$folder/FluidMessages")
        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val target = resolver.insert(collection, values) ?: return@runCatching null
    try {
        val copied = resolver.openInputStream(uri)?.use { input -> resolver.openOutputStream(target)?.use { input.copyTo(it); true } } == true
        if (!copied) { resolver.delete(target, null, null); return@runCatching null }
        resolver.update(target, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (error: Exception) { resolver.delete(target, null, null); throw error }
    "Saved to $place › FluidMessages"
}.getOrNull()

internal fun shareMedia(context: Context, uri: Uri, mime: String, link: String?) {
    val intent = if (link != null) Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
    else Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, shareable(context, uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, "Share")) }
}

private fun openMedia(context: Context, uri: Uri, mime: String) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(shareable(context, uri), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
}

/** Shares several photos and videos at once (a set), as files. */
internal fun shareAll(context: Context, media: List<Attachment>) {
    val uris = ArrayList(media.mapNotNull { it.uri?.let { uri -> shareable(context, uri) } })
    if (uris.isEmpty()) return
    val type = if (media.all { it.kind == AttachmentKind.PHOTO }) "image/*" else if (media.all { it.kind == AttachmentKind.VIDEO }) "video/*" else "*/*"
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, "Share")) }
}

/** Copies a photo or video (not its words) so it can be pasted into another app. */
internal fun copyMedia(context: Context, media: Attachment) {
    val uri = media.uri ?: return
    val clip = android.content.ClipData.newUri(context.contentResolver, media.kind.label, shareable(context, uri))
    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
}
