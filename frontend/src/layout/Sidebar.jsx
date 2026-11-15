import React from 'react';
import { NavLink } from 'react-router-dom';
import { Bot, ChevronsLeft, ChevronsRight, KeyRound, LogOut, Moon, Sun, X, MoreVertical } from 'lucide-react';
import NibMark from '../components/brand/NibMark';
import { Avatar, DropdownMenu, cx } from '../components/ui';
import { NAV_GROUPS, TAB_PATHS } from './navigation';
import { useTheme } from '../theme/ThemeProvider';

function roleLabel(user) {
  const role = (user?.roles || [])[0] || '';
  return role.replace(/^ROLE_/, '').toLowerCase().replace(/^\w/, (c) => c.toUpperCase()) || 'Staff';
}

function NavItem({ to, label, icon: Icon, collapsed, badge, onNavigate, end }) {
  return (
    <NavLink
      to={to}
      end={end}
      onClick={onNavigate}
      title={collapsed ? label : undefined}
      className={({ isActive }) =>
        cx(
          'group relative flex items-center gap-3 rounded-xl text-sm font-medium transition-colors',
          collapsed ? 'h-10 w-10 justify-center mx-auto' : 'h-10 px-3',
          isActive ? 'bg-primary-soft text-primary' : 'text-muted hover:bg-surface-2 hover:text-fg'
        )
      }
    >
      {({ isActive }) => (
        <>
          {isActive && <span className="absolute -left-3 top-2 bottom-2 w-1 rounded-r-full bg-accent" aria-hidden="true" />}
          <Icon className="w-[18px] h-[18px] shrink-0" aria-hidden="true" />
          <span className={collapsed ? 'sr-only' : 'truncate flex-1'}>{label}</span>
          {badge > 0 && (
            <span
              className={cx(
                'rounded-full bg-danger text-danger-fg text-[11px] font-semibold leading-none tabular',
                collapsed ? 'absolute -top-1 -right-1 px-1.5 py-1' : 'px-2 py-1'
              )}
              aria-label={`${badge} unacknowledged`}
            >
              {badge > 99 ? '99+' : badge}
            </span>
          )}
        </>
      )}
    </NavLink>
  );
}

/**
 * Left navigation (reference layout). Desktop: fixed column, collapsible to icons.
 * Mobile/tablet: rendered inside a drawer by AppLayout (`variant="drawer"`).
 */
