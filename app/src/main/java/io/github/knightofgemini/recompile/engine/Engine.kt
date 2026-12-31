package io.github.knightofgemini.recompile.engine

// Compile engine: rules, the 72 Main 1 card effects and turn flow.
// Every choice goes through `ask` (a suspend function): the UI, the network or the AI answers it.
// The engine only uses its own seeded random generator, so two phones with the same seed and the
// same answers play exactly the same game (used by online play).

class CardDef(val id: String, val protocol: String, val value: Int, val top: String, val middle: String, val bottom: String)

object Cards {
    val list get() = CardData.list
    val byId: Map<String, CardDef> by lazy { CardData.list.associateBy { it.id } }
    val protocols: List<String> by lazy { CardData.list.map { it.protocol }.distinct() }
    fun name(id: String) = byId[id]!!.let { it.protocol + " " + it.value }
}

class C(val uid: Int, val id: String, val owner: Int, var up: Boolean = false) {
    fun copy() = C(uid, id, owner, up)
    val def get() = Cards.byId[id]!!
}

class Proto(val name: String, var compiled: Boolean = false) {
    fun copy() = Proto(name, compiled)
}

class P(
    var protocols: MutableList<Proto>,
    var deck: MutableList<C>,
    val hand: MutableList<C>,
    var trash: MutableList<C>,
    val lines: MutableList<MutableList<C>>,
) {
    fun copy() = P(
        protocols.map { it.copy() }.toMutableList(), deck.map { it.copy() }.toMutableList(),
        hand.map { it.copy() }.toMutableList(), trash.map { it.copy() }.toMutableList(),
        lines.map { l -> l.map { it.copy() }.toMutableList() }.toMutableList(),
    )
}

// card/up: the card involved and whether its face is public; nest: how many effects were resolving
// when it happened (0 = a player's own action); n: how many cards (draw, discard)
class Ev(val id: Int, val t: String, val uid: Int = -1, val p: Int = -1, val l: Int = -1, val zone: String = "",
         val card: String = "", val up: Boolean = false, val nest: Int = 0, val n: Int = 0, val by: Int = -1)
data class Src(val uid: Int, val zone: String)
data class Play(val uid: Int, val line: Int, val up: Boolean)
data class Opt(val label: String, val value: Any?)
class Preview(val op: String, val uid: Int = -1, val where: String = "", val dest: String = "", val from: Int = -1, val target: Int = -1)

sealed class Req(val player: Int, val prompt: String, val source: Src?) {
    class Card(player: Int, prompt: String, val options: List<Int>, val optional: Boolean, val action: String, source: Src?) : Req(player, prompt, source)
    class Line(player: Int, prompt: String, val options: List<Int>, val optional: Boolean, val preview: Preview?, source: Src?) : Req(player, prompt, source)
    class Choice(player: Int, prompt: String, val options: List<Opt>, val preview: Preview?, val prefer: Int, source: Src?) : Req(player, prompt, source)
    class Hand(player: Int, prompt: String, val options: List<Int>, val min: Int, val max: Int, source: Src?) : Req(player, prompt, source)
    class PlayReq(player: Int, prompt: String, val plays: List<Play>, val canRefresh: Boolean, val main: Boolean, source: Src?) : Req(player, prompt, source)
    class Reveal(player: Int, prompt: String, val cards: List<String>) : Req(player, prompt, null)
}

object Refresh

class FE(val p: Int, val l: Int, val i: Int, val c: C, val covered: Boolean)

