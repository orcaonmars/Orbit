import { useLayoutEffect, useRef } from "react";
import { cancelRender, continueRender, delayRender, getRemotionEnvironment, useCurrentFrame } from "remotion";

// Check the rendered lines, including font metrics, transforms and the phone
// safe area. This runs again on every frame. Recorded pixels need visual review.
export function useLayoutCheck(fonts: Promise<unknown>, ink: Record<string, string>) {
  const ref = useRef<HTMLDivElement>(null);
  const frame = useCurrentFrame();
  useLayoutEffect(() => {
    const stage = ref.current;
    if (!stage || !getRemotionEnvironment().isRendering) return;
    const handle = delayRender("Check the type and layout");
    fonts
      .then(() => {
        if (stage.isConnected) check(stage, frame, Object.values(ink));
        continueRender(handle);
      })
      .catch(cancelRender);
  }, [fonts, frame, ink]);
  return ref;
}

function check(stage: HTMLDivElement, frame: number, palette: string[]) {
  const bounds = stage.getBoundingClientRect();
  const scale = bounds.width / stage.offsetWidth;
  const portrait = bounds.height > bounds.width;
  const rgb = palette.map(
    (c) =>
      "rgb(" +
      c
        .slice(1)
        .match(/../g)!
        .map((n) => parseInt(n, 16))
        .join(", ") +
      ")",
  );
  const lines: { rect: DOMRect; text: string }[] = [];
  const fail = (why: string) => {
    throw new Error("Layout at local frame " + frame + ": " + why);
  };
  const colors = new Set([...rgb, "rgba(0, 0, 0, 0)"]);
  for (const el of stage.querySelectorAll("div,span,ul,li")) {
    const css = getComputedStyle(el);
    if (!colors.has(css.backgroundColor) || css.backgroundImage !== "none" || css.boxShadow !== "none")
      fail("Unexpected fill or shadow");
    if (parseFloat(css.borderLeftWidth) && !colors.has(css.borderLeftColor)) fail("Rule outside the palette");
  }
  for (const shape of stage.querySelectorAll("svg [fill],svg [stroke]")) {
    for (const attr of ["fill", "stroke"]) {
      const value = shape.getAttribute(attr);
      if (value && !["none", "currentColor", ...palette].includes(value) && !value.startsWith("url(#"))
        fail("Print colour " + value);
    }
  }
  const ctx = document.createElement("canvas").getContext("2d")!;
  const walker = document.createTreeWalker(stage, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const text = node.textContent?.trim();
    const el = node.parentElement;
    if (!text || !el || el.closest("svg,video")) continue;
    const css = getComputedStyle(el);
    const size = parseFloat(css.fontSize);
    const family = css.fontFamily.replaceAll('"', "");
    const heading = family === "Instrument Serif";
    const sizes = heading ? [20, 24, 28, 32, 34, 44] : [11, 12, 13, 14, 15, 16, 18, 24];
    if (
      (!heading && family !== "Geist") ||
      !sizes.includes(size) ||
      !["400", "500", "600"].includes(css.fontWeight) ||
      (heading && css.fontWeight !== "400") ||
      !rgb.includes(css.color)
    )
      fail("Type or colour in " + text);
    if (/[!·→←]|\b(seamless|powerful|magic|oops|unlock)\b/i.test(text)) fail("Copy in " + text);
    const range = document.createRange();
    range.selectNodeContents(node);
    // Range boxes include the font's unused ascender and descender space.
    // Use glyph bounds to check the visible ink on the two-line serif titles.
    ctx.font = css.fontWeight + " " + css.fontSize + " " + css.fontFamily;
    const metrics = ctx.measureText(text);
    for (const box of range.getClientRects()) {
      if (!box.width) continue;
      const ratio = box.height / (metrics.fontBoundingBoxAscent + metrics.fontBoundingBoxDescent);
      const top = box.top + ratio * (metrics.fontBoundingBoxAscent - metrics.actualBoundingBoxAscent);
      const height = ratio * (metrics.actualBoundingBoxAscent + metrics.actualBoundingBoxDescent);
      const rect = new DOMRect(box.left, top, box.width, height);
      if (
        rect.left < bounds.left + (portrait ? 24 : 16) * scale ||
        rect.right > bounds.right - (portrait ? 48 : 16) * scale ||
        rect.top < bounds.top + (portrait ? 56 : 12) * scale ||
        rect.bottom > bounds.bottom - (portrait ? 116 : 12) * scale
      )
        fail("Outside safe area: " + text);
      for (const line of lines) {
        const x = Math.min(line.rect.right, rect.right) - Math.max(line.rect.left, rect.left);
        const y = Math.min(line.rect.bottom, rect.bottom) - Math.max(line.rect.top, rect.top);
        if (x > scale * 0.5 && y > scale * 0.5) fail("Overlapping text: " + line.text + " / " + text);
      }
      lines.push({ rect, text });
    }
  }
  if (stage.querySelector("[data-destination]") && !lines.some((line) => line.text === "Orbit"))
    fail("Missing Orbit mark");
  // Remotion can draw a take to a canvas. Test the explicit recording
  // selection and its actual placement independently of the decoder.
  const take = stage.querySelector("[data-slot][data-recording]");
  if (take) {
    const box = take.getBoundingClientRect();
    if (
      box.width <= 0 ||
      box.height <= 0 ||
      box.left < bounds.left ||
      box.top < bounds.top ||
      box.right > bounds.right ||
      box.bottom > bounds.bottom
    )
      fail("Recording outside the frame");
  }
  if (!lines.length && !take && !stage.querySelector("[data-panorama], [data-aperture=closing]"))
    fail("Empty shot");
}
