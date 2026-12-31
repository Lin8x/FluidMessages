package org.fluidmessages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * The Messages look's shared pieces: the press-and-hold focus (lifted bubble, tapback bar, and action menu over a
 * blurred chat), the swipe-left timestamps, inbox row swipe actions, and the curled bubble tail. Everything here is an
 * original drawing; motion follows the app's motion speed and Android's Remove animations.
 */

/**
 * The Messages look's type scale, in the system sans: the sizes, weights, line heights, and tracking of a familiar phone's
 * text styles (large title, headline, body, subheadline, footnote, captions). Shared by the inbox, chat, and composer.
 */
internal object AppleText {
    private fun style(size: Float, line: Float, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = Inter, fontSize = (size * appleScale).sp, lineHeight = (line * appleScale).sp, fontWeight = weight,
            letterSpacing = appleTracking(size).sp)
    val largeTitle get() = style(34f, 41f, FontWeight.Bold)
    val title3 get() = style(20f, 25f, FontWeight.SemiBold)
    val headline get() = style(17f, 22f, FontWeight.SemiBold)
    val body get() = style(17f, 22f)
    val callout get() = style(16f, 21f)
    val subheadline get() = style(15f, 20f)
    val footnote get() = style(13f, 18f)
    val caption1 get() = style(12f, 16f)
    val caption2 get() = style(11f, 13f)
}

/**
 * How much bigger this screen is than the familiar 393-point phone the Messages look's measurements come from, so
 * text and bubbles take the same share of the width (1.046 on a 411 dp screen). Set by AppTheme from the window width;
 * text stays in sp, so Android's font size and display size settings still scale everything on top.
 */
internal var appleScale = 1f

/** A familiar phone's point value, scaled to this screen's width. */
internal fun ios(points: Float) = (points * appleScale).dp
internal fun ios(points: Int) = (points * appleScale).dp

