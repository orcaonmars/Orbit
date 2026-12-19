import {
  at,
  between,
  Brand,
  Caption,
  center,
  digits,
  Icon,
  ink,
  lens,
  move,
  Note,
  row,
  Stage,
  useStage,
} from "./design";
import { lowest, question } from "./fares";
import { Covers, useDraftPosition } from "./Opening";
import { Slot, useShot, useTake } from "./Slot";
import { Print, Ticket } from "./Ticket";

const label = { fontSize: 12, fontWeight: 500, lineHeight: "16px", letterSpacing: 0.1, color: ink.muted };

function Composer({ detail = false }: { detail?: boolean }) {
  const { t, press } = useShot();
  const enter = move(t, 0, 150);
  const typed = Math.min(question.length, question.indexOf("train") + Math.floor(Math.max(0, t - 0.2) * 18));
  return (
    <>
      {detail ? null : <Covers />}
      <div style={{ opacity: enter }}>
        {detail ? null : (
          <>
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
                <div style={{ ...center, ...label, height: 48, paddingInline: 8, color: ink.sun }}>
                  Clear all
                </div>
              </div>
            </div>
            <div style={{ ...label, ...at(4, 72) }}>
              200 photos in 5 rounds. Each round fits 10 grids
              <br />
              of up to 4 photos. That's 5 extra requests.
            </div>
          </>
        )}
        <div
          style={{
            ...at(0, detail ? 0 : 120),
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
  const { cx, ty, zoom } = useDraftPosition();
  const { h, portrait, compact } = useStage();
  const { t } = useShot();
  const recorded = useTake("A");
  const detail = !recorded && !portrait && !compact && t >= 2.1;
  return (
    <Stage>
      {portrait ? (
        <Caption x={cx} y={122} size={34} scale={1.2}>
          One message.
        </Caption>
      ) : null}
      {detail ? (
        <div style={lens(cx, ty, 288, 104, 1.94)}>
          <Composer detail />
        </div>
      ) : (
        <div style={lens(cx, ty, 288, 224, zoom)}>
          <Slot id="A">
            <Composer />
          </Slot>
        </div>
      )}
      <Note x={cx} y={portrait ? 462 : h - 22} scale={portrait ? 1 : 1.12}>
        Illustrated demo on Android
      </Note>
    </Stage>
  );
}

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

// Five apertures, one continuous track. Derive the train's nose once in
// screen space and undo the crop of each print before drawing its engine.
function Windows({ fraction }: { fraction: number }) {
  const { w, portrait, compact } = useStage();
  const height = portrait ? 198 : compact ? 128 : 174;
  const width = portrait ? 62 : compact ? 104 : 112;
  const gap = portrait ? 6 : 8;
  const left = (w - 5 * width - 4 * gap) / 2;
  const scale = Math.max(height / 288, width / 320);
  const nose = 5 * fraction * (width + gap);
  const plates = [
    ["Nice", 0, "Min"],
    ["Lyon", 2, "Mid"],
    ["Paris", 3, "Mid"],
    ["Nice", 2, "Mid"],
    ["Paris", 0, "Max"],
  ] as const;
  return (
    <>
      {plates.map(([city, version, edge], index) => {
        const offset = index * (width + gap);
        const x =
          (nose - offset) / scale +
          (edge === "Mid" ? (320 - width / scale) / 2 : edge === "Max" ? 320 - width / scale : 0);
        return (
          <div
            key={index}
            style={{
              ...at(left + offset, portrait ? 106 : compact ? 24 : 20),
              width,
              height,
              overflow: "hidden",
              borderRadius: 14,
            }}
          >
            <Print city={city} nose={x} edge={edge} version={version} />
          </div>
        );
      })}
    </>
  );
}

export function Reading() {
  const { w, portrait, compact, h } = useStage();
  const { t, length } = useShot();
  const batch = Math.min(4, Math.floor((5 * t) / length));
  const phase = move(t, (batch * length) / 5, 150);
  const progress = batch === 0 ? 0 : (batch - 1 + phase) / 5;
  const x = portrait ? 168 : w / 2;
  const y = portrait ? 368 : compact ? 204 : 237;
  const size = portrait ? 34 : compact ? 32 : 34;
  const zoom = portrait ? 1.06 : compact ? 1.28 : 1.36;
  return (
    <Stage>
      <Windows fraction={t / length} />
      <Caption x={x} y={y} size={size}>
        5 batches of 40
      </Caption>
      <div style={lens(x + 10, y + (portrait ? 64 : 56), 248, 56, zoom)}>
        <Slot id="B">
          <Readout batch={batch} progress={progress} />
        </Slot>
      </div>
      <Note x={x} y={portrait ? 502 : h - 22} scale={portrait ? 1 : 1.12}>
        Waits shortened.
      </Note>
    </Stage>
  );
}

function Result({ tap, detail = false }: { tap: number; detail?: boolean }) {
  return (
    <div style={{ ...digits, width: 256 }}>
      {detail ? null : (
        <>
          <div style={{ ...row, justifyContent: "flex-end" }}>
            <div style={{ padding: "8px 12px", borderRadius: "16px 16px 6px 16px", background: ink.bubble }}>
              {question}
            </div>
          </div>
          <div style={{ ...label, marginTop: 8 }}>Simulated reply</div>
        </>
      )}
      {lowest.slice(0, detail ? 1 : 3).map(({ city, no, price }, i) => (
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
                  opacity: 0.22 * tap,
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

function Viewer() {
  return (
    <>
      <div style={{ ...row, height: 48, fontSize: 18, fontWeight: 600, lineHeight: "24px" }}>
        <div style={{ ...center, width: 48 }}>
          <Icon name="close" />
        </div>
        Photo 37 of 200
      </div>
      <div style={at(32, 56)}>
        <Ticket fare={lowest[0]} />
      </div>
    </>
  );
}

export function Answer() {
  const { t, length } = useShot();
  const { w, h, portrait, compact } = useStage();
  const tap = move(t, length - 0.38, 100);
  const recorded = useTake("C");
  const detail = !recorded && !portrait && !compact && t >= 2.8;
  const zoom = portrait ? 1.1 : compact ? 1.52 : 1.68;
  return (
    <Stage>
      {portrait
        ? lowest.map(({ city }, i) => (
            <div
              key={city}
              style={{
                ...at(24 + i * 98, 104),
                width: 92,
                height: 111,
                borderRadius: 14,
                overflow: "hidden",
                opacity: i === 0 ? 1 : 1 - 0.6 * tap,
              }}
            >
              <Print city={city} edge={i === 0 ? "Mid" : i === 1 ? "Min" : "Max"} />
            </div>
          ))
        : null}
      {detail ? (
        <div style={lens(w / 2, h / 2, 226, 30, 2.45)}>
          <Result tap={tap} detail />
        </div>
      ) : (
        <div style={lens(portrait ? 168 : w / 2, portrait ? 342 : h / 2 - 12, 256, 160, zoom)}>
          <Slot id="C">
            <Result tap={tap} />
          </Slot>
        </div>
      )}
      <Note x={portrait ? 168 : w / 2} y={portrait ? 484 : h - 24} scale={portrait ? 1 : 1.12}>
        Tap a photo number to check the fare.
      </Note>
    </Stage>
  );
}

export function Source() {
  const { h, w, portrait, compact } = useStage();
  return (
    <Stage>
      <div
        style={lens(
          portrait ? 168 : w / 2,
          portrait ? 280 : h / 2,
          224,
          288,
          portrait ? 1.39 : compact ? 1 : 1.14,
        )}
      >
        <Slot id="D">
          <Viewer />
        </Slot>
      </div>
    </Stage>
  );
}

// A static comparison for people who prefer reduced motion. Keep the
// answer and the opened source readable side by side without a transition.
export function GallerySource() {
  const { compact, h } = useStage();
  const x = compact ? 184 : 182;
  return (
    <Stage>
      <div style={at(40, compact ? 24 : 32)}>
        <Brand />
      </div>
      <Caption x={x} y={compact ? 81 : 104} size={34}>
        Check the original
      </Caption>
      <div style={lens(x, compact ? 191 : 222, 256, 160, 1.04)}>
        <Result tap={1} />
      </div>
      <div style={lens(470, h / 2, 224, 288, compact ? 1 : 1.14)}>
        <Viewer />
      </div>
      <Note x={x} y={h - 26}>
        Illustrated demo
      </Note>
    </Stage>
  );
}
