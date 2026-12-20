package io.github.knightofgemini.recompile.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.knightofgemini.recompile.engine.Cards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Importers {
    const val TEXTS_URL = "https://ryanascherr.github.io/compile/script.js"

    class Cell(val index: Int, val id: String)
    class Sheet(val url: String, val cols: Int, val rows: Int, val cells: MutableList<Cell>)

    fun httpBytes(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "re-compile")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP " + c.responseCode)
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    // ---------- card texts ----------
    private fun cleanHtml(h: String): String = h
        .replace(Regex("(?is)<span[^>]*emphasis[^>]*>(.*?)</span>"), "**$1**")
        .replace(Regex("(?i)<br\\s*/?>"), " ")
        .replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("\\s+"), " ").replace("** ", "**").trim()

    fun parseTexts(text: String): Map<String, CardText> {
        val list: JSONArray = try {
            val t = text.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).getJSONArray("cards")
        } catch (e: Exception) {
            val at = text.indexOf('[')
            val end = text.indexOf("\n]", at)
            if (at < 0 || end < 0) throw IllegalArgumentException("No card list found in this file.")
            var body = text.substring(at, end + 2)
            body = body.replace(Regex("(?m)^(\\s*)([A-Za-z_]\\w*)\\s*:"), "$1\"$2\":").replace(Regex(",(\\s*[}\\]])"), "$1")
            JSONArray(body)
        }
        val m = HashMap<String, CardText>()
        for (c in Cards.list) {
            var found: JSONObject? = null
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                if (o.optString("protocol").equals(c.protocol, true) && o.optString("value").trim() == c.value.toString()) { found = o; break }
            }
            found ?: throw IllegalArgumentException("Missing card: ${c.protocol} ${c.value}. Nothing was imported.")
            m[c.id] = CardText(cleanHtml(found.optString("top")), cleanHtml(found.optString("middle")), cleanHtml(found.optString("bottom")))
        }
        return m
    }

    suspend fun downloadTexts(): Map<String, CardText> = withContext(Dispatchers.IO) { parseTexts(String(httpBytes(TEXTS_URL))) }

    // ---------- Compile Codex (official errata) ----------
    suspend fun readCodex(ctx: android.content.Context, bytes: ByteArray): CodexReader.Result = withContext(Dispatchers.IO) {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.applicationContext)
        // page by page, dropping the page number at the bottom of each page
        val text = com.tom_roush.pdfbox.pdmodel.PDDocument.load(bytes).use { doc ->
            val st = com.tom_roush.pdfbox.text.PDFTextStripper()
            (1..doc.numberOfPages).joinToString("\n") { n ->
                st.startPage = n; st.endPage = n
                st.getText(doc).trim().replace(Regex("\\s*\\d{1,3}$"), "")
            }
        }
        val protocols = JSONObject(ctx.assets.open("scans.json").use { String(it.readBytes()) }).getJSONArray("protocols").let { a -> (0 until a.length()).map { a.getString(it) } }
        val r = CodexReader.parse(text, protocols)
        if (r.errata.isEmpty()) throw IllegalArgumentException("No errata found: is this the Compile Codex?")
        r
    }

    // ---------- card scans ----------
    // Addresses of every image of the Tabletop Simulator mod (assets/scans.json): command cards of all sets,
    // both sides of every protocol card, the card back and the Control component. Only addresses are in the app.
    private var manifest: List<Sheet>? = null
    fun allSheets(ctx: android.content.Context): List<Sheet> {
        manifest?.let { return it }
        val j = JSONObject(ctx.assets.open("scans.json").use { String(it.readBytes()) })
        val arr = j.getJSONArray("sheets")
        val out = ArrayList<Sheet>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val cells = o.getJSONArray("cells")
            out.add(Sheet(o.getString("url"), o.getInt("cols"), o.getInt("rows"),
                (0 until cells.length()).map { k -> cells.getJSONObject(k).let { Cell(it.getInt("i"), it.getString("id")) } }.toMutableList()))
        }
        manifest = out
        return out
    }
    fun main1Ids(): Set<String> = (Cards.list.map { it.id } + Cards.protocols.flatMap { listOf(Store.protocolKey(it), Store.compiledKey(it)) } +
        listOf("back", "control", "control-back")).toSet()

    fun main1Sheets(ctx: android.content.Context): List<Sheet> {
        val ids = main1Ids()
        return allSheets(ctx).mapNotNull { sh -> sh.cells.filter { it.id in ids }.takeIf { it.isNotEmpty() }?.let { Sheet(sh.url, sh.cols, sh.rows, it.toMutableList()) } }
    }

    fun sheetsFromTTS(text: String): List<Sheet> {
        val cards = ArrayList<JSONObject>()
        fun walk(o: Any?) {
            when (o) {
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
                is JSONObject -> {
                    val n = o.optString("Name")
                    if ((n == "Card" || n == "CardCustom") && o.has("CustomDeck")) cards.add(o)
                    for (k in o.keys()) { val v = o.opt(k); if (v is JSONObject || v is JSONArray) walk(v) }
                }
            }
        }
        walk(JSONObject(text))
        val sheets = LinkedHashMap<String, Sheet>()
        fun add(url: String, cols: Int, rows: Int, index: Int, id: String) {
            if (url.isEmpty()) return
            val sh = sheets.getOrPut(url) { Sheet(url, cols, rows, ArrayList()) }
            if (sh.cells.none { it.id == id }) sh.cells.add(Cell(index, id))
        }
        for (c in cards) {
            val nick = c.optString("Nickname").trim()
            if (nick.isEmpty()) continue
            val tags = c.optJSONArray("Tags")
            val tagList = if (tags == null) emptyList() else (0 until tags.length()).map { tags.optString(it) }
            val desc = c.optString("Description").trim()
            val cardId = c.optInt("CardID")
            val decks = c.getJSONObject("CustomDeck")
            val deck = decks.optJSONObject((cardId / 100).toString()) ?: decks.optJSONObject(decks.keys().next()) ?: continue
            val face = deck.optString("FaceURL")
            val back = deck.optString("BackURL")
            val cols = deck.optInt("NumWidth", 1)
            val rows = deck.optInt("NumHeight", 1)
            val p = nick.lowercase()
            when {
                nick == "Control Component" -> { add(face, cols, rows, cardId % 100, "control"); add(back, 1, 1, 0, "control-back") }
                "Protocol" in tagList || (tagList.isEmpty() && desc.isEmpty()) -> { add(face, cols, rows, cardId % 100, "protocol-$p"); add(back, 1, 1, 0, "protocol-$p-compiled") }
                else -> {
                    val v = desc.toIntOrNull() ?: continue
                    add(face, cols, rows, cardId % 100, "$p-$v")
                    if (back.contains("Cardback")) add(back, 1, 1, 0, "back")
                }
            }
        }
        if (sheets.isEmpty()) throw IllegalArgumentException("No Compile cards found in this file.")
        return sheets.values.toList()
    }

    // Downloads the sheets and cuts them into cards; images already on the phone are skipped,
    // so an interrupted download continues where it stopped.
    suspend fun importSheets(sheets: List<Sheet>, progress: (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        var n = 0
        sheets.forEachIndexed { k, sh ->
            val todo = sh.cells.filter { Store.have[it.id] != true }
            if (todo.isNotEmpty()) {
                val bytes = httpBytes(sh.url)
                val dec = android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
                    ?: throw IllegalStateException("Image not readable: " + sh.url.substringAfterLast('/'))
                val cw = dec.width / sh.cols
                val ch = dec.height / sh.rows
                for (cell in todo) {
                    val x = (cell.index % sh.cols) * cw
                    val y = (cell.index / sh.cols) * ch
                    if (y + ch > dec.height) continue
                    val opts = BitmapFactory.Options().apply { inSampleSize = if (cw >= 700) 2 else 1 }
                    var part = dec.decodeRegion(android.graphics.Rect(x, y, x + cw, y + ch), opts) ?: continue
                    val isProtocol = cell.id.startsWith("protocol-") || cell.id.startsWith("control")
                    if (isProtocol && part.height > part.width) {
                        // protocol cards lie sideways: turn them so the name reads horizontally
                        val m = android.graphics.Matrix().apply { postRotate(-90f) }
                        part = Bitmap.createBitmap(part, 0, 0, part.width, part.height, m, true)
                    }
                    val w = if (isProtocol) 480 else 375
                    val small = Bitmap.createScaledBitmap(part, w, maxOf(1, w * part.height / part.width), true)
                    withContext(Dispatchers.Main) { Store.saveScan(cell.id, small) }
                    if (part !== small) part.recycle()
                    n++
                }
                dec.recycle()
            }
            withContext(Dispatchers.Main) { progress((k + 1f) / sheets.size) }
        }
        n
    }
}
