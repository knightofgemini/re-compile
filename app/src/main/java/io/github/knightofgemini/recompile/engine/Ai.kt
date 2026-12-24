package io.github.knightofgemini.recompile.engine

import kotlin.random.Random

// How strong the computer opponent plays (Settings / draft setup).
enum class Level(val key: String, val label: String) {
    EASY("easy", "Easy"), NORMAL("normal", "Normal"), HARD("hard", "Hard");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL }
}

// Computer opponent: scores positions and tries each possible play on a copy of the game.
// It plays fair: before thinking it rebuilds the game as it sees it (determinize), with the cards it can't see
// (the opponent's hand, deck and face-down cards, the order of its own deck) dealt again at random from the cards
// that could be there. It thinks over several such guesses and keeps the move that does best on average.
object Ai {
    fun evaluate(s: S, p: Int): Double {
        if (s.winner == p) return 1e6
        if (s.winner == 1 - p) return -1e6
        var score = 0.0
        for (q in 0..1) {
            val sign = if (q == p) 1 else -1
            val me = s.players[q]
            var sc = me.protocols.count { it.compiled } * 70.0
            for (l in 0..2) {
                val tq = s.total(q, l)
                val to = s.total(1 - q, l)
                var v = minOf(tq, 14) * 1.6 + (tq - to).coerceIn(-6, 6)
                if (tq >= 10 && tq > to) v += 25
                if (me.protocols[l].compiled) v *= 0.35
                sc += v
            }
            sc += minOf(me.hand.size, 7) * 1.3
            if (s.control == q) sc += 4
            score += sign * sc
        }
        return score
    }

    private fun noise(amp: Double = 0.6) = (Random.nextDouble() - 0.5) * amp

    // ---------- hidden information ----------
    // The game as player v can know it: the same table, hands and trash, but every card v can't see is replaced by
    // one drawn at random from the cards that could be in its place. v doesn't see the opponent's hand, the
    // opponent's deck, the opponent's face-down cards (players may look at their own), or the order of its own deck.
    // Card uids stay where they are, so any answer chosen on the guess is a legal answer in the real game.
    fun determinize(s: S, v: Int, r: Random = Random): S {
        val t = s.copy()
        val o = 1 - v
        val op = t.players[o]
        val slots = ArrayList<Pair<MutableList<C>, Int>>()
        for (i in op.hand.indices) slots.add(op.hand to i)
        for (i in op.deck.indices) slots.add(op.deck to i)
        for (st in op.lines) for (i in st.indices) if (!st[i].up) slots.add(st to i)
        // sorted first: the guess depends only on which cards are hidden, never on where they really are
        val ids = slots.map { (l, i) -> l[i].id }.sorted().shuffled(r)
        slots.forEachIndexed { k, (l, i) -> val c = l[i]; l[i] = C(c.uid, ids[k], c.owner, c.up) }
        t.players[v].deck.sortBy { it.uid }; t.players[v].deck.shuffle(r)
        t.seed = r.nextInt()
        return t
    }

    // What a card in p's hand is worth keeping: how much its best play improves the position, plus a little for a
    // face-up play (its text does something). Used to decide what to discard.
    fun keepScore(s: S, p: Int, c: C): Double {
        val base = evaluate(s, p)
        var best = -4.0
        for (pl in s.legalPlays(p)) if (pl.uid == c.uid) {
            val v = evaluate(s.afterPlay(p, pl.uid, pl.line, pl.up), p) - base + (if (pl.up) 1.5 else 0.0)
            if (v > best) best = v
        }
        return best
    }

