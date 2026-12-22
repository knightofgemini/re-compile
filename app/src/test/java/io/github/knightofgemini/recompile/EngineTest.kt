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
        // each card: uid, card id, owner, face (+ up, - down); zones keep their order (deck top = last)
        fun cs(l: List<C>) = l.joinToString(",") { "${it.uid}:${it.id}:${it.owner}${if (it.up) "+" else "-"}" }
        val sb = StringBuilder("t${s.turn} c${s.current} k${s.control} n${s.noCompileTurn.toList()}${s.noCompileBy.toList()} w${s.winner} r${s.seed} u${s.uidN} L[${cs(s.limbo)}]")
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

    // ---------- compile ban (Metal 1) ----------
    private fun banGame(): S {
        val s = S.newGame(42, listOf(listOf("Metal", "Fire", "Water"), listOf("Life", "Light", "Death")), 0, listOf("A", "B"), false)
        return s
    }

    // gives player p a line worth 10 face-down (5 cards from the deck) against an empty line
    private fun makeReady(s: S, p: Int, l: Int) { repeat(5) { val c = s.players[p].deck.removeAt(s.players[p].deck.size - 1); c.up = false; s.players[p].lines[l].add(c) } }

    // plays one turn of the current player: refresh if possible, otherwise a face-down card away from the lines
    // being tested (face-down cards have no text), first option elsewhere
    private fun oneTurn(s: S, keep: Set<Int> = emptySet()) {
        val e = Engine(s) { req ->
            when (req) {
                is Req.PlayReq -> if (req.canRefresh) Refresh else req.plays.firstOrNull { !it.up && it.line !in keep } ?: req.plays.firstOrNull()
                is Req.Card -> req.options.first()
                is Req.Line -> req.options.first()
                is Req.Choice -> req.options.first().value
                is Req.Hand -> req.options.take(req.min)
                is Req.Reveal -> true
            }
        }
        runSync { e.turn() }
    }

    @Test fun metal1SetsTheBanOnTheOpponentsNextTurn() {
        val s = banGame()
        val pl = s.players[0]
        val m1 = (pl.deck + pl.hand).first { it.id == "metal-1" }
        pl.deck.remove(m1); pl.hand.remove(m1); pl.hand.add(m1)
        runSync { Engine(s) { null }.playCard(0, m1.uid, 0, true) }
        assertEquals(s.turn + 1, s.noCompileTurn[1])
        assertEquals("metal-1", s.noCompileBy[1])
        assertTrue(s.noCompile(1)); assertTrue(!s.noCompile(0))
    }

    @Test fun bannedPlayerDoesNotCompileEvenAnAlreadyCompiledProtocol() {
        for (compiled in listOf(false, true)) {
            val s = banGame()
            s.current = 1; s.turn = 2
            makeReady(s, 1, 0)
            s.players[1].protocols[0].compiled = compiled
            s.noCompileTurn[1] = 2; s.noCompileBy[1] = "metal-1"
            val oppDeck = s.players[0].deck.size
            oneTurn(s, setOf(0))
            assertEquals("line still on the table (compiled=$compiled)", 5, s.players[1].lines[0].size)
            assertEquals(compiled, s.players[1].protocols[0].compiled)
            assertEquals("no recompile draw", oppDeck, s.players[0].deck.size)
            assertTrue(s.log.any { it.contains("cannot compile") })
        }
    }

    @Test fun banEndsAfterItsTurnAndBothPlayersCanBeBanned() {
        val s = banGame()
        s.current = 0; s.turn = 3
        s.noCompileTurn[0] = 3; s.noCompileTurn[1] = 4
        assertTrue(s.noCompile(0)); assertTrue(s.noCompile(1))
        makeReady(s, 0, 1)
        oneTurn(s, setOf(1, 2)) // player 0, turn 3: banned
        assertEquals(5, s.players[0].lines[1].size)
        assertEquals(4, s.turn); assertTrue(!s.noCompile(0)); assertTrue(s.noCompile(1))
        makeReady(s, 1, 2)
        oneTurn(s, setOf(1, 2)) // player 1, turn 4: banned
        assertEquals(5, s.players[1].lines[2].size)
        assertTrue(!s.noCompile(1))
        oneTurn(s, setOf(1, 2)) // player 0, turn 5: free, compiles line 1
        assertTrue(s.players[0].protocols[1].compiled)
        assertEquals(0, s.players[0].lines[1].size)
    }

    // Which requests with a single possible answer really reach the controller: the engine already answers
    // single targets, single lines and "discard everything" itself, so the AI's wait is skipped only when it
    // can do nothing but refresh.
    @Test fun forcedRequestsReachingTheController() {
        val seen = HashMap<String, Int>()
        for (i in 1..300) {
            val r = Random(i)
            val s = S.newGame(i, protos(r), i % 2, listOf("A", "B"), i % 3 != 0)
            var steps = 0
            val e = Engine(s) { req ->
                check(++steps < 20000)
                if (GameController.forced(req) && req !is Req.Reveal) seen.merge(req::class.simpleName!!, 1, Int::plus)
                Ai.random(s, req, r)
            }
            runSync { e.game() }
        }
        assertTrue("engine answers forced cards/lines/hands itself: $seen", (seen.keys - setOf("PlayReq", "Choice")).isEmpty())
    }
}
