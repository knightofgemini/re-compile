package io.github.knightofgemini.recompile.net

import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocketFactory

// Minimal MQTT 3.1.1 client over TLS: connect, subscribe to one topic, publish with QoS 1.
// Used only to pass the players' moves between two phones through a public broker.
class Mqtt(
    private val host: String,
    private val port: Int,
    private val clientId: String,
    private val onMessage: (String, String) -> Unit,
    private val onState: (Boolean) -> Unit,
) {
    @Volatile private var out: OutputStream? = null
    @Volatile private var running = false
    private var packetId = 1
    private val lock = Any()

    fun start(topic: String) {
        running = true
        Thread {
            var backoff = 1000L
            while (running) {
                try {
                    val sock = SSLSocketFactory.getDefault().createSocket()
                    sock.connect(InetSocketAddress(host, port), 10000)
                    sock.soTimeout = 45000
                    val o = sock.getOutputStream()
                    val inp = DataInputStream(sock.getInputStream())
                    synchronized(lock) { out = o }
                    write(0x10, bytes {
                        str("MQTT"); b(4); b(0x02); b(0); b(30); str(clientId)
                    })
                    val h = inp.readUnsignedByte()
                    val len = readLen(inp)
                    val body = ByteArray(len).also { inp.readFully(it) }
                    if (h != 0x20 || body.size < 2 || body[1].toInt() != 0) throw IllegalStateException("connect refused")
                    write(0x82, bytes { u16(nextId()); str(topic); b(1) })
                    onState(true)
                    backoff = 1000L
                    val pinger = Thread {
                        try { while (running && out === o) { Thread.sleep(20000); write(0xC0, ByteArray(0)) } } catch (_: Exception) {}
                    }.apply { isDaemon = true; start() }
                    while (running) {
                        val hh = inp.readUnsignedByte()
                        val l = readLen(inp)
                        val b = ByteArray(l).also { inp.readFully(it) }
                        when (hh shr 4) {
                            3 -> {
                                val qos = (hh shr 1) and 3
                                val tl = ((b[0].toInt() and 0xff) shl 8) or (b[1].toInt() and 0xff)
                                val t = String(b, 2, tl)
                                var pos = 2 + tl
                                if (qos > 0) {
                                    val id = ((b[pos].toInt() and 0xff) shl 8) or (b[pos + 1].toInt() and 0xff)
                                    pos += 2
                                    write(0x40, bytes { u16(id) })
                                }
                                onMessage(t, String(b, pos, b.size - pos))
                            }
                        }
                    }
                    pinger.interrupt()
                    sock.close()
                } catch (_: Exception) {
                    synchronized(lock) { out = null }
                    onState(false)
                    if (!running) break
                    Thread.sleep(backoff)
                    backoff = minOf(backoff * 2, 15000L)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        try { write(0xE0, ByteArray(0)) } catch (_: Exception) {}
        synchronized(lock) { out = null }
    }

    // Returns false when not connected (the message will be resent after reconnecting).
    fun publish(topic: String, payload: String): Boolean = try {
        write(0x32, bytes { str(topic); u16(nextId()); raw(payload.toByteArray()) }); true
    } catch (_: Exception) { false }

    private fun nextId(): Int = synchronized(lock) { packetId = if (packetId >= 65535) 1 else packetId + 1; packetId }

    private fun write(header: Int, body: ByteArray) {
        synchronized(lock) {
            val o = out ?: throw IllegalStateException("not connected")
            val buf = java.io.ByteArrayOutputStream()
            buf.write(header)
            var x = body.size
            do { var d = x % 128; x /= 128; if (x > 0) d = d or 0x80; buf.write(d) } while (x > 0)
            buf.write(body)
            o.write(buf.toByteArray()); o.flush()
        }
    }

    private fun readLen(i: DataInputStream): Int {
        var mult = 1; var v = 0
        while (true) { val d = i.readUnsignedByte(); v += (d and 127) * mult; if (d and 128 == 0) return v; mult *= 128 }
    }

    private class B { val o = java.io.ByteArrayOutputStream()
        fun b(x: Int) = o.write(x)
        fun u16(x: Int) { o.write(x shr 8 and 0xff); o.write(x and 0xff) }
        fun str(s: String) { val a = s.toByteArray(); u16(a.size); o.write(a) }
        fun raw(a: ByteArray) = o.write(a)
    }
    private fun bytes(f: B.() -> Unit): ByteArray = B().apply(f).o.toByteArray()
}
