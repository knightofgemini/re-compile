package io.github.knightofgemini.recompile.game

import io.github.knightofgemini.recompile.engine.S

// How long the game waits after each thing that happens, so it is seen before the next one begins. All the timings
// are here: the game (GameController), the card animations (Motion) and the popups (StoryUi) read them, so they
// stay together. Every wait is at least as long as the animation it covers (a test checks it).
object Pace {
    // milliseconds at normal speed, after an opponent's move and after yours; min: never shorter, at any speed
    private class T(val opp: Int, val mine: Int, val min: Int)
    private val T = mapOf(
        "activate" to T(2600, 1300, 600), // a card's text starts (its popup is on screen)
        "play" to T(1900, 1000, 600),     // a card played, with no text to resolve
        "deck" to T(1200, 1000, 600),     // each card an effect puts on the table from the deck
        "card" to T(520, 480, 450),       // each card drawn
        "drawn" to T(600, 300, 150),      // after the last card drawn
        "delete" to T(1800, 1000, 700),
        "flip" to T(1400, 900, 600),
        "shift" to T(1400, 900, 600),
        "return" to T(1500, 900, 700),
        "discard" to T(1300, 800, 500),
        "arrange" to T(1800, 900, 600),   // protocols moved
        "compile" to T(2900, 2650, 2500), // the whole effect, at any speed
        "control" to T(1500, 1200, 800),
        "turn" to T(1300, 1150, 1150),    // the bar with whose turn it is
    )
    val kinds get() = T.keys
    const val CARD_MS = 420 // a drawn card's flight

    private fun factor(speed: String) = when (speed) { "slow" -> 1.4f; "fast" -> 0.55f; else -> 1f }

    fun ms(kind: String, opp: Boolean, speed: String): Long {
        val t = T.getValue(kind)
        return maxOf(((if (opp) t.opp else t.mine) * factor(speed)).toInt(), t.min).toLong()
    }

    // how much slower than their base time the cards move (1 = base)
    fun anim(opp: Boolean, speed: String) = when (speed) {
        "slow" -> if (opp) 2.8f else 1.8f
        "fast" -> if (opp) 1.3f else 1f
        else -> if (opp) 2.2f else 1.3f
    }

    // the opponent chooses: before a play (its turn bar was already waited for) and before any other choice
    fun think(speed: String): Long = when (speed) { "slow" -> 1900L; "fast" -> 650L; else -> 1300L }

    // whose move is happening: the owner of the card whose text is resolving, otherwise the player in turn
    fun oppActs(s: S, me: Int) = (s.src.lastOrNull()?.let { s.find(it.uid)?.p } ?: s.current) != me
}
