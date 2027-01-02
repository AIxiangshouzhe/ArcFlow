// Core domain logic for 声弧 · ArcFlow Web/PWA:
// KeytermBudgeter, DeepgramStreamingClient, UtteranceAssembler, GlossaryMatcher, LectureExporter

export const NOVA3_TOKEN_BUDGET = 350;
export const NOVA2_MAX_KEYWORDS = 80;
const MAX_QUERY_SEGMENT_CHARS = 3500;

export function estimateTokens(term) {
  const cleaned = (term || "").trim();
  if (!cleaned) return 0;
  const words = cleaned.split(/\s+/).filter(Boolean);
  let total = 0;
  for (const w of words) {
    const subPieces = w.split(/[-_/]/).filter(Boolean).length;
    const lenEstimate = Math.floor((w.length + 3) / 4);
    total += Math.max(1, subPieces, lenEstimate);
  }
  return total;
}

export function selectKeytermBudget(courseTerms, generalTerms, model = "nova-3") {
  const isNova3 = (model || "nova-3").toLowerCase().startsWith("nova-3");
  const enabledPrimary = (courseTerms || [])
    .filter((t) => t.boostInAsr && t.englishTerm?.trim())
    .map((t) => t.englishTerm.trim());
  const enabledGeneral = (generalTerms || [])
    .filter((t) => t.boostInAsr && t.englishTerm?.trim())
    .map((t) => t.englishTerm.trim());

  const seen = new Set();
  const candidates = [];
  for (const t of [...enabledPrimary, ...enabledGeneral]) {
    const k = t.toLowerCase();
    if (!seen.has(k)) {
      seen.add(k);
      candidates.push(t);
    }
  }

  const tokenLimit = isNova3 ? NOVA3_TOKEN_BUDGET : NOVA2_MAX_KEYWORDS;
  const selectedTerms = [];
  let usedTokens = 0;
  let urlChars = 0;

  for (const term of candidates) {
    const cost = isNova3 ? estimateTokens(term) : 1;
    if (cost === 0) continue;
    const encodedLen = encodeURIComponent(term).length + (isNova3 ? 10 : 13);
    if (usedTokens + cost > tokenLimit) continue;
    if (urlChars + encodedLen > MAX_QUERY_SEGMENT_CHARS) continue;
    selectedTerms.push(term);
    usedTokens += cost;
    urlChars += encodedLen;
  }

  return {
    selectedTerms,
    selectedCount: selectedTerms.length,
    totalEnabledCount: candidates.length,
    estimatedTokens: usedTokens,
    tokenLimit,
    isNova3,
  };
}

export function buildDeepgramQueryParams(courseTerms, generalTerms, model = "nova-3") {
  const budget = selectKeytermBudget(courseTerms, generalTerms, model);
  if (budget.isNova3) {
    return budget.selectedTerms.map((t) => ["keyterm", t]);
  }
  return budget.selectedTerms.map((t) => ["keywords", `${t}:2`]);
}

export function buildDeepgramWsUrl({ apiKey, model, endpointingMs, utteranceEndMs, keytermParams }) {
  const url = new URL("wss://api.deepgram.com/v1/listen");
  url.searchParams.set("model", model || "nova-3");
  url.searchParams.set("encoding", "linear16");
  url.searchParams.set("sample_rate", "16000");
  url.searchParams.set("channels", "1");
  url.searchParams.set("language", "en");
  url.searchParams.set("smart_format", "true");
  url.searchParams.set("punctuate", "true");
  url.searchParams.set("interim_results", "true");
  url.searchParams.set("endpointing", String(endpointingMs || 500));
  url.searchParams.set("utterance_end_ms", String(utteranceEndMs || 1200));
  for (const [k, v] of keytermParams || []) {
    url.searchParams.append(k, v);
  }
  return url.toString();
}

function authSubprotocol(rawCredential) {
  const trimmed = (rawCredential || "").trim();
  // JWTs have 3 dot-separated parts -> use 'bearer'; standard Deepgram API Keys -> 'token'
  const isJwt = trimmed.split(".").length === 3 && trimmed.length > 80;
  return [isJwt ? "bearer" : "token", trimmed];
}

