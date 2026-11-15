import React, { useEffect, useId, useRef, useState } from 'react';
import { cx } from './cx';

/** Initials avatar. */
export function Avatar({ name = '', size = 'md', className = '' }) {
  const initials = name.split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]?.toUpperCase()).join('') || '?';
  const dims = { sm: 'h-8 w-8 text-xs', md: 'h-9 w-9 text-sm', lg: 'h-11 w-11 text-base' }[size];
  return (
    <span aria-hidden="true" className={cx('inline-flex items-center justify-center rounded-full bg-primary text-primary-fg font-semibold shrink-0', dims, className)}>
      {initials}
    </span>
  );
}

/**
 * Accessible dropdown menu (button + role="menu"). Closes on Escape, Tab, outside click or selection;
 * arrow keys / Home / End move between items; focus returns to the trigger on Escape and selection.
 * items: [{ id, label, icon?, onSelect, tone? }]
 */
export function DropdownMenu({ trigger, items, align = 'right', label = 'Menu', placement = 'bottom' }) {
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const rootRef = useRef(null);
  const triggerRef = useRef(null);
  const itemRefs = useRef([]);

  useEffect(() => {
    if (!open) return undefined;
    const onDoc = (e) => {
      if (rootRef.current && !rootRef.current.contains(e.target)) setOpen(false);
    };
    document.addEventListener('mousedown', onDoc);
    itemRefs.current[0]?.focus();
    return () => document.removeEventListener('mousedown', onDoc);
  }, [open]);

  const close = () => {
    setOpen(false);
    triggerRef.current?.focus();
  };

  const onKeyDown = (e) => {
    const idx = itemRefs.current.indexOf(document.activeElement);
    if (!open) return;
    if (e.key === 'Escape') {
      e.stopPropagation();
      close();
    } else if (e.key === 'Tab') {
      // menus do not trap focus: Tab leaves the menu and closes it
      setOpen(false);
    } else if (e.key === 'Home' || e.key === 'End') {
      e.preventDefault();
      itemRefs.current[e.key === 'Home' ? 0 : items.length - 1]?.focus();
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      itemRefs.current[(idx + 1) % items.length]?.focus();
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      itemRefs.current[(idx - 1 + items.length) % items.length]?.focus();
    }
  };

  return (
    <div ref={rootRef} className="relative" onKeyDown={onKeyDown}>
      {trigger({
        ref: triggerRef,
        onClick: () => setOpen((o) => !o),
        'aria-haspopup': 'menu',
        'aria-expanded': open,
        'aria-controls': open ? menuId : undefined,
      })}
      {open && (
        <div
          id={menuId}
          role="menu"
          aria-label={label}
          className={cx(
            'absolute z-50 min-w-[200px] rounded-xl border border-line bg-surface p-1.5 shadow-pop',
            align === 'right' ? 'right-0' : 'left-0',
            placement === 'top' ? 'bottom-full mb-2' : 'top-full mt-2'
          )}
        >
          {items.map((item, i) => {
            const Icon = item.icon;
            return (
              <button
                key={item.id}
                ref={(el) => { itemRefs.current[i] = el; }}
                type="button"
                role="menuitem"
                onClick={() => {
                  close();
                  item.onSelect?.();
                }}
                className={cx(
                  'flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-sm text-left cursor-pointer focus:outline-none focus:bg-surface-2 hover:bg-surface-2',
                  item.tone === 'danger' ? 'text-danger' : 'text-fg'
                )}
              >
                {Icon && <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />}
                {item.label}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
