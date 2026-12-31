package io.github.knightofgemini.recompile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

// One line being compiled: which one, who did it and the cards that leave it. The time comes from the clock, not from
// the screen: turning the phone or opening another screen never starts it again, and it ends by itself.
class CompileFx(val key: Int, val line: Int, val mine: Boolean, val cards: List<Card>, private val start: Long = System.nanoTime()) {
    // at: where the card was, from the middle of the protocol's edge of its half (so it still fits if the board is resized)
    class Card(val snap: Motion.Snap, val at: Offset)

    var ms by mutableFloatStateOf(0f)
        private set
    var felt = false // the vibration was given
    val end get() = start + (MS * 1e6f).toLong()

    fun over(now: Long = System.nanoTime()) = hold >= MS && (now - start) / 1e6f >= MS
    fun tick(now: Long) { ms = (((now - start) / 1e6f).coerceIn(0f, MS)).coerceAtMost(hold) }

    // how lit the line is: on at once, off at the end
    val light get() = ramp(ms, 0f, 110f) * (1f - ramp(ms, OUT, MS))
    val beam get() = ramp(ms, 0f, 230f).let { 1f - (1f - it) * (1f - it) }
    // the cards stay whole in the lit line, then break up
    val broken get() = ramp(ms, BREAK, GONE)
    val glitch get() = if (ms < BREAK) 0.35f + 0.25f * ramp(ms, 0f, BREAK) else 0.6f + 0.4f * broken
    val hud get() = ramp(ms, WORD, WORD + 110f) * (1f - ramp(ms, OUT + 60f, MS - 20f))
    val proto get() = ramp(ms, 0f, 80f) * (1f - ramp(ms, GONE, MS))

    companion object {
        // The stages, one after the other. To make the effect longer, give a stage more time: the quick movements inside
        // them (the beam crossing the line, the word opening, the jumps of the glitch) keep their own speed.
        const val WORD = 350f    // the line is lit and its cards are whole: COMPILED opens
        const val BREAK = 850f   // the cards begin to break into pixels
        const val GONE = 1550f   // no card is left: COMPILED stays on the empty line
        const val OUT = 2150f    // everything goes out
        const val MS = 2400f
        // emulator check only: stops every effect at this moment, so it can be photographed
        var hold = Float.MAX_VALUE
        val CYAN = Color(0xFF2FF3FF)
        val VIOLET = Color(0xFF9A5CFF)
        val OBSIDIAN = Color(0xFF07080D)

        fun ramp(v: Float, a: Float, b: Float) = ((v - a) / (b - a)).coerceIn(0f, 1f)
    }
}

// a steady pseudo-random number in 0..1 for a pair of integers
private fun hash(a: Int, b: Int): Float {
    var h = a * 374761393 + b * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xffff) / 65535f
}

private class Tile(val x: Float, val y: Float, val at: Float, val dx: Float, val dy: Float, val color: Color?)

// Drawn inside the board, above the lines: it leans with the 3D table and never takes a touch.
@Composable
fun CompileLayer(motion: Motion, me: Int, face: @Composable (Motion.Snap) -> Unit) {
    for (fx in motion.compileFlash.values.toList()) key(fx.key) { CompileColumn(motion, fx, me, face) }
}

@Composable
private fun CompileColumn(motion: Motion, fx: CompileFx, me: Int, face: @Composable (Motion.Snap) -> Unit) {
    val view = LocalView.current
    val live = remember(fx) { !fx.over() } // false: this screen was opened again after the effect was over
    LaunchedEffect(fx) {
        // animations turned off in the phone's settings: the cards just leave
        val off = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        if (live && fx.mine && !fx.felt) { fx.felt = true; Haptics.heavy(view) }
        while (live && !off && !fx.over()) withFrameNanos { fx.tick(it) }
        motion.endCompile(fx)
    }
    val top = motion.lanes[(1 - me) * 3 + fx.line]
    val bot = motion.lanes[me * 3 + fx.line]
    if (!live || top == null || bot == null) return
    // the real column: the opponent's half, the protocol between the two, and yours
    val col = Rect(minOf(top.left, bot.left), top.top, maxOf(top.right, bot.right), bot.bottom)
    if (col.width <= 0f || col.height <= 0f) return
    val dens = LocalDensity.current
    val topEdge = top.bottom - col.top
    val botEdge = bot.top - col.top
    val places = remember(fx, col, topEdge, botEdge) {
        fx.cards.map { c ->
            val r = c.snap.rect
            Rect(Offset(col.width / 2 + c.at.x - r.width / 2, (if (c.snap.p == me) botEdge else topEdge) + c.at.y), r.size)
        }
    }
    val tiles = remember(places) { tilesOf(places, col.width) }
    val word = rememberHud(col.width)

    Box(
        Modifier.offset { IntOffset(col.left.roundToInt(), col.top.roundToInt()) }
            .requiredSize(with(dens) { col.width.toDp() }, with(dens) { col.height.toDp() })
            .clipToBounds()
            .drawBehind {
                // the two halves go dark; the protocol stays in the light
                val a = 0.72f * fx.light
                drawRect(CompileFx.OBSIDIAN, size = Size(size.width, topEdge), alpha = a)
                drawRect(CompileFx.OBSIDIAN, Offset(0f, botEdge), Size(size.width, size.height - botEdge), alpha = a)
            }
            .drawWithContent {
                drawContent()
                beam(fx)
                pixels(fx, tiles, col.width / 18f)
                hud(fx, word, (topEdge + botEdge) / 2)
            },
    ) {
        if (fx.cards.isNotEmpty()) GlitchCards(fx, places, tiles, col.width / 18f) {
            fx.cards.forEachIndexed { i, c ->
                val r = places[i]
                Box(Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                    .requiredSize(with(dens) { r.width.toDp() }, with(dens) { r.height.toDp() }).clip(RoundedCornerShape(8.dp))) { face(c.snap) }
            }
        }
    }
}

