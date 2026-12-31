package org.fluidmessages

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

import android.content.SharedPreferences
import android.widget.LinearLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Consumer
import androidx.compose.ui.platform.LocalContext
import java.util.function.BiConsumer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ThreadRow @JvmOverloads constructor(
    val id: String,
    val name: String,
    val initials: String,
    val preview: String,
    val time: String,
    val unread: Boolean,
    val pinned: Boolean,
    val photo: Int = 0,
    val photoUri: Uri? = null,
    val photoRevision: Int = 0,
    val protocol: String = "",
    val automated: Boolean = false,
    val members: List<GroupMember> = emptyList(),
    /** A channel or room on a server: the server's account id, for Messages → Communities. */
    val server: String = "",
    /** The newest message's time (epoch millis), for Communities' Recent activity order. */
    val lastAt: Long = 0L,
    /** When it was joined, or its place in the link list for older links (bigger is newer), for Date joined. */
    val joinedAt: Long = 0L,
    /** Muted right now, by itself or its server: "Muted", "Muted until 3:40 PM"…; empty when it isn't (Mutes). */
    val muted: String = "",
    /** A small hint of the account a chat is on, when it isn't the service's first of several (FromAccount.inboxHint). */
    val account: String = "",
    /** An IRC, Matrix, or XMPP chat's connection: "connected", "connecting", "disconnected", or "" for no mark (IrcRules). */
    val connection: String = "",
    /** This chat's connection goes through Tor right now: the onion beside its other marks (TorChat). */
    val tor: Boolean = false,
)

/**
 * A server in Messages → Communities: an IRC network, Matrix account, or XMPP account (ServersScreen). [order] counts
 * up as servers are added; [account] is the address you're signed in as.
 */
internal data class ServerChip @JvmOverloads constructor(val id: String, val name: String, val service: String, val order: Int = 0,
    val account: String = "",
    /** "Muted", "Muted until 3:40 PM"… while the whole server is muted (Mutes); empty when it isn't. */
    val muted: String = "")

internal data class ChatLine @JvmOverloads constructor(
    val id: String,
    val text: String,
    val day: String,
    val outgoing: Boolean,
    val status: String,
    val time: String,
    val author: String? = null,
    val reactionTarget: String? = null,
    val photo: Uri? = null,
    val format: MessageProtocol? = null,
    /** Any non-photo attachment. A null uri means it is still on the server and needs downloading. */
    val attachment: Attachment? = null,
    /** A channel event such as a join, part, or topic change, shown as a line instead of a message. */
    val event: Boolean = false,
    /** Sent or received encrypted by FluidMessages: shows a small lock by the time. */
    val encrypted: Boolean = false,
    /** When a disappearing message goes (epoch millis), or 0: shows a small timer by the time. */
    val expires: Long = 0L,
    /** A channel or room message that names you: shows a small "@ Mentions you" mark (IRC, Matrix). */
    val mention: Boolean = false,
    /** When it was sent or received (epoch millis), or 0 for sample lines: photos in the same minute show as one set. */
    val at: Long = 0L,
) {
    /** Photo or other attachment, as one value for forwarding and previews. */
    val media: Attachment? get() = attachment ?: photo?.let(Attachment::photo)
}

internal data class Palette(val appearance: Appearance) {
    val bg = Color(appearance.canvas)
    private val ui = appearance.uiColors
    val ink = Color(ui.ink())
    val action = Color(ui.action())
    private val controlTint = Color(appearance.controls)
    private val tint = Color(appearance.chrome)
    val toolbar = when (appearance.toolbarFinish) {
        "floating" -> tint.copy(alpha = appearance.chromeOpacity / 100f)
        "tinted" -> tint
        else -> bg
    }
    val toolbarBackground = toolbar.compositeOver(bg)
    val toolbarInk = Color(MessageStyle.textOn(toolbarBackground.toArgb()))
    val inboxAction = coloredActionAgainst(bg)
    val toolbarAction = coloredActionAgainst(toolbarBackground)

    private fun coloredActionAgainst(background: Color): Color {
        val light = maxOf(controlTint.red, controlTint.green, controlTint.blue)
        val dark = minOf(controlTint.red, controlTint.green, controlTint.blue)
        // A toolbar action needs a visible tint and at least 3:1 contrast against its surface.
        if (light - dark >= .10f && contrast(controlTint, background) >= 3f) return controlTint
        val standardBlue = Color(MessageStyle.Swatch.BLUE.color(background.luminance() <= .27f, true))
        if (contrast(standardBlue, background) >= 3f) return standardBlue
        val navy = Color(0xff00346d)
        val ice = Color(0xffc3e6ff)
        return if (contrast(navy, background) > contrast(ice, background)) navy else ice
    }

    private fun contrast(foreground: Color, background: Color): Float {
        val a = foreground.luminance()
        val b = background.luminance()
        return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
    }
    private val darkInk = ui.ink() == android.graphics.Color.WHITE
    /**
     * Secondary text: the familiar secondary label gray (60% of a blue-tinted ink) over whatever canvas the theme has.
     * Increased contrast keeps the theme's own darker gray.
     */
    val muted = if (appearance.contrast) Color(ui.muted()) else if (darkInk) Color(0x99EBEBF5) else Color(0x993C3C43)
    /** Hairlines: the familiar separator, thin and quiet. */
    val edge = if (appearance.contrast) Color(ui.divider()) else if (darkInk) Color(0x99545458) else Color(0x4A3C3C43)
    /** Search fields and round gray buttons: the familiar translucent gray fill. */
    val fill = if (darkInk) Color(0x3D767680) else Color(0x1F767680)
    /** The message field's outline. */
    val fieldEdge = if (appearance.contrast) Color(ui.outline()) else if (darkInk) Color(0xff3a3a3c) else Color(0xffc6c6c8)
    val wash = Color(ui.surface())
    /** Menus and the tapback bar floating over the chat. */
    val raised = Color(ui.raised())
    val incoming = Color(appearance.incoming)
    val sms = Color(appearance.accent)
    val rcs = Color(appearance.rcs)
}

private val swipeShape = RoundedCornerShape(16.dp)

internal class InboxScreen(
    root: LinearLayout,
    prefs: SharedPreferences,
    private val sample: Boolean,
    private val connected: Boolean,
    private val folder: String,
    initialSearch: String,
    private val searchChanged: Consumer<String>,
    private val settings: Runnable,
    private val filters: Consumer<String>,
    private val compose: Runnable,
    private val connect: Runnable,
    private val open: Consumer<String>,
    private val more: Consumer<String>,
    private val details: Consumer<String>,
    /** Sample inbox only: puts every sample conversation back the way it started. */
    private val resetSample: Runnable? = null,
    /** The live inbox only: opens the Calls tab from the bottom tab bar. */
    private val calls: Runnable? = null,
    /** The inbox filter menu (Settings → Messaging → Inbox filters), then Private folder and Quick hide. */
    folders: List<String> = listOf("Inbox", "Archived", "Blocked"),
    /** Missed calls and unread chats for the tab bar's badges. */
    private val counts: TabCounts? = null,
) {
    private var search by mutableStateOf(initialSearch)
    /** The filter menu; it grows a service's filter once that service has chats. */
    var folders by mutableStateOf(folders)
    /** Clears the search field, e.g. after it was used to open hidden chats. */
    fun clearSearch() { search = "" }
    var threads by mutableStateOf(emptyList<ThreadRow>())
    /** The live inbox only: reloads messages, contacts, and accounts from scratch. Shown in the filter menu. */
    var resync: Runnable? = null
    /** Opens the Connections page: every IRC network and Matrix and XMPP account, with a switch. Shown in the filter menu
     * when there is at least one server. */
    var connections by mutableStateOf<Runnable?>(null)
    /** Decoy mode only: holding the title asks for the passcode to show the real inbox. Nothing on screen hints at it. */
    var titleHold: Runnable? = null
    var error by mutableStateOf<String?>(null)
    /** "These look like the same person" (ChatMerges): shown above the chats until you review or dismiss it. */
    var suggestion by mutableStateOf<MergeSuggestion?>(null)
    /** Messages → Chats | Communities shows (the live inbox, not decoy mode or the private folder). */
    var communitiesOffered by mutableStateOf(false)
    /** Communities is the side showing. */
    var showingCommunities by mutableStateOf(false)
    var pickView: Consumer<Boolean>? = null
    /** Servers for Communities: each IRC network, Matrix account, and XMPP account. */
    var servers by mutableStateOf(emptyList<ServerChip>())
    /** Channels and rooms for Communities, each with its server. */
    var communityRows by mutableStateOf(emptyList<ThreadRow>())
    var communitySort by mutableStateOf(Communities.Sort.RECENT)
    var sortChanged: Consumer<String>? = null
    /** "join", "browse", "details", or "add", with the server's account id. */
    var serverAction: BiConsumer<String, String>? = null
    /** Inside the open private folder: the filter applied to its chats, and the filters the menu offers there. */
    var privateFilter by mutableStateOf<String?>(null)
    var privateFilters by mutableStateOf(emptyList<String>())
    var pickPrivateFilter: Consumer<String>? = null
    /** Swipe actions on chat rows: ("read" | "pin" | "mute" | "archive", the row's id); set by the live inbox. */
    var swipe by mutableStateOf<BiConsumer<String, String>?>(null)
    /** Whether a row was marked unread by hand, so its swipe says Read (the same choice as its menu). */
    var markedUnread: java.util.function.Predicate<String>? = null

    init {
        mount(root, prefs) { palette ->
            val dock = palette.appearance.searchPosition == "bottom"
            // Read-only when every chat service is off: no compose button, and a note saying why.
            val canSend = sample || MessageProtocol.anyEnabled(prefs)
            val motion = rememberMotionOn(palette.appearance.speed)
            val editSearch: (String) -> Unit = {
                search = it
                searchChanged.accept(it)
            }
            val inCommunities = communitiesOffered && showingCommunities && (sample || connected)
            val title = if (inCommunities) "Communities" else if (folder == "Inbox") "Messages" else privateFilter?.takeIf { it != "Inbox" } ?: folder
            val communityUnread = if (Communities.show(prefs)) 0 else counts?.communities ?: 0
            fun pickSide(side: Boolean) {
                showingCommunities = side
                pickView?.accept(side)
            }
            val holdTitle = titleHold?.let { hold -> Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { hold.run() }) } } ?: Modifier
            // The large title folds up into the bar as the list scrolls, and comes back when the list is pulled to the top.
            val titleHeight = remember { floatArrayOf(0f) }
            val fold = remember { mutableFloatStateOf(0f) }
            val searching = remember { booleanArrayOf(false) }
            searching[0] = search.isNotEmpty()
            LaunchedEffect(search.isNotEmpty()) { if (search.isNotEmpty()) fold.floatValue = 0f }
            val folding = remember {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        // While searching, the field stays put under the title.
                        if (available.y >= 0f || titleHeight[0] <= 0f || searching[0]) return Offset.Zero
                        val take = minOf(-available.y, titleHeight[0] - fold.floatValue)
                        if (take <= 0f) return Offset.Zero
                        fold.floatValue += take
                        return Offset(0f, -take)
                    }
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (available.y <= 0f || fold.floatValue <= 0f) return Offset.Zero
                        val give = minOf(available.y, fold.floatValue)
                        fold.floatValue -= give
                        return Offset(0f, give)
                    }
                }
            }
            fun folded() = if (titleHeight[0] > 0f) (fold.floatValue / titleHeight[0]).coerceIn(0f, 1f) else 0f
            Column(Modifier.fillMaxSize().background(palette.bg).nestedScroll(folding)) {
                // The bar: Settings where the familiar Edit sits, the small title once the big one folds away, and
                // Compose and the filters at the upper trailing edge.
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp)) {
                    Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                        ActionIcon("Settings", Glyph.Settings, palette.inboxAction) { settings.run() }
                    }
                    Text(title, Modifier.align(Alignment.Center).padding(horizontal = 104.dp)
                        .graphicsLayer { alpha = ((folded() - .6f) / .4f).coerceIn(0f, 1f) }.then(holdTitle),
                        style = AppleText.headline, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                        if (sample) {
                            TextButton(onClick = { compose.run() }) { Text("My inbox", style = AppleText.body, color = palette.inboxAction) }
                        } else if (connected && canSend && !dock) {
                            ActionIcon("Compose", Glyph.Compose, palette.inboxAction) { compose.run() }
                        }
                        if (connected || sample) {
                            var expanded by remember { mutableStateOf(false) }
                            Box {
                                ActionIcon("Filters", Glyph.Filter, palette.inboxAction) { expanded = true }
                                // Unread in Communities while Chats shows: a small dot on the filters, where Communities is.
                                if (communitiesOffered && !inCommunities && communityUnread > 0) Box(Modifier.align(Alignment.TopEnd)
                                    .padding(top = 9.dp, end = 8.dp).size(9.dp).background(palette.inboxAction, CircleShape))
                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, shape = RoundedCornerShape(14.dp)) {
                                    // Chats | Communities: the phone has no room for a third tab, so Communities lives here.
                                    if (communitiesOffered && (sample || connected)) {
                                        for (side in listOf(false, true)) {
                                            val label = if (side) "Communities" else "Chats"
                                            val count = if (side) communityUnread else 0
                                            DropdownMenuItem(
                                                text = { Text(label + if (count > 0) "  ·  ${TabBadges.label(count)} unread" else "") },
                                                modifier = Modifier.semantics { contentDescription = label + if (count > 0) ", $count unread" else "" },
                                                trailingIcon = if (side == inCommunities) ({ Text("✓", color = palette.inboxAction) }) else null,
                                                onClick = { expanded = false; if (side != inCommunities) pickSide(side) },
                                            )
                                        }
                                        HorizontalDivider()
                                    }
                                    // Inside the open private folder, its own filters come first; any other filter leaves it.
                                    privateFilter?.let { current ->
                                        Text("In the private folder", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                            color = palette.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        for (option in privateFilters) {
                                            DropdownMenuItem(
                                                text = { Text(if (option == "Inbox") "All private chats" else option) },
                                                trailingIcon = if (option == current) ({ Text("✓", color = palette.inboxAction) }) else null,
                                                onClick = { expanded = false; pickPrivateFilter?.accept(option) },
                                            )
                                        }
                                        HorizontalDivider()
                                    }
                                    for (option in folders) {
                                        DropdownMenuItem(
                                            text = { Text(option) },
                                            trailingIcon = if (option == folder && privateFilter == null) ({ Text("✓", color = palette.inboxAction) }) else null,
                                            onClick = { expanded = false; filters.accept(option) },
                                        )
                                    }
                                    connections?.let { action ->
                                        HorizontalDivider()
                                        DropdownMenuItem(text = { Text("Connections") }, leadingIcon = {
                                            DrawGlyph(Glyph.Plug, palette.inboxAction, Modifier.size(18.dp))
                                        }, onClick = { expanded = false; action.run() })
                                    }
                                    resync?.let { action ->
                                        HorizontalDivider()
                                        DropdownMenuItem(text = { Text("Resync") }, onClick = { expanded = false; action.run() })
                                    }
                                    if (sample && resetSample != null) {
                                        HorizontalDivider()
                                        DropdownMenuItem(text = { Text("Reset sample inbox") }, onClick = { expanded = false; resetSample.run() })
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.graphicsLayer { alpha = if (folded() > .97f) 1f else 0f }, thickness = .5.dp, color = palette.edge)
                Column(Modifier.padding(horizontal = 16.dp)) {
                    // The large title and its notes, folding with the list.
                    Box(Modifier.clipToBounds().layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        titleHeight[0] = placeable.height.toFloat()
                        val shown = (placeable.height - fold.floatValue).roundToInt().coerceIn(0, placeable.height)
                        layout(placeable.width, shown) { placeable.placeRelative(0, shown - placeable.height) }
                    }.graphicsLayer { alpha = (1f - folded() * 1.35f).coerceIn(0f, 1f) }) {
                        Column {
                            Text(title, holdTitle, style = AppleText.largeTitle, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (privateFilter.let { it != null && it != "Inbox" }) Text("Private folder", Modifier.padding(top = 2.dp),
                                style = AppleText.subheadline, color = palette.muted)
                            if (connected && !canSend) Text("Read-only · sending is off in Settings → Chat services",
                                Modifier.padding(top = 2.dp, bottom = 4.dp), style = AppleText.subheadline, color = palette.muted)
                            // The familiar order: the large title, then search, then the list. Both fold away as it scrolls.
                            if (!dock && (sample || connected)) SearchBox(search, palette,
                                placeholder = if (inCommunities) "Search communities" else "Search", change = editSearch)
                        }
                    }
                    if (!sample) NearbyOnlyBanner(prefs, palette.ink, palette.muted, palette.action)
                }
                if (!sample && !connected) {
                    WelcomeCard(palette, connect, compose)
                } else {
                    // The tab bar floats over the list's end, translucent, the way a familiar tab bar does.
                    val tabRoom = if (calls != null) TAB_BAR_HEIGHT else 0
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (communitiesOffered && showingCommunities) {
                            val showTags = remember(communityRows) { DisplayRules.showTags(prefs, communityRows) }
                            CommunitiesList(prefs, palette, servers, communityRows, communitySort, search, showTags, (if (dock) 87 else 16) + tabRoom,
                                CommunityActions({ open.accept(it) }, { details.accept(it) }, { more.accept(it) },
                                    { action, id -> serverAction?.accept(action, id) },
                                    { choice -> communitySort = choice; sortChanged?.accept(choice.id) }))
                        } else if (threads.isEmpty()) {
                            Text(
                                error ?: if (search.isNotEmpty()) "No matches for “$search”"
                                    else if (folder == TabBadges.UNREAD_FOLDER) "No unread conversations"
                                    else if (folder == "Favorites") "No chats with favorites yet. Star people in Phone → Contacts to see their chats here."
                                    else if (privateFilter != null && privateFilter != "Inbox") "No ${privateFilter!!.lowercase()} in the private folder"
                                    else if (folder != "Inbox" && InboxFilters.byLabel(folder) != null) "Nothing in $folder"
                                    else "No conversations yet",
                                Modifier.padding(horizontal = 22.dp, vertical = 28.dp),
                                color = palette.muted,
                                fontSize = 16.sp,
                            )
                        } else {
                            val showTags = remember(threads) { DisplayRules.showTags(prefs, threads) }
                            val listState = rememberLazyListState()
                            val stretch = rememberInboxOverscroll(palette.appearance.speed)
                            val act = swipe
                            val unreadFill = accessibleBubbleFill(palette.inboxAction)
                            val pinFill = accessibleBubbleFill(Color(MessageStyle.Swatch.ORANGE.color(palette.appearance.dark, false)))
                            val muteFill = accessibleBubbleFill(Color(MessageStyle.Swatch.INDIGO.color(palette.appearance.dark, false)))
                            val archiveFill = accessibleBubbleFill(Color(MessageStyle.Swatch.PURPLE.color(palette.appearance.dark, false)))
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().elasticWhenShort(stretch, listState),
                                state = listState,
                                contentPadding = PaddingValues(top = 6.dp, bottom = (if (dock) 87 else 16).dp + tabRoom.dp),
                                overscrollEffect = stretch,
                            ) {
                                suggestion?.let { offer -> item(key = "merge-suggestion") {
                                    Box(Modifier.padding(horizontal = 14.dp)) { MergeSuggestionCard(offer, palette) }
                                } }
                                // The Messages look: pinned chats as circles above the list (not while searching).
                                val pins = if (search.isEmpty()) threads.filter { it.pinned }.take(9) else emptyList()
                                if (pins.isNotEmpty()) item(key = "pinned") {
                                    PinnedCircles(pins, palette, { open.accept(it) }, if (sample) null else ({ id -> more.accept(id) }))
                                }
                                val listed = if (pins.isEmpty()) threads else threads.filterNot { pin -> pins.any { it.id == pin.id } }
                                itemsIndexed(listed, key = { _, thread -> thread.id }) { index, thread ->
                                    // Swipe right for Unread and Pin, left for Archive and Mute: the same choices as the row's menu.
                                    val leading = if (act == null) emptyList() else listOf(
                                        SwipeAction(if (markedUnread?.test(thread.id) == true) "Read" else "Unread", Glyph.Unread, unreadFill) { act.accept(thread.id, "read") },
                                        SwipeAction(if (thread.pinned) "Unpin" else "Pin", Glyph.Pushpin, pinFill) { act.accept(thread.id, "pin") })
                                    val trailing = if (act == null) emptyList() else listOf(
                                        SwipeAction(if (folder == "Archived") "Unarchive" else "Archive", Glyph.Archive, archiveFill) { act.accept(thread.id, "archive") },
                                        SwipeAction(if (thread.muted.isNotEmpty()) "Unmute" else "Mute", Glyph.Muted, muteFill) { act.accept(thread.id, "mute") })
                                    Box(Modifier.elasticRow(stretch, listState, index)) {
                                        SwipeActionsBox(leading, trailing, motion) {
                                            ConversationRow(thread, palette, showTags, { open.accept(thread.id) }, { details.accept(thread.id) },
                                                if (sample) null else ({ more.accept(thread.id) }))
                                        }
                                    }
                                }
                                // The sample inbox says what it is at the end of the list, with Reset (also in the filters).
                                if (sample) item(key = "sample-note") {
                                    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("Sample inbox · fictional people", style = AppleText.footnote, color = palette.muted)
                                        if (resetSample != null) TextButton(onClick = { resetSample.run() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                            Text("Reset", style = AppleText.footnote, color = palette.action)
                                        }
                                    }
                                }
                            }
                        }
                        if (dock) {
                            val dockColor = if (palette.appearance.toolbarFinish == "plain") palette.bg else palette.toolbar
                            Surface(
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = tabRoom.dp).padding(horizontal = 18.dp, vertical = 10.dp),
                                color = dockColor,
                                shape = RoundedCornerShape(27.dp),
                                border = BorderStroke(1.dp, palette.edge),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) {
                                        SearchBox(search, palette, inDock = true,
                                            placeholder = if (inCommunities) "Search communities" else "Search", change = editSearch)
                                    }
                                    if (connected && canSend) ActionIcon("Compose", Glyph.Compose, palette.toolbarAction) { compose.run() }
                                }
                            }
                        }
                        calls?.let { Box(Modifier.align(Alignment.BottomCenter)) { MainTabBar(palette, false, it, {}, counts) } }
                    }
                }
                if (!sample && !connected) calls?.let { MainTabBar(palette, false, it, {}, counts) }
            }
        }
    }
}

