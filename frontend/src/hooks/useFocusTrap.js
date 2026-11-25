import { useEffect, useRef } from 'react';

const FOCUSABLE = [
  'a[href]',
  'area[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[tabindex]:not([tabindex="-1"])',
  '[contenteditable="true"]',
].join(', ');

/** Keyboard-focusable elements inside `root`, in DOM order. */
export function focusableIn(root) {
  if (!root) return [];
  return Array.from(root.querySelectorAll(FOCUSABLE)).filter(
    (el) => !el.closest('[inert]') && !el.closest('[aria-hidden="true"]')
  );
}

/**
 * Dialog focus management (WAI-ARIA dialog pattern) for the element in `ref` while `active`:
 * - initial focus on the first form field ("field") or the first focusable element ("first"),
 *   falling back to the container itself;
 * - Tab / Shift+Tab wrap around inside the container;
 * - Escape calls `onEscape` (when given), only in the innermost trap that holds focus, and only when nothing inside
 *   handled it first: the listener sits on the document, after React's delegated handlers, so an open menu inside the
 *   dialog closes itself (and stops the event) instead of the whole dialog closing;
 * - focus returns to the element that had it before (the trigger) when the trap is released.
 */
export function useFocusTrap(ref, { active = true, onEscape, initialFocus = 'field' } = {}) {
  const onEscapeRef = useRef(onEscape);
  onEscapeRef.current = onEscape;

  useEffect(() => {
    if (!active) return undefined;
    const root = ref.current;
    if (!root) return undefined;
    const previouslyFocused = document.activeElement;

    const field =
      initialFocus === 'field'
        ? root.querySelector('input:not([disabled]):not([type="hidden"]), textarea:not([disabled]), select:not([disabled])')
        : null;
    const first = field || focusableIn(root)[0];
    if (first) {
      first.focus();
    } else {
      if (!root.hasAttribute('tabindex')) root.setAttribute('tabindex', '-1');
      root.focus();
    }

    root.setAttribute('data-focus-trap', 'true');

    const onEscapeKey = (e) => {
      if (e.key !== 'Escape' || e.defaultPrevented || !onEscapeRef.current) return;
      const target = e.target instanceof Element ? e.target : null;
      // only the innermost trap that contains the focused element closes
      if (!target || target.closest('[data-focus-trap="true"]') !== root) return;
      e.preventDefault();
      onEscapeRef.current(e);
    };

    const onKeyDown = (e) => {
      if (e.key !== 'Tab') return;
      const nodes = focusableIn(root);
      if (nodes.length === 0) {
        e.preventDefault();
        root.focus();
        return;
      }
      const firstNode = nodes[0];
      const lastNode = nodes[nodes.length - 1];
      const current = document.activeElement;
      if (!root.contains(current)) {
        e.preventDefault();
        (e.shiftKey ? lastNode : firstNode).focus();
      } else if (e.shiftKey && (current === firstNode || current === root)) {
        e.preventDefault();
        lastNode.focus();
      } else if (!e.shiftKey && current === lastNode) {
        e.preventDefault();
        firstNode.focus();
      }
    };

    root.addEventListener('keydown', onKeyDown);
    document.addEventListener('keydown', onEscapeKey);
    return () => {
      root.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('keydown', onEscapeKey);
      root.removeAttribute('data-focus-trap');
      if (previouslyFocused && typeof previouslyFocused.focus === 'function' && previouslyFocused.isConnected) {
        previouslyFocused.focus();
      }
    };
  }, [active, ref, initialFocus]);
}
