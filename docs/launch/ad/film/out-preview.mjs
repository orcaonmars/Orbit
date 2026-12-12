import { bundle } from "@remotion/bundler";
import { getCompositions, renderStill, openBrowser } from "@remotion/renderer";
import { mkdirSync } from "node:fs";
mkdirSync("out", { recursive: true });
const serveUrl = await bundle({ entryPoint: "src/index.ts" });
const puppeteerInstance = await openBrowser("chrome");
try {
  for (const composition of await getCompositions(serveUrl, {
    puppeteerInstance,
  })) {
    for (const frame of [0, 130, 250, 410, 620, 850, 1050, 1200, 1380, 1510, 1660, 1800]) {
      console.log(composition.id, frame);
      await renderStill({
        serveUrl,
        composition,
        puppeteerInstance,
        frame,
        scale: 0.4,
        output: "out/" + composition.id + frame + ".png",
      });
    }
  }
} finally {
  await puppeteerInstance.close({ silent: true });
}
