import React, { CSSProperties as Style } from "react";
import {
  AbsoluteFill,
  Img,
  staticFile,
  useCurrentFrame,
  useVideoConfig,
} from "remotion";
import { Audio } from "@remotion/media";

const faces = [
  ["Geist", "geist_variable", "100 900"],
  ["Mono", "geist_mono_variable", "100 900"],
  ["Editorial", "instrument_serif_regular", "400"],
];
const Fonts = () => (
  <style>
    {faces
      .map(
        ([name, path, wt]) =>
          "@font-face{font-family:" +
          name +
          ";font-weight:" +
          wt +
          ';src:url("' +
          staticFile(path + ".ttf") +
          '") format("truetype");font-display:block;}',
      )
      .join("")}
  </style>
);
const cream = "#fff8ec",
  gold = "#ffbf67";
const at = (x: number, y: number, transform = "", opacity = 1): Style => ({
  position: "absolute",
  left: x,
  top: y,
  transform: "translate(-50%,-50%) " + transform,
  opacity,
});
const cut = (s: number, a: number, b: number) =>
  Math.min(1, Math.max(0, (s - a) / (b - a)));
const ease = (n: number) => n * n * n * (10 + n * (-15 + n * 6));
const move = (s: number, a: number, b: number) => ease(cut(s, a, b));
const reveal = (s: number, a: number, d = 0.62) =>
  1 - (1 - cut(s, a, a + d)) ** 4;
