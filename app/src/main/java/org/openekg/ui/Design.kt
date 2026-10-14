package org.openekg.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily

/** Line icons from the redesign (24×24 viewport, round caps), tinted with the content colour. */
object OIcons {
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r},$cy a$r,$r 0 1,0 ${2 * r},0 a$r,$r 0 1,0 ${-2 * r},0"

    private fun icon(name: String, width: Float = 1.8f, filled: List<String> = emptyList(), vararg paths: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
            filled.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    val Record = icon("record", filled = listOf(circle(12f, 12f, 3.5f)), paths = arrayOf(circle(12f, 12f, 8.5f)))
    val History = icon("history", paths = arrayOf("M3 12h4l2-4 3 9 2-5h7", "M3 5h18M3 19h18"))
    val Insights = icon("insights", paths = arrayOf("M4 20V4M4 20h16", "M7 15l4-4 3 3 5-6"))
    val Profile = icon("profile", paths = arrayOf(circle(12f, 8f, 4f), "M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6"))
    val Settings = icon("settings", paths = arrayOf(
        "M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12",
        circle(16f, 6f, 2f), circle(10f, 12f, 2f), circle(18f, 18f, 2f),
    ))
    val Search = icon("search", 1.9f, paths = arrayOf(circle(11f, 11f, 6.5f), "M16 16l4.5 4.5"))
    val Select = icon("select", 1.9f, paths = arrayOf(
        "M7.5 3.5h9a4 4 0 0 1 4 4v9a4 4 0 0 1-4 4h-9a4 4 0 0 1-4-4v-9a4 4 0 0 1 4-4z", "M8 12.5l3 3 5-6",
    ))
    val Back = icon("back", 1.9f, paths = arrayOf("M19 12H5M11 6l-6 6 6 6"))
    val Share = icon("share", paths = arrayOf("M12 15V3M7.5 7.5L12 3l4.5 4.5", "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7"))
    val Close = icon("close", 1.9f, paths = arrayOf("M6 6l12 12M18 6L6 18"))
    val Check = icon("check", 2.2f, paths = arrayOf("M5 12.5l4.5 4.5L19 7.5"))
    val Plus = icon("plus", 2.2f, paths = arrayOf("M12 5v14M5 12h14"))
    val Chevron = icon("chevron", 2f, paths = arrayOf("M9 6l6 6-6 6"))
    val ChevronDown = icon("chevron-down", 2f, paths = arrayOf("M7 10l5 5 5-5"))
    val Download = icon("download", paths = arrayOf("M12 3v12M7.5 10.5L12 15l4.5-4.5", "M5 17v2a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-2"))
    val Warning = icon("warning", 1.9f, paths = arrayOf("M12 4l9 16H3z", "M12 10v4M12 17v.5"))
    val Info = icon("info", paths = arrayOf(circle(12f, 12f, 9f), "M12 11v6M12 7.5v.5"))
    val More = icon("more", filled = listOf(circle(12f, 5.5f, 1.7f), circle(12f, 12f, 1.7f), circle(12f, 18.5f, 1.7f)))
    val Logo = ImageVector.Builder("logo", 26.dp, 18.dp, 26f, 18f).apply {
        addPath(addPathNodes("M1 10 H7 L9 6 L12 16 L15 1 L18 10 H25"), stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
}

/** White card with a hairline border — the design's basic container. */
@Composable
fun OCard(
    modifier: Modifier = Modifier,
    radius: Dp = 16.dp,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalOekg.current
    Surface(modifier, shape = RoundedCornerShape(radius), color = t.surface, border = BorderStroke(1.dp, t.line)) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Large left-aligned title for top-level tabs, with optional trailing actions. */
@Composable
fun TabHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
        actions()
    }
}

/** Back arrow + title, for pushed screens. */
@Composable
fun BackHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderIcon(OIcons.Back, "Back", onBack)
        Text(title, Modifier.weight(1f).padding(start = 4.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun HeaderIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp), tint = LocalOekg.current.ink)
    }
}

