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

  // ---------- card images (kept on this device) ----------
  // Scans of the real cards: downloaded on the phone, cut out of the sheets and stored in IndexedDB.
  // Nothing is shipped in the app or the repository.
  const IMG = {}; // id -> data URL
  const MAIN1 = E.PROTOCOLS;
  const SHEET = (p) => `https://raw.githubusercontent.com/NZ3R0K/TabletopSimulator_Compile/refs/heads/main/Assets/Cards/Protocols/Official/Main%201/${p}/CommandSheet.png`;
  const SHEET_VALUES = { Gravity: [0, 1, 2, 4, 5, 6], Metal: [0, 1, 2, 3, 5, 6] };
  function idb() {
    return new Promise((res, rej) => {
      const r = indexedDB.open("compile-images", 1);
      r.onupgradeneeded = () => r.result.createObjectStore("img");
      r.onsuccess = () => res(r.result);
      r.onerror = () => rej(r.error);
    });
  }
  async function idbAll() {
    const db = await idb();
    return new Promise((res) => {
      const out = {};
      const tx = db.transaction("img", "readonly");
      const st = tx.objectStore("img");
      const c = st.openCursor();
      c.onsuccess = () => {
        const cur = c.result;
        if (cur) {
          out[cur.key] = cur.value;
          cur.continue();
        } else res(out);
      };
      c.onerror = () => res(out);
    });
  }
  async function idbPutMany(map) {
    const db = await idb();
    await new Promise((res, rej) => {
      const tx = db.transaction("img", "readwrite");
      const st = tx.objectStore("img");
      for (const k in map) st.put(map[k], k);
      tx.oncomplete = res;
      tx.onerror = () => rej(tx.error);
    });
  }
  async function idbClear() {
    const db = await idb();
    await new Promise((res) => {
      const tx = db.transaction("img", "readwrite");
      tx.objectStore("img").clear();
      tx.oncomplete = res;
      tx.onerror = res;
    });
  }
  const hasScans = () => Object.keys(IMG).length > 0;
  function refreshImgStatus() {
    const n = Object.keys(IMG).length;
    $("iState").innerHTML = n ? `<span class="ok">Card scans in use for ${n} of 72 cards.</span>` : "Cards are drawn by the app. Download the scans of the real cards below.";
  }
  function progress(v) {
    $("iBar").style.display = v == null ? "none" : "";
    $("iBar").firstElementChild.style.width = Math.round((v || 0) * 100) + "%";
  }
  async function cutSheet(url, cols, rows, cells) {
    // cells: [{index, id}] -> {id: dataURL}
    const r = await fetch(url, { cache: "no-store" });
    if (!r.ok) throw new Error("HTTP " + r.status + " for " + url.split("/").slice(-2).join("/"));
    const bmp = await createImageBitmap(await r.blob());
    const cw = bmp.width / cols,
      ch = bmp.height / rows;
    const W = 375,
      H = Math.round((W * ch) / cw);
    const cv = document.createElement("canvas");
    cv.width = W;
    cv.height = H;
    const g = cv.getContext("2d");
    const out = {};
    for (const { index, id } of cells) {
      const x = (index % cols) * cw,
        y = Math.floor(index / cols) * ch;
      g.clearRect(0, 0, W, H);
      g.drawImage(bmp, x, y, cw, ch, 0, 0, W, H);
      out[id] = cv.toDataURL("image/jpeg", 0.86);
    }
    if (bmp.close) bmp.close();
    return out;
  }
  async function importSheets(jobs) {
    // jobs: [{url, cols, rows, cells}]
    $("iMsg").className = "";
    let done = 0,
      got = {};
    progress(0);
    for (const j of jobs) {
      $("iMsg").textContent = `Downloading ${done + 1} of ${jobs.length}…`;
      const part = await cutSheet(j.url, j.cols, j.rows, j.cells);
      Object.assign(got, part);
      await idbPutMany(part);
      Object.assign(IMG, part);
      done++;
      progress(done / jobs.length);
    }
    progress(null);
    refreshImgStatus();
    return Object.keys(got).length;
  }
  $("bImgFetch").onclick = async () => {
    const jobs = MAIN1.map((p) => {
      const vals = SHEET_VALUES[p] || [0, 1, 2, 3, 4, 5];
      return { url: SHEET(p), cols: 3, rows: 2, cells: vals.map((v, i) => ({ index: i, id: p.toLowerCase() + "-" + v })) };
    });
    try {
      const n = await importSheets(jobs);
      $("iMsg").textContent = "Done: " + n + " card images saved on this device.";
      $("iMsg").className = "ok";
    } catch (e) {
      progress(null);
      $("iMsg").textContent = "Download failed (" + e.message + "). In this preview downloads may be blocked: try it in the Android app.";
      $("iMsg").className = "bad";
    }
  };
  function jobsFromTTS(text) {
    const d = JSON.parse(text);
    const cards = [];
    (function walk(o) {
      if (Array.isArray(o)) o.forEach(walk);
      else if (o && typeof o === "object") {
        if ((o.Name === "Card" || o.Name === "CardCustom") && o.CustomDeck) cards.push(o);
        for (const k in o) if (o[k] && typeof o[k] === "object") walk(o[k]);
      }
    })(d);
    const sheets = {};
    for (const c of cards) {
      const proto = MAIN1.find((p) => p.toLowerCase() === String(c.Nickname || "").trim().toLowerCase());
      const val = parseInt(String(c.Description || "").trim(), 10);
      if (!proto || isNaN(val) || (c.Tags && !c.Tags.includes("Card"))) continue;
      const id = proto.toLowerCase() + "-" + val;
      if (!E.DEF[id]) continue;
      const deckId = Math.floor(c.CardID / 100);
      const deck = c.CustomDeck[deckId] || c.CustomDeck[String(deckId)] || Object.values(c.CustomDeck)[0];
      if (!deck || !deck.FaceURL) continue;
      const key = deck.FaceURL;
      if (!sheets[key]) sheets[key] = { url: key, cols: deck.NumWidth || 1, rows: deck.NumHeight || 1, cells: [] };
      if (!sheets[key].cells.some((x) => x.id === id)) sheets[key].cells.push({ index: c.CardID % 100, id });
    }
    const jobs = Object.values(sheets);
    const n = jobs.reduce((a, j) => a + j.cells.length, 0);
    if (!n) throw new Error("No Main 1 cards found in this file.");
    return jobs;
  }
  $("bImgFile").onclick = () => $("imgFileIn").click();
  $("imgFileIn").onchange = async (ev) => {
    const f = ev.target.files[0];
    ev.target.value = "";
    if (!f) return;
    try {
      const n = await importSheets(jobsFromTTS(await f.text()));
      $("iMsg").textContent = "Done: " + n + " card images saved on this device.";
      $("iMsg").className = "ok";
    } catch (e) {
      progress(null);
      $("iMsg").textContent = e.message;
      $("iMsg").className = "bad";
    }
  };
  $("bImgClear").onclick = async () => {
    for (const k in IMG) delete IMG[k];
    try {
      await idbClear();
    } catch (e) {}
    refreshImgStatus();
    $("iMsg").textContent = "Card images removed.";
    $("iMsg").className = "";
  };
  idbAll()
    .then((m) => {
      Object.assign(IMG, m);
      refreshImgStatus();
      if (G) render();
    })
    .catch(() => refreshImgStatus());
  refreshImgStatus();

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
  const CKEY = "compile.control";
  let controlOn = true;
  try {
    controlOn = localStorage.getItem(CKEY) !== "0";
  } catch (e) {}
  const paintCtl = () => document.querySelectorAll("#ctlSeg button").forEach((x) => x.classList.toggle("on", (x.dataset.ctl === "1") === controlOn));
  document.querySelectorAll("#ctlSeg button").forEach(
    (b) =>
      (b.onclick = () => {
        controlOn = b.dataset.ctl === "1";
        try {
          localStorage.setItem(CKEY, controlOn ? "1" : "0");
        } catch (e) {}
        paintCtl();
      })
  );
  paintCtl();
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
  const ZC = { top: "var(--zt)", middle: "var(--zm)", bottom: "var(--zb)" };
  const ZL = { top: "TOP", middle: "MID", bottom: "BOT" };
  const plain = (h) => String(h || "").replace(/<[^>]*>/g, "").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&#39;/g, "'");

  function startGame(protocols, first) {
    const s = E.newGame({ seed: (Math.random() * 4294967296) >>> 0, protocols, first, names: ["You", "AI"], control: controlOn });
    G = { s, gen: E.game(s), id: ++gameCounter };
    UI = { req: null, sel: null, mode: "up", handSel: [], lastEv: 0, totals: null };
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
        UI.aiReq = req;
        UI.aiThinking = true;
        render();
        await sleep(req.type === "play" ? 900 : 700);
        if (!G || G.id !== id) return;
        ans = E.aiChoose(G.s, req);
        UI.aiReq = null;
      } else {
        UI.aiThinking = false;
        ans = await askHuman(req);
        if (!G || G.id !== id) return;
      }
    }
    if (G && G.id === id) {
      UI.req = null;
      render();
      setTimeout(showGameOver, 900);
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
      if (req.type === "play") UI.mode = req.plays.some((p) => p.up) ? "up" : "down";
      render();
      if (req.type === "choice") setTimeout(() => UI.req === req && sheetChoice(req), 350);
      if (req.type === "reveal") setTimeout(() => UI.req === req && sheetReveal(req), 350);
    });
  }

  // zone state of a card: "on" | "off" | "none"
  function zones(id, where) {
    // where: {up, covered, inHand}
    const t = textOf(id);
    const z = {};
    for (const k of ["top", "middle", "bottom"]) {
      if (!t[k]) {
        z[k] = "none";
        continue;
      }
      if (where.inHand) z[k] = "on";
      else if (!where.up) z[k] = "off";
      else if (k === "bottom" && where.covered) z[k] = "off";
      else if (k === "middle" && where.covered) z[k] = "off";
      else z[k] = "on";
    }
    return z;
  }
  function currentSource() {
    const r = UI.req || UI.aiReq;
    return r && r.source ? r.source : null;
  }
  function cardHTML(s, p, l, c, i, len) {
    const covered = i < len - 1;
    const mine = p === 0;
    const req = UI.req;
    const target = req && req.type === "card" && req.options.includes(c.uid);
    const src = currentSource();
    const cls = ["card"];
    if (!covered) cls.push("big");
    else if (len > 7) cls.push("tiny");
    if (!c.up) cls.push("down");
    if (target) cls.push("target");
    let sc = "";
    if (src && src.uid === c.uid) {
      cls.push("src");
      sc = ";--sc:" + ZC[src.zone];
    }
    const v = E.cardValue(s, p, l, c);
    const d = E.DEF[c.id];
    if (c.up && IMG[c.id]) {
      const z = zones(c.id, { up: true, covered });
      cls.push("scan");
      if (covered) {
        cls.push("cov");
        return `<div class="${cls.join(" ")}" style="--c:${col(c.id)}${sc}" data-uid="${c.uid}"><div class="sc" style="background-image:url('${IMG[c.id]}')"></div>${z.top === "on" ? '<span class="bdg">TOP</span>' : ""}</div>`;
      }
      const ov = (k, cl) => `<div class="zo ${cl} ${z[k] === "off" ? "off" : ""} ${src && src.uid === c.uid && src.zone === k ? "lit" : ""}" data-z="${k}"></div>`;
      return `<div class="${cls.join(" ")}" style="--c:${col(c.id)}${sc}" data-uid="${c.uid}"><img src="${IMG[c.id]}" alt="${esc(E.name(c.id))}">${ov("top", "t")}${ov("middle", "m")}${ov("bottom", "b")}</div>`;
    }
    let head, body = "";
    if (c.up) {
      head = `<span class="v">${d.value}</span><span class="n">${esc(d.protocol)}</span>`;
      const z = zones(c.id, { up: true, covered });
      if (covered) {
        if (z.top === "on") head += `<span class="bdg">TOP</span>`;
      } else {
        const t = textOf(c.id);
        const row = (k, letter, cl) =>
          `<div class="zr ${cl} ${z[k]} ${src && src.uid === c.uid && src.zone === k ? "lit" : ""}" data-z="${k}"><i>${letter}</i><span>${z[k] === "none" ? "" : esc(plain(t[k]))}</span></div>`;
        body = row("top", "T", "t") + row("middle", "M", "m") + row("bottom", "B", "b");
      }
    } else if (mine) head = `<span class="v">${v}</span><span class="n">↓ ${esc(E.name(c.id))}</span>`;
    else head = `<span class="v">${v}</span><span class="n">face-down</span>`;
    const color = c.up ? col(c.id) : "#3b4a5a";
    return `<div class="${cls.join(" ")}" style="--c:${color}${sc}" data-uid="${c.uid}"><div class="ch">${head}</div>${body}</div>`;
  }
  function handCardHTML(c, cls) {
    if (IMG[c.id]) return `<div class="${cls.concat("scan").join(" ")}" style="--c:${col(c.id)}" data-h="${c.uid}"><img src="${IMG[c.id]}" alt="${esc(E.name(c.id))}"></div>`;
    const t = textOf(c.id);
    const d = E.DEF[c.id];
    const zone = (k, letter, cl) =>
      t[k] ? `<div class="hz ${cl} full"><i>${letter}</i><div>${t[k]}</div></div>` : `<div class="hz ${cl} none"><i>${letter}</i></div>`;
    return `<div class="${cls.join(" ")}" style="--c:${col(c.id)}" data-h="${c.uid}"><div class="ch"><span class="v">${d.value}</span><span class="n">${esc(d.protocol)}</span></div>${zone("top", "T", "t")}${zone("middle", "M", "m")}${zone("bottom", "B", "b")}</div>`;
  }
  function render() {
    if (!G) return;
    const prev = UI.skipFlip ? null : snapshot();
    UI.skipFlip = false;
    const s = G.s;
    const req = UI.req;
    const me = s.players[0],
      op = s.players[1];
    const ctl = s.rules && s.rules.control === false ? "off" : s.control == null ? "neutral" : s.control === 0 ? "you" : "AI";
    $("hTitle").innerHTML =
      s.winner != null ? "Game over" : `Turn ${s.turn} · ${s.current === 0 ? "<b>Your turn</b>" : '<b class="op">AI\'s turn</b>'}`;
    $("opInfo").innerHTML = `<span>AI · hand <b>${op.hand.length}</b></span><span>deck <b>${op.deck.length}</b> · trash <b>${op.trash.length}</b></span><span>Control: <b>${ctl}</b></span>`;
    $("meInfo").innerHTML = `<span>You · deck <b>${me.deck.length}</b> · trash <b>${me.trash.length}</b></span><span>${s.noCompile[0] ? "<b class=bad>No compile this turn</b>" : ""}${s.noCompile[1] ? "<b>AI can't compile next turn</b>" : ""}</span>`;

    let tlines = [];
    if (req && req.type === "line") tlines = req.options;
    if (req && req.type === "play" && UI.sel != null)
      tlines = [...new Set(req.plays.filter((p) => p.uid === UI.sel && p.up === (UI.mode === "up")).map((p) => p.line))];

    const totals = [];
    let h = "";
    for (let l = 0; l < 3; l++) {
      const st = op.lines[l];
      h += `<div class="col op ${req && req.type === "line" && tlines.includes(l) ? "tline" : ""}" data-line="${l}" data-p="1">${st.map((c, i) => cardHTML(s, 1, l, c, i, st.length)).join("")}</div>`;
    }
    for (let l = 0; l < 3; l++) {
      const a = E.total(s, 1, l),
        b = E.total(s, 0, l);
      totals.push([a, b]);
      const pm = me.protocols[l],
        po = op.protocols[l];
      const hot = b >= 10 && b > a,
        hotop = a >= 10 && a > b;
      h += `<div class="proto" data-l="${l}">
        <div class="pc op ${po.compiled ? "done" : ""}" style="--c:${COLORS[po.name]}"><span>${po.name}</span><i>${po.compiled ? "✓" : ""}</i></div>
        <div class="tot ${hot ? "hot" : ""} ${hotop ? "hotop" : ""}"><span class="a ${a > b ? "lead" : ""}" data-t="a${l}">${a}</span><small style="color:var(--dim)">L${l + 1}</small><span class="b ${b > a ? "lead" : ""}" data-t="b${l}">${b}</span></div>
        <div class="pc ${pm.compiled ? "done" : ""}" style="--c:${COLORS[pm.name]}"><span>${pm.name}</span><i>${pm.compiled ? "✓" : ""}</i></div>
      </div>`;
    }
    for (let l = 0; l < 3; l++) {
      const st = me.lines[l];
      h += `<div class="col me ${tlines.includes(l) ? "tline" : ""}" data-line="${l}" data-p="0">${st.map((c, i) => cardHTML(s, 0, l, c, i, st.length)).join("")}</div>`;
    }
    $("board").innerHTML = h;
    $("board").classList.toggle("scans", hasScans());
    document.querySelectorAll(".col.me").forEach((c) => (c.scrollTop = c.scrollHeight));
    document.querySelectorAll(".col.op").forEach((c) => (c.scrollTop = -c.scrollHeight));

    let hh = "";
    for (const c of me.hand) {
      const cls = ["hc"];
      if (req && req.type === "play") {
        if (!req.plays.some((p) => p.uid === c.uid)) cls.push("dim");
        if (UI.sel === c.uid) cls.push("sel");
      }
      if (req && req.type === "hand" && UI.handSel.includes(c.uid)) cls.push("mark");
      hh += handCardHTML(c, cls);
    }
    $("hand").innerHTML = hh || '<div style="color:var(--dim);padding:8px">No cards in hand</div>';

    renderPanel();
    animate(totals, prev);
  }

  // ---------- animations ----------
  function animate(totals, prev) {
    const s = G.s;
    const evs = (s.events || []).filter((e) => e.id > UI.lastEv);
    if (prev) motion(prev, evs);
    if (s.events && s.events.length) UI.lastEv = s.events[s.events.length - 1].id;
    let k = 0;
    const later = (el, cls) => {
      if (!el) return;
      el.style.animationDelay = k * 110 + "ms";
      el.classList.add(cls);
    };
    const cardEl = (uid) => document.querySelector(`.card[data-uid="${uid}"]`);
    const colEl = (p, l) => document.querySelector(`.col[data-p="${p}"][data-line="${l}"]`);
    for (const e of evs) {
      if (e.t === "play" || e.t === "shift" || e.t === "flip") {
        // card movement and flips are animated by motion() below
      } else if (e.t === "activate") {
        const el = cardEl(e.uid);
        if (el) {
          el.style.setProperty("--sc", ZC[e.zone]);
          later(el, "a-act");
          const zr = el.querySelector(`.zr[data-z="${e.zone}"], .zo[data-z="${e.zone}"]`);
          if (zr) later(zr, "a-zone");
        }
      } else if (e.t === "delete" || e.t === "return") {
        const ps = e.p === -1 ? [0, 1] : [e.p];
        for (const p of ps) later(colEl(p, e.l), e.t === "delete" ? "a-hit" : "a-ret");
      } else if (e.t === "compile") {
        later(document.querySelector(`.proto[data-l="${e.l}"]`), "a-compile");
        toast(e.p === 0 ? "COMPILED!" : "AI COMPILED", e.p === 0 ? "var(--hot)" : "var(--op)");
      } else if (e.t === "turn") {
        if (!evs.some((x) => x.t === "compile")) toast(e.p === 0 ? "YOUR TURN" : "AI TURN", e.p === 0 ? "var(--me)" : "var(--op)");
      } else if (e.t === "control") {
        toast(e.p === 0 ? "CONTROL: YOU" : "CONTROL: AI", "var(--zt)");
      }
      k++;
    }
    if (UI.totals)
      totals.forEach(([a, b], l) => {
        if (UI.totals[l][0] !== a) document.querySelector(`[data-t="a${l}"]`).classList.add("a-bump");
        if (UI.totals[l][1] !== b) document.querySelector(`[data-t="b${l}"]`).classList.add("a-bump");
      });
    UI.totals = totals;
  }
  // ---------- real card motion ----------
  const EASE = "cubic-bezier(.2,.8,.2,1)";
  const reduced = window.matchMedia && matchMedia("(prefers-reduced-motion: reduce)").matches;
  function snapshot() {
    const board = new Map(),
      hand = new Map();
    document.querySelectorAll("#board .card[data-uid]").forEach((el) => board.set(+el.dataset.uid, { r: el.getBoundingClientRect(), html: el.outerHTML }));
    document.querySelectorAll("#hand .hc[data-h]").forEach((el) => hand.set(+el.dataset.h, { r: el.getBoundingClientRect(), html: el.outerHTML }));
    if (UI.dragRect) {
      hand.set(UI.dragRect.uid, { r: UI.dragRect.r, html: "" });
      UI.dragRect = null;
    }
    return { board, hand, op: $("opInfo").getBoundingClientRect() };
  }
  function ghost(html, r) {
    const t = document.createElement("template");
    t.innerHTML = html.trim();
    const g = t.content.firstElementChild;
    if (!g) return null;
    g.classList.remove("target", "src", "sel", "insp");
    Object.assign(g.style, { left: r.left + "px", top: r.top + "px", width: r.width + "px", height: r.height + "px" });
    $("fx").appendChild(g);
    return g;
  }
  function fromTo(el, from, opts = {}) {
    const r = el.getBoundingClientRect();
    if (!r.width || !from.width) return;
    const dx = from.left - r.left,
      dy = from.top - r.top,
      sx = from.width / r.width,
      sy = from.height / r.height;
    if (Math.abs(dx) + Math.abs(dy) < 2 && Math.abs(sx - 1) < 0.04 && !opts.fade) return;
    el.animate(
      [
        { transformOrigin: "0 0", transform: `translate(${dx}px,${dy}px) scale(${sx},${sy})`, opacity: opts.fade ? 0 : 1 },
        { transformOrigin: "0 0", transform: "none", opacity: 1 },
      ],
      { duration: opts.ms || 460, easing: EASE, delay: opts.delay || 0, fill: "backwards" }
    );
  }
  function shatter(html, r, delay) {
    for (const half of [0, 1]) {
      const g = ghost(html, r);
      if (!g) return;
      g.style.clipPath = half ? "polygon(52% 0,100% 0,100% 100%,38% 100%)" : "polygon(0 0,52% 0,38% 100%,0 100%)";
      const a = g.animate(
        [
          { transform: "none", opacity: 1, filter: "none" },
          { offset: 0.25, transform: "scale(1.04)", opacity: 1, filter: "brightness(2.2) saturate(0)" },
          { transform: `translate(${half ? 34 : -34}px,48px) rotate(${half ? 20 : -20}deg) scale(.8)`, opacity: 0, filter: "brightness(1.5) saturate(0)" },
        ],
        { duration: 680, easing: "cubic-bezier(.5,0,.8,.4)", delay, fill: "both" }
      );
      a.onfinish = () => g.remove();
    }
  }
  function flyTo(html, r, to, delay) {
    const g = ghost(html, r);
    if (!g) return;
    const dx = to.left + to.width / 2 - (r.left + r.width / 2),
      dy = to.top + to.height / 2 - (r.top + r.height / 2);
    const a = g.animate([{ transform: "none", opacity: 1 }, { transform: `translate(${dx}px,${dy}px) scale(.35)`, opacity: 0 }], {
      duration: 500,
      easing: "cubic-bezier(.5,0,.75,0)",
      delay,
      fill: "both",
    });
    a.onfinish = () => g.remove();
  }
  function flip3d(el, oldHtml, oldR, delay) {
    const g = ghost(oldHtml, oldR);
    const half = 210;
    if (g) {
      const a = g.animate([{ transform: "perspective(700px) rotateY(0)" }, { transform: "perspective(700px) rotateY(90deg)" }], {
        duration: half,
        easing: "ease-in",
        delay,
        fill: "both",
      });
      a.onfinish = () => g.remove();
    }
    el.animate(
      [
        { transform: "perspective(700px) rotateY(-90deg)", visibility: "hidden", offset: 0 },
        { transform: "perspective(700px) rotateY(-90deg)", visibility: "visible", offset: 0.001 },
        { transform: "perspective(700px) rotateY(0)" },
      ],
      { duration: half, easing: "ease-out", delay: delay + half, fill: "backwards" }
    );
  }
  function motion(prev, evs) {
    if (reduced) return;
    const s = G.s;
    const flips = new Set(evs.filter((e) => e.t === "flip").map((e) => e.uid));
    const nowBoard = new Map();
    document.querySelectorAll("#board .card[data-uid]").forEach((el) => nowBoard.set(+el.dataset.uid, el));
    const nowHand = new Map();
    document.querySelectorAll("#hand .hc[data-h]").forEach((el) => nowHand.set(+el.dataset.h, el));
    let k = 0;
    // cards on the board: moved, played or flipped
    nowBoard.forEach((el, uid) => {
      const was = prev.board.get(uid);
      if (was && flips.has(uid)) {
        fromTo(el, was.r);
        flip3d(el, was.html, was.r, 0);
      } else if (was) fromTo(el, was.r);
      else if (prev.hand.has(uid)) fromTo(el, prev.hand.get(uid).r, { ms: 420 });
      else {
        const f = E.find(s, uid);
        // from the opponent's hand, or from a deck (top-deck plays)
        const src = f && f.p === 1 ? { left: prev.op.left + prev.op.width / 2 - 30, top: prev.op.top, width: 60, height: 20 } : null;
        if (src) fromTo(el, src, { fade: true, ms: 480, delay: (k++ % 4) * 60 });
        else el.animate([{ transform: "translateY(24px) scale(.85)", opacity: 0 }, { transform: "none", opacity: 1 }], { duration: 380, easing: EASE, delay: (k++ % 4) * 60, fill: "backwards" });
      }
    });
    // cards that left the board
    let d = 0;
    prev.board.forEach((was, uid) => {
      if (nowBoard.has(uid)) return;
      if (nowHand.has(uid)) return; // back to my hand: animated below
      if (s.players[1].hand.some((c) => c.uid === uid)) flyTo(was.html, was.r, prev.op, 0);
      else shatter(was.html, was.r, (d++ % 6) * 45);
    });
    // cards arriving in my hand
    let n = 0;
    nowHand.forEach((el, uid) => {
      if (prev.hand.has(uid)) return fromTo(el, prev.hand.get(uid).r, { ms: 300 });
      if (prev.board.has(uid)) return fromTo(el, prev.board.get(uid).r, { ms: 480 });
      el.animate([{ transform: "translateY(60px) rotate(6deg)", opacity: 0 }, { transform: "none", opacity: 1 }], {
        duration: 420,
        easing: EASE,
        delay: n++ * 80,
        fill: "backwards",
      });
    });
  }
  window.addEventListener("resize", () => {
    if (G && $("game").classList.contains("on")) {
      UI.skipFlip = true;
      render();
    }
  });

  // ---------- drag a card from the hand onto a line ----------
  let drag = null;
  const handHorizontal = () => {
    const h = $("hand");
    return getComputedStyle(h).flexWrap !== "wrap";
  };
  $("hand").addEventListener("pointerdown", (ev) => {
    const el = ev.target.closest(".hc");
    const req = UI.req;
    if (!el || !req || req.type !== "play") return;
    const uid = +el.dataset.h;
    if (!req.plays.some((p) => p.uid === uid)) return;
    drag = { uid, el, x0: ev.clientX, y0: ev.clientY, started: false, pid: ev.pointerId };
  });
  window.addEventListener("pointermove", (ev) => {
    if (!drag || ev.pointerId !== drag.pid) return;
    const dx = ev.clientX - drag.x0,
      dy = ev.clientY - drag.y0;
    if (!drag.started) {
      const horiz = handHorizontal();
      const along = Math.abs(horiz ? dx : dy),
        across = Math.abs(horiz ? dy : dx);
      if (across > 10 && across > along) startDrag(ev);
      else if (along > 14) drag = null;
      return;
    }
    ev.preventDefault();
    drag.g.style.transform = `translate(${dx}px,${dy}px) rotate(${Math.max(-8, Math.min(8, dx / 25))}deg) scale(1.05)`;
    const under = document.elementFromPoint(ev.clientX, ev.clientY);
    const col = under && under.closest(".col.me.tline");
    document.querySelectorAll(".col.drop").forEach((c) => c !== col && c.classList.remove("drop"));
    if (col) col.classList.add("drop");
    drag.over = col ? +col.dataset.line : null;
  });
  function startDrag(ev) {
    clearTimeout(pressTimer);
    pressed = true;
    drag.started = true;
    UI.sel = drag.uid;
    const req = UI.req;
    const canUp = req.plays.some((p) => p.uid === drag.uid && p.up);
    const canDown = req.plays.some((p) => p.uid === drag.uid && !p.up);
    if (UI.mode === "up" && !canUp && canDown) UI.mode = "down";
    if (UI.mode === "down" && !canDown && canUp) UI.mode = "up";
    UI.skipFlip = true;
    render();
    const el = document.querySelector(`#hand .hc[data-h="${drag.uid}"]`);
    if (!el) return (drag = null);
    const r = el.getBoundingClientRect();
    drag.r = r;
    drag.g = ghost(el.outerHTML, r);
    drag.g.classList.add("drag");
    el.classList.add("lift");
    try {
      el.setPointerCapture(ev.pointerId);
    } catch (e) {}
  }
  function endDrag(cancelled) {
    const d = drag;
    drag = null;
    document.querySelectorAll(".col.drop").forEach((c) => c.classList.remove("drop"));
    if (!d || !d.started) return;
    const req = UI.req;
    const pl = !cancelled && d.over != null && req && req.type === "play" ? req.plays.find((p) => p.uid === d.uid && p.line === d.over && p.up === (UI.mode === "up")) : null;
    if (pl) {
      UI.dragRect = { uid: d.uid, r: d.g.getBoundingClientRect() };
      d.g.remove();
      UI.resolve(pl);
      return;
    }
    // not a legal line: the card goes back to the hand
    const a = d.g.animate([{ transform: d.g.style.transform }, { transform: "none" }], { duration: 260, easing: EASE });
    a.onfinish = () => {
      d.g.remove();
      const el = document.querySelector(`#hand .hc[data-h="${d.uid}"]`);
      if (el) el.classList.remove("lift");
    };
  }
  window.addEventListener("pointerup", (ev) => drag && ev.pointerId === drag.pid && endDrag(false));
  window.addEventListener("pointercancel", (ev) => drag && ev.pointerId === drag.pid && endDrag(true));

  let toastTimer = null;
  function toast(text, color) {
    const t = $("toast");
    t.textContent = text;
    t.style.setProperty("--tc", color);
    t.classList.remove("show");
    void t.offsetWidth;
    t.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.classList.remove("show"), 1200);
  }

  // ---------- panel ----------
  function srcChip(src) {
    if (!src) return "";
    const f = E.find(G.s, src.uid);
    const id = f ? f.c.id : null;
    if (!id) return "";
    return `<span class="srcchip" style="--sc:${ZC[src.zone]}">${esc(E.name(id))} <i>${ZL[src.zone]}</i></span>`;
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
      prompt = srcChip(currentSource()) + esc(s.log.slice(-1)[0] || "") + (UI.aiThinking ? " · AI is thinking…" : "");
    } else if (req.type === "play") {
      prompt = srcChip(req.source) + esc(req.prompt === "Play a card or refresh" ? "Your turn: play a card or refresh" : req.prompt);
      if (UI.sel != null) prompt = "Tap a highlighted line";
      const anyUp = req.plays.some((p) => p.up),
        anyDown = req.plays.some((p) => !p.up);
      if (req.plays.length) {
        btns += `<button data-b="up" class="${UI.mode === "up" ? "on" : ""}" ${anyUp ? "" : "disabled"}>▲ Face up</button>`;
        btns += `<button data-b="down" class="${UI.mode === "down" ? "on" : ""}" ${anyDown ? "" : "disabled"}>▼ Face down</button>`;
      }
      if (req.canRefresh) btns += `<button data-b="refresh">Refresh</button>`;
    } else if (req.type === "card") {
      prompt = srcChip(req.source) + esc(req.prompt);
      if (req.optional) btns += `<button data-b="skip">Skip</button>`;
    } else if (req.type === "line") {
      prompt = srcChip(req.source) + esc(req.prompt) + " — tap a highlighted line";
      if (req.optional) btns += `<button data-b="skip">Skip</button>`;
    } else if (req.type === "hand") {
      prompt = srcChip(req.source) + esc(req.prompt) + ` (${UI.handSel.length} selected)`;
      const ok = UI.handSel.length >= req.min && UI.handSel.length <= req.max;
      btns += `<button data-b="confirm" class="pri" ${ok ? "" : "disabled"}>${UI.handSel.length || req.min ? "Confirm" : "Don't discard"}</button>`;
    } else if (req.type === "choice" || req.type === "reveal") {
      prompt = srcChip(req.source) + esc(req.prompt);
      btns += `<button data-b="reopen">Show options</button>`;
    }
    $("prompt").innerHTML = prompt;
    $("prompt").className = waitCls ? "wait" : "";
    $("pbtn").innerHTML = btns;
    $("pbtn").style.display = btns ? "" : "none";
  }

  // ---------- zoomed card ----------
  function zoomHTML(id, where) {
    const d = E.DEF[id];
    const t = textOf(id);
    const z = zones(id, where);
    const status = {
      top: where.inHand ? "while face-up" : z.top === "on" ? "active" : "off · face-down",
      middle: where.inHand ? "when played face-up" : !where.up ? "off · face-down" : where.covered ? "covered" : "on play, flip or uncover",
      bottom: where.inHand ? "while uncovered" : !where.up ? "off · face-down" : where.covered ? "off · covered" : "active",
    };
    if (IMG[id]) {
      const ov = (k, cl) => `<div class="zo ${cl} ${!where.inHand && z[k] === "off" ? "off" : ""}"></div>`;
      const chip = (k, cl, label) =>
        t[k] ? `<span class="${!where.inHand && z[k] === "on" ? "on" : ""}" style="--zc:var(--z${cl})"><b>${label}</b>${status[k]}</span>` : "";
      return `<div class="zc scanz"><div class="zimg"><img src="${IMG[id]}" alt="${esc(E.name(id))}">${ov("top", "t")}${ov("middle", "m")}${ov("bottom", "b")}</div><div class="zst">${chip("top", "t", "TOP")}${chip("middle", "m", "MID")}${chip("bottom", "b", "BOT")}</div>${where.foot ? `<div class="foot">${where.foot}</div>` : ""}</div>`;
    }
    const box = (k, cl, label) =>
      `<div class="zz ${cl} ${t[k] ? "" : "none"}"><div class="lab"><i>${label}</i>${t[k] ? `<em class="${z[k] === "on" && !where.inHand ? "on" : ""}">${status[k]}</em>` : ""}</div><p>${t[k] || "No effect."}</p></div>`;
    return `<div class="zc" style="--c:${col(id)}"><div class="zh"><b>${d.value}</b><span style="color:${col(id)}">${esc(d.protocol)}</span></div>${box("top", "t", "TOP")}${box("middle", "m", "MIDDLE")}${box("bottom", "b", "BOTTOM")}${where.foot ? `<div class="foot">${where.foot}</div>` : ""}</div>`;
  }
  function openZoom(html) {
    $("zoom").innerHTML = html;
    $("zoom").classList.add("on");
  }
  $("zoom").onclick = () => $("zoom").classList.remove("on");
  function zoomField(uid) {
    const s = G.s;
    const f = E.find(s, uid);
    if (!f) return;
    const v = E.cardValue(s, f.p, f.l, f.c);
    if (!f.c.up && f.p === 1) {
      openZoom(`<div class="zc" style="--c:#3b4a5a"><div class="zh"><b>${v}</b><span>Face-down card</span></div><div class="foot">Worth ${v} points. Its effects are off.</div></div>`);
      return;
    }
    openZoom(zoomHTML(f.c.id, { up: f.c.up, covered: f.covered, foot: f.c.up ? "" : `Your face-down card, worth ${v} points. Its effects are off.` }));
  }
  function zoomHand(uid) {
    const c = G.s.players[0].hand.find((x) => x.uid === uid);
    if (c) openZoom(zoomHTML(c.id, { inHand: true }));
  }

  // long press = zoom, works in every mode
  let pressTimer = null,
    pressed = false;
  function bindPress(el) {
    el.addEventListener("pointerdown", (ev) => {
      pressed = false;
      const t = ev.target.closest(".card,.hc");
      if (!t) return;
      clearTimeout(pressTimer);
      pressTimer = setTimeout(() => {
        pressed = true;
        if (t.dataset.uid) zoomField(+t.dataset.uid);
        else zoomHand(+t.dataset.h);
      }, 450);
    });
    for (const n of ["pointerup", "pointercancel", "pointerleave"]) el.addEventListener(n, () => clearTimeout(pressTimer));
    el.addEventListener("pointermove", (ev) => {
      if (drag && drag.started) clearTimeout(pressTimer);
    });
    el.addEventListener("contextmenu", (e) => e.preventDefault());
  }
  bindPress($("board"));
  bindPress($("hand"));

  $("board").onclick = (ev) => {
    if (!G || pressed) return;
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
    if (cardEl) zoomField(+cardEl.dataset.uid);
  };
  $("hand").onclick = (ev) => {
    const el = ev.target.closest(".hc");
    if (!el || !G || pressed) return;
    const uid = +el.dataset.h;
    const req = UI.req;
    if (req && req.type === "play") {
      if (!req.plays.some((p) => p.uid === uid)) return zoomHand(uid);
      UI.sel = UI.sel === uid ? null : uid;
      const canUp = req.plays.some((p) => p.uid === uid && p.up);
      const canDown = req.plays.some((p) => p.uid === uid && !p.up);
      if (UI.mode === "up" && !canUp && canDown) UI.mode = "down";
      if (UI.mode === "down" && !canDown && canUp) UI.mode = "up";
    } else if (req && req.type === "hand") {
      const i = UI.handSel.indexOf(uid);
      if (i >= 0) UI.handSel.splice(i, 1);
      else if (UI.handSel.length < req.max) UI.handSel.push(uid);
    } else return zoomHand(uid);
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
    openSheet(`<h3>${srcChip(req.source)} ${esc(req.prompt)}</h3>` + req.options.map((o, i) => `<button data-opt="${i}">${esc(o.label)}</button>`).join(""));
  }
  function sheetReveal(req) {
    const cards = req.cards.length ? req.cards.map((id) => zoomHTML(id, { inHand: true })).join("") : "<p>No cards in hand.</p>";
    openSheet(`<h3>${esc(req.prompt)}</h3><div style="display:flex;flex-direction:column;gap:8px">${cards}</div><button class="pri" data-act="ok">OK</button>`);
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
    openSheet(`<h3>Menu</h3>${orientPlugin ? `<div style="color:var(--dim);font-size:13px">Screen</div><div class="oseg"><button data-o="auto" class="${orient === "auto" ? "on" : ""}">Auto</button><button data-o="portrait" class="${orient === "portrait" ? "on" : ""}">Portrait</button><button data-o="landscape" class="${orient === "landscape" ? "on" : ""}">Landscape</button></div>` : ""}<button data-act="close">Back to game</button><button data-act="tomenu">Main menu (keep game)</button><button data-act="quit">Quit this game</button>`);
  function showGameOver() {
    if (!G) return;
    const w = G.s.winner;
    openSheet(
      `<div class="big" style="color:${w === 0 ? "var(--me)" : "var(--op)"}">${w === 0 ? "YOU WIN" : w === 1 ? "AI WINS" : "DRAW"}</div><p style="text-align:center;color:var(--dim);margin:0">Finished on turn ${G.s.turn}.</p><button class="pri" data-act="again">Play again</button><button data-act="tomenu">Main menu</button><button data-act="close">Look at the board</button>`
    );
  }

  // ---------- screen orientation (Android app only) ----------
  // Auto follows the phone's rotation setting; Portrait / Landscape lock the app even with auto-rotate off.
  const OKEY = "compile.orientation";
  const capApp = !!(window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform());
  let orientPlugin = null;
  try {
    if (capApp) orientPlugin = (window.Capacitor.Plugins && window.Capacitor.Plugins.ScreenOrientation) || window.Capacitor.registerPlugin("ScreenOrientation");
  } catch (e) {}
  let orient = "auto";
  try {
    orient = localStorage.getItem(OKEY) || "auto";
  } catch (e) {}
  function applyOrient() {
    document.querySelectorAll(".oseg button").forEach((b) => b.classList.toggle("on", b.dataset.o === orient));
    if (!orientPlugin) return;
    const p = orient === "auto" ? orientPlugin.unlock() : orientPlugin.lock({ orientation: orient });
    if (p && p.catch) p.catch(() => {});
  }
  function setOrient(o) {
    orient = o;
    try {
      localStorage.setItem(OKEY, o);
    } catch (e) {}
    applyOrient();
  }
  if (orientPlugin) $("orientBox").style.display = "";
  document.addEventListener("click", (ev) => {
    const b = ev.target.closest(".oseg button");
    if (b) setOrient(b.dataset.o);
  });
  applyOrient();

  // ---------- app updates (Android app only) ----------
  // At start-up the app looks at the GitHub release "latest": if its build number is higher than this
  // app's, it offers to download the new APK (opened in the phone's browser, then installed over this one).
  const BUILD = +window.APP_BUILD || 0;
  const RELEASE_API = "https://api.github.com/repos/knightofgemini/re-compile/releases/tags/latest";
  const APK_URL = "https://github.com/knightofgemini/re-compile/releases/download/latest/Compile.apk";
  $("buildInfo").textContent = BUILD ? "Build " + BUILD : "";
  const isApp = !!(window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform());
  if (isApp && BUILD) {
    setTimeout(() => {
      fetch(RELEASE_API, { headers: { Accept: "application/vnd.github+json" } })
        .then((r) => (r.ok ? r.json() : null))
        .then((j) => {
          if (!j) return;
          const m = String((j.name || "") + " " + (j.body || "")).match(/build[:\s]+(\d+)/i);
          const latest = m ? +m[1] : 0;
          const asset = (j.assets || []).find((a) => /\.apk$/i.test(a.name));
          if (!latest || latest <= BUILD || !asset || asset.state !== "uploaded") return;
          showUpdate(latest, asset.browser_download_url || APK_URL);
        })
        .catch(() => {});
    }, 1500);
  }
  function showUpdate(latest, url) {
    const box = document.createElement("div");
    box.id = "upd";
    box.innerHTML = `<div class="ub"><h3>New version available</h3><p>Build ${latest} is out (you have build ${BUILD}). Download and install it now?</p><div class="ur"><button data-u="later">Later</button><button class="pri" data-u="go">Install</button></div></div>`;
    document.body.appendChild(box);
    box.onclick = (ev) => {
      const b = ev.target.closest("button");
      if (!b && ev.target !== box) return;
      box.remove();
      if (b && b.dataset.u === "go") location.href = url;
    };
  }

  refreshTextStatus();
}
