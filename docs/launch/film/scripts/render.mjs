import { bundle } from "@remotion/bundler";
import { getCompositions, openBrowser, renderFrames } from "@remotion/renderer";
import { mkdirSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { parseArgs } from "node:util";
import { setTimeout as wait } from "node:timers/promises";
import { strict as assert } from "node:assert";
import { outputs, framesPath, encode, probe } from "./exports.mjs";
import slots from "../src/takes.json" with { type: "json" };
import "./assets.mjs";

const { values } = parseArgs({
  options: {
    fares: { type: "boolean" },
    proof: { type: "boolean" },
    takes: { type: "string" },
    jobs: { type: "string", default: "5" },
  },
});
const jobs = Number(values.jobs);
assert(Number.isInteger(jobs) && jobs >= 1 && jobs <= 16, "Use --jobs=1 through --jobs=16");
const takes = values.takes ? values.takes.split(",") : [];
assert(!values.fares || (!takes.length && !values.proof), "Render the demo fares separately");
for (const id of takes) {
  assert(Object.hasOwn(slots, id), "Select takes by letter, e.g. --takes=A,B");
  const { file, width, height, seconds } = slots[id];
  const media = probe("public/recordings/" + file + ".mp4");
  const [v] = media.streams;
  assert(
    media.streams.length === 1 && v.codec_name === "h264",
    "Provide a silent H.264 take without an audio track",
  );
  assert(
    v.width * height === width * v.height && v.width >= width * 3,
    file + " has the wrong crop or resolution",
  );
  assert(
    (!v.sample_aspect_ratio || v.sample_aspect_ratio === "1:1" || v.sample_aspect_ratio === "N/A") &&
      !v.side_data_list?.some((s) => s.rotation),
    file + " needs square pixels and an upright crop",
  );
  assert(
    v.avg_frame_rate === "60/1" && Number(v.nb_frames) === seconds * 60,
    file + " needs exactly " + seconds * 60 + " frames at 60 fps",
  );
}

// Include the first and last frame of each replacement, including retimed takes.
const proofs = {
  Photo37: [
    0, 26, 44, 68, 75, 86, 112, 128, 142, 153, 161, 162, 176, 209, 265, 287, 288, 315, 332, 341, 342, 360,
    383, 412, 450, 478, 491, 492, 587, 659, 660, 680, 690, 707, 708, 830, 905, 906, 926, 941, 966, 1012, 1080,
    1120, 1188, 1220, 1250, 1266, 1271, 1272, 1439,
  ],
  Vertical: [
    0, 30, 52, 61, 78, 90, 104, 110, 111, 169, 238, 248, 249, 264, 294, 351, 368, 369, 480, 515, 527, 528,
    620, 650, 651, 670, 700, 733, 758, 770, 771, 893,
  ],
  FollowUp: [0, 40, 75, 89, 90, 115, 160, 230, 291, 299, 300, 314, 321, 326, 348, 400, 497, 509, 510, 580],
  Loop: [
    0, 12, 22, 26, 29, 31, 32, 35, 63, 70, 71, 72, 83, 90, 98, 109, 111, 112, 145, 153, 155, 156, 175, 199,
  ],
};
const inputProps = { takes };
const serveUrl = await bundle({ entryPoint: resolve("src/index.ts"), rspack: true, gitSource: null });
// Subpixel LCD smoothing adds coloured fringes to type on Windows.
// These frames will be viewed on many different screens.
const browser = await openBrowser("chrome", {
  chromiumOptions: { flags: { "disable-lcd-text": true } },
});
try {
  const shared = { serveUrl, inputProps, puppeteerInstance: browser, logLevel: "error" };
  const compositions = await getCompositions(shared);
  const targets = values.fares ? [{ id: "Fares", frames: 200 }] : outputs;
  for (const output of targets) {
    const { id } = output;
    const composition = compositions.find((c) => c.id === id);
    assert(composition && composition.durationInFrames === output.frames, "Check " + id + " duration");
    const dir = values.fares ? "out/fares" : values.proof ? "out/proof/" + id : framesPath(id);
    mkdirSync(dir, { recursive: true });
    const frames = values.proof ? proofs[id] : undefined;
    const count = frames?.length ?? output.frames;
    console.log(id, count + " frames");
    const seen = new Set();
    await renderFrames({
      ...shared,
      composition,
      frames,
      concurrency: Math.min(count, jobs),
      muted: true,
      imageFormat: "png",
      outputDir: null,
      onStart: () => {},
      onFrameUpdate: (done) => {
        if (done % 240 === 0) console.log(id, done + "/" + count);
      },
      onFrameBuffer: (buffer, frame) => {
        const name = values.fares
          ? "Fare " + String(frame + 1).padStart(3, "0")
          : String(frame).padStart(4, "0");
        writeFileSync(`${dir}/${name}.png`, buffer);
        seen.add(frame);
      },
    });
    assert.equal(seen.size, count, id + " missing a frame");
    if (!values.proof && !values.fares) encode(output);
  }
} finally {
  // renderFrames schedules the last tab close asynchronously. Let it finish first.
  await wait(150);
  await browser.close({ silent: true });
}