@Composable
private fun WelcomeCard(palette: Palette, connect: Runnable, sample: Runnable) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 22.dp).fillMaxWidth()
            .background(palette.wash, RoundedCornerShape(14.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Avatar("F", "FluidMessages", 44)
        Text("Set up your inbox", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("Texting is off. Turn it on to see and send your texts here, or add a chat account in Settings.",
            color = palette.muted, style = MaterialTheme.typography.bodyLarge)
        AppButton(onClick = connect::run) { Text("Turn on texting") }
        TextButton(onClick = sample::run) { Text("Open sample inbox") }
    }
}

/** The rounded gray search field under the large title (or in the bottom dock). */
@Composable
internal fun SearchBox(search: String, palette: Palette, inDock: Boolean = false, placeholder: String = "Search", change: (String) -> Unit) {
    val ink = if (inDock) palette.toolbarInk else palette.ink
    val muted = if (inDock) ink.copy(alpha = .70f) else palette.muted
    BasicTextField(
        value = search,
        onValueChange = change,
        singleLine = true,
        textStyle = AppleText.body.copy(color = ink),
        cursorBrush = SolidColor(palette.action),
        modifier = Modifier.fillMaxWidth().padding(top = if (inDock) 0.dp else 6.dp, bottom = if (inDock) 0.dp else 6.dp)
            .semantics { contentDescription = if (placeholder == "Search") "Search messages" else placeholder },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (inDock) 50.dp else ios(36))
                    .background(if (inDock) Color.Transparent else palette.fill, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DrawGlyph(Glyph.Search, muted, Modifier.size(17.dp), weight = 1.1f)
                Box(Modifier.weight(1f)) {
                    if (search.isEmpty()) Text(placeholder, style = AppleText.body, color = muted, maxLines = 1)
                    inner()
                }
                if (search.isNotEmpty()) Box(Modifier.size(22.dp).clip(CircleShape).background(muted.copy(alpha = .55f))
                    .clickable(onClickLabel = "Clear search") { change("") }
                    .semantics { contentDescription = "Clear search" }, contentAlignment = Alignment.Center) {
                    DrawGlyph(Glyph.Close, palette.bg, Modifier.size(14.dp))
                }
            }
        },
    )
}

/** A row's services as quiet gray words, "RCS · Matrix", with automated texts called Automated. */
internal fun protocolTagText(thread: ThreadRow): String =
    thread.protocol.ifBlank { "SMS" }.split(" · ").joinToString(" · ") { label ->
        val format = MessageProtocol.values().firstOrNull { it.label == label }
        if (thread.automated && (format == null || format == MessageProtocol.SMS || format == MessageProtocol.MMS)) "Automated" else label
    }

/**
 * The one service a row's preview names: the newest message's (the first listed), so the preview stays one quiet line
 * like a familiar inbox. Every service still shows in the row's spoken label and the chat's details.
 */
internal fun previewTagText(thread: ThreadRow): String = protocolTagText(thread).substringBefore(" · ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationRow(thread: ThreadRow, palette: Palette, showProtocol: Boolean, open: () -> Unit, details: () -> Unit, menu: (() -> Unit)?) {
    val height = when (palette.appearance.density) {
        "compact" -> ios(60)
        "roomy" -> ios(90)
        else -> ios(76)
    }
    // A familiar inbox's 40-point photos, scaled to this screen.
    val photo = (when (palette.appearance.density) {
        "compact" -> 36
        "roomy" -> 52
        else -> 40
    } * appleScale).roundToInt()
    // Two preview lines, always, so every row is the same height (one when compact).
    val lines = if (palette.appearance.density == "compact") 1 else 2
    // Opaque, so the swipe buttons stay hidden behind the row until it moves.
    Column(Modifier.background(palette.bg)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = height)
                .combinedClickable(onClick = open, onLongClick = menu)
                .semantics { if (showProtocol) stateDescription = protocolTagText(thread) }
                .padding(start = 0.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                if (thread.unread) Box(Modifier.size(10.dp).background(palette.inboxAction, CircleShape))
            }
            Box(Modifier.clip(CircleShape).clickable(onClick = details).semantics {
                contentDescription = "Contact info for ${thread.name}"
            }) {
                if (thread.members.size > 1 && thread.photo == 0 && thread.photoUri == null)
                    GroupAvatar(thread.members, photo, palette.bg)
                else Avatar(thread.initials, thread.name, photo, thread.photo, thread.photoUri, thread.photoRevision)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            thread.name, Modifier.weight(1f, fill = false), style = AppleText.headline, color = palette.ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        // The chat's marks sit by its name: connection, Tor, muted, and which account.
                        if (thread.connection.isNotEmpty()) ConnectionMark(thread.connection, palette.appearance, palette.muted)
                        if (thread.tor) TorMark(palette.appearance.dark)
                        if (thread.muted.isNotEmpty()) MutedMark(thread.muted, palette.muted)
                        if (thread.account.isNotEmpty()) AccountHint(thread.account, palette.muted)
                    }
                    Text(if (thread.pinned) "Pinned · ${thread.time}" else thread.time, Modifier.padding(start = 8.dp),
                        style = AppleText.subheadline, color = palette.muted, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    DrawGlyph(Glyph.Forward, palette.muted, Modifier.size(width = 10.dp, height = 15.dp), weight = 1.1f)
                }
                val preview = remember(thread.preview, thread.protocol, thread.automated, showProtocol) {
                    androidx.compose.ui.text.buildAnnotatedString {
                        // At most one service, in the same gray as the preview.
                        if (showProtocol) {
                            append(previewTagText(thread))
                            if (thread.preview.isNotEmpty()) append(" · ")
                        }
                        append(thread.preview)
                    }
                }
                Text(preview, Modifier.padding(top = 1.dp), style = AppleText.subheadline, color = palette.muted,
                    maxLines = lines, minLines = lines, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(Modifier.padding(start = (32 + photo).dp), thickness = .5.dp, color = palette.edge)
    }
}

