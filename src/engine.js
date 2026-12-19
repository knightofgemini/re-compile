// Compile engine: rules, card effects (as generators) and AI.
(function (root) {
  "use strict";
  const CARDS = root.COMPILE_CARDS;
  const DEF = {};
  for (const c of CARDS) DEF[c.id] = c;
  const PROTOCOLS = [...new Set(CARDS.map((c) => c.protocol))];

  // ---------- utilities ----------
  function rnd(s) {
    let t = (s.seed = (s.seed + 0x6d2b79f5) | 0);
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  }
  function shuffle(s, a) {
    for (let i = a.length - 1; i > 0; i--) {
      const j = Math.floor(rnd(s) * (i + 1));
      [a[i], a[j]] = [a[j], a[i]];
    }
    return a;
  }
  const clone = (s) => JSON.parse(JSON.stringify(s));
  const name = (id) => DEF[id].protocol + " " + DEF[id].value;
  const PN = ["You", "Opponent"];
  function who(s, p) {
    return s.names ? s.names[p] : PN[p];
  }
  function emit(s, ev) {
    if (s.silent) return;
    if (!s.events) s.events = [];
    s.evId = (s.evId || 0) + 1;
    ev.id = s.evId;
    s.events.push(ev);
    if (s.events.length > 120) s.events.shift();
  }
  function* withSource(s, uid, zone, gen) {
    if (!s.src) s.src = [];
    s.src.push({ uid, zone });
    emit(s, { t: "activate", uid, zone });
    try {
      yield* gen;
    } finally {
      s.src.pop();
    }
  }
  function src(s) {
    return s.src && s.src.length ? s.src[s.src.length - 1] : null;
  }
  function log(s, msg) {
    if (s.silent) return;
    s.log.push(msg);
    if (s.log.length > 300) s.log.shift();
  }

  // ---------- setup ----------
  function newGame(opts) {
    const s = {
      seed: opts.seed >>> 0 || 1,
      uid: 1,
      current: opts.first || 0,
      control: null,
      noCompile: [false, false],
      winner: null,
      turn: 1,
      log: [],
      names: opts.names || ["You", "AI"],
      rules: { control: opts.control !== false },
      players: [],
    };
    for (let p = 0; p < 2; p++) {
      const protos = opts.protocols[p];
      const deck = [];
      for (const pr of protos)
        for (const c of CARDS)
          if (c.protocol === pr) deck.push({ uid: s.uid++, id: c.id, owner: p, up: false });
      shuffle(s, deck);
      s.players.push({
        protocols: protos.map((n) => ({ name: n, compiled: false })),
        deck,
        hand: [],
        trash: [],
        lines: [[], [], []],
      });
    }
    for (let p = 0; p < 2; p++) for (let i = 0; i < 5; i++) s.players[p].hand.push(s.players[p].deck.pop());
    log(s, "Game started. " + who(s, s.current) + " goes first.");
    return s;
  }

  // ---------- queries ----------
  function find(s, uid) {
    for (let p = 0; p < 2; p++)
      for (let l = 0; l < 3; l++) {
        const st = s.players[p].lines[l];
        for (let i = 0; i < st.length; i++)
          if (st[i].uid === uid) return { p, l, i, c: st[i], covered: i < st.length - 1 };
      }
    return null;
  }
  function field(s) {
    const out = [];
    for (let p = 0; p < 2; p++)
      for (let l = 0; l < 3; l++) {
        const st = s.players[p].lines[l];
        for (let i = 0; i < st.length; i++) out.push({ p, l, i, c: st[i], covered: i < st.length - 1 });
      }
    return out;
  }
  const U = (s, pred) => field(s).filter((e) => !e.covered && (!pred || pred(e))).map((e) => e.c.uid);
  const ALL = (s, pred) => field(s).filter((e) => !pred || pred(e)).map((e) => e.c.uid);
  const hasUp = (s, p, id, l) =>
    s.players[p].lines.some((st, li) => (l == null || li === l) && st.some((c) => c.up && c.id === id));
  const topOf = (s, p, l) => {
    const st = s.players[p].lines[l];
    return st.length ? st[st.length - 1] : null;
  };
  function cardValue(s, p, l, c) {
    if (c.up) return DEF[c.id].value;
    return s.players[p].lines[l].some((x) => x.up && x.id === "darkness-2") ? 4 : 2;
  }
  function total(s, p, l) {
    let t = 0;
    for (const c of s.players[p].lines[l]) t += cardValue(s, p, l, c);
    for (const c of s.players[1 - p].lines[l]) if (c.up && c.id === "metal-0") t -= 2;
    return Math.max(0, t);
  }
  const protoAt = (s, p, l) => s.players[p].protocols[l].name;
  function valueOfUid(s, uid) {
    const f = find(s, uid);
    return f ? cardValue(s, f.p, f.l, f.c) : 0;
  }

  function legalPlays(s, p, opt = {}) {
    const o = 1 - p;
    const plays = [];
    const psychicLock = hasUp(s, o, "psychic-1");
    const anyLine = hasUp(s, p, "spirit-1");
    for (const c of s.players[p].hand) {
      for (let l = 0; l < 3; l++) {
        if (opt.excludeLine === l) continue;
        const ot = topOf(s, o, l);
        if (ot && ot.up && ot.id === "plague-0") continue;
        const pr = DEF[c.id].protocol;
        if (!psychicLock && !opt.faceDownOnly && (anyLine || pr === protoAt(s, p, l) || pr === protoAt(s, o, l)))
          plays.push({ uid: c.uid, line: l, up: true });
        if (!hasUp(s, o, "metal-2", l)) plays.push({ uid: c.uid, line: l, up: false });
      }
    }
    return plays;
  }

  function compilable(s, p) {
    const out = [];
    for (let l = 0; l < 3; l++) {
      const t = total(s, p, l);
      if (t >= 10 && t > total(s, 1 - p, l)) out.push(l);
    }
    return out;
  }

  // ---------- requests ----------
  function* pickCard(s, chooser, prompt, uids, opt = {}) {
    if (!uids.length) return null;
    if (uids.length === 1 && !opt.optional) return uids[0];
    return yield { type: "card", player: chooser, prompt, options: uids, optional: !!opt.optional, action: opt.action || "other", source: src(s) };
  }
  function* pickLine(s, chooser, prompt, lines, opt = {}) {
    if (!lines.length) return null;
    if (lines.length === 1 && !opt.optional) return lines[0];
    return yield { type: "line", player: chooser, prompt, options: lines, optional: !!opt.optional, preview: opt.preview || null, source: src(s) };
  }
  function* pickChoice(s, chooser, prompt, options, opt = {}) {
    return yield { type: "choice", player: chooser, prompt, options, preview: opt.preview || null, prefer: opt.prefer || 0, source: src(s) };
  }
  function* yesNo(s, chooser, prompt, prefer = 0) {
    return yield* pickChoice(s, chooser, prompt, [{ label: "Yes", value: true }, { label: "No", value: false }], { prefer });
  }
  function* pickHand(s, chooser, prompt, min, max) {
    const hand = s.players[chooser].hand;
    if (!hand.length) return [];
    min = Math.min(min, hand.length);
    max = Math.min(max, hand.length);
    if (max <= 0) return [];
    if (min === max && min === hand.length) return hand.map((c) => c.uid);
    return yield { type: "hand", player: chooser, prompt, options: hand.map((c) => c.uid), min, max, source: src(s) };
  }

  // ---------- primitives ----------
  function take(s, uid) {
    const f = find(s, uid);
    if (!f) return null;
    const st = s.players[f.p].lines[f.l];
    st.splice(f.i, 1);
    return { c: f.c, p: f.p, l: f.l, wasTop: !f.covered };
  }
  function* afterUncover(s, p, l) {
    const t = topOf(s, p, l);
    if (t && t.up) yield* resolveMiddle(s, t.uid);
  }
  function* deleteCard(s, uid) {
    const r = take(s, uid);
    if (!r) return;
    r.c.up = false;
    s.players[r.c.owner].trash.push(r.c);
    emit(s, { t: "delete", p: r.p, l: r.l, id: r.c.id });
    log(s, "Deleted " + name(r.c.id) + ".");
    if (r.wasTop) yield* afterUncover(s, r.p, r.l);
  }
  function* returnCard(s, uid) {
    const r = take(s, uid);
    if (!r) return;
    r.c.up = false;
    s.players[r.c.owner].hand.push(r.c);
    emit(s, { t: "return", p: r.p, l: r.l, uid: r.c.uid });
    log(s, "Returned " + name(r.c.id) + " to " + who(s, r.c.owner) + "'s hand.");
    if (r.wasTop) yield* afterUncover(s, r.p, r.l);
  }
  function* flipCard(s, uid) {
    const f = find(s, uid);
    if (!f) return;
    if (f.c.up && f.c.id === "metal-6") {
      log(s, "Metal 6 would be flipped, so it is deleted.");
      yield* deleteCard(s, uid);
      return;
    }
    f.c.up = !f.c.up;
    emit(s, { t: "flip", uid });
    log(s, "Flipped " + (f.c.up ? name(f.c.id) + " face-up" : "a card face-down") + ".");
    if (f.c.up && !f.covered) yield* resolveMiddle(s, uid);
  }
  function* onCovered(s, uid) {
    const f0 = find(s, uid);
    if (!f0 || !f0.c.up || !["metal-6", "life-0", "fire-0", "life-3"].includes(f0.c.id)) return;
    yield* withSource(s, uid, f0.c.id === "metal-6" ? "top" : "bottom", onCoveredInner(s, uid));
  }
  function* onCoveredInner(s, uid) {
    const f = find(s, uid);
    if (!f || !f.c.up) return;
    const id = f.c.id;
    if (id === "metal-6" || id === "life-0") {
      log(s, name(id) + " is about to be covered and is deleted.");
      yield* deleteCard(s, uid);
    } else if (id === "fire-0") {
      log(s, "Fire 0 is about to be covered.");
      yield* drawCards(s, f.p, 1);
      const t = yield* pickCard(s, f.p, "Fire 0: flip 1 other card", U(s, (e) => e.c.uid !== uid), { action: "flip" });
      if (t) yield* flipCard(s, t);
    } else if (id === "life-3") {
      log(s, "Life 3 is about to be covered.");
      const g = find(s, uid);
      if (!g) return;
      const l = yield* pickLine(s, f.p, "Life 3: play the top card of your deck face-down in another line", [0, 1, 2].filter((x) => x !== g.l));
      if (l != null) yield* playTopFD(s, f.p, l);
    }
  }
  function* placeCard(s, p, l, c) {
    const t = topOf(s, p, l);
    if (!s.limbo) s.limbo = [];
    if (!s.limbo.includes(c)) s.limbo.push(c);
    if (t) yield* onCovered(s, t.uid);
    s.limbo = s.limbo.filter((x) => x.uid !== c.uid);
    s.players[p].lines[l].push(c);
  }
  function refill(s, p) {
    const pl = s.players[p];
    if (!pl.deck.length && pl.trash.length) {
      pl.deck = shuffle(s, pl.trash.map((c) => ((c.up = false), c)));
      pl.trash = [];
      log(s, who(s, p) + " shuffled the trash into a new deck.");
    }
    return pl.deck.length > 0;
  }
  function* drawCards(s, p, n) {
    let k = 0;
    for (let i = 0; i < n; i++) {
      if (!refill(s, p)) break;
      s.players[p].hand.push(s.players[p].deck.pop());
      k++;
    }
    if (k) emit(s, { t: "draw", p, n: k });
    if (k) log(s, who(s, p) + " drew " + k + (k === 1 ? " card." : " cards."));
    if (k) yield* afterDraw(s, p);
    return k;
  }
  function* afterDraw(s, p) {
    if (s._afterDraw) return;
    const sp = ALL(s, (e) => e.p === p && e.c.up && e.c.id === "spirit-3");
    if (!sp.length) return;
    s._afterDraw = true;
    try {
      for (const uid of sp) {
        const f = find(s, uid);
        if (!f || !f.c.up) continue;
        const l = yield* pickLine(s, p, "Spirit 3: shift it to another line?", [0, 1, 2].filter((x) => x !== f.l), {
          optional: true,
          preview: { op: "shift", uid },
        });
        if (l != null) yield* withSource(s, uid, "top", shiftCard(s, uid, l));
      }
    } finally {
      s._afterDraw = false;
    }
  }
  function* discardCards(s, p, min, max, prompt) {
    const uids = yield* pickHand(s, p, prompt, min, max);
    if (!uids || !uids.length) return 0;
    const pl = s.players[p];
    for (const uid of uids) {
      const i = pl.hand.findIndex((c) => c.uid === uid);
      if (i < 0) continue;
      const [c] = pl.hand.splice(i, 1);
      s.players[c.owner].trash.push(c);
      log(s, who(s, p) + " discarded " + name(c.id) + ".");
    }
    emit(s, { t: "discard", p, n: uids.length });
    const o = 1 - p;
    for (const uid of ALL(s, (e) => e.p === o && e.c.up && e.c.id === "plague-1")) {
      if (find(s, uid)) yield* withSource(s, uid, "top", drawCards(s, o, 1));
    }
    return uids.length;
  }
  function* shiftCard(s, uid, toLine) {
    const r = take(s, uid);
    if (!r) return;
    log(s, "Shifted " + (r.c.up ? name(r.c.id) : "a face-down card") + " to line " + (toLine + 1) + ".");
    yield* placeCard(s, r.p, toLine, r.c);
    emit(s, { t: "shift", uid });
    if (r.wasTop) yield* afterUncover(s, r.p, r.l);
  }
  function* shiftTo(s, chooser, uid, prompt) {
    const f = find(s, uid);
    if (!f) return;
    const l = yield* pickLine(s, chooser, prompt || "Shift to which line?", [0, 1, 2].filter((x) => x !== f.l), {
      preview: { op: "shift", uid },
    });
    if (l != null) yield* shiftCard(s, uid, l);
  }
  function* playTopFD(s, p, l) {
    if (!refill(s, p)) return;
    const c = s.players[p].deck.pop();
    c.up = false;
    log(s, who(s, p) + " played the top card of the deck face-down in line " + (l + 1) + ".");
    yield* placeCard(s, p, l, c);
    emit(s, { t: "play", uid: c.uid });
  }
  function* playCard(s, p, uid, l, up) {
    const pl = s.players[p];
    const i = pl.hand.findIndex((c) => c.uid === uid);
    if (i < 0) return;
    const [c] = pl.hand.splice(i, 1);
    c.up = !!up;
    log(s, who(s, p) + " played " + (up ? name(c.id) : "a card face-down") + " in line " + (l + 1) + ".");
    yield* placeCard(s, p, l, c);
    emit(s, { t: "play", uid: c.uid, p });
    if (up && find(s, uid) && !find(s, uid).covered) yield* resolveMiddle(s, uid);
  }
  function* removeWhere(s, l, where, dest) {
    const tops = [0, 1].map((q) => (topOf(s, q, l) || {}).uid);
    const victims = field(s)
      .filter((e) => e.l === l)
      .filter((e) => {
        const v = cardValue(s, e.p, e.l, e.c);
        return where === "all" || (where === "v12" && (v === 1 || v === 2)) || (where === "v2" && v === 2);
      })
      .map((e) => e.c.uid);
    for (const uid of victims) {
      const r = take(s, uid);
      r.c.up = false;
      if (dest === "hand") s.players[r.c.owner].hand.push(r.c);
      else s.players[r.c.owner].trash.push(r.c);
    }
    if (victims.length) emit(s, { t: dest === "hand" ? "return" : "delete", l, p: -1 });
    if (victims.length) log(s, (dest === "hand" ? "Returned " : "Deleted ") + victims.length + " card(s) in line " + (l + 1) + ".");
    for (let q = 0; q < 2; q++) {
      const t = topOf(s, q, l);
      if (t && t.uid !== tops[q] && t.up) yield* resolveMiddle(s, t.uid);
    }
  }
  function* refresh(s, p) {
    const n = 5 - s.players[p].hand.length;
    log(s, who(s, p) + " refreshed.");
    if (n > 0) yield* drawCards(s, p, n);
  }
  function perms(a) {
    if (a.length <= 1) return [a];
    const out = [];
    a.forEach((x, i) => perms(a.slice(0, i).concat(a.slice(i + 1))).forEach((r) => out.push([x].concat(r))));
    return out;
  }
  function applyArrangement(s, target, order) {
    const pr = s.players[target].protocols;
    s.players[target].protocols = order.map((n) => pr.find((x) => x.name === n));
  }
  function* rearrange(s, chooser, target, swapOnly) {
    const cur = s.players[target].protocols.map((x) => x.name);
    let opts = perms(cur);
    if (swapOnly) opts = opts.filter((o) => o.filter((n, i) => n !== cur[i]).length === 2);
    const order = yield* pickChoice(
      s,
      chooser,
      (swapOnly ? "Swap 2 protocols of " : "Rearrange the protocols of ") + (target === chooser ? "yours" : who(s, target)),
      opts.map((o) => ({ label: o.join(" · "), value: o })),
      { preview: { op: "arrange", target } }
    );
    if (order) {
      applyArrangement(s, target, order);
      log(s, who(s, target) + "'s protocols are now " + order.join(", ") + ".");
    }
  }
  function* useControl(s, p) {
    s.control = null;
    const t = yield* pickChoice(s, p, "Control: rearrange protocols?", [
      { label: "Rearrange my protocols", value: p },
      { label: "Rearrange opponent's protocols", value: 1 - p },
      { label: "Don't rearrange", value: -1 },
    ], { preview: { op: "control" }, prefer: 2 });
    if (t != null && t >= 0) yield* rearrange(s, p, t, false);
  }

  function* resolveMiddle(s, uid) {
    const f = find(s, uid);
    if (!f || !f.c.up) return;
    const fx = FX[f.c.id];
    if (!fx || !fx.middle) return;
    s._depth = (s._depth || 0) + 1;
    try {
      if (s._depth > 25) {
        log(s, "Effect chain too long: " + name(f.c.id) + " is skipped.");
        return;
      }
      log(s, name(f.c.id) + " activates.");
      yield* withSource(s, uid, "middle", fx.middle(ctx(s, f)));
    } finally {
      s._depth--;
    }
  }
  function ctx(s, f) {
    const uid = f.c.uid;
    let last = f.l;
    return {
      s,
      p: f.p,
      o: 1 - f.p,
      uid,
      L() {
        const g = find(s, uid);
        if (g) last = g.l;
        return last;
      },
    };
  }
  const others = (l) => [0, 1, 2].filter((x) => x !== l);
  const discard1 = {
    *middle(c) {
      yield* discardCards(c.s, c.p, 1, 1, "Discard 1 card");
    },
  };

  // ---------- card effects ----------
  const FX = {
    "darkness-0": {
      *middle({ s, p, o }) {
        yield* drawCards(s, p, 3);
        const u = yield* pickCard(s, p, "Shift 1 of your opponent's covered cards", ALL(s, (e) => e.p === o && e.covered), { action: "shift" });
        if (u) yield* shiftTo(s, p, u);
      },
    },
    "darkness-1": {
      *middle({ s, p, o }) {
        const u = yield* pickCard(s, p, "Flip 1 of your opponent's cards", U(s, (e) => e.p === o), { action: "flip" });
        if (!u) return;
        yield* flipCard(s, u);
        if (find(s, u) && (yield* yesNo(s, p, "Shift that card?"))) yield* shiftTo(s, p, u);
      },
    },
    "darkness-2": {
      *middle({ s, p, L }) {
        const l = L();
        const u = yield* pickCard(s, p, "You may flip 1 covered card in this line", ALL(s, (e) => e.l === l && e.covered), { optional: true, action: "flip" });
        if (u) yield* flipCard(s, u);
      },
    },
    "darkness-3": {
      *middle({ s, p, L }) {
        const plays = legalPlays(s, p, { faceDownOnly: true, excludeLine: L() });
        if (!plays.length) return;
        const a = yield { type: "play", player: p, prompt: "Play 1 card face-down in another line", plays, canRefresh: false };
        if (a && a.uid) yield* playCard(s, p, a.uid, a.line, false);
      },
    },
    "darkness-4": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Shift 1 face-down card", U(s, (e) => !e.c.up), { action: "shift" });
        if (u) yield* shiftTo(s, p, u);
      },
    },
    "darkness-5": discard1,
    "death-0": {
      *middle({ s, p, uid, L }) {
        for (const l of others(L())) {
          const u = yield* pickCard(s, p, "Delete 1 card in line " + (l + 1), U(s, (e) => e.l === l && e.c.uid !== uid), { action: "delete" });
          if (u) yield* deleteCard(s, u);
        }
      },
    },
    "death-1": {
      *start({ s, p, uid }) {
        if (!(yield* yesNo(s, p, "Death 1: draw 1 card, delete 1 other card, then delete Death 1?", 1))) return;
        yield* drawCards(s, p, 1);
        const u = yield* pickCard(s, p, "Delete 1 other card", U(s, (e) => e.c.uid !== uid), { action: "delete" });
        if (u) yield* deleteCard(s, u);
        yield* deleteCard(s, uid);
      },
    },
    "death-2": {
      *middle({ s, p }) {
        const l = yield* pickLine(s, p, "Delete all cards with value 1 or 2 in a line", [0, 1, 2], { preview: { op: "remove", where: "v12", dest: "trash" } });
        if (l != null) yield* removeWhere(s, l, "v12", "trash");
      },
    },
    "death-3": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Delete 1 face-down card", U(s, (e) => !e.c.up), { action: "delete" });
        if (u) yield* deleteCard(s, u);
      },
    },
    "death-4": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Delete a card with value 0 or 1", U(s, (e) => cardValue(s, e.p, e.l, e.c) <= 1), { action: "delete" });
        if (u) yield* deleteCard(s, u);
      },
    },
    "death-5": discard1,
    "fire-0": {
      *middle({ s, p, uid }) {
        const u = yield* pickCard(s, p, "Flip 1 other card", U(s, (e) => e.c.uid !== uid), { action: "flip" });
        if (u) yield* flipCard(s, u);
        yield* drawCards(s, p, 2);
      },
    },
    "fire-1": {
      *middle({ s, p }) {
        if (!(yield* discardCards(s, p, 0, 1, "You may discard 1 card to delete 1 card"))) return;
        const u = yield* pickCard(s, p, "Delete 1 card", U(s), { action: "delete" });
        if (u) yield* deleteCard(s, u);
      },
    },
    "fire-2": {
      *middle({ s, p }) {
        if (!(yield* discardCards(s, p, 0, 1, "You may discard 1 card to return 1 card"))) return;
        const u = yield* pickCard(s, p, "Return 1 card to its owner's hand", U(s), { action: "return" });
        if (u) yield* returnCard(s, u);
      },
    },
    "fire-3": {
      *end({ s, p }) {
        if (!(yield* discardCards(s, p, 0, 1, "Fire 3: you may discard 1 card to flip 1 card"))) return;
        const u = yield* pickCard(s, p, "Flip 1 card", U(s), { action: "flip" });
        if (u) yield* flipCard(s, u);
      },
    },
    "fire-4": {
      *middle({ s, p }) {
        const n = yield* discardCards(s, p, 1, 99, "Discard 1 or more cards, then draw that many plus 1");
        yield* drawCards(s, p, n + 1);
      },
    },
    "fire-5": discard1,
    "gravity-0": {
      *middle({ s, p, uid, L }) {
        const l = L();
        const n = Math.floor((s.players[0].lines[l].length + s.players[1].lines[l].length) / 2);
        for (let k = 0; k < n; k++) {
          if (!refill(s, p)) break;
          const f = find(s, uid);
          if (!f) break;
          const c = s.players[p].deck.pop();
          c.up = false;
          s.players[p].lines[f.l].splice(f.i, 0, c);
        }
        if (n) log(s, "Gravity 0 placed " + n + " card(s) face-down under itself.");
      },
    },
    "gravity-1": {
      *middle({ s, p, L }) {
        yield* drawCards(s, p, 2);
        const u = yield* pickCard(s, p, "Shift 1 card to or from this line", U(s), { action: "shift" });
        if (!u) return;
        const f = find(s, u);
        if (f.l === L()) yield* shiftTo(s, p, u);
        else yield* shiftCard(s, u, L());
      },
    },
    "gravity-2": {
      *middle({ s, p, L }) {
        const u = yield* pickCard(s, p, "Flip 1 card, then shift it to this line", U(s), { action: "flip" });
        if (!u) return;
        yield* flipCard(s, u);
        const f = find(s, u);
        if (f && f.l !== L()) yield* shiftCard(s, u, L());
      },
    },
    "gravity-4": {
      *middle({ s, p, L }) {
        const l = L();
        const u = yield* pickCard(s, p, "Shift 1 face-down card to this line", U(s, (e) => !e.c.up && e.l !== l), { action: "shift" });
        if (u) yield* shiftCard(s, u, l);
      },
    },
    "gravity-5": discard1,
    "gravity-6": {
      *middle({ s, o, L }) {
        yield* playTopFD(s, o, L());
      },
    },
    "life-0": {
      *middle({ s, p }) {
        const lines = [0, 1, 2].filter((l) => s.players[p].lines[l].length > 0);
        for (const l of lines) yield* playTopFD(s, p, l);
      },
    },
    "life-1": {
      *middle({ s, p }) {
        for (let k = 0; k < 2; k++) {
          const u = yield* pickCard(s, p, "Flip 1 card (" + (k + 1) + "/2)", U(s), { action: "flip" });
          if (u) yield* flipCard(s, u);
        }
      },
    },
    "life-2": {
      *middle({ s, p }) {
        yield* drawCards(s, p, 1);
        const u = yield* pickCard(s, p, "You may flip 1 face-down card", U(s, (e) => !e.c.up), { optional: true, action: "flip" });
        if (u) yield* flipCard(s, u);
      },
    },
    "life-3": {},
    "life-4": {
      *middle({ s, p, uid }) {
        const f = find(s, uid);
        if (f && f.i > 0) yield* drawCards(s, p, 1);
      },
    },
    "life-5": discard1,
    "light-0": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Flip 1 card, then draw cards equal to its value", U(s), { action: "flip" });
        if (!u) return;
        yield* flipCard(s, u);
        const n = valueOfUid(s, u);
        if (n) yield* drawCards(s, p, n);
      },
    },
    "light-1": {
      *end({ s, p }) {
        yield* drawCards(s, p, 1);
      },
    },
    "light-2": {
      *middle({ s, p }) {
        yield* drawCards(s, p, 2);
        const u = yield* pickCard(s, p, "Reveal 1 face-down card", U(s, (e) => !e.c.up), { action: "reveal" });
        if (!u) return;
        const f = find(s, u);
        log(s, "Revealed: " + name(f.c.id) + ".");
        const a = yield* pickChoice(s, p, "Revealed " + name(f.c.id) + ". Shift or flip it?", [
          { label: "Flip it", value: "flip" },
          { label: "Shift it", value: "shift" },
          { label: "Leave it", value: "none" },
        ], { preview: { op: "light2", uid: u } });
        if (a === "flip") yield* flipCard(s, u);
        else if (a === "shift") yield* shiftTo(s, p, u);
      },
    },
    "light-3": {
      *middle({ s, p, L }) {
        const l = L();
        if (!ALL(s, (e) => e.l === l && !e.c.up).length) return;
        const d = yield* pickLine(s, p, "Shift all face-down cards in this line to which line?", others(l), { preview: { op: "shiftFD", from: l } });
        if (d == null) return;
        const tops = [0, 1].map((q) => (topOf(s, q, l) || {}).uid);
        for (let q = 0; q < 2; q++) {
          const moving = s.players[q].lines[l].filter((c) => !c.up);
          s.players[q].lines[l] = s.players[q].lines[l].filter((c) => c.up);
          s.limbo = (s.limbo || []).concat(moving);
          for (const c of moving) yield* placeCard(s, q, d, c);
        }
        log(s, "Shifted face-down cards from line " + (l + 1) + " to line " + (d + 1) + ".");
        for (let q = 0; q < 2; q++) {
          const t = topOf(s, q, l);
          if (t && t.uid !== tops[q] && t.up) yield* resolveMiddle(s, t.uid);
        }
      },
    },
    "light-4": {
      *middle({ s, p, o }) {
        log(s, who(s, o) + " revealed their hand.");
        yield { type: "reveal", player: p, prompt: who(s, o) + "'s hand", cards: s.players[o].hand.map((c) => c.id) };
      },
    },
    "light-5": discard1,
    "metal-0": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Flip 1 card", U(s), { action: "flip" });
        if (u) yield* flipCard(s, u);
      },
    },
    "metal-1": {
      *middle({ s, p, o }) {
        yield* drawCards(s, p, 2);
        s.noCompile[o] = true;
        log(s, who(s, o) + " cannot compile next turn.");
      },
    },
    "metal-2": {},
    "metal-3": {
      *middle({ s, p, L }) {
        yield* drawCards(s, p, 1);
        const lines = others(L()).filter((l) => s.players[0].lines[l].length + s.players[1].lines[l].length >= 8);
        const l = yield* pickLine(s, p, "Delete all cards in a line with 8 or more cards", lines, { preview: { op: "remove", where: "all", dest: "trash" } });
        if (l != null) yield* removeWhere(s, l, "all", "trash");
      },
    },
    "metal-5": discard1,
    "metal-6": {},
    "plague-0": {
      *middle({ s, o }) {
        yield* discardCards(s, o, 1, 1, "Discard 1 card");
      },
    },
    "plague-1": {
      *middle({ s, o }) {
        yield* discardCards(s, o, 1, 1, "Discard 1 card");
      },
    },
    "plague-2": {
      *middle({ s, p, o }) {
        const n = yield* discardCards(s, p, 1, 99, "Discard 1 or more cards; opponent discards that many plus 1");
        if (n) yield* discardCards(s, o, n + 1, n + 1, "Discard " + (n + 1) + " cards");
      },
    },
    "plague-3": {
      *middle({ s, uid }) {
        for (const u of U(s, (e) => e.c.up && e.c.uid !== uid)) {
          const f = find(s, u);
          if (f && f.c.up && !f.covered) yield* flipCard(s, u);
        }
      },
    },
    "plague-4": {
      *end({ s, p, o, uid }) {
        const u = yield* pickCard(s, o, "Plague 4: delete 1 of your face-down cards", U(s, (e) => e.p === o && !e.c.up), { action: "delete" });
        if (u) yield* deleteCard(s, u);
        if (find(s, uid) && (yield* yesNo(s, p, "Flip Plague 4?", 1))) yield* flipCard(s, uid);
      },
    },
    "plague-5": discard1,
    "psychic-0": {
      *middle({ s, p, o }) {
        yield* drawCards(s, p, 2);
        yield* discardCards(s, o, 2, 2, "Discard 2 cards");
        log(s, who(s, o) + " revealed their hand.");
        yield { type: "reveal", player: p, prompt: who(s, o) + "'s hand", cards: s.players[o].hand.map((c) => c.id) };
      },
    },
    "psychic-1": {
      *start({ s, uid }) {
        yield* flipCard(s, uid);
      },
    },
    "psychic-2": {
      *middle({ s, p, o }) {
        yield* discardCards(s, o, 2, 2, "Discard 2 cards");
        yield* rearrange(s, p, o, false);
      },
    },
    "psychic-3": {
      *middle({ s, p, o }) {
        yield* discardCards(s, o, 1, 1, "Discard 1 card");
        const u = yield* pickCard(s, p, "Shift 1 of your opponent's cards", U(s, (e) => e.p === o), { action: "shift" });
        if (u) yield* shiftTo(s, p, u);
      },
    },
    "psychic-4": {
      *end({ s, p, o, uid }) {
        const u = yield* pickCard(s, p, "Psychic 4: you may return 1 of your opponent's cards", U(s, (e) => e.p === o), { optional: true, action: "return" });
        if (!u) return;
        yield* returnCard(s, u);
        if (find(s, uid)) yield* flipCard(s, uid);
      },
    },
    "psychic-5": discard1,
    "speed-0": {
      *middle({ s, p }) {
        const plays = legalPlays(s, p);
        if (!plays.length) return;
        const a = yield { type: "play", player: p, prompt: "Play 1 card", plays, canRefresh: false };
        if (a && a.uid) yield* playCard(s, p, a.uid, a.line, a.up);
      },
    },
    "speed-1": {
      *middle({ s, p }) {
        yield* drawCards(s, p, 2);
      },
    },
    "speed-2": {},
    "speed-3": {
      *middle({ s, p, uid }) {
        const u = yield* pickCard(s, p, "Shift 1 of your other cards", U(s, (e) => e.p === p && e.c.uid !== uid), { action: "shift" });
        if (u) yield* shiftTo(s, p, u);
      },
      *end({ s, p, uid }) {
        const u = yield* pickCard(s, p, "Speed 3: you may shift 1 of your cards", U(s, (e) => e.p === p), { optional: true, action: "shift" });
        if (!u) return;
        yield* shiftTo(s, p, u);
        if (find(s, uid)) yield* flipCard(s, uid);
      },
    },
    "speed-4": {
      *middle({ s, p, o }) {
        const u = yield* pickCard(s, p, "Shift 1 of your opponent's face-down cards", U(s, (e) => e.p === o && !e.c.up), { action: "shift" });
        if (u) yield* shiftTo(s, p, u);
      },
    },
    "speed-5": discard1,
    "spirit-0": {
      *middle({ s, p }) {
        yield* refresh(s, p);
        yield* drawCards(s, p, 1);
      },
    },
    "spirit-1": {
      *middle({ s, p }) {
        yield* drawCards(s, p, 2);
      },
      *start({ s, p, uid }) {
        let a = "flip";
        if (s.players[p].hand.length)
          a = yield* pickChoice(s, p, "Spirit 1: discard 1 card or flip Spirit 1?", [
            { label: "Discard 1 card", value: "discard" },
            { label: "Flip Spirit 1", value: "flip" },
          ]);
        if (a === "discard") yield* discardCards(s, p, 1, 1, "Discard 1 card");
        else yield* flipCard(s, uid);
      },
    },
    "spirit-2": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "You may flip 1 card", U(s), { optional: true, action: "flip" });
        if (u) yield* flipCard(s, u);
      },
    },
    "spirit-3": {},
    "spirit-4": {
      *middle({ s, p }) {
        yield* rearrange(s, p, p, true);
      },
    },
    "spirit-5": discard1,
    "water-0": {
      *middle({ s, p, uid }) {
        const u = yield* pickCard(s, p, "Flip 1 other card", U(s, (e) => e.c.uid !== uid), { action: "flip" });
        if (u) yield* flipCard(s, u);
        if (find(s, uid)) yield* flipCard(s, uid);
      },
    },
    "water-1": {
      *middle({ s, p, L }) {
        for (const l of others(L())) yield* playTopFD(s, p, l);
      },
    },
    "water-2": {
      *middle({ s, p }) {
        yield* drawCards(s, p, 2);
        yield* rearrange(s, p, p, false);
      },
    },
    "water-3": {
      *middle({ s, p }) {
        const l = yield* pickLine(s, p, "Return all cards with value 2 in a line", [0, 1, 2], { preview: { op: "remove", where: "v2", dest: "hand" } });
        if (l != null) yield* removeWhere(s, l, "v2", "hand");
      },
    },
    "water-4": {
      *middle({ s, p }) {
        const u = yield* pickCard(s, p, "Return 1 of your cards to your hand", U(s, (e) => e.p === p), { action: "return" });
        if (u) yield* returnCard(s, u);
      },
    },
    "water-5": discard1,
  };

  // ---------- phases ----------
  const START_TOP = ["death-1"];
  const START_BOTTOM = ["psychic-1", "spirit-1"];
  const END_BOTTOM = ["fire-3", "light-1", "plague-4", "psychic-4", "speed-3"];
  function activeFor(s, uid, phase) {
    const f = find(s, uid);
    if (!f || !f.c.up) return null;
    if (phase === "start" && START_TOP.includes(f.c.id)) return f;
    if (phase === "start" && START_BOTTOM.includes(f.c.id) && !f.covered) return f;
    if (phase === "end" && END_BOTTOM.includes(f.c.id) && !f.covered) return f;
    return null;
  }
  function* phaseEffects(s, p, phase) {
    const list = ALL(s, (e) => e.p === p).filter((u) => activeFor(s, u, phase));
    for (const uid of list) {
      const f = activeFor(s, uid, phase);
      if (!f) continue;
      log(s, name(f.c.id) + ": " + phase + " effect.");
      yield* withSource(s, uid, START_TOP.includes(f.c.id) ? "top" : "bottom", FX[f.c.id][phase](ctx(s, f)));
      if (s.winner != null) return;
    }
  }

  function* compileLine(s, p, l) {
    const o = 1 - p;
    if (s.control === p) yield* useControl(s, p);
    const proto = s.players[p].protocols[l];
    log(s, who(s, p) + " compiles " + proto.name + "!");
    emit(s, { t: "compile", p, l });
    for (let q = 0; q < 2; q++) {
      for (const c of s.players[q].lines[l].slice()) {
        if (c.up && c.id === "speed-2" && find(s, c.uid) && find(s, c.uid).l === l) {
          const d = yield* pickLine(s, q, "Speed 2 escapes the compile: shift it to which line?", others(l), { preview: { op: "shift", uid: c.uid } });
          const r = take(s, c.uid);
          log(s, "Speed 2 shifts away instead of being deleted.");
          emit(s, { t: "activate", uid: c.uid, zone: "top" });
          yield* placeCard(s, q, d, r.c);
        }
      }
    }
    for (let q = 0; q < 2; q++) {
      for (const c of s.players[q].lines[l]) {
        c.up = false;
        s.players[c.owner].trash.push(c);
      }
      s.players[q].lines[l] = [];
    }
    if (!proto.compiled) proto.compiled = true;
    else {
      if (refill(s, o)) {
        s.players[p].hand.push(s.players[o].deck.pop());
        log(s, "Recompile: " + who(s, p) + " draws the top card of " + who(s, o) + "'s deck.");
      }
    }
    if (s.players[p].protocols.every((x) => x.compiled)) {
      s.winner = p;
      log(s, who(s, p) + " compiled all protocols and wins!");
    }
  }

  function* turn(s) {
    const p = s.current,
      o = 1 - p;
    log(s, "— Turn " + s.turn + ": " + who(s, p) + " —");
    emit(s, { t: "turn", p });
    yield* phaseEffects(s, p, "start");
    if (s.winner != null) return;
    let won = 0;
    for (let l = 0; l < 3; l++) if (total(s, p, l) > total(s, o, l)) won++;
    if (won >= 2 && s.control !== p && !(s.rules && s.rules.control === false)) {
      s.control = p;
      emit(s, { t: "control", p });
      log(s, who(s, p) + " takes control.");
    }
    let compiled = false;
    if (s.noCompile[p]) {
      if (compilable(s, p).length) log(s, who(s, p) + " cannot compile this turn.");
    } else {
      const cl = compilable(s, p);
      if (cl.length) {
        const l = yield* pickLine(s, p, "Choose a line to compile", cl, { preview: { op: "compile" } });
        yield* compileLine(s, p, l);
        compiled = true;
        if (s.winner != null) return;
      }
    }
    if (!compiled) {
      const plays = legalPlays(s, p);
      const canRefresh = s.players[p].hand.length < 5;
      if (plays.length || canRefresh) {
        const a = yield { type: "play", player: p, prompt: "Play a card or refresh", plays, canRefresh, main: true };
        if (a && a.kind === "refresh") {
          if (s.control === p) yield* useControl(s, p);
          yield* refresh(s, p);
        } else if (a && a.uid) yield* playCard(s, p, a.uid, a.line, a.up);
      } else log(s, who(s, p) + " has no possible action.");
    }
    if (s.winner != null) return;
    const hand = s.players[p].hand;
    if (hand.length > 5) {
      if (U(s, (e) => e.p === p && e.c.up && e.c.id === "spirit-0").length) log(s, "Spirit 0: cache check skipped.");
      else {
        const n = yield* discardCards(s, p, hand.length - 5, hand.length - 5, "Clear cache: discard down to 5 cards");
        if (n) for (const u of ALL(s, (e) => e.p === p && e.c.up && e.c.id === "speed-1")) if (find(s, u)) yield* withSource(s, u, "top", drawCards(s, p, 1));
      }
    }
    yield* phaseEffects(s, p, "end");
    s.noCompile[p] = false;
    s.current = o;
    s.turn++;
  }
  function* game(s) {
    while (s.winner == null) {
      yield* turn(s);
      if (s.turn > 400) {
        s.winner = -1;
        log(s, "Game stopped: too many turns.");
      }
    }
  }

  // ---------- AI ----------
  function evaluate(s, p) {
    if (s.winner === p) return 1e6;
    if (s.winner === 1 - p) return -1e6;
    let score = 0;
    for (let q = 0; q < 2; q++) {
      const sign = q === p ? 1 : -1;
      const me = s.players[q];
      let sc = me.protocols.filter((x) => x.compiled).length * 70;
      for (let l = 0; l < 3; l++) {
        const tq = total(s, q, l),
          to = total(s, 1 - q, l);
        let v = Math.min(tq, 14) * 1.6 + Math.max(-6, Math.min(6, tq - to));
        if (tq >= 10 && tq > to) v += 25;
        if (me.protocols[l].compiled) v *= 0.35;
        sc += v;
      }
      sc += Math.min(me.hand.length, 7) * 1.3;
      if (s.control === q) sc += 4;
      score += sign * sc;
    }
    return score;
  }
  function quickApply(s, action, uid, line) {
    const f = find(s, uid);
    if (!f) return;
    if (action === "flip") {
      if (f.c.up && f.c.id === "metal-6") take(s, uid);
      else f.c.up = !f.c.up;
    } else if (action === "delete") {
      const r = take(s, uid);
      s.players[r.c.owner].trash.push(r.c);
    } else if (action === "return") {
      const r = take(s, uid);
      s.players[r.c.owner].hand.push(r.c);
    } else if (action === "shift" && line != null) {
      const r = take(s, uid);
      s.players[r.p].lines[line].push(r.c);
    }
  }
  function bestShift(s, p, uid) {
    const f = find(s, uid);
    let best = -Infinity;
    for (const l of others(f.l)) {
      const t = clone(s);
      quickApply(t, "shift", uid, l);
      best = Math.max(best, evaluate(t, p));
    }
    return best;
  }
  function noise(s) {
    return (Math.random() - 0.5) * 0.6;
  }
  function shallowChoose(s, req) {
    const p = req.player;
    switch (req.type) {
      case "card": {
        let best = req.optional ? evaluate(s, p) + 0.1 : -Infinity,
          pick = req.optional ? null : req.options[0];
        for (const u of req.options) {
          let v;
          if (req.action === "shift") v = bestShift(s, p, u);
          else {
            const t = clone(s);
            quickApply(t, req.action, u);
            v = evaluate(t, p);
          }
          v += noise();
          if (v > best) (best = v), (pick = u);
        }
        return pick;
      }
      case "line": {
        const pv = req.preview || {};
        let best = -Infinity,
          pick = req.options[Math.floor(Math.random() * req.options.length)];
        if (pv.op === "compile") {
          // compile the line where the opponent has the most value
          let bv = -1;
          for (const l of req.options) {
            const v = total(s, 1 - p, l) + (s.players[p].protocols[l].compiled ? -20 : 0);
            if (v > bv) (bv = v), (pick = l);
          }
          return pick;
        }
        if (req.optional) best = evaluate(s, p) + 0.5;
        if (req.optional) pick = null;
        for (const l of req.options) {
          const t = clone(t0(s));
          if (pv.op === "shift") quickApply(t, "shift", pv.uid, l);
          else if (pv.op === "remove") {
            t.silent = true;
            runSync(t, removeWhere(t, l, pv.where, pv.dest), () => null);
          } else if (pv.op === "shiftFD") {
            for (let q = 0; q < 2; q++) {
              const m = t.players[q].lines[pv.from].filter((c) => !c.up);
              t.players[q].lines[pv.from] = t.players[q].lines[pv.from].filter((c) => c.up);
              t.players[q].lines[l].push(...m);
            }
          } else if (!pv.op) {
            continue;
          }
          const v = evaluate(t, p) + noise();
          if (v > best) (best = v), (pick = l);
        }
        return pick;
      }
      case "choice": {
        const pv = req.preview || {};
        if (pv.op === "arrange") {
          let best = -Infinity,
            pick = req.options[0].value;
          for (const o of req.options) {
            const t = clone(s);
            applyArrangement(t, pv.target, o.value);
            const v = evaluate(t, p) + noise();
            if (v > best) (best = v), (pick = o.value);
          }
          return pick;
        }
        if (pv.op === "control") {
          // only rearrange if it helps by a margin
          let best = evaluate(s, p) + 2,
            pick = -1;
          for (const tgt of [p, 1 - p])
            for (const o of perms(s.players[tgt].protocols.map((x) => x.name))) {
              const t = clone(s);
              applyArrangement(t, tgt, o);
              const v = evaluate(t, p);
              if (v > best) (best = v), (pick = tgt);
            }
          return pick;
        }
        if (pv.op === "light2") {
          const f = find(s, pv.uid);
          if (!f) return "none";
          const t = clone(s);
          quickApply(t, "flip", pv.uid);
          const vf = evaluate(t, p),
            vs = bestShift(s, p, pv.uid),
            vn = evaluate(s, p);
          return vf >= vs && vf >= vn ? "flip" : vs >= vn ? "shift" : "none";
        }
        const i = Math.min(req.prefer || 0, req.options.length - 1);
        return req.options[i].value;
      }
      case "hand": {
        const hand = s.players[p].hand.filter((c) => req.options.includes(c.uid));
        hand.sort((a, b) => DEF[a.id].value - DEF[b.id].value);
        let n = req.min;
        if (req.min === 0 && hand.length >= 2) n = 1;
        return hand.slice(0, Math.max(n, req.min)).map((c) => c.uid);
      }
      case "play": {
        if (!req.plays.length) return req.canRefresh ? { kind: "refresh" } : null;
        let best = null,
          bv = -Infinity;
        for (const pl of req.plays) {
          const t = clone(s);
          const c = t.players[p].hand.find((x) => x.uid === pl.uid);
          t.players[p].hand = t.players[p].hand.filter((x) => x.uid !== pl.uid);
          c.up = pl.up;
          t.players[p].lines[pl.line].push(c);
          const v = evaluate(t, p) + noise();
          if (v > bv) (bv = v), (best = pl);
        }
        return best;
      }
      case "reveal":
        return true;
    }
    return null;
  }
  function t0(s) {
    return s;
  }
  function runSync(s, gen, chooser) {
    let r = gen.next();
    let guard = 0;
    while (!r.done) {
      if (++guard > 400) throw new Error("runaway simulation");
      r = gen.next(chooser(s, r.value));
    }
  }
  function simulatePlay(s, p, ans, main) {
    const t = clone(s);
    t.silent = true;
    t.seed = (Math.random() * 4294967296) >>> 0;
    try {
      runSync(t, (function* () {
        if (ans.kind === "refresh") {
          if (t.control === p) yield* useControl(t, p);
          yield* refresh(t, p);
        } else yield* playCard(t, p, ans.uid, ans.line, ans.up);
      })(), shallowChoose);
    } catch (e) {
      return -Infinity;
    }
    let v = evaluate(t, p);
    if (main) {
      // look at what the opponent could compile next turn
      const o = 1 - p;
      if (!t.noCompile[o] && compilable(t, o).length) v -= 18;
    }
    return v;
  }
  function aiChoose(s, req) {
    if (req.type === "play") {
      const p = req.player;
      const opts = req.plays.slice();
      if (req.canRefresh) opts.push({ kind: "refresh" });
      if (!opts.length) return null;
      let best = opts[0],
        bv = -Infinity;
      for (const a of opts) {
        let v = 0;
        const n = 2;
        for (let k = 0; k < n; k++) v += simulatePlay(s, p, a, req.main);
        v = v / n + noise();
        if (v > bv) (bv = v), (best = a);
      }
      return best;
    }
    return shallowChoose(s, req);
  }
  function randomChoose(s, req) {
    const r = (a) => a[Math.floor(Math.random() * a.length)];
    switch (req.type) {
      case "card":
        return req.optional && Math.random() < 0.3 ? null : r(req.options);
      case "line":
        return req.optional && Math.random() < 0.3 ? null : r(req.options);
      case "choice":
        return r(req.options).value;
      case "hand": {
        const n = req.min + Math.floor(Math.random() * (req.max - req.min + 1));
        return shuffle({ seed: (Math.random() * 1e9) | 0 }, req.options.slice()).slice(0, n);
      }
      case "play":
        if (req.canRefresh && (!req.plays.length || Math.random() < 0.2)) return { kind: "refresh" };
        return r(req.plays);
      case "reveal":
        return true;
    }
  }

  root.Engine = {
    DEF, PROTOCOLS, CARDS, newGame, game, find, field, total, cardValue, legalPlays, compilable,
    aiChoose, randomChoose, evaluate, name, clone,
  };
})(typeof window !== "undefined" ? window : globalThis);
