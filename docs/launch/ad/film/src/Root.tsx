import { Composition, Still } from "remotion";
import { Film, Poster } from "./Composition";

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
    <Still id="Poster" component={Poster} width={1920} height={900} />
  </>
);
