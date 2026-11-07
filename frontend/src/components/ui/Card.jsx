import React from 'react';
import { cx } from './cx';

/** White (or dark surface) content container with a hairline border. */
export function Card({ as: Tag = 'section', className = '', padded = true, children, ...rest }) {
  return (
    <Tag className={cx('bg-surface border border-line rounded-2xl shadow-card', padded && 'p-5', className)} {...rest}>
      {children}
    </Tag>
  );
}

/** Card title row: title + optional description on the left, actions on the right. */
export function CardHeader({ title, description, actions = null, icon: Icon = null, className = '', titleAs: TitleTag = 'h2', id }) {
  return (
    <div className={cx('flex flex-wrap items-start justify-between gap-3 mb-4', className)}>
      <div className="flex items-start gap-3 min-w-0">
        {Icon && (
          <span className="mt-0.5 inline-flex h-8 w-8 items-center justify-center rounded-lg bg-primary-soft text-primary shrink-0">
            <Icon className="w-4 h-4" aria-hidden="true" />
          </span>
        )}
        <div className="min-w-0">
          <TitleTag id={id} className="text-base font-semibold text-fg leading-tight">{title}</TitleTag>
          {description && <p className="text-sm text-muted mt-0.5">{description}</p>}
        </div>
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

/**
 * Page intro row under the top bar: optional section title (h2 — the top bar owns the page h1),
 * description, and page-level actions on the right.
 */
export function PageHeader({ title, description, actions = null }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4 mb-6">
      <div className="min-w-0">
        {title && <h2 className="text-xl font-semibold tracking-tight text-fg">{title}</h2>}
        {description && <p className={cx('text-sm text-muted', title && 'mt-1')}>{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

const TONES = {
  primary: 'bg-primary-soft text-primary',
  accent: 'bg-accent-soft text-accent-fg dark:text-accent',
  success: 'bg-success-soft text-success',
  warning: 'bg-warning-soft text-warning',
  danger: 'bg-danger-soft text-danger',
  info: 'bg-info-soft text-info',
  critical: 'bg-critical-soft text-critical',
};

/** KPI card: label, big value, optional icon, footnote and trend/status slot. */
export function StatCard({ label, value, icon: Icon = null, tone = 'primary', footnote = null, aside = null, onClick, testId }) {
  const interactive = typeof onClick === 'function';
  const Tag = interactive ? 'button' : 'div';
  return (
    <Tag
      type={interactive ? 'button' : undefined}
      onClick={onClick}
      data-testid={testId}
      className={cx(
        'text-left bg-surface border border-line rounded-2xl shadow-card p-4 flex flex-col gap-3 min-w-0',
        interactive && 'hover:border-line-strong transition-colors cursor-pointer'
      )}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="text-sm font-medium text-muted truncate">{label}</span>
        {Icon && (
          <span className={cx('inline-flex h-8 w-8 items-center justify-center rounded-lg shrink-0', TONES[tone] || TONES.primary)}>
            <Icon className="w-4 h-4" aria-hidden="true" />
          </span>
        )}
      </div>
      <div className="flex items-end justify-between gap-2">
        <span className="text-2xl font-semibold tracking-tight text-fg tabular">{value}</span>
        {aside}
      </div>
      {footnote && <div className="text-xs text-muted">{footnote}</div>}
    </Tag>
  );
}

/** Centered placeholder for empty lists / charts. */
export function EmptyState({ icon: Icon = null, title, description = null, action = null, className = '' }) {
  return (
    <div className={cx('flex flex-col items-center justify-center text-center py-10 px-4', className)}>
      {Icon && (
        <span className="inline-flex h-11 w-11 items-center justify-center rounded-full bg-surface-2 text-subtle mb-3">
          <Icon className="w-5 h-5" aria-hidden="true" />
        </span>
      )}
      <p className="text-sm font-medium text-fg">{title}</p>
      {description && <p className="text-sm text-muted mt-1 max-w-sm">{description}</p>}
      {action && <div className="mt-4">{action}</div>}
    </div>
  );
}

/** Loading placeholder block. */
export function Skeleton({ className = 'h-4 w-full' }) {
  return <div aria-hidden="true" className={cx('animate-pulse rounded-md bg-surface-2', className)} />;
}
