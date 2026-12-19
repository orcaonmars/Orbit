import { mix } from "./instruments.mjs";

// BWV 988, Variation 5. The cut points follow the recording, not a click.
// The two edits use different phrases. Keep the last chord on the mark.
export function score(short) {
  const { phrase, knock, punch, paper, train, finish } = mix(short ? 15 : 24);
  const draft = short ? 1.85 : 2.7;
  const send = short ? 4.15 : 5.7;
  const check = short ? 8.8 : 11.8;
  if (short) {
    phrase(0, 0.27, 8.66, 0.065, 0.56);
    phrase(9.17, 87.4, 93.23, 0.22, 0.24, 0.85);
  } else {
    phrase(0, 68.7, 80.1, 0.045, 0.72, 1.1);
    phrase(16.61, 86.49, 93.88, 0.1, 0.33, 0.86);
  }

  // Paper gathers. The send button gives way to the sound of moving air.
  paper(0, 0.32, [-0.54, 0.3], 0.24);
  for (let i = 0; i < 6; i++) {
    const u = i / 6;
    paper(draft - 0.5 + 0.44 * u, 0.21 - 0.08 * u, [0.6 - u, -0.35], 0.2);
  }
  knock(draft, 128, 0.19, -0.36, 0.024);
  knock(send - 0.16, 249, 0.22, 0.32);
  paper(send - 0.19, 0.37, [0.36, -0.5], 0.22);

  // Only the touch and the paper remain when the source opens.
  punch(check - 0.38, 0.16, 0.44);
  paper(check - 0.05, 0.25, [0.12, -0.2], 0.18);
  knock(check + 0.05, 132, 0.12, -0.1, 0.033);
  train(short ? 9.86 : 13.43, short);
  finish(short ? "vertical" : "wide", short ? 1.08 : 1.19);
}

export function followUp() {
  const { phrase, knock, perforate, punch, paper, finish } = mix(11);
  phrase(0, 81.04, 86.29, 0.074, 0.43);
  phrase(5.43, 88.01, 93.58, 0.21, 0.26, 0.83);
  perforate(0.6);
  punch(0.75, 0.41, 0.6);
  knock(4.85, 219, 0.19, -0.26);
  paper(4.86, 0.61, [-0.48, 0.66]);
  knock(5.43, 451, 0.17, 0.22);
  finish("task", 1.1);
}
