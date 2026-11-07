import React, { Fragment, useEffect, useRef, useState } from 'react';
import { Bot, Layers, Loader2, Send, Sparkles, User } from 'lucide-react';
import Modal from './Modal';
import { Button, IconButton, Input, cx } from './ui';
import { chatApi, getErrorMessage } from '../api/client';

/** Generic prompts only — never a real transaction id or customer data. */
export const QUICK_PROMPTS = Object.freeze([
  'Show server status',
  'Show recent errors',
  'Show open incidents',
  'Explain code 51',
  'Give me dashboard stats',
  'Help',
]);

/** Transaction references the backend understands (TX-... ids and T24 FT references). */
const TX_SPLIT = /\b(TX-[A-Za-z0-9_-]+|FT[0-9][0-9A-Z]{5,})\b/;

const now = () => new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });

const GREETING = {
  sender: 'bot',
  text: "Hello! I'm the Nib operations assistant. Ask me to **trace a transaction** (e.g. \"trace TX-…\"), check **server status** or summarize **recent errors**.",
};

/** Turns transaction ids into buttons that open the trace (text only — never HTML). */
function linkify(text, onSelectTx, keyBase) {
  if (!onSelectTx) return text;
  const parts = text.split(TX_SPLIT);
  if (parts.length === 1) return text;
  return parts.map((part, i) =>
    i % 2 === 1 ? (
      <button
        key={`${keyBase}-tx-${i}`}
        type="button"
        onClick={() => onSelectTx(part)}
        aria-label={`Open trace ${part}`}
        className="font-mono text-primary underline underline-offset-2 hover:no-underline cursor-pointer"
      >
        {part}
      </button>
    ) : (
      <Fragment key={`${keyBase}-t-${i}`}>{part}</Fragment>
    )
  );
}

