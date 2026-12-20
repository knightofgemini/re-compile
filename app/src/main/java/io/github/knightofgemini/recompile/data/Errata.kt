package io.github.knightofgemini.recompile.data

// Official errata (Compile Codex) that change how a Main 1 card works, written in our own words.
// They are drawn over the printed text of the card scans and replace imported texts.
// "" means the printed command no longer exists.
object Errata {
    val zones: Map<String, Map<String, String>> = mapOf(
        "death-1" to mapOf("top" to "Start: you may draw 1 card. If you do, delete 1 other card. Then delete this card."),
        "life-0" to mapOf("top" to "End: if this card is covered, delete this card.", "bottom" to ""),
    )
    fun apply(id: String, t: CardText): CardText {
        val e = zones[id] ?: return t
        return CardText(e["top"] ?: t.top, e["middle"] ?: t.middle, e["bottom"] ?: t.bottom)
    }
}
