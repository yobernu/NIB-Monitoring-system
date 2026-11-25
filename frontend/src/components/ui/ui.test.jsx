import React from 'react';
import { describe, it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Button, IconButton, Switch, SegmentedControl, Tabs, Pagination, DropdownMenu, Field, Input, StatusBadge, LevelBadge, StatCard, Table, TBody, TR, TD, THead, TH } from './index';
import { Bell } from 'lucide-react';
import Modal from '../Modal';
import { getThemePreference, setThemePreference, getSidebarCollapsed, setSidebarCollapsed } from '../../state/preferences';

describe('Button', () => {
  it('primary by default, clickable', async () => {
    const onClick = vi.fn();
    render(<Button onClick={onClick}>Save</Button>);
    const btn = screen.getByRole('button', { name: 'Save' });
    expect(btn.className).toContain('bg-primary');
    expect(btn).toHaveAttribute('type', 'button');
    await userEvent.click(btn);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('loading disables the button and sets aria-busy', async () => {
    const onClick = vi.fn();
    render(<Button loading onClick={onClick}>Save</Button>);
    const btn = screen.getByRole('button', { name: 'Save' });
    expect(btn).toBeDisabled();
    expect(btn).toHaveAttribute('aria-busy', 'true');
    await userEvent.click(btn);
    expect(onClick).not.toHaveBeenCalled();
  });

  it('IconButton requires and exposes a label, and shows a badge', () => {
    render(<IconButton icon={Bell} label="Alerts" badge={120} />);
    expect(screen.getByRole('button', { name: 'Alerts' })).toHaveTextContent('99+');
  });
});

describe('form controls', () => {
  it('Field links its label to the control', () => {
    render(<Field label="Username">{(id) => <Input id={id} />}</Field>);
    expect(screen.getByLabelText('Username')).toBeInTheDocument();
  });

  it('Switch is a labelled switch that reports changes', async () => {
    const onChange = vi.fn();
    render(<Switch checked={false} onChange={onChange} label="Business only" />);
    const sw = screen.getByRole('switch', { name: 'Business only' });
    await userEvent.click(sw);
    expect(onChange).toHaveBeenCalledWith(true);
  });

  it('SegmentedControl behaves as a radio group', async () => {
    const onChange = vi.fn();
    render(<SegmentedControl label="Mode" value="ALL" onChange={onChange} options={[{ value: 'ALL', label: 'All' }, { value: 'ONLINE', label: 'Online' }]} />);
    expect(screen.getByRole('radiogroup', { name: 'Mode' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'All' })).toBeChecked();
    await userEvent.click(screen.getByRole('radio', { name: 'Online' }));
    expect(onChange).toHaveBeenCalledWith('ONLINE');
  });

  it('Tabs expose aria-selected', async () => {
    const onChange = vi.fn();
    render(<Tabs label="Sections" value="a" onChange={onChange} tabs={[{ id: 'a', label: 'Staff' }, { id: 'b', label: 'Roles', count: 4 }]} />);
    expect(screen.getByRole('tab', { name: 'Staff' })).toHaveAttribute('aria-selected', 'true');
    await userEvent.click(screen.getByRole('tab', { name: /Roles/ }));
    expect(onChange).toHaveBeenCalledWith('b');
  });
});

describe('Pagination', () => {
  it('shows the range, numbered pages and disables bounds', async () => {
    const onPageChange = vi.fn();
    render(<Pagination page={0} totalPages={10} totalItems={195} pageSize={20} onPageChange={onPageChange} itemLabel="logs" />);
    expect(screen.getByText(/1–20/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Page 1' })).toHaveAttribute('aria-current', 'page');
    await userEvent.click(screen.getByRole('button', { name: 'Page 10' }));
    expect(onPageChange).toHaveBeenCalledWith(9);
    await userEvent.click(screen.getByRole('button', { name: 'Next' }));
    expect(onPageChange).toHaveBeenCalledWith(1);
  });
});

describe('DropdownMenu', () => {
  it('opens, supports arrow keys, selects and closes with Escape returning focus', async () => {
    const user = userEvent.setup();
    const onA = vi.fn();
    render(
      <DropdownMenu
        label="Account"
        items={[{ id: 'a', label: 'First', onSelect: onA }, { id: 'b', label: 'Second', onSelect: vi.fn() }]}
        trigger={(p) => <button {...p}>Open menu</button>}
      />
    );
    const trigger = screen.getByRole('button', { name: 'Open menu' });
    await user.click(trigger);
    expect(trigger).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('menuitem', { name: 'First' })).toHaveFocus();
    await user.keyboard('{ArrowDown}');
    expect(screen.getByRole('menuitem', { name: 'Second' })).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('menu')).toBeNull();
    expect(trigger).toHaveFocus();
    await user.click(trigger);
    await user.click(screen.getByRole('menuitem', { name: 'First' }));
    expect(onA).toHaveBeenCalled();
  });
});

describe('badges & stat card', () => {
  it('maps statuses and levels to readable labels', () => {
    render(<div><StatusBadge status="in_progress" /><LevelBadge level="warn" /></div>);
    expect(screen.getByText('IN PROGRESS')).toBeInTheDocument();
    expect(screen.getByText('WARN')).toBeInTheDocument();
  });

  it('StatCard renders label and value', () => {
    render(<StatCard label="Total logs" value="1,204" />);
    expect(screen.getByText('Total logs')).toBeInTheDocument();
    expect(screen.getByText('1,204')).toBeInTheDocument();
  });
});

describe('preferences', () => {
  it('stores only valid theme values and the sidebar flag', () => {
    expect(getThemePreference()).toBe('system');
    setThemePreference('dark');
    expect(getThemePreference()).toBe('dark');
    setThemePreference('<script>');
    expect(getThemePreference()).toBe('dark');
    setSidebarCollapsed(true);
    expect(getSidebarCollapsed()).toBe(true);
    expect(Object.keys(localStorage).sort()).toEqual(['nib_pref_sidebar_collapsed', 'nib_pref_theme']);
  });
});

describe('Modal + DropdownMenu (Escape)', () => {
  it('Escape on an open menu inside a dialog closes only the menu; the next Escape closes the dialog', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <Modal title="Edit node" onClose={onClose}>
        <DropdownMenu label="Actions" items={[{ id: 'a', label: 'First', onSelect: vi.fn() }]} trigger={(p) => <button {...p}>More</button>} />
      </Modal>
    );
    const trigger = screen.getByRole('button', { name: 'More' });
    await user.click(trigger);
    expect(screen.getByRole('menuitem', { name: 'First' })).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('menuitem', { name: 'First' })).toBeNull();
    expect(onClose).not.toHaveBeenCalled();
    expect(trigger).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('with two dialogs open, Escape closes only the one holding focus', async () => {
    const user = userEvent.setup();
    const outer = vi.fn();
    const inner = vi.fn();
    render(
      <>
        <Modal title="Outer" onClose={outer}><button type="button">outer button</button></Modal>
        <Modal title="Inner" onClose={inner}><button type="button">inner button</button></Modal>
      </>
    );
    screen.getByRole('button', { name: 'inner button' }).focus();
    await user.keyboard('{Escape}');
    expect(inner).toHaveBeenCalledTimes(1);
    expect(outer).not.toHaveBeenCalled();
  });
});

describe('Modal focus trap', () => {
  it('Tab and Shift+Tab wrap inside the dialog; focus returns to the trigger on close', async () => {
    const user = userEvent.setup();
    function Host() {
      const [open, setOpen] = React.useState(false);
      return (
        <>
          <button type="button" onClick={() => setOpen(true)}>Open dialog</button>
          {open && (
            <Modal title="Trap" onClose={() => setOpen(false)}>
              <input aria-label="First field" />
              <button type="button">Middle</button>
              <button type="button" onClick={() => setOpen(false)}>Done</button>
            </Modal>
          )}
        </>
      );
    }
    render(<Host />);
    const opener = screen.getByRole('button', { name: 'Open dialog' });
    await user.click(opener);
    const first = screen.getByLabelText('First field');
    expect(first).toHaveFocus();
    await user.keyboard('{Shift>}{Tab}{/Shift}');
    expect(screen.getByRole('button', { name: /close/i }).matches(':focus') || screen.getByRole('button', { name: 'Done' }).matches(':focus')).toBe(true);
    const focusables = Array.from(screen.getByRole('dialog').querySelectorAll('button, input'));
    focusables.at(-1).focus();
    await user.tab();
    expect(focusables[0]).toHaveFocus();
    await user.click(screen.getByRole('button', { name: 'Done' }));
    expect(opener).toHaveFocus();
  });
});

describe('Table rows', () => {
  it('interactive rows are focusable and activate with Enter and Space', async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(
      <Table caption="Rows">
        <THead><tr><TH>Name</TH></tr></THead>
        <TBody><TR onClick={onClick} label="Open row one"><TD>one</TD></TR></TBody>
      </Table>
    );
    const row = screen.getByRole('row', { name: 'Open row one' });
    row.focus();
    await user.keyboard('{Enter}');
    await user.keyboard(' ');
    expect(onClick).toHaveBeenCalledTimes(2);
  });
});
