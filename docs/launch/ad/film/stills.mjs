// Source JPEG stems in the order seen in Orbit. Attribution in README.
import sharp from "sharp";
import { mkdirSync } from "node:fs";
const stems = [
  "ribbonfall-elcap-clouds-cjacoby-sq",
  "vernal-fall-cjacoby-sq",
  "DSC08579-horsetail-fall-cfey-2021-sq",
  "sentinel-rock-and-falls-cjacoby-sq",
  "yosemite-falls-cjacoby-sq",
  "bridalveil-fall-cjacoby-sq",
];
mkdirSync("public/ui", { recursive: true });
for (const [index, stem] of stems.entries()) {
  await sharp("out/" + stem + ".jpg")
    .resize(900, 900, { withoutEnlargement: true })
    .jpeg({ quality: 94 })
    .toFile("public/ui/" + (index + 1) + ".jpg");
}
// Remove Android's system bars, retain the whole app at native resolution.
for (const shot of "actions compare cover selected picker drawer first paper plan project providers search sources switch tray".split(
  " ",
)) {
  const image = sharp("out/screens/" + shot + ".png");
  const { width, height } = await image.metadata();
  if (width !== 1440 || height !== 3024)
    throw Error("Unexpected screen size for " + shot);
  await image
    .extract({ left: 0, top: 144, width, height: 2796 })
    .removeAlpha()
    .png({ compressionLevel: 9 })
    .toFile("public/ui/" + shot + ".png");
}
