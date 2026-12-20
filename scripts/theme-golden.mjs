// Writes the expected values of ThemeTest from the desktop app's own theme code (read only).
// node scripts/theme-golden.mjs "../Burock DoCo/src/js/theme.js" > app/src/test/resources/theme-golden.csv
import { readFileSync } from "node:fs";

const source = readFileSync(process.argv[2], "utf8");
const t = await import("data:text/javascript," + encodeURIComponent(source));

const row = (id, background, accent) => {
  const base = t.themeBase(id, { background, accent });
  const vars = t.themeVars(base);
  console.log([id, background, accent, t.readabilityProblem(base) ?? "", ...Object.values(vars)].join(";"));
};

console.log(["id", "background", "accent", "problem", ...Object.keys(t.themeVars(t.THEMES.amber))].join(";"));
t.READY_THEME_IDS.forEach((id) => row(id, "", ""));
// One of each: dark and readable, light and readable, then the three problems.
row("custom", "#17122B", "#F9A8D4");
row("custom", "#FFFFFF", "#FF0000");
row("custom", "#777777", "#7DD3FC");
row("custom", "#0B0A08", "#777777");
row("custom", "#F4F4F8", "#C4B5FD");
// Every pair of swatches, then pairs spread over the whole color space (fixed sequence, so the file is stable).
for (const b of t.BG_SWATCHES) for (const a of t.ACCENT_SWATCHES) row("custom", b, a);
let seed = 819;
const next = () => "#" + (seed = (seed * 1103515245 + 12345) % 2 ** 31, seed >> 7 & 0xffffff).toString(16).padStart(6, "0").toUpperCase();
for (let i = 0; i < 300; i++) row("custom", next(), next());