    private fun discards(s: S, req: Req.Hand): List<Int> {
        val p = req.player
        val hand = s.players[p].hand.filter { it.uid in req.options }
        val scored = hand.map { it to keepScore(s, p, it) }.sortedBy { it.second }
        val take = ArrayList<Int>()
        scored.take(req.min).forEach { take.add(it.first.uid) }
        if (req.max <= req.min) return take
        val mean = scored.map { it.second }.average()
        val prompt = req.prompt.lowercase()
        if (req.min == 0 && req.max == 1 && "flip" in prompt) {
            // discard the weakest card only if a flip is worth more than the card
            val worst = scored.first()
            val base = evaluate(s, p)
            var flip = Double.NEGATIVE_INFINITY
            for (u in s.uncovered()) { val t = s.copy(); quickApply(t, "flip", u); flip = maxOf(flip, evaluate(t, p) - base) }
            if (flip > maxOf(worst.second, 0.0) + 1.3) take.add(worst.first.uid)
            return take
        }
        // "discard any, then draw that many plus 1" or "opponent discards that many plus 1": let go of the cards
        // worth less than an average card
        val cap = if ("opponent" in prompt) maxOf(req.min, s.players[1 - p].hand.size - 1) else req.max
        for ((c, v) in scored.drop(req.min)) {
            if (take.size >= minOf(req.max, cap)) break
            if (v < mean - 0.5) take.add(c.uid)
        }
        return take
    }

    private fun quickApply(s: S, action: String, uid: Int, line: Int = -1) {
        val f = s.find(uid) ?: return
        val st = s.players[f.p].lines[f.l]
        when (action) {
            "flip" -> if (f.c.up && f.c.id == "metal-6") st.removeAt(f.i) else f.c.up = !f.c.up
            "delete" -> { st.removeAt(f.i); s.players[f.c.owner].trash.add(f.c) }
            "return" -> { st.removeAt(f.i); s.players[f.c.owner].hand.add(f.c) }
            "shift" -> if (line >= 0) { st.removeAt(f.i); s.players[f.p].lines[line].add(f.c) }
        }
    }

    private fun bestShift(s: S, p: Int, uid: Int): Double {
        val f = s.find(uid) ?: return evaluate(s, p)
        var best = Double.NEGATIVE_INFINITY
        for (l in Engine.others(f.l)) {
            val t = s.copy(); quickApply(t, "shift", uid, l)
            best = maxOf(best, evaluate(t, p))
        }
        return best
    }

    // Fast answers used inside simulations and for every non-play decision.
    suspend fun shallow(s: S, req: Req, amp: Double = 0.6): Any? {
        val p = req.player
        when (req) {
            is Req.Card -> {
                var best = if (req.optional) evaluate(s, p) + 0.1 else Double.NEGATIVE_INFINITY
                var pick: Int? = if (req.optional) null else req.options[0]
                for (u in req.options) {
                    var v = if (req.action == "shift") bestShift(s, p, u) else { val t = s.copy(); quickApply(t, req.action, u); evaluate(t, p) }
                    v += noise(amp)
                    if (v > best) { best = v; pick = u }
                }
                return pick
            }
            is Req.Line -> {
                val pv = req.preview
                if (pv?.op == "compile") {
                    var bv = -1e9; var pick = req.options[0]
                    for (l in req.options) {
                        val v = s.total(1 - p, l) + (if (s.players[p].protocols[l].compiled) -20.0 else 0.0)
                        if (v > bv) { bv = v; pick = l }
                    }
                    return pick
                }
                var best = if (req.optional) evaluate(s, p) + 0.5 else Double.NEGATIVE_INFINITY
                var pick: Int? = if (req.optional) null else req.options.random()
                for (l in req.options) {
                    val t = s.copy(); t.silent = true
                    when (pv?.op) {
                        "shift" -> quickApply(t, "shift", pv.uid, l)
                        // uncovered cards may resolve their text: answered quickly, a move that can't be
                        // worked out is skipped (it used to stop the game)
                        "remove" -> try {
                            var g = 0
                            Engine(t) { r -> if (++g > 60) throw IllegalStateException("runaway"); shallow(t, r, amp) }.removeWhere(l, pv.where, pv.dest)
                        } catch (x: Exception) { continue }
                        "shiftFD" -> for (q in 0..1) {
                            val m = t.players[q].lines[pv.from].filter { !it.up }
                            t.players[q].lines[pv.from].removeAll { !it.up }
                            t.players[q].lines[l].addAll(m)
                        }
                        else -> continue
                    }
                    val v = evaluate(t, p) + noise(amp)
                    if (v > best) { best = v; pick = l }
                }
                return pick
            }
            is Req.Choice -> {
                val pv = req.preview
                when (pv?.op) {
                    "arrange" -> {
                        var best = Double.NEGATIVE_INFINITY; var pick = req.options[0].value
                        for (o in req.options) {
                            val t = s.copy()
                            @Suppress("UNCHECKED_CAST")
                            Engine(t) { null }.applyArrangement(pv.target, o.value as List<String>)
                            val v = evaluate(t, p) + noise(amp)
                            if (v > best) { best = v; pick = o.value }
                        }
                        return pick
                    }
                    "control" -> {
                        var best = evaluate(s, p) + 2; var pick = -1
                        for (tgt in listOf(p, 1 - p)) for (o in Engine.perms(s.players[tgt].protocols.map { it.name })) {
                            val t = s.copy(); Engine(t) { null }.applyArrangement(tgt, o)
                            val v = evaluate(t, p)
                            if (v > best) { best = v; pick = tgt }
                        }
                        return pick
                    }
                    "light2" -> {
                        if (s.find(pv.uid) == null) return "none"
                        val t = s.copy(); quickApply(t, "flip", pv.uid)
                        val vf = evaluate(t, p); val vs = bestShift(s, p, pv.uid); val vn = evaluate(s, p)
                        return if (vf >= vs && vf >= vn) "flip" else if (vs >= vn) "shift" else "none"
                    }
                }
                return req.options[minOf(req.prefer, req.options.size - 1)].value
            }
            is Req.Hand -> return discards(s, req)
            is Req.PlayReq -> {
                if (req.plays.isEmpty()) return if (req.canRefresh) Refresh else null
                var best: Play? = null; var bv = Double.NEGATIVE_INFINITY
                for (pl in req.plays) {
                    val t = s.copy()
                    val c = t.players[p].hand.first { it.uid == pl.uid }
                    t.players[p].hand.remove(c); c.up = pl.up
                    t.players[p].lines[pl.line].add(c)
                    val v = evaluate(t, p) + noise(amp)
                    if (v > bv) { bv = v; best = pl }
                }
                return best
            }
            is Req.Reveal -> return true
        }
    }

