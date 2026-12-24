package io.github.knightofgemini.recompile.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import io.github.knightofgemini.recompile.data.Store
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

// Short original sounds, made by the app itself (sine tones, sweeps and noise): no audio files in the repository.
// Each game step plays at most one sound, the most important of what happened (Settings > Sounds).
object Sfx {
    private const val RATE = 22050
    private var pool: SoundPool? = null
    private val ids = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val pending = HashSet<String>()
    // most important first
    private val order = listOf("win", "lose", "compile", "delete", "control", "turn", "play", "flip", "move", "draw")

    fun init(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(3)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        pool = p
        val dir = ctx.cacheDir
        thread(name = "sfx") {
            for ((name, pcm) in sounds()) {
                val f = File(dir, "sfx-$name.wav")
                try { f.writeBytes(wav(pcm)); ids[name] = p.load(f.absolutePath, 1) } catch (_: Exception) {}
            }
        }
    }

    fun once(name: String) { pending.add(name) }

    fun flush() {
        val top = order.firstOrNull { it in pending }
        pending.clear()
        if (top != null) play(top)
    }

    fun play(name: String) {
        if (!Store.sound) return
        val id = ids[name] ?: return
        pool?.play(id, 0.55f, 0.55f, 1, 0, 1f)
    }

    // ---------- synthesis ----------
    private fun buf(sec: Double) = DoubleArray((RATE * sec).toInt())

    // a tone whose pitch glides from f0 to f1, with a quick attack and an exponential decay
    private fun tone(out: DoubleArray, start: Double, len: Double, f0: Double, f1: Double, amp: Double, decay: Double) {
        val s0 = (start * RATE).toInt(); val n = (len * RATE).toInt()
        var ph = 0.0
        for (i in 0 until n) {
            val k = s0 + i; if (k >= out.size) break
            val t = i.toDouble() / RATE
            val f = f0 + (f1 - f0) * (i.toDouble() / n)
            ph += 2 * PI * f / RATE
            val env = minOf(1.0, t / 0.004) * exp(-t * decay)
            out[k] += amp * env * (sin(ph) + 0.25 * sin(2 * ph))
        }
    }

    private fun noise(out: DoubleArray, start: Double, len: Double, amp: Double, decay: Double, seed: Int) {
        val r = Random(seed); val s0 = (start * RATE).toInt(); val n = (len * RATE).toInt()
        var lp = 0.0
        for (i in 0 until n) {
            val k = s0 + i; if (k >= out.size) break
            val t = i.toDouble() / RATE
            lp += 0.35 * ((r.nextDouble() * 2 - 1) - lp) // soften the hiss
            out[k] += amp * lp * minOf(1.0, t / 0.002) * exp(-t * decay)
        }
    }

    private fun sounds(): Map<String, DoubleArray> {
        val m = LinkedHashMap<String, DoubleArray>()
        m["draw"] = buf(0.09).also { tone(it, 0.0, 0.09, 1900.0, 1500.0, 0.25, 55.0); noise(it, 0.0, 0.05, 0.15, 90.0, 1) }
        m["play"] = buf(0.16).also { tone(it, 0.0, 0.16, 170.0, 85.0, 0.7, 26.0); noise(it, 0.0, 0.03, 0.25, 120.0, 2) }
        m["flip"] = buf(0.15).also { tone(it, 0.0, 0.15, 520.0, 1250.0, 0.3, 22.0); noise(it, 0.0, 0.12, 0.12, 30.0, 3) }
        m["move"] = buf(0.13).also { tone(it, 0.0, 0.13, 950.0, 480.0, 0.3, 25.0) }
        m["delete"] = buf(0.3).also { noise(it, 0.0, 0.3, 0.6, 14.0, 4); tone(it, 0.0, 0.25, 110.0, 55.0, 0.5, 16.0) }
        m["control"] = buf(0.32).also { tone(it, 0.0, 0.16, 660.0, 660.0, 0.35, 14.0); tone(it, 0.12, 0.2, 990.0, 990.0, 0.35, 12.0) }
        m["turn"] = buf(0.36).also { tone(it, 0.0, 0.18, 784.0, 784.0, 0.3, 12.0); tone(it, 0.13, 0.23, 1046.5, 1046.5, 0.3, 10.0) }
        m["compile"] = buf(0.75).also { for ((i, f) in listOf(523.25, 659.25, 783.99, 1046.5).withIndex()) tone(it, i * 0.09, 0.75 - i * 0.09, f, f, 0.26, 5.5) }
        m["win"] = buf(0.95).also { for ((i, f) in listOf(523.25, 659.25, 783.99, 1046.5, 1318.5).withIndex()) tone(it, i * 0.11, 0.95 - i * 0.11, f, f, 0.24, 4.5) }
        m["lose"] = buf(0.95).also { for ((i, f) in listOf(659.25, 587.33, 523.25, 440.0).withIndex()) tone(it, i * 0.16, 0.95 - i * 0.16, f, f * 0.98, 0.26, 4.0) }
        return m
    }

    private fun wav(x: DoubleArray): ByteArray {
        val peak = maxOf(1e-9, x.maxOf { kotlin.math.abs(it) })
        val g = minOf(1.0, 0.9 / peak)
        val data = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in x) data.putShort((v * g * 32767).toInt().coerceIn(-32768, 32767).toShort())
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + x.size * 2); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(RATE); h.putInt(RATE * 2); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(x.size * 2)
        return h.array() + data.array()
    }
}
