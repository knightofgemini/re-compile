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
    // Errata of a card: the official text read from the user's Compile Codex PDF when loaded, otherwise ours.
    fun forCard(id: String): Map<String, String>? = Store.officialErrata?.get(id) ?: zones[id]

    fun apply(id: String, t: CardText): CardText {
        val e = forCard(id) ?: return t
        return CardText(e["top"] ?: t.top, e["middle"] ?: t.middle, e["bottom"] ?: t.bottom)
    }
}

// Reads the errata out of the Compile Codex PDF (text only, on the phone): for each card heading
// ("Death 1", "Smoke 0 and 3") the lines "ERRATA(date): The top command should be: “…”" and
// "This card should have no bottom command."
object CodexReader {
    class Result(val revision: String?, val errata: Map<String, Map<String, String>>)

    fun parse(rawText: String, protocols: List<String>): Result {
        val t = rawText.replace(Regex("\\s+"), " ")
        val revision = Regex("Last revision: (\\S+)").find(t)?.groupValues?.get(1)
        val start = t.lastIndexOf("Card Clarifications, Rulings, and Errata").coerceAtLeast(0)
        val body = t.substring(start)
        val names = protocols.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val heads = Regex("\\b($names) (\\d)(?: and (\\d))? (?=●)").findAll(body).toList()
        val out = LinkedHashMap<String, MutableMap<String, String>>()
        heads.forEachIndexed { i, h ->
            val sec = body.substring(h.range.last + 1, if (i + 1 < heads.size) heads[i + 1].range.first else body.length)
            val ids = listOfNotNull(h.groupValues[2], h.groupValues[3].ifEmpty { null }).map { h.groupValues[1].lowercase() + "-" + it }
            for (m in Regex("ERRATA ?\\([^)]*\\):(.*?)(?=●|$)").findAll(sec)) {
                val e = m.groupValues[1]
                for (q in Regex("(top|middle|bottom) command should be:? ?[“\"](.+?)[”\"]").findAll(e))
                    ids.forEach { out.getOrPut(it) { LinkedHashMap() }[q.groupValues[1]] = q.groupValues[2].trim() }
                for (q in Regex("should have no (top|middle|bottom) command").findAll(e))
                    ids.forEach { out.getOrPut(it) { LinkedHashMap() }[q.groupValues[1]] = "" }
            }
        }
        return Result(revision, out)
    }
}