    // Plays action a for p on a copy of the (already guessed) game g and scores the result.
    // main: the turn's own play. look: how far it looks for a main play:
    //   0 = just after the play (a compile the opponent could make next is counted as a loss)
    //   1 = to the end of the opponent's next turn, the opponent playing its quickest answers
    //   2 = the same, but the opponent picks its play by looking at each one (look 0)
    private suspend fun simulate(g: S, p: Int, a: Any, main: Boolean, look: Int): Double {
        val t = g.copy()
        t.silent = true
        var guard = 0
        val o = 1 - p
        val e = Engine(t) { r ->
            if (++guard > 600) throw IllegalStateException("runaway")
            if (look >= 2 && r is Req.PlayReq && r.main && r.player == o) bestPlay(t, r, 0) else shallow(t, r)
        }
        try {
            if (a is Refresh) { if (t.control == p) e.useControl(p); e.refresh(p) }
            else if (a is Play) e.playCard(p, a.uid, a.line, a.up)
            if (!main || t.winner != null) return evaluate(t, p)
            if (look >= 1) {
                e.endTurn(p)
                if (t.winner == null) e.turn()
                return evaluate(t, p)
            }
            val canCompile = t.noCompileTurn[o] != t.turn + 1 && t.compilable(o).isNotEmpty()
            if (canCompile) return evaluate(t, p) - 6 - compileLoss(t, p, o)
        } catch (x: Exception) { return Double.NEGATIVE_INFINITY }
        return evaluate(t, p)
    }

    // the best action of a PlayReq on one guess, looking `look` far
    private suspend fun bestPlay(g: S, req: Req.PlayReq, look: Int): Any? {
        val opts = ArrayList<Any>(req.plays)
        if (req.canRefresh) opts.add(Refresh)
        if (opts.size <= 1) return opts.firstOrNull()
        var best: Any = opts[0]; var bv = Double.NEGATIVE_INFINITY
        for (a in opts) { val v = simulate(g, req.player, a, req.main, look) + noise(); if (v > bv) { bv = v; best = a } }
        return best
    }

