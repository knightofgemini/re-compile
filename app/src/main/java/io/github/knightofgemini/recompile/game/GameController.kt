package io.github.knightofgemini.recompile.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.knightofgemini.recompile.engine.Ai
import io.github.knightofgemini.recompile.engine.Engine
import io.github.knightofgemini.recompile.engine.Level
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
    // online: how the other phone is doing ("online", "offline 25 s", "left the room") and whether it asked for a rematch
    fun presence(now: Long = System.currentTimeMillis()) = online?.presence(now)
    val peerWantsRematch get() = online?.peerWantsRematch == true
    // a line about the room shown at the end of an online game (rematch asked, waiting…)
    var note by mutableStateOf<String?>(null)
    // why the match was interrupted, in the player's words (null = an unexpected error, see `error`)
    var reason by mutableStateOf<String?>(null)
        private set
    val opp get() = 1 - me
    val outcome get() = Outcome.of(s.winner, me, finished, error)
    // how strong the AI plays (games against the AI)
    var level = Level.NORMAL

    // ---------- saving (games against the AI) ----------
    // Every answer of both players, in order; saved at each request and after each answer.
    private val record = ArrayList<String>()
    private var digestAt = 0
    private var digest = ""
    // called with (answers, digestAt, digest) whenever there is something new to save
    var saver: ((List<String>, Int, String) -> Unit)? = null
    var onFinished: (() -> Unit)? = null
    // set while a saved game is being rebuilt: answers come from the save, without pauses or animations
    private var replayer: Replayer? = null
    var restoreFailed by mutableStateOf<String?>(null)
        private set

    // rebuild a saved game: call before start()
    fun restore(saved: SavedGame) {
        record.clear(); record.addAll(saved.answers)
        digestAt = saved.digestAt; digest = saved.digest
        replayer = Replayer(saved.answers, saved.digestAt, saved.digest)
    }

    private fun save() { saver?.invoke(record.toList(), digestAt, digest) }

    // ---------- replay of the opponent's last turn ----------
    // The game as it was before the first move (every answer is recorded, online games too), so any moment can be
    // rebuilt: a replay controller replays the answers at once up to the turn to show, then plays that turn again
    // on its own copy of the game, with its pauses and animations. The real game is not touched.
    private val initial: S = s.copy()
    private var replayTurn = 0
    private var replayAnswers: List<String> = emptyList()
    private var replayIdx = 0
    var replayStartEv = 0
        private set
    var replayDone by mutableStateOf(false)
        private set
    val isReplay get() = replayTurn > 0

    // a controller that shows the opponent's last turn again (null when there is none to show)
    fun replayOfLastTurn(): GameController? {
        if (isReplay || finished || s.current != me || s.turn < 2) return null
        return GameController(initial.copy(), me, null, false).also { it.replayTurn = s.turn - 1; it.replayAnswers = record.toList() }
    }

    private suspend fun replayAsk(req: Req): Any? {
        if (req is Req.Reveal) return true
        if (replayIdx >= replayAnswers.size) throw ReplayDone()
        val code = replayAnswers[replayIdx++]
        if (s.turn >= replayTurn) {
            if (req.player != me) aiReq = req
            version++
            if (!forced(req)) delay(io.github.knightofgemini.recompile.data.Store.oppThinkMs(req is Req.PlayReq))
            aiReq = null
        }
        return decode(req, code)
    }

    // ---------- pauses ----------
    private var seenEv = 0
    // something that deserves a long pause happened since the last pause (a line compiled, a card deleted, Control)
    private fun bigSince(): Boolean { val r = bigEvents(s.events, seenEv); seenEv = s.evId; return r }

    fun start(scope: CoroutineScope) {
        // a restored game replays at once, before the screen is drawn: nothing suspends until the first live request
        val st = if (replayer != null || isReplay) kotlinx.coroutines.CoroutineStart.UNDISPATCHED else kotlinx.coroutines.CoroutineStart.DEFAULT
        job = scope.launch(Dispatchers.Main, start = st) {
            try {
                if (isReplay) {
                    // the turns before the one to show are played at once; then the table is seen for a moment as it was,
                    // so what happens first (often a compile) is shown with its cards
                    try {
                        Engine(s, ::ask).also { it.onTurn = { if (s.turn == replayTurn) throw ReplayReady() } }.game()
                    } catch (_: ReplayReady) {}
                    replayStartEv = s.evId
                    delay(600)
                }
                Engine(s, ::ask).also {
                    it.pace = ::pace
                    // the replay shows one turn: it ends when the next one begins
                    if (isReplay) it.onTurn = { if (s.turn > replayTurn) throw ReplayDone() }
                }.game()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ReplayDone) {
                replayDone = true
            } catch (e: RestoreFailed) {
                restoreFailed = e.message ?: "restore failed"
            } catch (e: Desync) {
                reason = "The two phones no longer have the same game, so it was stopped. This match doesn't count."
                error = e.message
            } catch (e: Exception) {
                error = e.toString()
            }
            pending = null; aiReq = null
            finished = true
            version++
            if (restoreFailed == null) onFinished?.invoke()
        }
    }

    // a short pause each time a card's text starts, so chains can be followed on screen
    private suspend fun pace() {
        if (replayer != null) return
        if (isReplay && s.turn < replayTurn) return
        val st = io.github.knightofgemini.recompile.data.Store
        val oppActs = s.src.lastOrNull()?.let { s.find(it.uid)?.p }?.let { it != me } ?: (s.current != me)
        val big = bigSince()
        val ms = if (oppActs) st.oppPauseMs() + (if (big) st.bigPauseMs() else 0L) else st.fxPauseMs()
        if (ms <= 0L) return
        version++
        delay(ms)
    }

    // keepOnline: the room goes on (a rematch in the same room)
    fun stop(keepOnline: Boolean = false) { job?.cancel(); if (!keepOnline) online?.stop() }

    fun answer(a: Any?) { answer?.complete(a) }

    private suspend fun ask(req: Req): Any? {
        if (isReplay) return replayAsk(req)
        replayer?.let { r ->
            if (r.active) return r.next(s, req)
            // first request after the saved answers: the state must be the one that was saved
            if (req !is Req.Reveal) { r.finish(s); replayer = null }
        }
        val keep = req !is Req.Reveal
        if (keep && saver != null) { digestAt = record.size; digest = SavedGame.digest(s); save() }
        val a = askLive(req)
        if (keep) { record.add(encode(req, a)); save() }
        return a
    }

    private suspend fun askLive(req: Req): Any? {
        version++
        if (req is Req.Reveal && req.player != me) return true
        if (req.player == me && autoMe) {
            pending = req; version++
            delay(1200)
            pending = null
            return withContext(Dispatchers.Default) { Ai.choose(s, req, level) }
        }
        if (req.player == me) {
            seenEv = s.evId // what happened before your choice was already seen
            val d = CompletableDeferred<Any?>()
            answer = d
            pending = req
            val a = d.await()
            pending = null
            answer = null
            // with a fingerprint of the game as this phone sees it: the other phone checks it is the same
            if (online != null && req !is Req.Reveal) online.send("ANS", encode(req, a), SavedGame.digest(s))
            return a
        }
        if (online == null) {
            aiReq = req
            if (bigSince()) { version++; delay(io.github.knightofgemini.recompile.data.Store.bigPauseMs()) }
            // a choice with only one possible answer needs no thinking time; the AI's own thinking counts in the pause
            val t0 = System.currentTimeMillis()
            val a = withContext(Dispatchers.Default) { Ai.choose(s, req, level) }
            if (!forced(req)) {
                val left = io.github.knightofgemini.recompile.data.Store.oppThinkMs(req is Req.PlayReq) - (System.currentTimeMillis() - t0)
                if (left > 0) delay(left)
            }
            aiReq = null
            return a
        }
        waitingRemote = true
        version++
        while (true) {
            val m = online.next()
            if (m.kind == "ANS") {
                waitingRemote = false
                val code = m.data.firstOrNull() ?: "n"
                val theirs = m.data.getOrNull(1)
                if (theirs != null && theirs != SavedGame.digest(s)) throw Desync("fingerprint ${SavedGame.digest(s)} here, $theirs there, turn ${s.turn}")
                if (!SavedGame.valid(req, code)) throw Desync("the other phone's answer \"$code\" doesn't fit this choice, turn ${s.turn}")
                return decode(req, code)
            }
        }
    }

    companion object {
        // events that get a long pause when the opponent causes them
        val BIG = setOf("compile", "delete", "control")
        fun bigEvents(events: List<io.github.knightofgemini.recompile.engine.Ev>, since: Int) = events.any { it.id > since && it.t in BIG }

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

class ReplayDone : Exception("replay finished")
private class ReplayReady : Exception("the turn to show begins")

// the two phones of an online game don't have the same game any more
class Desync(m: String) : Exception("Out of sync: $m")
