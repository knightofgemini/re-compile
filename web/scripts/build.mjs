// Builds www/index.html: one self-contained page used by the browser and by the Android app.
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
const src = (f) => readFileSync(new URL("../src/" + f, import.meta.url), "utf8");
const cards = JSON.parse(src("cards-placeholder.json")).cards;
const build = +(process.env.APP_BUILD || 0);
const html = src("index.src.html")
  .replace("/*BUILD*/", () => String(build))
  .replace("/*CARDS*/", () => JSON.stringify(cards))
  .replace("/*ENGINE*/", () => src("engine.js"))
  .replace("/*UI*/", () => src("ui.js"));
mkdirSync(new URL("../www", import.meta.url), { recursive: true });
writeFileSync(new URL("../www/index.html", import.meta.url), html);
console.log("www/index.html written (" + html.length + " bytes, build " + build + ")");
