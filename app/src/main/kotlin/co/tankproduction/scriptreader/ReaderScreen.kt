package co.tankproduction.scriptreader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs

private val TOP_BAR = 52.dp
private val COLUMN = 640.dp

@Composable
fun ReaderApp(p: Prompter, hideBars: () -> Unit) {
    val view = LocalView.current
    SideEffect { view.keepScreenOn = p.playing }
    // The keyboard brings the system bars back on older phones, so hide them again afterwards.
    LaunchedEffect(p.editing, p.playing, p.shown) { if (!p.editing) hideBars() }

    LaunchedEffect(p) {
        while (true) {
            snapshotFlow { p.active }.first { it }
            var last = withFrameNanos { it }
            while (p.active) withFrameNanos { now ->
                p.frame(((now - last) / 1e9f).coerceAtMost(.1f))
                last = now
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Black)) {
        // Screen readers should not find the buttons behind the open editor.
        Box(if (p.editing) Modifier.clearAndSetSemantics { } else Modifier) { Reader(p) }
        if (p.editing) {
            BackHandler { p.doneEditing() }
            Editor(p)
        }
    }
}

@Composable
private fun Reader(p: Prompter) {
    // Any touch on the controls restarts the countdown that hides them.
    var touches by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    val a11y = LocalAccessibilityManager.current
    LaunchedEffect(p.playing, touches) {
        controls = true
        if (p.playing) {
            delay(a11y?.calculateRecommendedTimeoutMillis(3000, containsControls = true) ?: 3000)
            controls = false
        }
    }
    LaunchedEffect(p.message) {
        if (p.message.isNotEmpty() && p.playing) { delay(8000); p.message = "" }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val edges = WindowInsets.displayCutout.union(WindowInsets.navigationBars).asPaddingValues()
        val dir = LocalLayoutDirection.current
        val left = edges.calculateStartPadding(dir)
        val right = edges.calculateEndPadding(dir)
        val top = edges.calculateTopPadding()
        val bottom = edges.calculateBottomPadding()
        val wide = maxWidth > 600.dp

        Script(p, Modifier.padding(start = left, end = right), top.value)

        TopBar(
            p,
            Modifier.align(Alignment.TopCenter).padding(start = left, top = top, end = right)
                .widthIn(max = COLUMN).fillMaxWidth().height(TOP_BAR).padding(horizontal = 16.dp),
        )

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (p.message.isNotEmpty()) BasicText(
                p.message,
                Modifier.padding(start = left + 16.dp, end = right + 16.dp, bottom = if (controls) 10.dp else bottom + 16.dp)
                    .widthIn(max = COLUMN)
                    .clip(RoundedCornerShape(12.dp)).background(Glass).border(1.dp, Line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = Label.copy(fontWeight = FontWeight.Normal, lineHeight = 20.sp),
            )
            AnimatedVisibility(
                controls,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
            ) {
                Controls(
                    p,
                    wide = wide,
                    onTouch = { touches++ },
                    Modifier.padding(start = left + 12.dp, top = 10.dp, end = right + 12.dp, bottom = maxOf(bottom, 16.dp) + 8.dp),
                )
            }
        }
    }
}

@Composable
private fun TopBar(p: Prompter, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            p.heard,
            Modifier.weight(1f).clearAndSetSemantics { },
            style = Small.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End),
            maxLines = 1, softWrap = false, overflow = TextOverflow.StartEllipsis,
        )
        val live = p.playing && p.listening
        Row(
            Modifier.clip(CircleShape).background(Glass).border(1.dp, if (live) Live else Line, CircleShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (live) Live else Dim, CircleShape))
            BasicText(
                if (live) "LISTENING" else if (p.playing) "ROLLING" else "READY",
                style = Small.copy(color = Ivory),
            )
        }
    }
}

