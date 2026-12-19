import { writeFileSync } from "node:fs";

// Deterministic Foley and sample-accurate edits. See ../../SOUND.md.
import { execFileSync } from "node:child_process";
const rate = 48000;
const tau = 2 * Math.PI;
const { sin, cos, exp, PI, min, max } = Math;

function wave(file, left, right) {
  const data = Buffer.alloc(44 + left.length * 4);
  data.write("RIFF", 0);
  data.writeUInt32LE(data.length - 8, 4);
  data.write("WAVEfmt ", 8);
  data.writeUInt32LE(16, 16);
  data.writeUInt16LE(1, 20);
  data.writeUInt16LE(2, 22);
  data.writeUInt32LE(rate, 24);
  data.writeUInt32LE(rate * 4, 28);
  data.writeUInt16LE(4, 32);
  data.writeUInt16LE(16, 34);
  data.write("data", 36);
  data.writeUInt32LE(data.length - 44, 40);
  for (let i = 0; i < left.length; i++) {
    data.writeInt16LE(Math.round(left[i] * 32767), 44 + i * 4);
    data.writeInt16LE(Math.round(right[i] * 32767), 46 + i * 4);
  }
  writeFileSync(file, data);
}

function samples(file) {
  const data = execFileSync(
    "ffmpeg",
    ["-v", "error", "-i", "audio/" + file, "-ar", String(rate), "-ac", "2", "-f", "f32le", "-"],
    { maxBuffer: 48_000_000 },
  );
  return new Float32Array(data.buffer, data.byteOffset, data.length / 4);
}
const piano = samples("variation-5.ogg");
const ramp = (x) => max(0, min(1, x));
const decay = (t, seconds) => exp(-t / seconds);

export function mix(seconds) {
  const count = rate * seconds;
  const left = new Float32Array(count);
  const right = new Float32Array(count);
  let seed = 370014;
  const noise = () => (seed = (Math.imul(seed, 1664525) + 1013904223) | 0) / 2147483648;

  function sound(when, duration, gain, pan, sample) {
    const offset = Math.round(when * rate);
    const n = min(count - offset, Math.round(duration * rate));
    const [start, end] = Array.isArray(pan) ? pan : [pan, pan];
    const fade = min(600, n / 5);
    for (let i = 0; i < n; i++) {
      const t = i / rate;
      const theta = (PI / 4) * (1 + start + ((end - start) * i) / n);
      const v = gain * sample(t, i) * min(1, i / 10, (n - i) / fade);
      left[i + offset] += v * cos(theta);
      right[i + offset] += v * sin(theta);
    }
  }

  // Preserve the player's stereo image and the original spacing of notes.
  function phrase(at, from, to, head, tail, gain = 1, source = piano) {
    const offset = Math.round(at * rate);
    const start = Math.round(from * rate);
    const end = Math.round(to * rate);
    for (let i = 0; i < end - start && offset + i < count; i++) {
      const a = min(1, i / (head * rate), (end - start - i) / (tail * rate));
      const balance = gain * (0.5 - 0.5 * cos(PI * a));
      left[i + offset] += balance * source[2 * (i + start)];
      right[i + offset] += balance * source[2 * (i + start) + 1];
    }
  }

  // The key return, wheel flange and paper punch share a short resonator.
  function knock(at, f, gain, pan = 0, life = 0.015) {
    let low = 0;
    sound(at, life * 6, gain, pan, (t) => {
      const p = tau * (f * t + 0.1 * (1 - exp(-t * 400)));
      low += 0.44 * (noise() - low);
      return (0.68 * sin(p) + 0.3 * sin(1.632 * p) + 0.24 * sin(3.36 * p) + 0.74 * low) * decay(t, life);
    });
  }
  function punch(at, pan, gain = 1) {
    knock(at, 292, 0.43 * gain, pan, 0.021);
    knock(at + 0.006, 1371, 0.21 * gain, pan, 0.008);
    knock(at + 0.044, 730, 0.15 * gain, pan + 0.06, 0.011);
  }
  function paper(at, duration, pan, gain = 0.18) {
    let low = 0,
      mid = 0;
    sound(at, duration, gain * 0.42, pan, (t) => {
      low += 0.08 * (noise() - low);
      mid += 0.65 * (noise() - mid);
      const flutter = 0.65 + 0.25 * sin(131 * t) + 0.18 * sin(417 * t);
      return sin((PI * t) / duration) ** 2 * flutter * (low + mid * 0.52);
    });
  }

  function train(at, short) {
    const rail = samples(short ? "night.flac" : "rivesaltes.flac");
    const seconds = rail.length / (rate * 2);
    phrase(at, 0, seconds, short ? 0.48 : 1.2, short ? 0.6 : 0.86, short ? 0.82 : 0.215, rail);
  }

  function perforate(at) {
    // Thirty-two fibres part in the same order as the marks on the picture.
    for (let i = 0; i < 32; i++) {
      const p = i / 32;
      let a = 0,
        b = 0;
      sound(at + 0.15 * p, 0.012, i % 4 === 0 ? 0.24 : 0.15, p - 0.5, (t) => {
        const n = noise();
        a += 0.6 * (n - a);
        b += 0.14 * (n - b);
        return (a - b + 0.19 * sin(t * tau * (340 + ((i * 47) % 256)))) * decay(t, 0.003);
      });
    }
  }

  // Leave the natural piano tail. The soft knee only catches brief peaks.
  function finish(file, gain) {
    const safe = (v) => {
      const a = Math.abs(v * gain);
      if (a <= 0.64) return v * gain;
      return Math.sign(v) * (0.64 + 0.14 * Math.tanh((a - 0.64) / 0.14));
    };
    for (let i = 0; i < count; i++) {
      left[i] = safe(left[i]);
      right[i] = safe(right[i]);
    }
    wave("public/" + file + ".wav", left, right);
  }
  return { phrase, knock, punch, paper, train, perforate, finish };
}