class S(
    var seed: Int,
    var uidN: Int,
    var current: Int,
    var names: List<String>,
    var controlRule: Boolean,
    val players: MutableList<P>,
) {
    var control: Int? = null
    // turn number on which each player cannot compile (Metal 1), 0 = none
    val noCompileTurn = IntArray(2)
    // card that set the ban (shown to the player even after the card has left the table)
    val noCompileBy = arrayOfNulls<String>(2)
    fun noCompile(p: Int) = noCompileTurn[p] >= turn
    var winner: Int? = null
    var turn = 1
    val log = ArrayList<String>()
    val events = ArrayList<Ev>()
    var evId = 0
    var silent = false
    val src = ArrayList<Src>()
    var limbo = ArrayList<C>()
    var depth = 0
    var inAfterDraw = false

    fun copy(): S {
        val n = S(seed, uidN, current, names, controlRule, players.map { it.copy() }.toMutableList())
        n.control = control; n.noCompileTurn[0] = noCompileTurn[0]; n.noCompileTurn[1] = noCompileTurn[1]
        n.noCompileBy[0] = noCompileBy[0]; n.noCompileBy[1] = noCompileBy[1]
        n.winner = winner; n.turn = turn; n.evId = evId
        n.limbo = ArrayList(limbo.map { it.copy() })
        return n
    }

    // The whole game state as text (not the log or the screen events): zones card by card in order, with card id,
    // owner and face; protocols; turn, player, Control, compile bans, winner, random state. Used to check that a
    // saved game, replayed, is exactly the game that was saved.
    fun stateKey(): String {
        fun cs(l: List<C>) = l.joinToString(",") { "${it.uid}:${it.id}:${it.owner}${if (it.up) "+" else "-"}" }
        val sb = StringBuilder("t$turn c$current k$control n${noCompileTurn.toList()}${noCompileBy.toList()} w$winner r$seed u$uidN L[${cs(limbo)}]")
        for (pl in players) sb.append(" | P ${pl.protocols.joinToString(",") { it.name + (if (it.compiled) "*" else "") }} D[${cs(pl.deck)}] H[${cs(pl.hand)}] T[${cs(pl.trash)}] " +
            pl.lines.joinToString(" ") { "[${cs(it)}]" })
        return sb.toString()
    }

    fun rnd(): Double {
        seed += 0x6D2B79F5
        var t = seed
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL).toDouble() / 4294967296.0
    }

    fun <T> shuffle(a: MutableList<T>): MutableList<T> {
        for (i in a.size - 1 downTo 1) {
            val j = (rnd() * (i + 1)).toInt()
            val x = a[i]; a[i] = a[j]; a[j] = x
        }
        return a
    }

    fun who(p: Int) = names[p]
    fun log(m: String) { if (!silent) { log.add(m); if (log.size > 300) log.removeAt(0) } }
    fun emit(t: String, uid: Int = -1, p: Int = -1, l: Int = -1, zone: String = "", card: String? = null, up: Boolean? = null, n: Int = 0) {
        if (silent) return
        evId++
        val f = if (uid >= 0 && (card == null || up == null)) find(uid) else null
        val by = src.lastOrNull()?.let { if (t == "activate" && src.size >= 1) src.getOrNull(src.size - 2)?.uid ?: -1 else it.uid } ?: -1
        events.add(Ev(evId, t, uid, if (p == -1 && f != null) f.p else p, if (l == -1 && f != null) f.l else l, zone,
            card ?: f?.c?.id ?: "", up ?: f?.c?.up ?: false, src.size, n, by))
        if (events.size > 150) events.removeAt(0)
    }

    fun find(uid: Int): FE? {
        for (p in 0..1) for (l in 0..2) {
            val st = players[p].lines[l]
            for (i in st.indices) if (st[i].uid == uid) return FE(p, l, i, st[i], i < st.size - 1)
        }
        return null
    }

    fun field(): List<FE> {
        val out = ArrayList<FE>()
        for (p in 0..1) for (l in 0..2) {
            val st = players[p].lines[l]
            for (i in st.indices) out.add(FE(p, l, i, st[i], i < st.size - 1))
        }
        return out
    }

    fun uncovered(pred: (FE) -> Boolean = { true }) = field().filter { !it.covered && pred(it) }.map { it.c.uid }
    fun all(pred: (FE) -> Boolean = { true }) = field().filter(pred).map { it.c.uid }
    fun hasUp(p: Int, id: String, l: Int? = null) = players[p].lines.withIndex().any { (li, st) -> (l == null || li == l) && st.any { it.up && it.id == id } }
    fun topOf(p: Int, l: Int) = players[p].lines[l].lastOrNull()
    fun protoAt(p: Int, l: Int) = players[p].protocols[l].name

    fun cardValue(p: Int, l: Int, c: C): Int {
        if (c.up) return c.def.value
        return if (players[p].lines[l].any { it.up && it.id == "darkness-2" }) 4 else 2
    }

    fun total(p: Int, l: Int): Int {
        var t = 0
        for (c in players[p].lines[l]) t += cardValue(p, l, c)
        for (c in players[1 - p].lines[l]) if (c.up && c.id == "metal-0") t -= 2
        return maxOf(0, t)
    }

    fun valueOf(uid: Int): Int = find(uid)?.let { cardValue(it.p, it.l, it.c) } ?: 0

    fun legalPlays(p: Int, faceDownOnly: Boolean = false, excludeLine: Int = -1): List<Play> {
        val o = 1 - p
        val plays = ArrayList<Play>()
        val psychicLock = hasUp(o, "psychic-1")
        val anyLine = hasUp(p, "spirit-1")
        for (c in players[p].hand) for (l in 0..2) {
            if (l == excludeLine) continue
            val ot = topOf(o, l)
            if (ot != null && ot.up && ot.id == "plague-0") continue
            val pr = c.def.protocol
            if (!psychicLock && !faceDownOnly && (anyLine || pr == protoAt(p, l) || pr == protoAt(o, l))) plays.add(Play(c.uid, l, true))
            if (!hasUp(o, "metal-2", l)) plays.add(Play(c.uid, l, false))
        }
        return plays
    }

    fun compilable(p: Int) = (0..2).filter { val t = total(p, it); t >= 10 && t > total(1 - p, it) }

    // Why player p can't play hand card uid in line l with that face, in the player's words; null = allowed.
    // Mirrors legalPlays() (a test checks that the two always agree).
    fun whyNot(p: Int, uid: Int, l: Int, up: Boolean, faceDownOnly: Boolean = false, excludeLine: Int = -1): String? {
        val o = 1 - p
        val c = players[p].hand.firstOrNull { it.uid == uid } ?: return "That card isn't in your hand"
        if (l == excludeLine) return "This effect plays the card in another line"
        val ot = topOf(o, l)
        if (ot != null && ot.up && ot.id == "plague-0") return "Plague 0 blocks every play in this line"
        if (up) {
            if (faceDownOnly) return "This effect plays the card face-down"
            if (hasUp(o, "psychic-1")) return "Psychic 1: you can only play cards face-down"
            val pr = c.def.protocol
            if (!hasUp(p, "spirit-1") && pr != protoAt(p, l) && pr != protoAt(o, l)) return "Face-up, $pr cards go only in a $pr line (yours or the opponent's)"
        } else if (hasUp(o, "metal-2", l)) return "Metal 2 blocks face-down plays in this line"
        return null
    }

    // ---------- previews: the certain result of a move, on a copy (no text resolves, nothing hidden is used) ----------
    fun afterPlay(p: Int, uid: Int, l: Int, up: Boolean): S {
        val t = copy()
        val c = t.players[p].hand.firstOrNull { it.uid == uid } ?: return t
        t.players[p].hand.remove(c); c.up = up
        t.players[p].lines[l].add(c)
        return t
    }

    fun afterShift(uid: Int, toLine: Int): S {
        val t = copy()
        val f = t.find(uid) ?: return t
        t.players[f.p].lines[f.l].removeAt(f.i)
        t.players[f.p].lines[toLine].add(f.c)
        return t
    }

    companion object {
        fun newGame(seed: Int, protocols: List<List<String>>, first: Int, names: List<String>, control: Boolean): S {
            val players = ArrayList<P>()
            val s = S(seed, 1, first, names, control, players)
            for (p in 0..1) {
                val deck = ArrayList<C>()
                for (pr in protocols[p]) for (c in Cards.list) if (c.protocol == pr) deck.add(C(s.uidN++, c.id, p))
                s.shuffle(deck)
                players.add(P(protocols[p].map { Proto(it) }.toMutableList(), deck, ArrayList(), ArrayList(), MutableList(3) { ArrayList() }))
            }
            for (p in 0..1) repeat(5) { s.players[p].hand.add(s.players[p].deck.removeAt(s.players[p].deck.size - 1)) }
            s.log("Game started. " + s.who(first) + " goes first.")
            return s
        }
    }
}

class Ctx(val e: Engine, val p: Int, val uid: Int, private var last: Int, val zone: String = "middle") {
    val o get() = 1 - p
    val s get() = e.s
    // "If a card is flipped, deleted, or returned, or its command covered, any unresolved effects on that
    // card are no longer active": checked between the sentences of a command.
    fun ok(): Boolean {
        val f = s.find(uid) ?: return false
        if (!f.c.up) return false
        return zone == "top" || !f.covered
    }
    fun line(): Int { s.find(uid)?.let { last = it.l }; return last }
}

class Fx(
    val middle: (suspend Engine.(Ctx) -> Unit)? = null,
    val start: (suspend Engine.(Ctx) -> Unit)? = null,
    val end: (suspend Engine.(Ctx) -> Unit)? = null,
)

