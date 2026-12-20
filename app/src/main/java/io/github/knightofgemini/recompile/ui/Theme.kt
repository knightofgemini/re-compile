package io.github.knightofgemini.recompile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object K {
    val bg = Color(0xFF090A10)
    val bg2 = Color(0xFF11121B)
    val bg3 = Color(0xFF1C1D2A)
    val ink = Color(0xFFF3F0F7)
    val dim = Color(0xFFAAA9BA)
    val me = Color(0xFF78E5E0)
    val op = Color(0xFFFF80B7)
    val hot = Color(0xFFF7CB71)
    val line = Color(0xFF353649)
    val zt = Color(0xFF92B2FF)
    val zm = Color(0xFFF7CB71)
    val zb = Color(0xFFD4A5FF)
    val tgt = Color(0xFFCCFA74)
    val dark = Color(0xFF101019)
    val disp = FontFamily.Monospace
    val violet = Color(0xFFA997F5)
    val coral = Color(0xFFFFA18D)
    val pearl = Color(0xFFF0EAFB)
    val shape = CutCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomEnd = 0.dp, bottomStart = 8.dp)
    val panelShape = CutCornerShape(topStart = 0.dp, topEnd = 14.dp, bottomEnd = 0.dp, bottomStart = 14.dp)
    val laneShape = CutCornerShape(6.dp)


    val proto = mapOf(
        "Darkness" to Color(0xFF8A6BFF), "Death" to Color(0xFFC9506B), "Fire" to Color(0xFFFF6A3D), "Gravity" to Color(0xFFE0952E),
        "Life" to Color(0xFF47D17A), "Light" to Color(0xFFFFD84D), "Metal" to Color(0xFFB9C6CF), "Plague" to Color(0xFFA4D433),
        "Psychic" to Color(0xFFEC5FD8), "Speed" to Color(0xFF3CBCFF), "Spirit" to Color(0xFF7FE8D6), "Water" to Color(0xFF3B82FF),
    )
    fun pc(protocol: String) = proto[protocol] ?: dim
    fun zone(z: String) = when (z) { "top" -> zt; "middle" -> zm; else -> zb }
    fun zoneLabel(z: String) = when (z) { "top" -> "TOP"; "middle" -> "MID"; else -> "BOT" }

    val tags = mapOf(
        "Darkness" to "Draw, shift, manipulate", "Death" to "Delete, draw", "Fire" to "Discard for effect", "Gravity" to "Shift, flip, draw",
        "Life" to "Flip, top-deck play", "Light" to "Draw, flip, shift", "Metal" to "Prevent, draw, flip", "Plague" to "Forced discard, flip",
        "Psychic" to "Draw, manipulate, shift", "Speed" to "Draw, play, shift", "Spirit" to "Flip, shift, draw", "Water" to "Return, draw, flip",
    )
}

// Original UI surfaces: the artwork remains the focal point. These cached fields
// are deliberately static; they do not add an animation loop during a game.
fun Modifier.prismBackdrop(quiet: Boolean = false): Modifier = drawWithCache {
    val ink = if (quiet) .035f else .10f
    val field = Brush.radialGradient(
        listOf(K.violet.copy(alpha = if (quiet) .11f else .24f), Color.Transparent),
        center = Offset(size.width * .78f, size.height * .18f),
        radius = size.width.coerceAtLeast(size.height).coerceAtLeast(1f) * .64f,
    )
    val cool = Brush.radialGradient(
        listOf(K.me.copy(alpha = if (quiet) .055f else .16f), Color.Transparent),
        center = Offset(size.width * .08f, size.height * .76f),
        radius = size.width.coerceAtLeast(size.height).coerceAtLeast(1f) * .52f,
    )
    val path = Path().apply {
        moveTo(0f, size.height * .14f)
        lineTo(size.width * .28f, size.height * .14f)
        lineTo(size.width * .51f, size.height * .32f)
        lineTo(size.width, size.height * .32f)
        moveTo(0f, size.height * .82f)
        lineTo(size.width * .58f, size.height * .82f)
        lineTo(size.width * .78f, size.height * .67f)
        lineTo(size.width, size.height * .67f)
    }
    onDrawBehind {
        drawRect(K.bg)
        drawRect(field)
        drawRect(cool)
        drawPath(path, K.pearl.copy(alpha = ink), style = Stroke(width = 1.dp.toPx()))
    }
}

fun Modifier.spectralPanel(accent: Color = K.violet, strength: Float = .10f): Modifier = drawWithCache {
    val tint = Brush.linearGradient(listOf(K.bg2, K.bg3, K.bg2))
    val glow = Brush.horizontalGradient(listOf(accent.copy(alpha = strength), Color.Transparent))
    onDrawBehind { drawRect(tint); drawRect(glow) }
}

// "**bold**" parts from imported texts; for placeholder texts, the lead before ":" is bold.
fun rich(t: String): AnnotatedString = buildAnnotatedString {
    if (t.contains("**")) {
        var bold = false
        for (part in t.split("**")) { if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part); bold = !bold }
    } else {
        val m = Regex("^([A-Z][^:.]{0,60}):").find(t)
        if (m != null) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.value) }; append(t.substring(m.value.length)) } else append(t)
    }
}

// Primary buttons are dark with a bright gradient frame and light text: a light filled button was drawn
// as bare dark text on some phones (Samsung's forced dark mode darkens light fills).
// compact = for small rows (recap strip): less vertical padding so the label isn't cut.
@Composable
fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = false, on: Boolean = false, enabled: Boolean = true, compact: Boolean = false, onClick: () -> Unit) {
    val bgc = when {
        primary -> Brush.horizontalGradient(listOf(Color(0xFF173A3D), Color(0xFF25233F)))
        on -> Brush.horizontalGradient(listOf(K.me.copy(alpha = .16f), K.bg2))
        else -> Brush.horizontalGradient(listOf(K.bg3, K.bg2))
    }
    val frame = when {
        primary -> Brush.horizontalGradient(listOf(K.me, K.pearl, K.violet))
        on -> SolidColor(K.me)
        else -> SolidColor(K.line)
    }
    val fg = when { primary -> K.pearl; on -> K.me; else -> K.ink }
    Box(
        modifier
            .defaultMinSize(minHeight = if (compact) 36.dp else 44.dp)
            .clip(K.shape)
            .background(bgc)
            .border(if (primary) 2.dp else 1.dp, frame, K.shape)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = if (primary || on) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun Seg(options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, label) -> Btn(label, Modifier.weight(1f), on = v == value) { onPick(v) } }
    }
}

@Composable
fun RowScope.Spacer1() = Box(Modifier.weight(1f))

