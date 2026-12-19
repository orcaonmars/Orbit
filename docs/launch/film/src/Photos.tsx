import { memo, useId } from "react";
import { Interactive } from "remotion";
import { at, between, center, digits, Icon, ink, move, row, title, useStage } from "./design";
import { fares, lowest, question } from "./fares";
import { Covers, Frame } from "./Opening";
import { Slot, useShot, useTake } from "./Slot";
import { Print, Ticket } from "./Ticket";

const label = { fontSize: 12, fontWeight: 500, lineHeight: "16px", letterSpacing: 0.1, color: ink.muted };

function Composer() {
  const { t, press } = useShot();
  const enter = move(t, 0.1, 150);
  const typed = Math.min(question.length, question.indexOf("train") + Math.floor(Math.max(0, t - 0.2) * 18));
  return (
    <>
      <Covers fold={move(t, 0, 200)} />
      <div style={{ opacity: enter }}>
        <div style={{ ...between, height: 64 }}>
          <div style={{ position: "relative", width: 92, height: 64 }}>
            <span
              style={{
                ...at(52, 44),
                ...digits,
                color: ink.onSun,
                background: ink.sun,
                borderRadius: 40,
                padding: "2px 8px",
                fontSize: 13,
                fontWeight: 500,
                lineHeight: "17px",
              }}
            >
              200
            </span>
          </div>
          <div style={row}>
            <div style={{ ...center, width: 48, height: 48 }}>
              <Icon name="expand" />
            </div>
            <div style={{ ...center, ...label, height: 48, paddingInline: 8, color: ink.sun }}>Clear all</div>
          </div>
        </div>
        <div style={{ ...label, ...at(4, 72) }}>
          200 photos in 5 rounds. Each round fits 10 grids
          <br />
          of up to 4 photos. That's 5 extra requests.
        </div>
        <div
          style={{
            ...at(0, 120),
            width: 288,
            height: 104,
            background: ink.raised,
            border: "1px solid " + ink.line,
            borderRadius: 20,
          }}
        >
          <div style={at(16, 12)}>
            {question.slice(0, typed)}
            {typed < question.length ? <span style={{ borderRight: "2px solid " + ink.sun }} /> : null}
          </div>
          <div style={{ ...between, ...at(12, 48), width: 260, height: 44 }}>
            <div
              style={{
                ...center,
                width: 36,
                height: 36,
                borderRadius: 36,
                background: ink.surface2,
                border: "1px solid " + ink.line,
              }}
            >
              <Icon name="add" size={20} />
            </div>
            <div style={{ ...row, gap: 16, color: ink.muted }}>
              <Icon name="mic" />
              <div
                style={{
                  ...center,
                  width: 40,
                  height: 40,
                  scale: 1 - press * 0.1,
                  borderRadius: 40,
                  background: ink.sun,
                  color: ink.onSun,
                }}
              >
                <Icon name="up" />
              </div>
            </div>
          </div>
        </div>
      </div>
    </>
  );
}

export function Draft() {
  const { h, portrait } = useStage();
  return (
    <Frame>
      <Interactive.Div
        name="The Android question"
        data-copy=""
        style={at(portrait ? 32 : 40, portrait ? 120 : h / 2 - 56)}
      >
        <div style={title(portrait ? 34 : 44)}>Ask on Android</div>
        <div style={{ marginTop: 12, color: ink.muted }}>Use a model that reads images.</div>
      </Interactive.Div>
      <div style={at(portrait ? 28 : 316, portrait ? 232 : h / 2 - 112)}>
        <Slot id="A">
          <Composer />
        </Slot>
      </div>
    </Frame>
  );
}

// The same ordered set is 40 wide in landscape and wraps every 20 in portrait.
// Only three masters need to be drawn, even though there are 200 visible prints.
const Index = memo(function Index({ active, phase = 1 }: { active: number; phase?: number }) {
  const id = useId();
  const { portrait, compact } = useStage();
  const columns = portrait ? 20 : 40;
  const w = columns * 14;
  const height = portrait ? 192 : 120;
  const sx = w / columns,
    sy = height / (200 / columns);
  return (
    <svg
      aria-hidden="true"
      style={at(portrait ? 32 : 40, portrait ? 268 : compact ? 132 : 164)}
      width={w}
      height={height}
      viewBox={`0 0 ${w} ${height}`}
    >
      <defs>
        {lowest.map(({ city }) => (
          <g id={id + city} key={city}>
            <clipPath id={id + city + "crop"}>
              <rect width={sx - 3} height={sy - 3} rx={2} />
            </clipPath>
            <g clipPath={`url(#${id}${city}crop)`}>
              <rect width={sx - 3} height={sy - 3} fill={ink.text} />
              <svg width={sx - 3} height={sy - 7}>
                <Print city={city} />
              </svg>
              <path d={`M2 ${sy - 5}h3m2 0h2`} stroke={ink.line} />
            </g>
          </g>
        ))}
      </defs>
      {fares.map(({ city, no }, i) => {
        const x = (i % columns) * sx + 1.5,
          y = Math.floor(i / columns) * sy + 1.5;
        const inBatch = Math.floor(i / 40) === active;
        const light = Math.max(0, Math.min(1, phase * 1.3 - ((i % 40) / 40) * 0.3));
        const focus = inBatch ? 0.68 + 0.32 * light : 0;
        return <use key={no} href={"#" + id + city} x={x} y={y} opacity={0.25 + 0.75 * focus} />;
      })}
    </svg>
  );
});

