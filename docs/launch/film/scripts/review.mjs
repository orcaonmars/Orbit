import { strict as assert } from "node:assert";
import { execFileSync, spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { copyFileSync, mkdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { parseArgs } from "node:util";
import { outputs, localPath, framesPath, probe } from "./exports.mjs";

const { values } = parseArgs({
  options: {
    deliver: { type: "boolean" },
    tracked: { type: "boolean" },
    sheets: { type: "boolean" },
    all: { type: "boolean" },
  },
});
assert(!(values.deliver && values.tracked), "Use --deliver or --tracked individually");
const folder = "out/review";
mkdirSync(folder, { recursive: true });
const ffmpeg = (args) =>
  execFileSync("ffmpeg", ["-v", "error", "-xerror", "-y", ...args], { stdio: "inherit" });

function checkSound(path) {
  const run = spawnSync(
    "ffmpeg",
    [
      "-hide_banner",
      "-nostats",
      "-i",
      path,
      "-vn",
      "-af",
      "ebur128=peak=true:framelog=verbose",
      "-f",
      "null",
      "-",
    ],
    { encoding: "utf8" },
  );
  assert.equal(run.status, 0, run.stderr);
  const summary = run.stderr.split("Summary:").pop();
  const loudness = Number(summary.match(/I:\s+([-\d.]+) LUFS/)?.[1]);
  const peak = Number(summary.match(/Peak:\s+([-\d.]+) dBFS/)?.[1]);
  assert(loudness >= -18 && loudness <= -14 && peak <= -1, "Check the mix of " + path);
  return { loudness, peak };
}

// Compare every decoded frame with its own RGB source. Test timestamps
// independently so a repeated or missing hold cannot hide in the average.
function compare({ id, fps, frames, score }, path) {
  const pts = execFileSync(
    "ffprobe",
    ["-v", "error", "-select_streams", "v:0", "-show_entries", "frame=pts_time", "-of", "json", path],
    { encoding: "utf8" },
  );
  const stamps = JSON.parse(pts).frames;
  assert.equal(stamps.length, frames);
  stamps.forEach(({ pts_time }, i) =>
    assert(Math.abs(Number(pts_time) - i / fps) < 0.00001, "Unexpected timestamp at " + i),
  );

  const log = folder + "/" + id + ".log";
  const convert = score ? "scale=in_color_matrix=bt709:out_range=full," : "";
  ffmpeg([
    "-i",
    path,
    "-framerate",
    String(fps),
    "-i",
    framesPath(id) + "/%04d.png",
    "-filter_complex",
    `[0:v]${convert}format=gbrp[view];[1:v]format=gbrp[ref];[view][ref]ssim=stats_file=${log}:shortest=1[check]`,
    "-map",
    "[check]",
    "-an",
    "-f",
    "null",
    "-",
  ]);
  const stats = Array.from(readFileSync(log, "utf8").matchAll(/All:([\d.]+)/g), (m) => Number(m[1]));
  assert.equal(stats.length, frames);
  const minimum = Math.min(...stats);
  const worst = stats.indexOf(minimum);
  assert(minimum >= 0.97, `Check ${id} frame ${worst}, SSIM ${minimum}`);
  return { minimum, worst };
}

// Group only consecutive bit-identical masters. Inspect the first and
// last decoded frame of each hold and every unique motion frame.
function runs({ id, frames }) {
  const ranges = [];
  let last;
  for (let i = 0; i < frames; i++) {
    const png = readFileSync(framesPath(id) + "/" + String(i).padStart(4, "0") + ".png");
    const hash = createHash("sha256").update(png).digest("hex");
    if (hash === last) ranges.at(-1).end = i;
    else ranges.push({ start: i, end: i });
    last = hash;
  }
  writeFileSync(folder + "/" + id + "-holds.json", JSON.stringify(ranges, null, 2) + "\n");
  return ranges;
}

function sheets({ id, width, height }, path, ranges, all) {
  const tall = height > width;
  const size = all ? (tall ? 90 : 160) : tall ? 216 : 384;
  const grid = all ? "10x10" : tall ? "6x3" : "4x4";
  const holds = ranges
    .filter((r) => r.end > r.start + 1)
    .map((r) => `between(n,${r.start + 1},${r.end - 1})`);
  const filters = [`scale=${size}:-2:flags=lanczos`];
  if (!all) {
    filters.push(
      "pad=iw:ih+20:0:0:0x16181A",
      "drawtext=fontfile=public/fonts/geist_variable.ttf:text='%{n}':fontsize=13:fontcolor=0xF3F0EA:x=4:y=h-18",
    );
    if (holds.length && holds.length < 64) filters.push("select='not(" + holds.join("+") + ")'");
  }
  filters.push(`tile=${grid}:padding=2:color=0x3A3D42`);
  ffmpeg([
    "-i",
    path,
    "-an",
    "-vf",
    filters.join(","),
    "-fps_mode",
    "vfr",
    "-start_number",
    "0",
    folder + "/" + id + (all ? "-all" : "-states") + "-%02d.png",
  ]);
}

for (const output of outputs) {
  const { id, width, height, score, frames, fps } = output;
  const path = values.tracked ? output.path : localPath(output);
  const media = probe(path);
  const [v, a] = media.streams;
  const bytes = statSync(path).size;
  const report = { id, frames, bytes };
  assert(v.width === width && v.height === height && v.codec_type === "video", path);
  assert.equal(media.streams.length, score ? 2 : 1);
  if (frames === 1) {
    assert.equal(v.codec_name, "png");
    assert(readFileSync(path).equals(readFileSync(framesPath(id) + "/0000.png")), path);
  } else {
    assert(Math.abs(Number(media.format.duration) - frames / fps) < 0.001, path + " duration");
    if (score) {
      assert(v.codec_name === "h264" && v.pix_fmt === "yuv420p" && v.color_space === "bt709");
      assert(a.codec_name === "aac" && a.sample_rate === "48000" && a.channels === 2);
      assert(Math.abs(Number(a.duration) - frames / fps) < 0.025);
      assert.equal(media.format.tags.publisher, "Orcaonmars");
      assert.equal(media.format.tags.artist, "Orcaonmars");
      Object.assign(report, checkSound(path));
    } else {
      assert(v.codec_name === "gif" && bytes < 5000000, "README GIF must stay below 5 MB");
      assert(
        readFileSync(path).includes(Buffer.from("NETSCAPE2.0\x03\x01\x00\x00")),
        "Check infinite repeat",
      );
    }
    Object.assign(report, compare(output, path));
    const ranges = runs(output);
    report.states = ranges.length;
    if (values.sheets) sheets(output, path, ranges, false);
    if (values.all) sheets(output, path, ranges, true);
  }
  console.log(JSON.stringify(report));
}

// No repository output until all seven reviews pass and the operator asks.
if (values.deliver)
  for (const output of outputs) {
    mkdirSync(dirname(output.path), { recursive: true });
    copyFileSync(localPath(output), output.path);
  }
