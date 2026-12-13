// Offline delivery checks. Run after both exports, with FFmpeg and FFprobe on PATH.
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { mkdirSync, readFileSync } from "node:fs";
import { unzipSync } from "fflate";
import sharp from "sharp";

const hash = (data) => createHash("sha256").update(data).digest("hex");
const run = (exe, args) =>
  execFileSync(exe, ["-v", "error", ...args], { encoding: "utf8" });
const probe = (file) =>
  JSON.parse(run("ffprobe", ["-show_streams", "-of", "json", file])).streams;

const photos = unzipSync(readFileSync("../eclipse-200.zip"));
assert.equal(Object.keys(photos).length, 200);
const unique = new Set();
for (let n = 1; n <= 200; n++) {
  const entry = "orbit-" + String(n).padStart(3, "0") + ".jpg";
  const data = photos[entry];
  assert.ok(data, entry);
  unique.add(hash(data));
  const meta = await sharp(data).metadata();
  assert.deepEqual(
    [meta.format, meta.width, meta.height],
    ["jpeg", 480, 480],
    entry,
  );
  if ([8, 41, 77, 113, 130, 147, 152, 164, 182].includes(n)) {
    assert.ok(readFileSync("public/frame" + n + ".jpg").equals(data), entry);
  }
}
assert.equal(unique.size, 200);
console.log("200 unique numbered JPEGs, nine matching exercise thumbnails.");
for (const id of "actions compare cover selected picker drawer first paper plan project providers search sources switch tray".split(
  " ",
)) {
  const image = await sharp("public/ui/" + id + ".png").metadata();
  assert.deepEqual([image.width, image.height], [1440, 2796], id);
}
for (let n = 1; n <= 6; n++) {
  const image = await sharp("public/ui/" + n + ".jpg").metadata();
  assert.equal(image.width, image.height);
}
console.log("15 app screens, six photographs.");

const [mix] = probe("public/prelude.wav");
assert.deepEqual(
  [mix.codec_name, mix.sample_rate, mix.channels, mix.duration_ts],
  ["pcm_s16le", "48000", 2, 1680000],
);
const poster = await sharp("../../../brand/orbit-banner.jpg").metadata();
assert.deepEqual([poster.width, poster.height], [1920, 900]);

const social = await sharp("../../../social-preview.png").metadata();
assert.deepEqual([social.width, social.height], [1280, 640]);
assert.ok(readFileSync("../../../social-preview.png").length < 1_000_000);
console.log("Checked banner and social preview.");

let commonAudio;
for (const [name, width, height] of [
  ["vertical", 1080, 1920],
  ["wide", 1920, 1080],
]) {
  const file = "../orbit-" + name + ".mp4";
  const streams = probe(file);
  assert.equal(streams.length, 2, file);
  const video = streams.find((s) => s.codec_type === "video");
  const audio = streams.find((s) => s.codec_type === "audio");
  assert.deepEqual(
    [
      video.codec_name,
      video.width,
      video.height,
      video.avg_frame_rate,
      video.nb_frames,
      +video.start_time,
      +video.duration,
      video.color_space,
    ],
    ["h264", width, height, "60/1", "2100", 0, 35, "bt709"],
    file,
  );
  assert.deepEqual(
    [audio.codec_name, audio.sample_rate, audio.channels, +audio.start_time],
    ["aac", "48000", 2, 0],
    file,
  );
  // Allow the padding of one AAC access unit.
  assert.ok(Math.abs(+audio.duration - 35) <= 1024 / 48000, file);

  const bytes = readFileSync(file);
  assert.ok(
    bytes.indexOf("moov") > 0 && bytes.indexOf("moov") < bytes.indexOf("mdat"),
    "fast start",
  );
  // Decode every video frame and audio packet. Do not duplicate frames to fill gaps.
  const decoded = run("ffmpeg", [
    "-nostdin",
    "-xerror",
    "-i",
    file,
    "-map",
    "0:v",
    "-map",
    "0:a",
    "-fps_mode",
    "passthrough",
    "-progress",
    "pipe:1",
    "-f",
    "streamhash",
    "-hash",
    "sha256",
    "-",
  ]);
  assert.match(decoded, /^frame=2100\r?$/m);
  const digest = decoded.match(/1,a,SHA256=([a-f0-9]{64})/i)?.[1];
  assert.ok(digest, "missing audio digest");
  commonAudio ??= digest;
  assert.equal(digest, commonAudio, "masters have different decoded audio");
  console.log(
    file,
    bytes.length,
    "bytes",
    video.pix_fmt,
    audio.duration,
    "s AAC",
    hash(bytes),
  );

  if (process.argv.includes("--sheets")) {
    mkdirSync("../proof", { recursive: true });
    const frames = [
      0, 94, 213, 310, 460, 594, 717, 861, 980, 1050, 1180, 1304, 1376, 1460,
      1530, 1620, 1715, 1845, 1965, 2099,
    ];
    const select = frames.map((n) => "eq(n," + n + ")").join("+");
    const layout = height > width ? "5x4" : "4x5";
    run("ffmpeg", [
      "-nostdin",
      "-y",
      "-i",
      file,
      "-vf",
      "select='" +
        select +
        "',scale=iw/4:ih/4,tile=" +
        layout +
        ":padding=4:color=0x504943",
      "-frames:v",
      "1",
      "-q:v",
      "2",
      "../proof/" + name + ".jpg",
    ]);
  }
}
console.log("Both 2,100-frame decodes passed. Shared PCM SHA-256", commonAudio);
