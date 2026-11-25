import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

/**
 * WCAG 2.1 AA for the design tokens in index.css: every text / background pair the components use must reach
 * 4.5:1 in both the light (:root) and dark (.dark) themes. Computed from the shipped CSS, so a token change that
 * breaks contrast fails here.
 */
// read from disk: Vitest replaces CSS imports (even ?raw) with an empty string
// (tests run with the frontend folder as working directory)
const css = readFileSync(resolve(process.cwd(), 'src/index.css'), 'utf8');

function tokens(selector) {
  const start = css.indexOf(`${selector} {`);
  const block = css.slice(start, css.indexOf('}', start));
  const out = {};
  for (const m of block.matchAll(/--([a-z0-9-]+):\s*(\d+)\s+(\d+)\s+(\d+)\s*;/g)) {
    out[m[1]] = [Number(m[2]), Number(m[3]), Number(m[4])];
  }
  return out;
}

const channel = (c) => {
  const s = c / 255;
  return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
};
const luminance = ([r, g, b]) => 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
export function contrast(a, b) {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

const SURFACES = ['canvas', 'surface', 'surface-2'];
/** [text token, background token] pairs rendered by the UI kit (Badge, Button, StatCard, notices, tables). */
const PAIRS = [
  ...['fg', 'muted', 'subtle'].flatMap((t) => SURFACES.map((bg) => [t, bg])),
  ...['primary', 'success', 'warning', 'danger', 'info', 'critical'].flatMap((t) => [[t, 'surface'], [t, `${t}-soft`]]),
  ['primary-fg', 'primary'], ['primary-fg', 'primary-hover'], ['primary-fg', 'primary-active'],
  ['primary', 'primary-soft-strong'],
  ['accent-fg', 'accent'],
  ['danger-fg', 'danger'],
  ['muted', 'primary-soft'],
];

describe.each([
  ['light', ':root'],
  ['dark', '.dark'],
])('%s theme tokens (WCAG AA 4.5:1)', (_name, selector) => {
  const t = tokens(selector);

  it('defines every token the pairs use', () => {
    const missing = [...new Set(PAIRS.flat())].filter((k) => !t[k]);
    expect(missing).toEqual([]);
  });

  it.each(PAIRS)('%s on %s', (fg, bg) => {
    const ratio = contrast(t[fg], t[bg]);
    expect(ratio, `${fg} on ${bg} = ${ratio.toFixed(2)}:1`).toBeGreaterThanOrEqual(4.5);
  });
});

describe('contrast()', () => {
  it('matches known WCAG values', () => {
    expect(contrast([0, 0, 0], [255, 255, 255])).toBeCloseTo(21, 1);
    expect(contrast([118, 118, 118], [255, 255, 255])).toBeCloseTo(4.54, 2);
  });
});
