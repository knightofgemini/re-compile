package io.github.knightofgemini.recompile.engine

import kotlin.random.Random

// The computer opponent as it was up to build 66 (it looked at hidden cards in its simulations).
// Kept only for the tests: the current AI must win at least half of its games against it.
object LegacyAi {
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

    private fun noise() = (Random.nextDouble() - 0.5) * 0.6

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
    suspend fun shallow(s: S, req: Req): Any? {
        val p = req.player
        when (req) {
            is Req.Card -> {
                var best = if (req.optional) evaluate(s, p) + 0.1 else Double.NEGATIVE_INFINITY
                var pick: Int? = if (req.optional) null else req.options[0]
                for (u in req.options) {
                    var v = if (req.action == "shift") bestShift(s, p, u) else { val t = s.copy(); quickApply(t, req.action, u); evaluate(t, p) }
                    v += noise()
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
                        // (the only change: this used to throw when an uncovered card asked something)
                        "remove" -> try { Engine(t) { null }.removeWhere(l, pv.where, pv.dest) } catch (x: Exception) { continue }
                        "shiftFD" -> for (q in 0..1) {
                            val m = t.players[q].lines[pv.from].filter { !it.up }
                            t.players[q].lines[pv.from].removeAll { !it.up }
                            t.players[q].lines[l].addAll(m)
                        }
                        else -> continue
                    }
                    val v = evaluate(t, p) + noise()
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
                            val v = evaluate(t, p) + noise()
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
            is Req.Hand -> {
                val hand = s.players[p].hand.filter { it.uid in req.options }.sortedBy { it.def.value }
                var n = req.min
                if (req.min == 0 && hand.size >= 2) n = 1
                return hand.take(maxOf(n, req.min)).map { it.uid }
            }
            is Req.PlayReq -> {
                if (req.plays.isEmpty()) return if (req.canRefresh) Refresh else null
                var best: Play? = null; var bv = Double.NEGATIVE_INFINITY
                for (pl in req.plays) {
                    val t = s.copy()
                    val c = t.players[p].hand.first { it.uid == pl.uid }
                    t.players[p].hand.remove(c); c.up = pl.up
                    t.players[p].lines[pl.line].add(c)
                    val v = evaluate(t, p) + noise()
                    if (v > bv) { bv = v; best = pl }
                }
                return best
            }
            is Req.Reveal -> return true
        }
    }

    private suspend fun simulate(s: S, p: Int, a: Any, main: Boolean): Double {
        val t = s.copy()
        t.silent = true
        t.seed = Random.nextInt()
        var guard = 0
        val e = Engine(t) { r -> if (++guard > 400) throw IllegalStateException("runaway"); shallow(t, r) }
        try {
            if (a is Refresh) { if (t.control == p) e.useControl(p); e.refresh(p) }
            else if (a is Play) e.playCard(p, a.uid, a.line, a.up)
        } catch (x: Exception) { return Double.NEGATIVE_INFINITY }
        var v = evaluate(t, p)
        if (main) { val o = 1 - p; if (t.noCompileTurn[o] != t.turn + 1 && t.compilable(o).isNotEmpty()) v -= 18 }
        return v
    }

    suspend fun choose(s: S, req: Req): Any? {
        if (req is Req.PlayReq) {
            val opts = ArrayList<Any>(req.plays)
            if (req.canRefresh) opts.add(Refresh)
            if (opts.isEmpty()) return null
            var best: Any = opts[0]; var bv = Double.NEGATIVE_INFINITY
            for (a in opts) {
                var v = 0.0
                repeat(2) { v += simulate(s, req.player, a, req.main) }
                v = v / 2 + noise()
                if (v > bv) { bv = v; best = a }
            }
            return best
        }
        return shallow(s, req)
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
