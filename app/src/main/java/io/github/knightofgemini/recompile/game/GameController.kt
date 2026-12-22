package io.github.knightofgemini.recompile.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.knightofgemini.recompile.engine.Ai
import io.github.knightofgemini.recompile.engine.Engine
import io.github.knightofgemini.recompile.engine.Play
import io.github.knightofgemini.recompile.engine.Refresh
import io.github.knightofgemini.recompile.engine.Req
import io.github.knightofgemini.recompile.engine.S
import io.github.knightofgemini.recompile.net.Online
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Runs one game. The engine runs on the main thread and pauses at every choice:
// the local player answers through the UI, the AI computes its answer in the background,
// and in online games the other phone's answers arrive through the room.
class GameController(val s: S, val me: Int, private val online: Online?, private val autoMe: Boolean = false) {
    var version by mutableIntStateOf(0)
        private set
    var pending by mutableStateOf<Req?>(null)
        private set
    var aiReq by mutableStateOf<Req?>(null)
        private set
    var waitingRemote by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var answer: CompletableDeferred<Any?>? = null
    private var job: Job? = null
    val isOnline get() = online != null
    val opp get() = 1 - me
    val outcome get() = Outcome.of(s.winner, me, finished, error)

    fun start(scope: CoroutineScope) {
        job = scope.launch(Dispatchers.Main) {
            try {
                Engine(s, ::ask).also { it.pace = ::pace }.game()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.toString()
            }
            pending = null; aiReq = null
            finished = true
            version++
        }
    }

    // a short pause each time a card's text starts, so chains can be followed on screen
    private suspend fun pace() {
        val st = io.github.knightofgemini.recompile.data.Store
        val oppActs = s.src.lastOrNull()?.let { s.find(it.uid)?.p }?.let { it != me } ?: (s.current != me)
        val ms = if (oppActs) st.oppPauseMs() else st.fxPauseMs()
        if (ms <= 0L) return
        version++
        delay(ms)
    }

    fun stop() { job?.cancel(); online?.stop() }

    fun answer(a: Any?) { answer?.complete(a) }

    private suspend fun ask(req: Req): Any? {
        version++
        if (req is Req.Reveal && req.player != me) return true
        if (req.player == me && autoMe) {
            pending = req; version++
            delay(1200)
            pending = null
            return withContext(Dispatchers.Default) { Ai.choose(s, req) }
        }
        if (req.player == me) {
            val d = CompletableDeferred<Any?>()
            answer = d
            pending = req
            val a = d.await()
            pending = null
            answer = null
            if (online != null && req !is Req.Reveal) online.send("ANS", encode(req, a))
            return a
        }
        if (online == null) {
            aiReq = req
            // a choice with only one possible answer needs no thinking time
            if (!forced(req)) delay(io.github.knightofgemini.recompile.data.Store.oppThinkMs(req is Req.PlayReq))
            val a = withContext(Dispatchers.Default) { Ai.choose(s, req) }
            aiReq = null
            return a
        }
        waitingRemote = true
        version++
        while (true) {
            val m = online.next()
            if (m.kind == "ANS") {
                waitingRemote = false
                return decode(req, m.data.firstOrNull() ?: "n")
            }
        }
    }

    companion object {
        // true when the request has exactly one possible answer
        fun forced(req: Req): Boolean = when (req) {
            is Req.Card -> !req.optional && req.options.size <= 1
            is Req.Line -> !req.optional && req.options.size <= 1
            is Req.Choice -> req.options.size <= 1
            is Req.Hand -> req.max <= 0 || req.options.size <= req.min
            is Req.PlayReq -> req.plays.isEmpty()
            is Req.Reveal -> true
        }

        fun encode(req: Req, a: Any?): String = when {
            a == null -> "n"
            a is Refresh -> "r"
            a is Play -> "p:${a.uid},${a.line},${if (a.up) 1 else 0}"
            req is Req.Hand -> "l:" + (a as List<*>).joinToString(",")
            req is Req.Choice -> "o:" + req.options.indexOfFirst { it.value == a }
            a is Int -> "i:$a"
            else -> "n"
        }

        fun decode(req: Req, c: String): Any? = when {
            c == "n" -> null
            c == "r" -> Refresh
            c.startsWith("p:") -> c.substring(2).split(",").let { Play(it[0].toInt(), it[1].toInt(), it[2] == "1") }
            c.startsWith("l:") -> c.substring(2).split(",").filter { it.isNotEmpty() }.map { it.toInt() }
            c.startsWith("o:") -> (req as Req.Choice).options.getOrNull(c.substring(2).toInt())?.value
            c.startsWith("i:") -> c.substring(2).toInt()
            else -> null
        }
    }
}
