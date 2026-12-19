import type { CSSProperties, ReactNode } from "react";
import { useLayoutCheck } from "./check-layout";
import { loadFont } from "@remotion/fonts";
import {
  AbsoluteFill,
  cancelRender,
  continueRender,
  delayRender,
  Easing,
  Img,
  interpolate,
  staticFile,
  useVideoConfig,
} from "remotion";

// Android ui/theme and Desktop src/ui/theme.css, Night with Sun.
export const ink = {
  code: "#111315",
  bg: "#16181A",
  surface: "#222428",
  raised: "#25272B",
  surface2: "#2D3034",
  bubble: "#303137",
  line: "#3A3D42",
  faint: "#ABA499",
  muted: "#C2BAB0",
  text: "#F3F0EA",
  sun: "#DDA77F",
  onSun: "#24160C",
} as const;

const ready = delayRender("Load the bundled Orbit fonts");
const fonts = Promise.all([
  loadFont({ family: "Geist", weight: "100 900", url: staticFile("fonts/geist_variable.ttf") }),
  loadFont({
    family: "Instrument Serif",
    weight: "400",
    url: staticFile("fonts/instrument_serif_regular.ttf"),
  }),
]);
fonts.then(() => continueRender(ready)).catch(cancelRender);

export const row: CSSProperties = { display: "flex", alignItems: "center" };
export const between: CSSProperties = { ...row, justifyContent: "space-between" };
export const center: CSSProperties = { ...row, justifyContent: "center" };
export const digits: CSSProperties = { fontVariantNumeric: "tabular-nums" };
export const at = (left: number, top: number): CSSProperties => ({ position: "absolute", left, top });
export const title = (size: 20 | 24 | 28 | 32 | 34 | 44): CSSProperties => ({
  fontFamily: "Instrument Serif",
  fontSize: size,
  fontWeight: 400,
  lineHeight: { 20: 26, 24: 30, 28: 34, 32: 38, 34: 40, 44: 48 }[size] + "px",
});
export const ease = Easing.bezier(0.22, 0.75, 0.24, 1);
export const move = (t: number, start: number, ms: 100 | 150 | 200) =>
  interpolate(t, [start, start + ms / 1000], [0, 1], {
    extrapolateLeft: "clamp",
    extrapolateRight: "clamp",
    easing: ease,
  });

// Logical camera aperture for each aspect ratio. Close-ups scale a complete unit
// of typography or interface without changing the product's internal type scale.
export const useStage = () => {
  const { width, height, fps } = useVideoConfig();
  const portrait = width < height;
  const gallery = width === 1270;
  const scale = portrait ? width / 360 : gallery ? 2 : width / 640;
  const w = width / scale,
    h = height / scale;
  return { w, h, fps, scale, portrait, gallery, compact: h === 320 };
};

export function Stage({ children }: { children: ReactNode }) {
  const { w, h, scale } = useStage();
  const root = useLayoutCheck(fonts, ink);
  return (
    <AbsoluteFill style={{ background: ink.bg, overflow: "hidden" }}>
      <div
        ref={root}
        data-stage=""
        style={{
          ...at(0, 0),
          width: w,
          height: h,
          scale,
          transformOrigin: "top left",
          fontFamily: "Geist",
          fontSize: 16,
          fontWeight: 400,
          lineHeight: "26px",
          color: ink.text,
          fontSynthesis: "none",
          whiteSpace: "nowrap",
        }}
      >
        {children}
      </div>
    </AbsoluteFill>
  );
}

export function Brand({ large = false }: { large?: boolean }) {
  return (
    <div
      data-copy=""
      style={{
        ...row,
        gap: large ? 12 : 8,
        fontSize: large ? 24 : 18,
        fontWeight: 600,
        lineHeight: large ? "32px" : "24px",
      }}
    >
      <Img width={large ? 32 : 24} height={large ? 32 : 24} src={staticFile("mark.svg")} />
      Orbit
    </div>
  );
}

// Paths from OrbitIcons.kt and the Windows Icon set, on their original 24-unit grid.
const symbols = {
  bolt: "m13 2-8 12h6l-1 8 9-12h-6l1-8Z",
  add: "M12 5V19M5 12H19",
  up: "M12 20V4M5.5 10.5L12 4L18.5 10.5",
  close: "M5 5L19 19M19 5L5 19",
  expand: "M6 9L12 15L18 9",
  next: "M9 6L15 12L9 18",
  photo:
    "M5 4H19Q21 4 21 6V18Q21 20 19 20H5Q3 20 3 18V6Q3 4 5 4ZM21 15L16 10L5 20M10.5 9.5a1.5 1.5 0 1 1-3 0a1.5 1.5 0 1 1 3 0",
  mic: "M9 5C9 1 15 1 15 5V12C15 16 9 16 9 12ZM5 10V12C5 21 19 21 19 12V10M12 19V22",
};
export function Icon({ name, size = 24 }: { name: keyof typeof symbols; size?: number }) {
  return (
    <svg
      aria-hidden="true"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.75"
      strokeLinejoin="round"
      strokeLinecap="round"
    >
      <path d={symbols[name]} />
    </svg>
  );
}

export const unit = (x: number) => Math.min(1, Math.max(0, x));
export const mix = (from: number, to: number, k: number) => from + (to - from) * k;
// Editorial camera motion has longer travel than an interaction in the app.
export const travel = (x: number) => unit(x) ** 2 * (3 - 2 * unit(x));
export const lens = (
  cx: number,
  cy: number,
  width: number,
  height: number,
  scale: number,
): CSSProperties => ({
  ...at(cx - (width * scale) / 2, cy - (height * scale) / 2),
  width,
  height,
  scale,
  transformOrigin: "top left",
});

export function Caption({
  children,
  x,
  y,
  scale = 1,
  size = 44,
}: {
  children: ReactNode;
  x: number;
  y: number;
  scale?: number;
  size?: 20 | 24 | 28 | 32 | 34 | 44;
}) {
  return (
    <div
      data-copy=""
      style={{
        ...at(x, y),
        ...title(size),
        textAlign: "center",
        transform: "translate(-50%,-50%) scale(" + scale + ")",
      }}
    >
      {children}
    </div>
  );
}

export function Note({
  children,
  x,
  y,
  color = ink.muted,
  scale = 1,
}: {
  children: ReactNode;
  x: number;
  y: number;
  color?: string;
  scale?: number;
}) {
  return (
    <div
      data-copy=""
      style={{
        ...at(x, y),
        fontWeight: 500,
        fontSize: 13,
        lineHeight: "17px",
        color,
        textAlign: "center",
        transform: "translate(-50%,-50%) scale(" + scale + ")",
      }}
    >
      {children}
    </div>
  );
}

// The camera lands on the centre of the Sun circle in docs/site/mark.svg.
// 24 units across, centre (18.2, 5.8), radius 3.25. The lockup is 104 wide.
export function useMark() {
  const { portrait, w, h } = useStage();
  const cx = portrait ? 168 : w / 2;
  const cy = portrait ? 288 : h / 2;
  const y = cy - (portrait ? 52 : 40);
  const k = portrait ? 1.95 : 2.6;
  const dot = {
    x: cx + (-52 + (18.2 * 32) / 24) * k,
    y: y + (-16 + (5.8 * 32) / 24) * k,
    r: ((3.25 * 32) / 24) * k,
  };
  return { cx, cy, k, y, dot };
}
