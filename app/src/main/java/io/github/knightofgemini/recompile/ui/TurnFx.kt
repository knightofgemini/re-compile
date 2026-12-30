package io.github.knightofgemini.recompile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em

// The bar across the middle of the table when a turn begins, in the style of the compile effect. Like that one it
// follows the clock, so turning the phone never starts it again. start may be in the future (a compile ends first).
class TurnFx(val key: Int, val mine: Boolean, val start: Long = System.nanoTime()) {
    var ms by mutableFloatStateOf(0f)
        private set
    val text get() = if (mine) "YOUR TURN" else "ENEMY TURN"

    fun over(now: Long = System.nanoTime()) = hold >= MS && (now - start) / 1e6f >= MS
    fun tick(now: Long) { ms = ((now - start) / 1e6f).coerceIn(0f, MS).coerceAtMost(hold) }
    // animations turned off in the phone's settings: the bar is simply there, still, for the same time
    fun still(now: Long) { ms = if (now < start || over(now)) 0f else 500f }

    val open get() = CompileFx.ramp(ms, 0f, 170f).let { 1f - (1f - it) * (1f - it) }
    val alpha get() = CompileFx.ramp(ms, 0f, 60f) * (1f - CompileFx.ramp(ms, 930f, MS))
    // how far apart the coloured copies of the letters are: they come together, and part again at the end
    val split get() = 1f + 7f * (1f - CompileFx.ramp(ms, 80f, 280f)) + 7f * CompileFx.ramp(ms, 880f, MS)

    companion object {
        const val MS = 1100f
        // emulator check only: stops the bar at this moment, so it can be photographed
        var hold = Float.MAX_VALUE
    }
}

// Drawn inside the board, above the lines and the compile effect; it never takes a touch.
@Composable
fun TurnLayer(motion: Motion) {
    val fx = motion.turnBar ?: return
    key(fx.key) {
        LaunchedEffect(fx) {
            val off = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
            while (!fx.over()) withFrameNanos { if (off) fx.still(it) else fx.tick(it) }
            motion.endTurn(fx)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = rememberTextMeasurer()
            val dens = LocalDensity.current
            val width = constraints.maxWidth.toFloat()
            // the size doesn't follow the phone's text size: it must fit the table
            val word = remember(fx, width, dens) {
                val px = minOf(width * 0.8f / (10 * 0.72f), 46f * dens.density)
                m.measure(fx.text, TextStyle(fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = with(dens) { px.toSp() }, letterSpacing = 0.12f.em), softWrap = false, maxLines = 1)
            }
            Canvas(Modifier.fillMaxSize()) { bar(fx, word) }
        }
    }
}

private fun DrawScope.bar(fx: TurnFx, t: TextLayoutResult) {
    val a = fx.alpha
    if (a <= 0f) return
    val main = if (fx.mine) CompileFx.CYAN else K.op
    val w = size.width; val cx = w / 2; val cy = size.height / 2
    val tw = t.size.width.toFloat(); val th = t.size.height.toFloat()
    val top = cy - th * 0.78f; val h = th * 1.56f
    val half = cx * fx.open
    clipRect(cx - half, top, cx + half, top + h) {
        // dark in the middle, fading towards the sides of the table
        drawRect(Brush.horizontalGradient(0f to CompileFx.OBSIDIAN.copy(alpha = 0.55f), 0.2f to CompileFx.OBSIDIAN, 0.8f to CompileFx.OBSIDIAN, 1f to CompileFx.OBSIDIAN.copy(alpha = 0.55f)), Offset(0f, top), Size(w, h), alpha = 0.95f * a)
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, main.copy(alpha = 0.22f), Color.Transparent)), Offset(0f, top), Size(w, h), alpha = a)
        val step = 4f * density
        var y = top + (fx.ms * 0.02f * density) % step
        while (y < top + h) { drawRect(main, Offset(0f, y), Size(w, density), alpha = 0.10f * a); y += step }
        val line = 2f * density
        for (e in listOf(top, top + h - line)) drawRect(Brush.horizontalGradient(listOf(CompileFx.VIOLET, main, Color.White, main, CompileFx.VIOLET)), Offset(0f, e), Size(w, line), alpha = a)
        // a light crosses the bar: from your side to the right, from the opponent's to the left
        val run = CompileFx.ramp(fx.ms, 120f, 620f)
        if (run > 0f && run < 1f) {
            val sw = w * 0.22f
            val x = (w + sw) * (if (fx.mine) run else 1f - run) - sw
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, main.copy(alpha = 0.5f), Color.Transparent), x, x + sw), Offset(x, top), Size(sw, h), alpha = a, blendMode = BlendMode.Screen)
        }
        // the last letter has its spacing on the right too: half of it back, to look centred
        val at = Offset(cx - tw / 2 + t.layoutInput.style.fontSize.toPx() * 0.06f, cy - th / 2)
        val off = fx.split * density
        val show = a * CompileFx.ramp(fx.ms, 60f, 180f)
        drawText(t, main, at - Offset(off, 0f), alpha = 0.8f * show, blendMode = BlendMode.Screen)
        drawText(t, CompileFx.VIOLET, at + Offset(off, 0f), alpha = 0.8f * show, blendMode = BlendMode.Screen)
        drawText(t, Color.White, at, alpha = show)
    }
}
