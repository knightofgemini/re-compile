package io.github.knightofgemini.recompile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.engine.Cards
import io.github.knightofgemini.recompile.engine.Ev
import io.github.knightofgemini.recompile.engine.S
import io.github.knightofgemini.recompile.game.Pace

// One thing worth a popup: a card played by the opponent (or by an effect), a card's text starting, a compile.
class Beat(
    val key: Int, val kind: String, val uid: Int, val card: String, val up: Boolean, val p: Int, val l: Int,
    val zone: String, val step: Int, val byCard: String, var played: Boolean = false,
)

// One step of the chain on screen: the card whose text is resolving, numbered in order.
class ChainStep(val n: Int, val uid: Int, val card: String, val zone: String, val p: Int, val byCard: String)

// One entry of the opponent's turn summary: a move, or a card's text with what it actually did.
class RecapItem(val title: String, val card: String, val up: Boolean, val p: Int, val zone: String = "") {
    val details = ArrayList<String>()
}

// Follows the game's events and keeps what the screen needs to tell the story of a turn:
// the popup queue, the current chain (with step numbers on cards and arrows to targets)
// and the summary of the opponent's turn. Hidden cards stay hidden: a face-down card is never named.
class Story {
    private var lastEv = -1
    private var key = 0
    var me = 0
    var oppName = "AI"
    private var turnOwner = -1
    private var mainPlay = -1

    val queue = mutableStateListOf<Beat>()
    var shown by mutableStateOf<Beat?>(null)
    val chain = mutableStateListOf<ChainStep>()
    val marks = mutableStateMapOf<Int, Pair<Int, Int>>() // board uid -> (step number, owner of the step)
    var arrows by mutableStateOf<List<Pair<Int, Int>>>(emptyList()) // (source uid, target uid) of the latest step
    var arrowToken by mutableStateOf(0)
    val recap = mutableStateListOf<RecapItem>()
    var showRecap by mutableStateOf(false)
    private val building = ArrayList<RecapItem>()
    private val bySource = HashMap<Int, RecapItem>() // card whose text is resolving -> its entry
    private val buildingBeats = ArrayList<Beat>()
    private var recapBeats: List<Beat> = emptyList()

    fun reset() {
        lastEv = -1; queue.clear(); shown = null; chain.clear(); marks.clear(); arrows = emptyList()
        recap.clear(); showRecap = false; building.clear(); buildingBeats.clear(); recapBeats = emptyList()
        turnOwner = -1; mainPlay = -1
    }

    fun catchUp(s: S) { lastEv = maxOf(lastEv, s.events.lastOrNull()?.id ?: 0) }
    fun catchUpTo(id: Int) { lastEv = maxOf(lastEv, id) }

    fun feed(s: S) {
        val last = s.events.lastOrNull()?.id ?: 0
        if (lastEv < 0) { lastEv = if (s.turn <= 1) 0 else last } // a game opened again: don't replay the past
        val evs = s.events.filter { it.id > lastEv }
        lastEv = maxOf(lastEv, last)
        for (e in evs) handle(whole(e, s) ?: continue, s)
    }

    // Speed 2 escaping a compile is announced while it is between two lines, so its event doesn't say which card it is:
    // it is looked up where it landed (null = it is nowhere on the table, nothing to tell).
    private fun whole(e: Ev, s: S): Ev? {
        if (e.t != "activate" || e.card.isNotEmpty()) return e
        val f = s.find(e.uid) ?: return null
        return Ev(e.id, e.t, e.uid, f.p, f.l, e.zone, f.c.id, f.c.up, e.nest, e.n, e.by)
    }

    fun who(p: Int) = if (p == me) "You" else oppName
    private fun whose(p: Int) = if (p == me) "Your" else "$oppName's"
    private fun name(card: String, up: Boolean) = if (up && card.isNotEmpty()) Cards.name(card).uppercase() else "a face-down card"

    private fun newChain() { chain.clear(); arrows = emptyList() }

    private fun push(b: Beat) {
        if (Store.popupStyle == "off") return
        // a face-up play followed by its own text: one popup, not two
        val prev = queue.lastOrNull()
        if (b.kind == "activate" && prev != null && prev.kind == "play" && prev.uid == b.uid) {
            queue[queue.size - 1] = Beat(b.key, b.kind, b.uid, b.card, b.up, b.p, b.l, b.zone, b.step, b.byCard, played = true)
            return
        }
        queue.add(b)
        while (queue.size > 8) queue.removeAt(0)
    }

    // Adds an entry, or a line under the entry of the card whose text did it.
    private fun note(e: Ev, line: String, title: String = "", card: String = "", up: Boolean = false) {
        if (turnOwner == me || turnOwner < 0) return
        val parent = if (e.by >= 0) bySource[e.by] else null
        if (parent != null) { parent.details.add(line); return }
        val it = RecapItem(title.ifEmpty { line }, card, up, e.p)
        if (title.isNotEmpty()) it.details.add(line)
        building.add(it)
    }

    // "your WATER 4", "a face-down card of yours", "AI's FIRE 1", "their face-down card"
    private fun cardOf(p: Int, card: String, up: Boolean) =
        if (up && card.isNotEmpty()) (if (p == me) "your " else "$oppName's ") + Cards.name(card).uppercase()
        else if (p == me) "a face-down card of yours" else "a face-down card of $oppName"
    private fun lineOf(p: Int, l: Int) = (if (p == me) "your line " else "line ") + (l + 1)
    private fun cards(n: Int) = "$n card" + (if (n == 1) "" else "s")

