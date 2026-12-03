// src/components/common/AiChatBox.jsx
import { useState, useRef, useEffect } from "react";
import { Link } from "react-router-dom";
import { API_BASE_URL } from "../../utils/apiBase";

// --- ICONS ---
const RobotIcon = ({ className }) => (
  <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" strokeWidth={1.5} stroke="currentColor" className={className}>
    <path strokeLinecap="round" strokeLinejoin="round" d="M15.59 14.37a6 6 0 0 1-5.58-5.58m-5.59 5.58a6 6 0 0 1 5.58-5.58m5.59 5.58v3.128a2.25 2.25 0 0 1-1.789 2.197L12 21l-1.801-1.435a2.25 2.25 0 0 1-1.79-2.2V14.37m5.59-5.58a6 6 0 0 0-5.59-5.58m5.59 5.58h3.128a2.25 2.25 0 0 0 2.197-1.789l1.435-5.801-5.801-1.435a2.25 2.25 0 0 0-2.2 1.79H10" />
  </svg>
);

const SendIcon = ({ className }) => (
  <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" className={className}>
    <path d="M3.478 2.404a.75.75 0 0 0-.926.941l2.432 7.905H13.5a.75.75 0 0 1 0 1.5H4.984l-2.432 7.905a.75.75 0 0 0 .926.94 60.519 60.519 0 0 0 18.445-8.986.75.75 0 0 0 0-1.218A60.517 60.517 0 0 0 3.478 2.404Z" />
  </svg>
);

const XMarkIcon = ({ className }) => (
  <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" strokeWidth={2} stroke="currentColor" className={className}>
    <path strokeLinecap="round" strokeLinejoin="round" d="M6 18 18 6M6 6l12 12" />
  </svg>
);

const API_URL = `${API_BASE_URL}/api/chat`;
const STORAGE_KEY = "ai_chat_messages";
const MAX_LENGTH = 500;
const HISTORY_LIMIT = 10;
const REQUEST_TIMEOUT_MS = 60000;
const WELCOME = {
  id: 1,
  text: "Xin chào! Mình là trợ lý AI của Sweet Bakery. Bạn cần tìm bánh gì hay cần tư vấn không ạ?",
  sender: "bot",
  welcome: true,
};

function loadMessages() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(STORAGE_KEY) || "null");
    if (Array.isArray(saved) && saved.length) return saved;
  } catch {
    /* bỏ qua */
  }
  return [WELCOME];
}

// Định dạng inline: **đậm** và [Tên bánh](ID) -> link tới trang sản phẩm
function renderInline(text, keyPrefix) {
  const regex = /\*\*(.+?)\*\*|\[([^\]]+)\]\(([A-Za-z0-9_-]+)\)/g;
  const parts = [];
  let last = 0;
  let m;
  while ((m = regex.exec(text)) !== null) {
    if (m.index > last) parts.push(text.slice(last, m.index));
    const key = `${keyPrefix}-${m.index}`;
    if (m[1] !== undefined) {
      parts.push(<strong key={key}>{m[1]}</strong>);
    } else {
      parts.push(
        <Link key={key} to={`/product/${m[3]}`} className="font-semibold text-amber-700 underline hover:text-amber-900">
          {m[2]}
        </Link>
      );
    }
    last = regex.lastIndex;
  }
  if (last < text.length) parts.push(text.slice(last));
  return parts;
}

// Định dạng theo dòng: gạch đầu dòng "* " / "- " và xuống dòng
function renderMessageContent(text) {
  const lines = String(text || "").split("\n");
  return lines.map((raw, i) => {
    const line = raw.trimEnd();
    if (!line.trim()) return <div key={i} className="h-2" />;
    const bullet = line.match(/^\s*[*\-•]\s+(.*)$/);
    if (bullet) {
      return (
        <div key={i} className="flex gap-1.5 pl-1">
          <span className="select-none">•</span>
          <span>{renderInline(bullet[1], i)}</span>
        </div>
      );
    }
    return <div key={i}>{renderInline(line, i)}</div>;
  });
}

