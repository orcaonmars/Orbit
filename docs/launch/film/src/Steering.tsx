import {
  at,
  Brand,
  Caption,
  center,
  digits,
  Icon,
  ink,
  lens,
  mix,
  move,
  Note,
  row,
  Stage,
  travel,
  unit,
  useMark,
  useStage,
} from "./design";
import { guidance, lowest, task } from "./fares";
import { Slot, useShot } from "./Slot";
import { Station } from "./Posters";
import { Ticket } from "./Ticket";

const taskTitle = { fontSize: 18, lineHeight: "24px", fontWeight: 600 };
const detail = { fontSize: 13, lineHeight: "17px", fontWeight: 500 };
const control = {
  ...center,
  fontWeight: 500,
  fontSize: 15,
  lineHeight: "21px",
  height: 40,
  paddingInline: 16,
  borderRadius: 10,
};

function Android({ fixed = false }: { fixed?: boolean }) {
  const { t, press } = useShot();
  const start = guidance.lastIndexOf(" ") + 1;
  const line = guidance.indexOf(" at 14:00") + 1;
  const typed = fixed
    ? guidance.length
    : Math.min(guidance.length, start + Math.max(0, Math.floor((t - 0.32) * 6)));
  return (
    <div style={{ height: 240, width: 288, background: ink.surface, borderRadius: 16, padding: 16 }}>
      <div style={taskTitle}>{task}</div>
      <div style={{ ...detail, ...digits, color: ink.muted, ...row, gap: 12, marginTop: 4 }}>
        Running
        <span style={{ width: 48, height: 4, borderRadius: 4, background: ink.line }}>
          <div style={{ width: 12, height: 4, borderRadius: 4, background: ink.sun }} />
        </span>
        2 of 8 turns
      </div>
      <div style={{ fontWeight: 500, fontSize: 15, lineHeight: "21px", marginTop: 12 }}>Guidance</div>
      <div
        style={{
          ...row,
          ...digits,
          marginTop: 4,
          width: 256,
          height: 72,
          border: "2px solid " + ink.sun,
          borderRadius: 10,
          paddingInline: 12,
        }}
      >
        <div style={{ width: 204, whiteSpace: "normal" }}>
          {guidance.slice(0, line)}
          <br />
          {guidance.slice(line, typed)}
          {!fixed && typed < guidance.length ? (
            <span style={{ borderRight: "2px solid " + ink.sun }} />
          ) : null}
        </div>
        <span style={{ ...center, color: ink.muted }}>
          <Icon name="mic" />
        </span>
      </div>
      <div style={{ ...row, justifyContent: "flex-end", gap: 8, marginTop: 12 }}>
        <span style={{ ...control, color: ink.sun }}>Cancel</span>
        <span
          style={{ ...control, background: ink.sun, color: ink.onSun, scale: fixed ? 1 : 1 - 0.08 * press }}
        >
          Send
        </span>
      </div>
    </div>
  );
}

function Windows({ fixed = false }: { fixed?: boolean }) {
  const { t } = useShot();
  const arrived = fixed ? 1 : move(t, 0.25, 150);
  const reveal = fixed ? 1 : move(t, 0.4, 150);
  return (
    <div
      style={{
        width: 288,
        height: 144 + 64 * arrived,
        background: ink.surface,
        borderRadius: 16,
        padding: "16px 20px",
        fontSize: 13,
        lineHeight: "20px",
      }}
    >
      <div style={{ ...row, gap: 12 }}>
        <div style={{ ...center, position: "relative", width: 48, height: 48, color: ink.sun }}>
          <svg width={48} height={48} style={at(0, 0)} viewBox="0 0 48 48" fill="none" strokeWidth={2.5}>
            <circle cx={24} cy={24} r={20} stroke={ink.line} />
            <circle
              cx={24}
              cy={24}
              r={20}
              stroke={ink.sun}
              pathLength={100}
              strokeDasharray="25 100"
              transform="rotate(-90 24 24)"
            />
            <circle cx={44} cy={24} r={3} fill={ink.sun} />
          </svg>
          <Icon name="bolt" size={18} />
        </div>
        <div>
          <div style={taskTitle}>{task}</div>
          <div style={{ ...row, ...digits, gap: 12, color: ink.faint, fontSize: 12 }}>
            <span style={{ fontWeight: 600, color: ink.text }}>Running</span>2 of 8 turns
          </div>
        </div>
      </div>
      <div
        style={{
          ...row,
          gap: 8,
          borderTop: "1px solid " + ink.line,
          marginTop: 12,
          paddingTop: 8,
          color: ink.muted,
        }}
      >
        <Icon name="next" size={12} />
        Add guidance
      </div>
      <div
        style={{
          ...digits,
          opacity: reveal,
          height: 56,
          marginTop: 8,
          padding: "8px 12px",
          borderLeft: "2px solid " + ink.sun,
          translate: "0 " + (1 - reveal) * 4 + "px",
        }}
      >
        {reveal > 0 ? (
          <>
            <div style={{ fontSize: 12, fontWeight: 600, color: ink.muted, lineHeight: "16px" }}>
              Waiting for the next step
            </div>
            <ul style={{ margin: "4px 0 0", paddingLeft: 20 }}>
              <li>{guidance}</li>
            </ul>
          </>
        ) : null}
      </div>
      <div style={{ marginTop: 8 * arrived, translate: "0 " + (arrived - 1) * 64 + "px", color: ink.sun }}>
        Show turns (2)
      </div>
    </div>
  );
}

