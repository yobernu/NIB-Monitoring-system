import React, { forwardRef } from 'react';
import { Loader2 } from 'lucide-react';
import { cx } from './cx';

const VARIANTS = {
  primary: 'bg-primary text-primary-fg hover:bg-primary-hover active:bg-primary-active shadow-sm',
  secondary: 'bg-surface text-fg border border-line-strong hover:bg-surface-2 hover:border-subtle shadow-sm',
  soft: 'bg-primary-soft text-primary hover:bg-primary-soft-strong',
  accent: 'bg-accent text-accent-fg hover:brightness-95 shadow-sm',
  ghost: 'text-muted hover:text-fg hover:bg-surface-2',
  danger: 'bg-danger text-danger-fg hover:brightness-95 shadow-sm',
  'danger-soft': 'bg-danger-soft text-danger hover:brightness-95',
  link: 'text-primary hover:underline underline-offset-2 px-0 py-0 h-auto',
};

const SIZES = {
  xs: 'h-7 px-2.5 text-xs gap-1.5 rounded-lg',
  sm: 'h-8 px-3 text-xs gap-1.5 rounded-lg',
  md: 'h-10 px-4 text-sm gap-2 rounded-xl',
  lg: 'h-11 px-5 text-sm gap-2 rounded-xl',
};

/**
 * Primary design-system button. `variant="primary"` is the Nib Brown call to action.
 * `loading` disables the button, shows a spinner and sets aria-busy.
 */
const Button = forwardRef(function Button(
  { variant = 'primary', size = 'md', loading = false, disabled = false, icon: Icon = null, iconRight: IconRight = null,
    type = 'button', className = '', children, ...rest },
  ref
) {
  const isDisabled = disabled || loading;
  return (
    <button
      ref={ref}
      type={type}
      disabled={isDisabled}
      aria-busy={loading || undefined}
      className={cx(
        'inline-flex items-center justify-center font-semibold whitespace-nowrap transition-colors select-none',
        'disabled:opacity-50 disabled:cursor-not-allowed cursor-pointer',
        VARIANTS[variant] || VARIANTS.primary,
        variant === 'link' ? 'text-sm' : SIZES[size] || SIZES.md,
        className
      )}
      {...rest}
    >
      {loading ? (
        <Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />
      ) : (
        Icon && <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
      )}
      {children}
      {IconRight && !loading && <IconRight className="w-4 h-4 shrink-0" aria-hidden="true" />}
    </button>
  );
});

export default Button;

/** Square icon-only button; `label` is required and becomes the accessible name. */
export const IconButton = forwardRef(function IconButton(
  { icon: Icon, label, variant = 'ghost', size = 'md', className = '', badge = null, ...rest },
  ref
) {
  const dims = { sm: 'h-8 w-8 rounded-lg', md: 'h-10 w-10 rounded-xl', lg: 'h-11 w-11 rounded-xl' }[size] || 'h-10 w-10 rounded-xl';
  return (
    <button
      ref={ref}
      type="button"
      aria-label={label}
      title={label}
      className={cx(
        // `relative` only when a badge needs it, so callers can position the button (e.g. absolute inside an input)
        badge != null && badge !== 0 && 'relative',
        'inline-flex items-center justify-center transition-colors cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed',
        VARIANTS[variant] || VARIANTS.ghost,
        dims,
        className
      )}
      {...rest}
    >
      <Icon className="w-[18px] h-[18px]" aria-hidden="true" />
      {badge != null && badge !== 0 && (
        <span className="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-danger text-danger-fg text-[11px] font-bold leading-[18px] text-center">
          {badge > 99 ? '99+' : badge}
        </span>
      )}
    </button>
  );
});
