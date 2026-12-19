import { Interactive } from "remotion";
import { at, Brand, center, digits, Icon, ink, move, row, Stage, title, useStage } from "./design";
import { guidance, task } from "./fares";
import { Frame } from "./Opening";
import { Slot, useShot } from "./Slot";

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

export function Phone() {
  return (
    <Frame>
      <Interactive.Div data-copy="" name="Send guidance" style={at(344, 96)}>
        <div style={title(44)}>
          Guide a task
          <br />
          on a paired PC
        </div>
        <div style={{ color: ink.muted, marginTop: 16 }}>
          Send your arrival time
          <br />
          from Android.
        </div>
      </Interactive.Div>
      <div style={{ ...at(40, 68), scale: 0.94, transformOrigin: "top left" }}>
        <Slot id="E">
          <Android />
        </Slot>
      </div>
    </Frame>
  );
}

export function PairedPC() {
  return (
    <Frame>
      <Interactive.Div data-copy="" name="The next turn" style={at(40, 112)}>
        <div style={title(44)}>On Windows</div>
        <div style={{ color: ink.muted, marginTop: 16 }}>
          Fleet reads your note
          <br />
          on the next turn.
        </div>
      </Interactive.Div>
      <div style={at(316, 76)}>
        <Slot id="F">
          <Windows />
        </Slot>
      </div>
    </Frame>
  );
}

export function Pair() {
  return (
    <Frame>
      <div data-copy="" style={{ ...at(40, 76), ...title(28) }}>
        From Android
      </div>
      <div data-copy="" style={{ ...at(332, 76), ...title(28) }}>
        To your paired PC
      </div>
      <div style={{ ...at(40, 120), scale: 0.8, transformOrigin: "top left" }}>
        <Android fixed />
      </div>
      <div style={{ ...at(332, 120), scale: 0.92, transformOrigin: "top left" }}>
        <Windows fixed />
      </div>
    </Frame>
  );
}

export function Destination() {
  const { portrait, w, h } = useStage();
  return (
    <Stage>
      <div
        style={{
          ...at(0, 0),
          ...center,
          width: portrait ? w - 16 : w,
          height: portrait ? h - 48 : h,
          flexDirection: "column",
        }}
      >
        <div style={{ scale: portrait ? 1.5 : 2, marginBottom: portrait ? 32 : 40 }}>
          <Brand large />
        </div>
        <div data-copy="" style={{ ...title(portrait ? 28 : 32), textAlign: "center" }}>
          {portrait ? "Open source for Android" : "Open source for Android and Windows"}
        </div>
        <Interactive.Div
          data-copy=""
          name="Source address"
          style={{
            fontSize: portrait ? 16 : 18,
            fontWeight: 500,
            lineHeight: portrait ? "22px" : "24px",
            marginTop: 16,
            color: ink.sun,
          }}
        >
          github.com/orcaonmars/Orbit
        </Interactive.Div>
      </div>
    </Stage>
  );
}
