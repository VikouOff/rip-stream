package online.vikou.ripstream.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val P @Composable get() = LocalPalette.current

@Composable
fun T(text: String, style: TextStyle, color: Color = P.fg, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Dot(color: Color = P.accent, size: Dp = 7.dp) =
    Box(Modifier.size(size).clip(CircleShape).background(color))

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    T(text, Type.label, P.muted, modifier.padding(top = 26.dp, bottom = 8.dp))

/** A group of settings: a heading in the title face, with room above it to separate groups. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) =
    T(text, Type.title.copy(fontSize = 19.sp), P.fg, modifier.padding(top = 40.dp, bottom = 4.dp))

@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(P.surface)
            .border(1.dp, P.line, RoundedCornerShape(18.dp))
            .padding(padding)
    ) { content() }
}

/** Pill button. `filled`: ink on paper; otherwise outlined. */
@Composable
fun PillButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    filled: Boolean = true, enabled: Boolean = true, dot: Boolean = filled, height: Dp = 54.dp,
) {
    val bg = if (filled) P.fg else Color.Transparent
    val fg = if (filled) P.bg else P.fg
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.35f))
            .then(if (filled) Modifier else Modifier.border(1.dp, P.line, CircleShape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) { Dot(); Spacer(Modifier.width(10.dp)) }
        T(text, Type.body.copy(fontSize = 16.sp), fg)
    }
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    secret: Boolean = false, mono: Boolean = false, keyboard: KeyboardType = KeyboardType.Text,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp)) {
        T(label, Type.small.copy(fontSize = 12.sp), P.muted)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = (if (mono) Type.small.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) else Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)).copy(color = P.fg),
            cursorBrush = SolidColor(P.accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(P.line))

@Composable
fun Toggle(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (checked) P.fg else P.line, label = "track")
    val knobX by animateDpAsState(if (checked) 20.dp else 0.dp, label = "knob")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            T(label, Type.body)
            T(hint, Type.small.copy(fontSize = 12.sp), P.muted)
        }
        Box(Modifier.width(48.dp).height(28.dp).clip(CircleShape).background(track).padding(3.dp)) {
            Box(Modifier.offset(x = knobX).size(22.dp).clip(CircleShape).background(if (checked) P.bg else P.surface))
        }
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.surface)
            .border(1.dp, P.line, RoundedCornerShape(16.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) P.fg else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) { T(label, Type.body.copy(fontSize = 14.sp), if (on) P.bg else P.fg) }
        }
    }
}

/** One dot per track: ink = done, accent = failed, faint = still to come. */
@Composable
fun DotGrid(total: Int, done: Int, failed: Int, modifier: Modifier = Modifier, columns: Int = 20) {
    val n = total.coerceIn(1, 400)
    val scale = if (total > 400) total / 400f else 1f
    val ink = P.fg; val accent = P.accent; val empty = P.empty
    val rows = (n + columns - 1) / columns
    Canvas(modifier.fillMaxWidth().height((rows * 17).dp)) {
        val gap = 6.dp.toPx()
        val d = (size.width - gap * (columns - 1)) / columns
        for (i in 0 until n) {
            val idx = (i * scale).toInt()
            val c = when {
                idx < failed -> accent
                idx < done -> ink
                idx == done -> ink.copy(alpha = 0.45f)
                else -> empty
            }
            val x = (i % columns) * (d + gap) + d / 2
            val y = (i / columns) * (d + gap) + d / 2
            drawCircle(c, d / 2, Offset(x, y))
        }
    }
}

// --- Icons, drawn as strokes so they follow the theme colour. ---
enum class Icon { Home, Queue, Settings, Paste, Back, Chevron, Close }

@Composable
fun IconGlyph(icon: Icon, color: Color = P.fg, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) { drawIcon(icon, color) }
}

private fun DrawScope.drawIcon(icon: Icon, color: Color) {
    val s = size.width / 24f
    val st = Stroke(width = 1.6f * s, cap = StrokeCap.Round)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), st.width, StrokeCap.Round)
    when (icon) {
        Icon.Home -> { line(12f, 4f, 12f, 16f); line(6f, 11f, 12f, 17f); line(18f, 11f, 12f, 17f); line(5f, 20f, 19f, 20f) }
        Icon.Queue -> { line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 14f, 17f) }
        Icon.Settings -> { drawCircle(color, 3f * s, center, style = st); drawCircle(color, 8f * s, center, style = st) }
        Icon.Paste -> { drawRoundRect(color, Offset(5f * s, 5f * s), androidx.compose.ui.geometry.Size(14f * s, 16f * s), androidx.compose.ui.geometry.CornerRadius(2f * s), style = st); line(9f, 4f, 15f, 4f) }
        Icon.Back -> { line(15f, 5f, 8f, 12f); line(8f, 12f, 15f, 19f) }
        Icon.Chevron -> { line(9f, 5f, 16f, 12f); line(16f, 12f, 9f, 19f) }
        Icon.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
    }
}

@Composable
fun IconButton(icon: Icon, description: String, onClick: () -> Unit, tint: Color = P.fg, background: Color = Color.Transparent) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { IconGlyph(icon, tint, 20.dp) }
}

@Composable
fun RowScope.TabItem(icon: Icon, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).height(56.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        IconGlyph(icon, if (selected) P.fg else P.muted)
        if (selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) { Dot(P.fg, 4.dp) }
    }
}
