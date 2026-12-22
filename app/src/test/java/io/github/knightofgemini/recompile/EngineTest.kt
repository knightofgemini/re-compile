package io.github.knightofgemini.recompile

import io.github.knightofgemini.recompile.engine.*
import io.github.knightofgemini.recompile.game.GameController
import io.github.knightofgemini.recompile.game.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

class EngineTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var res: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { res = it })
        return res!!.getOrThrow()
    }

    private fun protos(r: Random): List<List<String>> { val a = Cards.protocols.shuffled(r); return listOf(a.take(3), a.subList(3, 6)) }

    // Everything a saved game must restore: zones card by card (with faces), protocols, turn, Control,
    // compile bans, winner, and the choice being asked.
    private fun snapshot(s: S, req: Req?): String {
        fun cs(l: List<C>) = l.joinToString(",") { "${it.uid}${if (it.up) "+" else "-"}" }
        val sb = StringBuilder("t${s.turn} c${s.current} k${s.control} n${s.noCompileTurn.toList()} w${s.winner} L[${cs(s.limbo)}]")
        for (pl in s.players) sb.append(" | P ${pl.protocols.joinToString(",") { it.name + (if (it.compiled) "*" else "") }} D[${cs(pl.deck)}] H[${cs(pl.hand)}] T[${cs(pl.trash)}] " +
            pl.lines.joinToString(" ") { "[${cs(it)}]" })
        if (req != null) sb.append(" ? ${req::class.simpleName} ${req.player} ${req.prompt}" + when (req) {
            is Req.Card -> " ${req.options} ${req.optional}"
            is Req.Line -> " ${req.options} ${req.optional}"
            is Req.Choice -> " ${req.options.map { it.label }}"
            is Req.Hand -> " ${req.options} ${req.min}-${req.max}"
            is Req.PlayReq -> " ${req.plays} ${req.canRefresh}"
            is Req.Reveal -> " ${req.cards}"
        })
        return sb.toString()
    }

    private fun play(seed: Int, ai0: Boolean, ai1: Boolean, control: Boolean = true, record: MutableList<String>? = null, replay: List<String>? = null, states: MutableList<String>? = null): S {
        val r = Random(seed)
        val s = S.newGame(seed, protos(r), seed % 2, listOf("A", "B"), control)
        var steps = 0
        var k = 0
        val e = Engine(s) { req ->
            check(++steps < 20000) { "too many steps" }
            states?.add(snapshot(s, req))
            val ans = when {
                replay != null -> if (req is Req.Reveal) true else GameController.decode(req, replay[k++])
                (req.player == 0 && ai0) || (req.player == 1 && ai1) -> Ai.choose(s, req)
                else -> Ai.random(s, req, r)
            }
            if (record != null && req !is Req.Reveal) record.add(GameController.encode(req, ans))
            val all = ArrayList<C>(s.limbo)
            for (pl in s.players) { all += pl.deck; all += pl.hand; all += pl.trash; pl.lines.forEach { all += it } }
            assertEquals("every card stays in the game", 36, all.size)
            assertEquals("no duplicates", 36, all.map { it.uid }.toSet().size)
            if (!control) assertTrue(s.control == null)
            ans
        }
        runSync { e.game() }
        states?.add(snapshot(s, null))
        return s
    }

    @Test fun cards() { assertEquals(72, Cards.list.size); assertEquals(12, Cards.protocols.size) }

    @Test fun randomGames() { for (i in 1..1000) assertTrue(play(i * 7919, false, false).winner != null) }

    @Test fun controlOff() { for (i in 1..200) play(i * 31, false, false, control = false) }

    @Test fun aiBeatsRandom() {
        var wins = 0
        for (i in 1..40) if (play(i * 104729, true, false).winner == 0) wins++
        assertTrue("AI won $wins/40", wins >= 36)
    }

    // Online play sends only the answers: replaying them on a fresh game must give the same game.
    @Test fun replayIsIdentical() {
        for (i in 1..50) {
            val rec = ArrayList<String>()
            val sa = ArrayList<String>(); val sb = ArrayList<String>()
            val a = play(i * 977, false, false, record = rec, states = sa)
            val b = play(i * 977, false, false, replay = rec, states = sb)
            assertEquals(a.winner, b.winner); assertEquals(a.turn, b.turn); assertEquals(a.log, b.log)
            // the whole state, and the choice being asked, match at every step (what a saved game needs)
            assertEquals(sa.size, sb.size)
            for (k in sa.indices) assertEquals("seed ${i * 977}, step $k", sa[k], sb[k])
        }
    }

    // A game stopped by an error is never a defeat.
    @Test fun outcomes() {
        assertEquals(Outcome.INTERRUPTED, Outcome.of(null, 0, true, "IllegalStateException"))
        assertEquals(Outcome.INTERRUPTED, Outcome.of(1, 0, true, "IllegalStateException"))
        assertEquals(Outcome.INTERRUPTED, Outcome.of(null, 0, true, null))
        assertEquals(Outcome.PLAYING, Outcome.of(null, 0, false, null))
        assertEquals(Outcome.DRAW, Outcome.of(-1, 0, true, null))
        assertEquals(Outcome.WIN, Outcome.of(0, 0, true, null))
        assertEquals(Outcome.LOSS, Outcome.of(1, 0, true, null))
        assertEquals(Outcome.WIN, Outcome.of(1, 1, true, null))
    }

    // Requests with only one possible answer are recognised (the AI answers them without waiting).
    @Test fun forcedChoices() {
        assertTrue(GameController.forced(Req.Card(1, "", listOf(5), false, "delete", null)))
        assertTrue(!GameController.forced(Req.Card(1, "", listOf(5), true, "delete", null)))
        assertTrue(!GameController.forced(Req.Card(1, "", listOf(5, 6), false, "delete", null)))
        assertTrue(GameController.forced(Req.Line(1, "", listOf(2), false, null, null)))
        assertTrue(GameController.forced(Req.Choice(1, "", listOf(Opt("Only", 1)), null, 0, null)))
        assertTrue(!GameController.forced(Req.Choice(1, "", listOf(Opt("Yes", true), Opt("No", false)), null, 0, null)))
        assertTrue(GameController.forced(Req.Hand(1, "", listOf(1, 2), 2, 2, null)))
        assertTrue(!GameController.forced(Req.Hand(1, "", listOf(1, 2, 3), 1, 1, null)))
        assertTrue(GameController.forced(Req.PlayReq(1, "", emptyList(), true, true, null)))
        assertTrue(!GameController.forced(Req.PlayReq(1, "", listOf(Play(1, 0, false)), true, true, null)))
    }
}