export function parseDeepgramMessage(rawJson) {
  try {
    const root = JSON.parse(rawJson);
    const type = root.type;
    if (type === "Results") {
      const alt = root?.channel?.alternatives?.[0];
      return {
        type: "Results",
        transcript: alt?.transcript || "",
        confidence: alt?.confidence ?? 0,
        isFinal: Boolean(root.is_final),
        speechFinal: Boolean(root.speech_final),
        startSec: Number(root.start ?? 0),
        durationSec: Number(root.duration ?? 0),
      };
    }
    if (type === "UtteranceEnd") {
      return { type: "UtteranceEnd", lastWordEndSec: Number(root.last_word_end ?? 0) };
    }
    if (type === "Metadata") {
      return { type: "Metadata", requestId: root.request_id || null };
    }
    if (type === "Error" || root.err_msg || root.error) {
      return {
        type: "Error",
        message: root.description || root.message || root.err_msg || root.error || "Deepgram 未知错误",
        code: root.err_code || null,
      };
    }
    return { type: "Unknown" };
  } catch (err) {
    return { type: "Error", message: `解析 Deepgram 响应失败: ${err.message}` };
  }
}

export async function testDeepgramConnection(apiKey, model = "nova-3") {
  const trimmed = (apiKey || "").trim();
  if (!trimmed) {
    throw new Error("请先填写 Deepgram API Key");
  }
  const url = new URL("wss://api.deepgram.com/v1/listen");
  url.searchParams.set("model", model || "nova-3");
  url.searchParams.set("encoding", "linear16");
  url.searchParams.set("sample_rate", "16000");

  return new Promise((resolve, reject) => {
    let settled = false;
    let ws = null;
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      try { ws?.close(); } catch {}
      reject(new Error("连接超时（请检查网络是否可访问 api.deepgram.com）"));
    }, 10000);

    try {
      ws = new WebSocket(url.toString(), authSubprotocol(trimmed));
    } catch (err) {
      clearTimeout(timer);
      reject(new Error(`创建 WebSocket 失败：${err.message}`));
      return;
    }

    ws.onopen = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      try {
        ws.send(JSON.stringify({ type: "CloseStream" }));
        ws.close(1000, "test");
      } catch {}
      resolve(`连接成功 · 模型 ${model || "nova-3"} 握手正常`);
    };

    ws.onerror = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(new Error("握手失败：请检查 API Key 是否有效、或当前网络能否直连 Deepgram"));
    };

    ws.onclose = (ev) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (ev.code === 1008 || ev.code === 1002 || ev.code === 1006) {
        reject(new Error(`连接被拒绝 (code ${ev.code})：请确认 API Key 有效`));
      } else {
        reject(new Error(`连接已关闭 (code ${ev.code})`));
      }
    };
  });
}

export class DeepgramClient {
  constructor({ onEvent, onStateChange, onReconnectReplay }) {
    this.onEvent = onEvent;
    this.onStateChange = onStateChange;
    this.onReconnectReplay = onReconnectReplay || (() => null);
    this.ws = null;
    this.config = null;
    this.shouldStayConnected = false;
    this.hasConnectedOnce = false;
    this.consecutiveInitialFailures = 0;
    this.reconnectAttempt = 0;
    this.reconnectTimer = null;
    this.keepAliveTimer = null;
    this.lastAudioSentAt = 0;
  }

  connect(config) {
    this.config = config;
    this.shouldStayConnected = true;
    this.hasConnectedOnce = false;
    this.consecutiveInitialFailures = 0;
    this.reconnectAttempt = 0;
    clearTimeout(this.reconnectTimer);
    this._openSocket(false);
    this._startKeepAlive();
  }

