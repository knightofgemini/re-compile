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

// One thing worth a popup: a card played by the opponent (or by an effect), a card's text starting, a compile.
class Beat(
    val key: Int, val kind: String, val uid: Int, val card: String, val up: Boolean, val p: Int, val l: Int,
    val zone: String, val step: Int, val byCard: String, var played: Boolean = false,
)

// One step of the chain on screen: the card whose text is resolving, numbered in order.
class ChainStep(val n: Int, val uid: Int, val card: String, val zone: String, val p: Int, val byCard: String)

// One line of the opponent's turn summary.
class RecapItem(val title: String, val card: String, val up: Boolean, val sub: String, val p: Int)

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
    private val buildingBeats = ArrayList<Beat>()
    private var recapBeats: List<Beat> = emptyList()

    fun reset() {
        lastEv = -1; queue.clear(); shown = null; chain.clear(); marks.clear(); arrows = emptyList()
        recap.clear(); showRecap = false; building.clear(); buildingBeats.clear(); recapBeats = emptyList()
        turnOwner = -1; mainPlay = -1
    }

    fun feed(s: S) {
        val last = s.events.lastOrNull()?.id ?: 0
        if (lastEv < 0) { lastEv = if (s.turn <= 1) 0 else last } // a game opened again: don't replay the past
        val evs = s.events.filter { it.id > lastEv }
        lastEv = maxOf(lastEv, last)
        for (e in evs) handle(e, s)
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

    private fun note(title: String, card: String, up: Boolean, sub: String, p: Int) {
        if (turnOwner == me || turnOwner < 0) return
        building.add(RecapItem(title, card, up, sub, p))
    }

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
                building.clear(); buildingBeats.clear()
            }
            "play" -> {
                if (e.nest == 0) { newChain(); mainPlay = e.uid; if (e.p == me) showRecap = false }
                else if (e.by >= 0) addArrow(e.by, e.uid)
                val b = Beat(++key, "play", e.uid, e.card, e.up, e.p, e.l, "", 0, byCardOf(s, e.by))
                if (e.p != me || e.nest > 0) push(b)
                if (turnOwner != me) buildingBeats.add(b)
                note(if (e.nest > 0) "Played (effect)" else "Played", e.card, e.up, "${if (e.p == me) "your " else ""}line ${e.l + 1}", e.p)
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
                if (turnOwner != me) buildingBeats.add(b)
                note("${K.zoneLabel(e.zone)} effect", e.card, true, if (e.p == me) "your card" else "", e.p)
            }
            "flip" -> {
                if (e.by >= 0) addArrow(e.by, e.uid)
                note(if (e.up) "Flipped up" else "Flipped down", e.card, e.up, if (e.p == me) "your line ${e.l + 1}" else "line ${e.l + 1}", e.p)
            }
            "shift" -> {
                if (e.by >= 0) addArrow(e.by, e.uid)
                note("Shifted", e.card, e.up, "to ${if (e.p == me) "your " else ""}line ${e.l + 1}", e.p)
            }
            "return" -> note("Returned", e.card, e.up, if (e.uid < 0) "${e.n} card(s), line ${e.l + 1}" else "to ${whose(e.p).lowercase()} hand", e.p)
            "delete" -> note("Deleted", e.card, e.up, if (e.uid < 0) "${e.n} card(s), line ${e.l + 1}" else if (e.p == me) "your line ${e.l + 1}" else "line ${e.l + 1}", e.p)
            "draw" -> note(if (e.p == me) "You drew" else "Drew", "", false, "${e.n} card${if (e.n == 1) "" else "s"}", e.p)
            "discard" -> note(if (e.p == me) "You discarded" else "Discarded", "", false, "${e.n} card${if (e.n == 1) "" else "s"}", e.p)
            "compile" -> note("Compiled", "", false, s.players[e.p].protocols.getOrNull(e.l)?.name?.uppercase() ?: "", e.p)
        }
    }

    private fun byCardOf(s: S, uid: Int): String = if (uid < 0) "" else s.find(uid)?.c?.takeIf { it.up }?.id ?: ""

    private fun addArrow(from: Int, to: Int) {
        if (from == to || chain.isEmpty()) return
        arrows = (arrows + (from to to)).takeLast(4)
        arrowToken++
    }

    fun replay() { if (recapBeats.isNotEmpty()) { queue.clear(); queue.addAll(recapBeats.takeLast(8)) } }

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
