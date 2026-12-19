{
  const E = window.Engine;
  const $ = (id) => document.getElementById(id);
  const COLORS = {
    Darkness: "#8a6bff", Death: "#c9506b", Fire: "#ff6a3d", Gravity: "#e0952e", Life: "#47d17a", Light: "#ffd84d",
    Metal: "#b9c6cf", Plague: "#a4d433", Psychic: "#ec5fd8", Speed: "#3cbcff", Spirit: "#7fe8d6", Water: "#3b82ff",
  };
  const TAGS = {
    Darkness: "Draw, shift, manipulate", Death: "Delete, draw", Fire: "Discard for effect", Gravity: "Shift, flip, draw",
    Life: "Flip, top-deck play", Light: "Draw, flip, shift", Metal: "Prevent, draw, flip", Plague: "Forced discard, flip",
    Psychic: "Draw, manipulate, shift", Speed: "Draw, play, shift", Spirit: "Flip, shift, draw", Water: "Return, draw, flip",
  };
  const esc = (t) => String(t).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
  const col = (id) => COLORS[E.DEF[id].protocol] || "#888";

  // ---------- card texts ----------
  const KEY = "compile.texts.v1";
  let originals = null;
  try {
    const raw = localStorage.getItem(KEY);
    if (raw) originals = JSON.parse(raw);
  } catch (e) {}
  const boldLead = (h) => h.replace(/^([A-Z][^:.]{0,60}):/, "<b>$1:</b>");
  function textOf(id) {
    if (originals && originals[id]) return originals[id];
    const c = E.DEF[id];
    return { top: boldLead(esc(c.top)), middle: boldLead(esc(c.middle)), bottom: boldLead(esc(c.bottom)) };
  }
  function cleanHTML(h) {
    h = String(h || "")
      .replace(/<span[^>]*emphasis[^>]*>([\s\S]*?)<\/span>/gi, "\u0001$1\u0002")
      .replace(/<br\s*\/?>/gi, " ")
      .replace(/<[^>]*>/g, " ")
      .replace(/&nbsp;/g, " ")
      .replace(/\s+/g, " ")
      .trim();
    return esc(h).replace(/\u0001\s*/g, "<b>").replace(/\s*\u0002/g, "</b>");
  }
  function parseCardList(text) {
    let list = null;
    try {
      const j = JSON.parse(text);
      list = Array.isArray(j) ? j : j.cards;
    } catch (e) {
      const at = text.indexOf("[");
      const end = text.indexOf("\n]", at);
      if (at < 0 || end < 0) throw new Error("No card list found in this file.");
      let body = text.slice(at, end + 2);
      body = body.replace(/^(\s*)([A-Za-z_]\w*)\s*:/gm, '$1"$2":').replace(/,(\s*[}\]])/g, "$1");
      list = JSON.parse(body);
    }
    if (!Array.isArray(list)) throw new Error("No card list found in this file.");
    const map = {};
    for (const c of E.CARDS) {
      const o = list.find((x) => x && String(x.protocol).toLowerCase() === c.protocol.toLowerCase() && Number(x.value) === c.value);
      if (!o) throw new Error("Missing card: " + c.protocol + " " + c.value + ". Nothing was imported.");
      map[c.id] = { top: cleanHTML(o.top), middle: cleanHTML(o.middle), bottom: cleanHTML(o.bottom) };
    }
    return map;
  }
  function saveOriginals(map) {
    originals = map;
    try {
      if (map) localStorage.setItem(KEY, JSON.stringify(map));
      else localStorage.removeItem(KEY);
    } catch (e) {}
    refreshTextStatus();
  }
  function refreshTextStatus() {
    const s = originals ? "Original card texts loaded (72 cards)." : "Using built-in placeholder texts. Import the original texts in Card texts.";
    $("textStatus").textContent = s;
    $("tState").innerHTML = originals
      ? '<span class="ok">Original texts are in use for all 72 cards.</span>'
      : "Cards currently show built-in placeholder texts. Import the originals with one of the options below.";
  }
  $("bFetch").onclick = async () => {
    $("tMsg").textContent = "Downloading…";
    $("tMsg").className = "";
    try {
      const r = await fetch("https://ryanascherr.github.io/compile/script.js", { cache: "no-store" });
      if (!r.ok) throw new Error("HTTP " + r.status);
      saveOriginals(parseCardList(await r.text()));
      $("tMsg").textContent = "Done: original texts imported.";
      $("tMsg").className = "ok";
    } catch (e) {
      $("tMsg").textContent = "Download failed (" + e.message + "). In this preview downloads may be blocked: save script.js and use Choose file.";
      $("tMsg").className = "bad";
    }
  };
  $("bFile").onclick = () => $("fileIn").click();
  $("fileIn").onchange = async (ev) => {
    const f = ev.target.files[0];
    if (!f) return;
    try {
      saveOriginals(parseCardList(await f.text()));
      $("tMsg").textContent = "Done: original texts imported from " + f.name + ".";
      $("tMsg").className = "ok";
    } catch (e) {
      $("tMsg").textContent = e.message;
      $("tMsg").className = "bad";
    }
    ev.target.value = "";
  };
  $("bClear").onclick = () => {
    saveOriginals(null);
    $("tMsg").textContent = "Imported texts removed.";
    $("tMsg").className = "";
  };

  // ---------- navigation ----------
  function go(id) {
    document.querySelectorAll(".screen").forEach((s) => s.classList.toggle("on", s.id === id));
    if (id === "menu") $("bResume").style.display = G && G.s.winner == null ? "" : "none";
  }
  document.querySelectorAll("[data-go]").forEach((b) => (b.onclick = () => go(b.dataset.go)));
  $("bTexts").onclick = () => go("texts");
  $("bRules").onclick = () => go("rules");
  $("bResume").onclick = () => go("game");
  $("bNew").onclick = () => {
    $("draftSetup").style.display = "";
    $("draftBody").style.display = "none";
    go("draft");
  };

  // ---------- draft ----------
  let firstPref = "r";
  document.querySelectorAll("#firstSeg button").forEach(
    (b) =>
      (b.onclick = () => {
        firstPref = b.dataset.first;
        document.querySelectorAll("#firstSeg button").forEach((x) => x.classList.toggle("on", x === b));
      })
  );
  const pickFirst = () => (firstPref === "r" ? (Math.random() < 0.5 ? 0 : 1) : +firstPref);
  let D = null;
  $("bDraftRandom").onclick = () => {
    const a = E.PROTOCOLS.slice().sort(() => Math.random() - 0.5);
    startGame([a.slice(0, 3), a.slice(3, 6)], pickFirst());
  };
  $("bDraftGo").onclick = () => {
    const f = pickFirst();
    D = { first: f, order: [f, 1 - f, 1 - f, f, f, 1 - f], step: 0, picks: [[], []] };
    $("draftSetup").style.display = "none";
    $("draftBody").style.display = "flex";
    draftStep();
  };
  function chip(n) {
    return `<span class="chip" style="--c:${COLORS[n]}">${esc(n)}</span>`;
  }
  function draftRender() {
    const who = D.order[D.step];
    $("draftWho").textContent = who === 0 ? "Your pick" : "AI is picking…";
    $("draftMine").innerHTML = "<small>You:</small> " + D.picks[0].map(chip).join("");
    $("draftTheirs").innerHTML = "<small>AI:</small> " + D.picks[1].map(chip).join("");
    const taken = D.picks[0].concat(D.picks[1]);
    $("draftGrid").innerHTML = E.PROTOCOLS.map(
      (n) => `<button class="pb ${taken.includes(n) ? "taken" : ""}" style="--c:${COLORS[n]}" data-p="${n}" ${who !== 0 ? "disabled" : ""}><b>${n}</b><small>${TAGS[n] || ""}</small></button>`
    ).join("");
  }
  function draftStep() {
    if (D.step >= 6) return startGame(D.picks, D.first);
    draftRender();
    if (D.order[D.step] === 1) {
      setTimeout(() => {
        const taken = D.picks[0].concat(D.picks[1]);
        const free = E.PROTOCOLS.filter((n) => !taken.includes(n));
        D.picks[1].push(free[Math.floor(Math.random() * free.length)]);
        D.step++;
        draftStep();
      }, 550);
    }
  }
  $("draftGrid").onclick = (ev) => {
    const b = ev.target.closest(".pb");
    if (!b || !D || D.order[D.step] !== 0) return;
    D.picks[0].push(b.dataset.p);
    D.step++;
    draftStep();
  };

  // ---------- game ----------
  let G = null; // {s, gen, id}
  let UI = {};
  let gameCounter = 0;
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  function startGame(protocols, first) {
    const s = E.newGame({ seed: (Math.random() * 4294967296) >>> 0, protocols, first, names: ["You", "AI"] });
    G = { s, gen: E.game(s), id: ++gameCounter };
    UI = { req: null, sel: null, mode: "up", handSel: [], inspect: null };
    go("game");
    runLoop(G.id);
  }
  async function runLoop(id) {
    let ans;
    while (G && G.id === id) {
      let r;
      try {
        r = G.gen.next(ans);
      } catch (e) {
        console.error(e);
        G.s.log.push("Error: " + e.message);
        render();
        return;
      }
      if (r.done) break;
      const req = r.value;
      if (req.player === 1) {
        UI.req = null;
        UI.aiThinking = true;
        render();
        await sleep(req.type === "play" ? 700 : 450);
        if (!G || G.id !== id) return;
        ans = E.aiChoose(G.s, req);
      } else {
        UI.aiThinking = false;
        ans = await askHuman(req);
        if (!G || G.id !== id) return;
      }
    }
    if (G && G.id === id) {
      UI.req = null;
      render();
      showGameOver();
    }
  }
  function askHuman(req) {
    return new Promise((resolve) => {
      UI.req = req;
      UI.resolve = (a) => {
        UI.req = null;
        UI.resolve = null;
        UI.sel = null;
        UI.handSel = [];
        closeSheet();
        resolve(a);
      };
      UI.sel = null;
      UI.handSel = [];
      if (req.type === "play") {
        const hasUp = req.plays.some((p) => p.up);
        UI.mode = hasUp ? "up" : "down";
      }
      render();
      if (req.type === "choice") sheetChoice(req);
      if (req.type === "reveal") sheetReveal(req);
    });
  }

  function cardHTML(s, p, l, c, i, len) {
    const covered = i < len - 1;
    const mine = p === 0;
    const req = UI.req;
    const target = req && req.type === "card" && req.options.includes(c.uid);
    const cls = ["card"];
    if (!covered) cls.push("big");
    else if (len > 7) cls.push("tiny");
    if (!c.up) cls.push("down");
    if (target) cls.push("target");
    if (UI.inspect === c.uid) cls.push("insp");
    const v = E.cardValue(s, p, l, c);
    let label;
    if (c.up) label = `<span class="v">${E.DEF[c.id].value}</span><span class="n">${esc(E.DEF[c.id].protocol)}</span>`;
    else if (mine) label = `<span class="v">${v}</span><span class="n">↓ ${esc(E.name(c.id))}</span>`;
    else label = `<span class="v">${v}</span><span class="n">face-down</span>`;
    const color = c.up ? col(c.id) : "#3b4a5a";
    return `<div class="${cls.join(" ")}" style="--c:${color}" data-uid="${c.uid}">${label}</div>`;
  }
  function render() {
    if (!G) return;
    const s = G.s;
    const req = UI.req;
    const me = s.players[0],
      op = s.players[1];
    const ctl = s.control == null ? "neutral" : s.control === 0 ? "you" : "AI";
    $("hTitle").textContent = s.winner != null ? "Game over" : `Turn ${s.turn} · ${s.current === 0 ? "Your turn" : "AI's turn"}`;
    $("opInfo").innerHTML = `<span>AI · hand <b>${op.hand.length}</b></span><span>deck <b>${op.deck.length}</b> · trash <b>${op.trash.length}</b></span><span>Control: <b>${ctl}</b></span>`;
    $("meInfo").innerHTML = `<span>You · deck <b>${me.deck.length}</b> · trash <b>${me.trash.length}</b></span><span>${s.noCompile[0] ? "<b class=bad>No compile this turn</b>" : ""}${s.noCompile[1] ? "<b>AI can't compile next turn</b>" : ""}</span>`;

    // legal lines for highlight
    let tlines = [];
    if (req && req.type === "line") tlines = req.options;
    if (req && req.type === "play" && UI.sel != null)
      tlines = [...new Set(req.plays.filter((p) => p.uid === UI.sel && p.up === (UI.mode === "up")).map((p) => p.line))];

    let h = "";
    for (let l = 0; l < 3; l++) {
      const st = op.lines[l];
      h += `<div class="col op ${req && req.type === "line" && tlines.includes(l) ? "tline" : ""}" data-line="${l}">${st.map((c, i) => cardHTML(s, 1, l, c, i, st.length)).join("")}</div>`;
    }
    for (let l = 0; l < 3; l++) {
      const a = E.total(s, 1, l),
        b = E.total(s, 0, l);
      const pm = me.protocols[l],
        po = op.protocols[l];
      const hot = b >= 10 && b > a;
      h += `<div class="proto">
        <div class="pc op ${po.compiled ? "done" : ""}" style="--c:${COLORS[po.name]}"><span>${po.name}</span><i>${po.compiled ? "✓" : ""}</i></div>
        <div class="tot ${hot ? "hot" : ""}"><span class="a ${a > b ? "lead" : ""}">${a}</span><small style="color:var(--dim)">L${l + 1}</small><span class="b ${b > a ? "lead" : ""}">${b}</span></div>
        <div class="pc ${pm.compiled ? "done" : ""}" style="--c:${COLORS[pm.name]}"><span>${pm.name}</span><i>${pm.compiled ? "✓" : ""}</i></div>
      </div>`;
    }
    for (let l = 0; l < 3; l++) {
      const st = me.lines[l];
      h += `<div class="col me ${tlines.includes(l) ? "tline" : ""}" data-line="${l}">${st.map((c, i) => cardHTML(s, 0, l, c, i, st.length)).join("")}</div>`;
    }
    $("board").innerHTML = h;
    // scroll stacks so the uncovered card is visible
    document.querySelectorAll(".col.me").forEach((c) => (c.scrollTop = c.scrollHeight));
    document.querySelectorAll(".col.op").forEach((c) => (c.scrollTop = -c.scrollHeight));

    // hand
    let hh = "";
    for (const c of me.hand) {
      const t = textOf(c.id);
      const cls = ["hc"];
      if (req && req.type === "play") {
        const ok = req.plays.some((p) => p.uid === c.uid);
        if (!ok) cls.push("dim");
        if (UI.sel === c.uid) cls.push("sel");
      }
      if (req && req.type === "hand") {
        if (UI.handSel.includes(c.uid)) cls.push("mark");
      }
      if (UI.inspect === "h" + c.uid && !(req && req.type === "play")) cls.push("sel");
      const txt = [t.top, t.middle, t.bottom].filter(Boolean).join(" · ");
      hh += `<div class="${cls.join(" ")}" style="--c:${col(c.id)}" data-h="${c.uid}"><span class="v">${E.DEF[c.id].value}</span><span class="n">${esc(E.DEF[c.id].protocol)}</span><span class="x">${txt}</span></div>`;
    }
    $("hand").innerHTML = hh || '<div style="color:var(--dim);padding:8px">No cards in hand</div>';

    renderPanel();
  }
  function detailHTML(id) {
    const t = textOf(id);
    const d = E.DEF[id];
    const sec = (lab, x) => (x ? `<span class="sec"><i>${lab}</i>${x}</span>` : "");
    return `<span class="h" style="color:${col(id)}">${esc(d.protocol)} ${d.value}</span>` + sec("TOP", t.top) + sec("MID", t.middle) + sec("BOT", t.bottom);
  }
  function renderPanel() {
    const s = G.s,
      req = UI.req;
    let prompt = "",
      btns = "",
      waitCls = false;
    if (s.winner != null) prompt = s.winner === 0 ? "You win!" : s.winner === 1 ? "The AI wins." : "Game stopped.";
    else if (!req) {
      waitCls = true;
      prompt = esc(s.log.slice(-1)[0] || "") + (UI.aiThinking ? " · AI is thinking…" : "");
    } else if (req.type === "play") {
      prompt = esc(req.prompt === "Play a card or refresh" ? "Your turn: play a card or refresh" : req.prompt);
      if (UI.sel != null) prompt = "Tap a highlighted line";
      const anyUp = req.plays.some((p) => p.up),
        anyDown = req.plays.some((p) => !p.up);
      if (req.plays.length) {
        btns += `<button data-b="up" class="${UI.mode === "up" ? "on" : ""}" ${anyUp ? "" : "disabled"}>▲ Face up</button>`;
        btns += `<button data-b="down" class="${UI.mode === "down" ? "on" : ""}" ${anyDown ? "" : "disabled"}>▼ Face down</button>`;
      }
      if (req.canRefresh) btns += `<button data-b="refresh">Refresh</button>`;
    } else if (req.type === "card") {
      prompt = esc(req.prompt);
      if (req.optional) btns += `<button data-b="skip">Skip</button>`;
    } else if (req.type === "line") {
      prompt = esc(req.prompt) + " — tap a highlighted line";
      if (req.optional) btns += `<button data-b="skip">Skip</button>`;
    } else if (req.type === "hand") {
      prompt = esc(req.prompt) + ` (${UI.handSel.length} selected)`;
      const ok = UI.handSel.length >= req.min && UI.handSel.length <= req.max;
      btns += `<button data-b="confirm" class="pri" ${ok ? "" : "disabled"}>${UI.handSel.length || req.min ? "Confirm" : "Don't discard"}</button>`;
    } else if (req.type === "choice" || req.type === "reveal") {
      prompt = esc(req.prompt);
      btns += `<button data-b="reopen">Show options</button>`;
    }
    $("prompt").innerHTML = prompt;
    $("prompt").className = waitCls ? "wait" : "";
    $("pbtn").innerHTML = btns;
    $("pbtn").style.display = btns ? "" : "none";
    let det = "";
    const ins = UI.inspect;
    if (UI.sel != null) {
      const c = s.players[0].hand.find((x) => x.uid === UI.sel);
      if (c) det = detailHTML(c.id);
    } else if (typeof ins === "string" && ins[0] === "h") {
      const c = s.players[0].hand.find((x) => "h" + x.uid === ins);
      if (c) det = detailHTML(c.id);
    } else if (ins != null) {
      const f = E.find(s, ins);
      if (f) {
        if (f.c.up || f.p === 0) det = detailHTML(f.c.id) + (f.c.up ? "" : ' <span style="color:var(--dim)">(your face-down card, worth ' + E.cardValue(s, f.p, f.l, f.c) + ")</span>");
        else det = `<span class="h">Face-down card</span> worth ${E.cardValue(s, f.p, f.l, f.c)}.`;
      }
    }
    $("detail").innerHTML = det;
  }

  $("board").onclick = (ev) => {
    if (!G) return;
    const req = UI.req;
    const cardEl = ev.target.closest(".card");
    const colEl = ev.target.closest(".col");
    if (req && req.type === "card" && cardEl) {
      const uid = +cardEl.dataset.uid;
      if (req.options.includes(uid)) return UI.resolve(uid);
    }
    if (req && req.type === "line" && colEl) {
      const l = +colEl.dataset.line;
      if (req.options.includes(l)) return UI.resolve(l);
    }
    if (req && req.type === "play" && UI.sel != null && colEl && colEl.classList.contains("me")) {
      const l = +colEl.dataset.line;
      const pl = req.plays.find((p) => p.uid === UI.sel && p.line === l && p.up === (UI.mode === "up"));
      if (pl) return UI.resolve(pl);
    }
    if (cardEl) {
      UI.inspect = +cardEl.dataset.uid;
      if (req && req.type === "play") UI.sel = null;
      render();
    }
  };
  $("hand").onclick = (ev) => {
    const el = ev.target.closest(".hc");
    if (!el || !G) return;
    const uid = +el.dataset.h;
    const req = UI.req;
    if (req && req.type === "play") {
      if (!req.plays.some((p) => p.uid === uid)) {
        UI.sel = null;
        UI.inspect = "h" + uid;
      } else {
        UI.sel = UI.sel === uid ? null : uid;
        const canUp = req.plays.some((p) => p.uid === uid && p.up);
        const canDown = req.plays.some((p) => p.uid === uid && !p.up);
        if (UI.mode === "up" && !canUp && canDown) UI.mode = "down";
        if (UI.mode === "down" && !canDown && canUp) UI.mode = "up";
      }
    } else if (req && req.type === "hand") {
      const i = UI.handSel.indexOf(uid);
      if (i >= 0) UI.handSel.splice(i, 1);
      else if (UI.handSel.length < req.max) UI.handSel.push(uid);
      UI.inspect = "h" + uid;
    } else UI.inspect = "h" + uid;
    render();
  };
  $("pbtn").onclick = (ev) => {
    const b = ev.target.closest("button");
    if (!b || !UI.req) return;
    const k = b.dataset.b,
      req = UI.req;
    if (k === "up" || k === "down") {
      UI.mode = k;
      render();
    } else if (k === "refresh") UI.resolve({ kind: "refresh" });
    else if (k === "skip") UI.resolve(null);
    else if (k === "confirm") UI.resolve(UI.handSel.slice());
    else if (k === "reopen") {
      if (req.type === "choice") sheetChoice(req);
      else sheetReveal(req);
    }
  };

  // ---------- sheets ----------
  function openSheet(html) {
    $("sheetIn").innerHTML = html;
    $("sheet").classList.add("on");
  }
  function closeSheet() {
    $("sheet").classList.remove("on");
  }
  $("sheet").onclick = (ev) => {
    if (ev.target.id === "sheet" && !(UI.req && UI.req.type === "choice")) closeSheet();
    const b = ev.target.closest("button");
    if (!b) return;
    if (b.dataset.opt != null && UI.req && UI.req.type === "choice") UI.resolve(UI.req.options[+b.dataset.opt].value);
    else if (b.dataset.act === "ok" && UI.req && UI.req.type === "reveal") UI.resolve(true);
    else if (b.dataset.act === "close") closeSheet();
    else if (b.dataset.act === "quit") {
      G = null;
      closeSheet();
      go("menu");
    } else if (b.dataset.act === "again") {
      closeSheet();
      $("bNew").click();
    } else if (b.dataset.act === "tomenu") {
      closeSheet();
      go("menu");
    }
  };
  function sheetChoice(req) {
    openSheet(`<h3>${esc(req.prompt)}</h3>` + req.options.map((o, i) => `<button data-opt="${i}">${esc(o.label)}</button>`).join(""));
  }
  function sheetReveal(req) {
    const cards = req.cards.length
      ? req.cards.map((id) => `<div class="rc" style="--c:${col(id)}">${detailHTML(id)}</div>`).join("")
      : "<p>No cards in hand.</p>";
    openSheet(`<h3>${esc(req.prompt)}</h3><div id="detail" style="max-height:none;display:flex;flex-direction:column;gap:6px">${cards}</div><button class="pri" data-act="ok">OK</button>`);
  }
  $("bLog").onclick = () => {
    if (!G) return;
    const items = G.s.log
      .slice(-120)
      .reverse()
      .map((m) => `<div class="${m.startsWith("—") ? "t" : ""}">${esc(m)}</div>`)
      .join("");
    openSheet(`<h3>Game log</h3><div class="log">${items}</div><button data-act="close">Close</button>`);
  };
  $("bMenu").onclick = () =>
    openSheet(`<h3>Menu</h3><button data-act="close">Back to game</button><button data-act="tomenu">Main menu (keep game)</button><button data-act="quit">Quit this game</button>`);
  function showGameOver() {
    const w = G.s.winner;
    openSheet(
      `<div class="big" style="color:${w === 0 ? "var(--me)" : "var(--op)"}">${w === 0 ? "YOU WIN" : w === 1 ? "AI WINS" : "DRAW"}</div><p style="text-align:center;color:var(--dim);margin:0">Finished on turn ${G.s.turn}.</p><button class="pri" data-act="again">Play again</button><button data-act="tomenu">Main menu</button><button data-act="close">Look at the board</button>`
    );
  }

  refreshTextStatus();
}
