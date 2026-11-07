import '@testing-library/jest-dom/vitest';
import { afterEach, vi } from 'vitest';
import { cleanup } from '@testing-library/react';

// The console must never use blocking browser dialogs; any call is a regression.
window.alert = () => {
  throw new Error('window.alert must not be used — use the toast system');
};

afterEach(() => {
  cleanup();
  localStorage.clear();
  // clear recorded calls only — keep module-mock implementations intact
  vi.clearAllMocks();
});

// jsdom lacks ResizeObserver / matchMedia (used by charts, theme and responsive layout)
if (!window.ResizeObserver) {
  window.ResizeObserver = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
}
if (!window.matchMedia) {
  window.matchMedia = (query) => ({
    matches: false,
    media: query,
    onchange: null,
    addEventListener() {},
    removeEventListener() {},
    addListener() {},
    removeListener() {},
    dispatchEvent: () => false,
  });
}
