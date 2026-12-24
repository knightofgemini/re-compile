package io.github.knightofgemini.recompile.engine

import io.github.knightofgemini.recompile.game.SavedGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

class AiTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var res: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { res = it })
        return res!!.getOrThrow()
    }

    private fun protos(r: Random) = Cards.protocols.shuffled(r).let { listOf(it.take(3), it.subList(3, 6)) }

    private fun game(seed: Int, protocols: List<List<String>>, a: suspend (S, Req) -> Any?, b: suspend (S, Req) -> Any?): S {
        val s = S.newGame(seed, protocols, seed and 1, listOf("A", "B"), true)
        var steps = 0
        val e = Engine(s) { req ->
            check(++steps < 20000) { "too many steps" }
            val ans = if (req.player == 0) a(s, req) else b(s, req)
            val all = ArrayList<C>(s.limbo)
            for (pl in s.players) { all += pl.deck; all += pl.hand; all += pl.trash; pl.lines.forEach { all += it } }
            assertEquals("every card stays in the game", 36, all.size)
            ans
        }
        runSync { e.game() }
        return s
    }

    // The roadmap's bar for phase 5: the AI that can't see hidden cards must win at least half of 200 games
    // against the AI of build 66, which looked at them. Seats alternate, protocols are random.
    @Test fun fairAiBeatsTheOldOne() {
        var wins = 0
        for (i in 0 until 200) {
            val seat = i and 1
            val now: suspend (S, Req) -> Any? = { s, q -> Ai.choose(s, q, Level.NORMAL) }
            val old: suspend (S, Req) -> Any? = { s, q -> LegacyAi.choose(s, q) }
            val s = game(i * 31 + 7, protos(Random(i * 7919 + 1)), if (seat == 0) now else old, if (seat == 0) old else now)
            if (s.winner == seat) wins++
        }
        println("Normal AI vs build-66 AI: $wins / 200")
        assertTrue("the new AI won $wins of 200", wins >= 100)
    }

    @Test fun everyLevelFinishesItsGames() {
        for (lv in Level.entries) for (i in 1..8) {
            val r = Random(i * 13 + lv.ordinal)
            val s = game(i * 101 + lv.ordinal, protos(r), { s, q -> Ai.choose(s, q, lv) }, { s, q -> Ai.random(s, q, r) })
            assertTrue(s.winner != null)
        }
    }

    // A game where the AI (player 1) has things it can't see: cards in the opponent's hand, deck and face-down
    // on the table, and the order of its own deck.
    private fun midGame(seed: Int): S {
        val r = Random(seed)
        val s = S.newGame(seed, protos(r), 0, listOf("A", "B"), true)
        val e = Engine(s) { req -> if (s.turn >= 9) throw Stop() else Ai.random(s, req, r) }
        try { runSync { e.game() } } catch (_: Stop) {}
        return s
    }
    private class Stop : Exception()

    // Moves the opponent's hidden cards to other hidden places (and reorders the AI's own deck): what the AI can
    // know stays the same, so its guess must be exactly the same.
    private fun shuffleHidden(s: S, v: Int, r: Random): S {
        val t = s.copy()
        val op = t.players[1 - v]
        val slots = ArrayList<Pair<MutableList<C>, Int>>()
        for (i in op.hand.indices) slots.add(op.hand to i)
        for (i in op.deck.indices) slots.add(op.deck to i)
        for (st in op.lines) for (i in st.indices) if (!st[i].up) slots.add(st to i)
        val ids = slots.map { (l, i) -> l[i].id }.shuffled(r)
        slots.forEachIndexed { k, (l, i) -> val c = l[i]; l[i] = C(c.uid, ids[k], c.owner, c.up) }
        t.players[v].deck.shuffle(r)
        return t
    }

    @Test fun theAiNeverSeesHiddenCards() {
        var differ = 0
        for (seed in 1..60) {
            val s = midGame(seed * 977)
            if (s.winner != null) continue
            val v = 1
            val other = shuffleHidden(s, v, Random(seed))
            if (other.stateKey() != s.stateKey()) differ++
            // same guess from both games
            assertEquals(Ai.determinize(s, v, Random(42)).stateKey(), Ai.determinize(other, v, Random(42)).stateKey())
            // and the guess keeps everything the AI can see
            val g = Ai.determinize(s, v, Random(7))
            fun seen(x: S) = buildString {
                append(x.players[v].hand.map { it.uid to it.id }); append(x.players.map { it.trash.map { c -> c.id } })
                append(x.players.map { it.hand.size to it.deck.size }); append(x.players.map { it.protocols.map { p -> p.name + p.compiled } })
                for (q in 0..1) for (l in 0..2) append(x.players[q].lines[l].map { c -> if (c.up || q == v) "${c.uid}:${c.id}:${c.up}" else "${c.uid}:?" })
            }
            assertEquals(seen(s), seen(g))
        }
        assertTrue("the test games had hidden cards to move", differ > 30)
    }

    @Test fun draftPicksAFreeProtocol() {
        val free = listOf("Metal", "Speed", "Water", "Light")
        assertEquals("Water", Ai.draftPick(free, Level.HARD))
        for (lv in Level.entries) repeat(20) { assertTrue(Ai.draftPick(free, lv, Random(it)) in free) }
        assertEquals(Cards.protocols.toSet(), Ai.RATING.keys)
        // Normal keeps a little chance but never takes a protocol far behind the best one
        repeat(50) { assertNotEquals("Metal", Ai.draftPick(free, Level.NORMAL, Random(it))) }
    }

    @Test fun saveKeepsTheAiLevel() {
        val sg = SavedGame(SavedGame.RULES, 0, 5, listOf(listOf("Fire", "Water", "Life"), listOf("Death", "Metal", "Light")), 0, true, 0,
            listOf("You", "AI"), listOf("i:3", "r"), 1, "ab", "hard")
        assertEquals("hard", SavedGame.decode(sg.encode())!!.level)
        // a save from before phase 5 (13 lines, no level) still opens, at Normal
        val old = sg.encode().split("\n").take(13).joinToString("\n")
        assertEquals("normal", SavedGame.decode(old)!!.level)
    }
}