function Readout({ batch, progress }: { batch: number; progress: number }) {
  return (
    <div style={{ ...row, gap: 12, height: 56 }}>
      <div style={{ ...center, width: 40, height: 40, position: "relative" }}>
        <svg width={40} height={40} style={at(0, 0)} fill="none" strokeWidth="4">
          <circle cx="20" cy="20" r="18" stroke={ink.line} />
          {progress > 0 ? (
            <circle
              cx="20"
              cy="20"
              r="18"
              pathLength={1}
              strokeDasharray={`${progress} 1`}
              stroke={ink.sun}
              transform="rotate(-90 20 20)"
              strokeLinecap="round"
            />
          ) : null}
        </svg>
        <Icon name="photo" size={20} />
      </div>
      <div style={{ ...digits, fontSize: 15, lineHeight: "21px" }}>
        Reading {batch * 40 + 1} to {batch * 40 + 40} of 200
      </div>
    </div>
  );
}

export function Reading() {
  const { compact, portrait } = useStage();
  const { t, length } = useShot();
  const batch = Math.min(4, Math.floor((5 * t) / length));
  const phase = move(t, (batch * length) / 5, 150);
  const progress = batch === 0 ? 0 : (batch - 1 + phase) / 5;
  const y = compact ? 64 : 92;
  return (
    <Frame>
      <Interactive.Div
        name="The batch size"
        data-copy=""
        style={{ ...at(portrait ? 32 : 40, portrait ? 120 : y), ...title(portrait ? 34 : 44) }}
      >
        5 batches of 40
      </Interactive.Div>
      <div style={at(portrait ? 32 : 352, portrait ? 176 : y - 4)}>
        <Slot id="B">
          <Readout batch={batch} progress={progress} />
        </Slot>
      </div>
      <Index active={batch} phase={phase} />
    </Frame>
  );
}

// The three illustrated crops replace the contact sheet. Keep the printed
// number and the link legible at the width of a README on a phone.
function Shortlist({ tap }: { tap: number }) {
  const { t, length } = useShot();
  const { portrait, h } = useStage();
  const height = portrait ? 132 : 176;
  const width = portrait ? 88 : 84;
  // The prints are cropped at different edges. Express the train's position
  // in the common film space before converting to each print's coordinates.
  const unit = 288 / (height - 32);
  const crop = 320 - width * unit;
  const head = -8 + 264 * Math.max(0, Math.min(1, (t - 0.375) / (length - 1)));
  return (
    <>
      {lowest.map(({ city, no }, i) => {
        const nose = (head - i * 96) * unit + [crop / 2, 0, crop][i];
        const enter = move(t, i * 0.125, 200);
        return (
          <div
            key={no}
            style={{
              ...at((portrait ? 32 : 324) + 96 * i, (portrait ? 344 : h / 2 - height / 2) + 12 * (1 - enter)),
              opacity: enter * (i ? (1 - 0.32 * tap) * (1 - move(t, length - 0.15, 150)) : 1),
              width,
              height,
              overflow: "hidden",
              background: ink.text,
              borderRadius: 10,
              outline: i === 0 && tap > 0 ? "2px solid " + ink.sun : "none",
              outlineOffset: 2,
            }}
          >
            <div style={{ height: height - 32 }}>
              <Print city={city} nose={nose} edge={i === 0 ? "Mid" : i === 1 ? "Min" : "Max"} />
            </div>
            <div
              style={{
                ...center,
                ...digits,
                color: ink.bg,
                height: 32,
                fontWeight: 500,
                fontSize: 13,
                lineHeight: "17px",
              }}
            >
              Photo {no}
            </div>
          </div>
        );
      })}
    </>
  );
}

