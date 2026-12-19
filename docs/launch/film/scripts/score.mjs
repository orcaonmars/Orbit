import { band } from "./instruments.mjs";

// Platform 37. An original score for Photo 37, built from a two-reed call,
// plucked wire and the rhythm of a paper ticket going through a punch.
// Times are in seconds. Re-score the short version around its own edits.
export function score(short) {
  const read = short ? 5 : 5.5,
    answer = read + 2.5,
    check = short ? 10 : 11,
    close = short ? 12.5 : 21;
  const { pluck, reed, rail, knock, punch, paper, pass, drum, perforate, finish } = band(short ? 15 : 24);
  const bass = (t, key, length = 0.38) => pluck(t, key, 0.53, length, -0.06);
  function wheels(t, gain, pan) {
    knock(t, 213, 0.29 * gain, pan, 0.023);
    knock(t + 0.086, 524, 0.2 * gain, pan + 0.08, 0.015);
    knock(t + 0.108, 1220, 0.08 * gain, pan, 0.01);
  }
  function call(at, pan) {
    reed(at, 74, 0.28, 0.22, pan, -0.05);
    reed(at + 0.36, 69, 0.155, 0.2, pan + 0.06);
    reed(at + 0.565, 76, 0.44, 0.2, pan + 0.14, -0.08);
    reed(at + 0.58, 69, 0.4, 0.08, -pan);
  }
  function touch(at, pan) {
    knock(at, 349, 0.44, pan, 0.025);
    knock(at + 0.016, 702, 0.17, pan, 0.014);
  }

  // Fan the two prints. A three-note station call rides the first train.
  punch(0, -0.12);
  paper(0.09, 0.15, [0.08, -0.5], 0.3);
  paper(0.205, 0.16, [0, 0.6], 0.29);
  pass(0, 1.9, 0.42);
  bass(0.02, 38, 0.62);
  rail(0.025, 57, 0.2, -0.29, 0.43);
  drum(0, 0.62);
  wheels(0.125, 1, -0.54);
  wheels(0.25, 0.9, 0.44);
  call(0.375, -0.2);
  bass(0.785, 45, 0.23);
  bass(1.125, 50, 0.25);
  wheels(1.25, 1, 0.32);
  drum(1.5, 0.54);
  pluck(1.5, 53, 0.31, 0.42, -0.28);
  pluck(1.68, 57, 0.24, 0.42, 0.24);
  pluck(1.82, 64, 0.25, 0.56, 0.08);
  wheels(2.125, 0.8, 0.48);

  // Fold into the tray. The last twelve characters land 18 per second.
  paper(2.355, 0.245, [0.55, -0.1], 0.37);
  punch(2.5, 0.16);
  knock(2.7, 425, 0.22, 0.17, 0.026);
  bass(2.5, 43, 0.64);
  rail(2.63, 62, 0.15, 0.35, 0.36);
  drum(2.5, 0.5);
  for (let i = 1; i <= 12; i++) {
    const key = 2.5 + Math.ceil((0.2 + i / 18) * 60) / 60;
    knock(key, 689 + 138 * ((i * 7) % 5), i % 3 === 1 ? 0.15 : 0.085, 0.24, 0.008);
  }
  bass(3.375, 38, 0.2);
  bass(3.625, 41, 0.32);
  wheels(3.75, 0.9, -0.25);
  rail(3.875, 69, 0.18, 0.2, 0.14);
  pluck(4, 62, 0.32, 0.22, -0.2);
  drum(4, 0.5);
  bass(4, 45, 0.55);
  rail(4.25, 64, 0.21, 0.22, 0.21);
  if (!short) {
    pluck(4.625, 60, 0.29, 0.22);
    pluck(4.75, 57, 0.29, 0.22);
    wheels(4.875, 0.77, -0.14);
  }
  touch(read - 0.15, 0.4);

  // Five banks of forty. Tune the reader's five mechanical strokes.
  [62, 69, 67, 76, 72].forEach((note, i) => {
    const at = read + i * 0.5,
      pan = -0.36 + i * 0.18;
    rail(at, note, 0.31, pan, 0.19);
    knock(at, 572 - i * 30, 0.23, pan);
    paper(at, 0.15, [-0.4, 0.4], 0.18);
    bass(at, [38, 38, 43, 45, 36][i], 0.34);
    if (i % 2 === 0) drum(at, 0.52);
    if (i < 4) wheels(at + 0.25, 0.76, pan);
    pluck(at + 0.335, [57, 60, 59, 64, 67][i], 0.21, 0.18, -pan);
  });

  // The prints land in quick succession and a train traverses all three.
  [0, 0.125, 0.25].forEach((offset, i) => {
    const pan = -0.32 + i * 0.32;
    punch(answer + offset, pan, 0.68);
    pluck(answer + offset, [50, 57, 65][i], 0.32, 0.48, pan);
  });
  const travel = check - answer - 1;
  pass(answer + 0.35, travel, 0.65);
  call(answer + 0.5, -0.15);
  bass(answer + 0.375, 38, 0.46);
  reed(answer + 0.72, 57, 0.72, 0.11, -0.32, -0.02);
  drum(answer + 0.375, 0.68);
  for (const f of [0.355, 0.715]) wheels(answer + 0.375 + travel * f, 1.2, f - 0.5);
  bass(answer + 1.125, 45, 0.3);
  if (!short) {
    reed(answer + 1.53, 77, 0.19, 0.18, 0.2);
    reed(answer + 1.76, 76, 0.38, 0.16, 0.2);
    bass(answer + 1.75, 43, 0.4);
  }

  // Leave air around the source. One dry touch, one ringing rail.
  touch(check - 0.5, -0.12);
  paper(check - 0.085, 0.22, [-0.28, 0.36], 0.27);
  rail(check, 74, 0.26, 0.2, 0.49);
  rail(check + 0.04, 69, 0.15, -0.28, 0.48);
  pluck(check, 38, 0.46, 0.66);
  if (!short) {
    // Punch the perforation across the close-up. Each hole has its own transient.
    knock(13, 138, 0.46, 0, 0.06);
    paper(12.93, 0.27, [-0.3, 0.3], 0.26);
    perforate(13.375);
    punch(13.54, 0.47, 0.72);

    // The time is typed on the left. Send it across the stereo field.
    drum(14, 0.54);
    bass(14, 43, 0.7);
    pluck(14, 62, 0.26, 0.55, -0.17);
    [69, 71, 64, 67, 69, 74].forEach((n, i) => {
      const at = 14 + (30 + i * 10) / 60;
      knock(at, 733 + i * 57, 0.14, -0.38);
      pluck(at, n, 0.25, 0.27, -0.31);
    });
    bass(14.84, 38, 0.34);
    bass(15.33, 43, 0.3);
    wheels(15.5, 0.9, -0.32);
    drum(15.5, 0.44);
    bass(15.75, 41, 0.55);
    reed(15.75, 72, 0.24, 0.2, -0.26, 0.05);
    reed(16.115, 69, 0.14, 0.18, -0.29);
    reed(16.305, 67, 0.58, 0.19, -0.12, -0.06);
    bass(16.5, 36, 0.6);
    wheels(16.625, 0.8, -0.26);
    touch(17.35, -0.44);
    pass(17.3, 0.68, 0.65);
    bass(17.5, 45, 0.6);
    paper(17.72, 0.19, [-0.2, 0.55], 0.28);
    rail(17.9, 76, 0.27, 0.4, 0.42);
    punch(17.9, 0.42, 0.72);
    bass(18.37, 40, 0.26);
    wheels(18.5, 1, 0.4);
    bass(18.75, 43, 0.46);
    reed(18.75, 67, 0.18, 0.2, 0.2);
    reed(19, 69, 0.15, 0.22, 0.2);
    reed(19.205, 72, 0.33, 0.2, 0.2, -0.06);
    bass(19.5, 45, 0.5);
    drum(19.5, 0.48);
    wheels(19.875, 0.8, 0.18);
    pluck(20, 64, 0.32, 0.29, 0.08);
    pluck(20.125, 69, 0.32, 0.23, 0.04);
    pluck(20.25, 72, 0.31, 0.3, 0.0);
  }

  // Resolve the call on the mark and let the room decay under the address.
  punch(close, 0, 0.88);
  drum(close, 0.54);
  bass(close, 38, 0.9);
  call(close + 0.035, -0.1);
  pluck(close + 0.375, 57, 0.24, 0.44, -0.3);
  pluck(close + 0.6, 64, 0.27, 0.48, 0.25);
  rail(close + 1.06, 74, 0.22, 0.18, 0.44);
  rail(close + 1.08, 57, 0.18, -0.21, 0.48);
  knock(close + 1.46, 668, 0.13, 0.1, 0.012);
  pluck(close + 1.06, 50, 0.4, 0.72);
  finish("public/" + (short ? "vertical" : "wide") + ".wav");
}