/** Motion is on: the app's motion speed isn't off, and Android's animator scale isn't zero (Remove animations). */
@Composable
internal fun rememberMotionOn(speed: Int): Boolean {
    val context = LocalContext.current
    return remember(speed) {
        speed > 0 && android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

/** One line of a bubble's action menu, with its glyph on the trailing side. */
internal class BubbleMenuItem(val label: String, val glyph: Glyph?, val destructive: Boolean = false, val run: () -> Unit)

/** A held bubble: where it sits (root coordinates), which side, the reactions bar's state, and its menu. */
internal class BubbleFocusRequest(
    val id: String,
    val bounds: Rect,
    val outgoing: Boolean,
    /** Your current reaction on it, highlighted in the bar. */
    val current: String?,
    val react: (String) -> Unit,
    /** The bar's + : any emoji. */
    val moreEmoji: () -> Unit,
    val items: List<BubbleMenuItem>,
)

/**
 * The chat's press-and-hold state. The held bubble draws itself into [layer] instead of in place while [shownId] is
 * set, so the overlay can lift it over the blurred chat; [progress] (0 to 1) drives the blur and dim.
 */
@Stable
internal class BubbleFocusState(val layer: GraphicsLayer) {
    var request by mutableStateOf<BubbleFocusRequest?>(null)
    var shownId by mutableStateOf<String?>(null)
    var progress by mutableFloatStateOf(0f)
}

internal val LocalBubbleFocus = staticCompositionLocalOf<BubbleFocusState?> { null }

/** How far the chat is pulled left to show each message's time (px); springs back on release. */
@Stable
internal class TimeReveal {
    var offset by mutableFloatStateOf(0f)
}

internal val LocalTimeReveal = staticCompositionLocalOf<TimeReveal?> { null }

/** The reactions bar, in the familiar order: heart, thumbs up, thumbs down, laugh, exclamation, question. */
internal val TAPBACK_ORDER = listOf(SmsReaction.LOVE, SmsReaction.LIKE, SmsReaction.DISLIKE, SmsReaction.LAUGH,
    SmsReaction.EMPHASIZE, SmsReaction.QUESTION)

/**
 * The press-and-hold overlay: a dim over the blurred chat, the held bubble lifted (moved up or down so everything
 * fits), the tapback bar springing in above it, and the action menu below it. Tapping outside or Back closes it.
 */
@Composable
internal fun BubbleFocusOverlay(state: BubbleFocusState, palette: Palette, motion: Boolean) {
    var shown by remember { mutableStateOf<BubbleFocusRequest?>(null) }
    val target = state.request
    val lift = remember { Animatable(0f) }
    LaunchedEffect(target) {
        if (target != null) {
            shown = target
            state.shownId = target.id
            if (motion) lift.animateTo(1f, spring(dampingRatio = .74f, stiffness = 480f)) { state.progress = value.coerceIn(0f, 1f) }
            else lift.snapTo(1f)
            state.progress = 1f
        } else if (shown != null) {
            if (motion) lift.animateTo(0f, spring(dampingRatio = 1f, stiffness = 700f)) { state.progress = value.coerceIn(0f, 1f) }
            else lift.snapTo(0f)
            state.progress = 0f
            state.shownId = null
            shown = null
        }
    }
    val request = shown ?: return
    BackHandler(state.request != null) { state.request = null }
    val dark = palette.appearance.dark
    val raised = palette.raised
    val red = Color(MessageStyle.Swatch.RED.color(dark, palette.appearance.contrast))
    val pops = remember(request) { TAPBACK_ORDER.indices.map { Animatable(if (motion) 0f else 1f) } + Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(request) {
        if (!motion) return@LaunchedEffect
        pops.forEachIndexed { index, pop ->
            launch { delay(40L + index * 28L); pop.animateTo(1f, spring(dampingRatio = .45f, stiffness = 650f)) }
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val density = LocalDensity.current
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val bounds = request.bounds.translate(-origin)
        val margin = with(density) { 12.dp.toPx() }
        val barHeight = with(density) { 50.dp.toPx() }
        val barWidth = with(density) { (40 * (TAPBACK_ORDER.size + 1) + 12).dp.toPx() }
        val gap = with(density) { 8.dp.toPx() }
        val row = with(density) { 44.dp.toPx() }
        val menuWidth = with(density) { 250.dp.toPx() }
        val menuHeight = minOf(request.items.size * row, height * .46f)
        // A tall photo or set shrinks so the bar, the bubble, and the menu all fit.
        val room = height - 2 * margin - barHeight - 2 * gap - menuHeight
        val scale = if (bounds.height > room && room > 0) (room / bounds.height).coerceAtLeast(.3f) else 1.03f
        val lifted = bounds.height * scale
        val minTop = margin + barHeight + gap
        val maxTop = height - margin - menuHeight - gap - lifted
        val top = if (maxTop >= minTop) bounds.top.coerceIn(minTop, maxTop) else minTop
        fun progress() = lift.value
        fun currentTop() = bounds.top + (top - bounds.top) * progress()
        fun currentScale() = 1f + (scale - 1f) * progress()
        val sideX = { span: Float -> (if (request.outgoing) bounds.right - span else bounds.left).coerceIn(margin, maxOf(margin, width - margin - span)) }
        // The dim; the chat behind it blurs with the same progress (ConversationScreen).
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
            .background(Color.Black.copy(alpha = if (dark) .42f else .2f))
            .pointerInput(Unit) { detectTapGestures { state.request = null } })
        // The held bubble, drawn from its own recording.
        Box(Modifier.offset { IntOffset(bounds.left.roundToInt(), currentTop().roundToInt()) }
            .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
            .graphicsLayer {
                val grow = currentScale()
                scaleX = grow; scaleY = grow
                transformOrigin = TransformOrigin(if (request.outgoing) 1f else 0f, 0f)
            }
            .drawWithContent { drawLayer(state.layer) }
            .pointerInput(Unit) { detectTapGestures { state.request = null } })
        // The tapback bar, above the bubble on its side.
        Row(Modifier.offset { IntOffset(sideX(barWidth).roundToInt(), (currentTop() - gap - barHeight).roundToInt()) }
            .graphicsLayer {
                val p = progress()
                alpha = p.coerceIn(0f, 1f)
                val grow = .55f + .45f * p
                scaleX = grow; scaleY = grow
                transformOrigin = TransformOrigin(if (request.outgoing) 1f else 0f, 1f)
            }
            .shadow(14.dp, RoundedCornerShape(26.dp), clip = false)
            .clip(RoundedCornerShape(26.dp)).background(raised).height(50.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TAPBACK_ORDER.forEachIndexed { index, reaction ->
                val chosen = request.current == reaction.symbol
                Box(Modifier.size(40.dp).graphicsLayer { val p = pops[index].value; scaleX = .3f + .7f * p; scaleY = .3f + .7f * p; alpha = p.coerceIn(0f, 1f) }
                    .clip(CircleShape).background(if (chosen) palette.inboxAction.copy(alpha = .28f) else Color.Transparent)
                    .clickable(onClickLabel = reaction.title) { state.request = null; request.react(reaction.symbol) }
                    .semantics { contentDescription = reaction.title }, contentAlignment = Alignment.Center) {
                    Text(reaction.symbol, fontSize = 23.sp)
                }
            }
            Box(Modifier.size(40.dp).graphicsLayer { val p = pops.last().value; scaleX = .3f + .7f * p; scaleY = .3f + .7f * p; alpha = p.coerceIn(0f, 1f) }
                .clip(CircleShape).background(palette.wash)
                .clickable { state.request = null; request.moreEmoji() }
                .semantics { contentDescription = "More emoji" }, contentAlignment = Alignment.Center) {
                DrawGlyph(Glyph.Plus, palette.muted, Modifier.size(20.dp))
            }
        }
        // The action menu, below the bubble on its side.
        Column(Modifier.offset { IntOffset(sideX(menuWidth).roundToInt(), (currentTop() + bounds.height * currentScale() + gap).roundToInt()) }
            .graphicsLayer {
                val p = progress()
                alpha = p.coerceIn(0f, 1f)
                val grow = .7f + .3f * p
                scaleX = grow; scaleY = grow
                transformOrigin = TransformOrigin(if (request.outgoing) 1f else 0f, 0f)
            }
            .width(250.dp).heightIn(max = with(density) { menuHeight.toDp() })
            .shadow(18.dp, RoundedCornerShape(14.dp), clip = false)
            .clip(RoundedCornerShape(14.dp)).background(raised).verticalScroll(rememberScrollState())) {
            request.items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(thickness = .5.dp, color = palette.edge)
                val ink = if (item.destructive) red else palette.ink
                Row(Modifier.fillMaxWidth().height(44.dp).clickable { state.request = null; item.run() }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, Modifier.weight(1f), color = ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.glyph?.let { DrawGlyph(it, ink, Modifier.size(19.dp)) }
                }
            }
        }
    }
}

/** One button behind an inbox row, revealed by swiping it. */
internal class SwipeAction(val label: String, val glyph: Glyph, val color: Color, val run: () -> Unit)

/**
 * A row that swipes like a familiar inbox: right shows [leading] (first at the edge), left shows [trailing] (first at
 * the edge). A short swipe opens the buttons; a long one runs the edge button. Tapping the row while open closes it.
 */
@Composable
internal fun SwipeActionsBox(leading: List<SwipeAction>, trailing: List<SwipeAction>, motion: Boolean, content: @Composable () -> Unit) {
    if (leading.isEmpty() && trailing.isEmpty()) { content(); return }
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val density = LocalDensity.current
    val button = with(density) { 76.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    fun settle(to: Float) = scope.launch {
        if (motion) offset.animateTo(to, spring(dampingRatio = .86f, stiffness = Spring.StiffnessMediumLow)) else offset.snapTo(to)
    }
    fun runAndClose(action: SwipeAction) { settle(0f); action.run() }
    // Sides on screen: swiping right shows the left side's buttons, which are the leading ones unless the layout is RTL.
    val left = if (rtl) trailing else leading
    val right = if (rtl) leading else trailing
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width }.clipToBounds()) {
        val shift = offset.value
        val shown = if (shift > 0f) left else if (shift < 0f) right else emptyList()
        if (shown.isNotEmpty()) Row(Modifier.matchParentSize(),
            horizontalArrangement = if (shift > 0f) Arrangement.Absolute.Left else Arrangement.Absolute.Right) {
            val total = kotlin.math.abs(shift)
            // Past the long-swipe point, the edge button takes all the room.
            val full = total > width * .55f
            // The first button of each side sits at the screen's edge.
            val ordered = if (shift > 0f) shown else shown.reversed()
            for (action in ordered) {
                val edge = action === shown.first()
                val each = if (full) (if (edge) total else 0f) else total / shown.size
                if (each <= 0f) continue
                Column(Modifier.width(with(density) { each.toDp() }).fillMaxHeight().background(action.color)
                    .clickable(onClickLabel = action.label) { runAndClose(action) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (each > button * .45f) {
                        DrawGlyph(action.glyph, Color.White, Modifier.size(22.dp))
                        Text(action.label, Modifier.padding(top = 3.dp), color = Color.White, fontSize = 12.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
        Box(Modifier.absoluteOffset { IntOffset(offset.value.roundToInt(), 0) }
            .pointerInput(leading.size, trailing.size) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val value = offset.value
                        val list = if (value > 0f) left else right
                        val open = list.size * button
                        when {
                            list.isEmpty() -> settle(0f)
                            kotlin.math.abs(value) > width * .55f -> runAndClose(list.first())
                            kotlin.math.abs(value) > open / 2f -> settle(if (value > 0f) open else -open)
                            else -> settle(0f)
                        }
                    },
                    onDragCancel = { settle(0f) },
                ) { change, amount ->
                    val next = offset.value + amount
                    if ((next > 0f && left.isEmpty()) || (next < 0f && right.isEmpty())) {
                        if (offset.value != 0f) scope.launch { offset.snapTo(0f) }
                        return@detectHorizontalDragGestures
                    }
                    change.consume()
                    scope.launch { offset.snapTo(next.coerceIn(-width.toFloat(), width.toFloat())) }
                }
            }) {
            content()
            // While open, a tap anywhere on the row just closes it.
            if (shift != 0f) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { settle(0f) } })
        }
    }
}

/**
 * The curled tail on the last bubble of a run: the bubble's lower corner on the sender's side fills in square and
 * a small curl sweeps out to a point at the bottom, the way a familiar messages app draws it. Drawn behind the
 * bubble so it can reach past the bubble's edge.
 */
internal fun Modifier.messagesTail(fill: Color, enabled: Boolean, outgoing: Boolean, radius: Float): Modifier {
    if (!enabled) return this
    return drawBehind { drawMessagesTail(fill, outgoing, radius) }
}

internal fun DrawScope.drawMessagesTail(fill: Color, outgoing: Boolean, radius: Float) {
    val right = outgoing == (layoutDirection == LayoutDirection.Ltr)
    val edge = if (right) size.width else 0f
    val direction = if (right) 1f else -1f
    val unit = appleScale.dp.toPx()
    fun x(distance: Float) = edge + direction * distance * unit
    val bottom = size.height
    fun y(rise: Float) = bottom - rise * unit
    // The corner the tail grows from, squared off as tall as the bubble's own rounding (never taller than the bubble).
    val corner = minOf(radius / unit + 1f, bottom / unit)
    val path = Path().apply {
        moveTo(x(-corner), y(corner))
        lineTo(x(0f), y(corner))
        // Down the bubble's side, then the curl sweeps out to a point just past the bottom corner...
        lineTo(x(0f), y(11f))
        cubicTo(x(0f), y(1f), x(4.6f), y(0f), x(4.6f), y(0f))
        // ...and back in along the bottom, sweeping up into the bubble's own rounded lower edge, where it ends.
        val r = radius / unit
        val meet = 8f.coerceAtMost(r)
        val arc = r - kotlin.math.sqrt(maxOf(0f, r * r - (r - meet) * (r - meet)))
        cubicTo(x(.8f), y(-.4f), x(-3.8f), y(arc * .35f), x(-meet), y(arc + .3f))
        lineTo(x(-meet), y(corner))
        close()
    }
    drawPath(path, fill)
}

/**
 * A reply's quoted message, as a small outlined bubble above the reply with a thin line curving down into it.
 * [outgoing] is the reply's side. Tapping it jumps to the original when [jump] is set.
 */
@Composable
internal fun ReplyQuote(quote: String, outgoing: Boolean, palette: Palette, maxWidth: androidx.compose.ui.unit.Dp, jump: (() -> Unit)?) {
    val line = palette.muted.copy(alpha = .55f)
    val inset = 16.dp
    Box(Modifier.padding(start = if (outgoing) 0.dp else inset, end = if (outgoing) inset else 0.dp, bottom = 4.dp)
        .drawBehind {
            val right = outgoing == (layoutDirection == LayoutDirection.Ltr)
            val edge = if (right) size.width else 0f
            val direction = if (right) 1f else -1f
            val path = Path().apply {
                moveTo(edge, size.height / 2f)
                cubicTo(edge + direction * 8.dp.toPx(), size.height / 2f, edge + direction * 10.dp.toPx(), size.height * .8f,
                    edge + direction * 10.dp.toPx(), size.height + 9.dp.toPx())
            }
            drawPath(path, line, style = Stroke(1.5.dp.toPx()))
        }
        .widthIn(max = maxWidth)
        .clip(RoundedCornerShape(16.dp))
        .background(palette.wash.copy(alpha = .55f))
        .then(if (jump == null) Modifier else Modifier.clickable(onClickLabel = "Jump to quoted message", onClick = jump))
        .semantics(mergeDescendants = true) { contentDescription = "Replying to “$quote”" }
        .padding(horizontal = 11.dp, vertical = 6.dp)) {
        Text(quote, color = palette.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** The message field's placeholder: the service it sends with, the way a familiar messages app names it. */
internal fun composerHint(via: MessageProtocol): String = when (via) {
    MessageProtocol.SMS, MessageProtocol.MMS, MessageProtocol.RCS -> "Text Message · ${via.label}"
    else -> via.label
}

/** Springs the swipe-left timestamps back out of sight. */
internal suspend fun springBack(reveal: TimeReveal, motion: Boolean) {
    if (!motion || reveal.offset == 0f) { reveal.offset = 0f; return }
    androidx.compose.animation.core.animate(reveal.offset, 0f,
        animationSpec = spring(dampingRatio = .82f, stiffness = 420f)) { value, _ -> reveal.offset = value }
}
