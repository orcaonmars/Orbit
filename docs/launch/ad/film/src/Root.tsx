import { Composition, Still } from "remotion";
import { Film, Banner } from "./Composition";

export const RemotionRoot = () => (
  <>
    <Composition
      id="Portrait"
      component={Film}
      width={1080}
      height={1920}
      fps={60}
      durationInFrames={2100}
    />
    <Composition
      id="Wide"
      component={Film}
      width={1920}
      height={1080}
      fps={60}
      durationInFrames={2100}
    />
    <Still id="Banner" component={Banner} width={1920} height={900} />
    <Still id="Social" component={Banner} width={1920} height={960} />
  </>
);
