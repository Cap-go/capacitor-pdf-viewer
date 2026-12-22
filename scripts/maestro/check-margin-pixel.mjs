#!/usr/bin/env bun
/**
 * Match a Maestro screenshot to an expected RGB.
 * Default: require coverage of the expected color in the viewer margin (left and right edge strips).
 * CAPGO_MAESTRO_PIXEL_SPOT=1: single fixed sample (negative checks).
 * Tuning: CAPGO_MAESTRO_MARGIN_STRIP, _TOP, _BOTTOM, _COVERAGE (fractions 0..1).
 * Inline viewers: CAPGO_MAESTRO_VIEWER_RECT=left,top,width,height (fractions of the screenshot) samples strips inside
 * that rectangle instead of the screenshot edges. CAPGO_MAESTRO_VIEW_MODE=inline requires the rectangle.
 * The default tolerance (8) stays below the 17-per-channel gap between the harness colors #224466 and #335577.
 * Usage: bun scripts/maestro/check-margin-pixel.mjs <png> <rr> <gg> <bb> [tolerance]
 */
import { readFileSync } from 'node:fs';
import { PNG } from 'pngjs';

const [pngPath, rrRaw, ggRaw, bbRaw, toleranceRaw] = process.argv.slice(2);
if (!pngPath || rrRaw == null || ggRaw == null || bbRaw == null) {
  console.error('Usage: bun scripts/maestro/check-margin-pixel.mjs <png> <rr> <gg> <bb> [tolerance]');
  process.exit(2);
}

const wantR = Number(rrRaw);
const wantG = Number(ggRaw);
const wantB = Number(bbRaw);
const tolerance = Number(toleranceRaw ?? 8);
const spotOnly = process.env.CAPGO_MAESTRO_PIXEL_SPOT === '1';

const buffer = readFileSync(pngPath);
const png = PNG.sync.read(buffer);

const within = (a, b) => Math.abs(a - b) <= tolerance;

const sampleAt = (x, y) => {
  const idx = (png.width * y + x) * 4;
  return {
    x,
    y,
    r: png.data[idx],
    g: png.data[idx + 1],
    b: png.data[idx + 2],
  };
};

if (spotOnly) {
  const sampleX = Math.min(24, png.width - 1);
  const sampleY = Math.min(Math.floor(png.height * 0.45), png.height - 1);
  const hit = sampleAt(sampleX, sampleY);
  if (!within(hit.r, wantR) || !within(hit.g, wantG) || !within(hit.b, wantB)) {
    console.error(
      `Pixel (${hit.x},${hit.y}) got rgb(${hit.r},${hit.g},${hit.b}) expected ~(${wantR},${wantG},${wantB}) tol ${tolerance}`,
    );
    process.exit(1);
  }
  console.log(`Pixel check ok at (${hit.x},${hit.y}) rgb(${hit.r},${hit.g},${hit.b})`);
  process.exit(0);
}

// Only the viewer margin counts: thin strips along the left and right edges, vertically clear of the harness
// labels and the system bars. A single matching pixel elsewhere (app chrome, PDF content) is not enough.
const parseFraction = (raw, fallback) => {
  const value = Number(raw);
  return Number.isFinite(value) && value >= 0 && value <= 1 ? value : fallback;
};
const stripWidth = parseFraction(process.env.CAPGO_MAESTRO_MARGIN_STRIP, 0.03);
const top = parseFraction(process.env.CAPGO_MAESTRO_MARGIN_TOP, 0.25);
const bottom = parseFraction(process.env.CAPGO_MAESTRO_MARGIN_BOTTOM, 0.75);
const minCoverage = parseFraction(process.env.CAPGO_MAESTRO_MARGIN_COVERAGE, 0.6);
const parseRect = (raw) => {
  if (!raw) return null;
  const parts = raw.split(',').map((part) => Number(part.trim()));
  if (parts.length !== 4 || parts.some((n) => !Number.isFinite(n) || n < 0 || n > 1)) {
    console.error(`Invalid CAPGO_MAESTRO_VIEWER_RECT "${raw}": expected left,top,width,height fractions`);
    process.exit(2);
  }
  const [left, rectTop, width, height] = parts;
  if (width <= 0 || height <= 0 || left + width > 1 || rectTop + height > 1) {
    console.error(`CAPGO_MAESTRO_VIEWER_RECT "${raw}" falls outside the screenshot`);
    process.exit(2);
  }
  return { left, top: rectTop, width, height };
};
const viewerRect = parseRect(process.env.CAPGO_MAESTRO_VIEWER_RECT);
if (!viewerRect && process.env.CAPGO_MAESTRO_VIEW_MODE === 'inline') {
  console.error('Inline mode needs CAPGO_MAESTRO_VIEWER_RECT so the strips stay inside the viewer.');
  process.exit(2);
}
// Fullscreen: the whole screenshot is the viewer. Inline: only the given rectangle is.
const area = viewerRect ?? { left: 0, top: 0, width: 1, height: 1 };
const areaX0 = Math.floor(png.width * area.left);
const areaX1 = Math.min(png.width, Math.floor(png.width * (area.left + area.width)));
const areaY0 = Math.floor(png.height * area.top);
const areaH = Math.floor(png.height * area.height);
const stripPx = Math.max(1, Math.floor((areaX1 - areaX0) * stripWidth));
const yStart = areaY0 + Math.floor(areaH * top);
const yEnd = Math.max(yStart + 1, areaY0 + Math.floor(areaH * bottom));
const step = 4;

let total = 0;
let matched = 0;
let firstMiss = null;
for (let y = yStart; y < yEnd && y < png.height; y += step) {
  for (const xStart of [areaX0, areaX1 - stripPx]) {
    for (let x = xStart; x < xStart + stripPx; x += step) {
      const px = sampleAt(x, y);
      total += 1;
      if (within(px.r, wantR) && within(px.g, wantG) && within(px.b, wantB)) {
        matched += 1;
      } else if (!firstMiss) {
        firstMiss = px;
      }
    }
  }
}

const coverage = total > 0 ? matched / total : 0;
const region = `x ${areaX0}..${areaX0 + stripPx} and ${areaX1 - stripPx}..${areaX1}px, y ${yStart}..${yEnd}`;
if (coverage < minCoverage) {
  const miss = firstMiss
    ? ` first miss (${firstMiss.x},${firstMiss.y}) rgb(${firstMiss.r},${firstMiss.g},${firstMiss.b})`
    : '';
  console.error(
    `Margin region ${region}: ${(coverage * 100).toFixed(1)}% matched ~rgb(${wantR},${wantG},${wantB}) tol ${tolerance}, need ${(minCoverage * 100).toFixed(0)}%.${miss}`,
  );
  process.exit(1);
}

console.log(
  `Margin check ok: ${(coverage * 100).toFixed(1)}% of ${total} samples in ${region} match rgb(${wantR},${wantG},${wantB})`,
);
