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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object K {
    val bg = Color(0xFF0A0E13)
    val bg2 = Color(0xFF121922)
    val bg3 = Color(0xFF1B2430)
    val ink = Color(0xFFE5EEF0)
    val dim = Color(0xFF8A9AA6)
    val me = Color(0xFF3FE0D0)
    val op = Color(0xFFFF4D82)
    val hot = Color(0xFFFFD23F)
    val line = Color(0xFF26323F)
    val zt = Color(0xFF7AA2FF)
    val zm = Color(0xFFFFD23F)
    val zb = Color(0xFFC084FC)
    val tgt = Color(0xFFB6FF3B)
    val dark = Color(0xFF071425)
    val disp = FontFamily.Monospace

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

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = false, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bgc = when { primary -> K.me; on -> K.me.copy(alpha = 0.08f); else -> K.bg3 }
    val fg = when { primary -> K.dark; on -> K.me; else -> K.ink }
    Box(
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgc)
            .border(BorderStroke(1.dp, if (primary || on) K.me else K.line), RoundedCornerShape(10.dp))
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = if (primary) FontWeight.Bold else FontWeight.Normal, fontSize = 15.sp, textAlign = TextAlign.Center, maxLines = 1) }
}

@Composable
fun Seg(options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, label) -> Btn(label, Modifier.weight(1f), on = v == value) { onPick(v) } }
    }
}

@Composable
fun RowScope.Spacer1() = Box(Modifier.weight(1f))
