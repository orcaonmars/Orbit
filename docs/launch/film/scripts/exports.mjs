import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync } from "node:fs";
import { basename, dirname } from "node:path";

export const outputs = [
  {
    id: "Photo37",
    path: "../media/photo-37.mp4",
    fps: 60,
    frames: 1440,
    width: 1920,
    height: 1080,
    score: "wide",
  },
  {
    id: "Vertical",
    path: "../media/photo-37-vertical.mp4",
    fps: 60,
    frames: 900,
    width: 1080,
    height: 1920,
    score: "vertical",
  },
  {
    id: "FollowUp",
    path: "../media/14-00.mp4",
    fps: 60,
    frames: 660,
    width: 1920,
    height: 1080,
    score: "task",
  },
  { id: "Loop", path: "../../brand/photo-fares.gif", fps: 20, frames: 200, width: 1280, height: 640 },
  { id: "Reduced", path: "../../brand/photo-fares.png", frames: 1, width: 1280, height: 640 },
  ...["Set", "Source", "Task"].map((id, i) => ({
    id,
    path: `../media/0${i + 1}-${id.toLowerCase()}.png`,
    frames: 1,
    width: 1270,
    height: 760,
  })),
];

export const localPath = (output) => "out/delivery/" + basename(output.path);
export const framesPath = (id) => "out/frames/" + id;
export const probe = (path) =>
  JSON.parse(
    execFileSync("ffprobe", ["-v", "error", "-show_format", "-show_streams", "-of", "json", path], {
      encoding: "utf8",
    }),
  );

export function encode(output) {
  const { id, fps, frames, score } = output;
  const path = localPath(output);
  mkdirSync(dirname(path), { recursive: true });
  if (frames === 1) {
    copyFileSync(framesPath(id) + "/0000.png", path);
    return;
  }
  const args = ["-v", "error", "-y", "-framerate", String(fps), "-i", framesPath(id) + "/%04d.png"];
  if (score) {
    args.push(
      "-i",
      "public/" + score + ".wav",
      "-map",
      "0:v:0",
      "-map",
      "1:a:0",
      "-map_metadata",
      "-1",
      "-map_chapters",
      "-1",
      "-metadata",
      "artist=Orcaonmars",
      "-metadata",
      "publisher=Orcaonmars",
      "-metadata",
      id === "FollowUp" ? "title=Orbit. 14:00" : "title=Orbit. Photo 37",
      "-metadata",
      "composer=Johann Sebastian Bach",
      "-metadata",
      "performer=Kimiko Ishizaka",
      "-metadata",
      "comment=BWV 988, Variation 5. Piano recording under CC0 1.0. See docs/launch/SOUND.md.",
      "-vf",
      "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
      "-colorspace",
      "bt709",
      "-color_trc",
      "bt709",
      "-color_primaries",
      "bt709",
      "-c:v",
      "libx264",
      "-crf",
      "12",
      "-preset",
      "slow",
      "-g",
      "120",
      "-c:a",
      "aac",
      "-b:a",
      "192k",
      "-movflags",
      "+faststart+use_metadata_tags",
    );
  } else {
    // A single whole-film palette keeps holds stable. Omit dithering on type.
    args.push(
      "-filter_complex",
      "[0:v]split[a][b];[a]palettegen=stats_mode=full[p];[b][p]paletteuse=dither=none:diff_mode=rectangle",
      "-map_metadata",
      "-1",
      "-loop",
      "0",
    );
  }
  execFileSync("ffmpeg", [...args, path], { stdio: "inherit" });
}
