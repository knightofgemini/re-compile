package io.github.knightofgemini.recompile

import io.github.knightofgemini.recompile.engine.*
import io.github.knightofgemini.recompile.game.GameController
import io.github.knightofgemini.recompile.game.SavedGame
import io.github.knightofgemini.recompile.game.SavedOnline
import io.github.knightofgemini.recompile.net.Online
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

// Online play: both phones must keep the same game (checked with a fingerprint sent with every answer),
// a room's messages are private to the room, and a closed app can rejoin its room where it was.
class OnlineTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var res: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { res = it })
        return res!!.getOrThrow()
    }

    private fun protos(seed: Int) = Cards.protocols.shuffled(Random(seed)).let { listOf(it.take(3), it.subList(3, 6)) }

    // Phone A plays a whole game; every answer goes out with A's fingerprint, as GameController sends it.
    private fun phoneA(seed: Int): List<Pair<String, String>> {
        val r = Random(seed)
        val s = S.newGame(seed, protos(seed), seed and 1, listOf("You", "Opponent"), true)
        val out = ArrayList<Pair<String, String>>()
        runSync { Engine(s) { req ->
            if (req is Req.Reveal) return@Engine true
            val a = Ai.random(s, req, r)
            out.add(GameController.encode(req, a) to SavedGame.digest(s)); a
        }.game() }
        return out
    }

    // Phone B replays A's answers on its own copy (names the other way round) and checks each fingerprint.
    // Returns the index of the first answer that doesn't match, or -1.
    private fun phoneB(seed: Int, msgs: List<Pair<String, String>>, tamper: (S) -> Unit = {}): Int {
        val s = S.newGame(seed, protos(seed), seed and 1, listOf("Opponent", "You"), true)
        tamper(s)
        var k = 0
        var bad = -1
        runSync { try { Engine(s) { req ->
            if (req is Req.Reveal) return@Engine true
            val (code, digest) = msgs[k]
            if (digest != SavedGame.digest(s) || !SavedGame.valid(req, code)) { bad = k; throw IllegalStateException() }
            k++
            GameController.decode(req, code)
        }.game() } catch (_: IllegalStateException) {} }
        return bad
    }

    @Test fun bothPhonesKeepTheSameFingerprint() {
        for (i in 1..60) { val seed = i * 7121; assertEquals(-1, phoneB(seed, phoneA(seed))) }
    }

    @Test fun aGameOutOfSyncIsCaughtAtOnce() {
        for (i in 1..20) {
            val seed = i * 433
            // the other phone has two cards of its deck the other way round
            val bad = phoneB(seed, phoneA(seed)) { s -> val d = s.players[0].deck; val x = d[0]; d[0] = d[1]; d[1] = x }
            assertEquals("caught on the first answer", 0, bad)
        }
    }

    @Test fun roomMessagesArePrivate() {
        val key = Online.keyOf("K7QX2M")
        val sealed = Online.seal(key, "H|ANS|3|p:12,1,1")
        assertEquals("H|ANS|3|p:12,1,1", Online.open(key, sealed))
        assertNull("another room can't read it", Online.open(Online.keyOf("K7QX2N"), sealed))
        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        assertNull("a changed message is refused", Online.open(key, sealed))
        assertFalse("the topic doesn't show the code", Online.topicOf("K7QX2M").contains("K7QX2M"))
        assertEquals(6, Online.newRoom().length)
    }

    @Test fun aClosedAppRejoinsItsRoomWhereItWas() {
        val o = Online("ABC234", host = true)
        o.send("START", "5", "0", "1", "2", "1")
        o.send("ANS", "p:3,0,1", "abcdef")
        val back = Online("ABC234", host = true, saved = o.state())
        assertEquals(o.state(), back.state())
        val sg = SavedGame(SavedGame.RULES, 0, 9, protos(3), 1, true, 1, listOf("Opponent", "You"), listOf("i:2", "n"), 2, "beef")
        val so = SavedOnline.decode(SavedOnline("ABC234", false, o.state(), sg).encode())
        assertNotNull(so)
        assertEquals("ABC234", so!!.room)
        assertFalse(so.host)
        assertEquals(o.state(), so.roomState)
        assertEquals(sg.encode(), so.game.encode())
        assertTrue(SavedOnline.decode("garbage") == null)
    }
}