/** Minimal Markdown-ish inline formatting (**bold**, `code`) rendered as React text nodes. */
function Inline({ text, onSelectTx }) {
  return text.split(/(\*\*[^*]+\*\*|`[^`]+`)/g).map((seg, i) => {
    if (!seg) return null;
    if (seg.length > 4 && seg.startsWith('**') && seg.endsWith('**')) {
      return <strong key={i} className="font-semibold text-fg">{linkify(seg.slice(2, -2), onSelectTx, i)}</strong>;
    }
    if (seg.length > 2 && seg.startsWith('`') && seg.endsWith('`')) {
      return <code key={i} className="font-mono text-xs rounded bg-surface px-1 py-0.5">{linkify(seg.slice(1, -1), onSelectTx, i)}</code>;
    }
    return <Fragment key={i}>{linkify(seg, onSelectTx, i)}</Fragment>;
  });
}

/** Renders an assistant reply: headings, bullets and simple tables, all as plain text elements. */
function RichText({ text, onSelectTx }) {
  const lines = String(text ?? '').split('\n');
  return lines.map((line, i) => {
    const trimmed = line.trim();
    if (!trimmed) return <div key={i} className="h-1.5" aria-hidden="true" />;
    if (/^#{1,6}\s/.test(trimmed)) {
      return (
        <p key={i} className="font-semibold text-fg">
          <Inline text={trimmed.replace(/^#{1,6}\s+/, '')} onSelectTx={onSelectTx} />
        </p>
      );
    }
    if (/^\|[\s:|-]+\|$/.test(trimmed)) return null; // table separator row
    if (trimmed.startsWith('|')) {
      const cells = trimmed.split('|').slice(1, -1).map((c) => c.trim());
      return (
        <p key={i} className="font-mono text-xs break-words">
          <Inline text={cells.join('  ·  ')} onSelectTx={onSelectTx} />
        </p>
      );
    }
    if (/^[-*]\s/.test(trimmed)) {
      return (
        <p key={i} className="flex gap-2">
          <span aria-hidden="true" className="text-subtle">•</span>
          <span className="min-w-0 break-words">
            <Inline text={trimmed.slice(2)} onSelectTx={onSelectTx} />
          </span>
        </p>
      );
    }
    return (
      <p key={i} className="break-words">
        <Inline text={line} onSelectTx={onSelectTx} />
      </p>
    );
  });
}

/**
 * Structured part of a CODE_EXPLANATION reply: `{ code, scheme, meaning, action }` (or a list of them).
 * Rendered as plain text definitions — never HTML.
 */
function CodeExplanation({ data }) {
  const items = (Array.isArray(data) ? data : [data]).filter((d) => d && typeof d === 'object' && (d.code || d.meaning));
  if (items.length === 0) return null;
  return (
    <div className="mt-2.5 space-y-2">
      {items.map((d, i) => (
        <dl key={`${d.code}-${i}`} aria-label={`Code ${d.code ?? ''} explanation`} className="rounded-xl border border-line bg-surface px-3 py-2.5 text-xs grid grid-cols-[auto,1fr] gap-x-3 gap-y-1">
          {d.code != null && (
            <>
              <dt className="text-muted">Code</dt>
              <dd className="font-mono font-semibold text-fg">{String(d.code)}</dd>
            </>
          )}
          {d.scheme && (
            <>
              <dt className="text-muted">Scheme</dt>
              <dd className="text-fg">{String(d.scheme)}</dd>
            </>
          )}
          {d.meaning && (
            <>
              <dt className="text-muted">Meaning</dt>
              <dd className="text-fg">{String(d.meaning)}</dd>
            </>
          )}
          {d.action && (
            <>
              <dt className="text-muted">Action</dt>
              <dd className="text-fg">{String(d.action)}</dd>
            </>
          )}
        </dl>
      ))}
    </div>
  );
}

export default function ChatbotDrawer({ isOpen, onClose, onSelectTx }) {
  const [messages, setMessages] = useState(() => [{ ...GREETING, time: now() }]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const messagesEndRef = useRef(null);

  useEffect(() => {
    if (isOpen) {
      messagesEndRef.current?.scrollIntoView?.({ behavior: 'smooth', block: 'end' });
    }
  }, [messages, isOpen]);

  const handleSend = async (queryText) => {
    const q = (queryText ?? input).trim();
    if (!q || loading) return;

    setMessages((prev) => [...prev, { sender: 'user', text: q, time: now() }]);
    setInput('');
    setLoading(true);

    try {
      const res = await chatApi.query(q);
      setMessages((prev) => [
        ...prev,
        { sender: 'bot', text: res?.data?.reply ?? '', type: res?.data?.type, data: res?.data?.data, time: now() },
      ]);
    } catch (err) {
      setMessages((prev) => [
        ...prev,
        { sender: 'bot', error: true, text: 'Sorry, the assistant could not answer right now. ' + getErrorMessage(err), time: now() },
      ]);
    } finally {
      setLoading(false);
    }
  };

  if (!isOpen) return null;

  const traceIdOf = (msg) => {
    if (msg.type === 'TRANSACTION_TRACE' && msg.data?.transactionId) return msg.data.transactionId;
    if (msg.type === 'TRACE' && msg.data?.traceId) return msg.data.traceId;
    return null;
  };

  return (
    <Modal
      variant="sheet"
      maxWidth="max-w-md"
      title="Operations assistant"
      onClose={onClose}
      icon={
        <span className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-primary text-primary-fg shrink-0">
          <Bot className="w-4 h-4" aria-hidden="true" />
        </span>
      }
      footer={
        <form
          className="flex w-full items-center gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            handleSend();
          }}
        >
          <label htmlFor="assistant-input" className="sr-only">Message</label>
          <Input
            id="assistant-input"
            type="text"
            autoComplete="off"
            maxLength={500}
            placeholder="Ask about servers, logs, or transactions..."
            value={input}
            onChange={(e) => setInput(e.target.value)}
            className="flex-1"
          />
          <IconButton type="submit" icon={Send} label="Send message" variant="primary" disabled={!input.trim() || loading} />
        </form>
      }
    >
      <div className="space-y-4">
        <div>
          <p className="flex items-center gap-1.5 text-xs font-medium text-muted mb-2">
            <Sparkles className="w-3.5 h-3.5 text-accent" aria-hidden="true" />
            Suggestions
          </p>
          <ul className="flex flex-wrap gap-2" aria-label="Suggested questions">
            {QUICK_PROMPTS.map((prompt) => (
              <li key={prompt}>
                <button
                  type="button"
                  onClick={() => handleSend(prompt)}
                  disabled={loading}
                  className="rounded-full border border-line-strong bg-surface px-3 py-1 text-xs font-medium text-fg hover:border-primary hover:text-primary disabled:opacity-50 cursor-pointer"
                >
                  {prompt}
                </button>
              </li>
            ))}
          </ul>
        </div>

        <div role="log" aria-live="polite" aria-label="Conversation" className="space-y-3">
          {messages.map((msg, index) => {
            const isUser = msg.sender === 'user';
            const traceId = isUser ? null : traceIdOf(msg);
            return (
              <div key={index} className={cx('flex items-start gap-2.5', isUser && 'flex-row-reverse')}>
                <span
                  aria-hidden="true"
                  className={cx(
                    'inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full',
                    isUser ? 'bg-primary text-primary-fg' : 'bg-surface-2 text-primary border border-line'
                  )}
                >
                  {isUser ? <User className="w-3.5 h-3.5" /> : <Bot className="w-3.5 h-3.5" />}
                </span>
                <div
                  className={cx(
                    'max-w-[85%] rounded-2xl px-3.5 py-2.5 text-sm leading-relaxed',
                    isUser ? 'bg-primary-soft text-fg rounded-tr-md' : 'bg-surface-2 text-fg rounded-tl-md',
                    msg.error && 'bg-danger-soft text-danger'
                  )}
                >
                  <span className="sr-only">{isUser ? 'You said:' : 'Assistant:'}</span>
                  {isUser ? <p className="whitespace-pre-wrap break-words">{msg.text}</p> : <div className="space-y-1"><RichText text={msg.text} onSelectTx={onSelectTx} /></div>}
                  {!isUser && msg.type === 'CODE_EXPLANATION' && msg.data && <CodeExplanation data={msg.data} />}
                  {traceId && onSelectTx && (
                    <Button size="xs" variant="soft" icon={Layers} className="mt-2.5" onClick={() => onSelectTx(traceId)}>
                      Open interactive trace
                    </Button>
                  )}
                  <div className={cx('mt-1 text-[11px] text-subtle', isUser && 'text-right')}>{msg.time}</div>
                </div>
              </div>
            );
          })}

          {loading && (
            <div className="flex items-center gap-2 text-sm text-muted">
              <Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />
              <span>Assistant is analyzing telemetry…</span>
            </div>
          )}
          <div ref={messagesEndRef} />
        </div>
      </div>
    </Modal>
  );
}
