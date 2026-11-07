import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, act, fireEvent } from '@testing-library/react';
import { ToastProvider, useToast } from './Toast';

function Trigger({ variant, message }) {
  const toast = useToast();
  return <button onClick={() => toast[variant](message)}>fire</button>;
}

afterEach(() => { vi.useRealTimers(); });

describe('Toast system', () => {
  it('announces messages in a polite live region with the right variant', () => {
    render(<ToastProvider><Trigger variant="error" message="Upload failed: disk full" /></ToastProvider>);
    fireEvent.click(screen.getByText('fire'));
    const region = screen.getByRole('status', { name: 'Notifications' });
    expect(region).toHaveAttribute('aria-live', 'polite');
    const toast = screen.getByText('Upload failed: disk full');
    expect(toast.closest('[data-variant]')).toHaveAttribute('data-variant', 'error');
  });

  it('success toasts auto-dismiss', () => {
    vi.useFakeTimers();
    render(<ToastProvider duration={1000}><Trigger variant="success" message="Saved" /></ToastProvider>);
    fireEvent.click(screen.getByText('fire'));
    expect(screen.getByText('Saved')).toBeInTheDocument();
    act(() => { vi.advanceTimersByTime(1001); });
    expect(screen.queryByText('Saved')).toBeNull();
  });

  it('can be dismissed manually', () => {
    render(<ToastProvider><Trigger variant="info" message="FYI" /></ToastProvider>);
    fireEvent.click(screen.getByText('fire'));
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss notification' }));
    expect(screen.queryByText('FYI')).toBeNull();
  });

  it('renders message text, never HTML', () => {
    const { container } = render(<ToastProvider><Trigger variant="error" message={'<img src=x onerror=alert(1)>'} /></ToastProvider>);
    fireEvent.click(screen.getByText('fire'));
    expect(container.ownerDocument.querySelector('img[src="x"]')).toBeNull();
    expect(screen.getByText('<img src=x onerror=alert(1)>')).toBeInTheDocument();
  });

  it('keeps at most 5 toasts on screen', () => {
    render(<ToastProvider><Trigger variant="info" message="msg" /></ToastProvider>);
    for (let i = 0; i < 8; i++) fireEvent.click(screen.getByText('fire'));
    expect(screen.getAllByText('msg')).toHaveLength(5);
  });

  it('useToast outside a provider is a safe no-op (never window.alert)', () => {
    render(<Trigger variant="error" message="x" />);
    expect(() => fireEvent.click(screen.getByText('fire'))).not.toThrow();
  });
});
