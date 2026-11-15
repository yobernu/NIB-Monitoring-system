import React, { useId, useRef } from 'react';
import { X } from 'lucide-react';
import { useFocusTrap } from '../hooks/useFocusTrap';

/**
 * Accessible modal dialog: role="dialog", aria-modal, labelled by its title (and description),
 * initial focus on the first field, Tab / Shift+Tab trapped inside, Esc closes when dismissible,
 * and focus returns to the trigger on close.
 */
export default function Modal({ title, description, onClose, dismissible = true, children, maxWidth = 'max-w-md', icon = null, variant = 'center', footer = null }) {
  const titleId = useId();
  const descId = useId();
  const panelRef = useRef(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useFocusTrap(panelRef, {
    onEscape: dismissible && onClose ? () => onCloseRef.current?.() : undefined,
  });

  const isSheet = variant === 'sheet';
  return (
    <div
      className={`fixed inset-0 z-50 flex bg-black/40 dark:bg-black/60 backdrop-blur-[2px] ${isSheet ? 'justify-end' : 'items-center justify-center p-4'}`}
      // margin: 0 — a modal rendered inside a `space-y-*` container must not inherit its sibling margin
      style={{ margin: 0 }}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget && dismissible && onCloseRef.current) onCloseRef.current();
      }}
    >
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description ? descId : undefined}
        className={
          isSheet
            ? `bg-surface border-l border-line w-full ${maxWidth} h-full shadow-pop flex flex-col`
            : `bg-surface border border-line rounded-2xl w-full ${maxWidth} shadow-pop overflow-hidden flex flex-col max-h-[90vh]`
        }
      >
        <div className="px-5 py-4 border-b border-line flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 min-w-0">
            {icon}
            <h2 id={titleId} className="font-semibold text-base text-fg truncate">{title}</h2>
          </div>
          {dismissible && onClose && (
            <button type="button" onClick={onClose} aria-label="Close dialog" className="p-1.5 rounded-lg text-muted hover:text-fg hover:bg-surface-2 cursor-pointer">
              <X className="w-4 h-4" aria-hidden="true" />
            </button>
          )}
        </div>
        <div className="px-5 py-4 overflow-y-auto scroll-thin text-sm text-fg flex-1">
          {description && <p id={descId} className="text-muted mb-4">{description}</p>}
          {children}
        </div>
        {footer && <div className="px-5 py-3 border-t border-line bg-surface-2 flex flex-wrap justify-end gap-2">{footer}</div>}
      </div>
    </div>
  );
}
