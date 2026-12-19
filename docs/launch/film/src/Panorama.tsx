import { at, lens, mix, Stage, travel, unit, useMark, useStage } from "./design";
import { Lyon } from "./Lyon";
import { useShot } from "./Slot";

// Start on the exact printed area of the viewer. The price and the phone
// leave on the cut. The photograph can now open up beyond the paper.
export function Panorama() {
  const { t, length } = useShot();
  const { portrait, w, h } = useStage();
  const { dot } = useMark();
  const zoom = portrait ? 1.39 : 1.14;
  const open = travel(t / (portrait ? 0.49 : 1.43));
  const height = mix(144 * zoom, h, open),
    width = mix(160 * zoom, w, open);
  const cx = mix(portrait ? 168 : w / 2, w / 2, open);
  const cy = mix((portrait ? 280 : h / 2) - 16 * zoom, h / 2, open);
  const shot = unit((t - (portrait ? 0.1 : 1.05)) / (length - (portrait ? 0.1 : 1.05)));
  const track = shot ** 1.45 * (portrait ? 764 : 1830);
  const engine = portrait
    ? 716 - 120 * open + 250 * travel((shot - 0.29) / 0.56)
    : 716 - 68 * Math.sin(shot * Math.PI) + travel((shot - 0.63) / 0.37) * 632;

  // On the left-hand accent change to a parallel tracking close-up.
  // Return to a full view on the last run up to the cadence.
  const tight = !portrait && t >= 3.35 && t < 5.0;
  const final = portrait ? travel((t - 0.83) / 0.68) : Number(t >= 5);
  const field = tight ? 287 : mix(600, portrait ? 760 : 600, open);
  const viewWidth = (field * width) / height;
  const targetX = 636 + ((w / 2 - dot.x) * field) / h;
  const targetY = 148 + ((h / 2 - dot.y) * field) / h;
  const x = tight ? engine - 90 : mix(480 + (portrait ? 36 : track * 0.06) * open, targetX, final);
  const y = tight ? 309 : mix(300, targetY, final);
  const close = travel((t - length + (portrait ? 0.56 : 0.74)) / (portrait ? 0.48 : 0.64));
  const r = mix(Math.hypot(w, h) * 0.76, dot.r, close);
  return (
    <Stage>
      <div
        data-panorama=""
        style={{ ...at(0, 0), width: w, height: h, clipPath: `circle(${r}px at ${dot.x}px ${dot.y}px)` }}
      >
        <div
          style={{
            ...lens(cx, cy, width, height, 1),
            overflow: "hidden",
            borderRadius: zoom * 10 * (1 - open),
          }}
        >
          <svg
            width={width}
            height={height}
            viewBox={`${x - viewWidth / 2} ${y - field / 2} ${viewWidth} ${field}`}
          >
            <Lyon t={t} track={track} nose={engine} hill={portrait ? open * 78 : 0} />
          </svg>
        </div>
      </div>
    </Stage>
  );
}