const type = (size: number, weight = 540): Style => ({
  fontSize: size,
  fontWeight: weight,
  letterSpacing: "-.056em",
  lineHeight: 1.04,
  whiteSpace: "nowrap",
});
const serif = (size: number): Style => ({
  font: "400 " + size + "px/1.03 Editorial",
  letterSpacing: "-.025em",
  whiteSpace: "nowrap",
});
const mono = (size: number): Style => ({
  font: "500 " + size + "px Mono",
  letterSpacing: ".075em",
  whiteSpace: "nowrap",
});
const useStage = () => {
  const { width: w, height: h, fps } = useVideoConfig();
  return { w, h, p: h > w, s: useCurrentFrame() / fps };
};
const Stage = ({ children }: { children: React.ReactNode }) => {
  const { w, h, p, s } = useStage();
  const size = p ? 2290 : 2350;
  return (
    <AbsoluteFill
      style={{
        background: "#100e0d",
        color: cream,
        fontFamily: "Geist",
        overflow: "hidden",
      }}
    >
      <Fonts />
      <Img
        src={staticFile("silk.jpg")}
        width={size}
        style={at(
          w * (p ? 0.41 : 0.48),
          h * (p ? 0.51 : 0.49),
          "rotate(" + ((p ? -27 : 0) + s * 1.08) + "deg)",
        )}
      />
      <AbsoluteFill
        style={{
          background: p
            ? "linear-gradient(#0b0908d9,transparent 56%,#100c091c)"
            : "linear-gradient(105deg,#0c0b0ad6,transparent 72%)",
        }}
      />
      {children}
    </AbsoluteFill>
  );
};
// The camera tracks a point in the cropped Android capture (336 x 652 design units).
const Screen = ({ id, style }: { id: string; style?: Style }) => (
  <Img
    src={staticFile("ui/" + id + ".png")}
    style={{
      position: "absolute",
      left: 0,
      top: 0,
      width: 336,
      height: 652,
      ...style,
    }}
  />
);
type Rig = {
  x: number;
  y: number;
  width: number;
  focus?: number;
  tilt?: number;
  yaw?: number;
  pitch?: number;
  children: React.ReactNode;
};
const Phone = ({
  x,
  y,
  width,
  focus = 326,
  tilt = 0,
  yaw = 0,
  pitch = 0,
  children,
}: Rig) => {
  const { s } = useStage();
  const k = width / 336;
  const glint = 32 + 27 * Math.sin(s * 1.52);
  return (
    <div
      style={{
        ...at(
          x,
          y + (326 - focus) * k,
          "perspective(3600px) rotateZ(" +
            tilt +
            "deg) rotateY(" +
            yaw +
            "deg) rotateX(" +
            pitch +
            "deg) scale(" +
            k +
            ")",
        ),
        width: 356,
        height: 672,
        borderRadius: 41,
        background:
          "linear-gradient(119deg,#564532,#f5e8cf 7%,#66594c 17%,#282522 " +
          glint +
          "%,#e1d2b4 68%,#5c544d 82%,#e4d4bc 98%)",
        boxShadow:
          "inset 0 0 0 .6px #ffffff9c,0 1px 1px 1px #12100e,0 8px 15px #0005,0 27px 62px #0009",
      }}
    >
      {[118, 216].map((top, i) => (
        <div
          key={top}
          style={{
            position: "absolute",
            top,
            right: -2,
            height: i ? 44 : 78,
            width: 3,
            borderRadius: 2,
            background:
              "linear-gradient(#fff3db,#61554b 8%,#211d19 95%,#c6b9a2)",
          }}
        />
      ))}
      <AbsoluteFill
        style={{
          inset: 3,
          width: "auto",
          height: "auto",
          borderRadius: 38,
          background: "#050505",
          boxShadow: "0 0 1px 1px #000",
        }}
      />
      <AbsoluteFill
        style={{
          inset: 10,
          width: "auto",
          height: "auto",
          borderRadius: 31,
          background: "#141312",
          overflow: "hidden",
        }}
      >
        {children}
        <AbsoluteFill
          style={{
            background:
              "linear-gradient(115deg,transparent " +
              (glint - 40) +
              "%,#fff6e40a " +
              glint +
              "%,transparent " +
              (glint + 18) +
              "%)",
          }}
        />
      </AbsoluteFill>
    </div>
  );
};
const Tap = ({ x, y, time }: { x: number; y: number; time: number }) => {
  const { s } = useStage();
  const n = cut(s, time - 0.16, time + 0.34);
  return n === 0 || n === 1 ? null : (
    <div
      style={{
        ...at(
          x,
          y,
          "scale(" + (0.16 + 1.18 * Math.sqrt(n)) + ")",
          Math.sin(Math.PI * n) ** 0.7,
        ),
        width: 36,
        height: 36,
        border: "1px solid " + gold,
        background: "#ffb3414d",
        boxShadow: "0 0 13px #ffb24470",
        borderRadius: "50%",
      }}
    />
  );
};
const Logo = ({ size }: { size: number }) => (
  <div
    style={{
      display: "flex",
      alignItems: "center",
      gap: size * 0.155,
      ...type(size, 590),
      letterSpacing: "-.068em",
    }}
  >
    <Img src={staticFile("mark.svg")} width={size * 0.79} />
    <span>Orbit</span>
  </div>
);
const Hero = ({ still = false }: { still?: boolean }) => {
  const { p, w, h, s } = useStage();
  const arrive = still ? 1 : reveal(s, -1.05, 1.93),
    end = still ? 0 : move(s, 2.29, 3.16);
  const cx = p ? w * 0.5 : 1390,
    cy = p ? 1230 : h * 0.612;
  const gap = (p ? 191 : 209) + 80 * (1 - arrive);
  return (
    <>
      <div
        style={{
          ...at(
            p ? w / 2 : 480,
            p ? 405 : h * 0.47,
            "translateY(" + ((1 - arrive) * 95 - end * 145) + "px)",
            arrive * (1 - move(s, 2.22, 2.76)),
          ),
          display: "flex",
          flexDirection: "column",
          alignItems: p ? "center" : "flex-start",
        }}
      >
        <Logo size={p ? 224 : 192} />
        <div style={{ ...serif(p ? 92 : 80), marginTop: 24, color: "#ffd499" }}>
          Your models. One chat.
        </div>
        {still && (
          <div
            style={{ ...type(33, 430), letterSpacing: "-.02em", marginTop: 28 }}
          >
            Open source for Android. No Orbit account.
          </div>
        )}
      </div>
      <Phone
        x={cx + gap + end * 840}
        y={cy + 55 - 110 * (1 - arrive)}
        width={p ? 418 : 422}
        tilt={9 - 4 * arrive}
        yaw={-13}
        pitch={5}
      >
        <Screen id="paper" />
      </Phone>
      <Phone
        x={cx - gap + 18 - 60 * end}
        y={cy - 5 + 225 * (1 - arrive) + end * 1200}
        width={p ? 459 : 456}
        tilt={-10 + 4 * arrive - end * 5}
        yaw={12}
        pitch={3}
      >
        <Screen id="switch" />
      </Phone>
    </>
  );
};
export const Banner = () => (
  <Stage>
    <Hero still />
  </Stage>
);

