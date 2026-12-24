package io.github.knightofgemini.recompile.game

import io.github.knightofgemini.recompile.engine.Play
import io.github.knightofgemini.recompile.engine.Refresh
import io.github.knightofgemini.recompile.engine.Req
import io.github.knightofgemini.recompile.engine.S
import java.security.MessageDigest

// A game against the AI, saved as its start (seed, protocols, first player, Control) plus every answer
// given so far by both players, the AI included (the AI uses its own randomness, so its answers must be kept).
// The engine is deterministic: replaying the answers on a new game rebuilds the same game, card by card.
// digest = fingerprint of the state when answer number digestAt was asked: checked during the replay, so a save
// made by a version with different rules is refused instead of giving a different game.
class SavedGame(
    val rules: Int, val build: Int, val seed: Int, val protocols: List<List<String>>, val first: Int, val control: Boolean,
    val me: Int, val names: List<String>, val answers: List<String>, val digestAt: Int, val digest: String,
    val level: String = "normal", // AI level (line 14, added in phase 5; older saves have 13 lines and play Normal)
) {
    fun encode(): String = listOf(
        "recompile-save-1", rules, build, seed, protocols[0].joinToString(","), protocols[1].joinToString(","),
        first, if (control) 1 else 0, me, names.joinToString("|"), digestAt, digest, answers.joinToString(";"), level,
    ).joinToString("\n")

    companion object {
        // Raise when a change to the engine makes old answers mean something else.
        const val RULES = 1

        fun decode(text: String?): SavedGame? = try {
            val f = text!!.split("\n")
            require((f.size == 13 || f.size == 14) && f[0] == "recompile-save-1")
            val pr = listOf(f[4].split(","), f[5].split(","))
            require(pr.all { it.size == 3 })
            SavedGame(f[1].toInt(), f[2].toInt(), f[3].toInt(), pr, f[6].toInt(), f[7] == "1", f[8].toInt(),
                f[9].split("|"), if (f[12].isEmpty()) emptyList() else f[12].split(";"), f[10].toInt(), f[11], f.getOrElse(13) { "normal" })
        } catch (_: Exception) { null }

        fun digest(s: S): String = MessageDigest.getInstance("SHA-256").digest(s.stateKey().toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

        // true if a recorded answer is one the request allows (a save from other rules usually fails here)
        fun valid(req: Req, code: String): Boolean = try {
            val a = GameController.decode(req, code)
            when (req) {
                is Req.Card -> if (a == null) req.optional else a in req.options
                is Req.Line -> if (a == null) req.optional else a in req.options
                is Req.Choice -> code.startsWith("o:") && code.substring(2).toInt() in req.options.indices
                is Req.Hand -> { val l = (a as? List<*>) ?: emptyList<Any>(); l.size in req.min..req.max && l.all { it in req.options } && l.toSet().size == l.size }
                is Req.PlayReq -> when (a) { is Refresh -> req.canRefresh; is Play -> a in req.plays; null -> req.plays.isEmpty() && !req.canRefresh; else -> false }
                is Req.Reveal -> true
            }
        } catch (_: Exception) { false }
    }
}

class RestoreFailed(msg: String) : Exception(msg)

// Feeds the saved answers back to the engine, checking each one and the state fingerprint.
class Replayer(private val answers: List<String>, private val digestAt: Int, private val digest: String?) {
    var index = 0
        private set
    val active get() = index < answers.size

    // the answer to the next request while replaying; Reveal requests are never recorded
    fun next(s: S, req: Req): Any? {
        if (req is Req.Reveal) return true
        check(s, index)
        val code = answers[index]
        if (!SavedGame.valid(req, code)) throw RestoreFailed("answer $index doesn't fit")
        index++
        return GameController.decode(req, code)
    }

    // called at the first request after the last saved answer
    fun finish(s: S) = check(s, index)

    private fun check(s: S, at: Int) {
        if (digest != null && at == digestAt && SavedGame.digest(s) != digest) throw RestoreFailed("state differs at answer $at")
    }
}

// An online game in progress: its room (code, which side created it, the room's message state, see Online.state)
// and the game itself, saved like a game against the AI. Used to rejoin the room and the game after the app was closed.
class SavedOnline(val room: String, val host: Boolean, val roomState: String, val game: SavedGame) {
    fun encode(): String = listOf("recompile-online-1", room, if (host) "1" else "0",
        java.util.Base64.getEncoder().encodeToString(roomState.toByteArray())).joinToString("\n") + "\n" + game.encode()

    companion object {
        fun decode(text: String?): SavedOnline? = try {
            val f = text!!.split("\n", limit = 5)
            require(f.size == 5 && f[0] == "recompile-online-1")
            SavedOnline(f[1], f[2] == "1", String(java.util.Base64.getDecoder().decode(f[3])), SavedGame.decode(f[4])!!)
        } catch (_: Exception) { null }
    }
}
