import { Audio } from "@remotion/media";
import { staticFile, Sequence, Track } from "remotion";
import { Opening } from "./Opening";
import { Answer, Draft, Reading, Source } from "./Photos";
import { Arrival, Destination, Guidance } from "./Steering";
import { Recordings, type EditProps } from "./Slot";
import { Panorama } from "./Panorama";

// Frame numbers are cut points. The GIF ends on the opened fare.
const cuts = {
  wide: [162, 342, 492, 708, 906, 1272, 1440],
  vertical: [111, 249, 369, 528, 651, 771, 900],
  loop: [32, 72, 112, 156, 200, 200, 200],
};
function Edit({ takes, version }: EditProps & { version: keyof typeof cuts }) {
  const [a, b, c, d, print, end, out] = cuts[version];
  return (
    <Recordings.Provider value={takes}>
      {version === "loop" ? null : <Audio name="Variation 5" src={staticFile(version + ".wav")} />}
      <Track name="Photo 37">
        <Sequence name="200 screenshots" durationInFrames={a}>
          <Opening />
        </Sequence>
        <Sequence name="A   Android draft" from={a} durationInFrames={b - a}>
          <Draft />
        </Sequence>
        <Sequence name="B   Reading 5 batches" from={b} durationInFrames={c - b}>
          <Reading />
        </Sequence>
        <Sequence name="C   Tap photo 37" from={c} durationInFrames={d - c}>
          <Answer />
        </Sequence>
        <Sequence name="D   Check the fare" from={d} durationInFrames={print - d}>
          <Source />
        </Sequence>
        {version === "loop" ? null : (
          <>
            <Sequence name="A window to Lyon" from={print} durationInFrames={end - print}>
              <Panorama />
            </Sequence>
            <Sequence name="Open source" from={end} durationInFrames={out - end}>
              <Destination />
            </Sequence>
          </>
        )}
      </Track>
    </Recordings.Provider>
  );
}
export const Film = (props: EditProps) => <Edit {...props} version="wide" />;
export const Vertical = (props: EditProps) => <Edit {...props} version="vertical" />;
export const Loop = (props: EditProps) => <Edit {...props} version="loop" />;

export const FollowUp = ({ takes }: EditProps) => (
  <Recordings.Provider value={takes}>
    <Audio name="14:00" src={staticFile("task.wav")} />
    <Track name="14:00">
      <Sequence name="Arrival" durationInFrames={90}>
        <Arrival />
      </Sequence>
      <Sequence name="E   Guidance on Android" from={90} durationInFrames={210}>
        <Guidance />
      </Sequence>
      <Sequence name="F   Waiting on Windows" from={300} durationInFrames={210}>
        <Guidance windows />
      </Sequence>
      <Sequence name="Open source" from={510} durationInFrames={150}>
        <Destination />
      </Sequence>
    </Track>
  </Recordings.Provider>
);

export const GallerySet = () => <Opening fixed />;