// All the cards of the line as one picture: RGB split, scan lines, slices out of place and holes growing pixel by pixel.
@Composable
private fun GlitchCards(fx: CompileFx, places: List<Rect>, tiles: List<Tile>, side: Float, cards: @Composable () -> Unit) {
    val base = rememberGraphicsLayer()
    val cyan = rememberGraphicsLayer()
    val violet = rememberGraphicsLayer()
    Box(Modifier.fillMaxSize().drawWithContent {
        val broken = fx.broken
        if (broken >= 1f) return@drawWithContent
        // read here: inside record() the density of the scope refers to itself and never ends
        val px = density
        base.compositingStrategy = CompositingStrategy.Offscreen
        base.record {
            this@drawWithContent.drawContent()
            val step = 3f * px
            for (r in places) {
                var y = r.top
                while (y < r.bottom) { drawRect(CompileFx.OBSIDIAN, Offset(r.left, y), Size(r.width, step * 0.4f), alpha = 0.5f * fx.glitch, blendMode = BlendMode.SrcAtop); y += step }
            }
            // a bright line sweeps the cards
            val sweep = size.height * ((fx.ms / 420f) % 1f)
            drawRect(Color.White, Offset(0f, sweep), Size(size.width, 2f * px), alpha = 0.7f, blendMode = BlendMode.SrcAtop)
            if (broken > 0f) for (t in tiles) if (t.at < broken) drawRect(Color.Black, Offset(t.x, t.y), Size(side + 0.5f, side + 0.5f), blendMode = BlendMode.Clear)
        }
        for ((layer, tint) in listOf(cyan to CompileFx.CYAN, violet to CompileFx.VIOLET)) {
            layer.compositingStrategy = CompositingStrategy.Offscreen
            layer.colorFilter = ColorFilter.tint(tint, BlendMode.Modulate)
            layer.blendMode = BlendMode.Screen
            layer.alpha = 0.26f + 0.34f * broken // light at first: the cards must be readable
            layer.record { drawLayer(base) }
        }
        // a few slices jump sideways, different ones every 50 ms
        val beat = floor(fx.ms / 50f).toInt()
        val bands = 26
        val bh = size.height / bands
        val split = (1.5f + 4f * fx.glitch) * px
        for (b in 0 until bands) {
            val jump = if (hash(b, beat) < 0.12f + 0.3f * broken) (hash(beat, b + 99) - 0.5f) * 2f * (5f + 16f * broken) * px else 0f
            clipRect(0f, b * bh, size.width, (b + 1) * bh) {
                translate(jump) { drawLayer(base) }
                translate(jump - split) { drawLayer(cyan) }
                translate(jump + split) { drawLayer(violet) }
            }
        }
    }) { cards() }
}

private fun tilesOf(places: List<Rect>, width: Float): List<Tile> {
    val side = width / 18f
    if (side <= 0f) return emptyList()
    val out = ArrayList<Tile>()
    val seen = HashSet<Int>()
    for (r in places) for (iy in floor(r.top / side).toInt()..floor(r.bottom / side).toInt()) for (ix in floor(r.left / side).toInt()..floor(r.right / side).toInt()) {
        if (!seen.add(iy * 64 + ix)) continue
        // the beam in the middle eats the cards outwards
        val away = abs((ix + 0.5f) * side - width / 2) / (width / 2)
        val at = (0.45f * away + 0.55f * hash(ix, iy)).coerceIn(0f, 1f) * 0.72f
        val color = when { hash(iy, ix + 7) > 0.55f -> null; hash(ix, iy + 31) < 0.45f -> CompileFx.CYAN; hash(ix, iy + 31) < 0.8f -> CompileFx.VIOLET; else -> Color.White }
        out.add(Tile(ix * side, iy * side, at, (hash(ix + 5, iy) - 0.5f) * width * 0.35f, (hash(ix, iy + 5) - 0.5f) * width * 0.7f, color))
    }
    return out
}