internal class ConversationScreen @JvmOverloads constructor(
    root: LinearLayout,
    prefs: SharedPreferences,
    profile: ChatProfile,
    private val name: String,
    private val initials: String,
    private val transport: String,
    private val sample: Boolean,
    private val senderStyle: SenderStyle,
    initialSim: String?,
    private val back: Runnable,
    private val details: Runnable,
    private val more: Runnable?,
    private val chooseSim: Runnable?,
    private val forward: BiConsumer<String, Attachment?>,
    private val delete: Consumer<ChatLine>,
    private val send: java.util.function.Predicate<String>?,
    private val sampleMembers: List<String>,
    private val sendSample: SampleSend?,
    private val photo: Int,
    private val photoUri: Uri? = null,
    private val routing: ChatRouting? = null,
    private val groupMembers: List<GroupMember> = emptyList(),
    private val download: Consumer<ChatLine>? = null,
    /** Removes a failed outgoing message without asking, after it is resent or moved back into the composer. */
    private val removeFailed: Consumer<ChatLine>? = null,
) {
    var draft by mutableStateOf("")
    /** Keeps the unsent draft for this chat (Drafts); set by the live chat. Called shortly after typing stops and on leaving. */
    var saveDraft: Consumer<String>? = null
    /** Whether a message's author (null in a one-to-one chat) is a saved contact (LinkLoading.savedSenders); set by the live chat. */
    var savedSender: java.util.function.Predicate<String?>? = null
    /** Messages whose "Tap to load preview" was tapped while this chat is open. */
    private val loadedRemote = mutableStateMapOf<String, Boolean>()
    /** "Muted until 3:40 PM" and the like while this chat or its server is muted (Mutes); empty when it isn't. */
    var muted by mutableStateOf("")
    /** Opens the mute page from the header's mark: how long, or Unmute. */
    var openMute: Runnable? = null
    /**
     * Mark unread from here, in a message's menu: that message and everything the other person sent after it count as
     * unread again, and the chat shows its unread dot in the inbox; set by the live chat.
     */
    var markUnread: Consumer<ChatLine>? = null
    var draftAttachment by mutableStateOf<Attachment?>(null)
    /** Several photos or videos picked at once (DraftBatch), sent one message each, in order. */
    var draftBatch by mutableStateOf<List<Attachment>>(emptyList())
    /** Forward on a set of photos and videos: every item goes into the next chat's row at once; set by the chat. */
    var forwardSet: java.util.function.BiConsumer<String, List<Attachment>>? = null
    /** Delete for me on a set: asks once, then deletes every item; set by the chat. */
    var deleteSet: Consumer<List<ChatLine>>? = null
    /** Opens Settings → GIFs and stickers from the picker; set by the live chat. */
    var openGifSettings: Runnable? = null
    /** Opens Quick setup, from the reason shown while Only send encrypted messages keeps this chat from sending. */
    var openQuickSetup: Runnable? = null
    fun setDraftPhoto(uri: Uri?) { draftAttachment = uri?.let(Attachment::photo) }
    private var sendVia by mutableStateOf<MessageProtocol?>(null)
    private var replyTo by mutableStateOf<ChatLine?>(null)
    private val exactTimes = prefs.getBoolean("exactTimes", false)
    var sim by mutableStateOf(initialSim)
    var lines by mutableStateOf(emptyList<ChatLine>())
    var animatedId by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    /** "irc", "matrix", or "xmpp" in those chats, for the "/" hints above the message box (ChatCommands); "" elsewhere. */
    var commandFamily by mutableStateOf("")
    /** The network account whose connection shows "Disconnected · Reconnect" in this chat (ChatExtras); "" for none. */
    var connectionAccount by mutableStateOf("")
    /** This chat, for the onion in the top bar while its connection goes through Tor (TorChat); null for none. */
    var torChat by mutableStateOf<TorChat.Ref?>(null)
    /** /help's page for this chat's service, while it's open. */
    var helpFamily by mutableStateOf<String?>(null)
    /** Accept, Delete, Block, and Block and report spam, while this chat is a message request (MessageRequests). */
    var request by mutableStateOf<RequestBar?>(null)
    /** The NickServ card's Identify in an IRC chat (NickServ.kt); null elsewhere and in the sample inbox. */
    var nickServ by mutableStateOf<NickServIdentify?>(null)
    /** Whether this IRC account has a NickServ password saved, your nick on it, and whether this is NickServ's own chat. */
    var nickServSaved by mutableStateOf(false)
    var nickServNick by mutableStateOf("")
    var nickServChat by mutableStateOf(false)
    /** IRC: what a channel or the server chat is, in one line at the top (IrcIntro); null for none. Got it calls [ircIntroSeen]. */
    var ircIntro by mutableStateOf<String?>(null)
    var ircIntroSeen by mutableStateOf<Runnable?>(null)
    /** The inbox's unread count, beside the back chevron (TabCounts); set by the chat. */
    var counts by mutableStateOf<TabCounts?>(null)
    /** A voice call to this chat, in the top bar; null where there's none. */
    var call by mutableStateOf<Runnable?>(null)
    /** A video call to this chat, in the top bar; null where there's none. */
    var videoCall by mutableStateOf<Runnable?>(null)

    init {
        mount(root, prefs, profile) { palette ->
            val active = routing?.active ?: MessageProtocol.parse(transport)
            // What the composer sends with. RCS always offers SMS as the fallback in the same conversation.
            val sendOptions = routing?.formats.orEmpty().flatMap {
                if (it == MessageProtocol.RCS && MessageProtocol.SMS !in routing!!.formats) listOf(it, MessageProtocol.SMS) else listOf(it)
            }
            val via = sendVia?.takeIf { it in sendOptions } ?: routing?.preferredVia?.takeIf { it in sendOptions } ?: active
            // Only send encrypted messages (QuickSetup): this chat's lock, or the other route's usual one, decides.
            val encryptedOnly = if (sample || routing == null) "" else QuickSetup.sendRefused(QuickSetup.encryptedOnly(prefs), via,
                if (via == active) routing.encryption ?: via.transport().capabilities.encryption else via.transport().capabilities.encryption)
            val blocked = via.disabledReason(prefs).ifEmpty { if (via == active) routing?.unavailable.orEmpty() else "" }.ifEmpty { encryptedOnly }
            fun styleColor(format: MessageProtocol) = if (routing != null && senderStyle != SenderStyle.AUTOMATED)
                format.tint(palette.appearance) else when (senderStyle) {
                SenderStyle.AUTOMATED -> Color(palette.appearance.automated)
                SenderStyle.RCS -> palette.rcs
                SenderStyle.SMS -> palette.sms
            }
            val activeColor = profile.outgoing()?.let { Color(it) } ?: styleColor(active)
            val sendColor = if (via == active) activeColor else styleColor(via)
            var viaMenu by remember { mutableStateOf(false) }
            var fromInfo by remember { mutableStateOf(false) }
            fun chooseVia(next: MessageProtocol) {
                viaMenu = false
                // Within one conversation (combined, or RCS falling back to SMS) only the next send changes.
                if (routing?.combined == true || next.family() == active.family()) sendVia = next
                else routing?.switch?.accept(next)
            }
            val receiveColor = palette.incoming
            var sendAs by remember { mutableStateOf<String?>(null) }
            val group = sampleMembers.size > 1 || groupMembers.size > 1
            val context = LocalContext.current
            // Locations and contact cards work on every protocol; other files need a protocol that carries files.
            val filesAllowed = sample || if (via == active) routing?.attachments == true else via.transport().capabilities.attachments
            val sources = AttachmentSource.entries.filter { (filesAllowed || !it.needsFiles) &&
                (it != AttachmentSource.GIF || GifSettings.gifsOn(prefs)) && (it != AttachmentSource.STICKER || GifSettings.stickersOn(prefs)) &&
                (it != AttachmentSource.GAMES || FunSettings.games(prefs)) && (it != AttachmentSource.RANDOM || FunSettings.random(prefs)) &&
                (it != AttachmentSource.EFFECT || FunSettings.effects(prefs)) }
            var sheet by remember { mutableStateOf(false) }
            var moneyDialog by remember { mutableStateOf(false) }
            var gifSheet by remember { mutableStateOf<Boolean?>(null) }
            var pollDialog by remember { mutableStateOf(false) }
            var eventDialog by remember { mutableStateOf(false) }
            var gamesDialog by remember { mutableStateOf(false) }
            var effectsDialog by remember { mutableStateOf(false) }
            // An effect picked from + waits here until the next message is sent; it can be changed or removed.
            var pendingEffect by remember { mutableStateOf<MessageEffect?>(null) }
            var randomDialog by remember { mutableStateOf(false) }
            var editing by remember { mutableStateOf<Uri?>(null) }
            // Which waiting photo the editor is changing, when it was opened from the row of several.
            var editingIndex by remember { mutableStateOf<Int?>(null) }
            var watching by remember { mutableStateOf<Attachment?>(null) }
            val pickToEdit = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) editing = uri }
            var notice by remember { mutableStateOf<String?>(null) }
            var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
            var cameraTarget by remember { mutableStateOf<Uri?>(null) }
            fun attach(uri: Uri?, kind: AttachmentKind? = null) {
                if (uri == null) return
                val item = runCatching { Attachment.describe(context, uri, kind) }.getOrNull() ?: return
                // With several photos waiting, another photo or video joins them.
                if (draftBatch.isNotEmpty() && (item.kind == AttachmentKind.PHOTO || item.kind == AttachmentKind.VIDEO)) {
                    if (draftBatch.size >= PHOTO_BATCH_MAX) notice = "You can send up to $PHOTO_BATCH_MAX at a time."
                    else draftBatch = draftBatch + item
                } else draftAttachment = item
            }
            fun addPicked(uris: List<Uri>) {
                if (uris.isEmpty()) return
                // One photo works as it always has; several wait in a row above the message box.
                if (uris.size == 1 && draftBatch.isEmpty()) { attach(uris[0]); return }
                val single = draftAttachment?.takeIf { draftBatch.isEmpty() && (it.kind == AttachmentKind.PHOTO || it.kind == AttachmentKind.VIDEO) }
                val picked = uris.mapNotNull { runCatching { Attachment.describe(context, it, null) }.getOrNull() }
                val all = (draftBatch.ifEmpty { listOfNotNull(single) } + picked).distinctBy { it.uri ?: it }
                draftBatch = all.take(PHOTO_BATCH_MAX)
                draftAttachment = null
                notice = if (all.size > PHOTO_BATCH_MAX) "You can send up to $PHOTO_BATCH_MAX at a time." else null
            }
            val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PHOTO_BATCH_MAX)) { addPicked(it) }
            val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
                if (taken) attach(cameraTarget, AttachmentKind.PHOTO)
            }
            val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { attach(it) }
            val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { picked ->
                if (picked != null) draftAttachment = runCatching { AttachmentFiles.contactCard(context, picked) }
                    .onFailure { notice = "Couldn’t read that contact." }.getOrNull()
            }
            fun findLocation() {
                notice = "Finding your location…"
                AttachmentFiles.currentLocation(context) { fix ->
                    if (fix == null) notice = "Location isn’t available. Turn on Location in Android settings and try again."
                    else { notice = null; draftAttachment = Attachment.location(fix.latitude, fix.longitude) }
                }
            }
            val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                if (it.values.any { granted -> granted }) findLocation() else notice = "Allow location access to share where you are."
            }
            fun startRecording() {
                val next = VoiceRecorder(context)
                runCatching { next.start() }.onSuccess { recorder = next }
                    .onFailure { notice = "Couldn’t start recording." }
            }
            val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                if (it) startRecording() else notice = "Allow microphone access to record voice messages."
            }
            fun choose(source: AttachmentSource) {
                sheet = false
                when (source) {
                    AttachmentSource.GALLERY -> gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    AttachmentSource.CAMERA -> {
                        cameraTarget = AttachmentFiles.uri(context, AttachmentFiles.scratch(context, "jpg"))
                        runCatching { camera.launch(cameraTarget!!) }.onFailure { notice = "No camera app is available." }
                    }
                    AttachmentSource.DOCUMENT -> document.launch(arrayOf("*/*"))
                    AttachmentSource.MONEY -> moneyDialog = true
                    AttachmentSource.GIF -> gifSheet = false
                    AttachmentSource.STICKER -> gifSheet = true
                    AttachmentSource.POLL -> pollDialog = true
                    AttachmentSource.EVENT -> eventDialog = true
                    AttachmentSource.GAMES -> gamesDialog = true
                    AttachmentSource.EFFECT -> effectsDialog = true
                    AttachmentSource.RANDOM -> randomDialog = true
                    AttachmentSource.EDIT -> pickToEdit.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    AttachmentSource.AUDIO -> document.launch(arrayOf("audio/*"))
                    AttachmentSource.CONTACT -> runCatching { contactPicker.launch(null) }.onFailure { notice = "No contacts app is available." }
                    AttachmentSource.LOCATION -> if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(
                            android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) findLocation()
                        else locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }
            fun submit(text: String, relation: MessageRelation? = null, attachment: Attachment? = null): Boolean {
                if (blocked.isNotEmpty()) {
                    error = blocked
                    return false
                }
                return sendSample?.send(text, sendAs, relation, attachment, via)
                    ?: send?.test(OutgoingMessage(name, emptyList(), text, attachment, -1, relation).fallbackBody()) ?: false
            }
            DisposableEffect(Unit) { onDispose { recorder?.cancel() } }
            LaunchedEffect(draft) { kotlinx.coroutines.delay(500); saveDraft?.accept(draft) }
            DisposableEffect(Unit) { onDispose { saveDraft?.accept(draft) } }
            val ircMode = active == MessageProtocol.IRC && routing?.combined != true
            val messages = remember(lines) { foldSmsReactions(lines) }
            // NickServ's identify notices fold into one card each in IRC chats (NickServ.kt); the rest show as usual.
            val nickServCards = remember(messages, ircMode, nickServChat) {
                if (!ircMode) emptyMap() else NickServRules.fold(messages.map { NickServRules.Heard(it.line.id, it.line.author, it.line.text,
                    !it.line.outgoing, it.line.event || it.line.media != null) }, nickServChat).associateBy { it.first }
            }
            val nickServFolded = remember(nickServCards) { nickServCards.values.flatMap { (it.first + 1)..it.last }.toSet() }
            // Photos and videos from the same person in the same minute show as one set (MediaSets.kt), unless opened one by one.
            val openedSets = remember { mutableStateListOf<String>() }
            val allSets = remember(messages) { mediaSets(messages.map { it.line }) }
            val mediaSets = remember(allSets, openedSets.toList()) { allSets.filterKeys { messages[it].line.id !in openedSets } }
            // Each item of a set shown one by one, mapped to its set's first message: Show as a set puts it back.
            val openedItems = remember(allSets, openedSets.toList()) {
                allSets.filterKeys { messages[it].line.id in openedSets }.flatMap { (start, items) -> items.map { it to messages[start].line.id } }.toMap()
            }
            val inSet = remember(mediaSets) { mediaSets.values.flatMap { it.drop(1) }.toSet() }
            val chatInfo = remember(name, active) { ChatInfo(name, active) }
            val currentSubmit by rememberUpdatedState<(String) -> Boolean>({ text -> submit(text) })
            val previewsOn = remember { GifSettings.linkPreviews(prefs) }
            val picturesOn = remember { GifSettings.autoPictures(prefs) }
            val rich = remember(lines, blocked) {
                richContext(lines, if (blocked.isEmpty()) ({ text -> currentSubmit(text); Unit }) else null, previewsOn, picturesOn,
                    FunSettings.games(prefs), FunSettings.random(prefs),
                    // Links from people who aren't saved contacts wait for a tap before the phone contacts their website.
                    loadsRemote = { line -> loadedRemote[line.id] == true ||
                        LinkLoading.auto(line.outgoing, savedSender?.test(line.author) == true, sample) },
                    allowRemote = { line -> loadedRemote[line.id] = true })
            }
            val headerMembers = remember(groupMembers, sampleMembers) {
                groupMembers.ifEmpty { sampleMembers.map { GroupMember(it) } }
            }
            val memberByName = remember(headerMembers) { headerMembers.associateBy { it.name } }
            val avatarSlot = if (group) ios(36) else 0.dp
            val composerFocus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(replyTo?.id) {
                if (replyTo != null) {
                    composerFocus.requestFocus()
                    keyboard?.show()
                }
            }
            var screenEffect by remember { mutableStateOf<Pair<MessageEffect, Long>?>(null) }
            var reactionEffect by remember { mutableStateOf<ReactionShow?>(null) }
            // Press and hold: the held bubble lifts over the blurred chat (MessagesLook). Swipe left: every message's time.
            val focusLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
            val focus = remember(focusLayer) { BubbleFocusState(focusLayer) }
            val reveal = remember { TimeReveal() }
            val motion = rememberMotionOn(palette.appearance.speed)
            val blurMax = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
            LaunchedEffect(messages.size) { focus.request = null }
            Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBubbleFocus provides focus, LocalTimeReveal provides reveal,
                LocalEditPicture provides (if (filesAllowed) { uri: Uri -> editing = uri } else null),
                LocalScreenEffect provides { effect: MessageEffect -> screenEffect = effect to System.nanoTime() },
                LocalReactionEffect provides { animation: ReactionAnimation, anchor: androidx.compose.ui.geometry.Offset ->
                    reactionEffect = ReactionShow(animation, anchor, System.nanoTime()) }) {
            WallpaperSurface(palette.appearance.wallpaper, palette.bg, Modifier.fillMaxSize().graphicsLayer {
                val radius = focus.progress * blurMax
                renderEffect = if (radius > .5f) androidx.compose.ui.graphics.BlurEffect(radius, radius,
                    androidx.compose.ui.graphics.TileMode.Decal) else null
            }) {
                Column(Modifier.fillMaxSize()) {
                    // This chat's server connection, for the header's mark and the bar under it (ChatExtras).
                    val connection = rememberConnectionNow(connectionAccount)
                    val torNow = rememberTorNow(torChat)
                    val floating = palette.appearance.toolbarFinish == "floating"
                    val chromeInk = palette.toolbarInk
                    val list = rememberLazyListState()
                    var headerHeight by remember { mutableIntStateOf(0) }
                    // What used to sit under the name (service, members, lock, muted, connection, Tor) is a quiet line at
                    // the top of the conversation instead, the way a familiar messages app names the service there.
                    val mode = when {
                        sample && group -> "Sample group · ${sampleMembers.size + 1} members"
                        group -> "${groupMembers.size + 1} members · ${active.label}" + routing?.account.orEmpty().let { if (it.isEmpty()) "" else " · $it" }
                        sample -> "Sample ${routing?.active?.label ?: transport}"
                        else -> (routing?.active?.label ?: transport) + routing?.account.orEmpty().let { if (it.isEmpty()) "" else " · $it" }
                    }
                    val category = when {
                        senderStyle == SenderStyle.AUTOMATED -> " · Automated sender"
                        sample && group && active == MessageProtocol.RCS -> " · RCS preview"
                        sample && group -> " · ${active.label}"
                        else -> ""
                    }
                    val switchable = routing != null && !routing.combined && routing.formats.size > 1 && routing.switch != null
                    val protection = routing?.encryption?.takeIf { via == active } ?: via.transport().capabilities.encryption
                    val linkState = connection.value.state
                    val serviceLine: @Composable () -> Unit = {
                        var historyMenu by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Text(mode + category + if (switchable) "  ▾" else "",
                                    (if (switchable) Modifier.clip(RoundedCornerShape(6.dp))
                                        .clickable(onClickLabel = "Switch conversation protocol") { historyMenu = true } else Modifier),
                                    style = AppleText.caption2, color = palette.muted, maxLines = 2, textAlign = TextAlign.Center)
                                if (switchable) DropdownMenu(expanded = historyMenu, onDismissRequest = { historyMenu = false }) {
                                    for (format in routing!!.formats) DropdownMenuItem(
                                        text = { Text(if (format == active) "${format.label} ✓" else format.label) },
                                        onClick = { historyMenu = false; if (format != active) routing.switch!!.accept(format) },
                                    )
                                }
                            }
                            // A small colored padlock; the details' Security section explains it.
                            if (DisplayRules.encryptionLine(prefs, protection) != null) {
                                SecurityLock(protection, palette.bg, Modifier.padding(start = 5.dp)
                                    .clickable(onClickLabel = "Encryption details") { details.run() })
                            }
                            // Not connected (or turned off): the crossed-out plug; the bar under the header has Reconnect.
                            if (linkState == "disconnected" || linkState == "off") {
                                val label = IrcRules.connectionLabel(linkState)
                                Box(Modifier.padding(start = 2.dp).clip(RoundedCornerShape(6.dp))
                                    .clickable(onClickLabel = "Connection details") { details.run() }
                                    .semantics { contentDescription = label }.padding(3.dp)) {
                                    DrawGlyph(Glyph.Unplugged, connectionInk(linkState, palette.appearance.dark, palette.muted), Modifier.size(13.dp))
                                }
                            }
                            // Through Tor right now: the onion; tapping it opens the details' Connection section.
                            if (torNow.value?.marked == true) Box(Modifier.padding(start = 2.dp).clip(RoundedCornerShape(6.dp))
                                .clickable(onClickLabel = "Tor details") { details.run() }.padding(3.dp)) {
                                TorMark(palette.appearance.dark, size = 13)
                            }
                        }
                    }
                    // The header floats over the conversation, translucent; its hairline shows once messages scroll under it.
                    val header: @Composable () -> Unit = {
                    val under by remember { derivedStateOf { list.canScrollBackward } }
                    Column(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }) {
                    Row(Modifier.fillMaxWidth()
                        .padding(horizontal = if (floating) 12.dp else 0.dp)
                        .clip(RoundedCornerShape(if (floating) 22.dp else 0.dp))
                        .background(if (floating) palette.toolbar else palette.toolbarBackground.copy(alpha = .93f))
                        // Taps between the controls stay on the header.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(start = 2.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // The Messages look: a back chevron with the unread count, the photo with the name under it
                        // centered, and calls on the right. Both sides are the same width so the middle stays centered.
                        Row(Modifier.width(92.dp), verticalAlignment = Alignment.CenterVertically) {
                            val waiting = counts?.takeIf { it.shown }?.messages ?: 0
                            Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                                .clickable(onClickLabel = "Back to messages") { back.run() }
                                .semantics(mergeDescendants = true) { contentDescription = "Back to messages" }
                                .padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                DrawGlyph(Glyph.Back, palette.toolbarAction, Modifier.size(width = 14.dp, height = 24.dp), weight = 1.45f)
                                if (waiting > 0) Text(TabBadges.label(waiting), Modifier.padding(start = 3.dp),
                                    style = AppleText.body, color = palette.toolbarAction, maxLines = 1)
                            }
                        }
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .clickable(onClickLabel = "Conversation details") { details.run() },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            val face = (40 * appleScale).roundToInt()
                            // The service line lives at the top of the conversation; TalkBack still hears it here.
                            Box(Modifier.size(1.dp).semantics { contentDescription = mode + category })
                            if (headerMembers.size > 1) GroupAvatar(headerMembers, face, palette.toolbarBackground)
                            else Avatar(initials, name, face, photo, photoUri)
                            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(name, Modifier.weight(1f, fill = false).semantics { contentDescription = name },
                                    style = AppleText.caption2, color = chromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // Muted: the bell with a slash; tapping it says until when, with Unmute.
                                if (muted.isNotEmpty()) MutedMark(muted, chromeInk.copy(alpha = .6f), Modifier.padding(start = 2.dp), 11,
                                    openMute?.let { action -> { action.run() } })
                                DrawGlyph(Glyph.Forward, chromeInk.copy(alpha = .45f), Modifier.padding(start = 2.dp)
                                    .size(width = 7.dp, height = 10.dp).clearAndSetSemantics {}, weight = 1.1f)
                            }
                        }
                        Row(Modifier.width(92.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            // A video call where the service has one (with voice too, from its menu), else a voice call.
                            val voice = call
                            val video = videoCall
                            if (video != null) Box {
                                var callMenu by remember { mutableStateOf(false) }
                                ActionIcon("Video call", Glyph.Video, palette.toolbarAction) { if (voice != null) callMenu = true else video.run() }
                                DropdownMenu(expanded = callMenu, onDismissRequest = { callMenu = false }, shape = RoundedCornerShape(14.dp)) {
                                    DropdownMenuItem(text = { Text("Voice call") }, trailingIcon = { DrawGlyph(Glyph.Phone, palette.ink, Modifier.size(18.dp)) },
                                        onClick = { callMenu = false; voice?.run() })
                                    DropdownMenuItem(text = { Text("Video call") }, trailingIcon = { DrawGlyph(Glyph.Video, palette.ink, Modifier.size(18.dp)) },
                                        onClick = { callMenu = false; video.run() })
                                }
                            } else if (voice != null) ActionIcon("Call", Glyph.Phone, palette.toolbarAction) { voice.run() }
                            if (more != null) ActionIcon("Conversation options", Glyph.More, palette.toolbarAction) { more.run() }
                        }
                    }
                    if (!floating) HorizontalDivider(Modifier.graphicsLayer { alpha = if (under) 1f else 0f }, thickness = .5.dp, color = palette.edge)
                    // While this chat's network is disconnected: "Disconnected from <network> · Reconnect" (ChatExtras).
                    ConnectionBar(connectionAccount, palette, now = connection)
                    request?.let { RequestBanner(it, palette) }
                    }
                    }
                    helpFamily?.let { family -> CommandHelpPage(family, palette) { helpFamily = null } }
                    val scrollScope = rememberCoroutineScope()
                    LaunchedEffect(messages.size) {
                        // Items before the messages: the service line, an error, and IRC's intro.
                        if (messages.isNotEmpty()) list.scrollToItem(messages.lastIndex + 1 + (if (error != null) 1 else 0) + (if (ircIntro != null) 1 else 0))
                    }
                    // A link preview loads after its bubble is drawn, so the newest message (often the link you just sent)
                    // grows below the composer. While it's on screen, follow it by the height it gained.
                    LaunchedEffect(list) {
                        var before: Pair<Int, Int>? = null
                        snapshotFlow {
                            val info = list.layoutInfo
                            info.visibleItemsInfo.lastOrNull()?.takeIf { it.index == info.totalItemsCount - 1 }?.let { it.index to it.size }
                        }.collect { now ->
                            val grew = now != null && before?.first == now.first && now.second > before!!.second
                            if (grew && list.canScrollForward && !list.isScrollInProgress) list.scrollBy((now!!.second - before!!.second).toFloat())
                            before = now
                        }
                    }
                    val revealMax = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
                    val headerRoom = with(androidx.compose.ui.platform.LocalDensity.current) { headerHeight.toDp() }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    val lastOutgoing = remember(messages) { messages.lastOrNull { it.line.outgoing && !it.line.event }?.line?.id }
                    LazyColumn(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            // Swipe left anywhere in the chat to see each message's time; it springs back on release.
                            detectHorizontalDragGestures(onDragEnd = { scrollScope.launch { springBack(reveal, motion) } },
                                onDragCancel = { scrollScope.launch { springBack(reveal, motion) } }) { change, amount ->
                                if (amount < 0f || reveal.offset > 0f) {
                                    change.consume()
                                    reveal.offset = (reveal.offset - amount * .7f).coerceIn(0f, revealMax)
                                }
                            }
                        },
                        state = list,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = headerRoom + 8.dp, bottom = 10.dp),
                    ) {
                        item(key = "service-line") { serviceLine() }
                        if (error != null) item {
                            Text(error.orEmpty(), color = palette.muted, modifier = Modifier.padding(12.dp))
                        }
                        ircIntro?.let { words -> item(key = "irc-intro") { IrcIntroNote(words, palette, ircIntroSeen) { ircIntro = null } } }
                        itemsIndexed(messages, key = { _, message -> message.line.id }) { index, display ->
                            val line = display.line
                            if (index in nickServFolded || index in inSet) return@itemsIndexed
                            val set = mediaSets[index]
                            val previous = messages.getOrNull(index - 1)?.line
                            val next = messages.getOrNull((set?.last() ?: index) + 1)?.line
                            val beginsDay = line.day.isNotEmpty() && line.day != previous?.day
                            if (beginsDay) {
                                // The day in bold and the first message's time, small and centered.
                                Box(Modifier.fillMaxWidth().padding(top = if (index == 0) 4.dp else 18.dp, bottom = 8.dp),
                                    contentAlignment = Alignment.Center) {
                                    // "Yesterday 4:20 PM": the day semibold, the time regular. A lone time stays regular.
                                    val lone = line.day == line.time || Regex("^\\d{1,2}[:.]\\d{2}").containsMatchIn(line.day)
                                    Text(androidx.compose.ui.text.buildAnnotatedString {
                                        if (!lone) pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold))
                                        append(line.day)
                                        if (!lone) pop()
                                        if (line.time.isNotEmpty() && line.time != line.day) append(" " + line.time)
                                    }, style = AppleText.caption2, color = palette.muted)
                                }
                            }
                            nickServCards[index]?.let { card ->
                                NickServCard(card, palette, nickServNick, nickServSaved, nickServ)
                                return@itemsIndexed
                            }
                            if (line.event) {
                                // Channel events (joins, parts, topic changes) are small outlined notes in the IRC color.
                                ChannelEvent(line, palette, MessageProtocol.IRC.tint(palette.appearance))
                                return@itemsIndexed
                            }
                            if (line.attachment == null && line.photo == null && isChatNotice(line.text)) {
                                // Chat setting notices (disappearing messages, encryption), sent or received, use the same outlined note.
                                ChannelEvent(line, palette, line.format?.let { if (it == active) activeColor else it.tint(palette.appearance) } ?: activeColor)
                                return@itemsIndexed
                            }
                            val grouped = !beginsDay && previous != null && line.senderKey() == previous.senderKey()
                            val continues = next != null && line.senderKey() == next.senderKey() && (next.day == line.day || next.day.isEmpty())
                            val quoted = remember(line.text) { parseQuotedReply(line.text) }
                            val forwarded = remember(line.text) { parseForwardedMessage(line.text) }
                            val sourceIndex = quoted?.let { section ->
                                (index - 1 downTo 0).firstOrNull {
                                    val source = messages[it].line.text
                                    val named = messages[it].line.quoteText()
                                    source == section.quote || messageExcerpt(source, 240) == section.quote ||
                                        named == section.quote || messageExcerpt(named, 240) == section.quote ||
                                        mediaSets[it]?.let { set -> setLabel(set.map { item -> messages[item].line }) == section.quote } == true
                                }
                            }
                            val named = !ircMode && group && !grouped && !line.outgoing && line.author != null
                            if (ircMode && !line.outgoing && line.author != null && (!grouped || previous?.event == true)) {
                                // IRC keeps normal bubbles but always names the speaker in their nick color, with the time.
                                Text(androidx.compose.ui.text.buildAnnotatedString {
                                    pushStyle(androidx.compose.ui.text.SpanStyle(color = nickColor(line.author, palette), fontWeight = FontWeight.SemiBold))
                                    append(line.author)
                                    pop()
                                    if (line.time.isNotEmpty()) {
                                        pushStyle(androidx.compose.ui.text.SpanStyle(color = palette.muted))
                                        append("  " + line.time)
                                        pop()
                                    }
                                }, Modifier.padding(start = 9.dp + avatarSlot, top = 5.dp, bottom = 3.dp), fontSize = 12.sp)
                            } else if (named) {
                                // The familiar group-chat name: small and gray, just above the first bubble of the run, lined
                                // up with the bubble's text, with the person-to-person gap above it.
                                Text(line.author!!, Modifier.padding(start = avatarSlot + ios(12), top = ios(8), bottom = 2.dp)
                                    .graphicsLayer { translationX = -reveal.offset },
                                    style = AppleText.caption2, color = palette.muted)
                            }
                            // Label any message that went another way than the conversation's main protocol.
                            if (line.format != null && (routing?.combined == true || line.format != active)) {
                                Text(line.format.label, Modifier.fillMaxWidth().padding(horizontal = 9.dp), color = palette.muted,
                                    fontSize = 11.sp, textAlign = if (line.outgoing) TextAlign.End else TextAlign.Start)
                            }
                            // Automated senders keep their own color; other bubbles use the protocol they were sent with.
                            val lineColor = if (senderStyle == SenderStyle.AUTOMATED) activeColor
                                else line.format?.let { if (it == active) activeColor else it.tint(palette.appearance) } ?: activeColor
                            val showAvatars = group && !line.outgoing
                            Row(verticalAlignment = Alignment.Bottom) {
                            if (showAvatars) Box(Modifier.width(avatarSlot).padding(bottom = 2.dp).graphicsLayer { translationX = -reveal.offset }) {
                                val member = line.author?.let(memberByName::get)
                                if (!continues) Avatar(member?.initials() ?: initialsOf(line.author ?: "?"), line.author ?: "",
                                    (28 * appleScale).roundToInt(), member?.photoRes ?: 0, member?.photo)
                            }
                            Box(Modifier.weight(1f)) {
                            CompositionLocalProvider(LocalChatInfo provides chatInfo, LocalMessageLine provides line) {
                            val setLines = set?.map { messages[it].line }
                            MessageBubble(line, palette, if (line.outgoing) lineColor else receiveColor, grouped, continues, animatedId == line.id,
                                exactTimes, set?.flatMap { messages[it].reactions } ?: display.reactions, quoted, forwarded, rich, display.earlier, index >= messages.size - 3,
                                line.id == lastOutgoing,
                                display.bySender[if (sample) sendAs else null],
                                if (line.outgoing && line.attachment == null && blocked.isEmpty() && !line.status.startsWith("Sending") &&
                                    !line.status.startsWith("Couldn’t")) { updated: String -> submit(editText(line.text, updated)); Unit } else null,
                                sourceIndex?.let { target ->
                                    { scrollScope.launch {
                                        val listIndex = target + 1 + (if (error != null) 1 else 0) + (if (ircIntro != null) 1 else 0)
                                        if (palette.appearance.speed == 0) list.scrollToItem(listIndex)
                                        else list.animateScrollToItem(listIndex)
                                    }; Unit }
                                }, { if (blocked.isEmpty()) replyTo = setLines?.let(::setReplyTarget) ?: line else error = blocked }, {
                                    val own = if (sample) line.senderKey() == sendAs else line.outgoing
                                    // Tapping your current reaction takes it back; another one replaces it.
                                    val current = display.bySender[if (sample) sendAs else null]
                                    submit("", MessageRelation(RelationKind.REACTION, line.id, line.text, line.author.orEmpty(),
                                        it, own, removed = current == it, previous = if (current != null && current != it) current else "",
                                        targetMedia = line.wordlessMedia()))
                                },
                                { forward.accept(if (forwarded != null) line.text else
                                    forwardAsSms(line.quoteText(), if (line.outgoing) "Me" else line.author ?: name), line.media) },
                                { delete.accept(line) }, download?.let { action -> { action.accept(line) } },
                                removeFailed?.let { remove -> {
                                    // Resend the same readable text and file, then drop the failed copy.
                                    val wasReply = quoted != null
                                    if (submit(if (wasReply) line.text else line.text.takeUnless { it == line.media?.caption }.orEmpty(),
                                            null, line.media)) remove.accept(line)
                                    Unit
                                } },
                                removeFailed?.let { remove -> {
                                    draft = quoted?.body ?: line.text.takeUnless { it == line.media?.caption }.orEmpty()
                                    draftAttachment = line.media
                                    remove.accept(line)
                                    composerFocus.requestFocus()
                                } }, markUnread?.takeIf { !line.outgoing }?.let { act -> { act.accept(line) } },
                                set = setLines,
                                setActions = setLines?.let { items -> SetActions(
                                    expand = { openedSets.add(line.id) },
                                    forwardAll = forwardSet?.let { action -> { action.accept(forwardAsSms(setLabel(items),
                                        if (line.outgoing) "Me" else line.author ?: name), items.mapNotNull { it.setMedia() }) } },
                                    deleteAll = deleteSet?.let { action -> { action.accept(items) } },
                                ) },
                                regroup = openedItems[index]?.let { id -> { openedSets.remove(id); Unit } }, named = named)
                            }
                            }
                            }
                        }
                    }
                    header()
                    }
                    replyTo?.let { reply ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                            .background(palette.wash, RoundedCornerShape(12.dp)).padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Reply to “${messageExcerpt(reply.quoteText(), 160)}”", Modifier.weight(1f), color = palette.ink,
                                fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            ActionIcon("Cancel reply", Glyph.Close, palette.toolbarAction) { replyTo = null }
                        }
                    }
                    pendingEffect?.let { chosen ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                            .background(palette.wash, RoundedCornerShape(12.dp)).padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${chosen.emoji}  Sends with ${chosen.label}", Modifier.weight(1f), color = palette.ink, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { effectsDialog = true }) { Text("Change", color = palette.toolbarAction) }
                            ActionIcon("Remove effect", Glyph.Close, palette.toolbarAction) { pendingEffect = null }
                        }
                    }
                    if (draftBatch.isNotEmpty()) DraftBatch(draftBatch, palette.ink, palette.muted, palette.toolbarAction,
                        remove = { index -> draftBatch = draftBatch.filterIndexed { i, _ -> i != index } },
                        clear = { draftBatch = emptyList(); notice = null },
                        open = { index ->
                            val item = draftBatch[index]
                            if (item.kind == AttachmentKind.PHOTO && item.uri != null) { editingIndex = index; editing = item.uri } else watching = item
                        },
                        add = { notice = null; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) })
                    watching?.let { item -> item.uri?.let { uri -> MediaViewer(uri, item.mime, item.name) { watching = null } } }
                    draftAttachment?.let { item ->
                        DraftAttachment(item, palette.ink, palette.muted, { draftAttachment = null }, palette.toolbarAction,
                            item.uri?.let { uri -> { editing = uri } })
                    }
                    notice?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        color = palette.muted, fontSize = 13.sp) }
                    if (moneyDialog) MoneyDialog({ moneyDialog = false }) { text -> submit(text) }
                    if (pollDialog) PollDialog({ pollDialog = false }) { text -> submit(text) }
                    if (eventDialog) EventDialog({ eventDialog = false }) { text -> submit(text) }
                    if (gamesDialog) GamesDialog({ gamesDialog = false }) { text -> submit(text) }
                    if (randomDialog) RandomDialog({ randomDialog = false }) { text -> submit(text) }
                    if (effectsDialog) EffectsDialog({ effectsDialog = false }) { chosen ->
                        effectsDialog = false
                        pendingEffect = chosen
                        composerFocus.requestFocus()
                    }
                    editing?.let { uri ->
                        MediaEditor(uri, { editing = null; editingIndex = null }) { edited, sendNow ->
                            editing = null
                            // A photo from the row of several goes back in its place; Send sends them all with the message.
                            val index = editingIndex
                            editingIndex = null
                            if (index != null && index < draftBatch.size) {
                                draftBatch = draftBatch.mapIndexed { i, item -> if (i == index) edited else item }
                                return@MediaEditor
                            }
                            // Send goes straight to the chat; Done puts the edit in the composer for a caption.
                            if (sendNow && filesAllowed) { if (submit("", replyTo?.let(MessageRelation::reply), edited)) replyTo = null }
                            else draftAttachment = edited
                        }
                    }
                    gifSheet?.let { stickersFirst ->
                        GifSheet(stickersFirst, filesAllowed, { gifSheet = null }, { url -> submit(url, replyTo?.let(MessageRelation::reply)); replyTo = null },
                            { picked -> if (picked.isSticker() || picked.name == "GIF.mp4") { if (submit("", replyTo?.let(MessageRelation::reply), picked)) replyTo = null } else draftAttachment = picked },
                            openGifSettings?.let { open -> { open.run() } })
                    }
                    if (sheet) AttachmentSheet(sources, sendColor, service = via.label.takeIf { sendOptions.size > 1 && sendAs == null },
                        chooseService = { sheet = false; viaMenu = true }, note = when {
                        !filesAllowed -> "${via.label} can share locations and contact cards here. Files need another protocol."
                        via == MessageProtocol.SMS -> "A file turns this text into MMS. Carriers limit MMS size, often to 300 KB–1 MB."
                        via == MessageProtocol.IRC -> "IRC has no file transfer of its own, so files arrive as a link."
                        else -> ""
                    }, dismiss = { sheet = false }, pick = ::choose)
                    // How to send: the placeholder's service name, or touch and hold Send, opens this menu (Composer).
                    val serviceMenu: @Composable () -> Unit = {
                        DropdownMenu(expanded = viaMenu, onDismissRequest = { viaMenu = false }, shape = RoundedCornerShape(14.dp)) {
                            Text("Send with", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = AppleText.footnote, color = palette.muted)
                            for (format in sendOptions) DropdownMenuItem(
                                text = { Text(format.label) },
                                trailingIcon = if (format == via) ({ Text("✓", color = palette.inboxAction) }) else null,
                                onClick = { chooseVia(format) },
                            )
                            if (routing?.setDefault != null) {
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Always use ${via.label} for $name") }, onClick = {
                                    viaMenu = false
                                    routing.setDefault.accept(via)
                                })
                            }
                        }
                    }
                    // The sample's "send as": one small round button beside +, with everyone in its menu.
                    val senderButton: (@Composable () -> Unit)? = if (sampleMembers.isEmpty() || blocked.isNotEmpty()) null else ({
                        var senderMenu by remember { mutableStateOf(false) }
                        Box {
                            Box(Modifier.size(ios(32)).clip(CircleShape).clickable(onClickLabel = "Change sender") { senderMenu = true }
                                .semantics { contentDescription = "Change sender. Sending as ${sendAs ?: "you"}" },
                                contentAlignment = Alignment.Center) {
                                val who = sendAs
                                if (who == null) Box(Modifier.fillMaxSize().background(palette.fill, CircleShape), contentAlignment = Alignment.Center) {
                                    DrawGlyph(Glyph.Person, palette.muted, Modifier.size(ios(17)))
                                } else {
                                    val member = memberByName[who]
                                    val size = (32 * appleScale).roundToInt()
                                    if (!group && who == name) Avatar(initials, name, size, photo, photoUri)
                                    else Avatar(member?.initials() ?: initialsOf(who), who, size, member?.photoRes ?: 0, member?.photo)
                                }
                            }
                            DropdownMenu(expanded = senderMenu, onDismissRequest = { senderMenu = false }, shape = RoundedCornerShape(14.dp)) {
                                Text("Send as", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = AppleText.footnote, color = palette.muted)
                                DropdownMenuItem(text = { Text("You") }, modifier = Modifier.semantics { contentDescription = "Send as You" },
                                    trailingIcon = if (sendAs == null) ({ Text("✓", color = palette.inboxAction) }) else null,
                                    onClick = { senderMenu = false; sendAs = null })
                                for (member in sampleMembers) DropdownMenuItem(text = { Text(member) },
                                    modifier = Modifier.semantics { contentDescription = "Send as $member" },
                                    trailingIcon = if (sendAs == member) ({ Text("✓", color = palette.inboxAction) }) else null,
                                    onClick = { senderMenu = false; sendAs = member })
                            }
                        }
                    })
                    routing?.notice?.takeIf { it.isNotEmpty() && !sample }?.let { line ->
                        Text(line, Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp), color = palette.muted, fontSize = 12.sp)
                    }
                    val from = routing?.from.orEmpty()
                    if (from.isNotEmpty() && !sample) {
                        // Which account replies go out from, like a mail app's From field. Replies always use the
                        // chat's own account; another account means a new message. Tapping opens the note in place.
                        Row(Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp).clip(RoundedCornerShape(10.dp))
                            .background(palette.wash).clickable(onClickLabel = "About sending from this account") { fromInfo = !fromInfo }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "Sending from $from. About sending from this account" },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("From: ", color = palette.muted, fontSize = 12.sp)
                            Text(from, Modifier.weight(1f, fill = false), color = palette.ink, fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (fromInfo) "  ▴" else "  ▾", color = palette.inboxAction, fontSize = 12.sp)
                        }
                        if (fromInfo) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp)).background(palette.wash).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(FromAccount.explain(from), color = palette.ink, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (routing?.newFromAnother != null) Text(FromAccount.NEW_MESSAGE,
                                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                                        fromInfo = false
                                        routing.newFromAnother.run()
                                    }.padding(vertical = 6.dp), color = palette.inboxAction, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("Done", Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { fromInfo = false }
                                    .padding(vertical = 6.dp), color = palette.inboxAction, fontSize = 14.sp)
                            }
                        }
                    }
                    val recording = recorder
                    // The commands matching what's typed after "/" (ChatExtras).
                    if (blocked.isEmpty() && recording == null) CommandHints(commandFamily, draft, palette) { draft = it }
                    if (blocked.isNotEmpty()) {
                        Text(blocked, Modifier.fillMaxWidth().padding(16.dp), color = palette.muted, fontSize = 14.sp)
                        if (blocked == encryptedOnly) openQuickSetup?.let { open ->
                            TextButton(onClick = { open.run() }, Modifier.padding(start = 6.dp, bottom = 6.dp)) { Text("Change quick setup") }
                        }
                    } else if (recording != null) RecordingBar(recording, sendColor, palette.ink, palette.muted, {
                        recording.cancel(); recorder = null
                    }) {
                        recorder = null
                        val voice = recording.stop()
                        if (voice == null) notice = "Hold on a little longer to record a voice message."
                        else if (submit("", replyTo?.let(MessageRelation::reply), voice)) { replyTo = null; sendVia = null; notice = null }
                    } else Composer(draft, { draft = it }, palette, sendColor,
                        // The field names the service it sends with: "Text Message · RCS", "Text Message · SMS", "Matrix"…
                        sendAs?.let { "Message from $it" } ?: composerHint(via),
                        sendAs?.let { "Message from $it" } ?: if (sample) "Practice message" else composerHint(via),
                        sim, chooseSim, composerFocus, draftAttachment != null || draftBatch.isNotEmpty(), { notice = null; sheet = true },
                        if (sendOptions.size > 1) { { viaMenu = true } } else null,
                        if (filesAllowed && draftAttachment == null && draftBatch.isEmpty()) { {
                            notice = null
                            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                                android.content.pm.PackageManager.PERMISSION_GRANTED) startRecording()
                            else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        } } else null, if (filesAllowed) { uri, type ->
                            // A GIF or sticker from the keyboard: stickers send right away, GIFs wait in the composer.
                            val picked = runCatching { Attachment.describe(context, uri, AttachmentKind.PHOTO) }.getOrNull()
                            if (picked != null) {
                                val keyboardSticker = type == "image/png" || type == "image/webp"
                                val item = if (keyboardSticker) picked.copy(name = "sticker." + type.substringAfter('/')) else picked
                                if (keyboardSticker && GifSettings.stickersOn(prefs)) submit("", null, item) else draftAttachment = item
                            }
                        } else null, if (sendOptions.size > 1 && sendAs == null) { { viaMenu = true } } else null, serviceMenu, senderButton) {
                        val words = pendingEffect?.takeIf { draft.isNotBlank() }?.let { effectText(draft, it) } ?: draft
                        val batch = draftBatch
                        if (batch.isNotEmpty()) {
                            // The text goes with the first photo; each photo is its own message, sent in order. Anything
                            // that couldn't be sent stays in the row.
                            if (submit(words, replyTo?.let(MessageRelation::reply), batch[0])) {
                                var sent = 1
                                while (sent < batch.size && submit("", null, batch[sent])) sent++
                                draftBatch = batch.drop(sent)
                                if (draft.isNotBlank()) pendingEffect = null
                                sendVia = null
                                draft = ""
                                replyTo = null
                                notice = if (sent < batch.size) "${batch.size - sent} didn’t send. Tap Send to try again." else null
                            }
                        } else if (submit(words, replyTo?.let(MessageRelation::reply), draftAttachment)) {
                            if (draft.isNotBlank()) pendingEffect = null
                            sendVia = null
                            draft = ""
                            draftAttachment = null
                            replyTo = null
                            notice = null
                        }
                    }
                }
            }
            }
            screenEffect?.let { (effect, key) -> ScreenEffectOverlay(effect, key) { screenEffect = null } }
            ReactionEffectOverlay(reactionEffect) { reactionEffect = null }
            BubbleFocusOverlay(focus, palette, motion)
            }
        }
    }
}

