import { useId } from "react";
import { at, Brand, Caption, center, ink, mix, Stage, travel, unit, useStage } from "./design";
import { fares, lowest } from "./fares";
import { useShot } from "./Slot";
import { edition } from "./Posters";
import { Print } from "./Ticket";

// The cropped photographs on the two sides of the aperture follow a
// shallow curve at the front of the lens. At the back they lie flat in
// two banks of 100. Project the centre and tangent of each print.
function Aperture({
  distance,
  gather = 0,
  gap,
  shift = 0,
}: {
  distance: number;
  gather?: number;
  gap: number;
  shift?: number;
}) {
  const { w, h, portrait } = useStage();
  const id = useId();
  const columns = portrait ? 10 : 20;
  const rows = 100 / columns;
  const cy = portrait ? 296 : h / 2;
  const { cx, ty, zoom } = useDraftPosition();
  const trayX = cx - 98 * zoom;
  const trayY = ty - 84 * zoom;
  const xStep = (w / columns) * distance;
  const bend = unit((distance - 1) / 2);
  const gutter = mix(1.8, 5, bend);
  const angle = portrait ? 6 : 9;
  const frameAspect =
    mix(xStep - gutter, 48 * zoom, gather) /
    mix(mix(((cy - gap) / rows) * distance, xStep * 0.96, bend) - gutter, 48 * zoom, gather);
  return (
    <svg
      aria-hidden="true"
      data-aperture={gather > 0 ? "closing" : "open"}
      width={w}
      height={h}
      style={at(0, 0)}
    >
      <defs>
        <clipPath id={id + "mask"}>
          <rect x="-50" y="-50" width="100" height="100" rx={mix(10, 29, travel(gather))} />
        </clipPath>
        {[0, 1, 2, 3].flatMap((version) =>
          lowest.map(({ city }) => (
            <g key={city + version} id={id + city + version}>
              <rect
                x="-50"
                y="-50"
                width="100"
                height="100"
                rx={mix(10, 29, travel(gather))}
                stroke={ink.bg}
                strokeWidth={1 + 6 * travel(gather)}
                fill={ink.bg}
              />
              <g clipPath={`url(#${id}mask)`}>
                <svg x="-50" y={-50 * frameAspect} width="100" height={100 * frameAspect}>
                  <Print city={city} version={version} />
                </svg>
              </g>
              <rect
                x="-50"
                y="-50"
                width="100"
                height="100"
                fill="none"
                stroke={ink.bg}
                strokeWidth={1 + 5 * travel(gather)}
                rx={mix(10, 29, travel(gather))}
              />
            </g>
          )),
        )}
      </defs>
      {fares.map((_, i) => {
        const index = 199 - i;
        const side = index < 100 ? -1 : 1;
        const line = Math.floor((index % 100) / columns);
        const column = index % columns;
        const tier = (side < 0 ? cy - gap : h - cy - gap) / rows;
        const sy = mix(tier * distance, xStep * 0.96, bend);
        const delta = (column - (columns - 1) * 0.5) * xStep + shift * side;
        const leanX = delta / (w / 2);
        const curve = bend * (portrait ? 18 : 38) * leanX ** 2;
        const x = w / 2 + delta;
        const y = cy + side * (gap + (line + 0.5) * sy - curve);
        if (!gather && (Math.abs(delta) > w * 0.5 + xStep || y < -sy || y > h + sy)) return null;
        const k = travel(gather * 1.45 - 0.45 * (1 - line / rows));
        const closing = unit(1 - (Math.abs(delta) / w) * 0.75);
        const arc = Math.sin(Math.PI * k) * side * closing;
        const fixed = index === 0 ? 0 : index === 1 ? -1 : 1;
        const tx = mix(x, trayX + 16 * fixed * zoom, k) + arc * 24;
        const ty2 = mix(y, trayY + (index === 0 ? 0 : 4) * zoom, k) + arc * 12;
        const turn = mix(-side * leanX * angle * bend, 12 * fixed, k);
        const sx2 = mix(xStep - gutter, 48 * zoom, k);
        const sy2 = mix(sy - gutter, 48 * zoom, k);
        return (
          <use
            key={index}
            href={"#" + id + fares[index].city + edition(fares[index])}
            transform={`translate(${tx} ${ty2}) rotate(${turn}) scale(${sx2 / 100} ${sy2 / 100})`}
          />
        );
      })}
    </svg>
  );
}

export function useDraftPosition() {
  const { w, h, portrait, compact } = useStage();
  return {
    cx: portrait ? 168 : w / 2,
    ty: portrait ? 298 : h / 2 - (compact ? 8 : 4),
    zoom: portrait ? 1 : compact ? 1.11 : 1.25,
  };
}

export function Covers() {
  return (
    <>
      {[1, 2, 0].map((i) => {
        const side = i === 0 ? 0 : i === 1 ? -1 : 1;
        return (
          <div
            key={i}
            style={{
              ...at(22 + side * 16, side ? 8 : 4),
              width: 48,
              height: 48,
              rotate: side * 12 + "deg",
              overflow: "hidden",
              borderRadius: 14,
              outline: "2px solid " + ink.bg,
            }}
          >
            <Print city={fares[i].city} />
          </div>
        );
      })}
    </>
  );
}

export function Opening({ fixed = false }: { fixed?: boolean }) {
  const { t, length } = useShot();
  const { w, h, portrait, compact } = useStage();
  const fly = travel((t / length - 0.075) / 0.48);
  const gather = fixed ? 0 : compact ? unit((t - 1.2) / 0.35) : unit((t - length + 0.53) / 0.5);
  const distance = fixed
    ? 3.72
    : compact
      ? mix(3.16, 1, travel((t - 0.18) / 0.75))
      : mix(portrait ? 3.46 : 4.7, 1, fly);
  const middle = portrait ? 296 : h / 2;
  const gap = portrait ? 90 : compact ? 76 : fixed ? 105 : mix(84, 72, fly);
  const first = portrait || t / length < 0.46;
  const full = compact || fixed;
  return (
    <Stage>
      <Aperture
        distance={distance}
        gap={gap}
        gather={gather}
        shift={full ? 0 : ((t / length) * 52 - 16) * (1 - fly)}
      />
      {fixed ? (
        <div style={{ ...at(0, 108), width: w, ...center, scale: 1.12 }}>
          <Brand />
        </div>
      ) : null}
      {!full && gather < 0.06 ? (
        <div
          style={{
            ...at(0, middle - (portrait ? 56 : 58)),
            width: portrait ? 336 : w,
            ...center,
            scale: portrait ? 1.16 : 1.08,
          }}
        >
          <Brand />
        </div>
      ) : null}
      {full ? (
        gather < 0.06 ? (
          <Caption x={w / 2} y={middle + (fixed ? 18 : -4)} scale={fixed ? 1.31 : 1.22}>
            200 screenshots.
            <br />
            One message.
          </Caption>
        ) : null
      ) : gather < 0.06 ? (
        <Caption
          x={portrait ? 168 : w / 2}
          y={middle + 14}
          size={portrait ? 34 : 44}
          scale={portrait ? 1.32 : 1.76}
        >
          {first ? "200 screenshots." : "One message."}
        </Caption>
      ) : null}
    </Stage>
  );
}
