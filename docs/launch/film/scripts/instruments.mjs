import { writeFileSync } from "node:fs";

// Instruments and mix bus for Platform 37. All sounds begin as numbers.
const rate = 48000;
const tau = 2 * Math.PI;
const { sin, cos, exp, PI, tanh, min, max } = Math;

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

const hz = (note) => 440 * 2 ** ((note - 69) / 12);
const ramp = (x) => max(0, min(1, x));
const decay = (t, seconds) => exp(-t / seconds);

export function band(seconds) {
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

  // A short length of string, excited once. A fractional delay tunes the
  // feedback loop. Low strings get a longer, less damped release.
  function pluck(at, note, gain, duration = 0.42, pan = 0) {
    const f = hz(note);
    const bass = note < 49;
    const period = rate / f - 0.5;
    const len = Math.floor(period),
      extra = period - len;
    const ring = new Float32Array(len);
    const pos = (bass ? 0.18 : 0.1) + 0.032 * noise();
    const detune = 0.997 + 0.004 * noise();
    let rumble = 0;
    for (let i = 0; i < len; i++) {
      rumble += 0.28 * (noise() - rumble);
      const phase = (i / len + 0.5 * pos) % 1;
      const pinched = phase < pos ? phase / pos : (1 - phase) / (1 - pos);
      ring[i] = 0.85 * (pinched * 2 - 1) + 0.23 * sin((tau * i) / period) + rumble * 0.45;
    }
    let last = 0,
      z = 0;
    const feedback = exp(-1 / (f * (bass ? 0.49 : 0.21)));
    sound(at, duration + 0.17, gain, pan, (t, i) => {
      const j = i % len;
      const input = ring[j];
      const average = 0.5 * (input + last);
      last = input;
      // First-order all-pass fractional delay.
      const k = (1 - extra) / (1 + extra);
      const v = average * k + z;
      z = average - v * k;
      ring[j] = v * feedback;
      const body =
        (0.17 * sin(tau * (bass ? 111 : 284) * t) + 0.08 * sin(tau * (bass ? 255 : 490) * t)) *
        decay(t, 0.082);
      const string = sin(tau * f * detune * t + 0.25 * sin(24 * t) * decay(t, 0.3)) * decay(t, 0.33);
      return (
        (0.8 * input + body + 0.31 * string) * min(1, t / 0.003) * ramp((duration + 0.17 - t) / 0.245) ** 1.4
      );
    });
  }

  // Two reeds sharing one breath. Their beating and pitch bend belong to
  // individual notes, so the station call can change shape on its return.
  function reed(at, note, duration, gain, pan = 0, bend = 0) {
    const f = hz(note);
    let phase = 0,
      breath = 0;
    sound(at, duration, gain, pan, (t) => {
      const vibrato = ramp((t - 0.08) / 0.22) * sin(tau * 5.3 * t);
      phase += ((tau * f) / rate) * (1 + vibrato * 0.0045 + bend * exp(-t * 28));
      breath += 0.2 * (noise() - breath);
      const twin = phase * 1.0065 + 0.25 * sin(15 * t);
      const env =
        (1 - exp(-t * 52)) *
        ramp((duration - t) / 0.088) *
        (0.94 + 0.09 * vibrato + 0.12 * sin((PI * t) / duration));
      const tone =
        sin(phase) +
        0.29 * sin(2 * phase + 0.4) +
        0.21 * sin(3 * phase) +
        0.09 * sin(4 * phase + 0.8) +
        0.1 * sin(5 * phase) +
        0.06 * sin(7 * phase - 0.8);
      return env * (0.69 * tone + 0.26 * sin(twin) + 0.09 * sin(3 * twin) + 0.19 * breath);
    });
  }

  // Inharmonic overtones give the strikes a short metal edge.
  function rail(at, note, gain, pan = 0, life = 0.24) {
    const w = hz(note) * tau;
    sound(at, life * 5, gain, pan, (t) => {
      const b = decay(t, life),
        p = t * w;
      return (
        (1 - exp(-t * 950)) *
        (b * (0.75 * sin(p) + 0.22 * sin(p * 1.0027)) +
          b * b * (0.26 * sin(2.76 * p) + 0.17 * sin(4.17 * p)) +
          b ** 5 * (0.12 * sin(5.43 * p) + 0.09 * sin(6.53 * p)) +
          0.26 * noise() * decay(t, 0.004))
      );
    });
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
    sound(at, duration, gain, pan, (t) => {
      low += 0.08 * (noise() - low);
      mid += 0.65 * (noise() - mid);
      const flutter = 0.65 + 0.25 * sin(131 * t) + 0.18 * sin(417 * t);
      return sin((PI * t) / duration) ** 2 * flutter * (low + mid * 0.52);
    });
  }

  function pass(at, duration, level) {
    let low = 0,
      mid = 0,
      body = 0,
      phase = 0;
    sound(at, duration, level, [-0.74, 0.74], (t) => {
      const u = t / duration;
      const v = noise();
      low += 0.025 * (v - low);
      mid += 0.16 * (v - mid);
      body += 0.008 * (v - body);
      phase += (tau * (194 - 38 * u + 7 * sin(u * PI))) / rate;
      const hiss = (mid - low) * 0.28 + (low - body) * 0.92 + body * 1.6;
      return sin(PI * u) ** 2 * (hiss + 0.16 * sin(phase) + 0.075 * sin(phase * 3.05));
    });
  }

  function drum(at, gain) {
    sound(
      at,
      0.34,
      gain,
      0,
      (t) => sin(tau * (54 * t + 1.17 * (1 - exp(-t * 77)))) * (1 - exp(-t * 800)) * decay(t, 0.06),
    );
  }

  function perforate(at) {
    // Thirty-two fibres part in the same order as the marks on the picture.
    for (let i = 0; i < 32; i++) {
      const p = i / 32;
      let a = 0,
        b = 0;
      sound(at + 0.15 * p, 0.012, i % 4 === 0 ? 0.43 : 0.3, p - 0.5, (t) => {
        const n = noise();
        a += 0.6 * (n - a);
        b += 0.14 * (n - b);
        return (a - b + 0.19 * sin(t * tau * (340 + ((i * 47) % 256)))) * decay(t, 0.003);
      });
    }
  }

  // Parallel, damped combs give the steel and reeds a shared room.
  // Each delay has a different length so no pulse repeats at the tempo.
  function space(input, delays) {
    const wet = new Float32Array(count);
    for (const delay of delays) {
      let lp = 0;
      const memory = new Float32Array(delay);
      const feedback = 10 ** ((-3 * delay) / (rate * 0.85));
      for (let i = 0; i < count; i++) {
        const index = i % delay;
        const echo = memory[index];
        lp += 0.44 * (echo - lp);
        wet[i] += echo;
        memory[index] = input[i] + feedback * lp;
      }
    }
    for (const delay of [367, 241, 173]) {
      const memory = new Float32Array(delay);
      for (let i = 0; i < count; i++) {
        const index = i % delay;
        const sample = memory[index] - 0.56 * wet[i];
        memory[index] = wet[i] + sample * 0.56;
        wet[i] = sample;
      }
    }
    return wet;
  }

  function finish(file) {
    const spaceL = space(left, [1687, 1831, 2141, 2467, 2791]);
    const spaceR = space(right, [1637, 1877, 2083, 2521, 2741]);
    let peak = 0,
      lpL = 0,
      lpR = 0,
      dcL = 0,
      dcR = 0;
    for (let i = 0; i < count; i++) {
      // Diffuse early reflections. Dampen highs on each trip across the room.
      lpL +=
        0.28 *
        ((right[i - 1843] || 0) * 0.1 + (left[i - 3689] || 0) * 0.16 + (right[i - 5987] || 0) * 0.07 - lpL);
      lpR +=
        0.28 *
        ((left[i - 1297] || 0) * 0.12 + (right[i - 4507] || 0) * 0.15 + (left[i - 7591] || 0) * 0.09 - lpR);
      dcL += 0.003 * (left[i] - dcL);
      dcR += 0.003 * (right[i] - dcR);
      const fade = ramp((count - i) / (rate * 0.32));
      left[i] = tanh(1.32 * (left[i] + 0.087 * spaceL[i] + lpL * 0.57 - dcL)) * fade;
      right[i] = tanh(1.32 * (right[i] + 0.087 * spaceR[i] + lpR * 0.57 - dcR)) * fade;
      peak = max(peak, Math.abs(left[i]), Math.abs(right[i]));
    }
    const gain = 0.62 / peak;
    for (let i = 0; i < count; i++) {
      left[i] *= gain;
      right[i] *= gain;
    }
    wave(file, left, right);
  }
  return { pluck, reed, rail, knock, punch, paper, pass, drum, perforate, finish };
}