@Composable
fun PrimaryPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                      height: Dp = 52.dp, icon: ImageVector? = null) {
    val t = LocalOekg.current
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(height),
        shape = RoundedCornerShape(height / 2),
        colors = ButtonDefaults.buttonColors(containerColor = t.primary, contentColor = t.onPrimary),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun OutlinePillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color? = null,
                      height: Dp = 52.dp, enabled: Boolean = true) {
    val t = LocalOekg.current
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(height),
        shape = RoundedCornerShape(height / 2), border = BorderStroke(1.dp, t.line2),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color ?: t.ink),
    ) { Text(text, fontSize = if (height < 52.dp) 15.sp else 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** Connected segmented control; the selected segment is drawn inverted. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalOekg.current
    Row(
        modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).border(1.dp, t.line2, RoundedCornerShape(10.dp)),
    ) {
        options.forEachIndexed { i, (value, label) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(t.line2))
            val on = value == selected
            Box(
                Modifier.height(36.dp).background(if (on) t.invBg else t.surface)
                    .clickable(role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) t.invFg else t.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

/** Filter chip from the History screen: filled-inverse when on, outlined otherwise. */
@Composable
fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = LocalOekg.current
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) t.invBg else t.surface)
            .border(1.dp, if (selected) t.invBg else t.line2, RoundedCornerShape(10.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (selected) t.invFg else t.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

/** Small rounded label, e.g. a rhythm badge. */
@Composable
fun Badge(text: String, bg: Color, fg: Color, dot: Color? = null, large: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(if (large) 10.dp else 6.dp)).background(bg)
            .padding(horizontal = if (large) 12.dp else 8.dp, vertical = if (large) 8.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = fg, fontSize = if (large) 14.sp else 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

data class RhythmStyle(val short: String, val bg: Color, val fg: Color, val dot: Color)

/** Badge colours for a rhythm label (or for a low-quality recording, which overrides the rhythm). */
@Composable
fun rhythmStyle(rhythm: String, reliable: Boolean = true): RhythmStyle? {
    val t = LocalOekg.current
    if (!reliable) return RhythmStyle("Weak signal", t.neutralBg, t.ink3, t.ink2)
    return when (rhythm) {
        "Normal sinus rhythm" -> RhythmStyle("Normal sinus", t.goodBg, t.goodFg, t.good)
        "Bradycardia" -> RhythmStyle(rhythm, t.warnBg, t.warnFg, t.warn)
        "Tachycardia" -> RhythmStyle(rhythm, t.warnBg, t.warnFg, t.warn)
        "Possible AFib" -> RhythmStyle(rhythm, t.badBg, t.badFg, t.bad)
        else -> null
    }
}

/** Big monospace number with a unit, e.g. "72 bpm". */
@Composable
fun BigNumber(value: String, unit: String, size: Int = 72) {
    Row {
        Text(value, Modifier.alignByBaseline(), fontFamily = MonoFamily, fontSize = size.sp, lineHeight = size.sp,
            fontWeight = FontWeight.Medium, letterSpacing = (-size / 24f).sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(6.dp))
        Text(unit, Modifier.alignByBaseline(), color = LocalOekg.current.ink2, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false)
    }
}

/** Switch in the design's colours: primary track when on, neutral when off. */
@Composable
fun OSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalOekg.current
    androidx.compose.material3.Switch(
        checked = checked, onCheckedChange = onChange,
        colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedTrackColor = t.primary, checkedThumbColor = t.onPrimary, checkedBorderColor = t.primary,
            uncheckedTrackColor = t.neutralBg, uncheckedThumbColor = t.ink2, uncheckedBorderColor = t.ink2,
        ),
    )
}

/** Small upper-case heading above a group of cards (Settings). */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp), fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = LocalOekg.current.ink2)
}

/** Card section title (16sp semibold). */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

/** Stat tile: small label over a monospace value. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null, sub: String? = null,
             subColor: Color? = null, onClick: (() -> Unit)? = null) {
    val t = LocalOekg.current
    Surface(
        modifier.then(if (onClick != null) Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(14.dp), color = t.surface, border = BorderStroke(1.dp, t.line),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 12.sp, color = t.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, fontFamily = MonoFamily, fontSize = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp, maxLines = 1)
                if (unit != null) Text(unit, Modifier.padding(start = 6.dp, bottom = 3.dp), fontSize = 12.sp, color = t.ink2)
            }
            if (sub != null) Text(sub, fontSize = 12.sp, color = subColor ?: t.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Dashed-outline "+ Label" chip for adding a new item. */
@Composable
fun AddChip(label: String, onClick: () -> Unit) {
    val t = LocalOekg.current
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
            .drawBehind {
                drawRoundRect(t.line2, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
            }
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(OIcons.Plus, null, Modifier.size(16.dp), tint = t.primary)
        Spacer(Modifier.width(6.dp))
        Text(label, color = t.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Selectable chip used for tags: filled soft-primary with a check when on. */
@Composable
fun ToggleChip(label: String, on: Boolean, onClick: () -> Unit, trailingClose: Boolean = false) {
    val t = LocalOekg.current
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).background(if (on) t.psoft else t.surface)
            .border(1.dp, if (on) t.psoft else t.line2, RoundedCornerShape(10.dp))
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on && !trailingClose) { Icon(OIcons.Check, null, Modifier.size(16.dp), tint = t.onPsoft); Spacer(Modifier.width(6.dp)) }
        Text(label, color = if (on) t.onPsoft else t.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (trailingClose) { Spacer(Modifier.width(6.dp)); Icon(OIcons.Close, "Remove $label", Modifier.size(14.dp), tint = t.onPsoft) }
    }
}

/** Single-select row of equal-width segments (1–5 ratings, Sex, Units…). */
@Composable
fun <T> SegmentRow(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
                   height: Dp = 44.dp, mono: Boolean = false, gap: Dp = 6.dp) {
    val t = LocalOekg.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        options.forEach { (v, label) ->
            val on = v == selected
            Box(
                Modifier.weight(1f).height(height).clip(RoundedCornerShape(10.dp))
                    .background(if (on) t.primary else t.surface)
                    .border(1.dp, if (on) t.primary else t.line2, RoundedCornerShape(10.dp))
                    .clickable(role = Role.RadioButton) { onSelect(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) t.onPrimary else t.ink, fontSize = if (mono) 16.sp else 14.sp,
                    fontFamily = if (mono) MonoFamily else null, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** Full-width connected segmented control; the selected segment is drawn inverted (Settings, Profile). */
@Composable
fun <T> SegmentedFull(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
                      height: Dp = 44.dp, mono: Boolean = false) {
    val t = LocalOekg.current
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).background(t.surface)
        .border(1.dp, t.line2, RoundedCornerShape(10.dp))) {
        options.forEachIndexed { i, (v, label) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(t.line2))
            val on = v == selected
            Box(
                Modifier.weight(1f).height(height).background(if (on) t.invBg else t.surface)
                    .clickable(role = Role.RadioButton) { onSelect(v) }.padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) t.invFg else t.ink, fontSize = if (mono) 15.sp else 14.sp,
                    fontFamily = if (mono) MonoFamily else null, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Small field label above a control inside a card. */
@Composable
fun FieldLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalOekg.current.ink3)
}
