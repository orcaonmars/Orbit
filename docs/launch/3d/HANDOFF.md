# Orbit / Totality

Both stills are 1600 x 2400 sRGB PNGs with straight alpha. Interpret as unmatted. The full handset stays inside the frame.

- totality.png shows the front at 30 degrees with a gold rail and silver return. The silhouette spans rows 110 through 2270.
- limb.png shows the low rake at 75 degrees. Rows 91 through 2295 contain the handset. Cut from the crescent to the bright upper corner.
- turn.mp4 runs from limb to totality over black. H.264, 640 x 960, 120 frames at 60 fps, silent. All frames checked for clipping. Use the stills for tight crops.

## Source

Keep orbit.py and mark.svg together. Run the script as the main file in a fresh 5.0 scene to rebuild the handset and render both stills. This overwrites the two PNGs. Pass turn after the argument separator to render arc000.png through arc119.png instead. Composite straight alpha over black at 60 fps. The camera follows an eased arc with a 112 mm lens. Standard view transform, 16 samples for stills and 5 for motion. For a full-size motion master change the turn resolution percentage from 40 to 100 and increase samples to 16.

## Editorial handoff

The local codex/launch-ad brief and mark supplied the direction and artwork. Fetch and staging were blocked by worktree metadata permissions. No commits or pushes. Editor to collect the three shots, both source files and this note from codex/launch-3d. No further shot work pending.
