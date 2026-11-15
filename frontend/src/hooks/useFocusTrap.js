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
 * - Escape calls `onEscape` (when given) and does not reach outer dialogs or document listeners;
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

    const onKeyDown = (e) => {
      if (e.key === 'Escape') {
        if (onEscapeRef.current) {
          e.preventDefault();
          e.stopPropagation();
          onEscapeRef.current(e);
        }
        return;
      }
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
    return () => {
      root.removeEventListener('keydown', onKeyDown);
      if (previouslyFocused && typeof previouslyFocused.focus === 'function' && previouslyFocused.isConnected) {
        previouslyFocused.focus();
      }
    };
  }, [active, ref, initialFocus]);
}
