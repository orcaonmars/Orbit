import { Resvg } from "@resvg/resvg-js";
import { writeFileSync } from "node:fs";

const root = "../../../../",
  brand = root + "docs/brand/",
  res = root + "app/src/main/res/drawable/";
const write = (path, txt) => writeFileSync(path, txt);
const png = (svg, path, width) =>
  write(
    path,
    new Resvg(svg, {
      fitTo: { mode: "width", value: width },
    })
      .render()
      .asPng(),
  );
const loop =
  "M54 25.5 C38.26 25.5 25.5 38.26 25.5 54 C25.5 60.04 27.38 65.62 30.57 70.22 L26.91 81.05 Q26.04 83.85 28.87 82.91 L41.82 79.77 C45.52 81.52 49.65 82.5 54 82.5 C69.74 82.5 82.5 69.74 82.5 54 A5 5 0 1 0 72.5 54 C72.5 64.22 64.22 72.5 54 72.5 C49.84 72.5 46.18 71.14 43.46 69.18 L38.98 70.57 L40.53 65.93 C37.31 62.67 35.5 58.56 35.5 54 C35.5 43.78 43.78 35.5 54 35.5 A5 5 0 1 0 54 25.5 Z";
const dot = "M62.1 36.5 A9.4 9.4 0 1 0 80.9 36.5 A9.4 9.4 0 1 0 62.1 36.5 Z";
const grad = (name, c1, c2) =>
  `<linearGradient id="${name}" x2="0.35" y2="1"><stop stop-color="${c1}"/><stop offset="1" stop-color="${c2}"/></linearGradient>`;
const mark = `<defs>${grad("ivory", "#FFFFFA", "#FFE4BD")}${grad("sun", "#FFDD73", "#FF921D")}${grad("ink", "#312B26", "#100E0D")}</defs><path fill="url(#ivory)" d="${loop}"/><path fill="url(#sun)" d="${dot}"/>`;
const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="13 13 82 82"><title>Orbit</title><path fill="url(#ink)" d="M13 13h82v82H13z"/>${mark}</svg>`;
write(brand + "icon.svg", svg);
png(svg, brand + "icon-512.png", 512);
write(
  "public/mark.svg",
  `<svg xmlns="http://www.w3.org/2000/svg" viewBox="24 24 60 60">${mark}</svg>`,
);
const fill = (
  path,
  c1,
  c2,
  x1,
  y1,
  x2,
  y2,
) => `    <path android:pathData="${path}">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="${x1}" android:startY="${y1}"
                android:endX="${x2}" android:endY="${y2}" android:startColor="${c1}" android:endColor="${c2}" />
        </aapt:attr>
    </path>`;
const layer = (name, paths) =>
  write(
    res + "ic_launcher_" + name + ".xml",
    `<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
${name === "background" ? paths : `    <group android:pivotX="54" android:pivotY="54" android:scaleX="0.82" android:scaleY="0.82">\n${paths.replace(/^/gm, "    ")}\n    </group>`}
</vector>
`,
  );
layer(
  "background",
  fill("M0 0h108v108H0z", "#312B26", "#100E0D", 13, 13, 41.7, 95),
);
layer(
  "foreground",
  fill(loop, "#FFFFFA", "#FFE4BD", 25, 25, 45, 83) +
    "\n" +
    fill(dot, "#FFDD73", "#FF921D", 62, 27, 68.6, 46),
);
layer(
  "monochrome",
  `    <path android:fillColor="#FFFFFF" android:pathData="${loop} ${dot}" />`,
);