export default function AiChatBox() {
  const [isOpen, setIsOpen] = useState(false);
  const [messages, setMessages] = useState(loadMessages);
  const [inputText, setInputText] = useState("");
  const [isLoading, setIsLoading] = useState(false);
  const messagesEndRef = useRef(null);

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages, isOpen, isLoading]);

  // Giữ cuộc trò chuyện khi chuyển trang (ví dụ bấm vào link bánh)
  useEffect(() => {
    try {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(messages.slice(-40)));
    } catch {
      /* bỏ qua */
    }
  }, [messages]);

  const sendToBot = async (text, previous) => {
    setIsLoading(true);
    // Lịch sử gửi lên: bỏ lời chào mặc định và các tin lỗi
    const history = previous
      .filter((m) => !m.welcome && !m.error)
      .slice(-HISTORY_LIMIT)
      .map((m) => ({ role: m.sender === "user" ? "user" : "bot", text: m.text }));

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
    try {
      const response = await fetch(API_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ message: text, history }),
        signal: controller.signal,
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok || !data.reply) throw new Error(data.reply || "API Error");
      setMessages((prev) => [...prev, { id: Date.now() + 1, text: data.reply, sender: "bot" }]);
    } catch (error) {
      console.error("Chat error:", error);
      const text =
        error.name === "AbortError"
          ? "Trợ lý phản hồi quá lâu."
          : error.message && error.message !== "API Error" && !error.message.startsWith("Failed to fetch")
            ? error.message
            : "Không kết nối được tới máy chủ.";
      setMessages((prev) => [...prev, { id: Date.now() + 1, text, sender: "bot", error: true, retryOf: text }]);
    } finally {
      clearTimeout(timer);
      setIsLoading(false);
    }
  };

  const handleSendMessage = (e) => {
    e.preventDefault();
    const text = inputText.trim().slice(0, MAX_LENGTH);
    if (!text || isLoading) return;
    const userMsg = { id: Date.now(), text, sender: "user" };
    const previous = messages;
    setMessages((prev) => [...prev, userMsg]);
    setInputText("");
    sendToBot(text, previous);
  };

  // Thử lại câu hỏi gần nhất sau khi lỗi
  const handleRetry = () => {
    if (isLoading) return;
    const lastUserIdx = messages.map((m) => m.sender).lastIndexOf("user");
    if (lastUserIdx < 0) return;
    const text = messages[lastUserIdx].text;
    const previous = messages.slice(0, lastUserIdx);
    setMessages(messages.slice(0, lastUserIdx + 1)); // bỏ tin lỗi
    sendToBot(text, previous);
  };

  const handleClear = () => {
    if (isLoading) return;
    setMessages([WELCOME]);
  };

  const lastMessage = messages[messages.length - 1];

  return (
    // SỬA THÀNH:
<div className="fixed bottom-10 right-24 z-50 flex flex-col items-end gap-2">
      
      {/* 1. Cửa sổ Chat */}
      <div 
        className={`w-80 overflow-hidden rounded-2xl bg-white shadow-2xl ring-1 ring-black/5 transition-all duration-300 origin-bottom-right ${
          isOpen ? "scale-100 opacity-100 translate-y-0" : "scale-95 opacity-0 translate-y-10 pointer-events-none hidden"
        }`}
      >
        {/* Header */}
        <div className="flex items-center justify-between bg-amber-900 px-4 py-3 text-white">
          <div className="flex items-center gap-2">
            <div className="flex h-8 w-8 items-center justify-center rounded-full bg-white/20">
              <RobotIcon className="h-5 w-5" />
            </div>
            <div>
              <h3 className="text-sm font-bold">Trợ lý ảo Sweet Bakery</h3>
              <p className="text-[10px] text-amber-100 flex items-center gap-1">
                <span className="block h-1.5 w-1.5 rounded-full bg-green-400 animate-pulse"></span>
                Đang hoạt động
              </p>
            </div>
          </div>
          <div className="flex items-center gap-1">
            <button
              onClick={handleClear}
              disabled={isLoading}
              title="Bắt đầu cuộc trò chuyện mới"
              className="rounded-full px-2 py-1 text-[11px] hover:bg-white/20 disabled:opacity-50"
            >
              Làm mới
            </button>
            <button onClick={() => setIsOpen(false)} className="rounded-full p-1 hover:bg-white/20">
              <XMarkIcon className="h-5 w-5" />
            </button>
          </div>
        </div>

        {/* Nội dung tin nhắn */}
        <div className="h-96 overflow-y-auto bg-stone-50 p-4">
          <div className="flex flex-col gap-3">
            {messages.map((msg) => (
              <div
                key={msg.id}
                className={`max-w-[85%] break-words rounded-2xl px-3 py-2 text-sm leading-relaxed shadow-sm ${
                  msg.sender === "user"
                    ? "self-end bg-amber-600 text-white rounded-br-none whitespace-pre-wrap"
                    : msg.error
                      ? "self-start bg-red-50 text-red-700 rounded-bl-none border border-red-100"
                      : "self-start bg-white text-stone-700 rounded-bl-none border border-stone-100"
                }`}
              >
                {msg.sender === "user" ? msg.text : renderMessageContent(msg.text)}
                {msg.error && msg === lastMessage && (
                  <button
                    onClick={handleRetry}
                    disabled={isLoading}
                    className="mt-2 block rounded-full bg-red-600 px-3 py-1 text-xs font-medium text-white hover:bg-red-700 disabled:opacity-50"
                  >
                    Thử lại
                  </button>
                )}
              </div>
            ))}
            
            {/* Hiệu ứng đang gõ... */}
            {isLoading && (
              <div className="self-start rounded-2xl rounded-bl-none bg-white px-4 py-3 shadow-sm border border-stone-100">
                <div className="flex gap-1">
                  <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-stone-400 [animation-delay:-0.3s]"></span>
                  <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-stone-400 [animation-delay:-0.15s]"></span>
                  <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-stone-400"></span>
                </div>
              </div>
            )}
            <div ref={messagesEndRef} />
          </div>
        </div>

        {/* Input */}
        <form onSubmit={handleSendMessage} className="border-t border-stone-100 bg-white p-3">
          <div className="flex items-center gap-2 rounded-full bg-stone-100 px-4 py-2">
            <input
              type="text"
              placeholder="Hỏi gì đó về bánh..."
              className="flex-1 bg-transparent text-sm text-stone-700 placeholder-stone-400 focus:outline-none"
              value={inputText}
              maxLength={MAX_LENGTH}
              onChange={(e) => setInputText(e.target.value)}
              disabled={isLoading}
            />
            <button 
                type="submit" 
                disabled={isLoading || !inputText.trim()}
                className="text-amber-700 hover:text-amber-900 disabled:opacity-50 transition-colors"
            >
              <SendIcon className="h-5 w-5" />
            </button>
          </div>
          <div className="mt-2 text-center text-[10px] text-stone-400">
            AI có thể trả lời sai, hãy kiểm tra lại thông tin.
          </div>
        </form>
      </div>

      {/* 2. Nút Bật/Tắt Chat */}
      <button
        onClick={() => setIsOpen(!isOpen)}
        className="group flex h-14 w-14 items-center justify-center rounded-full bg-amber-600 text-white shadow-lg transition-transform hover:scale-110 hover:shadow-xl hover:bg-amber-700 border-2 border-white"
      >
        {isOpen ? (
             <XMarkIcon className="h-7 w-7" />
        ) : (
            <div className="relative">
                <RobotIcon className="h-7 w-7" />
                <span className="absolute -right-1 -top-1 flex h-3 w-3">
                  <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-red-400 opacity-75"></span>
                  <span className="relative inline-flex h-3 w-3 rounded-full bg-red-500"></span>
                </span>
            </div>
        )}
      </button>
    </div>
  );
}