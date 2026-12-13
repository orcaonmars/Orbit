// A brushed copper surface. Draw in polar coordinates around an offset,
// tilted ellipse so that even extreme crops follow the Orbit mark.
import sharp from "sharp";
const size = 2400;
const rgb = Buffer.alloc(size * size * 3);
let seed = 53;
const random = () =>
  (seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 2 ** 32;
for (let y = 0; y < size; y++)
  for (let x = 0; x < size; x++) {
    const u = x / size - 0.65,
      v = y / size - 0.46;
    const a = (u * 0.9 - v * 0.436) * 1.46,
      b = (u * 0.436 + v * 0.9) * 3.5;
    const radius = Math.hypot(a, b),
      angle = Math.atan2(b, a);
    const r = radius + 0.044 * Math.sin(3 * angle + 1);
    const spec = Math.pow(0.5 + 0.5 * Math.cos(3 * angle + r * 1.1 - 2), 4);
    let light = 0.09 * Math.exp(-radius * radius * 1.3);
    for (const edge of [0.81, 0.86, 0.882, 0.99, 1.24, 1.25, 1.29, 1.47]) {
      const d = r - edge;
      light +=
        (0.06 + 0.94 * spec) *
        (0.72 * Math.exp(-Math.abs(d) * 640) +
          (d < 0 ? 0.37 * Math.exp(29 * d) : 0.056 * Math.exp(-17 * d)));
    }
    light *= 0.92 + 0.055 * Math.sin(920 * r) + 0.025 * Math.sin(410 * r);
    const noise = (random() + random() - 1) * 5;
    let i = (y * size + x) * 3;
    rgb[i++] = Math.min(255, 14 + light * 275 + noise);
    rgb[i++] = Math.min(255, 13 + light * 145 + light ** 2 * 60 + noise);
    rgb[i] = Math.min(255, 13 + light * 66 + light ** 2 * 71 + noise);
  }
await sharp(rgb, { raw: { width: size, height: size, channels: 3 } })
  .jpeg({ quality: 95, chromaSubsampling: "4:4:4" })
  .toFile("public/silk.jpg");