class Engine(val s: S, val ask: suspend (Req) -> Any?) {
    private fun src() = s.src.lastOrNull()
    // the screen shows one thing at a time: called after each thing that happens (a card's text starting, one card
    // drawn, played, deleted..., see game/Pace.kt), and the game goes on when it returns. It never changes the game.
    var pace: (suspend (String) -> Unit)? = null
    suspend fun shown(kind: String) { if (!s.silent) pace?.invoke(kind) }

    suspend fun withSource(uid: Int, zone: String, block: suspend () -> Unit) {
        s.src.add(Src(uid, zone))
        s.emit("activate", uid = uid, zone = zone)
        try { shown("activate"); block() } finally { s.src.removeAt(s.src.size - 1) }
    }

    // ---------- requests ----------
    suspend fun pickCard(chooser: Int, prompt: String, uids: List<Int>, optional: Boolean = false, action: String = "other"): Int? {
        if (uids.isEmpty()) return null
        if (uids.size == 1 && !optional) return uids[0]
        return ask(Req.Card(chooser, prompt, uids, optional, action, src())) as Int?
    }

    suspend fun pickLine(chooser: Int, prompt: String, lines: List<Int>, optional: Boolean = false, preview: Preview? = null): Int? {
        if (lines.isEmpty()) return null
        if (lines.size == 1 && !optional) return lines[0]
        return ask(Req.Line(chooser, prompt, lines, optional, preview, src())) as Int?
    }

    suspend fun pickChoice(chooser: Int, prompt: String, options: List<Opt>, preview: Preview? = null, prefer: Int = 0): Any? =
        ask(Req.Choice(chooser, prompt, options, preview, prefer, src()))

    suspend fun yesNo(chooser: Int, prompt: String, prefer: Int = 0): Boolean =
        pickChoice(chooser, prompt, listOf(Opt("Yes", true), Opt("No", false)), null, prefer) == true

    @Suppress("UNCHECKED_CAST")
    suspend fun pickHand(chooser: Int, prompt: String, min0: Int, max0: Int): List<Int> {
        val hand = s.players[chooser].hand
        if (hand.isEmpty()) return emptyList()
        val min = minOf(min0, hand.size)
        val max = minOf(max0, hand.size)
        if (max <= 0) return emptyList()
        if (min == max && min == hand.size) return hand.map { it.uid }
        return (ask(Req.Hand(chooser, prompt, hand.map { it.uid }, min, max, src())) as List<Int>?) ?: emptyList()
    }

    // ---------- primitives ----------
    private class Taken(val c: C, val p: Int, val l: Int, val wasTop: Boolean)

    private fun take(uid: Int): Taken? {
        val f = s.find(uid) ?: return null
        s.players[f.p].lines[f.l].removeAt(f.i)
        return Taken(f.c, f.p, f.l, !f.covered)
    }

    private suspend fun afterUncover(p: Int, l: Int) {
        val t = s.topOf(p, l)
        if (t != null && t.up) resolveMiddle(t.uid)
    }

    suspend fun deleteCard(uid: Int) {
        val r = take(uid) ?: return
        val wasUp = r.c.up
        r.c.up = false
        s.players[r.c.owner].trash.add(r.c)
        s.emit("delete", uid = uid, p = r.p, l = r.l, card = r.c.id, up = wasUp)
        s.log("Deleted " + Cards.name(r.c.id) + ".")
        shown("delete")
        if (r.wasTop) afterUncover(r.p, r.l)
    }

    suspend fun returnCard(uid: Int) {
        val r = take(uid) ?: return
        val wasUp = r.c.up
        r.c.up = false
        s.players[r.c.owner].hand.add(r.c)
        s.emit("return", uid = r.c.uid, p = r.p, l = r.l, card = r.c.id, up = wasUp)
        s.log("Returned " + Cards.name(r.c.id) + " to " + s.who(r.c.owner) + "'s hand.")
        shown("return")
        if (r.wasTop) afterUncover(r.p, r.l)
    }

    suspend fun flipCard(uid: Int) {
        val f = s.find(uid) ?: return
        if (f.c.up && f.c.id == "metal-6") {
            s.log("Metal 6 would be flipped, so it is deleted.")
            deleteCard(uid); return
        }
        f.c.up = !f.c.up
        s.emit("flip", uid = uid)
        s.log("Flipped " + (if (f.c.up) Cards.name(f.c.id) + " face-up" else "a card face-down") + ".")
        shown("flip")
        if (f.c.up && !f.covered) resolveMiddle(uid)
    }

