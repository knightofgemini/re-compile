package io.github.knightofgemini.recompile

import io.github.knightofgemini.recompile.engine.*
import io.github.knightofgemini.recompile.game.GameController
import io.github.knightofgemini.recompile.game.Replayer
import io.github.knightofgemini.recompile.game.RestoreFailed
import io.github.knightofgemini.recompile.game.SavedGame
import io.github.knightofgemini.recompile.ui.DraftState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

// Saving and resuming a game against the AI: the save holds the start and every answer; replaying it must give
// back the same game, card by card, with the same choice waiting, and never resolve an effect twice.
class SaveTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var res: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { res = it })
        return res!!.getOrThrow()
    }

    private class Stop : RuntimeException()

    private fun reqKey(req: Req) = "${req::class.simpleName} ${req.player} ${req.prompt} " + when (req) {
        is Req.Card -> "${req.options} ${req.optional} ${req.action}"
        is Req.Line -> "${req.options} ${req.optional}"
        is Req.Choice -> "${req.options.map { it.label }}"
        is Req.Hand -> "${req.options} ${req.min}-${req.max}"
        is Req.PlayReq -> "${req.plays} ${req.canRefresh} ${req.main}"
        is Req.Reveal -> "${req.cards}"
    }

    // A whole game, recorded as the app saves it: at each (non-Reveal) request, the state, its fingerprint and the request.
    private class Rec(val seed: Int, val protos: List<List<String>>, val first: Int, val control: Boolean) {
        val answers = ArrayList<String>(); val digests = ArrayList<String>(); val states = ArrayList<String>(); val reqs = ArrayList<String>()
    }

    private fun record(seed: Int): Rec {
        val r = Random(seed)
        val a = Cards.protocols.shuffled(r)
        val rec = Rec(seed, listOf(a.take(3), a.subList(3, 6)), seed % 2, seed % 3 != 0)
        val s = S.newGame(seed, rec.protos, rec.first, listOf("You", "AI"), rec.control)
        var steps = 0
        runSync {
            Engine(s) { req ->
                check(++steps < 20000)
                if (req is Req.Reveal) return@Engine true
                rec.digests.add(SavedGame.digest(s)); rec.states.add(s.stateKey()); rec.reqs.add(reqKey(req))
                val ans = Ai.random(s, req, r)
                rec.answers.add(GameController.encode(req, ans))
                ans
            }.game()
        }
        return rec
    }

    // Rebuilds a game from a save and returns (state, request) at the first request after the saved answers.
    private fun resume(rec: Rec, answers: List<String>, digestAt: Int, digest: String): Pair<String, String> {
        val s = S.newGame(rec.seed, rec.protos, rec.first, listOf("You", "AI"), rec.control)
        val rp = Replayer(answers, digestAt, digest)
        var out: Pair<String, String>? = null
        try {
            runSync {
                Engine(s) { req ->
                    if (rp.active) return@Engine rp.next(s, req)
                    if (req is Req.Reveal) return@Engine true
                    rp.finish(s)
                    out = Pair(s.stateKey(), reqKey(req)); throw Stop()
                }.game()
            }
        } catch (_: Stop) {}
        return out ?: Pair(s.stateKey(), "game over")
    }

    @Test fun resumesAtTheSameChoiceAnywhereInTheGame() {
        for (seed in 1..40) {
            val rec = record(seed * 7919)
            val n = rec.answers.size
            for (k in listOf(0, 1, n / 3, n / 2, n - 1).distinct()) {
                // saved while request k was waiting
                val (st, rq) = resume(rec, rec.answers.take(k), k, rec.digests[k])
                assertEquals("seed $seed cut $k: state", rec.states[k], st)
                assertEquals("seed $seed cut $k: pending choice", rec.reqs[k], rq)
                // saved right after answer k (the next request had not come yet)
                if (k + 1 < n) {
                    val (st2, rq2) = resume(rec, rec.answers.take(k + 1), k, rec.digests[k])
                    assertEquals("seed $seed after answer $k: state", rec.states[k + 1], st2)
                    assertEquals("seed $seed after answer $k: pending choice", rec.reqs[k + 1], rq2)
                }
            }
        }
    }

    @Test fun saveTextRoundTrip() {
        val g = SavedGame(SavedGame.RULES, 57, -123456, listOf(listOf("Fire", "Water", "Death"), listOf("Life", "Light", "Metal")), 1, false, 0,
            listOf("You", "AI"), listOf("p:3,1,1", "r", "l:4,7", "o:2", "n"), 4, "abc123")
        val d = SavedGame.decode(g.encode())!!
        assertEquals(g.encode(), d.encode())
        assertEquals(listOf("p:3,1,1", "r", "l:4,7", "o:2", "n"), d.answers)
        assertEquals(0, SavedGame.decode(SavedGame(1, 1, 5, g.protocols, 0, true, 0, g.names, emptyList(), 0, "x").encode())!!.answers.size)
        assertNull(SavedGame.decode(null)); assertNull(SavedGame.decode("")); assertNull(SavedGame.decode("garbage\n1\n2"))
    }

    @Test fun aWrongAnswerIsRefused() {
        val rec = record(4242)
        val bad = rec.answers.take(10).toMutableList()
        bad[5] = "o:99"
        try { resume(rec, bad, 10, rec.digests[10]); fail("accepted a wrong answer") } catch (_: RestoreFailed) {}
    }

    @Test fun aDifferentGameIsRefused() {
        val rec = record(4243)
        // same answers, but the fingerprint of another position: what a save from different rules would look like
        val other = record(4244)
        try { resume(rec, rec.answers.take(12), 12, other.digests[0]); fail("accepted a different state") } catch (_: RestoreFailed) {}
    }

    @Test fun draftRoundTrip() {
        val d = DraftState(1, 0)
        val r = Random(3)
        while (!d.done) {
            if (d.placing != null) d.place(d.placing!!, r.nextBoolean()) else d.pick(d.turn, d.free().random(r))
            val back = DraftState.decode(d.encode())!!
            assertEquals(d.picks[0].toList(), back.picks[0].toList()); assertEquals(d.picks[1].toList(), back.picks[1].toList())
            assertEquals(d.step, back.step); assertEquals(d.placing, back.placing)
        }
        assertNotNull(DraftState.decode(DraftState(0, 0).encode()))
        assertNull(DraftState.decode("recompile-draft-1\n0\n0\np:0:Nothing"))
        assertTrue(DraftState.decode(null) == null)
    }

    // The turn replay: replaying the recorded answers on a fresh copy of the start reaches the beginning of any turn
    // in exactly the state the real game had then.
    @Test fun replayReachesAnyTurnStart() {
        for (seed in 1..25) {
            val r = Random(seed * 31)
            val a = Cards.protocols.shuffled(r)
            val protos = listOf(a.take(3), a.subList(3, 6))
            val s = S.newGame(seed, protos, seed % 2, listOf("You", "AI"), true)
            val initial = s.copy()
            val answers = ArrayList<String>()
            val atTurn = HashMap<Int, String>()
            var steps = 0
            runSync {
                Engine(s) { req ->
                    check(++steps < 20000)
                    if (req is Req.Reveal) return@Engine true
                    val ans = Ai.random(s, req, r); answers.add(GameController.encode(req, ans)); ans
                }.also { e -> e.onTurn = { atTurn[s.turn] = s.stateKey() } }.game()
            }
            for (t in listOf(2, atTurn.size / 2, atTurn.size - 1).filter { it >= 2 }.distinct()) {
                val c = initial.copy()
                var k = 0
                var seen: String? = null
                try {
                    runSync {
                        Engine(c) { req -> if (req is Req.Reveal) true else GameController.decode(req, answers[k++]) }
                            .also { e -> e.onTurn = { if (c.turn == t) { seen = c.stateKey(); throw Stop() } } }.game()
                    }
                } catch (_: Stop) {}
                assertEquals("seed $seed turn $t", atTurn[t], seen)
            }
        }
    }

    @Test fun longPausesOnlyForWhatMatters() {
        fun ev(id: Int, t: String) = Ev(id, t)
        val evs = listOf(ev(1, "play"), ev(2, "activate"), ev(3, "flip"), ev(4, "delete"), ev(5, "draw"), ev(6, "compile"), ev(7, "control"))
        assertTrue(!GameController.bigEvents(evs.take(3), 0))
        assertTrue(GameController.bigEvents(evs, 0))
        assertTrue(!GameController.bigEvents(evs.take(5), 4))
        assertTrue(GameController.bigEvents(evs, 6))
        assertTrue(!GameController.bigEvents(evs, 7))
    }
}