/** Sends what the person typed plus an optional reply or reaction. Live chats hand this to a [MessageTransport]. */
internal fun interface SampleSend {
    fun send(text: String, author: String?, relation: MessageRelation?, attachment: Attachment?, via: MessageProtocol): Boolean
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    line: ChatLine,
    palette: Palette,
    bubbleColor: Color,
    grouped: Boolean,
    continues: Boolean,
    animate: Boolean,
    exactTimes: Boolean,
    reactions: List<String>,
    quoted: QuotedReply?,
    forwarded: ForwardedMessage?,
    rich: RichContext?,
    earlier: List<String>,
    recent: Boolean,
    /** Your newest message: only it shows Delivered or Read without a tap. */
    lastOutgoing: Boolean,
    /** Your current reaction, highlighted in the tapback bar. */
    ownReaction: String?,
    editMessage: ((String) -> Unit)?,
    jumpToQuote: (() -> Unit)?,
    reply: () -> Unit,
    react: (String) -> Unit,
    forward: () -> Unit,
    delete: () -> Unit,
    download: (() -> Unit)? = null,
    retry: (() -> Unit)? = null,
    edit: (() -> Unit)? = null,
    markUnread: (() -> Unit)? = null,
    /** Photos and videos sent together (MediaSets.kt), drawn in this one bubble; [line] is the first. */
    set: List<ChatLine>? = null,
    setActions: SetActions? = null,
    /** For a photo or video from a set shown one by one: puts the set back together. */
    regroup: (() -> Unit)? = null,
    /** The sender's name sits just above this bubble (group chats), so it needs no gap of its own. */
    named: Boolean = false,
) {
    val motion = palette.appearance.speed
    val motionOn = rememberMotionOn(motion)
    val entrance = remember { Animatable(if (animate && motionOn) 0f else 1f) }
    LaunchedEffect(animate) {
        // The Messages look: a spring with a little overshoot, yours rising from the message box, theirs popping in.
        if (animate && motionOn && entrance.value < 1f) entrance.animateTo(1f,
            androidx.compose.animation.core.spring(dampingRatio = if (line.outgoing) .68f else .58f,
                stiffness = if (line.outgoing) 380f else androidx.compose.animation.core.Spring.StiffnessMediumLow))
    }
    val round = ios(palette.appearance.radius)
    val inner = minOf(round, 7.dp)
    val tails = palette.appearance.tails
    // With tails on, every bubble is fully round and the last of a run curls; with them off, a run's inner corners tuck in.
    val shape = if (tails) RoundedCornerShape(round) else RoundedCornerShape(
        topStart = if (!line.outgoing && grouped) inner else round,
        topEnd = if (line.outgoing && grouped) inner else round,
        bottomEnd = if (line.outgoing && !continues) inner else round,
        bottomStart = if (!line.outgoing && !continues) inner else round,
    )
    val chosenFill = bubbleColor
    val loadsRemote = rich == null || rich.loadsRemote(line)
    val pictureLink = remember(line.text) { if (line.attachment == null && line.photo == null && rich?.pictures != false) parsePictureLink(line.text) else null }
    // A linked picture that waits for a tap stays a plain link, with "Tap to load picture" under it.
    val picture = pictureLink.takeIf { loadsRemote }
    // Stickers float on their own, with no bubble behind them.
    val sticker = picture?.sticker == true || line.attachment?.isSticker() == true
    val fill = if (sticker) Color.Transparent else accessibleBubbleFill(chosenFill)
    val padding = if (sticker) 0f else palette.appearance.padding * appleScale
    // Message text: the chosen size, scaled to this screen like the rest of the Messages look, with matching tracking.
    val textSize = palette.appearance.size * appleScale
    val textStyle = TextStyle(fontFamily = Inter, fontSize = textSize.sp, lineHeight = (textSize + 5f * appleScale).sp,
        letterSpacing = appleTracking(palette.appearance.size.toFloat()).sp)
    // Photos, videos, and sets have no tail, like a familiar messages app.
    val tailed = tails && !continues && !sticker && set == null && line.media == null
    var showTime by remember { mutableStateOf(false) }
    var customReaction by remember { mutableStateOf(false) }
    var selectedAction by remember { mutableStateOf("") }
    var drag by remember { mutableFloatStateOf(0f) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var columnWidth by remember { mutableIntStateOf(0) }
    val currentReply by rememberUpdatedState(reply)
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val focus = LocalBubbleFocus.current
    val reveal = LocalTimeReveal.current
    // Message effects: bubble effects move this bubble, screen effects play over the whole chat. Each plays once.
    val effect = remember(line.text) { if (line.attachment == null) parseEffect(line.text) else null }
    val inked = effect?.second == MessageEffect.INVISIBLE_INK
    var inkHidden by remember(line.id, effect) { mutableStateOf(inked) }
    // Tapped ink stays readable for a moment, then covers itself again.
    LaunchedEffect(line.id, inked, inkHidden) {
        if (inked && !inkHidden) { kotlinx.coroutines.delay(INK_REVEAL_MILLIS); inkHidden = true }
    }
    val effectProgress = remember(line.id) { Animatable(1f) }
    val playScreen = LocalScreenEffect.current
    val effectScope = rememberCoroutineScope()
    fun playEffect() {
        val chosen = effect?.second ?: return
        if (palette.appearance.speed == 0) return
        if (chosen.screen) playScreen(chosen)
        else effectScope.launch { effectProgress.snapTo(0f); effectProgress.animateTo(1f, tween(900)) }
    }
    LaunchedEffect(line.id, effect) {
        if (effect != null && recent && FunSettings.effects(context.getSharedPreferences("fluid", android.content.Context.MODE_PRIVATE)) &&
            EffectMemory.firstTime(context, line.id)) playEffect()
    }
    // Reactions: a new one plays once, yours or theirs. Ones already there when the bubble first shows (opening the
    // chat, scrolling back) don't, because the first list seen is the starting point.
    val playReaction = LocalReactionEffect.current
    var reactionsSeen by remember(line.id) { mutableStateOf(reactions) }
    var reactionPop by remember(line.id) { mutableStateOf<Pair<String, Long>?>(null) }
    var reactionMotion by remember(line.id) { mutableStateOf<ReactionAnimation?>(null) }
    val reactionProgress = remember(line.id) { Animatable(1f) }
    val bubbleBounds = remember(line.id) { floatArrayOf(0f, 0f, 0f, 0f) }
    val inset = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(line.id, reactions) {
        val added = addedReaction(reactionsSeen, reactions)
        reactionsSeen = reactions
        if (added == null || !reactionAnimationsOn(context, palette.appearance.speed)) return@LaunchedEffect
        reactionPop = added to System.nanoTime()
        val animation = reactionAnimation(added) ?: return@LaunchedEffect
        // Anchored at the bubble's top corner, on the side facing the middle of the screen.
        playReaction(animation, androidx.compose.ui.geometry.Offset(
            if (line.outgoing) bubbleBounds[0] + inset else bubbleBounds[0] + bubbleBounds[2] - inset, bubbleBounds[1] + inset))
        reactionMotion = animation
        reactionProgress.snapTo(0f)
        reactionProgress.animateTo(1f, tween(animation.millis, easing = androidx.compose.animation.core.LinearEasing))
    }
    var editingMessage by remember { mutableStateOf(false) }
    // Everything a held bubble offers, in the menu under it (the tapback bar above it reacts).
    fun menuItems(): List<BubbleMenuItem> = buildList {
        add(BubbleMenuItem("Reply", Glyph.Reply) { reply() })
        if (editMessage != null) add(BubbleMenuItem("Edit", Glyph.Compose) { editingMessage = true })
        if (effect != null && palette.appearance.speed > 0) add(BubbleMenuItem("Replay ${effect.second.label.lowercase()}", Glyph.Sparkle) {
            inkHidden = false; playEffect()
        })
        add(BubbleMenuItem(if (set != null) "Forward all ${set.size}" else "Forward", Glyph.ForwardArrow) { setActions?.forwardAll?.invoke() ?: forward() })
        // A photo or video copies itself; its words (if any) have Copy text.
        val words = if (line.media != null) line.text.takeUnless { it == line.media?.caption }.orEmpty() else line.text
        val copyable = line.media?.takeIf { set == null && it.uri != null && (it.kind == AttachmentKind.PHOTO || it.kind == AttachmentKind.VIDEO) }
        if (copyable != null) add(BubbleMenuItem("Copy ${copyable.kind.label.lowercase()}", Glyph.Copy) { copyMedia(context, copyable) })
        if (words.isNotEmpty()) add(BubbleMenuItem(if (line.media != null) "Copy text" else "Copy", Glyph.Copy) {
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(words))
        })
        if (set != null) add(BubbleMenuItem("Save all to phone", Glyph.Download) {
            effectScope.launch {
                val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    set.count { item -> item.setMedia()?.let { saveToPhone(context, it.uri!!, it.mime, it.name) } != null }
                }
                android.widget.Toast.makeText(context, if (saved == set.size) "Saved all ${set.size}" else "Saved $saved of ${set.size}",
                    android.widget.Toast.LENGTH_SHORT).show()
            }
        })
        else line.media?.takeIf { it.uri != null && it.kind != AttachmentKind.LOCATION }?.let { media ->
            add(BubbleMenuItem("Save to phone", Glyph.Download) {
                effectScope.launch {
                    val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        saveToPhone(context, media.uri!!, media.mime, media.name)
                    }
                    android.widget.Toast.makeText(context, saved ?: "Couldn't save it", android.widget.Toast.LENGTH_SHORT).show()
                }
            })
        }
        if (words.isNotEmpty()) add(BubbleMenuItem("Select text", Glyph.TextCursor) { selectedAction = "Select text" })
        add(BubbleMenuItem(if (set != null) "Share all ${set.size}" else "Share", Glyph.Share) {
            val media = line.media?.takeIf { it.uri != null && it.kind != AttachmentKind.LOCATION }
            when {
                set != null -> shareAll(context, set.mapNotNull { it.setMedia() })
                media != null -> shareMedia(context, media.uri!!, media.mime, null)
                else -> context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, line.text), null))
            }
        })
        add(BubbleMenuItem("Message details", Glyph.Info) { selectedAction = "Message details" })
        if (setActions != null) add(BubbleMenuItem("Show one by one", Glyph.Photo) { setActions.expand() })
        if (regroup != null) add(BubbleMenuItem("Show as a set", Glyph.Photo) { regroup() })
        if (markUnread != null) add(BubbleMenuItem("Mark unread from here", Glyph.Unread) { markUnread() })
        add(BubbleMenuItem(if (set != null) "Delete all ${set.size} for me" else "Delete for me", Glyph.Trash, destructive = true) {
            setActions?.deleteAll?.invoke() ?: delete()
        })
    }
    fun openMenu() {
        val state = focus ?: return
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        state.request = BubbleFocusRequest(line.id, androidx.compose.ui.geometry.Rect(bubbleBounds[0], bubbleBounds[1],
            bubbleBounds[0] + bubbleBounds[2], bubbleBounds[1] + bubbleBounds[3]), line.outgoing, ownReaction, react,
            { customReaction = true }, menuItems())
    }
    // A bubble that leaves the screen while held closes the overlay.
    DisposableEffect(line.id) { onDispose { if (focus?.request?.id == line.id) focus.request = null } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val trigger = with(density) { 40.dp.toPx() }
    val revealMax = with(density) { 64.dp.toPx() }
    // Two points between bubbles in a run, more between people; none under a sender's name, which brings its own room.
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (named) 0.dp else if (grouped) 2.dp else ios(8))) {
        // At most three quarters of the screen's width, as in a familiar messages app.
        val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
        val bubbleWidth = minOf(screen * .75f, maxWidth, 460.dp)
        // Swiping right shows the reply arrow behind the bubble's leading edge.
        if (drag > 0f) Box(Modifier.align(Alignment.CenterStart)
            .offset {
                val left = if (line.outgoing) (constraints.maxWidth - columnWidth).toFloat() else 0f
                androidx.compose.ui.unit.IntOffset((left + drag - 38.dp.toPx()).roundToInt(), 0)
            }
            .graphicsLayer {
                val p = (drag / trigger).coerceIn(0f, 1f)
                alpha = p; scaleX = .55f + .45f * p; scaleY = .55f + .45f * p
            }
            .size(30.dp).background(palette.wash, CircleShape), contentAlignment = Alignment.Center) {
            DrawGlyph(Glyph.Reply, if (drag >= trigger) palette.inboxAction else palette.muted, Modifier.size(17.dp), weight = 1.3f)
        }
        // Swiping left slides each message's time in from the trailing edge.
        if (line.time.isNotEmpty() && reveal != null) Text(line.time, Modifier.align(Alignment.CenterEnd).clearAndSetSemantics {}.graphicsLayer {
            val p = (reveal.offset / revealMax).coerceIn(0f, 1f)
            alpha = p
            translationX = (1f - p) * revealMax
        }, color = palette.muted, fontSize = 11.sp, maxLines = 1)
        Column(Modifier.align(if (line.outgoing) Alignment.CenterEnd else Alignment.CenterStart)
            .onSizeChanged { columnWidth = it.width }
            .graphicsLayer {
                val e = entrance.value
                alpha = (e * 1.6f).coerceIn(0f, 1f)
                // Swiping left pulls every bubble aside, theirs and yours, to show the times.
                translationX = drag - (reveal?.offset ?: 0f)
                // Yours rises from the message box; theirs pops in from its corner.
                translationY = (1 - e) * (if (line.outgoing) 64 else 6).dp.toPx()
                val arrive = if (line.outgoing) .7f + .3f * e else .45f + .55f * e
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (line.outgoing) 1f else 0f, 1f)
                val (effectScale, effectTurn) = bubbleEffectScale(effect?.second, effectProgress.value)
                val moved = reactionBubbleMotion(reactionMotion, reactionProgress.value)
                scaleX = arrive * effectScale * moved.scale; scaleY = arrive * effectScale * moved.scale; rotationZ = effectTurn + moved.rotation
                translationX += moved.dx.dp.toPx(); translationY += moved.dy.dp.toPx()
            }, horizontalAlignment = if (line.outgoing) Alignment.End else Alignment.Start) {
            // A reply shows the message it answers as a small bubble above, with a line curving into this one.
            if (quoted != null) ReplyQuote(quoted.quote, line.outgoing, palette, bubbleWidth * .9f, jumpToQuote)
            // Reactions sit as a small badge on the bubble's top corner, facing the middle of the screen.
            Box(Modifier.padding(top = if (reactions.isNotEmpty()) 16.dp else 0.dp)) {
            Box(Modifier.onGloballyPositioned { coordinates ->
                val at = coordinates.positionInRoot()
                bubbleBounds[0] = at.x; bubbleBounds[1] = at.y
                bubbleBounds[2] = coordinates.size.width.toFloat(); bubbleBounds[3] = coordinates.size.height.toFloat()
            }.drawWithContent {
                // While held, the bubble draws into the overlay's layer instead of here, so it can lift out of the chat.
                if (focus != null && focus.shownId == line.id) focus.layer.record { this@drawWithContent.drawContent() }
                else drawContent()
            }) {
                Column(Modifier.widthIn(max = bubbleWidth)
                    .messagesTail(fill, tailed, line.outgoing, round.px(density)).clip(shape).background(fill)
                    .pointerInput(line.id) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onDragEnd = {
                                val triggered = drag >= trigger
                                effectScope.launch {
                                    if (motionOn) androidx.compose.animation.core.animate(drag, 0f,
                                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = .7f, stiffness = 500f)) { value, _ -> drag = value }
                                    else drag = 0f
                                }
                                if (reveal != null) effectScope.launch { springBack(reveal, motionOn) }
                                if (triggered) currentReply()
                            },
                            onDragCancel = { drag = 0f; reveal?.offset = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragTotal += amount
                            if (dragTotal < 0f && drag == 0f) {
                                // Leftward: the whole chat shows its times.
                                reveal?.let { it.offset = (-dragTotal * .7f).coerceIn(0f, revealMax) }
                            } else {
                                val before = drag
                                // Rightward: a little resistance, then the reply arrow.
                                drag = (dragTotal * .75f).coerceIn(0f, 84.dp.toPx())
                                if (before < trigger && drag >= trigger) haptics.performHapticFeedback(
                                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    .combinedClickable(onClick = { if (inkHidden) inkHidden = false else showTime = !showTime }, onLongClickLabel = "Message actions",
                        onLongClick = { openMenu() })
                    .semantics { customActions = listOf(
                        CustomAccessibilityAction("Reply") { reply(); true },
                        CustomAccessibilityAction("Message actions") { openMenu(); true },
                    ) }
                    .padding(horizontal = padding.dp, vertical = (padding * .6f).dp)) {
                    val foreground = bubbleTextColor(chosenFill)
                    // Holding a picture, video, or set opens this same menu.
                    CompositionLocalProvider(LocalBubbleHold provides { openMenu() }) {
                        if (set != null) MediaSetGrid(set, round)
                        else {
                            line.photo?.let { MessagePicture(it, null, "Message photo", "image/jpeg") }
                            line.attachment?.let { AttachmentContent(it, foreground, download) }
                        }
                    }
                    val location = remember(line.text) { if (line.attachment == null) parseLocation(line.text) else null }
                    location?.let { LocationCard(it, foreground) }
                    val money = remember(line.text) { if (line.attachment == null) parseMoney(line.text) else null }
                    money?.let { MoneyCard(it, line.outgoing, foreground) }
                    val meeting = remember(line.text) { if (line.attachment == null) parseMeeting(line.text) else null }
                    meeting?.let { MeetingCard(it, line.outgoing, foreground) }
                    picture?.let { MessagePicture(null, it.url, if (it.sticker) "Sticker" else "GIF", "image/gif", sticker = it.sticker) }
                    val poll = remember(line.text) { if (line.attachment == null) parsePoll(line.text) else null }
                    poll?.let { item -> PollCard(item, rich?.polls?.get(item.id), foreground,
                        rich?.respond?.let { respond -> { index: Int -> respond(voteText(item, index)) } }) }
                    val event = remember(line.text) { if (line.attachment == null) parseEvent(line.text) else null }
                    event?.let { EventCard(it, foreground, rich?.rsvps?.get(line.id), rich?.respond) }
                    val game = rich?.games?.get(line.id)
                    game?.let { GameCard(it, foreground, rich.respond) }
                    val rps = rich?.rps?.get(line.id)
                    rps?.let { RpsCard(it, foreground, rich.respond) }
                    val random = remember(line.text) { if (line.attachment == null && rich?.random != false) parseRandom(line.text) else null }
                    random?.let { RandomCard(it, line.outgoing, foreground, motion > 0) }
                    val gameLink = remember(line.text) { if (line.attachment == null) parseGameLink(line.text) else null }
                    gameLink?.let { GameLinkCard(it, line.outgoing, foreground) }
                    val card = picture != null || poll != null || event != null || game != null || money != null || meeting != null ||
                        rps != null || random != null || gameLink != null
                    if (forwarded != null) {
                        Column(Modifier.clip(RoundedCornerShape(10.dp))
                            .background(foreground.copy(alpha = .13f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Forwarded from ${forwarded.author}", color = foreground, fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold)
                            Text(forwarded.text, style = textStyle, color = foreground)
                        }
                    } else {
                        if (line.mention && !line.outgoing) Text("@ Mentions you", Modifier.padding(bottom = 2.dp).semantics { contentDescription = "Mentions you" },
                            color = foreground, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        // Hide automatic captions ("Photo", a file name) that only repeat the attachment card.
                        val action = line.text.startsWith("/me ")
                        val shown = when {
                            location != null -> locationNote(line.text, location)
                            money != null -> ""
                            meeting != null -> ""
                            card -> ""
                            parseVote(line.text) != null -> "🗳️ Voted “" + parseVote(line.text)!!.second + "”"
                            quoted != null -> stripEffect(quoted.body)
                            line.media != null && line.text == line.media?.caption -> ""
                            // IRC and Matrix actions read as "* name does something".
                            action -> "* " + (if (line.outgoing) "you" else line.author ?: "") + " " + line.text.removePrefix("/me ")
                            else -> effect?.first ?: line.text
                        }
                        // *Bold*, _italic_, ~strike~, `code`, and ||spoilers|| that stay covered until tapped.
                        var revealed by remember(shown) { mutableStateOf(setOf<Int>()) }
                        val formatted = remember(shown, revealed, foreground) {
                            if (hasFormatting(shown)) formatMessage(shown, foreground, revealed) { revealed = revealed + it } else null
                        }
                        val style = if (action) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal
                        // Invisible ink covers the words themselves (not quotes or cards). Reduced motion stills the sparkles only.
                        val ink = Modifier.invisibleInk(inkHidden, foreground, motion > 0)
                            .then(if (inkHidden) Modifier.clearAndSetSemantics { contentDescription = "Invisible ink message. Tap to reveal." } else Modifier)
                        // While inked, spoiler links stay out of the way so a tap reveals the ink first.
                        if (formatted != null && !inkHidden) Text(formatted, ink, style = textStyle, color = foreground, fontStyle = style)
                        else if (shown.isNotEmpty()) Text(shown, ink, style = textStyle, color = foreground, fontStyle = style)
                        // A preview of the first link, like a card for a video, song, or article.
                        val link = remember(shown) { if (rich?.previews == true && !card && line.attachment == null) previewableLink(shown) else null }
                        if (pictureLink != null && picture == null) TapToLoad(LinkLoading.TAP_PICTURE, foreground) { rich?.allowRemote?.invoke(line) }
                        else link?.takeIf { !inkHidden }?.let {
                            if (loadsRemote) LinkPreviewCard(it, foreground)
                            else TapToLoad(LinkLoading.TAP_PREVIEW, foreground) { rich?.allowRemote?.invoke(line) }
                        }
                        // A Zoom, Google Meet, Teams, or Jitsi link in an everyday message gets a Join button.
                        if (!card && !inkHidden && line.attachment == null) MeetingChip(shown, foreground)
                        // A security or sign-in code someone sent you: Copy code under it (OneTimeCode).
                        if (!card && !inkHidden && !line.outgoing && line.attachment == null) CopyCodeChip(shown, foreground)
                    }
                }
            }
            if (reactions.isNotEmpty()) ReactionPill(reactions, palette, line.outgoing, reactionPop,
                Modifier.align(if (line.outgoing) Alignment.TopStart else Alignment.TopEnd)
                    .offset(x = if (line.outgoing) (-12).dp else 12.dp, y = (-2).dp))
            }
            if (editingMessage && editMessage != null) {
                var words by remember { mutableStateOf(effect?.first ?: line.text) }
                FormPage(onDismissRequest = { editingMessage = false }, title = { Text("Edit message") }, text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(words, { words = it.take(1500) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 8)
                        Text("FluidMessages updates the message. People on other apps get the new text as a correction.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }, confirmButton = {
                    TextButton(enabled = words.isNotBlank() && words.trim() != (effect?.first ?: line.text).trim(),
                        onClick = { editingMessage = false; editMessage(words) }) { Text("Save") }
                }, dismissButton = { TextButton(onClick = { editingMessage = false }) { Text("Cancel") } })
            }
            if (customReaction) EmojiReactionDialog({ customReaction = false }) {
                customReaction = false
                react(it)
            }
            if (selectedAction.isNotEmpty()) {
                FormPage(
                    onDismissRequest = { selectedAction = "" },
                    title = { Text(selectedAction) },
                    text = {
                        if (selectedAction == "Select text") {
                            SelectionContainer {
                                Text(line.text, Modifier.heightIn(max = 290.dp).verticalScroll(rememberScrollState()))
                            }
                        } else if (set != null) {
                            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { SetDetails(set, palette) }
                        } else {
                            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DetailRows(messageInfoRows(context, line, LocalChatInfo.current), palette.ink, palette.muted)
                                if (earlier.isNotEmpty()) {
                                    Text("Earlier versions", fontWeight = FontWeight.SemiBold)
                                    for (version in earlier) Text(stripEffect(version), fontSize = 14.sp)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { selectedAction = "" }) { Text("Done") } },
                )
            }
            val failed = line.outgoing && line.status.startsWith("Couldn’t send")
            // Delivered and Read show under your newest message once it has gone out; tap any bubble for its time and status.
            val statusShown = line.status.takeIf { it.isNotEmpty() && !failed &&
                (showTime || exactTimes || (lastOutgoing && !it.startsWith("Sending"))) }
            // A set shows its time and count only when tapped (the swipe-left times and Message details have them too).
            val shown = if (set != null) listOfNotNull(line.time.takeIf { showTime || exactTimes },
                (if (line.outgoing) setStatus(set) else "").takeIf { it.isNotEmpty() && (showTime || exactTimes || lastOutgoing) },
                "${set.size} items".takeIf { showTime }).filter(String::isNotEmpty).joinToString(" · ")
            else listOfNotNull("Edited".takeIf { earlier.isNotEmpty() }, line.time.takeIf { (showTime || exactTimes) && it.isNotEmpty() },
                statusShown).joinToString(" · ")
            // A small outlined lock marks every message FluidMessages encrypted, so you can check a chat at a glance.
            val details = if (line.encrypted) "🔒\uFE0E" + (if (shown.isEmpty()) "" else " $shown") else shown
            if (details.isNotEmpty() || line.expires > 0) Row(Modifier.padding(top = 2.dp, end = 4.dp, start = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (details.isNotEmpty()) Text(details, color = palette.muted, fontSize = 11.sp,
                    fontWeight = if (statusShown != null && !showTime) FontWeight.Medium else FontWeight.Normal)
                if (line.expires > 0) DisappearTimer(line.expires, palette.muted)
            }
            if (failed) {
                // Like a "Not Delivered" notice: red text under the bubble, with resend and edit choices.
                var failedMenu by remember { mutableStateOf(false) }
                val red = Color(MessageStyle.Swatch.RED.color(palette.appearance.dark, palette.appearance.contrast))
                Box {
                    Text("Not delivered · Tap to resend or edit", Modifier.padding(top = 3.dp, end = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClickLabel = "Resend or edit this message") { failedMenu = true }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                        color = red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    DropdownMenu(expanded = failedMenu, onDismissRequest = { failedMenu = false }, shape = RoundedCornerShape(14.dp)) {
                        if (retry != null) DropdownMenuItem(text = { Text("Try again") }, onClick = { failedMenu = false; retry() })
                        if (edit != null) DropdownMenuItem(text = { Text("Edit and resend") }, onClick = { failedMenu = false; edit() })
                        DropdownMenuItem(text = { Text("Delete", color = red) }, onClick = { failedMenu = false; delete() })
                    }
                }
                if (line.status.length > "Couldn’t send".length + 3) Text(line.status.removePrefix("Couldn’t send").trimStart(' ', '·', ':'),
                    Modifier.padding(end = 4.dp), color = palette.muted, fontSize = 11.sp)
            }
        }
    }
}

private fun androidx.compose.ui.unit.Dp.px(density: androidx.compose.ui.unit.Density) = with(density) { this@px.toPx() }

/** A small timer by a disappearing message's time. Tapping it says how long is left, counting down while the chat is open. */
@Composable
private fun DisappearTimer(expires: Long, color: Color) {
    var open by remember(expires) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expires, open) {
        while (open) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(if (expires - now < 120_000) 1_000 else 30_000)
        }
    }
    val left = Disappearing.timeLeft(expires - now)
    Row(Modifier.clip(RoundedCornerShape(6.dp))
        .clickable(onClickLabel = if (open) "Hide time left" else "Show time left") { now = System.currentTimeMillis(); open = !open }
        .semantics(mergeDescendants = true) { contentDescription = Disappearing.timeLeft(expires - System.currentTimeMillis()) }
        .padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⏱︎", color = color, fontSize = 12.sp)
        if (open) Text(" $left", color = color, fontSize = 11.sp)
    }
}

/**
 * The reactions on a bubble, as a small round badge on its top corner. [pop] is the newest reaction, set only when
 * reaction animations are on: the badge pops, and a custom emoji also floats a copy of itself up. Built-in reactions
 * play their own animation instead.
 */
@Composable
private fun ReactionPill(reactions: List<String>, palette: Palette, outgoing: Boolean, pop: Pair<String, Long>?, modifier: Modifier = Modifier) {
    val scale = remember { Animatable(1f) }
    val float = remember { Animatable(1f) }
    var floating by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pop?.second) {
        val (added, _) = pop ?: return@LaunchedEffect
        launch { scale.snapTo(.3f); scale.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = .42f, stiffness = 520f)) }
        if (reactionAnimation(added) == null) {
            floating = added
            float.snapTo(0f); float.animateTo(1f, tween(900)); floating = null
        }
    }
    // Each kind once, with how many when more than one person chose it.
    val kinds = remember(reactions) { reactions.groupingBy { it }.eachCount().entries.toList() }
    val badge = if (outgoing) palette.incoming else palette.raised
    Box(modifier, contentAlignment = if (outgoing) Alignment.CenterStart else Alignment.CenterEnd) {
        Row(Modifier.graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (outgoing) 0f else 1f, 1f)
            }
            .border(2.dp, palette.bg, RoundedCornerShape(50))
            .padding(2.dp)
            .background(badge, RoundedCornerShape(50))
            .heightIn(min = 26.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            for ((emoji, count) in kinds) {
                Text(emoji, fontSize = 14.sp)
                if (count > 1) Text("$count", Modifier.padding(end = 2.dp), color = bubbleTextColor(badge).copy(alpha = .7f),
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        floating?.let { emoji ->
            Text(emoji, Modifier.graphicsLayer {
                translationY = -float.value * 70.dp.toPx()
                alpha = 1f - float.value
                scaleX = 1f + float.value; scaleY = 1f + float.value
            }, fontSize = 22.sp)
        }
    }
}

@Composable
private fun EmojiReactionDialog(close: () -> Unit, react: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val emoji = input.trim()
    FormPage(
        onDismissRequest = close,
        title = { Text("Choose an emoji") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(input, { if (it.length <= 64) input = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("Emoji") },
                    supportingText = { Text("Use your keyboard’s emoji picker or paste one emoji.") })
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    listOf("🎉", "😂", "🔥", "🙌", "👀", "✅").forEach { suggestion ->
                        IconButton(onClick = { input = suggestion },
                            modifier = Modifier.size(45.dp).semantics { contentDescription = "Use $suggestion" }) {
                            Text(suggestion, fontSize = 23.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = isReactionEmoji(emoji), onClick = { react(emoji) }) { Text("React") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

internal fun Modifier.bubbleTail(fill: Color, enabled: Boolean, outgoing: Boolean): Modifier =
    if (!enabled) this else drawBehind { drawMessagesTail(fill, outgoing, 18.dp.toPx()) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(
    draft: String, changed: (String) -> Unit, palette: Palette, sendColor: Color,
    hint: String, label: String, sim: String?, chooseSim: Runnable?, focus: FocusRequester,
    hasAttachment: Boolean, attach: (() -> Unit)?, longSend: (() -> Unit)? = null, voice: (() -> Unit)? = null,
    receive: ((Uri, String) -> Unit)? = null,
    /** Touch and hold the mic picks how to send (as holding Send does); the menu draws in [serviceMenu]. */
    pickService: (() -> Unit)? = null,
    serviceMenu: @Composable () -> Unit = {},
    /** The sample inbox's sender choice, as a small round button beside +. */
    sender: (@Composable () -> Unit)? = null,
    send: () -> Unit,
) {
    val motion = rememberMotionOn(palette.appearance.speed)
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sim != null && chooseSim != null) {
            TextButton(onClick = chooseSim::run, contentPadding = PaddingValues(horizontal = 7.dp), modifier = Modifier.heightIn(min = ios(36))) {
                Text(sim, style = AppleText.footnote, color = palette.action)
            }
        }
        // The round gray + opens photos, the camera, files, and the apps (effects, games, polls…).
        if (attach != null) Box(Modifier.padding(bottom = ios(2)).size(ios(32)).clip(CircleShape).background(palette.fill)
            .clickable(onClickLabel = "Attach", onClick = attach).semantics { contentDescription = "Attach" },
            contentAlignment = Alignment.Center) {
            DrawGlyph(Glyph.Plus, palette.muted, Modifier.size(ios(19)), weight = 1.3f)
        }
        sender?.let { Box(Modifier.padding(bottom = ios(2))) { it() } }
        // The field: a thin outline, fully round, 36 points tall for one line.
        Box(Modifier.weight(1f).clip(RoundedCornerShape(ios(18))).background(palette.toolbar)
            .border(1.dp, palette.fieldEdge, RoundedCornerShape(ios(18)))) {
            Row(Modifier.fillMaxWidth().heightIn(min = ios(36)).padding(start = ios(12), end = ios(3), top = ios(3), bottom = ios(3)),
                verticalAlignment = Alignment.Bottom) {
                // The text lives in a TextFieldState so keyboards can insert GIFs and stickers straight into the chat.
                val field = androidx.compose.foundation.text.input.rememberTextFieldState(draft)
                val latestDraft by rememberUpdatedState(draft)
                val latestChanged by rememberUpdatedState(changed)
                LaunchedEffect(draft) {
                    if (field.text.toString() != draft) field.edit { replace(0, length, draft) }
                }
                LaunchedEffect(field) {
                    snapshotFlow { field.text.toString() }.collect { if (it != latestDraft) latestChanged(it) }
                }
                val latestReceive by rememberUpdatedState(receive)
                val type = AppleText.body
                BasicTextField(
                    state = field,
                    lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(1, 5),
                    modifier = Modifier.weight(1f).focusRequester(focus).padding(top = ios(4), bottom = ios(4), end = 5.dp)
                        .semantics { contentDescription = label }
                        .then(if (receive == null) Modifier else Modifier.contentReceiver { content ->
                            val clip = content.clipEntry.clipData
                            var rest: androidx.compose.foundation.content.TransferableContent? = content
                            for (index in 0 until clip.itemCount) {
                                val uri = clip.getItemAt(index).uri ?: continue
                                val type = clip.description.getMimeType(0) ?: "image/*"
                                latestReceive?.invoke(uri, type)
                                rest = null
                            }
                            rest
                        }),
                    textStyle = type.copy(color = palette.toolbarInk),
                    cursorBrush = SolidColor(palette.action),
                    decorator = { inner ->
                        Box {
                            if (draft.isEmpty()) Text(hint, style = type, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                    },
                )
                // How to send (touch and hold the mic or Send, or + → Send with): the menu opens here, at the field's end.
                Box(Modifier.align(Alignment.CenterVertically)) { serviceMenu() }
                val ready = draft.isNotBlank() || hasAttachment
                // The send arrow springs in once there's something to send.
                val grow = remember { Animatable(if (ready) 1f else 0f) }
                LaunchedEffect(ready) {
                    val to = if (ready) 1f else 0f
                    if (motion) grow.animateTo(to, androidx.compose.animation.core.spring(dampingRatio = .55f, stiffness = 700f)) else grow.snapTo(to)
                }
                // With nothing typed, the button records a voice message instead.
                if (!ready && voice != null) Box(Modifier.size(ios(30)).clip(CircleShape)
                    .combinedClickable(onClickLabel = "Record voice message", onClick = voice,
                        onLongClickLabel = if (pickService != null) "Choose how to send" else null, onLongClick = pickService)
                    .semantics { contentDescription = "Record voice message" }, contentAlignment = Alignment.Center) {
                    DrawGlyph(Glyph.Mic, palette.muted, Modifier.size(ios(21)), weight = 1.05f)
                } else
                // Touch and hold Send to pick another protocol, such as SMS instead of RCS.
                Box(Modifier.size(ios(30)).clip(CircleShape).combinedClickable(enabled = ready, role = Role.Button,
                    onLongClickLabel = if (longSend != null) "Choose how to send" else null,
                    onLongClick = longSend, onClick = send)
                    .semantics { contentDescription = "Send message" }, contentAlignment = Alignment.Center) {
                    val color = if (ready) Color(MessageStyle.filledControl(sendColor.toArgb())) else palette.fill
                    Box(Modifier.size(ios(28)).graphicsLayer { val g = .55f + .45f * grow.value; scaleX = g; scaleY = g }
                        .background(color, CircleShape), contentAlignment = Alignment.Center) {
                        DrawGlyph(Glyph.Send, if (ready) Color(MessageStyle.filledControlInk(sendColor.toArgb()))
                            else palette.muted, Modifier.size(ios(16)), weight = 1.7f)
                    }
                }
            }
        }
    }
}

private object AvatarCache {
    private val photos = android.util.LruCache<String, ImageBitmap>(120)
    fun get(key: String): ImageBitmap? = photos.get(key)
    fun put(key: String, photo: ImageBitmap) { photos.put(key, photo) }
}

@Composable
internal fun Avatar(initials: String, seed: String, size: Int, photo: Int = 0, photoUri: Uri? = null, photoRevision: Int = 0) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Decoded photos are kept for the whole app run, so scrolling and coming back never flash initials.
    val cacheKey = photoUri?.let { "$it@$photoRevision" }
    val thumbnail by produceState(cacheKey?.let { AvatarCache.get(it) }, photoUri, photoRevision) {
        if (cacheKey == null) { value = null; return@produceState }
        AvatarCache.get(cacheKey)?.let { value = it; return@produceState }
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(photoUri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it)?.asImageBitmap()
                }
            } catch (_: java.io.IOException) { null }
              catch (_: SecurityException) { null }
              catch (_: IllegalArgumentException) { null }
        }?.also { AvatarCache.put(cacheKey, it) }
    }
    thumbnail?.let {
        Image(it, contentDescription = null, modifier = Modifier.size(size.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        return
    }
    if (photo != 0) {
        Image(painterResource(photo), contentDescription = null,
            modifier = Modifier.size(size.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        return
    }
    val colors = remember(seed) {
        val palettes = listOf(0xff466c9d to 0xff173b72, 0xff8069a4 to 0xff513477,
            0xff277c78 to 0xff07504e, 0xffb06153 to 0xff803641, 0xff686f9a to 0xff424969)
        val (light, dark) = palettes[Math.floorMod(seed.hashCode(), palettes.size)]
        Brush.linearGradient(listOf(Color(light), Color(dark)))
    }
    Box(Modifier.size(size.dp).background(colors, CircleShape), contentAlignment = Alignment.Center) {
        if (initials.isBlank()) DrawGlyph(Glyph.Person, Color.White, Modifier.size((size / 2).dp))
        else Text(initials, fontSize = (size / 3).sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

internal enum class Glyph { Settings, Filter, Compose, Search, Close, Back, Forward, More, Send, Person,
    Plus, Photo, Camera, Document, Music, Pin, Mic, Play, Pause, Video, Stop, Money, Gif, Sticker, Poll, Calendar, Chess, Brush, Sparkle, Dice,
    /** An outlined bell with a slash: a muted chat or server. */
    Muted,
    /** A plug: an IRC, Matrix, or XMPP chat's server is connected (or connecting). */
    Plug,
    /** The plug with a slash, like Muted's: not connected, or turned off. */
    Unplugged,
    /** An onion bulb (an original drawing, not Tor's logo): this chat's connection goes through Tor right now. */
    Onion,
    /** The Messages look's own drawings: calls, the bubble menu's actions, and the inbox swipe buttons. */
    Phone, Reply, ForwardArrow, Copy, Trash, Share, Info, Download, Unread, Pushpin, Archive, TextCursor }

@Composable
internal fun ActionIcon(label: String, glyph: Glyph, color: Color, action: () -> Unit) {
    IconButton(onClick = action, modifier = Modifier.semantics { contentDescription = label }) {
        DrawGlyph(glyph, color, Modifier.size(22.dp), weight = .92f)
    }
}

@Composable
internal fun DrawGlyph(glyph: Glyph, color: Color, modifier: Modifier, weight: Float = 1f) {
    Canvas(modifier) {
        fun point(x: Float, y: Float) = Offset(x * size.width, y * size.height)
        val stroke = 1.65.dp.toPx() * weight
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, point(x, y), point(x2, y2), stroke, StrokeCap.Round)
        when (glyph) {
            Glyph.Settings -> {
                drawCircle(color, size.minDimension * .38f, style = Stroke(stroke))
                for (index in 0..2) drawCircle(color, stroke * .62f, point(.32f + index * .18f, .5f))
            }
            Glyph.Filter -> {
                line(.14f, .25f, .86f, .25f)
                line(.26f, .50f, .74f, .50f)
                line(.40f, .75f, .60f, .75f)
            }
            Glyph.Compose -> {
                val outline = Path().apply {
                    moveTo(size.width * .55f, size.height * .18f)
                    lineTo(size.width * .20f, size.height * .18f)
                    lineTo(size.width * .20f, size.height * .83f)
                    lineTo(size.width * .84f, size.height * .83f)
                    lineTo(size.width * .84f, size.height * .50f)
                }
                drawPath(outline, color, style = Stroke(stroke, cap = StrokeCap.Round))
                line(.47f, .57f, .87f, .17f)
            }
            Glyph.Search -> {
                drawCircle(color, size.minDimension * .27f, point(.41f, .41f), style = Stroke(stroke))
                line(.62f, .62f, .86f, .86f)
            }
            Glyph.Close -> { line(.30f, .30f, .70f, .70f); line(.70f, .30f, .30f, .70f) }
            Glyph.Back -> { line(.62f, .18f, .30f, .50f); line(.30f, .50f, .62f, .82f) }
            Glyph.Forward -> { line(.32f, .18f, .66f, .50f); line(.66f, .50f, .32f, .82f) }
            Glyph.More -> for (index in 0..2) drawCircle(color, stroke * .75f, point(.24f + index * .26f, .5f))
            Glyph.Send -> { line(.5f, .82f, .5f, .22f); line(.22f, .49f, .5f, .22f); line(.5f, .22f, .78f, .49f) }
            Glyph.Person -> {
                drawCircle(color, size.width * .16f, point(.5f, .29f))
                drawOval(color, point(.15f, .48f), Size(size.width * .70f, size.height * .38f))
            }
            Glyph.Plus -> { line(.5f, .22f, .5f, .78f); line(.22f, .5f, .78f, .5f) }
            Glyph.Photo -> {
                drawRoundRect(color, point(.14f, .2f), Size(size.width * .72f, size.height * .6f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 2), style = Stroke(stroke))
                drawCircle(color, stroke * 1.2f, point(.36f, .4f))
                line(.2f, .74f, .45f, .52f); line(.45f, .52f, .6f, .64f); line(.6f, .64f, .8f, .46f)
            }
            Glyph.Camera -> {
                drawRoundRect(color, point(.12f, .3f), Size(size.width * .76f, size.height * .52f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 2), style = Stroke(stroke))
                line(.36f, .3f, .42f, .2f); line(.42f, .2f, .58f, .2f); line(.58f, .2f, .64f, .3f)
                drawCircle(color, size.minDimension * .15f, point(.5f, .56f), style = Stroke(stroke))
            }
            Glyph.Document -> {
                val outline = Path().apply {
                    moveTo(size.width * .26f, size.height * .14f); lineTo(size.width * .6f, size.height * .14f)
                    lineTo(size.width * .76f, size.height * .3f); lineTo(size.width * .76f, size.height * .86f)
                    lineTo(size.width * .26f, size.height * .86f); close()
                }
                drawPath(outline, color, style = Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                line(.36f, .5f, .66f, .5f); line(.36f, .66f, .66f, .66f)
            }
            Glyph.Music -> {
                line(.42f, .7f, .42f, .2f); line(.42f, .2f, .76f, .14f); line(.76f, .14f, .76f, .62f)
                drawCircle(color, size.minDimension * .1f, point(.33f, .72f))
                drawCircle(color, size.minDimension * .1f, point(.67f, .64f))
            }
            Glyph.Pin -> {
                drawCircle(color, size.minDimension * .24f, point(.5f, .38f), style = Stroke(stroke))
                drawCircle(color, stroke * .9f, point(.5f, .38f))
                line(.33f, .55f, .5f, .86f); line(.67f, .55f, .5f, .86f)
            }
            Glyph.Mic -> {
                drawRoundRect(color, point(.38f, .14f), Size(size.width * .24f, size.height * .44f),
                    androidx.compose.ui.geometry.CornerRadius(size.width * .12f), style = Stroke(stroke))
                drawArc(color, 0f, 180f, false, point(.26f, .3f), Size(size.width * .48f, size.height * .42f), style = Stroke(stroke))
                line(.5f, .72f, .5f, .86f)
            }
            Glyph.Play -> drawPath(Path().apply {
                moveTo(size.width * .32f, size.height * .2f); lineTo(size.width * .8f, size.height * .5f)
                lineTo(size.width * .32f, size.height * .8f); close()
            }, color)
            Glyph.Pause -> {
                drawRect(color, point(.3f, .22f), Size(size.width * .14f, size.height * .56f))
                drawRect(color, point(.56f, .22f), Size(size.width * .14f, size.height * .56f))
            }
            Glyph.Stop -> drawRoundRect(color, point(.28f, .28f), Size(size.width * .44f, size.height * .44f),
                androidx.compose.ui.geometry.CornerRadius(stroke))
            Glyph.Money -> {
                // A banknote: outline, a coin in the middle, and corner marks.
                drawRoundRect(color, point(.1f, .27f), Size(size.width * .8f, size.height * .46f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 1.4f), style = Stroke(stroke))
                drawCircle(color, size.minDimension * .11f, point(.5f, .5f), style = Stroke(stroke))
                drawCircle(color, stroke * .7f, point(.24f, .5f)); drawCircle(color, stroke * .7f, point(.76f, .5f))
            }
            Glyph.Video -> {
                drawRoundRect(color, point(.12f, .28f), Size(size.width * .5f, size.height * .44f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 2), style = Stroke(stroke))
                line(.62f, .44f, .86f, .3f); line(.86f, .3f, .86f, .7f); line(.86f, .7f, .62f, .56f)
            }
            Glyph.Gif -> {
                // A rounded tag with three short marks, read as "GIF" at small sizes.
                drawRoundRect(color, point(.1f, .26f), Size(size.width * .8f, size.height * .48f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 2), style = Stroke(stroke))
                line(.3f, .4f, .3f, .6f); line(.45f, .4f, .45f, .6f); line(.6f, .4f, .6f, .6f); line(.6f, .4f, .72f, .4f); line(.6f, .5f, .7f, .5f)
            }
            Glyph.Sticker -> {
                // A square with its corner peeled over.
                val outline = Path().apply {
                    moveTo(size.width * .2f, size.height * .2f); lineTo(size.width * .8f, size.height * .2f)
                    lineTo(size.width * .8f, size.height * .56f); lineTo(size.width * .56f, size.height * .8f)
                    lineTo(size.width * .2f, size.height * .8f); close()
                }
                drawPath(outline, color, style = Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                line(.56f, .8f, .56f, .6f); line(.56f, .6f, .8f, .56f)
            }
            Glyph.Poll -> { line(.25f, .78f, .25f, .5f); line(.5f, .78f, .5f, .22f); line(.75f, .78f, .75f, .4f) }
            Glyph.Brush -> {
                // A pencil drawing a short squiggle.
                line(.62f, .18f, .82f, .38f); line(.62f, .18f, .3f, .5f); line(.82f, .38f, .5f, .7f); line(.3f, .5f, .5f, .7f)
                line(.3f, .5f, .24f, .76f); line(.24f, .76f, .5f, .7f)
            }
            Glyph.Calendar -> {
                drawRoundRect(color, point(.16f, .24f), Size(size.width * .68f, size.height * .6f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 1.6f), style = Stroke(stroke))
                line(.16f, .42f, .84f, .42f); line(.34f, .16f, .34f, .3f); line(.66f, .16f, .66f, .3f)
                drawCircle(color, stroke * .7f, point(.36f, .6f)); drawCircle(color, stroke * .7f, point(.5f, .6f)); drawCircle(color, stroke * .7f, point(.64f, .6f))
            }
            Glyph.Sparkle -> {
                // A four-pointed star and a small one.
                line(.45f, .14f, .45f, .76f); line(.14f, .45f, .76f, .45f)
                line(.45f, .14f, .52f, .38f); line(.45f, .76f, .38f, .52f); line(.14f, .45f, .38f, .38f); line(.76f, .45f, .52f, .52f)
                line(.78f, .66f, .78f, .86f); line(.68f, .76f, .88f, .76f)
            }
            Glyph.Dice -> {
                drawRoundRect(color, point(.2f, .2f), Size(size.width * .6f, size.height * .6f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 2f), style = Stroke(stroke))
                drawCircle(color, stroke * .9f, point(.36f, .36f)); drawCircle(color, stroke * .9f, point(.5f, .5f)); drawCircle(color, stroke * .9f, point(.64f, .64f))
            }
            Glyph.Chess -> {
                // A pawn: head, collar, and base.
                drawCircle(color, size.minDimension * .12f, point(.5f, .28f), style = Stroke(stroke))
                line(.38f, .46f, .62f, .46f); line(.43f, .46f, .37f, .74f); line(.57f, .46f, .63f, .74f); line(.28f, .8f, .72f, .8f)
            }
            Glyph.Phone -> {
                // A handset, tilted: earpiece, curved grip, and mouthpiece.
                val handset = Path().apply {
                    moveTo(size.width * .28f, size.height * .14f)
                    lineTo(size.width * .40f, size.height * .16f)
                    lineTo(size.width * .46f, size.height * .34f)
                    lineTo(size.width * .37f, size.height * .42f)
                    cubicTo(size.width * .43f, size.height * .54f, size.width * .50f, size.height * .61f, size.width * .60f, size.height * .66f)
                    lineTo(size.width * .68f, size.height * .57f)
                    lineTo(size.width * .86f, size.height * .63f)
                    lineTo(size.width * .87f, size.height * .75f)
                    cubicTo(size.width * .80f, size.height * .86f, size.width * .64f, size.height * .88f, size.width * .50f, size.height * .78f)
                    cubicTo(size.width * .34f, size.height * .67f, size.width * .22f, size.height * .52f, size.width * .15f, size.height * .36f)
                    cubicTo(size.width * .11f, size.height * .25f, size.width * .18f, size.height * .16f, size.width * .28f, size.height * .14f)
                    close()
                }
                drawPath(handset, color, style = Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            Glyph.Reply -> {
                // A curved arrow turning back to the left.
                val curve = Path().apply {
                    moveTo(size.width * .80f, size.height * .78f)
                    cubicTo(size.width * .80f, size.height * .52f, size.width * .62f, size.height * .42f, size.width * .26f, size.height * .42f)
                }
                drawPath(curve, color, style = Stroke(stroke, cap = StrokeCap.Round))
                line(.26f, .42f, .44f, .24f); line(.26f, .42f, .44f, .60f)
            }
            Glyph.ForwardArrow -> {
                val curve = Path().apply {
                    moveTo(size.width * .20f, size.height * .78f)
                    cubicTo(size.width * .20f, size.height * .52f, size.width * .38f, size.height * .42f, size.width * .74f, size.height * .42f)
                }
                drawPath(curve, color, style = Stroke(stroke, cap = StrokeCap.Round))
                line(.74f, .42f, .56f, .24f); line(.74f, .42f, .56f, .60f)
            }
            Glyph.Copy -> {
                drawRoundRect(color, point(.34f, .30f), Size(size.width * .46f, size.height * .54f),
                    androidx.compose.ui.geometry.CornerRadius(stroke * 1.6f), style = Stroke(stroke))
                val back = Path().apply {
                    moveTo(size.width * .22f, size.height * .66f); lineTo(size.width * .22f, size.height * .22f)
                    quadraticTo(size.width * .22f, size.height * .16f, size.width * .28f, size.height * .16f)
                    lineTo(size.width * .62f, size.height * .16f)
                }
                drawPath(back, color, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Glyph.Trash -> {
                line(.18f, .26f, .82f, .26f); line(.40f, .26f, .42f, .16f); line(.42f, .16f, .58f, .16f); line(.58f, .16f, .60f, .26f)
                val can = Path().apply {
                    moveTo(size.width * .26f, size.height * .26f); lineTo(size.width * .30f, size.height * .84f)
                    lineTo(size.width * .70f, size.height * .84f); lineTo(size.width * .74f, size.height * .26f)
                }
                drawPath(can, color, style = Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                line(.43f, .40f, .44f, .70f); line(.57f, .40f, .56f, .70f)
            }
            Glyph.Share -> {
                val box = Path().apply {
                    moveTo(size.width * .36f, size.height * .40f); lineTo(size.width * .24f, size.height * .40f)
                    lineTo(size.width * .24f, size.height * .86f); lineTo(size.width * .76f, size.height * .86f)
                    lineTo(size.width * .76f, size.height * .40f); lineTo(size.width * .64f, size.height * .40f)
                }
                drawPath(box, color, style = Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                line(.5f, .60f, .5f, .12f); line(.36f, .26f, .5f, .12f); line(.5f, .12f, .64f, .26f)
            }
            Glyph.Info -> {
                drawCircle(color, size.minDimension * .38f, style = Stroke(stroke))
                drawCircle(color, stroke * .8f, point(.5f, .32f))
                line(.5f, .46f, .5f, .70f)
            }
            Glyph.Download -> {
                line(.5f, .14f, .5f, .64f); line(.32f, .47f, .5f, .65f); line(.5f, .65f, .68f, .47f); line(.2f, .84f, .8f, .84f)
            }
            Glyph.Unread -> {
                // A message bubble with a dot on its corner.
                drawRoundRect(color, point(.14f, .26f), Size(size.width * .56f, size.height * .48f),
                    androidx.compose.ui.geometry.CornerRadius(size.width * .2f), style = Stroke(stroke))
                drawCircle(color, size.minDimension * .13f, point(.76f, .26f))
            }
            Glyph.Pushpin -> {
                // A thumbtack: round head, a collar, and the point.
                drawCircle(color, size.minDimension * .17f, point(.5f, .26f), style = Stroke(stroke))
                line(.30f, .52f, .70f, .52f); line(.40f, .40f, .38f, .52f); line(.60f, .40f, .62f, .52f); line(.5f, .52f, .5f, .88f)
            }
            Glyph.Archive -> {
                drawRoundRect(color, point(.14f, .20f), Size(size.width * .72f, size.height * .18f),
                    androidx.compose.ui.geometry.CornerRadius(stroke), style = Stroke(stroke))
                val body = Path().apply {
                    moveTo(size.width * .20f, size.height * .38f); lineTo(size.width * .20f, size.height * .80f)
                    lineTo(size.width * .80f, size.height * .80f); lineTo(size.width * .80f, size.height * .38f)
                }
                drawPath(body, color, style = Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                line(.40f, .52f, .60f, .52f)
            }
            Glyph.TextCursor -> {
                // An I-beam between two small letters' worth of space.
                line(.5f, .2f, .5f, .8f); line(.38f, .2f, .62f, .2f); line(.38f, .8f, .62f, .8f)
            }
            Glyph.Muted -> {
                // The same outline as FluidMessages Web's (chats.js muteMark), on a 16-unit grid: a bell with a flared
                // base, its clapper, and a slash across.
                fun at(x: Float, y: Float) = Offset(x / 16f * size.width, y / 16f * size.height)
                val bell = Path().apply {
                    moveTo(at(4f, 10.8f).x, at(4f, 10.8f).y)
                    lineTo(at(4f, 7.5f).x, at(4f, 7.5f).y)
                    cubicTo(at(4f, 5.1f).x, at(4f, 5.1f).y, at(5.8f, 3.5f).x, at(5.8f, 3.5f).y, at(8f, 3.5f).x, at(8f, 3.5f).y)
                    cubicTo(at(10.2f, 3.5f).x, at(10.2f, 3.5f).y, at(12f, 5.1f).x, at(12f, 5.1f).y, at(12f, 7.5f).x, at(12f, 7.5f).y)
                    lineTo(at(12f, 10.8f).x, at(12f, 10.8f).y)
                    lineTo(at(13.3f, 12.2f).x, at(13.3f, 12.2f).y)
                    lineTo(at(2.7f, 12.2f).x, at(2.7f, 12.2f).y)
                    close()
                }
                drawPath(bell, color, style = Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawArc(color, 0f, 180f, false, at(6.5f, 12.2f), Size(3f / 16f * size.width, 3f / 16f * size.height),
                    style = Stroke(stroke, cap = StrokeCap.Round))
                drawLine(color, at(2.2f, 2.2f), at(13.8f, 13.8f), stroke, StrokeCap.Round)
            }
            Glyph.Plug, Glyph.Unplugged -> {
                // The same outline as FluidMessages Web's (connections.js connectionMark), on a 16-unit grid: two
                // prongs, the plug's rounded body, and its cord; a slash across while not connected.
                fun at(x: Float, y: Float) = Offset(x / 16f * size.width, y / 16f * size.height)
                drawLine(color, at(6f, 2f), at(6f, 5.2f), stroke, StrokeCap.Round)
                drawLine(color, at(10f, 2f), at(10f, 5.2f), stroke, StrokeCap.Round)
                val body = Path().apply {
                    moveTo(at(4.4f, 5.2f).x, at(4.4f, 5.2f).y)
                    lineTo(at(11.6f, 5.2f).x, at(11.6f, 5.2f).y)
                    lineTo(at(11.6f, 7.8f).x, at(11.6f, 7.8f).y)
                    cubicTo(at(11.6f, 9.8f).x, at(11.6f, 9.8f).y, at(10f, 11.4f).x, at(10f, 11.4f).y, at(8f, 11.4f).x, at(8f, 11.4f).y)
                    cubicTo(at(6f, 11.4f).x, at(6f, 11.4f).y, at(4.4f, 9.8f).x, at(4.4f, 9.8f).y, at(4.4f, 7.8f).x, at(4.4f, 7.8f).y)
                    close()
                }
                drawPath(body, color, style = Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawLine(color, at(8f, 11.4f), at(8f, 14f), stroke, StrokeCap.Round)
                if (glyph == Glyph.Unplugged) drawLine(color, at(2.5f, 2.5f), at(13.5f, 13.5f), stroke, StrokeCap.Round)
            }
            Glyph.Onion -> {
                // The same outline as FluidMessages Web's (tor.js torMark), on a 16-unit grid: a round bulb that
                // narrows to its top, one seam down the middle, and a short sprout with a leaf.
                fun at(x: Float, y: Float) = Offset(x / 16f * size.width, y / 16f * size.height)
                val bulb = Path().apply {
                    moveTo(at(8f, 3.4f).x, at(8f, 3.4f).y)
                    cubicTo(at(8.6f, 5.2f).x, at(8.6f, 5.2f).y, at(13f, 6.8f).x, at(13f, 6.8f).y, at(13f, 10.2f).x, at(13f, 10.2f).y)
                    cubicTo(at(13f, 12.7f).x, at(13f, 12.7f).y, at(10.8f, 14.2f).x, at(10.8f, 14.2f).y, at(8f, 14.2f).x, at(8f, 14.2f).y)
                    cubicTo(at(5.2f, 14.2f).x, at(5.2f, 14.2f).y, at(3f, 12.7f).x, at(3f, 12.7f).y, at(3f, 10.2f).x, at(3f, 10.2f).y)
                    cubicTo(at(3f, 6.8f).x, at(3f, 6.8f).y, at(7.4f, 5.2f).x, at(7.4f, 5.2f).y, at(8f, 3.4f).x, at(8f, 3.4f).y)
                    close()
                }
                drawPath(bulb, color, style = Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawLine(color, at(8f, 7f), at(8f, 12.2f), stroke, StrokeCap.Round)
                drawLine(color, at(8f, 3.4f), at(8f, 1.6f), stroke, StrokeCap.Round)
                drawLine(color, at(8f, 2.6f), at(9.8f, 1.5f), stroke, StrokeCap.Round)
            }
        }
    }
}

/** The muted mark beside a header's lock, a row's protocol tags, and a server's heading. Tappable when [open] is set. */
@Composable
internal fun MutedMark(label: String, color: Color, modifier: Modifier = Modifier, size: Int = 13, open: (() -> Unit)? = null) {
    val base = if (open == null) modifier.semantics { contentDescription = label }
        else modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Change or unmute") { open() }.semantics { contentDescription = label }
    Box(base.padding(if (open == null) 0.dp else 3.dp)) { DrawGlyph(Glyph.Muted, color, Modifier.size(size.dp)) }
}

internal fun accessibleBubbleFill(color: Color): Color {
    if (!isChromaticBubble(color) || color.luminance() <= .1833f) return color
    // Preserve hue while making white text meet 4.5:1 against light, saturated colors.
    var light = 0f
    var dark = 1f
    repeat(12) {
        val middle = (light + dark) / 2f
        if (lerp(color, Color.Black, middle).luminance() <= .1833f) dark = middle else light = middle
    }
    return lerp(color, Color.Black, dark)
}

private fun isChromaticBubble(color: Color): Boolean {
    return maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue) >= .12f
}

internal fun bubbleTextColor(background: Color) =
    if (isChromaticBubble(background)) Color.White else Color(MessageStyle.textOn(background.toArgb()))

private fun mount(root: LinearLayout, prefs: SharedPreferences, profile: ChatProfile? = null, content: @Composable (Palette) -> Unit) {
    val base = Appearance.read(prefs)
    val resolved = if (profile == null) base else resolveChatAppearance(base, profile)
    val palette = Palette(resolved)
    val view = ComposeView(root.context)
    view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    view.setContent {
        AppTheme(resolved) { content(palette) }
    }
    root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
}


/**
 * A small inbox drawn with the real inbox row, search, and dock code, so toolbar finish, search
 * position, density, and protocol tags preview exactly as they will look.
 */
@Composable
internal fun InboxPreview(appearance: Appearance) {
    val palette = Palette(appearance)
    val dock = appearance.searchPosition == "bottom"
    val rows = listOf(
        ThreadRow("preview-maya", "Maya Chen", "MC", "See you there!", "9:41 AM", true, false, R.drawable.sample_maya,
            protocol = "RCS · Matrix · Email"),
        ThreadRow("preview-jordan", "Jordan Ellis", "JE", "That looks like a great walk.", "Yesterday", false, false,
            R.drawable.sample_jordan, protocol = "RCS"),
        ThreadRow("preview-alerts", "Trail Alerts", "TA", "Trail update: the south entrance is open.", "Today", false, false,
            protocol = "SMS", automated = true),
        ThreadRow("preview-irc", "#radio-club", "RC", "I’ll bring the analyzer.", "Today", false, false, protocol = "IRC"),
        ThreadRow("preview-nearby", "Sam Rivera", "SR", "I’m by the lake shelter.", "Today", false, false, protocol = "Nearby"),
    )
    WallpaperSurface("none", palette.bg, Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(bottom = if (dock) 70.dp else 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DrawGlyph(Glyph.Settings, palette.inboxAction, Modifier.padding(12.dp).size(22.dp))
                    Spacer(Modifier.weight(1f))
                    if (!dock) DrawGlyph(Glyph.Compose, palette.inboxAction, Modifier.padding(12.dp).size(22.dp))
                    DrawGlyph(Glyph.Filter, palette.inboxAction, Modifier.padding(12.dp).size(22.dp))
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text("Messages", color = palette.ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    if (!dock) SearchBox("", palette) {}
                }
                Column(Modifier.padding(top = 4.dp)) {
                    for (row in rows) ConversationRow(row, palette, true, {}, {}, null)
                }
            }
            if (dock) {
                val dockColor = if (appearance.toolbarFinish == "plain") palette.bg else palette.toolbar
                Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    color = dockColor, shape = RoundedCornerShape(27.dp), border = BorderStroke(1.dp, palette.edge)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SearchBox("", palette, inDock = true) {} }
                        DrawGlyph(Glyph.Compose, palette.toolbarAction, Modifier.padding(14.dp).size(22.dp))
                    }
                }
            }
        }
    }
}


private val nickHues = listOf(0xff3b82c4, 0xffc0504d, 0xff2f9e6e, 0xff9b59b6, 0xffd4842a, 0xff1f9bb0, 0xffc2457a, 0xff6d8a2b)

/** A stable color per nickname, shaded for the background like other text colors. */
@Composable
private fun nickColor(nick: String, palette: Palette): Color {
    val base = Color(nickHues[Math.floorMod(nick.lowercase().hashCode(), nickHues.size)].toInt())
    return if (palette.appearance.dark) lerp(base, Color.White, .25f) else accessibleBubbleFill(base)
}

@Composable
private fun ChannelEvent(line: ChatLine, palette: Palette, tint: Color) {
    val ink = if (palette.appearance.dark) tint else accessibleBubbleFill(tint)
    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
        // A chat setting notice shows only its note, not the line meant for other apps.
        val text = remember(line.text) { parseChatNotice(line.text)?.let(::chatNoticeLabel) ?: line.text }
        Text(text + if (line.time.isNotEmpty()) " · " + line.time else "",
            Modifier.border(1.dp, ink.copy(alpha = .7f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
            color = ink, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}


/** Two or more chats that look like the same person, offered for merging (ChatMerges). */
internal data class MergeSuggestion(val title: String, val detail: String, val review: Runnable, val dismiss: Runnable)

@Composable
private fun MergeSuggestionCard(offer: MergeSuggestion, palette: Palette) {
    Column(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 10.dp)
        .clip(RoundedCornerShape(14.dp)).background(palette.wash).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(offer.title, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(offer.detail, color = palette.muted, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = offer.review::run, colors = ButtonDefaults.buttonColors(containerColor = palette.inboxAction,
                contentColor = Color(MessageStyle.textOn(palette.inboxAction.toArgb())))) { Text("Review") }
            OutlinedButton(onClick = offer.dismiss::run) { Text("Not the same", color = palette.ink) }
        }
    }
}


/**
 * Pinned chats as large circles with first names, three to a row, above the chat list (the Messages look). An unread
 * pin shows a blue dot and its newest message in a small bubble above the circle. Holding one opens its menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedCircles(pins: List<ThreadRow>, palette: Palette, open: (String) -> Unit, menu: ((String) -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in pins.chunked(3)) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            for (pin in row) Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                .combinedClickable(onClickLabel = "Open ${pin.name}", onClick = { open(pin.id) },
                    onLongClick = menu?.let { action -> { action(pin.id) } })
                .padding(vertical = 4.dp).semantics { contentDescription = pin.name + if (pin.unread) ", unread" else "" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (pin.unread && pin.preview.isNotBlank()) Text(pin.preview, Modifier.widthIn(max = 100.dp)
                    .background(palette.incoming, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                    color = bubbleTextColor(palette.incoming), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Box {
                    if (pin.members.size > 1 && pin.photo == 0 && pin.photoUri == null) GroupAvatar(pin.members, 74, palette.bg)
                    else Avatar(pin.initials, pin.name, 74, pin.photo, pin.photoUri, pin.photoRevision)
                    if (pin.unread) Box(Modifier.align(Alignment.TopStart).size(18.dp).background(palette.bg, CircleShape).padding(3.dp)
                        .background(palette.inboxAction, CircleShape))
                    if (pin.muted.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).background(palette.bg, CircleShape)
                        .padding(3.dp)) { MutedMark(pin.muted, palette.muted, size = 16) }
                }
                Text(pin.name.substringBefore(' '), color = palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