    private suspend fun onCovered(uid: Int) {
        val f0 = s.find(uid) ?: return
        if (!f0.c.up || f0.c.id !in listOf("metal-6", "fire-0", "life-3")) return
        withSource(uid, if (f0.c.id == "metal-6") "top" else "bottom") {
            val f = s.find(uid)
            if (f != null && f.c.up) {
                when (f.c.id) {
                    "metal-6" -> { s.log("Metal 6 is about to be covered and is deleted."); deleteCard(uid) }
                    "fire-0" -> {
                        s.log("Fire 0 is about to be covered.")
                        drawCards(f.p, 1)
                        pickCard(f.p, "Fire 0: flip 1 other card", s.uncovered { it.c.uid != uid }, action = "flip")?.let { flipCard(it) }
                    }
                    "life-3" -> {
                        s.log("Life 3 is about to be covered.")
                        val g = s.find(uid)
                        if (g != null) {
                            if (s.players[f.p].deck.isNotEmpty())
                                pickLine(f.p, "Life 3: play the top card of your deck face-down in another line", (0..2).filter { it != g.l && canPlayFD(f.p, it) })?.let { playTopFD(f.p, it) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun placeCard(p: Int, l: Int, c: C) {
        val t = s.topOf(p, l)
        if (s.limbo.none { it.uid == c.uid }) s.limbo.add(c)
        if (t != null) onCovered(t.uid)
        s.limbo.removeAll { it.uid == c.uid }
        s.players[p].lines[l].add(c)
    }

    fun refill(p: Int): Boolean {
        val pl = s.players[p]
        if (pl.deck.isEmpty() && pl.trash.isNotEmpty()) {
            pl.trash.forEach { it.up = false }
            pl.deck = s.shuffle(ArrayList(pl.trash))
            pl.trash = ArrayList()
            s.log(s.who(p) + " shuffled the trash into a new deck.")
        }
        return pl.deck.isNotEmpty()
    }

    suspend fun drawCards(p: Int, n: Int): Int {
        var k = 0
        repeat(n) {
            if (refill(p)) {
                val c = s.players[p].deck.removeAt(s.players[p].deck.size - 1)
                s.players[p].hand.add(c); k++
                s.emit("card", uid = c.uid, p = p, card = "", up = false)
                shown("card")
            }
        }
        if (k > 0) {
            s.emit("draw", p = p, n = k)
            s.log(s.who(p) + " drew " + k + (if (k == 1) " card." else " cards."))
            shown("drawn")
            afterDraw(p)
        }
        return k
    }

    private suspend fun afterDraw(p: Int) {
        if (s.inAfterDraw) return
        val sp = s.all { it.p == p && it.c.up && it.c.id == "spirit-3" }
        if (sp.isEmpty()) return
        s.inAfterDraw = true
        try {
            for (uid in sp) {
                val f = s.find(uid) ?: continue
                if (!f.c.up) continue
                val l = pickLine(p, "Spirit 3: shift it to another line?", (0..2).filter { it != f.l }, optional = true, preview = Preview("shift", uid = uid))
                if (l != null) withSource(uid, "top") { shiftCard(uid, l) }
            }
        } finally { s.inAfterDraw = false }
    }

    suspend fun discardCards(p: Int, min: Int, max: Int, prompt: String): Int {
        val uids = pickHand(p, prompt, min, max)
        if (uids.isEmpty()) return 0
        val pl = s.players[p]
        for (uid in uids) {
            val i = pl.hand.indexOfFirst { it.uid == uid }
            if (i < 0) continue
            val c = pl.hand.removeAt(i)
            s.players[c.owner].trash.add(c)
            s.log(s.who(p) + " discarded " + Cards.name(c.id) + ".")
        }
        s.emit("discard", p = p, n = uids.size)
        shown("discard")
        val o = 1 - p
        for (uid in s.all { it.p == o && it.c.up && it.c.id == "plague-1" }) {
            if (s.find(uid) != null) withSource(uid, "top") { drawCards(o, 1) }
        }
        return uids.size
    }

    suspend fun shiftCard(uid: Int, toLine: Int) {
        val r = take(uid) ?: return
        s.log("Shifted " + (if (r.c.up) Cards.name(r.c.id) else "a face-down card") + " to line " + (toLine + 1) + ".")
        placeCard(r.p, toLine, r.c)
        s.emit("shift", uid = uid, l = toLine)
        shown("shift")
        if (r.wasTop) afterUncover(r.p, r.l)
    }

    suspend fun shiftTo(chooser: Int, uid: Int, prompt: String = "Shift to which line?") {
        val f = s.find(uid) ?: return
        val l = pickLine(chooser, prompt, (0..2).filter { it != f.l }, preview = Preview("shift", uid = uid))
        if (l != null) shiftCard(uid, l)
    }

    // Playing the top card of the deck does nothing if the deck is empty (only draws reshuffle the trash).
    // Metal 2 (top) and Plague 0 (bottom, uncovered) of the opponent forbid face-down plays in their line, also from the deck
    fun canPlayFD(p: Int, l: Int): Boolean {
        val o = 1 - p
        val ot = s.topOf(o, l)
        if (ot != null && ot.up && ot.id == "plague-0") return false
        return !s.hasUp(o, "metal-2", l)
    }

    suspend fun playTopFD(p: Int, l: Int) {
        if (s.players[p].deck.isEmpty()) return
        if (!canPlayFD(p, l)) { s.log(s.who(p) + " cannot play a card face-down in line " + (l + 1) + "."); return }
        val c = s.players[p].deck.removeAt(s.players[p].deck.size - 1)
        c.up = false
        s.log(s.who(p) + " played the top card of the deck face-down in line " + (l + 1) + ".")
        placeCard(p, l, c)
        s.emit("play", uid = c.uid, p = p)
        shown("deck")
    }

    suspend fun playCard(p: Int, uid: Int, l: Int, up: Boolean) {
        val pl = s.players[p]
        val i = pl.hand.indexOfFirst { it.uid == uid }
        if (i < 0) return
        val c = pl.hand.removeAt(i)
        c.up = up
        s.log(s.who(p) + " played " + (if (up) Cards.name(c.id) else "a card face-down") + " in line " + (l + 1) + ".")
        placeCard(p, l, c)
        s.emit("play", uid = c.uid, p = p)
        val f = s.find(uid)
        // a card with a text to resolve is shown together with it
        if (up && f != null && !f.covered && FX[c.id]?.middle != null) resolveMiddle(uid) else shown("play")
    }

    suspend fun removeWhere(l: Int, where: String, dest: String) {
        val tops = (0..1).map { s.topOf(it, l)?.uid }
        val victims = s.field().filter { it.l == l }.filter {
            val v = s.cardValue(it.p, it.l, it.c)
            where == "all" || (where == "v12" && (v == 1 || v == 2)) || (where == "v2" && v == 2)
        }.map { it.c.uid }
        for (uid in victims) {
            val r = take(uid)!!
            r.c.up = false
            if (dest == "hand") s.players[r.c.owner].hand.add(r.c) else s.players[r.c.owner].trash.add(r.c)
        }
        if (victims.isNotEmpty()) {
            s.emit(if (dest == "hand") "return" else "delete", l = l, n = victims.size)
            s.log((if (dest == "hand") "Returned " else "Deleted ") + victims.size + " card(s) in line " + (l + 1) + ".")
            shown(if (dest == "hand") "return" else "delete")
        }
        for (q in 0..1) {
            val t = s.topOf(q, l)
            if (t != null && t.uid != tops[q] && t.up) resolveMiddle(t.uid)
        }
    }

    suspend fun refresh(p: Int) {
        val n = 5 - s.players[p].hand.size
        s.log(s.who(p) + " refreshed.")
        if (n > 0) drawCards(p, n)
    }

    fun applyArrangement(target: Int, order: List<String>) {
        val pr = s.players[target].protocols
        s.players[target].protocols = order.map { n -> pr.first { it.name == n } }.toMutableList()
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun rearrange(chooser: Int, target: Int, swapOnly: Boolean) {
        val cur = s.players[target].protocols.map { it.name }
        var opts = perms(cur).filter { it != cur } // the end state must be different from the start
        if (swapOnly) opts = opts.filter { o -> o.indices.count { o[it] != cur[it] } == 2 }
        val order = pickChoice(
            chooser,
            (if (swapOnly) "Swap 2 protocols of " else "Rearrange the protocols of ") + (if (target == chooser) "yours" else s.who(target)),
            opts.map { Opt(it.joinToString(" · "), it) }, Preview("arrange", target = target),
        ) as List<String>?
        if (order != null) {
            applyArrangement(target, order)
            s.log(s.who(target) + "'s protocols are now " + order.joinToString(", ") + ".")
            shown("arrange")
        }
    }

    suspend fun useControl(p: Int) {
        s.control = null
        val t = pickChoice(p, "Control: rearrange protocols?", listOf(
            Opt("Rearrange my protocols", p), Opt("Rearrange opponent's protocols", 1 - p), Opt("Don't rearrange", -1),
        ), Preview("control"), 2) as Int?
        if (t != null && t >= 0) rearrange(p, t, false)
    }

    suspend fun resolveMiddle(uid: Int) {
        val f = s.find(uid) ?: return
        if (!f.c.up) return
        val fx = FX[f.c.id]?.middle ?: return
        s.depth++
        try {
            if (s.depth > 25) { s.log("Effect chain too long: " + Cards.name(f.c.id) + " is skipped."); return }
            s.log(Cards.name(f.c.id) + " activates.")
            withSource(uid, "middle") { fx(this, Ctx(this, f.p, uid, f.l, "middle")) }
        } finally { s.depth-- }
    }

    // ---------- phases ----------
    private fun activeFor(uid: Int, phase: String): FE? {
        val f = s.find(uid) ?: return null
        if (!f.c.up) return null
        if (phase == "start" && f.c.id in START_TOP) return f
        if (phase == "start" && f.c.id in START_BOTTOM && !f.covered) return f
        if (phase == "end" && f.c.id in END_BOTTOM && !f.covered) return f
        if (phase == "end" && f.c.id in END_TOP) return f
        return null
    }

    private suspend fun phaseEffects(p: Int, phase: String) {
        val list = s.all { it.p == p }.filter { activeFor(it, phase) != null }.toMutableList()
        while (list.isNotEmpty()) {
            list.retainAll { activeFor(it, phase) != null } // a command that left play doesn't happen
            if (list.isEmpty()) break
            val uid = if (list.size == 1) list[0] else (pickChoice(p, (if (phase == "start") "Start" else "End") + " effects: which first?",
                list.map { Opt(Cards.name(s.find(it)!!.c.id), it) }) as Int? ?: list[0])
            list.remove(uid)
            val f = activeFor(uid, phase) ?: continue
            s.log(Cards.name(f.c.id) + ": " + phase + " effect.")
            val fx = FX[f.c.id]!!
            val block = (if (phase == "start") fx.start else fx.end)!!
            val zone = if (f.c.id in START_TOP || f.c.id in END_TOP) "top" else "bottom"
            withSource(uid, zone) { block(this, Ctx(this, f.p, uid, f.l, zone)) }
            if (s.winner != null) return
        }
    }

    private suspend fun compileLine(p: Int, l: Int) {
        val o = 1 - p
        if (s.control == p) useControl(p)
        val proto = s.players[p].protocols[l]
        s.log(s.who(p) + " compiles " + proto.name + "!")
        s.emit("compile", p = p, l = l)
        for (q in 0..1) {
            for (c in ArrayList(s.players[q].lines[l])) {
                val f = s.find(c.uid)
                if (c.up && c.id == "speed-2" && f != null && f.l == l) {
                    val d = pickLine(q, "Speed 2 escapes the compile: shift it to which line?", (0..2).filter { it != l }, preview = Preview("shift", uid = c.uid))!!
                    val r = take(c.uid)!!
                    s.log("Speed 2 shifts away instead of being deleted.")
                    s.emit("activate", uid = c.uid, zone = "top")
                    placeCard(q, d, r.c)
                }
            }
        }
        for (q in 0..1) {
            for (c in s.players[q].lines[l]) { c.up = false; s.players[c.owner].trash.add(c) }
            s.players[q].lines[l].clear()
        }
        val again = proto.compiled
        proto.compiled = true
        shown("compile")
        if (again && s.players[o].deck.isNotEmpty()) {
            // the card changes ownership and keeps it (also in the trash or when shuffled into a deck)
            val taken = s.players[o].deck.removeAt(s.players[o].deck.size - 1)
            s.players[p].hand.add(C(taken.uid, taken.id, p))
            s.log("Recompile: " + s.who(p) + " draws the top card of " + s.who(o) + "'s deck.")
            s.emit("card", uid = taken.uid, p = p, card = "", up = false)
            shown("card")
        }
        if (s.players[p].protocols.all { it.compiled }) {
            s.winner = p
            s.log(s.who(p) + " compiled all protocols and wins!")
        }
    }

    // called as each turn begins, before anything happens in it (used by the turn replay)
    var onTurn: (() -> Unit)? = null

    suspend fun turn() {
        onTurn?.invoke()
        val p = s.current
        val o = 1 - p
        s.log("— Turn " + s.turn + ": " + s.who(p) + " —")
        s.emit("turn", p = p)
        shown("turn")
        phaseEffects(p, "start")
        if (s.winner != null) return
        var won = 0
        for (l in 0..2) if (s.total(p, l) > s.total(o, l)) won++
        if (won >= 2 && s.control != p && s.controlRule) {
            s.control = p
            s.emit("control", p = p)
            s.log(s.who(p) + " takes control.")
            shown("control")
        }
        var compiled = false
        if (s.noCompileTurn[p] == s.turn) {
            if (s.compilable(p).isNotEmpty()) s.log(s.who(p) + " cannot compile this turn.")
        } else {
            val cl = s.compilable(p)
            if (cl.isNotEmpty()) {
                val l = pickLine(p, "Choose a line to compile", cl, preview = Preview("compile"))!!
                compileLine(p, l)
                compiled = true
                if (s.winner != null) return
            }
        }
        if (!compiled) {
            val plays = s.legalPlays(p)
            val canRefresh = s.players[p].hand.size < 5 && (s.players[p].deck.isNotEmpty() || s.players[p].trash.isNotEmpty())
            if (plays.isNotEmpty() || canRefresh) {
                when (val a = ask(Req.PlayReq(p, "Play a card or refresh", plays, canRefresh, true, null))) {
                    is Refresh -> { if (s.control == p) useControl(p); refresh(p) }
                    is Play -> playCard(p, a.uid, a.line, a.up)
                }
            } else s.log(s.who(p) + " has no possible action.")
        }
        if (s.winner != null) return
        endTurn(p)
    }

    // The rest of p's turn after its action: clear cache, end phase, then the opponent's turn comes.
    // (Also used by the AI to look ahead past its own play.)
    suspend fun endTurn(p: Int) {
        val o = 1 - p
        val hand = s.players[p].hand
        if (hand.size > 5) {
            if (s.uncovered { it.p == p && it.c.up && it.c.id == "spirit-0" }.isNotEmpty()) s.log("Spirit 0: cache check skipped.")
            else {
                val n = discardCards(p, hand.size - 5, hand.size - 5, "Clear cache: discard down to 5 cards")
                if (n > 0) for (u in s.all { it.p == p && it.c.up && it.c.id == "speed-1" }) if (s.find(u) != null) withSource(u, "top") { drawCards(p, 1) }
            }
        }
        phaseEffects(p, "end")
        s.current = o
        s.turn++
    }

    suspend fun game() {
        while (s.winner == null) {
            turn()
            if (s.turn > 400) { s.winner = -1; s.log("Game stopped: too many turns.") }
        }
    }

    companion object {
        val START_TOP = setOf("death-1")
        val START_BOTTOM = setOf("psychic-1", "spirit-1")
        val END_BOTTOM = setOf("fire-3", "light-1", "plague-4", "psychic-4", "speed-3")
        val END_TOP = setOf("life-0")

        fun <T> perms(a: List<T>): List<List<T>> {
            if (a.size <= 1) return listOf(a)
            val out = ArrayList<List<T>>()
            a.forEachIndexed { i, x -> perms(a.subList(0, i) + a.subList(i + 1, a.size)).forEach { out.add(listOf(x) + it) } }
            return out
        }

        fun others(l: Int) = (0..2).filter { it != l }

        private val discard1 = Fx(middle = { c -> discardCards(c.p, 1, 1, "Discard 1 card") })

        val FX: Map<String, Fx> = mapOf(
            "darkness-0" to Fx(middle = { c ->
                drawCards(c.p, 3)
                if (c.ok()) pickCard(c.p, "Shift 1 of your opponent's covered cards", s.all { it.p == c.o && it.covered }, action = "shift")?.let { shiftTo(c.p, it) }
            }),
            "darkness-1" to Fx(middle = { c ->
                val u = pickCard(c.p, "Flip 1 of your opponent's cards", s.uncovered { it.p == c.o }, action = "flip")
                if (u != null) {
                    flipCard(u)
                    if (c.ok() && s.find(u) != null && yesNo(c.p, "Shift that card?")) shiftTo(c.p, u)
                }
            }),
            "darkness-2" to Fx(middle = { c ->
                val l = c.line()
                pickCard(c.p, "You may flip 1 covered card in this line", s.all { it.l == l && it.covered }, optional = true, action = "flip")?.let { flipCard(it) }
            }),
            "darkness-3" to Fx(middle = { c ->
                val plays = s.legalPlays(c.p, faceDownOnly = true, excludeLine = c.line())
                if (plays.isNotEmpty()) {
                    val a = ask(Req.PlayReq(c.p, "Play 1 card face-down in another line", plays, false, false, s.src.lastOrNull()))
                    if (a is Play) playCard(c.p, a.uid, a.line, false)
                }
            }),
            "darkness-4" to Fx(middle = { c ->
                pickCard(c.p, "Shift 1 face-down card", s.uncovered { !it.c.up }, action = "shift")?.let { shiftTo(c.p, it) }
            }),
            "darkness-5" to discard1,
            "death-0" to Fx(middle = { c ->
                val todo = others(c.line()).toMutableList()
                while (todo.isNotEmpty() && c.ok()) {
                    val l = pickLine(c.p, "Death 0: which line first?", todo)!!
                    todo.remove(l)
                    pickCard(c.p, "Delete 1 card in line " + (l + 1), s.uncovered { it.l == l && it.c.uid != c.uid }, action = "delete")?.let { deleteCard(it) }
                }
            }),
            // Errata 10/2024: "Start: You may draw 1 card. If you do, delete 1 other card. Then, delete this card."
            "death-1" to Fx(start = { c ->
                if (yesNo(c.p, "Death 1: draw 1 card and delete 1 other card? (Death 1 is deleted either way)", 1)) {
                    if (drawCards(c.p, 1) > 0 && c.ok()) pickCard(c.p, "Delete 1 other card", s.uncovered { it.c.uid != c.uid }, action = "delete")?.let { deleteCard(it) }
                }
                if (c.ok()) deleteCard(c.uid)
            }),
            "death-2" to Fx(middle = { c ->
                pickLine(c.p, "Delete all cards with value 1 or 2 in a line", listOf(0, 1, 2), preview = Preview("remove", where = "v12", dest = "trash"))?.let { removeWhere(it, "v12", "trash") }
            }),
            "death-3" to Fx(middle = { c -> pickCard(c.p, "Delete 1 face-down card", s.uncovered { !it.c.up }, action = "delete")?.let { deleteCard(it) } }),
            "death-4" to Fx(middle = { c ->
                pickCard(c.p, "Delete a card with value 0 or 1", s.uncovered { s.cardValue(it.p, it.l, it.c) <= 1 }, action = "delete")?.let { deleteCard(it) }
            }),
            "death-5" to discard1,
            "fire-0" to Fx(middle = { c ->
                pickCard(c.p, "Flip 1 other card", s.uncovered { it.c.uid != c.uid }, action = "flip")?.let { flipCard(it) }
                if (c.ok()) drawCards(c.p, 2)
            }),
            "fire-1" to Fx(middle = { c ->
                if (discardCards(c.p, 1, 1, "Discard 1 card, then delete 1 card") > 0 && c.ok())
                    pickCard(c.p, "Delete 1 card", s.uncovered(), action = "delete")?.let { deleteCard(it) }
            }),
            "fire-2" to Fx(middle = { c ->
                if (discardCards(c.p, 1, 1, "Discard 1 card, then return 1 card") > 0 && c.ok())
                    pickCard(c.p, "Return 1 card to its owner's hand", s.uncovered(), action = "return")?.let { returnCard(it) }
            }),
            "fire-3" to Fx(end = { c ->
                if (discardCards(c.p, 0, 1, "Fire 3: you may discard 1 card to flip 1 card") > 0 && c.ok())
                    pickCard(c.p, "Flip 1 card", s.uncovered(), action = "flip")?.let { flipCard(it) }
            }),
            "fire-4" to Fx(middle = { c ->
                val n = discardCards(c.p, 1, 99, "Discard 1 or more cards, then draw that many plus 1")
                if (c.ok()) drawCards(c.p, n + 1)
            }),
            "fire-5" to discard1,
            "gravity-0" to Fx(middle = { c ->
                val l = c.line()
                val n = if (canPlayFD(c.p, l)) (s.players[0].lines[l].size + s.players[1].lines[l].size) / 2 else 0
                var k = 0
                while (k < n) {
                    if (s.players[c.p].deck.isEmpty()) break
                    val f = s.find(c.uid) ?: break
                    val card = s.players[c.p].deck.removeAt(s.players[c.p].deck.size - 1)
                    card.up = false
                    s.players[c.p].lines[f.l].add(f.i, card)
                    k++
                    s.emit("play", uid = card.uid, p = c.p)
                    shown("deck")
                }
                if (k > 0) s.log("Gravity 0 placed $k card(s) face-down under itself.")
            }),
            "gravity-1" to Fx(middle = { c ->
                drawCards(c.p, 2)
                val u = if (c.ok()) pickCard(c.p, "Shift 1 card to or from this line", s.uncovered(), action = "shift") else null
                if (u != null) {
                    val f = s.find(u)!!
                    if (f.l == c.line()) shiftTo(c.p, u) else shiftCard(u, c.line())
                }
            }),
            "gravity-2" to Fx(middle = { c ->
                val u = pickCard(c.p, "Flip 1 card, then shift it to this line", s.uncovered(), action = "flip")
                if (u != null) {
                    flipCard(u)
                    val f = s.find(u)
                    if (c.ok() && f != null && f.l != c.line()) shiftCard(u, c.line())
                }
            }),
            "gravity-4" to Fx(middle = { c ->
                val l = c.line()
                pickCard(c.p, "Shift 1 face-down card to this line", s.uncovered { !it.c.up && it.l != l }, action = "shift")?.let { shiftCard(it, l) }
            }),
            "gravity-5" to discard1,
            "gravity-6" to Fx(middle = { c -> playTopFD(c.o, c.line()) }),
            // Errata 10/2024: no bottom command; top "End: If this card is covered, delete this card."
            "life-0" to Fx(
                middle = { c ->
                    val todo = (0..2).filter { s.players[c.p].lines[it].isNotEmpty() }.toMutableList()
                    while (todo.isNotEmpty()) {
                        if (!c.ok()) break // stops once Life 0 is covered, flipped or gone
                        val l = pickLine(c.p, "Life 0: play in which line first?", todo)!!
                        todo.remove(l)
                        playTopFD(c.p, l)
                    }
                },
                end = { c -> if (s.find(c.uid)?.covered == true) deleteCard(c.uid) },
            ),
            "life-1" to Fx(middle = { c ->
                for (k in 0..1) { if (k == 1 && !c.ok()) break; pickCard(c.p, "Flip 1 card (" + (k + 1) + "/2)", s.uncovered(), action = "flip")?.let { flipCard(it) } }
            }),
            "life-2" to Fx(middle = { c ->
                drawCards(c.p, 1)
                if (c.ok()) pickCard(c.p, "You may flip 1 face-down card", s.uncovered { !it.c.up }, optional = true, action = "flip")?.let { flipCard(it) }
            }),
            "life-3" to Fx(),
            "life-4" to Fx(middle = { c -> val f = s.find(c.uid); if (f != null && f.i > 0) drawCards(c.p, 1) }),
            "life-5" to discard1,
            "light-0" to Fx(middle = { c ->
                val u = pickCard(c.p, "Flip 1 card, then draw cards equal to its value", s.uncovered(), action = "flip")
                if (u != null) {
                    flipCard(u)
                    if (!c.ok()) return@Fx
                    val n = s.find(u)?.let { s.cardValue(it.p, it.l, it.c) }
                        ?: if (s.players.any { pl -> pl.trash.any { it.uid == u } }) s.players.flatMap { it.trash }.first { it.uid == u }.def.value else 2
                    if (n > 0) drawCards(c.p, n)
                }
            }),
            "light-1" to Fx(end = { c -> drawCards(c.p, 1) }),
            "light-2" to Fx(middle = { c ->
                drawCards(c.p, 2)
                val u = if (!c.ok()) null else pickCard(c.p, "Reveal 1 face-down card", s.uncovered { !it.c.up }, action = "reveal")
                if (u != null) {
                    val f = s.find(u)!!
                    s.log("Revealed: " + Cards.name(f.c.id) + ".")
                    when (pickChoice(c.p, "Revealed " + Cards.name(f.c.id) + ". Shift or flip it?", listOf(Opt("Flip it", "flip"), Opt("Shift it", "shift"), Opt("Leave it", "none")), Preview("light2", uid = u))) {
                        "flip" -> flipCard(u)
                        "shift" -> shiftTo(c.p, u)
                    }
                }
            }),
            "light-3" to Fx(middle = { c ->
                val l = c.line()
                if (s.all { it.l == l && !it.c.up }.isNotEmpty()) {
                    val d = pickLine(c.p, "Shift all face-down cards in this line to which line?", others(l), preview = Preview("shiftFD", from = l))
                    if (d != null) {
                        val tops = (0..1).map { s.topOf(it, l)?.uid }
                        for (q in 0..1) {
                            val moving = s.players[q].lines[l].filter { !it.up }
                            s.players[q].lines[l].removeAll { !it.up }
                            s.limbo.addAll(moving)
                            for (card in moving) placeCard(q, d, card)
                        }
                        s.log("Shifted face-down cards from line " + (l + 1) + " to line " + (d + 1) + ".")
                        shown("shift")
                        for (q in 0..1) {
                            val t = s.topOf(q, l)
                            if (t != null && t.uid != tops[q] && t.up) resolveMiddle(t.uid)
                        }
                    }
                }
            }),
            "light-4" to Fx(middle = { c ->
                s.log(s.who(c.o) + " revealed their hand.")
                ask(Req.Reveal(c.p, s.who(c.o) + "'s hand", s.players[c.o].hand.map { it.id }))
            }),
            "light-5" to discard1,
            "metal-0" to Fx(middle = { c -> pickCard(c.p, "Flip 1 card", s.uncovered(), action = "flip")?.let { flipCard(it) } }),
            "metal-1" to Fx(middle = { c ->
                drawCards(c.p, 2)
                if (c.ok()) {
                    // "your opponent cannot compile on their next turn": if it is their turn now, that is the one after
                    s.noCompileTurn[c.o] = if (s.current == c.o) s.turn + 2 else s.turn + 1
                    s.noCompileBy[c.o] = "metal-1"
                    s.log(s.who(c.o) + " cannot compile on their next turn.")
                }
            }),
            "metal-2" to Fx(),
            "metal-3" to Fx(middle = { c ->
                drawCards(c.p, 1)
                if (!c.ok()) return@Fx
                val lines = others(c.line()).filter { s.players[0].lines[it].size + s.players[1].lines[it].size >= 8 }
                pickLine(c.p, "Delete all cards in a line with 8 or more cards", lines, preview = Preview("remove", where = "all", dest = "trash"))?.let { removeWhere(it, "all", "trash") }
            }),
            "metal-5" to discard1,
            "metal-6" to Fx(),
            "plague-0" to Fx(middle = { c -> discardCards(c.o, 1, 1, "Discard 1 card") }),
            "plague-1" to Fx(middle = { c -> discardCards(c.o, 1, 1, "Discard 1 card") }),
            "plague-2" to Fx(middle = { c ->
                val n = discardCards(c.p, 1, 99, "Discard 1 or more cards; opponent discards that many plus 1")
                if (c.ok()) discardCards(c.o, n + 1, n + 1, "Discard " + (n + 1) + (if (n + 1 == 1) " card" else " cards"))
            }),
            "plague-3" to Fx(middle = { c ->
                val noted = s.uncovered { it.c.up && it.c.uid != c.uid }.toMutableList()
                while (true) {
                    noted.retainAll { u -> s.find(u)?.let { it.c.up && !it.covered } == true }
                    if (noted.isEmpty() || !c.ok()) break
                    val u = pickCard(c.p, "Plague 3: flip which card next?", noted, action = "flip") ?: break
                    noted.remove(u)
                    flipCard(u)
                }
            }),
            "plague-4" to Fx(end = { c ->
                pickCard(c.o, "Plague 4: delete 1 of your face-down cards", s.uncovered { it.p == c.o && !it.c.up }, action = "delete")?.let { deleteCard(it) }
                if (c.ok() && yesNo(c.p, "Flip Plague 4?", 1)) flipCard(c.uid)
            }),
            "plague-5" to discard1,
            "psychic-0" to Fx(middle = { c ->
                drawCards(c.p, 2)
                if (!c.ok()) return@Fx
                discardCards(c.o, 2, 2, "Discard 2 cards")
                if (!c.ok()) return@Fx
                s.log(s.who(c.o) + " revealed their hand.")
                ask(Req.Reveal(c.p, s.who(c.o) + "'s hand", s.players[c.o].hand.map { it.id }))
            }),
            "psychic-1" to Fx(start = { c -> flipCard(c.uid) }),
            "psychic-2" to Fx(middle = { c -> discardCards(c.o, 2, 2, "Discard 2 cards"); if (c.ok()) rearrange(c.p, c.o, false) }),
            "psychic-3" to Fx(middle = { c ->
                discardCards(c.o, 1, 1, "Discard 1 card")
                if (c.ok()) pickCard(c.p, "Shift 1 of your opponent's cards", s.uncovered { it.p == c.o }, action = "shift")?.let { shiftTo(c.p, it) }
            }),
            "psychic-4" to Fx(end = { c ->
                val u = pickCard(c.p, "Psychic 4: you may return 1 of your opponent's cards", s.uncovered { it.p == c.o }, optional = true, action = "return")
                if (u != null) { returnCard(u); if (c.ok()) flipCard(c.uid) }
            }),
            "psychic-5" to discard1,
            "speed-0" to Fx(middle = { c ->
                val plays = s.legalPlays(c.p)
                if (plays.isNotEmpty()) {
                    val a = ask(Req.PlayReq(c.p, "Play 1 card", plays, false, false, s.src.lastOrNull()))
                    if (a is Play) playCard(c.p, a.uid, a.line, a.up)
                }
            }),
            "speed-1" to Fx(middle = { c -> drawCards(c.p, 2) }),
            "speed-2" to Fx(),
            "speed-3" to Fx(
                middle = { c -> pickCard(c.p, "Shift 1 of your other cards", s.uncovered { it.p == c.p && it.c.uid != c.uid }, action = "shift")?.let { shiftTo(c.p, it) } },
                end = { c ->
                    val u = pickCard(c.p, "Speed 3: you may shift 1 of your cards", s.uncovered { it.p == c.p }, optional = true, action = "shift")
                    if (u != null) { shiftTo(c.p, u); if (c.ok()) flipCard(c.uid) }
                },
            ),
            "speed-4" to Fx(middle = { c ->
                pickCard(c.p, "Shift 1 of your opponent's face-down cards", s.uncovered { it.p == c.o && !it.c.up }, action = "shift")?.let { shiftTo(c.p, it) }
            }),
            "speed-5" to discard1,
            "spirit-0" to Fx(middle = { c ->
                if (s.players[c.p].hand.size < 5) { if (s.control == c.p) useControl(c.p); refresh(c.p) }
                if (c.ok()) drawCards(c.p, 1)
            }),
            "spirit-1" to Fx(
                middle = { c -> drawCards(c.p, 2) },
                start = { c ->
                    var a: Any? = "flip"
                    if (s.players[c.p].hand.isNotEmpty())
                        a = pickChoice(c.p, "Spirit 1: discard 1 card or flip Spirit 1?", listOf(Opt("Discard 1 card", "discard"), Opt("Flip Spirit 1", "flip")))
                    if (a == "discard") discardCards(c.p, 1, 1, "Discard 1 card") else flipCard(c.uid)
                },
            ),
            "spirit-2" to Fx(middle = { c -> pickCard(c.p, "You may flip 1 card", s.uncovered(), optional = true, action = "flip")?.let { flipCard(it) } }),
            "spirit-3" to Fx(),
            "spirit-4" to Fx(middle = { c -> rearrange(c.p, c.p, true) }),
            "spirit-5" to discard1,
            "water-0" to Fx(middle = { c ->
                pickCard(c.p, "Flip 1 other card", s.uncovered { it.c.uid != c.uid }, action = "flip")?.let { flipCard(it) }
                if (c.ok()) flipCard(c.uid)
            }),
            "water-1" to Fx(middle = { c ->
                val todo = others(c.line()).toMutableList()
                while (todo.isNotEmpty()) {
                    if (!c.ok()) break
                    val l = pickLine(c.p, "Water 1: play in which line first?", todo)!!
                    todo.remove(l)
                    playTopFD(c.p, l)
                }
            }),
            "water-2" to Fx(middle = { c -> drawCards(c.p, 2); if (c.ok()) rearrange(c.p, c.p, false) }),
            "water-3" to Fx(middle = { c ->
                pickLine(c.p, "Return all cards with value 2 in a line", listOf(0, 1, 2), preview = Preview("remove", where = "v2", dest = "hand"))?.let { removeWhere(it, "v2", "hand") }
            }),
            "water-4" to Fx(middle = { c -> pickCard(c.p, "Return 1 of your cards to your hand", s.uncovered { it.p == c.p }, action = "return")?.let { returnCard(it) } }),
            "water-5" to discard1,
        )
    }
}
