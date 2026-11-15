import React, { forwardRef, useId } from 'react';
import { ChevronDown, Search } from 'lucide-react';
import { cx } from './cx';

const CONTROL =
  'w-full bg-surface text-fg text-sm border border-line-strong rounded-xl placeholder:text-subtle ' +
  'focus:outline-none focus:border-primary focus:ring-2 focus:ring-primary/15 transition-colors ' +
  'disabled:opacity-60 disabled:cursor-not-allowed';

/** Label + control + hint/error wrapper. Pass a render function to receive the generated id. */
export function Field({ label, hint, error, required = false, children, className = '', htmlFor }) {
  const autoId = useId();
  const id = htmlFor || autoId;
  return (
    <div className={cx('flex flex-col gap-1.5', className)}>
      {label && (
        <label htmlFor={id} className="text-sm font-medium text-fg">
          {label}
          {required && <span className="text-danger ml-0.5" aria-hidden="true">*</span>}
        </label>
      )}
      {typeof children === 'function' ? children(id) : children}
      {error ? (
        <p className="text-xs text-danger" role="alert">{error}</p>
      ) : (
        hint && <p className="text-xs text-muted">{hint}</p>
      )}
    </div>
  );
}

export const Input = forwardRef(function Input({ className = '', size = 'md', ...rest }, ref) {
  return <input ref={ref} className={cx(CONTROL, size === 'sm' ? 'h-9 px-3' : 'h-10 px-3.5', className)} {...rest} />;
});

export const Textarea = forwardRef(function Textarea({ className = '', ...rest }, ref) {
  return <textarea ref={ref} className={cx(CONTROL, 'px-3.5 py-2.5 min-h-[88px]', className)} {...rest} />;
});

/** Native select (keeps keyboard + screen reader behaviour) with a custom chevron. */
export const Select = forwardRef(function Select({ className = '', size = 'md', children, ...rest }, ref) {
  return (
    <div className={cx('relative', className)}>
      <select ref={ref} className={cx(CONTROL, 'appearance-none pr-9 cursor-pointer', size === 'sm' ? 'h-9 pl-3' : 'h-10 pl-3.5')} {...rest}>
        {children}
      </select>
      <ChevronDown className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 w-4 h-4 text-subtle" aria-hidden="true" />
    </div>
  );
});

/** Input with a leading search icon. */
export const SearchInput = forwardRef(function SearchInput({ className = '', size = 'md', ...rest }, ref) {
  return (
    <div className={cx('relative', className)}>
      <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-subtle" aria-hidden="true" />
      <input ref={ref} type="search" className={cx(CONTROL, 'pl-9 pr-3', size === 'sm' ? 'h-9' : 'h-10')} {...rest} />
    </div>
  );
});

/** Accessible on/off switch built on a checkbox (role="switch"). */
export function Switch({ checked, onChange, label, disabled = false, id, className = '', describedBy, title }) {
  const autoId = useId();
  const inputId = id || autoId;
  return (
    <label htmlFor={inputId} title={title} className={cx('inline-flex items-center gap-2.5 cursor-pointer select-none', disabled && 'opacity-60 cursor-not-allowed', className)}>
      <span className="relative inline-flex">
        <input
          id={inputId}
          type="checkbox"
          role="switch"
          className="peer sr-only"
          checked={!!checked}
          disabled={disabled}
          onChange={(e) => onChange?.(e.target.checked)}
          aria-checked={!!checked}
          aria-describedby={describedBy}
        />
        <span className="h-5 w-9 rounded-full bg-line-strong transition-colors peer-checked:bg-primary peer-focus-visible:ring-2 peer-focus-visible:ring-accent peer-focus-visible:ring-offset-2 peer-focus-visible:ring-offset-surface" />
        <span className="absolute left-0.5 top-0.5 h-4 w-4 rounded-full bg-white shadow transition-transform peer-checked:translate-x-4" />
      </span>
      {label && <span className="text-sm font-medium text-fg">{label}</span>}
    </label>
  );
}

/**
 * Segmented control (radio group). options: [{ value, label }].
 * Arrow keys move the selection, as in a native radio group.
 */
export function SegmentedControl({ value, onChange, options, label, className = '', size = 'md' }) {
  const name = useId();
  return (
    <div role="radiogroup" aria-label={label} className={cx('inline-flex items-center rounded-xl bg-surface-2 border border-line p-1 gap-1', className)}>
      {options.map((opt) => {
        const active = opt.value === value;
        return (
          <label
            key={opt.value}
            className={cx(
              'relative cursor-pointer rounded-lg font-medium transition-colors whitespace-nowrap',
              size === 'sm' ? 'px-2.5 py-1 text-xs' : 'px-3 py-1.5 text-sm',
              active ? 'bg-surface text-fg shadow-card' : 'text-muted hover:text-fg'
            )}
          >
            <input
              type="radio"
              name={name}
              value={opt.value}
              checked={active}
              onChange={() => onChange?.(opt.value)}
              className="sr-only peer"
            />
            <span className="peer-focus-visible:underline underline-offset-4">{opt.label}</span>
          </label>
        );
      })}
    </div>
  );
}

/** Tab list for in-page sections. tabs: [{ id, label, count? }]. */
export function Tabs({ tabs, value, onChange, label, className = '' }) {
  return (
    <div role="tablist" aria-label={label} className={cx('flex items-center gap-1 border-b border-line', className)}>
      {tabs.map((t) => {
        const active = t.id === value;
        return (
          <button
            key={t.id}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange?.(t.id)}
            className={cx(
              'relative -mb-px px-3.5 py-2.5 text-sm font-medium transition-colors cursor-pointer',
              active ? 'text-primary' : 'text-muted hover:text-fg'
            )}
          >
            {t.label}
            {t.count != null && (
              <span className={cx('ml-2 rounded-full px-1.5 py-0.5 text-xs', active ? 'bg-primary-soft text-primary' : 'bg-surface-2 text-muted')}>
                {t.count}
              </span>
            )}
            {active && <span className="absolute inset-x-2 -bottom-px h-0.5 rounded-full bg-primary" aria-hidden="true" />}
          </button>
        );
      })}
    </div>
  );
}
