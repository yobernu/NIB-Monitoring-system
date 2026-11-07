import React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { cx } from './cx';

/** Horizontally scrollable table wrapper; the page itself never scrolls sideways. */
export function Table({ children, className = '', caption }) {
  return (
    <div className={cx('overflow-x-auto scroll-thin', className)}>
      <table className="w-full text-sm text-left border-collapse">
        {caption && <caption className="sr-only">{caption}</caption>}
        {children}
      </table>
    </div>
  );
}

export function THead({ children }) {
  return <thead className="bg-surface-2 text-xs font-medium text-muted">{children}</thead>;
}

export function TH({ children, className = '', align = 'left' }) {
  return (
    <th scope="col" className={cx('px-4 py-3 font-medium whitespace-nowrap first:pl-5 last:pr-5', align === 'right' && 'text-right', className)}>
      {children}
    </th>
  );
}

export function TBody({ children }) {
  return <tbody className="divide-y divide-line">{children}</tbody>;
}

export function TR({ children, className = '', onClick, selected = false, ...rest }) {
  const interactive = typeof onClick === 'function';
  return (
    <tr
      onClick={onClick}
      className={cx(
        'transition-colors',
        interactive && 'cursor-pointer hover:bg-surface-2',
        selected && 'bg-primary-soft',
        className
      )}
      {...rest}
    >
      {children}
    </tr>
  );
}

export function TD({ children, className = '', align = 'left', ...rest }) {
  return (
    <td className={cx('px-4 py-3 align-middle text-fg first:pl-5 last:pr-5', align === 'right' && 'text-right', className)} {...rest}>
      {children}
    </td>
  );
}

function pageWindow(current, total) {
  const pages = new Set([0, total - 1, current - 1, current, current + 1]);
  const list = [...pages].filter((p) => p >= 0 && p < total).sort((a, b) => a - b);
  const out = [];
  list.forEach((p, i) => {
    if (i > 0 && p - list[i - 1] > 1) out.push('gap-' + p);
    out.push(p);
  });
  return out;
}

/**
 * Pagination footer: "Showing x–y of N" + Prev / numbered pages / Next.
 * `page` is 0-based. Buttons keep the accessible names "Previous" / "Next".
 */
export function Pagination({ page, totalPages, totalItems, pageSize, onPageChange, itemLabel = 'items', disabled = false }) {
  const total = Math.max(1, Number(totalPages) || 1);
  const count = Number(totalItems) || 0;
  const from = count === 0 ? 0 : page * pageSize + 1;
  const to = Math.min(count, (page + 1) * pageSize);
  return (
    <nav aria-label="Pagination" className="flex flex-wrap items-center justify-between gap-3 px-5 py-3 border-t border-line text-sm">
      <p className="text-muted">
        {count === 0 ? `No ${itemLabel}` : <>Showing <span className="font-medium text-fg tabular">{from}–{to}</span> of <span className="font-medium text-fg tabular">{count.toLocaleString()}</span> {itemLabel}</>}
      </p>
      <div className="flex items-center gap-1">
        <button
          type="button"
          onClick={() => onPageChange(Math.max(0, page - 1))}
          disabled={disabled || page <= 0}
          className="inline-flex h-8 items-center gap-1 rounded-lg px-2.5 text-muted hover:bg-surface-2 hover:text-fg disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
        >
          <ChevronLeft className="w-4 h-4" aria-hidden="true" />
          <span>Previous</span>
        </button>
        {pageWindow(page, total).map((p) =>
          typeof p === 'string' ? (
            <span key={p} className="px-1 text-subtle" aria-hidden="true">…</span>
          ) : (
            <button
              key={p}
              type="button"
              onClick={() => onPageChange(p)}
              disabled={disabled}
              aria-current={p === page ? 'page' : undefined}
              aria-label={`Page ${p + 1}`}
              className={cx(
                'h-8 min-w-8 px-2 rounded-lg text-sm tabular cursor-pointer',
                p === page ? 'bg-primary text-primary-fg font-semibold' : 'text-muted hover:bg-surface-2 hover:text-fg'
              )}
            >
              {p + 1}
            </button>
          )
        )}
        <button
          type="button"
          onClick={() => onPageChange(Math.min(total - 1, page + 1))}
          disabled={disabled || page >= total - 1}
          className="inline-flex h-8 items-center gap-1 rounded-lg px-2.5 text-muted hover:bg-surface-2 hover:text-fg disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
        >
          <span>Next</span>
          <ChevronRight className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>
    </nav>
  );
}
