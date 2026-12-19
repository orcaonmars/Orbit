import { Interactive, useCurrentFrame } from "remotion";
import { at, Brand, ink, move, Stage, title, useStage } from "./design";
import { lowest } from "./fares";
import { Print, Ticket } from "./Ticket";

export const Frame = ({ children, fixed = false }: { children: React.ReactNode; fixed?: boolean }) => {
  const { compact, portrait, h, gallery } = useStage();
  return (
    <Stage>
      <div style={at(portrait ? 32 : 40, portrait ? 68 : compact ? 24 : 32)}>
        <Brand />
      </div>
      {children}
      <div
        data-copy=""
        style={{
          ...at(portrait ? 32 : 40, portrait ? 504 : h - (compact ? 40 : 48)),
          fontSize: 12,
          lineHeight: "16px",
          letterSpacing: 0.1,
          fontWeight: 500,
          color: ink.faint,
        }}
      >
        {gallery || fixed ? "Illustrated demo" : "Illustrated demo. Waits shortened."}
      </div>
    </Stage>
  );
};

// The hero and Android tray share the same fan. At the cut, the three
// prints fold into the draft without shrinking the text on the ticket.
export function Covers({ fixed = false, fold }: { fixed?: boolean; fold?: number }) {
  const { fps, portrait, compact, h } = useStage();
  const t = useCurrentFrame() / fps;
  const draft = fold !== undefined;
  // Only the editorial cover moves. The photo in the viewer is the saved still.
  const travel = Math.min(1, t / 1.75);
  const nose = fixed || compact ? 261 : 261 - 168 * (1 - travel) * (1 - travel);
  const s = portrait ? 0.9 : compact ? 0.94 : 1;
  const blend = (from: number, to: number) => from + (to - from) * (fold ?? 0);
  const cx = (portrait ? 172 : 456) - (draft ? (portrait ? 28 : 316) : 0);
  const cy = (portrait ? 364 : h / 2) - (draft ? (portrait ? 232 : h / 2 - 112) : 0);
  return (
    <>
      {[-1, 1, 0].map((side, i) => {
        const spread = fixed || draft ? 1 : 0.6 + 0.4 * move(t, side < 0 ? 0.125 : 0.25, 200);
        const paper = side === 0 && !draft;
        const width = blend(160 * s, 48);
        const height = blend((side !== 0 ? 184 : paper ? 232 : 144) * s, 48);
        const x = blend(cx + side * 48 * spread, 46 + side * 16);
        const y = blend(cy - (side || paper ? 4 : 48) * s, side ? 32 : 28);
        return (
          <div
            key={side}
            style={{
              ...at(x - width / 2, y - height / 2),
              width,
              height,
              overflow: "hidden",
              rotate: side * 12 * spread + "deg",
              borderRadius: blend(10 * s, 14),
              background: ink.bg,
              outline: "2px solid " + (draft ? ink.raised : ink.bg),
            }}
          >
            {paper ? (
              <div style={{ ...at(0, 0), scale: s, transformOrigin: "top left" }}>
                <Ticket fare={lowest[0]} nose={nose} />
              </div>
            ) : (
              <Print city={lowest[(i + 1) % 3].city} edge={side < 0 ? "Min" : side > 0 ? "Max" : "Mid"} />
            )}
          </div>
        );
      })}
    </>
  );
}

export function Opening({ fixed = false }: { fixed?: boolean }) {
  const { portrait, compact, h } = useStage();
  return (
    <Frame>
      <Interactive.Div
        data-copy=""
        name="The question"
        style={{
          ...at(portrait ? 32 : 40, portrait ? 120 : h / 2 - (compact ? 56 : 60)),
        }}
      >
        <div style={title(portrait ? 34 : 44)}>
          200 screenshots.
          <br />
          One message.
        </div>
        <div style={{ fontWeight: 400, marginTop: portrait ? 8 : 16, color: ink.muted }}>
          Which 3 train fares cost the least?
        </div>
      </Interactive.Div>
      <Covers fixed={fixed} />
    </Frame>
  );
}