  _openSocket(isReconnect) {
    if (this.ws) {
      const old = this.ws;
      this.ws = null;
      try { old.onclose = null; old.close(); } catch {}
    }
    this.onStateChange(isReconnect ? "reconnecting" : "connecting", isReconnect ? "断线重连中…" : "连接中…");

    const url = buildDeepgramWsUrl(this.config);
    let socket;
    try {
      socket = new WebSocket(url, authSubprotocol(this.config.apiKey));
    } catch (err) {
      if (err && err.name === "SyntaxError") {
        this.shouldStayConnected = false;
        clearInterval(this.keepAliveTimer);
        clearTimeout(this.reconnectTimer);
        this.onStateChange("error", "Deepgram API Key 格式无效（请检查是否含空格或特殊字符）");
        return;
      }
      this._scheduleReconnect(err.message);
      return;
    }
    socket.binaryType = "arraybuffer";
    this.ws = socket;

    socket.onopen = () => {
      if (socket !== this.ws) return;
      const reconnecting = this.hasConnectedOnce;
      this.hasConnectedOnce = true;
      this.consecutiveInitialFailures = 0;
      this.reconnectAttempt = 0;
      this.lastAudioSentAt = Date.now();
      this.onStateChange("connected", "Deepgram 在线");
      const replay = this.onReconnectReplay(reconnecting);
      if (replay && replay.byteLength > 0) {
        this._sendChunked(socket, replay);
      }
    };

    socket.onmessage = (ev) => {
      if (socket !== this.ws || typeof ev.data !== "string") return;
      const event = parseDeepgramMessage(ev.data);
      if (event.type === "Error") {
        this.onStateChange("error", event.message);
      }
      this.onEvent(event);
    };

    socket.onerror = () => {
      // onclose handles retry
    };

    socket.onclose = (ev) => {
      if (socket !== this.ws) return;
      if (this.shouldStayConnected) {
        if (ev.code === 1008) {
          this.shouldStayConnected = false;
          clearInterval(this.keepAliveTimer);
          clearTimeout(this.reconnectTimer);
          this.onStateChange("error", "Deepgram API Key 无效或无权限");
          return;
        }
        if (!this.hasConnectedOnce) {
          this.consecutiveInitialFailures++;
          if (this.consecutiveInitialFailures >= 3) {
            this.shouldStayConnected = false;
            clearInterval(this.keepAliveTimer);
            clearTimeout(this.reconnectTimer);
            this.onStateChange(
              "error",
              `连续 3 次连接握手失败 (code ${ev.code})，请检查 Deepgram API Key 或网络`
            );
            return;
          }
        }
        this._scheduleReconnect(`连接断开 (${ev.code})`);
      } else {
        clearInterval(this.keepAliveTimer);
        clearTimeout(this.reconnectTimer);
        this.onStateChange("idle", "未连接");
      }
    };
  }

  _scheduleReconnect(reason) {
    if (!this.shouldStayConnected) return;
    clearTimeout(this.reconnectTimer);
    const delayMs = Math.min(15000, 1000 * Math.pow(2, Math.min(this.reconnectAttempt, 4)));
    this.reconnectAttempt++;
    this.onStateChange("reconnecting", `${reason}，${Math.round(delayMs / 1000)}s 后重连`);
    this.reconnectTimer = setTimeout(() => {
      if (this.shouldStayConnected) this._openSocket(true);
    }, delayMs);
  }

  _startKeepAlive() {
    clearInterval(this.keepAliveTimer);
    this.keepAliveTimer = setInterval(() => {
      if (!this.shouldStayConnected || !this.ws || this.ws.readyState !== WebSocket.OPEN) return;
      if (Date.now() - this.lastAudioSentAt >= 7500) {
        try {
          this.ws.send(JSON.stringify({ type: "KeepAlive" }));
          this.lastAudioSentAt = Date.now();
        } catch {}
      }
    }, 4000);
  }

  sendAudio(int16Buffer) {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN || !int16Buffer || int16Buffer.byteLength === 0) {
      return false;
    }
    try {
      this.ws.send(int16Buffer);
      this.lastAudioSentAt = Date.now();
      return true;
    } catch {
      return false;
    }
  }

  _sendChunked(socket, buffer) {
    const bytes = new Uint8Array(buffer);
    const chunkSize = 6400;
    for (let offset = 0; offset < bytes.length; offset += chunkSize) {
      const end = Math.min(offset + chunkSize, bytes.length);
      try {
        socket.send(bytes.slice(offset, end).buffer);
      } catch {
        break;
      }
    }
    this.lastAudioSentAt = Date.now();
  }

  async finalizeAndDisconnect(drainWaitMs = 420) {
    this.shouldStayConnected = false;
    clearInterval(this.keepAliveTimer);
    clearTimeout(this.reconnectTimer);
    const ws = this.ws;
    if (ws && ws.readyState === WebSocket.OPEN) {
      try { ws.send(JSON.stringify({ type: "Finalize" })); } catch {}
      if (drainWaitMs > 0) {
        await new Promise((r) => setTimeout(r, drainWaitMs));
      }
    }
    this.ws = null;
    if (ws) {
      try {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: "CloseStream" }));
        }
        ws.close(1000, "Session ended");
      } catch {}
    }
    this.onStateChange("idle", "未连接");
  }

  disconnect() {
    this.shouldStayConnected = false;
    clearInterval(this.keepAliveTimer);
    clearTimeout(this.reconnectTimer);
    const ws = this.ws;
    this.ws = null;
    if (ws) {
      try {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: "Finalize" }));
          ws.send(JSON.stringify({ type: "CloseStream" }));
        }
        ws.close(1000, "Session ended");
      } catch {}
    }
    this.onStateChange("idle", "未连接");
  }
}

