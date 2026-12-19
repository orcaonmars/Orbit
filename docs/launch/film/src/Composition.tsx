import { Audio } from "@remotion/media";
import { staticFile, Sequence, Track } from "remotion";
import { Opening } from "./Opening";
import { Answer, Arrival, Draft, Reading } from "./Photos";
import { Destination, PairedPC, Phone } from "./Steering";
import { Recordings, type EditProps } from "./Slot";

export const Film = ({ takes }: EditProps) => (
  <Recordings.Provider value={takes}>
    <Audio name="Photo 37 score" src={staticFile("wide.wav")} />
    <Track name="Photo 37">
      <Sequence name="200 screenshots" durationInFrames={150}>
        <Opening />
      </Sequence>
      <Sequence name="A   Android draft" from={150} durationInFrames={180}>
        <Draft />
      </Sequence>
      <Sequence name="B   Reading 5 batches" from={330} durationInFrames={150}>
        <Reading />
      </Sequence>
      <Sequence name="C   Tap photo 37" from={480} durationInFrames={180}>
        <Answer />
      </Sequence>
      <Sequence name="D   Check the fare" from={660} durationInFrames={120}>
        <Answer verify />
      </Sequence>
      <Sequence name="Arrival detail" from={780} durationInFrames={60}>
        <Arrival />
      </Sequence>
      <Sequence name="E   Send guidance from Android" from={840} durationInFrames={210}>
        <Phone />
      </Sequence>
      <Sequence name="F   Receive on Windows" from={1050} durationInFrames={210}>
        <PairedPC />
      </Sequence>
      <Sequence name="Open source" from={1260} durationInFrames={180}>
        <Destination />
      </Sequence>
    </Track>
  </Recordings.Provider>
);

export const Vertical = ({ takes }: EditProps) => (
  <Recordings.Provider value={takes}>
    <Audio name="Portrait score" src={staticFile("vertical.wav")} />
    <Track name="Portrait">
      <Sequence name="200 screenshots" durationInFrames={150}>
        <Opening />
      </Sequence>
      <Sequence name="A   Android draft" from={150} durationInFrames={150}>
        <Draft />
      </Sequence>
      <Sequence name="B   Reading 5 batches" from={300} durationInFrames={150}>
        <Reading />
      </Sequence>
      <Sequence name="C   Tap photo 37" from={450} durationInFrames={150}>
        <Answer />
      </Sequence>
      <Sequence name="D   Check the fare" from={600} durationInFrames={150}>
        <Answer verify />
      </Sequence>
      <Sequence name="Open source" from={750} durationInFrames={150}>
        <Destination />
      </Sequence>
    </Track>
  </Recordings.Provider>
);

export const Loop = ({ takes }: EditProps) => (
  <Recordings.Provider value={takes}>
    <Track name="README">
      <Sequence name="200 screenshots" durationInFrames={30}>
        <Opening />
      </Sequence>
      <Sequence name="A   Android draft" from={30} durationInFrames={40}>
        <Draft />
      </Sequence>
      <Sequence name="B   Reading 5 batches" from={70} durationInFrames={40}>
        <Reading />
      </Sequence>
      <Sequence name="C   Tap photo 37" from={110} durationInFrames={40}>
        <Answer />
      </Sequence>
      <Sequence name="D   Check the fare" from={150} durationInFrames={50}>
        <Answer verify />
      </Sequence>
    </Track>
  </Recordings.Provider>
);

export const GallerySet = () => <Opening fixed />;
export const GallerySource = () => <Answer verify fixed />;
