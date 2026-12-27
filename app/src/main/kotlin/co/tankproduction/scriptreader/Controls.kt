package co.tankproduction.scriptreader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Round = RoundedCornerShape(12.dp)

@Composable
fun Controls(p: Prompter, wide: Boolean, onTouch: () -> Unit, modifier: Modifier) {
    // Four buttons share a row, so very large system fonts are held back a little here.
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.15f))) {
        Box(
            Modifier.fillMaxWidth().background(Black)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press || e.type == PointerEventType.Release) onTouch()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line).align(Alignment.TopCenter))
            Column(
                modifier.widthIn(max = if (wide) 900.dp else 640.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tap("Script", Modifier.weight(.95f)) { p.edit() }
                    Tap("Back to top", Modifier.weight(1.35f)) { p.toTop() }
                    Tap(if (p.follow) "Voice on" else "Voice off", Modifier.weight(1.1f), on = p.follow) { p.toggleVoice() }
                    Tap("Mirror", Modifier.weight(.95f), on = p.mirror, state = if (p.mirror) "On" else "Off") { p.toggleMirror() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Steps("Speed", if (p.follow) "voice" else "${p.speed}", "Slower", "Faster", !p.follow) { p.changeSpeed(it) }
                    Steps("Text", "${p.size}", "Smaller text", "Bigger text") { p.changeSize(it * 2) }
                    if (wide) Play(p, Modifier.weight(1.2f))
                }
                if (!wide) Play(p, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Play(p: Prompter, modifier: Modifier) =
    Tap(if (p.playing) "Pause" else "Start", modifier, solid = true, height = 56) { p.toggle() }

@Composable
fun Tap(
    text: String, modifier: Modifier = Modifier, on: Boolean = false, solid: Boolean = false,
    state: String? = null, height: Int = 48, onClick: () -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val fill = if (solid) (if (pressed) Color(0xFFD9D6CF) else Ivory) else if (pressed) Color(0xFF262626) else Glass
    Box(
        modifier.heightIn(min = height.dp).clip(Round).background(fill)
            .border(1.dp, if (solid) Ivory else if (on) Live else Line, Round)
            .clickable(touch, null, role = Role.Button, onClick = onClick)
            .semantics { if (state != null) stateDescription = state }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = Label.copy(
                color = if (solid) Black else if (on) Color(0xFF9BE3AE) else Ivory,
                fontSize = if (height > 48) 18.sp else 14.sp, textAlign = TextAlign.Center,
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RowScope.Steps(
    name: String, value: String, less: String, more: String, enabled: Boolean = true, onStep: (Int) -> Unit,
) {
    Row(
        Modifier.weight(1f).heightIn(min = 56.dp).clip(Round).background(Glass).border(1.dp, Line, Round)
            .alpha(if (enabled) 1f else .5f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Step("−", less, enabled) { onStep(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(name.uppercase(), style = Small.copy(fontSize = 11.sp), maxLines = 1)
            BasicText(value, style = Label.copy(fontSize = 15.sp), maxLines = 1)
        }
        Step("+", more, enabled) { onStep(1) }
    }
}

@Composable
private fun Step(sign: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    Box(
        Modifier.size(48.dp, 56.dp).background(if (pressed) Color(0xFF262626) else Color.Transparent)
            .clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { BasicText(sign, style = Label.copy(fontSize = 22.sp)) }
}

@Composable
fun Editor(p: Prompter) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (p.script.isBlank()) focus.requestFocus() }
    Box(
        Modifier.fillMaxSize().background(Black)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText("Your script", style = Label.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
            BasicTextField(
                p.script, p::type,
                Modifier.weight(1f).fillMaxWidth().clip(Round).background(Color(0xFF161616)).border(1.dp, Line, Round)
                    .padding(14.dp).focusRequester(focus).semantics { contentDescription = "Script text" },
                textStyle = Label.copy(fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                cursorBrush = SolidColor(Orange),
                decorationBox = { field ->
                    if (p.script.isEmpty()) BasicText(
                        "Paste or type what you want to say. Leave a blank line where you want a breath.",
                        style = Label.copy(color = Dim, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
                    )
                    field()
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(length(Matcher.count(p.script)), Modifier.weight(1f), style = Small)
                Tap(if (p.undo != null) "Undo" else "Clear", Modifier.widthIn(min = 80.dp)) { p.clearOrUndo() }
                Tap("Done", Modifier.widthIn(min = 80.dp), solid = true) { p.doneEditing() }
            }
        }
    }
}

/** Word count and reading time at 150 words a minute. */
fun length(words: Int): String {
    val seconds = Math.round(words / 150f * 60)
    val time = if (seconds < 60) "$seconds sec" else "${seconds / 60} min" + (if (seconds % 60 > 0) " ${seconds % 60} sec" else "")
    return "$words ${if (words == 1) "word" else "words"}, about $time"
}
