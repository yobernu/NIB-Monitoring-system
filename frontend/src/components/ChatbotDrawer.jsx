import React, { useState, useRef, useEffect } from 'react';
import { X, Send, Bot, User, Sparkles, Layers, RefreshCw } from 'lucide-react';
import { chatApi } from '../api/client';

export default function ChatbotDrawer({ isOpen, onClose, onSelectTx }) {
  const [messages, setMessages] = useState([
    {
      sender: 'bot',
      text: "👋 Hello! I am the **Nib Bank Log & Transaction Assistant**. You can ask me to trace transactions, diagnose server health, or summarize recent errors. What would you like to inspect?",
      time: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    }
  ]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const messagesEndRef = useRef(null);

  const quickPrompts = [
    "Trace FT26209L6VB6",
    "Show server status",
    "Show recent errors",
    "Give me dashboard stats"
  ];

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    if (isOpen) {
      scrollToBottom();
    }
  }, [messages, isOpen]);

  const handleSend = async (queryText) => {
    const q = (queryText || input).trim();
    if (!q) return;

    const userMsg = {
      sender: 'user',
      text: q,
      time: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    };

    setMessages(prev => [...prev, userMsg]);
    setInput('');
    setLoading(true);

    try {
      const res = await chatApi.query(q);
      const botMsg = {
        sender: 'bot',
        text: res.data.reply,
        type: res.data.type,
        data: res.data.data,
        time: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
      };
      setMessages(prev => [...prev, botMsg]);
    } catch (err) {
      setMessages(prev => [
        ...prev,
        {
          sender: 'bot',
          text: "⚠️ Sorry, I encountered an issue connecting to the chat query service. Please check your backend connection.",
          time: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
        }
      ]);
    } finally {
      setLoading(false);
    }
  };

  if (!isOpen) return null;

  return (
    <div className="fixed inset-y-0 right-0 z-50 w-full max-w-md bg-[#120E0D]/95 backdrop-blur-xl border-l border-[#D4AF37]/30 shadow-2xl flex flex-col animate-slideLeft">
      
      {/* Drawer Header */}
      <div className="p-4 border-b border-[#D4AF37]/25 bg-[#1A1210] flex items-center justify-between">
        <div className="flex items-center space-x-2.5">
          <div className="w-8 h-8 rounded-full bg-gradient-to-br from-amber-400 via-yellow-500 to-amber-600 flex items-center justify-center text-[#0D0A09] shadow-[0_0_12px_rgba(212,175,55,0.4)]">
            <Bot className="w-4 h-4 text-[#0D0A09]" />
          </div>
          <div>
            <h3 className="font-bold text-sm text-white flex items-center space-x-1.5">
              <span>Nib AI Assistant</span>
              <span className="text-[10px] px-1.5 py-0.2 rounded-full bg-[#D4AF37]/20 text-[#FDE047] border border-[#D4AF37]/40 font-mono font-semibold">
                v1.0
              </span>
            </h3>
            <p className="text-[11px] text-[#A89F9E] flex items-center space-x-1">
              <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
              <span>Online • Operational Query Engine</span>
            </p>
          </div>
        </div>

        <button
          onClick={onClose}
          className="p-1.5 rounded-full text-[#A89F9E] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
        >
          <X className="w-5 h-5" />
        </button>
      </div>

      {/* Quick Prompts Row */}
      <div className="px-4 py-2.5 bg-[#120E0D] border-b border-[#D4AF37]/20 flex items-center space-x-1.5 overflow-x-auto text-[11px]">
        <Sparkles className="w-3.5 h-3.5 text-[#FDE047] shrink-0" />
        {quickPrompts.map((prompt, i) => (
          <button
            key={i}
            onClick={() => handleSend(prompt)}
            className="px-2.5 py-1 rounded-full bg-[#1A1210] border border-[#D4AF37]/30 text-stone-200 hover:border-[#FDE047] hover:text-[#FDE047] whitespace-nowrap transition-all shadow-xs font-medium cursor-pointer"
          >
            {prompt}
          </button>
        ))}
      </div>

      {/* Messages Scroll Area */}
      <div className="flex-1 p-4 overflow-y-auto space-y-3.5 bg-[#0D0A09]/90">
        {messages.map((msg, index) => {
          const isUser = msg.sender === 'user';
          return (
            <div
              key={index}
              className={`flex items-start space-x-2.5 ${isUser ? 'flex-row-reverse space-x-reverse' : ''}`}
            >
              <div
                className={`w-7 h-7 rounded-full flex items-center justify-center text-xs shrink-0 ${
                  isUser
                    ? 'bg-gradient-to-br from-amber-400 via-yellow-500 to-amber-600 text-[#0D0A09]'
                    : 'bg-[#1A1210] border border-[#D4AF37]/40 text-[#FDE047]'
                }`}
              >
                {isUser ? <User className="w-4 h-4 text-[#0D0A09]" /> : <Bot className="w-4 h-4 text-[#FDE047]" />}
              </div>

              <div
                className={`max-w-[85%] rounded-2xl p-3.5 text-xs shadow-sm ${
                  isUser
                    ? 'btn-gold-gradient rounded-tr-none text-[#0D0A09] font-medium'
                    : 'bg-[#1A1210] border border-[#D4AF37]/25 text-stone-100 rounded-tl-none honeycomb-card'
                }`}
              >
                <div className="whitespace-pre-line leading-relaxed font-sans">{msg.text}</div>

                {/* If bot returned a trace reference */}
                {msg.type === 'TRACE' && msg.data?.traceId && (
                  <button
                    onClick={() => onSelectTx(msg.data.traceId)}
                    className="mt-2.5 px-3 py-1.5 rounded-full btn-gold-gradient font-black text-[11px] flex items-center space-x-1.5 transition-all shadow-md cursor-pointer"
                  >
                    <Layers className="w-3.5 h-3.5 text-[#0D0A09]" />
                    <span>View Interactive Multi-Hop Trace ({msg.data.traceId})</span>
                  </button>
                )}

                <div
                  className={`text-[9px] mt-1 text-right ${
                    isUser ? 'text-[#0D0A09]/70' : 'text-[#A89F9E]'
                  }`}
                >
                  {msg.time}
                </div>
              </div>
            </div>
          );
        })}

        {loading && (
          <div className="flex items-center space-x-2 text-[#A89F9E] text-xs py-2 px-3 bg-[#1A1210] rounded-2xl border border-[#D4AF37]/20 w-max shadow-sm">
            <div className="w-3.5 h-3.5 border-2 border-[#D4AF37] border-t-transparent rounded-full animate-spin"></div>
            <span>Nib Assistant is analyzing telemetry...</span>
          </div>
        )}
        <div ref={messagesEndRef} />
      </div>

      {/* Input Footer */}
      <div className="p-3 border-t border-[#D4AF37]/25 bg-[#120E0D]">
        <form
          onSubmit={(e) => {
            e.preventDefault();
            handleSend();
          }}
          className="flex items-center space-x-2"
        >
          <input
            type="text"
            placeholder="Ask about servers, logs, or transactions..."
            value={input}
            onChange={(e) => setInput(e.target.value)}
            className="flex-1 bg-[#1A1210] border border-[#D4AF37]/30 rounded-full px-4 py-2 text-xs text-white placeholder-[#A89F9E]/50 outline-none focus:border-[#FDE047] focus:ring-1 focus:ring-[#D4AF37]/30 transition-all"
          />
          <button
            type="submit"
            disabled={!input.trim() || loading}
            className="p-2.5 rounded-full btn-gold-gradient disabled:opacity-40 transition-all shadow-sm cursor-pointer"
          >
            <Send className="w-3.5 h-3.5 text-[#0D0A09]" />
          </button>
        </form>
      </div>

    </div>
  );
}