export class UtteranceAssembler {
  constructor(minWordsForPunctuationFlush = 10, maxAccumulatedWords = 45) {
    this.minWords = minWordsForPunctuationFlush;
    this.maxWords = maxAccumulatedWords;
    this.parts = [];
    this.startOffsetMs = null;
  }

  onTranscript({ transcript, isFinal, speechFinal, eventStartOffsetMs }) {
    const cleaned = (transcript || "").trim();
    if (!isFinal) {
      return {
        interimDisplayText: this._join(cleaned),
        finalizedUtterance: null,
      };
    }
    if (cleaned) {
      if (this.startOffsetMs === null) this.startOffsetMs = eventStartOffsetMs;
      this.parts.push(cleaned);
    }
    const combined = this._join("");
    const wordCount = combined ? combined.split(/\s+/).length : 0;
    const endsPunct = /[.?!]$/.test(combined);
    const shouldFlush =
      combined.length > 0 &&
      (speechFinal || wordCount >= this.maxWords || (endsPunct && wordCount >= this.minWords));

    if (shouldFlush) {
      const utt = { text: combined, startOffsetMs: this.startOffsetMs ?? eventStartOffsetMs };
      this.reset();
      return { interimDisplayText: "", finalizedUtterance: utt };
    }
    return { interimDisplayText: combined, finalizedUtterance: null };
  }

  onUtteranceEnd(fallbackOffsetMs) {
    const combined = this._join("");
    if (!combined) return { interimDisplayText: "", finalizedUtterance: null };
    const utt = { text: combined, startOffsetMs: this.startOffsetMs ?? fallbackOffsetMs };
    this.reset();
    return { interimDisplayText: "", finalizedUtterance: utt };
  }

  flushAll(fallbackOffsetMs) {
    const combined = this._join("");
    if (!combined) return null;
    const utt = { text: combined, startOffsetMs: this.startOffsetMs ?? fallbackOffsetMs };
    this.reset();
    return utt;
  }

  reset() {
    this.parts = [];
    this.startOffsetMs = null;
  }

  _join(tail) {
    const arr = [...this.parts];
    if (tail) arr.push(tail);
    return arr.join(" ").trim();
  }
}

function escapeRegex(s) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function buildBoundaryRegex(term) {
  const escaped = escapeRegex(term);
  const firstAlphaNum = /[A-Za-z0-9]/.test(term[0]);
  const lastAlphaNum = /[A-Za-z0-9]/.test(term[term.length - 1]);
  const prefix = firstAlphaNum ? "(?<![A-Za-z0-9])" : "";
  const suffix = lastAlphaNum ? "(?![A-Za-z0-9])" : "";
  return new RegExp(`${prefix}${escaped}${suffix}`, "gi");
}

export function matchGlossary(text, glossary) {
  if (!text || !text.trim() || !glossary || glossary.length === 0) {
    return { matchedTerms: [], spans: [] };
  }
  const seen = new Set();
  const sorted = glossary
    .filter((t) => t.englishTerm && t.englishTerm.trim())
    .filter((t) => {
      const k = t.englishTerm.trim().toLowerCase();
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    })
    .sort((a, b) => b.englishTerm.trim().length - a.englishTerm.trim().length);

  const occupied = new Uint8Array(text.length);
  const spans = [];
  const matched = new Map();

  for (const term of sorted) {
    const needle = term.englishTerm.trim();
    const re = buildBoundaryRegex(needle);
    let m;
    while ((m = re.exec(text)) !== null) {
      const start = m.index;
      const end = start + m[0].length;
      let overlaps = false;
      for (let i = start; i < end; i++) {
        if (occupied[i]) { overlaps = true; break; }
      }
      if (!overlaps) {
        for (let i = start; i < end; i++) occupied[i] = 1;
        spans.push({ start, end, term });
        const key = needle.toLowerCase();
        if (!matched.has(key)) matched.set(key, term);
      }
    }
  }
  spans.sort((a, b) => a.start - b.start);
  return { matchedTerms: Array.from(matched.values()), spans };
}