@Composable
private fun Script(p: Prompter, modifier: Modifier, topInset: Float) {
    val real = LocalDensity.current
    // Text size is the user's own setting here, so the system font scale does not apply on top.
    val density = Density(real.density, 1f)
    val measurer = rememberTextMeasurer(cacheSize = 0)

    BoxWithConstraints(
        modifier.fillMaxSize()
            .semantics {
                contentDescription = "Script. Tap to start or pause, drag to move."
                onClick { p.toggle(); true }
            }
            .pointerInput(p) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var moved = 0f
                    var dragging = false
                    var tapped = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUp()) { tapped = !dragging; change.consume(); break }
                        val dy = change.positionChange().y
                        moved += dy
                        if (!dragging && abs(moved) > viewConfiguration.touchSlop) { dragging = true; p.dragStart() }
                        if (dragging) p.dragBy(dy)
                        change.consume()
                    }
                    if (dragging) p.dragEnd() else if (tapped) p.toggle()
                }
            }
    ) {
        val width = minOf(maxWidth, COLUMN)
        val style = with(density) {
            TextStyle(
                color = Ivory, fontFamily = Archivo, fontWeight = FontWeight.SemiBold,
                fontSize = p.size.dp.toSp(), lineHeight = (p.size * 1.35f).dp.toSp(),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            )
        }
        val textWidth = with(density) { (width - 52.dp).roundToPx() }
        val page = remember(p.shown, p.size, textWidth, density) {
            Page(
                measurer.measure(p.shown, style, constraints = Constraints(maxWidth = textWidth), density = density),
                p.words,
            ).also(p::setPage)
        }

        Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = if (p.mirror) -1f else 1f }) {
            val x = (size.width - width.toPx()) / 2
            val line = page.lineHeight
            // 24% of the way down, but always clear of the notch and the top bar.
            val lead = maxOf(size.height * .24f - line / 2, (topInset.dp + TOP_BAR).toPx())

            drawRect(Ivory, Offset(x, lead), Size(width.toPx(), line), alpha = .07f)
            for (edge in floatArrayOf(lead, lead + line)) {
                drawRect(Ivory, Offset(x, edge - .5.dp.toPx()), Size(width.toPx(), 1.dp.toPx()), alpha = .2f)
            }
            drawRoundRect(
                Orange, Offset(x + 8.dp.toPx(), lead + line / 2 - 2.dp.toPx()),
                Size(12.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()),
            )
            translate(x + 30.dp.toPx(), lead - p.y) { drawScript(page, p, lead - p.y) }

            // Solid behind the pill and heard words, then clear before the reading line.
            val solid = (topInset + 40).dp.toPx()
            val fadeTop = minOf((topInset + 72).dp.toPx(), lead)
            drawRect(Black, size = Size(size.width, solid))
            drawRect(
                Brush.verticalGradient(listOf(Black, Black.copy(alpha = 0f)), solid, fadeTop),
                Offset(0f, solid), Size(size.width, fadeTop - solid),
            )
            val fadeBottom = size.height * .12f
            drawRect(
                Brush.verticalGradient(listOf(Black.copy(alpha = 0f), Black), size.height - fadeBottom, size.height),
                Offset(0f, size.height - fadeBottom), Size(size.width, fadeBottom),
            )
        }
    }
}

/** Read words at 30%, the ones just said on their way there, the rest at full brightness. */
private fun DrawScope.drawScript(page: Page, p: Prompter, offset: Float) {
    val from = minOf(p.fadeFrom, p.pos)
    drawWords(page, 0, from, .3f, offset)
    drawWords(page, from, p.pos, 1f - .7f * p.fade, offset)
    drawWords(page, p.pos, page.size, 1f, offset)
}

/**
 * Paints words [from] until [to] by clipping one shared layout, so nothing is laid out again while
 * scrolling. Each range is at most three boxes: end of its first line, whole lines, start of its last.
 */
private fun DrawScope.drawWords(page: Page, from: Int, to: Int, alpha: Float, offset: Float) {
    if (from >= to) return
    val text = page.text
    val first = page.line(from)
    val last = if (to < page.size) page.line(to) else text.lineCount
    val startX = page.left(from)
    val endX = if (to < page.size) page.left(to) else 0f
    val far = 2 * size.width
    fun box(l: Float, topLine: Int, r: Float, endLine: Int) {
        if (topLine >= endLine || r <= l) return
        val t = maxOf(text.getLineTop(topLine), -offset)
        val b = minOf(text.getLineBottom(endLine - 1), size.height - offset)
        if (b > t) clipRect(l, t, r, b) { drawText(text, alpha = alpha) }
    }
    if (first == last) return box(startX, first, endX, first + 1)
    box(if (startX == 0f) -far else startX, first, far, first + 1)
    box(-far, first + 1, far, last)
    if (last < text.lineCount) box(-far, last, endX, last + 1)
}