const chapters = [
  [2.78, "Choose your", "model.", "Use your key or your own server."],
  [6.16, "Plan a", "photo book.", ""],
  [10.88, "Check the", "sources.", "Web search with linked sources."],
  [15.28, "Pick a", "cover photo.", "Send hundreds of photos in one message."],
  [20.86, "Compare up to", "four answers.", "Ask one model at a time."],
  [
    26.02,
    "Keep it in",
    "one project.",
    "Share files and instructions across chats.",
  ],
] as const;
const Copy = () => {
  const { p, w, s } = useStage();
  return (
    <>
      {chapters.map(([time, line, accent, note], i) => {
        const end = chapters[i + 1]?.[0] ?? 29.6;
        if (s < time || s >= end) return null;
        const leave = move(s, end - 0.35, end);
        const lineStyle = (delay: number): Style => {
          const show = reveal(s, time + delay, 0.64);
          return {
            opacity: show * (1 - leave),
            transform: "translateY(" + (58 * (1 - show) - 45 * leave) + "px)",
          };
        };
        const size = p ? 113 : i === 4 ? 108 : 120;
        return (
          <div
            key={time}
            style={{
              ...at(p ? w / 2 : 483, p ? 365 : 512),
              width: p ? 1040 : 776,
              textAlign: p ? "center" : "left",
            }}
          >
            <div style={{ ...type(size), ...lineStyle(0) }}>{line}</div>
            <div
              style={{ ...serif(size * 1.23), color: gold, ...lineStyle(0.07) }}
            >
              {accent}
            </div>
            {note && (
              <div
                style={{
                  ...type(p ? 39 : 36, 430),
                  letterSpacing: "-.021em",
                  marginTop: 33,
                  color: "#e8ddcf",
                  ...lineStyle(0.16),
                }}
              >
                {note}
              </div>
            )}
          </div>
        );
      })}
    </>
  );
};
const DemoLabel = () => {
  const { p, s } = useStage();
  return (
    <div
      style={{
        position: "absolute",
        top: p ? 88 : 71,
        left: p ? 0 : 98,
        width: p ? 1080 : "auto",
        textAlign: p ? "center" : "left",
        ...mono(p ? 28 : 23),
        color: "#f1dfc5",
        opacity: move(s, 2.54, 2.93) * (1 - move(s, 29.15, 29.58)),
      }}
    >
      ORBIT / SCRIPTED DEMO
    </div>
  );
};
// Keep the header and status of each captured state. Reveal just the changed region.
const Story = () => {
  const { p, w, s } = useStage();
  const arrive = move(s, 2.5, 3.28),
    switcher = move(s, 4.14, 4.78);
  const orient = move(s, 5.02, 5.85),
    close = move(s, 6.15, 6.95),
    send = move(s, 8.05, 8.68);
  const check = move(s, 10.77, 11.24),
    expand = move(s, 12.78, 13.29);
  const photos = move(s, 15.1, 15.93),
    pick = move(s, 17.78, 18.53);
  const title = move(s, 20.68, 21.21),
    menu = move(s, 22.25, 22.58);
  const compare = move(s, 23.28, 23.66),
    drawer = move(s, 25.97, 26.55);
  const project = move(s, 27.38, 27.9),
    away = move(s, 29, 29.88);
  const slide = (enter: number, exit = 0): Style => ({
    transform: "translateX(" + (1 - enter - exit) * 336 + "px)",
  });
  const focus =
    203 +
    47 * switcher -
    84 * orient +
    348 * close -
    317 * send -
    31 * check +
    35 * expand +
    303 * photos -
    98 * pick -
    222 * title +
    26 * compare -
    64 * drawer -
    21 * project;
  const width = p
    ? 751 +
      69 * switcher +
      91 * close -
      28 * send +
      24 * check +
      17 * photos -
      72 * pick +
      46 * title -
      34 * drawer
    : 746 +
      137 * switcher +
      48 * close -
      103 * send +
      74 * check +
      27 * photos -
      96 * pick +
      85 * title -
      89 * drawer;
  const centerX =
    (p ? w / 2 : 1388) + 55 * (1 - arrive) + (p ? 1130 : 1350) * away;
  const bottomShot = move(s, 2.78, 3.18) * (1 - move(s, 29, 29.55));
  const portraitFocus =
    226 +
    22 * switcher -
    47 * orient +
    344 * close -
    322 * send +
    7 * check +
    300 * photos -
    82 * pick -
    225 * title +
    14 * drawer;
  const centerY = (p ? 1260 : 544) + 1710 * (1 - arrive) + 68 * away;
  const yaw =
    13 - 13 * arrive + 2.35 * Math.sin(s * 1.05) * (1 - away) + 19 * away;
  const tilt = -6 * (1 - arrive) + 0.67 * Math.sin(s * 1.02) + 11 * away;
  const response = (time: number, start: number, height: number): Style => ({
    clipPath:
      "inset(0 0 " +
      Math.max(
        0,
        652 -
          start -
          height *
            (0.8 * cut(s, time, time + 1.18) + 0.2 * reveal(s, time, 1.18)),
      ) +
      "px 0)",
  });
  const pop = menu * (1 - compare);
  // Cover only the still-untyped part of the captured draft. Move between word edges.
  const stops = [21, 52, 74, 103, 114, 152, 184, 222, 281];
  const textProgress = cut(s, 6.41, 7.66) * 8;
  const edge = stops[Math.floor(textProgress)];
  const draft = (
    <>
      <Screen id="selected" />
      <div
        style={{
          position: "absolute",
          background: "#22201d",
          left: edge,
          top: 548,
          width: 289 - edge,
          height: 24,
        }}
      />
    </>
  );
  return (
    <>
      <Phone
        x={centerX}
        y={centerY}
        width={width}
        focus={p ? portraitFocus : focus}
        tilt={tilt}
        yaw={yaw}
        pitch={2 * Math.cos(s)}
      >
        {s < 6.23 && (
          <>
            <Screen id="providers" />
            {s >= 5.42 && draft}
            <Screen
              id="picker"
              style={{
                transform:
                  "translateY(" +
                  (1 - switcher + move(s, 5.43, 6.18)) * 652 +
                  "px)",
              }}
            />
            <Tap x={62} y={267} time={5.37} />
          </>
        )}
        {s >= 6.23 && s < 8.69 && (
          <div style={{ position: "absolute" }}>
            {draft}
            <Tap x={301} y={596} time={8.08} />
          </div>
        )}
        {s >= 8.05 && s < 11.25 && (
          <div
            style={{
              ...slide(send, check),
              position: "absolute",
              width: 336,
              height: 652,
              background: "#f9f6ef",
            }}
          >
            <Screen id="paper" style={response(8.6, 129, 523)} />
          </div>
        )}
        {s >= 10.77 && s < 15.94 && (
          <div style={{ ...slide(check, photos), position: "absolute" }}>
            <Screen id="search" />
            <div
              style={{
                position: "absolute",
                top: 239,
                left: 0,
                width: 336,
                height: 70,
                background: "#141312",
                opacity: expand,
              }}
            />
            <Screen
              id="sources"
              style={{
                clipPath: "inset(0 0 " + (652 - 196 - 456 * expand) + "px 0)",
              }}
            />
            <Tap x={301} y={215} time={12.77} />
          </div>
        )}
        {s >= 15.1 && s < 18.54 && (
          <div style={{ ...slide(photos, pick), position: "absolute" }}>
            <Screen id="tray" />
            <Tap x={301} y={595} time={17.81} />
          </div>
        )}
        {s >= 17.78 && s < 21.22 && (
          <div
            style={{
              ...slide(pick, title),
              position: "absolute",
              width: 336,
              height: 652,
              background: "#141312",
            }}
          >
            <Screen id="cover" style={response(18.48, 397, 255)} />
          </div>
        )}
        {s >= 20.68 && (
          <div style={{ ...slide(title), position: "absolute" }}>
            <Screen id="first" />
            <Tap x={192} y={226} time={22.24} />
            {pop > 0 && (
              <Screen
                id="actions"
                style={{
                  clipPath: "inset(239px 109px 296px 18px)",
                  transformOrigin: "193px 235px",
                  transform: "scale(" + (0.83 + 0.17 * pop) + ")",
                  opacity: pop,
                }}
              />
            )}
            <Tap x={119} y={276} time={23.28} />
            {compare > 0 && (
              <Screen
                id="compare"
                style={{ ...response(23.56, 251, 401), opacity: compare }}
              />
            )}
            <Tap x={22} y={25} time={25.96} />
            {drawer > 0 && (
              <>
                <div
                  style={{
                    position: "absolute",
                    width: 336,
                    height: 652,
                    background: "#000",
                    opacity: 0.38 * drawer,
                  }}
                />
                <Screen
                  id="drawer"
                  style={{
                    clipPath: "inset(0 42px 0 0)",
                    transform: "translateX(" + 294 * (drawer - 1) + "px)",
                  }}
                />
                <Tap x={66} y={151} time={27.36} />
                <Screen
                  id="project"
                  style={{
                    clipPath: "inset(0 42px 0 0)",
                    transform: "translateX(" + 294 * (project - 1) + "px)",
                  }}
                />
              </>
            )}
          </div>
        )}
      </Phone>
      {p && bottomShot > 0 && (
        <AbsoluteFill
          style={{
            opacity: bottomShot,
            background:
              "linear-gradient(#0e0b09 0%,#0e0b09 25%,#0e0b09f7 28%,transparent 36%)",
          }}
        />
      )}
      {s >= 15.17 &&
        s < 17.6 &&
        [1, 2, 3, 4, 5, 6].map((n, i) => {
          const a = reveal(s, 15.17 + i * 0.075, 0.85),
            b = move(s, 16.32 + i * 0.058, 17.04 + i * 0.058);
          const x = centerX + (i - 2.5) * (p ? 143 : 145),
            y = centerY - (p ? 310 : 232) + 20 * (i - 2.5) ** 2;
          const tx = centerX + ((Math.min(i, 4) * 55 - 133) * width) / 336,
            ty = centerY;
          return (
            <Img
              key={n}
              src={staticFile("ui/" + n + ".jpg")}
              style={{
                ...at(
                  x + (tx - x) * b,
                  y + (ty - y) * b + (1 - a) * 385,
                  "rotate(" + (i - 2.5) * 7 * (1 - b) + "deg)",
                  a * (1 - b ** 5),
                ),
                width: 224 - 121 * b,
                borderRadius: 22,
                boxShadow: "0 12px 40px #0008",
                border: "2px solid #ffffff55",
              }}
            />
          );
        })}
    </>
  );
};

