import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

globalThis.COMPILE_CARDS = JSON.parse(readFileSync(new URL("../src/cards-placeholder.json", import.meta.url), "utf8")).cards;
await import("../src/engine.js");
const E = globalThis.Engine;

function protos() {
  const a = E.PROTOCOLS.slice().sort(() => Math.random() - 0.5);
  return [a.slice(0, 3), a.slice(3, 6)];
}
function play(choosers, seed) {
  const s = E.newGame({ seed, protocols: protos(), first: seed % 2 });
  const g = E.game(s);
  let r = g.next(), steps = 0;
  while (!r.done) {
    assert.ok(++steps < 20000, "too many steps");
    r = g.next(choosers[r.value.player](s, r.value));
    const all = [...(s.limbo || [])];
    for (const P of s.players) { all.push(...P.deck, ...P.hand, ...P.trash); P.lines.forEach((l) => all.push(...l)); }
    assert.equal(all.length, 36, "every card must stay in the game");
    assert.equal(new Set(all.map((c) => c.uid)).size, 36, "no duplicated cards");
  }
  return s;
}

test("72 cards, 12 protocols, 6 cards each", () => {
  assert.equal(E.CARDS.length, 72);
  assert.equal(E.PROTOCOLS.length, 12);
  for (const p of E.PROTOCOLS) assert.equal(E.CARDS.filter((c) => c.protocol === p).length, 6);
});

test("1000 random games finish without errors", () => {
  for (let i = 1; i <= 1000; i++) {
    const s = play([E.randomChoose, E.randomChoose], i * 7919);
    assert.ok(s.winner === 0 || s.winner === 1);
  }
});

test("AI beats random play", () => {
  let wins = 0;
  for (let i = 1; i <= 50; i++) if (play([E.aiChoose, E.randomChoose], i * 104729).winner === 0) wins++;
  assert.ok(wins >= 45, "AI won only " + wins + "/50");
});

test("Control phase can be switched off", () => {
  for (let i = 1; i <= 100; i++) {
    const s = E.newGame({ seed: i * 31, protocols: protos(), first: i % 2, control: false });
    const g = E.game(s);
    let r = g.next();
    while (!r.done) {
      assert.equal(s.control, null, "nobody may take control");
      r = g.next(E.randomChoose(s, r.value));
    }
  }
});
