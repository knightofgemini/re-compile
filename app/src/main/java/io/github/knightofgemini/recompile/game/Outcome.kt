package io.github.knightofgemini.recompile.game

// How a finished game ended, seen from one player. A game stopped by an error has no winner and
// must never read as a defeat.
enum class Outcome { WIN, LOSS, DRAW, INTERRUPTED, PLAYING;
    companion object {
        fun of(winner: Int?, me: Int, finished: Boolean, error: String?): Outcome = when {
            error != null -> INTERRUPTED
            winner == null -> if (finished) INTERRUPTED else PLAYING
            winner == -1 -> DRAW
            winner == me -> WIN
            else -> LOSS
        }
    }
}