export function Arrival() {
  const { t, length } = useShot();
  const push = travel(t / length);
  const zoom = mix(3.42, 3.84, push);
  return (
    <Stage>
      <div style={{ ...lens(320, 180 + zoom * (116 - 188), 160, 232, zoom), clipPath: "inset(144px 0 0 0)" }}>
        <Ticket fare={lowest[0]} punch={unit((t - 0.6) / 0.15)} />
      </div>
    </Stage>
  );
}

// Keep the task title and turn count on the same side of the cut. The
// clock keeps running through the cut, outside either replaceable take.
export function Guidance({ windows = false }: { windows?: boolean }) {
  const { t, length } = useShot();
  const elapsed = t + (windows ? length : 0);
  return (
    <Stage>
      <Station seconds={elapsed} />
      <Caption x={436} y={48} size={34}>
        {windows ? "On your paired PC" : "Send the time from Android"}
      </Caption>
      {windows ? (
        <div style={lens(436, 195, 288, 208, 1.1)}>
          <Slot id="F">
            <Windows />
          </Slot>
        </div>
      ) : (
        <div style={lens(436, 195, 288, 240, 1)}>
          <Slot id="E">
            <Android />
          </Slot>
        </div>
      )}
      <Note x={436} y={336} scale={1.12}>
        {windows
          ? "Fleet uses the note on the next turn."
          : "Illustrated demo. A task is running on Windows."}
      </Note>
    </Stage>
  );
}

export function Pair() {
  return (
    <Stage>
      <div style={at(32, 24)}>
        <Brand />
      </div>
      <Caption x={317.5} y={86} size={34}>
        Guide a task on your paired PC
      </Caption>
      <div style={lens(168, 233, 288, 240, 0.92)}>
        <Android fixed />
      </div>
      <div style={lens(467, 233, 288, 208, 0.96)}>
        <Windows fixed />
      </div>
      <Note x={168} y={360}>
        Android
      </Note>
      <Note x={467} y={360}>
        Windows
      </Note>
      <div style={{ ...at(504, 27), fontSize: 13, fontWeight: 500, color: ink.muted }}>Illustrated demo</div>
    </Stage>
  );
}

export function Destination() {
  const { portrait } = useStage();
  const { cx, cy, y, k } = useMark();
  return (
    <Stage>
      <div data-destination="" style={{ ...lens(cx, y, 104, 32, k) }}>
        <Brand large />
      </div>
      <div
        style={{
          ...at(cx, cy + 32),
          transform: "translate(-50%,-50%)",
          textAlign: "center",
          fontWeight: 400,
          fontSize: 16,
          lineHeight: "26px",
        }}
      >
        {portrait ? "Open source for Android" : "Open source for Android and Windows"}
      </div>
      <Note x={cx} y={cy + 62} color={ink.sun} scale={portrait ? 1.12 : 1.25}>
        github.com/orcaonmars/Orbit
      </Note>
    </Stage>
  );
}
