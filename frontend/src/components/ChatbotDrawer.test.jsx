import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ChatbotDrawer, { QUICK_PROMPTS } from './ChatbotDrawer';
import { chatApi } from '../api/client';

vi.mock('../api/client', async (importOriginal) => {
  const actual = await importOriginal();
  return { ...actual, chatApi: { query: vi.fn() } };
});

beforeEach(() => {
  chatApi.query.mockReset();
});

const open = (props = {}) =>
  render(<ChatbotDrawer isOpen onClose={vi.fn()} onSelectTx={vi.fn()} {...props} />);

describe('ChatbotDrawer (operations assistant)', () => {
  it('renders nothing while closed', () => {
    render(<ChatbotDrawer isOpen={false} onClose={vi.fn()} />);
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('is a labelled dialog with a greeting and generic suggested questions only', () => {
    open();
    const dialog = screen.getByRole('dialog', { name: 'Operations assistant' });
    expect(within(dialog).getByRole('log', { name: 'Conversation' })).toHaveTextContent(/operations assistant/i);
    for (const prompt of QUICK_PROMPTS) {
      expect(prompt).not.toMatch(/TX-|FT\d/);
    }
  });

  it('sends the typed question and renders the reply', async () => {
    chatApi.query.mockResolvedValue({ data: { reply: 'All 4 nodes are **ONLINE**', type: 'SERVERS_STATUS' } });
    const user = userEvent.setup();
    open();
    const send = screen.getByRole('button', { name: 'Send message' });
    expect(send).toBeDisabled();
    await user.type(screen.getByPlaceholderText(/ask about servers/i), 'show server status');
    await user.click(send);
    expect(chatApi.query).toHaveBeenCalledWith('show server status');
    expect(await screen.findByText('ONLINE')).toBeInTheDocument();
  });

  it('suggested question chips send their text', async () => {
    chatApi.query.mockResolvedValue({ data: { reply: 'ok' } });
    const user = userEvent.setup();
    open();
    await user.click(screen.getByRole('button', { name: 'Show recent errors' }));
    expect(chatApi.query).toHaveBeenCalledWith('Show recent errors');
  });

  it('security: replies are rendered as text, never as HTML', async () => {
    chatApi.query.mockResolvedValue({ data: { reply: '<img src=x onerror="window.__chatPwned=1"> <script>bad()</script>' } });
    const user = userEvent.setup();
    const { container } = open();
    await user.type(screen.getByPlaceholderText(/ask about servers/i), 'hi{enter}');
    await screen.findByText(/<img src=x/);
    expect(container.ownerDocument.querySelector('img[src="x"]')).toBeNull();
    expect(container.ownerDocument.querySelector('[role="log"] script')).toBeNull();
    expect(window.__chatPwned).toBeUndefined();
  });

  it('transaction ids in replies open the trace', async () => {
    chatApi.query.mockResolvedValue({ data: { reply: 'Trace for TX-NIB-10001 is SUCCESS' } });
    const onSelectTx = vi.fn();
    const user = userEvent.setup();
    open({ onSelectTx });
    await user.type(screen.getByPlaceholderText(/ask about servers/i), 'trace TX-NIB-10001{enter}');
    await user.click(await screen.findByRole('button', { name: 'Open trace TX-NIB-10001' }));
    expect(onSelectTx).toHaveBeenCalledWith('TX-NIB-10001');
  });

  it('a backend error is shown in the conversation instead of crashing', async () => {
    chatApi.query.mockImplementation(async () => {
      throw { response: { status: 403, data: { message: 'You do not have permission to perform this action' } } };
    });
    const user = userEvent.setup();
    open();
    await user.type(screen.getByPlaceholderText(/ask about servers/i), 'help{enter}');
    expect(await screen.findByText(/do not have permission/i)).toBeInTheDocument();
  });

  it('Escape closes the drawer', async () => {
    const onClose = vi.fn();
    const user = userEvent.setup();
    open({ onClose });
    await user.keyboard('{Escape}');
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });
});

describe('ChatbotDrawer — Phase 2 reply types', () => {
  it('offers the new generic prompts', () => {
    open();
    const list = screen.getByRole('list', { name: 'Suggested questions' });
    expect(within(list).getByRole('button', { name: 'Explain code 51' })).toBeInTheDocument();
    expect(within(list).getByRole('button', { name: 'Show open incidents' })).toBeInTheDocument();
  });

  it('renders a CODE_EXPLANATION definition card from structured data', async () => {
    chatApi.query.mockResolvedValue({
      data: {
        type: 'CODE_EXPLANATION',
        reply: 'ISO 8583 response code **51** means insufficient funds.',
        data: { code: '51', scheme: 'ISO 8583', meaning: 'Insufficient funds', action: 'Ask the customer to top up or use another account.' },
      },
    });
    const user = userEvent.setup();
    open();
    await user.click(screen.getByRole('button', { name: 'Explain code 51' }));
    expect(chatApi.query).toHaveBeenCalledWith('Explain code 51');
    const card = await screen.findByLabelText('Code 51 explanation');
    expect(within(card).getByText('ISO 8583')).toBeInTheDocument();
    expect(within(card).getByText('Insufficient funds')).toBeInTheDocument();
    expect(within(card).getByText(/top up/)).toBeInTheDocument();
  });

  it('a CODE_EXPLANATION without data renders only the reply text', async () => {
    chatApi.query.mockResolvedValue({ data: { type: 'CODE_EXPLANATION', reply: 'Unknown code ZZ.' } });
    const user = userEvent.setup();
    open();
    await user.type(screen.getByPlaceholderText(/ask about servers/i), 'explain code ZZ{enter}');
    expect(await screen.findByText('Unknown code ZZ.')).toBeInTheDocument();
    expect(screen.queryByLabelText(/explanation$/)).toBeNull();
  });

  it('INCIDENTS replies render as text; transaction ids stay clickable, incident ids do not', async () => {
    chatApi.query.mockResolvedValue({
      data: { type: 'INCIDENTS', reply: '2 open incidents:\n- #12 HIGH Settlement stalled (TX-NIB-77)\n- #13 CRITICAL EthSwitch timeouts' },
    });
    const onSelectTx = vi.fn();
    const user = userEvent.setup();
    open({ onSelectTx });
    await user.click(screen.getByRole('button', { name: 'Show open incidents' }));
    expect(await screen.findByText(/2 open incidents/)).toBeInTheDocument();
    expect(screen.getByText(/EthSwitch timeouts/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Open trace TX-NIB-77' }));
    expect(onSelectTx).toHaveBeenCalledWith('TX-NIB-77');
    expect(screen.queryByRole('button', { name: /#12/ })).toBeNull();
  });
});
