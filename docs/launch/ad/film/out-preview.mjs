import { bundle } from "@remotion/bundler";
import { getCompositions, renderStill, openBrowser } from "@remotion/renderer";
import { mkdirSync } from "node:fs";
import sharp from "sharp";
// Sample sustained typography as well as the first frame, cuts and final hold.
const frames = [
  0, 87, 186, 256, 310, 380, 440, 510, 615, 680, 740, 810, 904, 987, 1040, 1120,
  1200, 1285, 1335, 1380, 1440, 1500, 1570, 1620, 1690, 1785, 1840, 1895, 1975,
  2099,
];
mkdirSync("out", { recursive: true });
const serveUrl = await bundle({ entryPoint: "src/index.ts" });
const puppeteerInstance = await openBrowser("chrome");
try {
  for (const composition of await getCompositions(serveUrl, {
    puppeteerInstance,
  })) {
    if (composition.durationInFrames === 1) continue;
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
    })
      .composite(tiles)
      .jpeg({ quality: 94 })
      .toFile("out/" + composition.id + ".jpg");
  }
} finally {
  await puppeteerInstance.close({ silent: true });
}
