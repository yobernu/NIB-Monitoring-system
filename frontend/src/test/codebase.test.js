import { describe, it, expect } from 'vitest';

/**
 * Static guards over the shipped source (tests excluded): regressions here
 * would re-introduce issues fixed in Phase 0 / Phase 1.
 */
const sources = import.meta.glob(['/src/**/*.{js,jsx}', '!/src/**/*.test.{js,jsx}', '!/src/test/**'], {
  query: '?raw',
  import: 'default',
  eager: true,
});

const entries = Object.entries(sources);

describe('shipped source guards', () => {
  it('finds the application sources', () => {
    expect(entries.length).toBeGreaterThan(15);
  });

  it('never uses blocking browser dialogs (alert / confirm / prompt)', () => {
    const offenders = entries
      .filter(([, src]) => /(^|[^.\w])(window\.)?(alert|confirm|prompt)\s*\(/m.test(src))
      .map(([file]) => file);
    expect(offenders).toEqual([]);
  });

  it('contains no seeded staff passwords or demo quick-fill credentials', () => {
    const offenders = entries
      .filter(([, src]) => /Nib(Admin|Operator|Auditor|Support)2026!/.test(src))
      .map(([file]) => file);
    expect(offenders).toEqual([]);
  });

  it('never renders raw HTML (dangerouslySetInnerHTML / innerHTML)', () => {
    const offenders = entries
      .filter(([, src]) => /dangerouslySetInnerHTML|\.innerHTML\s*=/.test(src))
      .map(([file]) => file);
    expect(offenders).toEqual([]);
  });

  it('only the session and preferences modules touch browser storage (no PII in browser storage)', () => {
    const allowed = ['/auth/session.js', '/state/preferences.js'];
    const offenders = entries
      .filter(([file, src]) => /localStorage|sessionStorage/.test(src) && !allowed.some((a) => file.endsWith(a)))
      .map(([file]) => file);
    expect(offenders).toEqual([]);
  });

  it('the preferences module stores only the theme and sidebar keys', () => {
    const [, src] = entries.find(([file]) => file.endsWith('/state/preferences.js'));
    const keys = [...src.matchAll(/'(nib_[a-z_]+)'/g)].map((m) => m[1]).sort();
    expect(keys).toEqual(['nib_pref_sidebar_collapsed', 'nib_pref_theme']);
  });
});
