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
    private fun sheetUrl(p: String) =
        "https://raw.githubusercontent.com/NZ3R0K/TabletopSimulator_Compile/refs/heads/main/Assets/Cards/Protocols/Official/Main%201/$p/CommandSheet.png"
    private fun protocolUrl(p: String) =
        "https://raw.githubusercontent.com/NZ3R0K/TabletopSimulator_Compile/refs/heads/main/Assets/Cards/Protocols/Official/Main%201/$p/A.png"
    private val SHEET_VALUES = mapOf("Gravity" to listOf(0, 1, 2, 4, 5, 6), "Metal" to listOf(0, 1, 2, 3, 5, 6))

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

    // ---------- card scans ----------
    fun defaultSheets(): List<Sheet> = Cards.protocols.flatMap { p ->
        val vals = SHEET_VALUES[p] ?: listOf(0, 1, 2, 3, 4, 5)
        listOf(
            Sheet(sheetUrl(p), 3, 2, vals.mapIndexed { i, v -> Cell(i, p.lowercase() + "-" + v) }.toMutableList()),
            Sheet(protocolUrl(p), 1, 1, mutableListOf(Cell(0, Store.protocolKey(p)))),
        )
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
        for (c in cards) {
            val proto = Cards.protocols.firstOrNull { it.equals(c.optString("Nickname").trim(), true) } ?: continue
            val tags = c.optJSONArray("Tags")
            val tagList = if (tags == null) emptyList() else (0 until tags.length()).map { tags.optString(it) }
            val id = if ("Protocol" in tagList) Store.protocolKey(proto) else {
                val v = c.optString("Description").trim().toIntOrNull() ?: continue
                if (tags != null && "Card" !in tagList) continue
                proto.lowercase() + "-" + v
            }
            if (Cards.byId[id] == null && !id.startsWith("protocol-")) continue
            val cardId = c.optInt("CardID")
            val decks = c.getJSONObject("CustomDeck")
            val deck = decks.optJSONObject((cardId / 100).toString()) ?: decks.optJSONObject(decks.keys().next()) ?: continue
            val url = deck.optString("FaceURL")
            if (url.isEmpty()) continue
            val sh = sheets.getOrPut(url) { Sheet(url, deck.optInt("NumWidth", 1), deck.optInt("NumHeight", 1), ArrayList()) }
            if (sh.cells.none { it.id == id }) sh.cells.add(Cell(cardId % 100, id))
        }
        if (sheets.isEmpty()) throw IllegalArgumentException("No Main 1 cards found in this file.")
        return sheets.values.toList()
    }

    suspend fun importSheets(sheets: List<Sheet>, progress: (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        var n = 0
        sheets.forEachIndexed { k, sh ->
            val bytes = httpBytes(sh.url)
            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalStateException("Image not readable: " + sh.url.substringAfterLast('/'))
            val cw = src.width / sh.cols
            val ch = src.height / sh.rows
            val w = 375
            val h = w * ch / cw
            for (cell in sh.cells) {
                val x = (cell.index % sh.cols) * cw
                val y = (cell.index / sh.cols) * ch
                var part = Bitmap.createBitmap(src, x, y, cw, ch)
                if (cell.id.startsWith("protocol-")) {
                    // protocol cards lie sideways: turn them so the name reads horizontally
                    val m = android.graphics.Matrix().apply { postRotate(-90f) }
                    part = Bitmap.createBitmap(part, 0, 0, part.width, part.height, m, true)
                }
                val small = if (cell.id.startsWith("protocol-")) Bitmap.createScaledBitmap(part, 480, 480 * part.height / part.width, true)
                    else Bitmap.createScaledBitmap(part, w, h, true)
                withContext(Dispatchers.Main) { Store.saveScan(cell.id, small) }
                if (part !== small) part.recycle()
                n++
            }
            src.recycle()
            withContext(Dispatchers.Main) { progress((k + 1f) / sheets.size) }
        }
        n
    }
}
