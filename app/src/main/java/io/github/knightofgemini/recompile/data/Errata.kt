package io.github.knightofgemini.recompile.data

// Official errata of the Main 1 cards (Compile Codex), written in our own words.
// They are drawn over the printed text of the card scans and replace imported texts.
// "" means the printed command no longer exists.
object Errata {
    val zones: Map<String, Map<String, String>> = mapOf(
        "death-1" to mapOf("top" to "Start: you may draw 1 card. If you do, delete 1 other card. Then delete this card."),
        "life-0" to mapOf("top" to "End: if this card is covered, delete this card.", "bottom" to ""),
        // wording only: same effect, clearer text
        "fire-0" to mapOf("bottom" to "When this card would be covered: first draw 1 card. Then flip 1 other card."),
        "metal-1" to mapOf("middle" to "Draw 2 cards. Your opponent can't compile on their next turn."),
        "spirit-1" to mapOf("top" to "When you play cards face-up, you may play them without matching protocols."),
        "plague-3" to mapOf("middle" to "Flip each other face-up uncovered card."),
    )
    fun apply(id: String, t: CardText): CardText {
        val e = zones[id] ?: return t
        return CardText(e["top"] ?: t.top, e["middle"] ?: t.middle, e["bottom"] ?: t.bottom)
    }
}