export default function Sidebar({
  user,
  allowedTabs,
  badges = {},
  collapsed = false,
  onToggleCollapsed,
  onOpenChat,
  showChat = false,
  onChangePassword,
  onLogout,
  variant = 'desktop',
  onClose,
}) {
  const { theme, toggle } = useTheme();
  const isDrawer = variant === 'drawer';
  const narrow = collapsed && !isDrawer;
  const closeDrawer = isDrawer ? onClose : undefined;

  return (
    <div className={cx('flex h-full flex-col bg-surface', narrow ? 'w-[76px]' : 'w-[264px]')}>
      {/* Brand */}
      <div className={cx('flex items-center gap-3 h-16 shrink-0', narrow ? 'justify-center px-2' : 'px-5')}>
        <NibMark className="h-9 w-9 shrink-0" />
        {!narrow && (
          <div className="min-w-0 flex-1 leading-tight">
            <p className="text-[15px] font-semibold text-fg truncate">Nib Bank</p>
            <p className="text-xs text-muted truncate">NOC Monitor</p>
          </div>
        )}
        {isDrawer && (
          <button type="button" onClick={onClose} aria-label="Close navigation" className="p-2 rounded-lg text-muted hover:bg-surface-2 hover:text-fg cursor-pointer">
            <X className="w-5 h-5" aria-hidden="true" />
          </button>
        )}
      </div>

      {/* Navigation */}
      <nav aria-label="Primary" className={cx('flex-1 overflow-y-auto scroll-thin py-2', narrow ? 'px-2' : 'px-4')}>
        {NAV_GROUPS.map((group) => {
          const items = group.items.filter((i) => allowedTabs.includes(i.tab));
          const chatHere = group.id === 'operations' && showChat;
          if (items.length === 0 && !chatHere) return null;
          return (
            <div key={group.id} className="mb-5">
              {!narrow ? (
                <p className="px-3 mb-2 text-[11px] font-semibold uppercase tracking-wider text-subtle">{group.label}</p>
              ) : (
                <div className="mx-3 mb-2 border-t border-line" aria-hidden="true" />
              )}
              <ul className="space-y-1">
                {items.map((item) => (
                  <li key={item.tab}>
                    <NavItem
                      to={TAB_PATHS[item.tab]}
                      end={item.tab === 'dashboard'}
                      label={item.label}
                      icon={item.icon}
                      collapsed={narrow}
                      badge={item.badgeKey ? badges[item.badgeKey] : 0}
                      onNavigate={closeDrawer}
                    />
                  </li>
                ))}
                {chatHere && (
                  <li>
                    <button
                      type="button"
                      onClick={() => {
                        closeDrawer?.();
                        onOpenChat?.();
                      }}
                      title={narrow ? 'Assistant' : undefined}
                      className={cx(
                        'flex items-center gap-3 rounded-xl text-sm font-medium text-muted hover:bg-surface-2 hover:text-fg transition-colors cursor-pointer',
                        narrow ? 'h-10 w-10 justify-center mx-auto' : 'h-10 px-3 w-full'
                      )}
                    >
                      <Bot className="w-[18px] h-[18px] shrink-0" aria-hidden="true" />
                      <span className={narrow ? 'sr-only' : ''}>Assistant</span>
                    </button>
                  </li>
                )}
              </ul>
            </div>
          );
        })}
      </nav>

      {/* Footer: theme, collapse, user */}
      <div className={cx('shrink-0 border-t border-line py-3 space-y-1', narrow ? 'px-2' : 'px-4')}>
        <button
          type="button"
          onClick={toggle}
          aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
          title={narrow ? (theme === 'dark' ? 'Light theme' : 'Dark theme') : undefined}
          className={cx(
            'flex items-center gap-3 rounded-xl text-sm font-medium text-muted hover:bg-surface-2 hover:text-fg cursor-pointer',
            narrow ? 'h-10 w-10 justify-center mx-auto' : 'h-10 px-3 w-full'
          )}
        >
          {theme === 'dark' ? <Sun className="w-[18px] h-[18px]" aria-hidden="true" /> : <Moon className="w-[18px] h-[18px]" aria-hidden="true" />}
          {!narrow && <span>{theme === 'dark' ? 'Light theme' : 'Dark theme'}</span>}
        </button>
        {!isDrawer && (
          <button
            type="button"
            onClick={onToggleCollapsed}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            aria-pressed={collapsed}
            title={narrow ? 'Expand sidebar' : undefined}
            className={cx(
              'flex items-center gap-3 rounded-xl text-sm font-medium text-muted hover:bg-surface-2 hover:text-fg cursor-pointer',
              narrow ? 'h-10 w-10 justify-center mx-auto' : 'h-10 px-3 w-full'
            )}
          >
            {collapsed ? <ChevronsRight className="w-[18px] h-[18px]" aria-hidden="true" /> : <ChevronsLeft className="w-[18px] h-[18px]" aria-hidden="true" />}
            {!narrow && <span>Collapse</span>}
          </button>
        )}

        <DropdownMenu
          label="Account"
          align="left"
          placement="top"
          items={[
            { id: 'password', label: 'Change password', icon: KeyRound, onSelect: onChangePassword },
            { id: 'logout', label: 'Log out', icon: LogOut, onSelect: onLogout, tone: 'danger' },
          ]}
          trigger={(props) => (
            <button
              {...props}
              type="button"
              aria-label={`Account menu for ${user?.fullName || user?.username}`}
              className={cx(
                'mt-2 flex items-center gap-3 rounded-xl hover:bg-surface-2 cursor-pointer text-left',
                narrow ? 'h-11 w-11 justify-center mx-auto' : 'w-full p-2'
              )}
            >
              <Avatar name={user?.fullName || user?.username || ''} />
              {!narrow && (
                <>
                  <span className="min-w-0 flex-1 leading-tight">
                    <span className="block text-sm font-semibold text-fg truncate">{user?.fullName || user?.username}</span>
                    <span className="block text-xs text-muted truncate">{roleLabel(user)}</span>
                  </span>
                  <MoreVertical className="w-4 h-4 text-subtle" aria-hidden="true" />
                </>
              )}
            </button>
          )}
        />
      </div>
    </div>
  );
}
