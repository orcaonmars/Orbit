import { Composition } from "remotion";
import { Film } from "./Composition";

export const RemotionRoot = () => (
  <>
    <Composition
      id="Portrait"
      component={Film}
      width={1080}
      height={1920}
      fps={60}
      durationInFrames={1860}
    />
    <Composition
      id="Wide"
      component={Film}
      width={1920}
      height={1080}
      fps={60}
      durationInFrames={1860}
    />
  </>
);