const Finish = () => {
  const { s, p, w, h } = useStage();
  const page = move(s, 29.16, 29.99),
    exit = move(s, 31.02, 31.96);
  const show = reveal(s, 31.44, 0.86),
    info = reveal(s, 31.86, 0.77);
  const size = p ? 810 : 745;
  return (
    <>
      {s < 32 && (
        <div
          style={{
            ...at(
              w / 2 - (1 - page) * w * 0.48 + exit * w * 0.18,
              h / 2,
              "perspective(3400px) rotateY(" +
                (27 * (1 - page) - 12 + 17 * exit) +
                "deg) rotateZ(" +
                (-6 + 1.94 * (s - 29.5) + 9 * exit) +
                "deg) scale(" +
                (0.94 + 0.05 * (s - 29.6)) +
                ")",
              page * (1 - move(s, 31.05, 31.52)),
            ),
            width: size,
            height: size * 1.04,
            overflow: "hidden",
            boxShadow:
              "-3px 1px #48332b,-7px 0 #201e1b,-12px 3px #151310,0 45px 110px #000c",
            borderRadius: 5,
          }}
        >
          <Img
            src={staticFile("ui/3.jpg")}
            style={{ height: "100%", width: "100%", objectFit: "cover" }}
          />
          <AbsoluteFill
            style={{
              background:
                "linear-gradient(90deg,#0006,#fff2 2%,#0006 4%,transparent 6%),linear-gradient(0deg,#0d0908cd,transparent 55%)",
            }}
          />
          <div
            style={{
              position: "absolute",
              bottom: 73,
              left: 77,
              ...serif(91),
            }}
          >
            Where Water Burns
          </div>
          <div
            style={{ position: "absolute", bottom: 39, left: 83, ...mono(21) }}
          >
            YOSEMITE / FIELD NOTES
          </div>
        </div>
      )}
      <div
        style={{
          ...at(
            w / 2,
            h / 2 - (p ? 40 : 10),
            "scale(" + (0.92 + 0.08 * show) + ")",
            show,
          ),
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
        }}
      >
        <Logo size={p ? 228 : 214} />
        <div
          style={{
            ...serif(p ? 97 : 91),
            color: gold,
            marginTop: 54,
            opacity: info,
            transform: "translateY(" + (1 - info) * 40 + "px)",
          }}
        >
          Download for Android
        </div>
        <div
          style={{
            ...type(p ? 53 : 55, 480),
            letterSpacing: "-.032em",
            marginTop: 22,
            opacity: info,
          }}
        >
          github.com/orcaonmars/Orbit
        </div>
        <div
          style={{
            ...type(p ? 35 : 34, 405),
            letterSpacing: "-.016em",
            marginTop: p ? 104 : 76,
            opacity: info,
          }}
        >
          Free and open source. Provider fees may apply.
        </div>
      </div>
    </>
  );
};

export const Film = () => {
  const { s } = useStage();
  return (
    <Stage>
      <Audio src={staticFile("prelude.wav")} />
      {s < 3.25 && <Hero />}
      {s >= 2.5 && s < 29.88 && <Story />}
      <Copy />
      <DemoLabel />
      {s >= 29.16 && <Finish />}
    </Stage>
  );
};