export function shieldTerms(text, glossary) {
  const matchResult = matchGlossary(text, glossary);
  if (!matchResult.spans.length) {
    return { maskedText: text, replacements: {}, matchedTerms: [] };
  }
  let masked = "";
  const replacements = {};
  let cursor = 0;
  matchResult.spans.forEach((span, idx) => {
    if (span.start > cursor) masked += text.slice(cursor, span.start);
    const token = `ARCX${idx}X`;
    replacements[idx] = span.term.keepEnglish
      ? `${span.term.chineseTranslation}（${span.term.englishTerm}）`
      : span.term.chineseTranslation;
    masked += token;
    cursor = span.end;
  });
  if (cursor < text.length) masked += text.slice(cursor);
  return { maskedText: masked, replacements, matchedTerms: matchResult.matchedTerms };
}

export function restoreTerms(translated, shielded) {
  const keys = Object.keys(shielded.replacements || {});
  if (!keys.length) return (translated || "").trim();
  const restored = new Set();
  let result = String(translated || "").replace(/\bARCX(\d+)X\b/gi, (m, idStr) => {
    const val = shielded.replacements[Number(idStr)];
    if (val != null) {
      restored.add(String(idStr));
      return val;
    }
    return m;
  });
  result = result
    .replace(/([\u4e00-\u9fa5])\s+([\u4e00-\u9fa5（])/g, "$1$2")
    .replace(/(）)\s+([\u4e00-\u9fa5])/g, "$1$2")
    .trim();

  const missed = [];
  for (const k of keys) {
    if (!restored.has(String(k))) {
      const val = shielded.replacements[k];
      if (!missed.includes(val)) missed.push(val);
    }
  }
  return missed.length ? `${result}（含术语：${missed.join("、")}）` : result;
}

export function isDegradedSegment(seg) {
  const eng = seg?.translationEngine || "";
  if (!eng) return !seg?.chineseText || seg.chineseText === "翻译中…";
  return /免费|降级|失败|离线|待配置|未配置/.test(eng);
}

export function annotateForFallbackTranslation(baseChinese, matchedTerms) {
  if (!matchedTerms || matchedTerms.length === 0) return baseChinese;
  const hint = matchedTerms
    .slice(0, 5)
    .map((t) => `${t.englishTerm}→${t.chineseTranslation}`)
    .join("；");
  return baseChinese ? `${baseChinese}\n【术语：${hint}】` : `【术语：${hint}】`;
}

