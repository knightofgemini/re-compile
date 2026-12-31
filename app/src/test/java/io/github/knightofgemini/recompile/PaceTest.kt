package io.github.knightofgemini.recompile

import androidx.compose.ui.geometry.Rect
import io.github.knightofgemini.recompile.engine.*
import io.github.knightofgemini.recompile.game.Pace
import io.github.knightofgemini.recompile.ui.CompileFx
import io.github.knightofgemini.recompile.ui.Motion
import io.github.knightofgemini.recompile.ui.TurnFx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

// One thing at a time on screen, each with the time to be seen.
class PaceTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job().also { it.cancel() })

    private fun run(block: suspend () -> Unit) {
        var done = false
        block.startCoroutine(Continuation(EmptyCoroutineContext) { it.getOrThrow(); done = true })
        assertTrue(done)
    }

    private fun game() = S.newGame(5, listOf(listOf("Gravity", "Water", "Life"), listOf("Death", "Light", "Metal")), 0, listOf("You", "AI"), false)

    private fun first(s: S) = { req: Req ->
        when (req) {
            is Req.Card -> req.options.first()
            is Req.Line -> req.options.first()
            is Req.Choice -> req.options.first().value
            is Req.Hand -> req.options.take(req.min)
            is Req.PlayReq -> req.plays.firstOrNull() ?: Refresh
            is Req.Reveal -> true
        }
    }

    // puts a card in player 0's hand, wherever it is
    private fun hold(s: S, id: String): C {
        val pl = s.players[0]
        val c = (pl.deck + pl.hand).first { it.id == id }
        pl.deck.remove(c); pl.hand.remove(c); pl.hand.add(c)
        return c
    }

    @Test fun cardsAreDrawnOneByOne() {
        val s = game()
        s.players[0].hand.clear()
        val sizes = ArrayList<Int>(); val kinds = ArrayList<String>()
        val m = Motion(); var v = 0
        m.step(s, v, scope, false)
        val arriving = ArrayList<Int>()
        run {
            Engine(s) { first(s)(it) }.also { e ->
                e.pace = { k ->
                    kinds.add(k); if (k == "card") sizes.add(s.players[0].hand.size)
                    m.step(s, ++v, scope, false)
                    s.players[0].hand.forEachIndexed { i, c -> m.placeHand(c.uid, Rect(i * 50f, 900f, i * 50f + 90f, 1020f), scope) }
                    arriving.add(m.moves.size)
                }
            }.refresh(0)
        }
        assertEquals(listOf(1, 2, 3, 4, 5), sizes)
        assertEquals(List(5) { "card" } + "drawn", kinds)
        assertEquals("one draw in the turn summary", 1, s.events.count { it.t == "draw" && it.n == 5 })
        assertTrue("$arriving", arriving.isNotEmpty())
    }

    // Gravity 0, Water 1 and Life 0 put several cards on the table: each one is shown before the next.
    @Test fun effectsPlayOneCardAtATime() {
        for ((id, line) in listOf("gravity-0" to 0, "water-1" to 1, "life-0" to 2)) {
            val s = game()
            for (l in 0..2) repeat(2) { s.players[1].lines[l].add(s.players[1].deck.removeAt(0)) }
            for (l in 0..2) repeat(2) { s.players[0].lines[l].add(s.players[0].deck.filter { c -> c.id != id }.first().also { c -> s.players[0].deck.remove(c) }) }
            val c = hold(s, id)
            val counts = ArrayList<Int>()
            run {
                Engine(s) { first(s)(it) }.also { e ->
                    e.pace = { k -> if (k == "deck") counts.add(s.field().size) }
                }.playCard(0, c.uid, line, true)
            }
            assertTrue("$id: $counts", counts.size >= 2)
            for (i in 1 until counts.size) assertEquals("$id: $counts", counts[i - 1] + 1, counts[i])
        }
    }

    // Whatever happened is shown before anyone chooses again, and before the turn passes.
    @Test fun nothingIsLeftUnseen() {
        val seenTypes = setOf("play", "flip", "delete", "shift", "return", "discard", "draw", "card", "compile", "control", "turn", "activate")
        for (i in 1..150) {
            val r = Random(i)
            val a = Cards.protocols.shuffled(r)
            val protos = listOf(a.take(3), a.subList(3, 6))
            fun play(paced: Boolean): String {
                val rr = Random(i)
                val s = S.newGame(i, protos, i % 2, listOf("You", "AI"), true)
                var shown = 0; var steps = 0
                run {
                    Engine(s) { req ->
                        check(++steps < 20000)
                        // a compile is shown when its cards leave: Speed 2 chooses before that
                        val left = s.events.filter { it.id > shown && it.t in seenTypes && it.t != "compile" }
                        if (paced) assertTrue("seed $i, unseen: ${left.map { it.t }}", left.isEmpty())
                        Ai.random(s, req, rr)
                    }.also { e ->
                        if (paced) e.pace = { k -> assertTrue(k, k in Pace.kinds); shown = s.evId }
                        e.onTurn = { if (paced) assertEquals("seed $i turn ${s.turn}", s.evId, shown) }
                    }.game()
                }
                return s.stateKey()
            }
            assertEquals("showing things one by one doesn't change the game", play(false), play(true))
        }
    }

    // A wait is never shorter than the animation it is there for.
    @Test fun waitsCoverTheAnimations() {
        for (speed in listOf("slow", "normal", "fast")) for (opp in listOf(true, false)) {
            fun ms(k: String) = Pace.ms(k, opp, speed)
            val slow = Pace.anim(opp, speed); val w = "$speed opp=$opp"
            assertTrue(w, ms("card") >= Pace.CARD_MS)
            for (k in listOf("play", "deck", "shift")) assertTrue("$w $k", ms(k) >= 440 * slow)
            assertTrue(w, ms("flip") >= 420 * slow)
            assertTrue(w, ms("delete") >= 680 * slow)
            assertTrue(w, ms("return") >= 500 * slow)
            assertTrue(w, ms("compile") >= CompileFx.MS)
            assertTrue(w, ms("turn") >= TurnFx.MS)
        }
        for (k in Pace.kinds) for (opp in listOf(true, false)) {
            assertTrue(k, Pace.ms(k, opp, "slow") > Pace.ms(k, opp, "normal"))
            assertTrue(k, Pace.ms(k, opp, "fast") <= Pace.ms(k, opp, "normal"))
            assertTrue(k, Pace.ms(k, true, "normal") >= Pace.ms(k, false, "normal"))
        }
    }

    @Test fun theOpponentsDrawIsSeenCardByCard() {
        val s = game(); s.current = 1
        s.players[1].hand.clear()
        val m = Motion(); var v = 0
        m.spots["deck1"] = Rect(80f, 10f, 100f, 26f); m.spots["hand1"] = Rect(40f, 10f, 60f, 26f)
        m.step(s, v, scope, false)
        var most = 0
        run { Engine(s) { first(s)(it) }.also { e -> e.pace = { val was = m.ghosts.size; m.step(s, ++v, scope, false); most = maxOf(most, m.ghosts.size - was) } }.refresh(1) }
        assertEquals("one card back each time", 1, most)
        assertEquals(5, m.ghosts.count { it.kind == "draw" })
        assertTrue("a hidden card is never named", m.ghosts.all { it.snap.id == "" })
    }
}
