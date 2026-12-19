import { createContext, useContext, type ReactNode } from "react";
import { staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import { Video } from "@remotion/media";
import { move } from "./design";
import takes from "./takes.json";

type Id = keyof typeof takes;
export type EditProps = { takes: Id[] };
export const Recordings = createContext<Id[]>([]);

export function useTake(id: Id) {
  return useContext(Recordings).includes(id);
}

export function useShot() {
  const { fps, durationInFrames } = useVideoConfig();
  const t = useCurrentFrame() / fps;
  const length = durationInFrames / fps;
  // Each cut uses the same action, timed to its own out point.
  const press = move(t, length - 0.25, 100) - move(t, length - 0.1, 100);
  return { t, length, press };
}

// RECORDING SLOTS A–F. Opt in by letter. An unselected take always uses
// its illustration, even if there is a private file on disk.
export function Slot({ id, children }: { id: Id; children: ReactNode }) {
  const selected = useTake(id);
  const { length } = useShot();
  const { file, width, height, seconds } = takes[id];
  return (
    <div
      data-slot={id}
      data-recording={selected ? id : undefined}
      style={{ position: "relative", width, height }}
    >
      {selected ? (
        <Video
          name={id + " recording"}
          src={staticFile("recordings/" + file + ".mp4")}
          muted
          objectFit="contain"
          playbackRate={seconds / length}
          style={{ width, height }}
        />
      ) : (
        children
      )}
    </div>
  );
}
