// The last eight measures, including the room decay. See README for the recording.
import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
const source = process.argv[2] ?? "out/piano.ogg";
const digest = createHash("sha256").update(readFileSync(source)).digest("hex");
if (
  digest !== "abce13d492fbc909db3a00b27c66774220441bb31903f93cf2aef2d4084d93d2"
) {
  throw Error(
    "Use the full-resolution 2015 Ishizaka Ogg listed in the credits.",
  );
}
execFileSync("ffmpeg", [
  "-v",
  "error",
  "-y",
  "-i",
  source,
  "-af",
  [
    "atrim=start=119.70:end=154.70",
    "asetpts=PTS-STARTPTS",
    "afade=t=in:d=0.09",
    "afade=t=out:st=34:d=1",
    "volume=14.2dB",
    "alimiter=level=false:limit=0.764:latency=true",
    "aresample=48000",
    "apad",
    "atrim=end_sample=1680000",
  ].join(","),
  "-ac",
  "2",
  "-c:a",
  "pcm_s16le",
  "public/prelude.wav",
]);
