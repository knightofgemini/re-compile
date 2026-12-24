package io.github.knightofgemini.recompile.net

import java.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

// A room between two phones. Every message carries a sequence number; each phone keeps what it
// sent and resends from the number the other phone asks for, so nothing is lost if the
// connection drops. Sequenced messages: HELLO, START, PICK, ORDER, ANS (an answer to a game choice), REMATCH.
// Not sequenced: SYNC (resend from n), PING (I'm here, every few seconds), BYE (I left the room).
//
// Privacy: the topic on the public broker is a hash of the room code, and every message is encrypted and
// authenticated (AES-GCM) with a key made from the code. Someone watching the broker sees neither the code nor the
// moves, and can't slip moves into a room without knowing its code.
//
// saved: the state of a room left by closing the app (see state()), to rejoin it where it was.
class Online(val room: String, val host: Boolean, saved: String? = null) {
    companion object {
        const val BROKER = "broker.emqx.io"
        const val PORT = 8883
        // raise when the messages change meaning (phones with different values refuse to play together)
        const val PROTOCOL = 2
        const val CODE_LENGTH = 6
        fun newRoom(): String { val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; return (1..CODE_LENGTH).map { a[Random.nextInt(a.length)] }.joinToString("") }

        private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        fun topicOf(room: String) = "recompile/v2/" + sha("recompile-topic:$room").take(10).joinToString("") { "%02x".format(it) }
        private val rng = SecureRandom()

        fun seal(key: ByteArray, line: String): ByteArray {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return iv + c.doFinal(line.toByteArray())
        }

        // null when the message wasn't made with this key (another room, or someone without the code)
        fun open(key: ByteArray, data: ByteArray): String? = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data, 0, 12))
            String(c.doFinal(data, 12, data.size - 12))
        } catch (_: Exception) { null }

        fun keyOf(room: String) = sha("recompile-key:$room")
    }

    class Msg(val kind: String, val data: List<String>)

    private val me = if (host) "H" else "G"
    private val topic = topicOf(room)
    private val key = keyOf(room)
    private val sent = ArrayList<String>()           // my messages, by sequence
    private val inbox = HashMap<Int, Msg>()           // received, by sequence
    private var nextIn = 0                             // next sequence to hand to the game
    private var waiting: CompletableDeferred<Msg>? = null
    private val lock = Any()
    @Volatile private var running = false
    var connected by mutableStateOf(false)
    var peerSeen by mutableStateOf(false)
    // when the other phone was last heard from (ms), and whether it left on purpose
    var peerLastSeen by mutableLongStateOf(0L)
    var peerLeft by mutableStateOf(false)
    // the other phone asked for a rematch (shown before this phone answers)
    var peerWantsRematch by mutableStateOf(false)
    private val mqtt = Mqtt(BROKER, PORT, "rc-" + me + "-" + Random.nextInt(1 shl 30), ::onRaw) { up ->
        connected = up
        if (up) synchronized(lock) { pub("$me|SYNC|$nextIn") }
    }

    init {
        saved?.split("\n", limit = 2)?.let { f ->
            nextIn = f[0].toInt()
            if (f.size > 1 && f[1].isNotEmpty()) sent.addAll(f[1].split("\u001e"))
        }
    }

    // What to keep to rejoin this room later: the next message expected and everything this phone sent.
    fun state(): String = synchronized(lock) { "$nextIn\n" + sent.joinToString("\u001e") }

    fun start() {
        running = true
        mqtt.start(topic)
        Thread {
            try { while (running) { pub("$me|PING|0"); Thread.sleep(4000) } } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
    }

    // leave: true when the player closes the room (the other phone is told); false when the app only goes away
    fun stop(leave: Boolean = false) {
        if (leave) pub("$me|BYE|0")
        running = false
        mqtt.stop()
    }

    private fun pub(line: String) { mqtt.publish(topic, Base64.getEncoder().encodeToString(seal(key, line))) }

    fun send(kind: String, vararg data: String) {
        synchronized(lock) {
            val seq = sent.size
            val line = "$me|$kind|$seq|" + data.joinToString("\u001f")
            sent.add(line)
            pub(line)
        }
    }

    private fun onRaw(t: String, payload: String) {
        val bytes = try { Base64.getDecoder().decode(payload) } catch (_: Exception) { return }
        val line = open(key, bytes) ?: return
        val parts = line.split("|", limit = 4)
        if (parts.size < 3 || parts[0] == me) return
        peerSeen = true
        peerLastSeen = System.currentTimeMillis()
        when (parts[1]) {
            "PING" -> { peerLeft = false; return }
            "BYE" -> { peerLeft = true; return }
            "SYNC" -> {
                peerLeft = false
                val from = parts[2].toIntOrNull() ?: 0
                synchronized(lock) { for (i in from until sent.size) pub(sent[i]) }
                return
            }
        }
        if (parts.size < 4) return
        val seq = parts[2].toIntOrNull() ?: return
        val msg = Msg(parts[1], if (parts[3].isEmpty()) emptyList() else parts[3].split("\u001f"))
        var deliver: CompletableDeferred<Msg>? = null
        var m: Msg? = null
        synchronized(lock) {
            if (seq < nextIn || inbox.containsKey(seq)) return
            if (msg.kind == "REMATCH") peerWantsRematch = true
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

    // "online", "offline 25 s", "left the room", or "not seen yet": for the screen, checked every second
    fun presence(now: Long = System.currentTimeMillis()): String = when {
        peerLeft -> "left the room"
        peerLastSeen == 0L -> "not connected yet"
        now - peerLastSeen < 12_000 -> "online"
        else -> "offline ${(now - peerLastSeen) / 1000} s"
    }
}
