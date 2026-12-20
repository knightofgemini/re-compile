package io.github.knightofgemini.recompile.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.knightofgemini.recompile.engine.Cards
import org.json.JSONObject
import java.io.File

class CardText(val top: String, val middle: String, val bottom: String)

// Everything the app keeps on the phone: settings, imported card texts and card scans.
object Store {
    private lateinit var ctx: Context
    private val prefs get() = ctx.getSharedPreferences("compile", Context.MODE_PRIVATE)

    var control by mutableStateOf(true)
    var orientation by mutableStateOf("auto") // auto | portrait | landscape
    var firstPref by mutableStateOf("r")      // 0 me | 1 opponent | r random
    var originals by mutableStateOf<Map<String, CardText>?>(null)
    val scans = mutableStateMapOf<String, ImageBitmap>()
    var scanVersion by mutableIntStateOf(0)

    fun init(c: Context) {
        ctx = c.applicationContext
        control = prefs.getBoolean("control", true)
        orientation = prefs.getString("orientation", "auto") ?: "auto"
        firstPref = prefs.getString("first", "r") ?: "r"
        loadTexts()
        loadScans()
    }

    fun saveControl(v: Boolean) { control = v; prefs.edit().putBoolean("control", v).apply() }
    fun saveOrientation(v: String) { orientation = v; prefs.edit().putString("orientation", v).apply() }
    fun saveFirst(v: String) { firstPref = v; prefs.edit().putString("first", v).apply() }

    // ---------- texts ----------
    private val textsFile get() = File(ctx.filesDir, "texts.json")
    private fun loadTexts() {
        try {
            if (!textsFile.exists()) return
            val j = JSONObject(textsFile.readText())
            val m = HashMap<String, CardText>()
            for (k in j.keys()) { val o = j.getJSONObject(k); m[k] = CardText(o.optString("top"), o.optString("middle"), o.optString("bottom")) }
            if (m.size == Cards.list.size) originals = m
        } catch (_: Exception) {}
    }
    fun saveTexts(m: Map<String, CardText>?) {
        if (m == null) { textsFile.delete(); originals = null; return }
        val j = JSONObject()
        for ((k, v) in m) j.put(k, JSONObject().put("top", v.top).put("middle", v.middle).put("bottom", v.bottom))
        textsFile.writeText(j.toString())
        originals = m
    }
    // Placeholder texts are shown only until the originals are imported.
    fun textOf(id: String): CardText {
        originals?.get(id)?.let { return it }
        val d = Cards.byId[id]!!
        return CardText(d.top, d.middle, d.bottom)
    }

    // ---------- scans ----------
    fun protocolKey(p: String) = "protocol-" + p.lowercase()
    val cardScanCount get() = Cards.list.count { scans.containsKey(it.id) }
    fun protocolScan(p: String): ImageBitmap? = scans[protocolKey(p)]
    val scanDir get() = File(ctx.filesDir, "scans").apply { mkdirs() }
    private fun loadScans() {
        for (id in Cards.list.map { it.id } + Cards.protocols.map { protocolKey(it) }) {
            val f = File(scanDir, "$id.jpg")
            if (f.exists()) decode(f)?.let { scans[id] = it }
        }
        scanVersion++
    }
    private fun decode(f: File): ImageBitmap? = try { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() } catch (_: Exception) { null }
    fun saveScan(id: String, bmp: Bitmap) {
        val f = File(scanDir, "$id.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        scans[id] = bmp.asImageBitmap()
        scanVersion++
    }
    fun clearScans() {
        scanDir.listFiles()?.forEach { it.delete() }
        scans.clear()
        scanVersion++
    }
}