export function formatDuration(seconds) {
  const safe = Math.max(0, Math.floor(seconds || 0));
  const h = Math.floor(safe / 3600);
  const m = Math.floor((safe % 3600) / 60);
  const s = safe % 60;
  const pad = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

export function formatSrtTimestamp(offsetMs) {
  const safe = Math.max(0, Math.floor(offsetMs || 0));
  const h = Math.floor(safe / 3600000);
  const m = Math.floor((safe % 3600000) / 60000);
  const s = Math.floor((safe % 60000) / 1000);
  const ms = safe % 1000;
  const pad = (n, len = 2) => String(n).padStart(len, "0");
  return `${pad(h)}:${pad(m)}:${pad(s)},${pad(ms, 3)}`;
}

export function buildMarkdownExport(session, segments) {
  const dateStr = new Date(session.startedAt).toLocaleString("zh-CN");
  const lines = [
    `# ${session.title}`,
    "",
    `- **课程**：${session.courseName}`,
    `- **开始时间**：${dateStr}`,
    `- **时长**：${formatDuration(session.durationSec)}`,
    `- **句数**：${segments.length}`,
    "",
  ];
  if (session.summaryMarkdown?.trim()) {
    lines.push("## 课后 AI 总结", "", session.summaryMarkdown.trim(), "");
  }
  const starred = segments.filter((s) => s.isStarred);
  if (starred.length > 0) {
    lines.push(`## 重点标记回顾 (${starred.length})`, "");
    for (const seg of starred) {
      lines.push(`- **[${formatDuration(seg.startOffsetMs / 1000)}]** ${seg.chineseText}`);
      lines.push(`  > ${seg.englishText}`);
      if (seg.userNote?.trim()) lines.push(`  - 笔记：${seg.userNote}`);
    }
    lines.push("");
  }
  lines.push("## 完整双语记录", "");
  for (const seg of segments) {
    const star = seg.isStarred ? " ★" : "";
    lines.push(`### [${formatDuration(seg.startOffsetMs / 1000)}]${star}`);
    lines.push(seg.englishText, "");
    if (seg.chineseText?.trim()) {
      lines.push(`> ${seg.chineseText.replace(/\n/g, "\n> ")}`, "");
    }
    if (seg.userNote?.trim()) {
      lines.push(`*笔记：${seg.userNote}*`, "");
    }
  }
  return lines.join("\n");
}

export function buildSrtExport(segments) {
  const blocks = [];
  for (let i = 0; i < segments.length; i++) {
    const seg = segments[i];
    const startMs = Math.max(0, seg.startOffsetMs || 0);
    const nextStart = segments[i + 1]?.startOffsetMs;
    const estEnd = startMs + Math.max(3500, (seg.englishText || "").length * 70);
    const endMs = nextStart != null && nextStart > startMs + 500 ? Math.min(estEnd, nextStart - 100) : estEnd;
    blocks.push(
      `${i + 1}\n${formatSrtTimestamp(startMs)} --> ${formatSrtTimestamp(endMs)}\n${seg.englishText}\n${(seg.chineseText || "").replace(/\n/g, " ")}`
    );
  }
  return blocks.join("\n\n") + "\n";
}

export function buildTxtExport(session, segments) {
  const lines = [
    `${session.title} (${session.courseName})`,
    `时长: ${formatDuration(session.durationSec)} | 句数: ${segments.length}`,
    "=".repeat(40),
    "",
  ];
  for (const seg of segments) {
    const star = seg.isStarred ? " [★]" : "";
    lines.push(`[${formatDuration(seg.startOffsetMs / 1000)}]${star} ${seg.englishText}`);
    if (seg.chineseText?.trim()) lines.push(seg.chineseText);
    if (seg.userNote?.trim()) lines.push(`笔记: ${seg.userNote}`);
    lines.push("");
  }
  return lines.join("\n");
}

function isMobileExportEnvironment() {
  if (typeof navigator === "undefined") return false;
  if (navigator.userAgentData && typeof navigator.userAgentData.mobile === "boolean") {
    return navigator.userAgentData.mobile;
  }
  const ua = navigator.userAgent || "";
  if (/Android|iPhone|iPad|iPod|Mobile|HarmonyOS/i.test(ua)) return true;
  if (/Macintosh/i.test(ua) && navigator.maxTouchPoints > 1) return true;
  return false;
}

export async function saveOrShareBlob({ blob, filename, mime, description, ext, title }) {
  const isMobile = isMobileExportEnvironment();

  if (isMobile) {
    if (navigator.canShare && typeof File !== "undefined") {
      const file = new File([blob], filename, { type: mime });
      if (navigator.canShare({ files: [file] })) {
        try {
          await navigator.share({ title: title || filename, files: [file] });
          return "shared";
        } catch (err) {
          if (err && err.name === "AbortError") return "cancelled";
        }
      }
    }
  } else if (typeof window !== "undefined" && typeof window.showSaveFilePicker === "function") {
    const accept =
      ext === "md"
        ? { "text/markdown": [".md"], "text/plain": [".md"] }
        : { [mime]: [`.${ext}`] };
    try {
      const handle = await window.showSaveFilePicker({
        suggestedName: filename,
        types: [{ description: description || "导出文件", accept }],
      });
      const writable = await handle.createWritable();
      try {
        await writable.write(blob);
        await writable.close();
      } catch (wErr) {
        try {
          await writable.abort();
        } catch {}
        throw wErr;
      }
      return "saved";
    } catch (err) {
      if (err && err.name === "AbortError") return "cancelled";
      // Other picker errors (e.g. SecurityError / NotAllowedError) fall through to direct download.
    }
  }

  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60000);
  return "downloaded";
}

export async function shareOrDownloadExport(session, segments, format) {
  const meta = {
    md: { ext: "md", mime: "text/markdown", description: "Markdown 笔记", content: () => buildMarkdownExport(session, segments) },
    srt: { ext: "srt", mime: "text/plain", description: "SRT 双语字幕", content: () => buildSrtExport(segments) },
    txt: { ext: "txt", mime: "text/plain", description: "纯文本", content: () => buildTxtExport(session, segments) },
  }[format];
  const text = meta.content();
  const safeName = (session.title || "ArcFlow").replace(/[^a-zA-Z0-9\u4e00-\u9fa5_-]/g, "_").slice(0, 40);
  const filename = `${safeName}_${session.id}.${meta.ext}`;
  const blob = new Blob([text], { type: `${meta.mime};charset=utf-8` });

  return saveOrShareBlob({
    blob,
    filename,
    mime: meta.mime,
    description: meta.description,
    ext: meta.ext,
    title: session.title,
  });
}
