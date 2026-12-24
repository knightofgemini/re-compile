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
    var view3d by mutableStateOf(true)
    // cards on the table: one style for phones, one for tablets (full | strip | adaptive | native | line | tile)
    var phoneStyle by mutableStateOf("native")
    var tabletStyle by mutableStateOf("native")
    var tablet by mutableStateOf(false)        // set by the screen: the smaller side is 600 dp or more
    val cardStyle: String get() = if (tablet) tabletStyle else phoneStyle
    var haptics by mutableStateOf(true)        // short vibrations when you pick, play or can't play
    var orientation by mutableStateOf("auto") // auto | portrait | landscape
    var firstPref by mutableStateOf("r")      // 0 me | 1 opponent | r random
    var popupStyle by mutableStateOf("banner") // banner | bubble | off: what a card played or an effect shows on screen
    var chainTrail by mutableStateOf(true)     // chain bar, step numbers on cards and arrows to targets
    var turnRecap by mutableStateOf(true)      // summary of the opponent's turn when yours starts
    var fxSpeed by mutableStateOf("normal")    // fast | normal | slow: pause each time a card's text starts
    var originals by mutableStateOf<Map<String, CardText>?>(null)
    var officialErrata by mutableStateOf<Map<String, Map<String, String>>?>(null)
    var codexRevision by mutableStateOf<String?>(null)
    var scanVersion by mutableIntStateOf(0)

    fun init(c: Context) {
        ctx = c.applicationContext
        control = prefs.getBoolean("control", true)
        view3d = prefs.getBoolean("view3d", true)
        phoneStyle = prefs.getString("cardStyle", "native") ?: "native"
        // tablets start from the style chosen so far, until one is picked for them
        tabletStyle = prefs.getString("cardStyleTablet", null) ?: phoneStyle
        haptics = prefs.getBoolean("haptics", true)
        sound = prefs.getBoolean("sound", true)
        orientation = prefs.getString("orientation", "auto") ?: "auto"
        firstPref = prefs.getString("first", "r") ?: "r"
        aiLevel = prefs.getString("aiLevel", "normal") ?: "normal"
        popupStyle = prefs.getString("popupStyle", "banner") ?: "banner"
        chainTrail = prefs.getBoolean("chainTrail", true)
        turnRecap = prefs.getBoolean("turnRecap", true)
        fxSpeed = prefs.getString("fxSpeed", "normal") ?: "normal"
        loadTexts()
        loadErrata()
        loadScans()
    }

    // the style of the device in use
    fun saveCardStyle(v: String) = if (tablet) saveTabletStyle(v) else savePhoneStyle(v)
    fun savePhoneStyle(v: String) { phoneStyle = v; prefs.edit().putString("cardStyle", v).apply() }
    fun saveTabletStyle(v: String) { tabletStyle = v; prefs.edit().putString("cardStyleTablet", v).apply() }
    fun saveHaptics(v: Boolean) { haptics = v; prefs.edit().putBoolean("haptics", v).apply() }
    fun saveView3d(v: Boolean) { view3d = v; prefs.edit().putBoolean("view3d", v).apply() }
    fun saveControl(v: Boolean) { control = v; prefs.edit().putBoolean("control", v).apply() }
    fun saveOrientation(v: String) { orientation = v; prefs.edit().putString("orientation", v).apply() }
    fun savePopupStyle(v: String) { popupStyle = v; prefs.edit().putString("popupStyle", v).apply() }
    fun saveChainTrail(v: Boolean) { chainTrail = v; prefs.edit().putBoolean("chainTrail", v).apply() }
    fun saveTurnRecap(v: Boolean) { turnRecap = v; prefs.edit().putBoolean("turnRecap", v).apply() }
    fun saveFxSpeed(v: String) { fxSpeed = v; prefs.edit().putString("fxSpeed", v).apply() }
    fun fxPauseMs() = when (fxSpeed) { "slow" -> 1100L; "fast" -> 0L; else -> 550L }
    // The opponent's moves: short pauses by default, and a long one only after what matters most
    // (a line compiled, a card deleted, Control taken), so it can be seen before the game goes on.
    fun oppPauseMs() = when (fxSpeed) { "slow" -> 2400L; "fast" -> 700L; else -> 1400L }
    fun oppThinkMs(play: Boolean) = when (fxSpeed) { "slow" -> if (play) 2600L else 2000L; "fast" -> if (play) 900L else 600L; else -> if (play) 1600L else 1200L }
    fun bigPauseMs() = when (fxSpeed) { "slow" -> 2200L; "fast" -> 1000L; else -> 1600L }
    var sound by mutableStateOf(true)
    fun saveSound(v: Boolean) { sound = v; prefs.edit().putBoolean("sound", v).apply() }
    var aiLevel by mutableStateOf("normal") // easy | normal | hard (engine.Level keys)
    fun saveAiLevel(v: String) { aiLevel = v; prefs.edit().putString("aiLevel", v).apply() }
    fun saveFirst(v: String) { firstPref = v; prefs.edit().putString("first", v).apply() }

    // ---------- the game in progress against the AI (and its draft), so it survives the app being closed ----------
    val savedGame: String? get() = prefs.getString("savedGame", null)
    val savedDraft: String? get() = prefs.getString("savedDraft", null)
    // the online game in progress (SavedOnline), to rejoin its room after the app was closed
    val savedOnline: String? get() = prefs.getString("savedOnline", null)
    fun saveOnline(v: String?) { prefs.edit().apply { if (v == null) remove("savedOnline") else putString("savedOnline", v) }.apply() }
    fun saveGame(v: String?) { prefs.edit().apply { if (v == null) remove("savedGame") else putString("savedGame", v) }.apply() }
    fun saveDraft(v: String?) { prefs.edit().apply { if (v == null) remove("savedDraft") else putString("savedDraft", v) }.apply() }

    // ---------- official errata (from the Compile Codex PDF) ----------
    private val errataFile get() = File(ctx.filesDir, "errata.json")
    private fun loadErrata() {
        try {
            if (!errataFile.exists()) return
            val j = JSONObject(errataFile.readText())
            codexRevision = j.optString("revision").ifEmpty { null }
            val e = j.getJSONObject("errata")
            val m = HashMap<String, Map<String, String>>()
            for (k in e.keys()) { val o = e.getJSONObject(k); m[k] = o.keys().asSequence().associateWith { o.getString(it) } }
            officialErrata = m
        } catch (_: Exception) {}
    }
    fun saveErrata(revision: String?, m: Map<String, Map<String, String>>?) {
        if (m == null) { errataFile.delete(); officialErrata = null; codexRevision = null; return }
        val e = JSONObject()
        for ((k, v) in m) e.put(k, JSONObject(v))
        errataFile.writeText(JSONObject().put("revision", revision ?: "").put("errata", e).toString())
        officialErrata = m; codexRevision = revision
    }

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
        originals?.get(id)?.let { return Errata.apply(id, it) }
        val d = Cards.byId[id]!!
        return CardText(d.top, d.middle, d.bottom)
    }

    // ---------- scans ----------
    // Images are kept as files and decoded only when shown (all sets together are ~360 images).
    fun protocolKey(p: String) = "protocol-" + p.lowercase()
    fun compiledKey(p: String) = "protocol-" + p.lowercase() + "-compiled"
    val have = mutableStateMapOf<String, Boolean>()
    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    val cardScanCount get() = Cards.list.count { have.containsKey(it.id) }
    val hasScans get() = cardScanCount > 0
    val totalImages get() = have.size
    fun protocolScan(p: String): ImageBitmap? = scan(protocolKey(p))
    fun compiledScan(p: String): ImageBitmap? = scan(compiledKey(p))
    val scanDir get() = File(ctx.filesDir, "scans").apply { mkdirs() }
    private fun loadScans() {
        scanDir.listFiles()?.forEach { f -> if (f.name.endsWith(".jpg")) have[f.name.removeSuffix(".jpg")] = true }
        scanVersion++
    }
    fun scan(id: String): ImageBitmap? {
        if (have[id] != true) return null
        cache[id]?.let { return it }
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val bmp = try { BitmapFactory.decodeFile(File(scanDir, "$id.jpg").absolutePath, opts)?.asImageBitmap() } catch (_: Exception) { null } ?: return null
        cache[id] = bmp
        if (cache.size > 140) cache.remove(cache.keys.first())
        return bmp
    }
    fun saveScan(id: String, bmp: Bitmap) {
        val f = File(scanDir, "$id.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        cache.remove(id)
        have[id] = true
        scanVersion++
    }
    fun clearScans() {
        scanDir.listFiles()?.forEach { it.delete() }
        cache.clear(); have.clear()
        scanVersion++
    }
}
