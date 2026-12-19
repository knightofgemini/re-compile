package io.github.knightofgemini.recompile.net

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

// A room between two phones. Every message carries a sequence number; each phone keeps what it
// sent and resends from the number the other phone asks for, so nothing is lost if the
// connection drops. Messages: HELLO, START, PICK, ANS (an answer to a game choice), SYNC.
class Online(val room: String, val host: Boolean) {
    companion object {
        const val BROKER = "broker.emqx.io"
        const val PORT = 8883
        fun newRoom(): String { val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; return (1..5).map { a[Random.nextInt(a.length)] }.joinToString("") }
    }

    class Msg(val kind: String, val data: List<String>)

    private val me = if (host) "H" else "G"
    private val topic = "recompile/v1/" + room
    private val sent = ArrayList<String>()           // my messages, by sequence
    private val inbox = HashMap<Int, Msg>()           // received, by sequence
    private var nextIn = 0                             // next sequence to hand to the game
    private var waiting: CompletableDeferred<Msg>? = null
    private val lock = Any()
    var connected by mutableStateOf(false)
    var peerSeen by mutableStateOf(false)
    private val mqtt = Mqtt(BROKER, PORT, "rc-" + me + "-" + Random.nextInt(1 shl 30), ::onRaw) { up ->
        connected = up
        if (up) synchronized(lock) { pub("$me|SYNC|$nextIn") }
    }

    fun start() = mqtt.start(topic)
    fun stop() = mqtt.stop()

    private fun pub(line: String) { mqtt.publish(topic, line) }

    fun send(kind: String, vararg data: String) {
        synchronized(lock) {
            val seq = sent.size
            val line = "$me|$kind|$seq|" + data.joinToString("\u001f")
            sent.add(line)
            pub(line)
        }
    }

    private fun onRaw(t: String, payload: String) {
        val parts = payload.split("|", limit = 4)
        if (parts.size < 3 || parts[0] == me) return
        peerSeen = true
        if (parts[1] == "SYNC") {
            val from = parts[2].toIntOrNull() ?: 0
            synchronized(lock) { for (i in from until sent.size) pub(sent[i]) }
            return
        }
        if (parts.size < 4) return
        val seq = parts[2].toIntOrNull() ?: return
        val msg = Msg(parts[1], if (parts[3].isEmpty()) emptyList() else parts[3].split("\u001f"))
        var deliver: CompletableDeferred<Msg>? = null
        var m: Msg? = null
        synchronized(lock) {
            if (seq < nextIn || inbox.containsKey(seq)) return
            inbox[seq] = msg
            if (waiting != null && inbox.containsKey(nextIn)) {
                m = inbox.remove(nextIn); nextIn++
                deliver = waiting; waiting = null
            }
        }
        deliver?.complete(m!!)
    }

    // Next message from the other phone, in order.
    suspend fun next(): Msg {
        val d: CompletableDeferred<Msg>
        synchronized(lock) {
            inbox.remove(nextIn)?.let { nextIn++; return it }
            d = CompletableDeferred(); waiting = d
        }
        return withContext(Dispatchers.Main) { d.await() }
    }
}