function Result({ tap }: { tap: number }) {
  return (
    <div style={{ ...digits, width: 256 }}>
      <div style={{ ...row, justifyContent: "flex-end" }}>
        <div style={{ padding: "8px 12px", borderRadius: "16px 16px 6px 16px", background: ink.bubble }}>
          {question}
        </div>
      </div>
      <div style={{ ...label, marginTop: 8 }}>Simulated reply</div>
      {lowest.map(({ city, no, price }, i) => (
        <div key={no} style={{ ...row, height: 30 }}>
          <span style={{ width: 80 }}>{city}</span>
          <span style={{ width: 80 }}>€{price}</span>
          <span
            style={{
              position: "relative",
              color: ink.sun,
              textDecoration: "underline",
              textUnderlineOffset: 2,
            }}
          >
            {i === 0 ? (
              <div
                style={{
                  ...at(-8, -2),
                  width: 80,
                  height: 30,
                  borderRadius: 6,
                  background: ink.sun,
                  opacity: 0.14 * tap,
                }}
              />
            ) : null}
            photo {no}
          </span>
        </div>
      ))}
    </div>
  );
}

function Viewer({ end, fixed }: { end: boolean; fixed: boolean }) {
  const { t, length } = useShot();
  const { portrait } = useStage();
  // Match the crop around photo 37, then open the edges on the original.
  // The text stays at its own optical size through the change of scale.
  const open = fixed ? 1 : move(t, 0, 200);
  const reveal = fixed ? 1 : move(t, 0.1, 150);
  const label = !fixed && t < 0.1;
  const header = reveal * (end ? 1 - move(t, length - 0.35, 150) : 1);
  const fit = (start: number, finish: number) => start + (finish - start) * open;
  const width = fit(portrait ? 88 : 84, 160);
  const height = fit(portrait ? 132 : 176, 232);
  const magnification = fit(portrait ? 100 / 144 : 1, 1);
  return (
    <>
      {header > 0 ? (
        <div
          style={{ ...row, opacity: header, height: 48, fontSize: 18, fontWeight: 600, lineHeight: "24px" }}
        >
          <div style={{ ...center, width: 48 }}>
            <Icon name="close" />
          </div>
          Photo 37 of 200
        </div>
      ) : null}
      <div
        style={{
          ...at(fit(portrait ? -28 : -20, 32), fit(portrait ? 168 : 56, 56)),
          width,
          height,
          overflow: "hidden",
          borderRadius: 10,
          background: ink.bg,
        }}
      >
        <div
          style={{
            ...at((width - 160 * magnification) / 2, 0),
            scale: magnification,
            transformOrigin: "top left",
          }}
        >
          <Ticket fare={lowest[0]} reveal={label ? 0 : 1} />
        </div>
        {label ? (
          <div
            style={{
              ...at(0, 144 * magnification),
              width,
              height: height - 144 * magnification,
              ...center,
              ...digits,
              fontSize: 13,
              fontWeight: 500,
              lineHeight: "17px",
              color: ink.bg,
            }}
          >
            Photo 37
          </div>
        ) : null}
      </div>
    </>
  );
}

export function Answer({ verify = false, fixed = false }: { verify?: boolean; fixed?: boolean }) {
  const { h, portrait, compact } = useStage();
  const { t, length } = useShot();
  const tap = verify ? 0 : move(t, length - 0.5, 100);
  const open = fixed ? 1 : move(t, 0, 200);
  const recordedViewer = useTake("D");
  // Only the illustration can separate its header from the fare at the seam.
  const loopReturn = compact && !fixed && !recordedViewer ? move(t, length - 0.2, 200) : 0;
  return (
    <Frame fixed={fixed}>
      <div style={at(portrait ? 32 : 40, portrait ? 116 : h / 2 - 108)}>
        <Interactive.Div
          name="The source link"
          data-copy=""
          style={{ ...title(portrait ? 34 : 44), marginBottom: portrait ? 8 : 16 }}
        >
          {verify && !fixed ? "Check the original" : "3 fares from 200"}
        </Interactive.Div>
        {verify ? (
          portrait ? null : (
            <Result tap={0} />
          )
        ) : (
          <Slot id="C">
            <Result tap={tap} />
          </Slot>
        )}
      </div>
      {verify ? (
        <div
          style={{
            ...at(portrait ? 60 : 344, portrait ? 176 : h / 2 - 144 - 30 * loopReturn),
            transformOrigin: "center",
            scale: compact ? 1 - 0.08 * (recordedViewer ? 1 : open) + 0.02 * loopReturn : 1,
          }}
        >
          <Slot id="D">
            <Viewer end={compact && !fixed} fixed={fixed} />
          </Slot>
        </div>
      ) : (
        <Shortlist tap={tap} />
      )}
    </Frame>
  );
}
// An editorial detail between the verified photo and the manually typed note.
// Enlarge the same piece of artwork. The camera crops only the illustration.
export function Arrival() {
  const { t } = useShot();
  const punch = Math.min(1, Math.max(0, (t - 0.375) / 0.15));
  return (
    <Frame>
      <div style={{ ...at(120, 72), width: 400, height: 220, overflow: "hidden" }}>
        <div style={{ ...at(0, -360), scale: 2.5, transformOrigin: "top left" }}>
          <Ticket fare={lowest[0]} punch={punch} />
        </div>
      </div>
    </Frame>
  );
}
