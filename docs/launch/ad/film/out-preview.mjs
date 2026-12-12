import { bundle } from "@remotion/bundler";
import { getCompositions, renderStill, openBrowser } from "@remotion/renderer";
import { mkdirSync } from "node:fs";
import sharp from "sharp";
// Sample sustained typography as well as the first frame, cuts and final hold.
const frames = [
  0, 56, 90, 113, 196, 273,
  407, 454, 500, 555, 620, 710,
  825, 887, 950, 1046, 1175, 1252,
  1394, 1415, 1493, 1494, 1552, 1613,
  1614, 1631, 1644, 1662, 1780, 1859,
];
mkdirSync("out", { recursive: true });
const serveUrl = await bundle({ entryPoint: "src/index.ts" });
const puppeteerInstance = await openBrowser("chrome");
try {
  for (const composition of await getCompositions(serveUrl, {
    puppeteerInstance,
  })) {
    if (composition.id === "Poster") continue;
    const portrait = composition.height > composition.width;
    const columns = portrait ? 6 : 5;
    const width = composition.width / 5;
    const height = composition.height / 5;
    const tiles = [];
    for (const [index, frame] of frames.entries()) {
      console.log(composition.id, frame);
      const output = "out/" + composition.id + frame + ".png";
      await renderStill({
        serveUrl,
        composition,
        puppeteerInstance,
        frame,
        scale: 0.4,
        output,
      });
      tiles.push({
        input: await sharp(output).resize(width, height).png().toBuffer(),
        left: (index % columns) * (width + 3),
        top: Math.floor(index / columns) * (height + 3),
      });
    }
    await sharp({
      create: {
        width: columns * (width + 3) - 3,
        height: Math.ceil(frames.length / columns) * (height + 3) - 3,
        channels: 3,
        background: "#4c4946",
      },
    }).composite(tiles).jpeg({ quality: 94 }).toFile("out/" + composition.id + ".jpg");
  }
} finally {
  await puppeteerInstance.close({ silent: true });
}