// the pixels just taken from the cards drift away and go out
private fun DrawScope.pixels(fx: CompileFx, tiles: List<Tile>, side: Float) {
    val b = fx.broken
    if (b <= 0f || b >= 1f) return
    for (t in tiles) {
        val c = t.color ?: continue
        val q = (b - t.at) / 0.28f
        if (q <= 0f || q >= 1f) continue
        val s = side * (1f - 0.6f * q)
        drawRect(c, Offset(t.x + t.dx * q, t.y + t.dy * q), Size(s, s), alpha = 0.95f * (1f - q))
    }
}

// Energy from the compiler's edge to the other side: upwards when you compile, downwards when the opponent does.
private fun DrawScope.beam(fx: CompileFx) {
    val a = fx.light
    if (a <= 0f) return
    val w = size.width; val h = size.height; val cx = w / 2
    val len = h * fx.beam
    val y0 = if (fx.mine) h - len else 0f
    val flick = 0.85f + 0.15f * hash(floor(fx.ms / 40f).toInt(), 3)
    val none = Color.Transparent
    drawRect(Brush.horizontalGradient(listOf(none, CompileFx.VIOLET.copy(alpha = 0.42f), none)), Offset(0f, y0), Size(w, len), alpha = a * flick, blendMode = BlendMode.Screen)
    val g = w * 0.17f
    drawRect(Brush.horizontalGradient(listOf(none, CompileFx.CYAN.copy(alpha = 0.75f), none), cx - g, cx + g), Offset(cx - g, y0), Size(g * 2, len), alpha = a * flick, blendMode = BlendMode.Screen)
    val core = 1.5f * density
    drawRect(Color.White, Offset(cx - core, y0), Size(core * 2, len), alpha = a)
    // the head of the beam while it crosses the line
    if (fx.beam < 1f) {
        val y = if (fx.mine) y0 else len
        drawRect(Brush.horizontalGradient(listOf(none, Color.White, none)), Offset(0f, y - 2f * density), Size(w, 4f * density), alpha = a)
    }
    // the sides of the column, and faint scan lines over all of it
    val edge = 2f * density
    drawRect(CompileFx.CYAN, Offset(0f, y0), Size(edge, len), alpha = 0.9f * a)
    drawRect(CompileFx.CYAN, Offset(w - edge, y0), Size(edge, len), alpha = 0.9f * a)
    val step = 5f * density
    var y = y0 + (fx.ms * 0.03f * density) % step
    while (y < y0 + len) { drawRect(CompileFx.CYAN, Offset(0f, y), Size(w, density), alpha = 0.10f * a); y += step }
}

// COMPILED, as wide as the column allows (the size doesn't follow the phone's text size: it must fit the column)
@Composable
private fun rememberHud(width: Float): TextLayoutResult {
    val m = rememberTextMeasurer()
    val dens = LocalDensity.current
    return remember(width, dens) {
        val px = minOf(width * 0.82f / (8 * 0.66f), 34f * dens.density)
        m.measure("COMPILED", TextStyle(fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = with(dens) { px.toSp() }, letterSpacing = 0.06f.em), softWrap = false, maxLines = 1)
    }
}

private fun DrawScope.hud(fx: CompileFx, t: TextLayoutResult, cy: Float) {
    val a = fx.hud
    if (a <= 0f) return
    val open = CompileFx.ramp(fx.ms, CompileFx.WORD, CompileFx.WORD + 110f)
    val tw = t.size.width.toFloat(); val th = t.size.height.toFloat()
    val pad = th * 0.22f
    val half = minOf(size.width, tw + pad * 3) / 2 * open
    val cx = size.width / 2
    val top = cy - th / 2 - pad; val bottom = cy + th / 2 + pad
    clipRect(cx - half, top - 2f * density, cx + half, bottom + 2f * density) {
        drawRect(CompileFx.OBSIDIAN, Offset(cx - half, top), Size(half * 2, bottom - top), alpha = 0.93f * a)
        for (y in listOf(top, bottom - 1.5f * density)) drawRect(Brush.horizontalGradient(listOf(CompileFx.VIOLET, CompileFx.CYAN, CompileFx.VIOLET)), Offset(cx - half, y), Size(half * 2, 1.5f * density), alpha = a)
        val at = Offset(cx - tw / 2, cy - th / 2)
        // the letters come together, and part again as they go out
        val off = density * (1f + 5f * (1f - CompileFx.ramp(fx.ms, CompileFx.WORD + 50f, CompileFx.WORD + 190f)) + 5f * CompileFx.ramp(fx.ms, CompileFx.OUT, CompileFx.MS - 20f))
        drawText(t, CompileFx.CYAN, at - Offset(off, 0f), alpha = 0.8f * a, blendMode = BlendMode.Screen)
        drawText(t, CompileFx.VIOLET, at + Offset(off, 0f), alpha = 0.8f * a, blendMode = BlendMode.Screen)
        drawText(t, Color.White, at, alpha = a)
    }
}
