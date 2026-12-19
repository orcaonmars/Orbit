import { copyFileSync, mkdirSync } from "node:fs";
import { followUp, score } from "./score.mjs";

// Copy Orbit's own two fonts, their licenses and the site mark without conversion.
mkdirSync("public/fonts", { recursive: true });
for (const file of [
  "mark.svg",
  "fonts/geist_variable.ttf",
  "fonts/instrument_serif_regular.ttf",
  "fonts/OFL-Geist.txt",
  "fonts/OFL-InstrumentSerif.txt",
]) {
  copyFileSync("../../site/" + file, "public/" + file);
}
score(false);
score(true);
followUp();