    private fun handle(e: Ev, s: S) {
        when (e.t) {
            "turn" -> {
                turnOwner = e.p
                newChain(); marks.clear(); mainPlay = -1
                if (e.p == me) {
                    if (building.isNotEmpty()) {
                        recap.clear(); recap.addAll(building.takeLast(12))
                        recapBeats = buildingBeats.toList()
                        showRecap = Store.turnRecap
                    }
                } else showRecap = false
                building.clear(); buildingBeats.clear(); bySource.clear()
            }
            "play" -> {
                if (e.nest == 0) { newChain(); mainPlay = e.uid; if (e.p == me) showRecap = false }
                else if (e.by >= 0) addArrow(e.by, e.uid)
                val b = Beat(++key, "play", e.uid, e.card, e.up, e.p, e.l, "", 0, byCardOf(s, e.by))
                if (e.p != me || e.nest > 0) push(b)
                if (turnOwner != me) buildingBeats.add(b)
                val what = if (e.up) Cards.name(e.card).uppercase() + " face-up" else "a card face-down"
                note(e, "${who(e.p)} played $what in ${lineOf(e.p, e.l)}", if (e.nest > 0) "" else "Played", e.card, e.up)
            }
            "activate" -> {
                if (e.nest <= 1 && e.uid != mainPlay) newChain()
                mainPlay = -1
                val n = chain.size + 1
                val byCard = byCardOf(s, e.by)
                chain.add(ChainStep(n, e.uid, e.card, e.zone, e.p, byCard))
                marks[e.uid] = Pair(n, e.p)
                arrows = if (e.by >= 0 && e.by != e.uid) listOf(e.by to e.uid) else emptyList()
                arrowToken++
                val b = Beat(++key, "activate", e.uid, e.card, true, e.p, e.l, e.zone, n, byCard)
                push(b)
                if (turnOwner != me) {
                    buildingBeats.add(b)
                    // the parent's entry says what it set off; the card gets its own entry for what it does
                    if (e.by >= 0) bySource[e.by]?.details?.add("set off ${cardOf(e.p, e.card, true)} (${K.zoneLabel(e.zone)})")
                    val it = RecapItem(Cards.name(e.card).uppercase(), e.card, true, e.p, e.zone)
                    building.add(it)
                    bySource[e.uid] = it
                }
            }
            "flip" -> {
                if (e.by >= 0) addArrow(e.by, e.uid)
                val before = cardOf(e.p, e.card, !e.up) // the face it showed before the flip
                note(e, if (e.up) "flipped ${if (e.p == me) "your" else "$oppName's"} face-down card in ${lineOf(e.p, e.l)}: it is ${Cards.name(e.card).uppercase()}"
                        else "flipped $before face-down (${lineOf(e.p, e.l)})", "Flipped", e.card, e.up)
            }
            "shift" -> {
                if (e.by >= 0) addArrow(e.by, e.uid)
                note(e, "shifted ${cardOf(e.p, e.card, e.up)} to ${lineOf(e.p, e.l)}", "Shifted", e.card, e.up)
            }
            "return" -> note(e, if (e.uid < 0) "returned ${cards(e.n)} from line ${e.l + 1} to their owners' hands"
                else "returned ${cardOf(e.p, e.card, e.up)} to ${if (e.p == me) "your" else "$oppName's"} hand", "Returned", e.card, e.up)
            "delete" -> note(e, if (e.uid < 0) "deleted ${cards(e.n)} in line ${e.l + 1}"
                else "deleted ${cardOf(e.p, e.card, e.up)} (${lineOf(e.p, e.l)})", "Deleted", e.card, e.up)
            "draw" -> note(e, "${who(e.p)} drew ${cards(e.n)}")
            "discard" -> note(e, "${who(e.p)} discarded ${cards(e.n)}")
            "compile" -> note(e, "${who(e.p)} compiled ${s.players[e.p].protocols.getOrNull(e.l)?.name?.uppercase() ?: ""}")
        }
    }

    private fun byCardOf(s: S, uid: Int): String = if (uid < 0) "" else s.find(uid)?.c?.takeIf { it.up }?.id ?: ""

    private fun addArrow(from: Int, to: Int) {
        if (from == to || chain.isEmpty()) return
        arrows = (arrows + (from to to)).takeLast(4)
        arrowToken++
    }

    fun replay() { if (recapBeats.isNotEmpty()) { queue.clear(); queue.addAll(recapBeats.takeLast(8)) } }

    // how long a popup stays: as long as the game waits for what it tells, so it never falls behind the table
    fun showMs(b: Beat): Long = Pace.ms(if (b.kind == "activate") "activate" else if (b.byCard.isNotEmpty() && !b.up) "deck" else "play", b.p != me, Store.fxSpeed)

    fun headline(b: Beat): String = when (b.kind) {
        "play" -> "${who(b.p)} played ${name(b.card, b.up)}${if (b.up) " face-up" else ""} · ${if (b.p == me) "your " else ""}line ${b.l + 1}"
        else -> (if (b.played) "${who(b.p)} played " else "${whose(b.p)} ") + name(b.card, true) +
            (if (b.byCard.isNotEmpty() && !b.played) " · by " + Cards.name(b.byCard).uppercase() else "")
    }

    fun text(b: Beat): String {
        if (b.kind != "activate" || b.card.isEmpty()) return ""
        val t = Store.textOf(b.card)
        return when (b.zone) { "top" -> t.top; "bottom" -> t.bottom; else -> t.middle }.replace("**", "")
    }
}
