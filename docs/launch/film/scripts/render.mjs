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

const proofs = {
  Photo37: [
    0, 30, 150, 210, 321, 329, 330, 340, 370, 400, 430, 460, 479, 480, 540, 647, 659, 660, 710, 779, 780, 815,
    839, 840, 912, 990, 1049, 1050, 1067, 1075, 1140, 1259, 1340,
  ],
  Vertical: [0, 30, 150, 210, 299, 300, 319, 390, 435, 449, 450, 480, 592, 599, 600, 680, 749, 830],
  Loop: [0, 12, 30, 32, 69, 70, 76, 83, 91, 97, 107, 109, 110, 122, 145, 149, 150, 166, 196, 199],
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
