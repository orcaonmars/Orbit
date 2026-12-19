import { Composition, Still } from "remotion";
import { Film, FollowUp, GallerySet, Loop, Vertical } from "./Composition";
import { GallerySource } from "./Photos";
import { Pair } from "./Steering";
import { DemoFares } from "./Ticket";

export const RemotionRoot = () => (
  <>
    <Composition
      id="Photo37"
      component={Film}
      defaultProps={{ takes: [] }}
      width={1920}
      height={1080}
      fps={60}
      durationInFrames={1440}
    />
    <Composition
      id="Vertical"
      component={Vertical}
      defaultProps={{ takes: [] }}
      width={1080}
      height={1920}
      fps={60}
      durationInFrames={900}
    />
    <Composition
      id="Loop"
      component={Loop}
      defaultProps={{ takes: [] }}
      width={1280}
      height={640}
      fps={20}
      durationInFrames={200}
    />
    <Composition
      id="FollowUp"
      component={FollowUp}
      defaultProps={{ takes: [] }}
      width={1920}
      height={1080}
      fps={60}
      durationInFrames={660}
    />
    <Still id="Set" component={GallerySet} width={1270} height={760} />
    <Still id="Source" component={GallerySource} width={1270} height={760} />
    <Still id="Task" component={Pair} width={1270} height={760} />
    <Still id="Reduced" component={GallerySource} width={1280} height={640} />
    <Composition id="Fares" component={DemoFares} width={800} height={1160} fps={1} durationInFrames={200} />
  </>
);