    // How much p loses if o compiles at the start of its turn (o picks the line that hurts p most): the line is
    // cleared on both sides and o's protocol is compiled.
    fun compileLoss(s: S, p: Int, o: Int): Double {
        val now = evaluate(s, p)
        var worst = 0.0
        for (l in s.compilable(o)) {
            val t = s.copy()
            for (q in 0..1) t.players[q].lines[l].clear()
            if (t.players[o].protocols[l].compiled) t.players[o].hand.add(C(-1, t.players[o].hand.firstOrNull()?.id ?: "fire-0", o))
            else t.players[o].protocols[l].compiled = true
            if (t.players[o].protocols.all { it.compiled }) return 1e6
            worst = maxOf(worst, now - evaluate(t, p))
        }
        return worst
    }

    // Levels, measured in simulated games against the AI of build 66 (which saw hidden cards): Easy wins about 1 in 3,
    // Normal about 65%, Hard about 70% (and 55% against Normal).
    // guesses of the hidden cards per decision, how far it looks (see simulate), how much chance in its choices
    private fun samples(level: Level) = when (level) { Level.EASY -> 1; Level.NORMAL -> 3; Level.HARD -> 4 }
    private fun look(level: Level) = when (level) { Level.EASY -> 0; Level.NORMAL -> 1; Level.HARD -> 2 }
    private fun chance(level: Level) = if (level == Level.EASY) 15.0 else 0.6

    suspend fun choose(s: S, req: Req, level: Level = Level.NORMAL): Any? {
        val p = req.player
        if (req is Req.PlayReq) {
            val opts = ArrayList<Any>(req.plays)
            if (req.canRefresh) opts.add(Refresh)
            if (opts.isEmpty()) return null
            if (opts.size == 1) return opts[0]
            val sum = DoubleArray(opts.size)
            repeat(samples(level)) {
                val g = determinize(s, p)
                opts.forEachIndexed { i, a -> sum[i] += simulate(g, p, a, req.main, look(level)) }
            }
            var best: Any = opts[0]; var bv = Double.NEGATIVE_INFINITY
            opts.forEachIndexed { i, a -> val v = sum[i] / samples(level) + noise(chance(level)); if (v > bv) { bv = v; best = a } }
            return best
        }
        if (level == Level.EASY) return shallow(determinize(s, p), req, amp = chance(level))
        if (req is Req.Card || req is Req.Line || req is Req.Choice) {
            // the answer most guesses agree on
            val votes = LinkedHashMap<Any?, Int>()
            repeat(samples(level) - 1) { val a = shallow(determinize(s, p), req); votes[a] = (votes[a] ?: 0) + 1 }
            return votes.maxByOrNull { it.value }!!.key
        }
        return shallow(determinize(s, p), req)
    }

    // ---------- draft ----------
    // How often each protocol won in 8000 games between two Normal AIs with random protocols (%, about 4000 games
    // each), measured with the app's engine (2026-12-24). It says what the AI plays well, not a ranking for people.
    // Easy picks at random, Normal the best free protocol with a little chance, Hard always the best.
    val RATING = mapOf(
        "Fire" to 62.0, "Water" to 58.1, "Death" to 54.9, "Darkness" to 53.6, "Psychic" to 51.5, "Life" to 49.2,
        "Plague" to 48.6, "Gravity" to 47.7, "Light" to 45.7, "Spirit" to 45.5, "Speed" to 41.9, "Metal" to 40.8,
    )

    fun draftPick(free: List<String>, level: Level, r: Random = Random): String = when (level) {
        Level.EASY -> free.random(r)
        Level.NORMAL -> free.maxBy { (RATING[it] ?: 50.0) + r.nextDouble() * 3.0 }
        Level.HARD -> free.maxBy { RATING[it] ?: 50.0 }
    }

    // Random answers, used by the tests.
    fun random(s: S, req: Req, r: Random = Random): Any? = when (req) {
        is Req.Card -> if (req.optional && r.nextDouble() < 0.3) null else req.options.random(r)
        is Req.Line -> if (req.optional && r.nextDouble() < 0.3) null else req.options.random(r)
        is Req.Choice -> req.options.random(r).value
        is Req.Hand -> { val n = req.min + r.nextInt(req.max - req.min + 1); req.options.shuffled(r).take(n) }
        is Req.PlayReq -> if (req.canRefresh && (req.plays.isEmpty() || r.nextDouble() < 0.2)) Refresh else req.plays.random(r)
        is Req.Reveal -> true
    }
}
