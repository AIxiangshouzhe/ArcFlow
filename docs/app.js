// Main UI controller for 声弧 · ArcFlow Web / PWA (Obsidian Glass Edition)
import { BrowserAudioCapturer } from "./audio-capture.js";
import {
  buildDeepgramQueryParams,
  DeepgramClient,
  formatDuration,
  isDegradedSegment,
  matchGlossary,
  selectKeytermBudget,
  shareOrDownloadExport,
  testDeepgramConnection,
  UtteranceAssembler,
} from "./core.js";
import { LLM_PRESETS, loadSettings, saveSettings, store } from "./storage.js";
import {
  extractTermsWithFailover,
  generateSummaryWithFailover,
  testLlmTranslation,
  translateSegment,
} from "./translator.js";

const $ = (id) => document.getElementById(id);

const ICONS = {
  sun: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>`,
  moon: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/></svg>`,
  eye: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>`,
  eyeOff: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/><path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c7 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3 7 10 7a9.74 9.74 0 0 0 5.39-1.61"/><path d="m2 2 20 20"/></svg>`,
  refresh: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/></svg>`,
  note: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z"/></svg>`,
  starFilled: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><path d="m12 2.5 2.9 5.88 6.5.94-4.7 4.58 1.11 6.47L12 17.3l-5.81 3.07 1.11-6.47-4.7-4.58 6.5-.94L12 2.5Z"/></svg>`,
  starOutline: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linejoin="round"><path d="m12 2.5 2.9 5.88 6.5.94-4.7 4.58 1.11 6.47L12 17.3l-5.81 3.07 1.11-6.47-4.7-4.58 6.5-.94L12 2.5Z"/></svg>`,
  trash: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>`,
  pause: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><rect x="6" y="4" width="4" height="16" rx="1.2"/><rect x="14" y="4" width="4" height="16" rx="1.2"/></svg><span>暂停</span>`,
  play: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><path d="M6 4.5v15a1 1 0 0 0 1.52.85l12.2-7.5a1 1 0 0 0 0-1.7L7.52 3.65A1 1 0 0 0 6 4.5Z"/></svg><span>继续</span>`,
  sparkle: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="m12 3-1.9 5.8a2 2 0 0 1-1.3 1.3L3 12l5.8 1.9a2 2 0 0 1 1.3 1.3L12 21l1.9-5.8a2 2 0 0 1 1.3-1.3L21 12l-5.8-1.9a2 2 0 0 1-1.3-1.3L12 3Z"/></svg>`,
  wand: `<svg class="ico ico-xs gold-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="m15 4-1 2 2 1-2 1 1 2-2-1-1 2-1-2-2 1 1-2-2-1 2-1-1-2 2 1 1-2 1 2 2-1Z"/><path d="M5 19 14 10"/></svg>`,
};

const EQ_BAR_COUNT = 16;
let eqBars = [];

function initEqualizer() {
  const wrap = $("eqWaveform");
  if (!wrap) return;
  wrap.innerHTML = "";
  eqBars = [];
  for (let i = 0; i < EQ_BAR_COUNT; i++) {
    const bar = document.createElement("div");
    bar.className = "eq-bar";
    wrap.appendChild(bar);
    eqBars.push(bar);
  }
}

function updateEqualizer(rms) {
  if (!eqBars.length) return;
  const now = performance.now() / 180;
  const level = state.isPaused ? 0 : Math.min(1, Math.max(0, rms));
  const mid = (EQ_BAR_COUNT - 1) / 2;
  for (let i = 0; i < EQ_BAR_COUNT; i++) {
    const bell = 1 - Math.abs(i - mid) / (mid + 1.5);
    const wave = 0.55 + 0.45 * Math.sin(now + i * 0.72);
    const h = level < 0.01 ? 3 : Math.round(4 + level * bell * wave * 16);
    eqBars[i].style.height = `${h}px`;
    eqBars[i].classList.toggle("active", level > 0.04);
  }
}

const state = {
  settings: loadSettings(),
  courses: [],
  allTerms: [],
  glossaryCourseId: null,
  activeTab: "live",
  detailSessionId: null,
  detailStarredOnly: false,
  isRunning: false,
  isPaused: false,
  sessionId: null,
  courseId: 1,
  courseName: "",
  courseGlossary: [],
  elapsedSeconds: 0,
  sessionStartMs: 0,
  seqCounter: 0,
  segments: [],
  recentTurns: [],
  asrState: "idle",
  statusMessage: "",
  autoScroll: true,
};

const assembler = new UtteranceAssembler();
let audioCapturer = null;
let deepgramClient = null;
let timerInterval = null;
let toastTimer = null;
let socketBaseOffsetMs = 0;
let lastUtteranceOffsetMs = 0;
let isStarting = false;
let isStopping = false;
const inFlightTranslations = new Set();

function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.add("hidden"), 2600);
}

function escapeHtml(s) {
  return String(s ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function applyTheme() {
  document.body.classList.toggle("theme-dark", state.settings.darkMode);
  document.body.classList.toggle("theme-light", !state.settings.darkMode);
  $("metaThemeColor").content = state.settings.darkMode ? "#06090D" : "#F5F7FB";
  $("btnThemeToggle").innerHTML = state.settings.darkMode ? ICONS.sun : ICONS.moon;
}

function maybeShowIosInstallBanner() {
  const ua = navigator.userAgent || "";
  const isIos = /iPad|iPhone|iPod/.test(ua) && !window.MSStream;
  const isStandalone =
    window.matchMedia?.("(display-mode: standalone)")?.matches || window.navigator.standalone === true;
  const dismissed = localStorage.getItem("arcflow_ios_banner_dismissed") === "1";
  if (isIos && !isStandalone && !dismissed) {
    $("iosInstallBanner").classList.remove("hidden");
  }
}

function switchTab(tab) {
  state.activeTab = tab;
  document.querySelectorAll(".tab-view").forEach((s) => s.classList.remove("active"));
  $(`tab-${tab}`).classList.add("active");
  $("bottomNav").classList.toggle("hidden", tab === "detail");
  document.querySelectorAll(".nav-item").forEach((b) => {
    b.classList.toggle("active", b.dataset.tab === tab);
  });
  if (tab === "glossary") renderGlossary();
  if (tab === "history") renderHistory();
  if (tab === "settings") syncSettingsUi();
  if (tab === "live") {
    updateMissingKeyBanner();
    if (state.autoScroll) {
      const area = $("liveScrollArea");
      area.scrollTop = area.scrollHeight;
    }
  }
}

function updateMissingKeyBanner() {
  $("missingKeyBanner").classList.toggle("hidden", Boolean(state.settings.deepgramApiKey?.trim()));
}

function updateLiveHeader() {
  const pill = $("statusPill");
  const dot = pill.querySelector(".dot");
  dot.className = "dot " + (state.isPaused ? "paused" : state.asrState);
  const labelMap = {
    idle: "未连接",
    connecting: "连接中…",
    connected: "Deepgram 在线",
    reconnecting: "断线重连中…",
    error: "连接异常",
  };
  $("statusLabel").textContent = state.isPaused ? "已暂停" : labelMap[state.asrState] || "未连接";
  $("sessionMetrics").textContent = `${formatDuration(state.elapsedSeconds)} · ${state.segments.length} 句`;
  const msgEl = $("statusMessage");
  msgEl.textContent = state.statusMessage || "";
  msgEl.classList.toggle("error", state.asrState === "error");

  $("liveCourseSelect").disabled = state.isRunning || isStarting;
  $("btnStart").classList.toggle("hidden", state.isRunning);
  $("btnStart").disabled = isStarting;
  const startSpan = $("btnStart").querySelector("span");
  if (startSpan) startSpan.textContent = isStarting ? "启动中…" : "开始上课翻译";
  $("btnPause").classList.toggle("hidden", !state.isRunning);
  $("btnStarLatest").classList.toggle("hidden", !state.isRunning);
  $("btnStop").classList.toggle("hidden", !state.isRunning);
  $("btnPause").disabled = isStopping;
  $("btnStarLatest").disabled = isStopping;
  $("btnStop").disabled = isStopping;
  const stopSpan = $("btnStop").querySelector("span");
  if (stopSpan) stopSpan.textContent = isStopping ? "保存中…" : "结束保存";
  $("btnPause").innerHTML = state.isPaused ? ICONS.play : ICONS.pause;
  $("interimBar").classList.toggle("hidden", !state.isRunning);
  $("interimTag").textContent = state.isPaused ? "PAUSED" : "LIVE";
  $("liveEmpty").classList.toggle("hidden", state.segments.length > 0);
  $("liveEmptyTitle").textContent = state.isRunning ? "正在聆听老师发言…" : "精准聆听每一堂专业课";
}

function renderCourseSelects() {
  const sel = $("liveCourseSelect");
  sel.innerHTML = state.courses
    .map((c) => `<option value="${c.id}">${escapeHtml(c.name)}</option>`)
    .join("");
  if (state.courses.some((c) => c.id === state.settings.activeCourseId)) {
    sel.value = String(state.settings.activeCourseId);
  } else if (state.courses.length) {
    state.settings = saveSettings({ activeCourseId: state.courses[0].id });
    sel.value = String(state.courses[0].id);
  }
}

function buildSegmentCard(seg, { onStar, onNote, onRetranslate }) {
  const div = document.createElement("div");
  div.className = `seg-card${seg.isStarred ? " starred" : ""}`;
  div.dataset.segId = String(seg.id);

  let matched = [];
  try {
    matched = Array.isArray(seg.matchedTerms) ? seg.matchedTerms : JSON.parse(seg.matchedTermsJson || "[]");
  } catch {
    matched = [];
  }

  const fontSize = state.settings.fontSizePx || 17;
  const chipsHtml = matched
    .map(
      (t, idx) =>
        `<button class="term-chip" data-term-idx="${idx}">${escapeHtml(t.englishTerm)} · ${escapeHtml(
          t.chineseTranslation
        )}</button>`
    )
    .join("");

  div.innerHTML = `
    <div class="seg-head">
      <div class="seg-meta">
        <span class="seg-time">${formatDuration((seg.startOffsetMs || 0) / 1000)}</span>
        ${seg.translationEngine ? `<span class="seg-engine">${escapeHtml(seg.translationEngine)}</span>` : ""}
        ${isDegradedSegment(seg) ? `<span class="seg-badge-pending">待精译</span>` : ""}
      </div>
      <div class="seg-actions">
        <button class="icon-btn" data-act="retrans" title="重新翻译" aria-label="重新翻译">${ICONS.refresh}</button>
        <button class="icon-btn" data-act="note" title="课堂笔记" aria-label="课堂笔记">${ICONS.note}</button>
        <button class="icon-btn ${seg.isStarred ? "starred" : ""}" data-act="star" title="标记重点" aria-label="标记重点">${
          seg.isStarred ? ICONS.starFilled : ICONS.starOutline
        }</button>
      </div>
    </div>
    <div class="seg-en" style="font-size:${Math.max(13, fontSize - 3)}px">${escapeHtml(seg.englishText)}</div>
    <div class="seg-zh" style="font-size:${fontSize}px">${escapeHtml(seg.chineseText || "翻译中…")}</div>
    ${chipsHtml ? `<div class="term-chips">${chipsHtml}</div>` : ""}
    ${seg.userNote ? `<div class="seg-note">${ICONS.note}<span>${escapeHtml(seg.userNote)}</span></div>` : ""}
  `;

  div.querySelector('[data-act="star"]').onclick = () => onStar(seg);
  div.querySelector('[data-act="note"]').onclick = () => onNote(seg);
  div.querySelector('[data-act="retrans"]').onclick = () => onRetranslate(seg);
  div.querySelectorAll(".term-chip").forEach((btn) => {
    btn.onclick = () => {
      const term = matched[Number(btn.dataset.termIdx)];
      if (term) openTermInfoModal(term);
    };
  });
  return div;
}

function upsertLiveSegmentCard(seg) {
  const list = $("liveTranscriptList");
  const card = buildSegmentCard(seg, {
    onStar: toggleSegmentStar,
    onNote: openNoteModal,
    onRetranslate: (s) => retranslateSeg(s, state.courseId, state.courseName),
  });
  const existing = list.querySelector(`[data-seg-id="${seg.id}"]`);
  if (existing) {
    existing.replaceWith(card);
  } else {
    list.appendChild(card);
  }
  updateLiveHeader();
  if (state.autoScroll && state.activeTab === "live") {
    const area = $("liveScrollArea");
    area.scrollTop = area.scrollHeight;
  }
}

function renderLiveTranscript() {
  const list = $("liveTranscriptList");
  list.innerHTML = "";
  for (const seg of state.segments) {
    list.appendChild(
      buildSegmentCard(seg, {
        onStar: toggleSegmentStar,
        onNote: openNoteModal,
        onRetranslate: (s) => retranslateSeg(s, state.courseId, state.courseName),
      })
    );
  }
  updateLiveHeader();
  if (state.autoScroll) {
    const area = $("liveScrollArea");
    area.scrollTop = area.scrollHeight;
  }
}

async function loadGlossaryData() {
  state.courses = await store.getCourses();
  state.allTerms = await store.getAllTerms();
  if (!state.glossaryCourseId || !state.courses.some((c) => c.id === state.glossaryCourseId)) {
    state.glossaryCourseId = state.settings.activeCourseId || state.courses[0]?.id || 1;
  }
  renderCourseSelects();
}

function getCourseAndGeneralTerms(courseId) {
  const courseTerms = state.allTerms.filter((t) => t.courseId === Number(courseId));
  const generalId = state.courses.find((c) => c.isGeneral)?.id;
  const generalTerms =
    generalId && generalId !== Number(courseId)
      ? state.allTerms.filter((t) => t.courseId === generalId)
      : [];
  return { courseTerms, generalTerms };
}

async function startLecture() {
  if (state.isRunning || isStarting || isStopping) return;
  if (!state.settings.deepgramApiKey?.trim()) {
    switchTab("settings");
    showToast("请先填写 Deepgram API Key");
    return;
  }

  isStarting = true;
  updateLiveHeader();
  try {
    const courseId = Number($("liveCourseSelect").value || state.settings.activeCourseId || 1);
    const course = state.courses.find((c) => c.id === courseId) || state.courses[0];
    state.courseId = course?.id || 1;
    state.courseName = course?.name || "EE & EV 课堂";

    const { courseTerms, generalTerms } = getCourseAndGeneralTerms(state.courseId);
    const seen = new Set();
    state.courseGlossary = [...courseTerms, ...generalTerms].filter((t) => {
      const k = t.englishTerm.toLowerCase();
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    });

    const budget = selectKeytermBudget(courseTerms, generalTerms, state.settings.deepgramModel);
    const keytermParams = buildDeepgramQueryParams(courseTerms, generalTerms, state.settings.deepgramModel);

    audioCapturer = new BrowserAudioCapturer({
      onFrame: (pcmBuffer, rms) => {
        updateEqualizer(rms);
        if (pcmBuffer && !state.isPaused) {
          const sent = deepgramClient?.sendAudio(pcmBuffer);
          if (!sent) audioCapturer?.bufferUnsentFrame(pcmBuffer);
        }
      },
      onError: (err) => {
        state.asrState = "error";
        state.statusMessage = err;
        updateLiveHeader();
      },
    });
    audioCapturer.agcEnabled = state.settings.agcEnabled;

    try {
      await audioCapturer.start(state.settings.keepScreenOn);
    } catch (err) {
      showToast(err.message);
      state.asrState = "error";
      state.statusMessage = err.message;
      updateLiveHeader();
      audioCapturer = null;
      return;
    }

    state.sessionStartMs = Date.now();
    state.elapsedSeconds = 0;
    state.seqCounter = 0;
    state.segments = [];
    state.recentTurns = [];
    socketBaseOffsetMs = 0;
    lastUtteranceOffsetMs = 0;
    isStopping = false;
    inFlightTranslations.clear();
    state.isRunning = true;
    state.isPaused = false;
    state.autoScroll = true;
    assembler.reset();

    const titleDate = new Date(state.sessionStartMs).toLocaleString("zh-CN", {
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
    });
    state.sessionId = await store.createSession({
      courseId: state.courseId,
      courseName: state.courseName,
      title: `${state.courseName} · ${titleDate}`,
    });

    state.asrState = "connecting";
    state.statusMessage = `已注入 ${budget.selectedCount} 个专业热词 (${budget.estimatedTokens}/${budget.tokenLimit})`;
    renderLiveTranscript();

    deepgramClient = new DeepgramClient({
      onEvent: handleDeepgramEvent,
      onStateChange: (asrState, msg) => {
        state.asrState = asrState;
        if (asrState === "connected") {
          state.statusMessage = `已注入 ${budget.selectedCount} 个专业热词 (${budget.estimatedTokens}/${budget.tokenLimit})`;
        } else if (msg) {
          state.statusMessage = msg;
        }
        updateLiveHeader();
      },
      onReconnectReplay: (isReconnect) => {
        const unsent = audioCapturer?.drainUnsentAudio();
        if (isReconnect) {
          const replayMs = unsent ? Math.floor(unsent.byteLength / 32) : 0;
          socketBaseOffsetMs = Math.max(
            lastUtteranceOffsetMs,
            Math.max(0, state.elapsedSeconds * 1000 - replayMs)
          );
        }
        return unsent;
      },
    });

    deepgramClient.connect({
      apiKey: state.settings.deepgramApiKey,
      model: state.settings.deepgramModel,
      endpointingMs: state.settings.endpointingMs,
      utteranceEndMs: state.settings.utteranceEndMs,
      keytermParams,
    });

    clearInterval(timerInterval);
    timerInterval = setInterval(() => {
      if (!state.isRunning || state.isPaused) return;
      state.elapsedSeconds++;
      updateLiveHeader();
      if (state.sessionId && state.elapsedSeconds % 5 === 0) {
        store.updateSession(state.sessionId, {
          durationSec: state.elapsedSeconds,
          segmentCount: state.segments.length,
        });
      }
    }, 1000);
  } finally {
    isStarting = false;
    updateLiveHeader();
  }
}

function computeMonotonicOffsetMs(eventSec, advanceFloor) {
  const rawMs = Number.isFinite(eventSec) && eventSec >= 0
    ? socketBaseOffsetMs + Math.round(eventSec * 1000)
    : Math.max(0, state.elapsedSeconds * 1000);
  const mono = Math.max(lastUtteranceOffsetMs, rawMs);
  if (advanceFloor) lastUtteranceOffsetMs = mono;
  return mono;
}

function handleDeepgramEvent(event) {
  if (event.type === "Results") {
    const offsetMs = computeMonotonicOffsetMs(event.startSec, Boolean(event.isFinal));
    const out = assembler.onTranscript({
      transcript: event.transcript,
      isFinal: event.isFinal,
      speechFinal: event.speechFinal,
      eventStartOffsetMs: offsetMs,
    });
    $("interimText").textContent = state.isPaused ? "已暂停录音" : out.interimDisplayText || "等待语音输入…";
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "UtteranceEnd") {
    const fallbackMs = computeMonotonicOffsetMs(event.lastWordEndSec, true);
    const out = assembler.onUtteranceEnd(fallbackMs);
    $("interimText").textContent = out.interimDisplayText || "等待语音输入…";
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "Error") {
    state.statusMessage = event.message;
    updateLiveHeader();
  }
}

function persistAndTranslate(utterance) {
  const sid = state.sessionId;
  if (!sid) return Promise.resolve();
  const courseName = state.courseName;
  const glossary = state.courseGlossary;
  const settingsSnap = { ...state.settings };

  const task = (async () => {
    const { matchedTerms } = matchGlossary(utterance.text, glossary);
    const matchedRefs = matchedTerms.map((t) => ({
      englishTerm: t.englishTerm,
      chineseTranslation: t.chineseTranslation,
      keepEnglish: t.keepEnglish,
      notes: t.notes,
    }));

    state.seqCounter++;
    const segObj = {
      sessionId: sid,
      seqIndex: state.seqCounter,
      startOffsetMs: utterance.startOffsetMs,
      englishText: utterance.text,
      chineseText: "翻译中…",
      matchedTermsJson: JSON.stringify(matchedRefs),
      isStarred: false,
      userNote: "",
      translationEngine: "",
      createdAt: Date.now(),
    };
    const id = await store.addSegment(segObj);
    segObj.id = id;
    state.segments.push(segObj);
    await store.updateSession(sid, {
      durationSec: state.elapsedSeconds,
      segmentCount: state.segments.length,
    });
    if (state.sessionId === sid) {
      upsertLiveSegmentCard(segObj);
    }

    const outcome = await translateSegment({
      englishText: utterance.text,
      courseName,
      matchedTerms,
      recentContext: state.recentTurns.slice(-4),
      settings: settingsSnap,
    });

    await store.updateSegment(id, {
      chineseText: outcome.chineseText,
      translationEngine: outcome.engineLabel,
    });
    const localSeg = state.segments.find((s) => s.id === id);
    if (localSeg) {
      localSeg.chineseText = outcome.chineseText;
      localSeg.translationEngine = outcome.engineLabel;
      if (state.sessionId === sid) {
        upsertLiveSegmentCard(localSeg);
      }
    }
    if (!outcome.isError && outcome.chineseText) {
      state.recentTurns.push({ english: utterance.text, chinese: outcome.chineseText });
      if (state.recentTurns.length > 4) state.recentTurns.shift();
    }
  })();

  inFlightTranslations.add(task);
  task.finally(() => inFlightTranslations.delete(task));
  return task;
}

function togglePause() {
  if (!state.isRunning || isStopping) return;
  state.isPaused = !state.isPaused;
  if (audioCapturer) audioCapturer.isPaused = state.isPaused;
  if (state.isPaused) {
    const flushed = assembler.flushAll(Math.max(lastUtteranceOffsetMs, state.elapsedSeconds * 1000));
    if (flushed) persistAndTranslate(flushed);
    updateEqualizer(0);
    $("interimText").textContent = "已暂停录音";
  } else {
    $("interimText").textContent = "等待语音输入…";
  }
  updateLiveHeader();
}

async function stopLecture() {
  if (!state.isRunning || isStopping) return;
  isStopping = true;
  state.statusMessage = "正在保存尾句与翻译…";
  updateLiveHeader();
  try {
    clearInterval(timerInterval);
    timerInterval = null;
    await audioCapturer?.stop();
    audioCapturer = null;
    await deepgramClient?.finalizeAndDisconnect(420);
    deepgramClient = null;

    const flushed = assembler.flushAll(Math.max(lastUtteranceOffsetMs, state.elapsedSeconds * 1000));
    if (flushed) persistAndTranslate(flushed);

    await Promise.race([
      Promise.allSettled([...inFlightTranslations]),
      new Promise((r) => setTimeout(r, 14000)),
    ]);

    const finalCount = state.segments.length;
    if (state.sessionId) {
      await store.updateSession(state.sessionId, {
        endedAt: Date.now(),
        durationSec: state.elapsedSeconds,
        segmentCount: finalCount,
      });
    }
    state.isRunning = false;
    state.isPaused = false;
    state.asrState = "idle";
    state.statusMessage = `课程已保存（共 ${finalCount} 句）`;
    updateEqualizer(0);
    showToast("课堂记录已保存到本机");
  } finally {
    isStopping = false;
    updateLiveHeader();
  }
}

async function toggleSegmentStar(seg) {
  const next = !seg.isStarred;
  await store.updateSegment(seg.id, { isStarred: next });
  seg.isStarred = next;
  if (state.activeTab === "detail") renderDetail();
  else upsertLiveSegmentCard(seg);
}

async function retranslateSeg(seg, courseId, courseName) {
  const { courseTerms, generalTerms } = getCourseAndGeneralTerms(courseId);
  const { matchedTerms } = matchGlossary(seg.englishText, [...courseTerms, ...generalTerms]);
  const matchedRefs = matchedTerms.map((t) => ({
    englishTerm: t.englishTerm,
    chineseTranslation: t.chineseTranslation,
    keepEnglish: t.keepEnglish,
    notes: t.notes,
  }));
  const matchedTermsJson = JSON.stringify(matchedRefs);
  const sessionSegs = await store.getSegmentsBySession(seg.sessionId);
  const idx = sessionSegs.findIndex((x) => x.id === seg.id);
  const recentContext = idx > 0
    ? sessionSegs
        .slice(Math.max(0, idx - 3), idx)
        .filter((x) => x.chineseText && x.chineseText !== "翻译中…")
        .map((x) => ({ english: x.englishText, chinese: x.chineseText }))
    : [];

  const outcome = await translateSegment({
    englishText: seg.englishText,
    courseName,
    matchedTerms,
    recentContext,
    settings: state.settings,
  });
  await store.updateSegment(seg.id, {
    chineseText: outcome.chineseText,
    translationEngine: outcome.engineLabel,
    matchedTermsJson,
  });
  seg.chineseText = outcome.chineseText;
  seg.translationEngine = outcome.engineLabel;
  seg.matchedTermsJson = matchedTermsJson;
  showToast(`已重译（${outcome.engineLabel}）`);
  if (state.activeTab === "detail") renderDetail();
  else upsertLiveSegmentCard(seg);
}

function openModal({ title, bodyEl, buttons }) {
  $("modalTitle").textContent = title;
  const body = $("modalBody");
  body.innerHTML = "";
  body.appendChild(bodyEl);
  const footer = $("modalFooter");
  footer.innerHTML = "";
  for (const b of buttons) {
    const btn = document.createElement("button");
    btn.className = b.className || "btn btn-tonal";
    btn.textContent = b.label;
    btn.onclick = () => b.onClick?.();
    footer.appendChild(btn);
  }
  $("modalBackdrop").classList.remove("hidden");
}

function closeModal() {
  $("modalBackdrop").classList.add("hidden");
}

function openTermInfoModal(term) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <p style="margin:4px 0"><strong>标准译名：</strong>${escapeHtml(term.chineseTranslation)}</p>
    ${term.notes ? `<p style="margin:4px 0;color:var(--text-secondary)"><strong>说明：</strong>${escapeHtml(term.notes)}</p>` : ""}
    <p class="muted" style="margin:8px 0 0">${term.keepEnglish ? "翻译策略：保留英文括号（中文（English））" : "翻译策略：直接译为中文"}</p>
  `;
  openModal({
    title: term.englishTerm,
    bodyEl: wrap,
    buttons: [{ label: "知道了", className: "btn btn-primary", onClick: closeModal }],
  });
}

function openNoteModal(seg) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <p class="muted" style="margin:0">${escapeHtml(seg.chineseText || seg.englishText)}</p>
    <textarea id="modalNoteInput" class="textarea" placeholder="批注 / 考试提示">${escapeHtml(seg.userNote || "")}</textarea>
  `;
  openModal({
    title: "编辑课堂笔记",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "btn btn-outline", onClick: closeModal },
      {
        label: "保存",
        className: "btn btn-primary",
        onClick: async () => {
          const val = wrap.querySelector("#modalNoteInput").value.trim();
          await store.updateSegment(seg.id, { userNote: val });
          seg.userNote = val;
          closeModal();
          if (state.activeTab === "detail") renderDetail();
          else upsertLiveSegmentCard(seg);
        },
      },
    ],
  });
}

// Glossary Tab
function renderGlossary() {
  const tabs = $("glossaryCourseTabs");
  tabs.innerHTML = state.courses
    .map(
      (c) =>
        `<button class="chip ${c.id === state.glossaryCourseId ? "active" : ""}" data-cid="${c.id}">${escapeHtml(
          c.name
        )}</button>`
    )
    .join("");
  tabs.querySelectorAll(".chip").forEach((btn) => {
    btn.onclick = () => {
      state.glossaryCourseId = Number(btn.dataset.cid);
      renderGlossary();
    };
  });

  const delBtn = $("btnDeleteCourse");
  if (delBtn) delBtn.disabled = state.courses.length <= 1;
  const { courseTerms, generalTerms } = getCourseAndGeneralTerms(state.glossaryCourseId);
  const budget = selectKeytermBudget(courseTerms, generalTerms, state.settings.deepgramModel);
  $("budgetLabel").textContent = budget.isNova3
    ? `Nova-3 热词预算：${budget.selectedCount}/${budget.totalEnabledCount} 词`
    : `Nova-2 关键词预算：${budget.selectedCount}/${budget.totalEnabledCount} 词`;
  $("budgetCount").textContent = `${budget.estimatedTokens} / ${budget.tokenLimit} ${budget.isNova3 ? "tokens" : "词"}`;
  $("budgetBar").style.width = `${Math.min(100, (budget.estimatedTokens / budget.tokenLimit) * 100)}%`;

  const q = $("glossarySearch").value.trim().toLowerCase();
  const filtered = courseTerms
    .filter(
      (t) =>
        !q ||
        t.englishTerm.toLowerCase().includes(q) ||
        t.chineseTranslation.toLowerCase().includes(q) ||
        (t.notes || "").toLowerCase().includes(q)
    )
    .sort((a, b) => a.englishTerm.localeCompare(b.englishTerm, "en", { sensitivity: "base" }));

  const list = $("glossaryList");
  list.innerHTML = "";
  for (const term of filtered) {
    const card = document.createElement("div");
    card.className = "card term-item";
    card.innerHTML = `
      <div class="term-item-main">
        <div>
          <span class="term-item-title">${escapeHtml(term.englishTerm)}</span>
          <span class="term-item-zh">${escapeHtml(term.chineseTranslation)}</span>
        </div>
        ${term.notes ? `<div class="muted" style="margin-top:3px">${escapeHtml(term.notes)}</div>` : ""}
        <div class="badge-row">
          ${term.boostInAsr ? '<span class="badge">ASR 热词</span>' : ""}
          ${term.keepEnglish ? '<span class="badge amber">保留英文</span>' : ""}
        </div>
      </div>
      <div class="term-actions">
        <button class="icon-btn" data-act="edit" aria-label="编辑">${ICONS.note}</button>
        <button class="icon-btn" data-act="del" aria-label="删除">${ICONS.trash}</button>
      </div>
    `;
    card.querySelector('[data-act="edit"]').onclick = () => openTermEditModal(term);
    card.querySelector('[data-act="del"]').onclick = async () => {
      await store.deleteTerm(term.id);
      await loadGlossaryData();
      renderGlossary();
    };
    list.appendChild(card);
  }
}

function openTermEditModal(term = null) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <label class="field-label">英文术语 *</label>
    <input id="tEn" class="input" value="${escapeHtml(term?.englishTerm || "")}">
    <label class="field-label">标准中文译名 *</label>
    <input id="tZh" class="input" value="${escapeHtml(term?.chineseTranslation || "")}">
    <label class="field-label">备注 / 解释</label>
    <input id="tNote" class="input" value="${escapeHtml(term?.notes || "")}">
    <label class="switch-row"><span class="switch-title">译文保留英文括号</span><input id="tKeep" type="checkbox" class="toggle" ${
      term?.keepEnglish !== false ? "checked" : ""
    }></label>
    <label class="switch-row"><span class="switch-title">加入 Deepgram 热词</span><input id="tBoost" type="checkbox" class="toggle" ${
      term?.boostInAsr !== false ? "checked" : ""
    }></label>
  `;
  openModal({
    title: term ? "编辑专业术语" : "添加专业术语",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "btn btn-outline", onClick: closeModal },
      {
        label: "保存",
        className: "btn btn-primary",
        onClick: async () => {
          const en = wrap.querySelector("#tEn").value.trim();
          const zh = wrap.querySelector("#tZh").value.trim();
          if (!en || !zh) return showToast("请填写英文术语和中文译名");
          await store.upsertTerm({
            id: term?.id,
            courseId: term?.courseId || state.glossaryCourseId,
            englishTerm: en,
            chineseTranslation: zh,
            notes: wrap.querySelector("#tNote").value,
            keepEnglish: wrap.querySelector("#tKeep").checked,
            boostInAsr: wrap.querySelector("#tBoost").checked,
          });
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已保存：${en}`);
        },
      },
    ],
  });
}

function openNewCourseModal() {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <label class="field-label">课程名称 *</label>
    <input id="cName" class="input" placeholder="例如：电力系统分析">
    <label class="field-label">学科领域</label>
    <input id="cDomain" class="input" value="Electrical Engineering & EV">
    <label class="field-label">课程简介</label>
    <input id="cDesc" class="input" placeholder="可选">
  `;
  openModal({
    title: "新建课程术语库",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "btn btn-outline", onClick: closeModal },
      {
        label: "创建",
        className: "btn btn-primary",
        onClick: async () => {
          const name = wrap.querySelector("#cName").value.trim();
          if (!name) return showToast("请输入课程名称");
          const newId = await store.addCourse({
            name,
            domain: wrap.querySelector("#cDomain").value,
            description: wrap.querySelector("#cDesc").value,
          });
          state.glossaryCourseId = newId;
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已创建课程：${name}`);
        },
      },
    ],
  });
}

function openDeleteCourseModal() {
  if (state.courses.length <= 1) {
    return showToast("至少需保留一个课程");
  }
  const course = state.courses.find((c) => c.id === state.glossaryCourseId);
  if (!course) return;
  if (state.isRunning && state.courseId === course.id) {
    return showToast("正在录制该课程，请先结束录制后再删除");
  }
  const termCount = state.allTerms.filter((t) => t.courseId === course.id).length;
  const wrap = document.createElement("div");
  wrap.innerHTML = `<p style="margin:0;line-height:1.55">确定删除课程「<strong>${escapeHtml(course.name)}</strong>」吗？该课程下的 <strong>${termCount}</strong> 条专业术语也将一并删除（已保存的历史课堂记录不受影响）。</p>`;
  openModal({
    title: "删除课程",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "btn btn-outline", onClick: closeModal },
      {
        label: "删除",
        className: "btn btn-danger",
        onClick: async () => {
          const fallback = state.courses.find((c) => c.id !== course.id);
          await store.deleteCourse(course.id);
          state.glossaryCourseId = fallback ? fallback.id : null;
          if (state.settings.activeCourseId === course.id && fallback) {
            state.settings = saveSettings({ activeCourseId: fallback.id });
          }
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已删除课程：${course.name}`);
        },
      },
    ],
  });
}

function openCsvImportModal() {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <p class="muted" style="margin:0">每行一条，支持英文逗号、Tab 或等号分隔：<br>SVPWM,空间矢量脉宽调制,逆变器调制</p>
    <textarea id="csvInput" class="textarea" placeholder="PMSM,永磁同步电机&#10;SOC,荷电状态"></textarea>
  `;
  openModal({
    title: "批量导入术语",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "btn btn-outline", onClick: closeModal },
      {
        label: "导入",
        className: "btn btn-primary",
        onClick: async () => {
          const lines = wrap
            .querySelector("#csvInput")
            .value.split(/\r?\n/)
            .map((l) => l.trim())
            .filter(Boolean);
          const batch = [];
          for (const line of lines) {
            const parts = line.split(/[,，\t=]/).map((p) => p.trim()).filter(Boolean);
            if (parts.length >= 2) {
              batch.push({ englishTerm: parts[0], chineseTranslation: parts[1], notes: parts[2] || "" });
            }
          }
          if (!batch.length) return showToast("未识别到有效行");
          const added = await store.bulkInsertTerms(state.glossaryCourseId, batch);
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已导入 ${added} 条术语`);
        },
      },
    ],
  });
}

function openAiExtractModal() {
  const course = state.courses.find((c) => c.id === state.glossaryCourseId);
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <p class="muted" style="margin:0">粘贴本节课 PPT / 讲义英文文本，AI 自动提取适合「${escapeHtml(course?.name || "")}」的专业术语。</p>
    <textarea id="slideInput" class="textarea" placeholder="粘贴英文课件文字…"></textarea>
    <div id="extractStatus" class="muted"></div>
    <div id="extractResults"></div>
  `;
  let extracted = [];

  const doExtract = async () => {
    const text = wrap.querySelector("#slideInput").value.trim();
    if (!text) return showToast("请先粘贴课件文本");
    const status = wrap.querySelector("#extractStatus");
    status.textContent = "正在提取术语…";
    try {
      extracted = await extractTermsWithFailover({
        slideText: text,
        courseName: course?.name || "EE & EV",
        settings: state.settings,
      });
      status.textContent = `已提取 ${extracted.length} 条，勾选后点击「添加选中」：`;
      const resBox = wrap.querySelector("#extractResults");
      resBox.innerHTML = extracted
        .map(
          (t, i) => `
          <label class="extract-item">
            <input type="checkbox" checked data-ex-idx="${i}">
            <div>
              <div><strong>${escapeHtml(t.englishTerm)}</strong> → ${escapeHtml(t.chineseTranslation)}</div>
              ${t.notes ? `<div class="muted">${escapeHtml(t.notes)}</div>` : ""}
            </div>
          </label>
        `
        )
        .join("");
    } catch (err) {
      status.textContent = `提取失败：${err.message}`;
    }
  };

  openModal({
    title: "从课件 AI 提取术语",
    bodyEl: wrap,
    buttons: [
      { label: "关闭", className: "btn btn-outline", onClick: closeModal },
      { label: "开始提取", className: "btn btn-tonal", onClick: doExtract },
      {
        label: "添加选中",
        className: "btn btn-primary",
        onClick: async () => {
          if (!extracted.length) return showToast("请先点击「开始提取」");
          const chosen = [];
          wrap.querySelectorAll("input[data-ex-idx]:checked").forEach((chk) => {
            chosen.push(extracted[Number(chk.dataset.exIdx)]);
          });
          if (!chosen.length) return showToast("请至少勾选一项");
          const added = await store.bulkInsertTerms(state.glossaryCourseId, chosen);
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已添加 ${added} 个 AI 提取术语`);
        },
      },
    ],
  });
}

// History & Session Detail
async function renderHistory() {
  const q = $("historySearch").value.trim().toLowerCase();
  const sessions = await store.getSessions();
  const allSegs = q ? await store.getAllSegments() : [];

  const filtered = q
    ? sessions.filter((s) => {
        if (
          s.title.toLowerCase().includes(q) ||
          s.courseName.toLowerCase().includes(q) ||
          (s.summaryMarkdown || "").toLowerCase().includes(q)
        )
          return true;
        return allSegs.some(
          (seg) =>
            seg.sessionId === s.id &&
            ((seg.englishText || "").toLowerCase().includes(q) ||
              (seg.chineseText || "").toLowerCase().includes(q) ||
              (seg.userNote || "").toLowerCase().includes(q))
        );
      })
    : sessions;

  const list = $("historyList");
  list.innerHTML = "";
  $("historyEmpty").classList.toggle("hidden", filtered.length > 0);
  $("historyEmptyText").textContent = q ? "未找到匹配的课堂内容" : "还没有课堂记录";

  for (const s of filtered) {
    const card = document.createElement("div");
    card.className = "card term-item";
    card.style.cursor = "pointer";
    card.innerHTML = `
      <div class="term-item-main">
        <div class="term-item-title">${escapeHtml(s.title)}</div>
        <div class="muted tabular" style="margin-top:4px">${new Date(s.startedAt).toLocaleString("zh-CN")} · ${formatDuration(
      s.durationSec
    )} · ${s.segmentCount} 句</div>
        ${s.summaryMarkdown ? `<div class="badge-row"><span class="badge amber">已生成 AI 总结</span></div>` : ""}
      </div>
      <button class="icon-btn" data-act="del" title="删除" aria-label="删除">${ICONS.trash}</button>
    `;
    card.onclick = (ev) => {
      if (ev.target.closest('[data-act="del"]')) return;
      state.detailSessionId = s.id;
      state.detailStarredOnly = false;
      switchTab("detail");
      renderDetail();
    };
    card.querySelector('[data-act="del"]').onclick = async () => {
      if (!confirm(`确定删除「${s.title}」吗？`)) return;
      await store.deleteSession(s.id);
      renderHistory();
      showToast("已删除课堂记录");
    };
    list.appendChild(card);
  }
}

async function renderDetail() {
  if (!state.detailSessionId) return;
  const session = await store.getSession(state.detailSessionId);
  const segs = await store.getSegmentsBySession(state.detailSessionId);
  if (!session) return switchTab("history");

  const degradedCount = segs.filter((s) => isDegradedSegment(s)).length;
  $("detailTitle").textContent = session.title;
  $("btnFilterAll").textContent = `全部 (${segs.length})`;
  $("btnFilterStarred").textContent = `仅看重点 (${segs.filter((s) => s.isStarred).length})`;
  $("btnFilterAll").classList.toggle("active", !state.detailStarredOnly);
  $("btnFilterStarred").classList.toggle("active", state.detailStarredOnly);
  const polishBtn = $("btnBatchPolish");
  if (polishBtn && !polishBtn.disabled) {
    polishBtn.innerHTML = `${ICONS.wand}<span>${degradedCount > 0 ? `一键精译 (${degradedCount})` : "全课精译"}</span>`;
  }

  if (session.summaryMarkdown?.trim()) {
    $("detailSummaryCard").classList.remove("hidden");
    $("detailSummaryText").textContent = session.summaryMarkdown;
  } else {
    $("detailSummaryCard").classList.add("hidden");
  }

  const displayed = state.detailStarredOnly ? segs.filter((s) => s.isStarred) : segs;
  const box = $("detailSegmentList");
  box.innerHTML = "";
  for (const seg of displayed) {
    box.appendChild(
      buildSegmentCard(seg, {
        onStar: toggleSegmentStar,
        onNote: openNoteModal,
        onRetranslate: (s) => retranslateSeg(s, session.courseId, session.courseName),
      })
    );
  }
}

// Settings UI
function syncSettingsUi() {
  const s = state.settings;
  $("setDgKey").value = s.deepgramApiKey || "";
  $("btnToggleDgKey").innerHTML = $("setDgKey").type === "password" ? ICONS.eye : ICONS.eyeOff;
  $("btnToggleLlmKey").innerHTML = $("setLlmKey").type === "password" ? ICONS.eye : ICONS.eyeOff;

  document.querySelectorAll("[data-dg-model]").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.dgModel === s.deepgramModel);
  });
  $("setEndpointing").value = s.endpointingMs;
  $("valEndpointing").textContent = s.endpointingMs;
  $("setUtteranceEnd").value = s.utteranceEndMs;
  $("valUtteranceEnd").textContent = s.utteranceEndMs;
  $("setAgc").checked = s.agcEnabled;

  const radio = document.querySelector(`input[name="transMode"][value="${s.translationMode}"]`);
  if (radio) radio.checked = true;

  const matchesNamed = LLM_PRESETS.some((p) => p.baseUrl && (s.llmBaseUrl || "").startsWith(p.baseUrl));
  const presetRow = $("llmPresetRow");
  presetRow.innerHTML = LLM_PRESETS.map((p) => {
    const isActive = (p.baseUrl && (s.llmBaseUrl || "").startsWith(p.baseUrl)) || (!p.baseUrl && !matchesNamed);
    return `<button class="chip ${isActive ? "active" : ""}" data-preset="${p.id}">${p.name}</button>`;
  }).join("");
  presetRow.querySelectorAll(".chip").forEach((btn) => {
    btn.onclick = () => {
      const p = LLM_PRESETS.find((x) => x.id === btn.dataset.preset);
      if (!p) return;
      if (p.baseUrl) {
        state.settings = saveSettings({ llmBaseUrl: p.baseUrl, llmModel: p.model });
        syncSettingsUi();
      } else {
        if (matchesNamed) {
          state.settings = saveSettings({ llmBaseUrl: "https://" });
          syncSettingsUi();
        }
        $("setLlmUrl").focus();
      }
    };
  });

  $("setLlmUrl").value = s.llmBaseUrl || "";
  $("setLlmModel").value = s.llmModel || "";
  $("setLlmKey").value = s.llmApiKey || "";

  // Backup LLM failover UI
  $("setBackupEnabled").checked = Boolean(s.backupLlmEnabled);
  $("backupLlmPanel").classList.toggle("hidden", !s.backupLlmEnabled);
  $("btnToggleBackupKey").innerHTML = $("setBackupKey").type === "password" ? ICONS.eye : ICONS.eyeOff;
  const bkMatchesNamed = LLM_PRESETS.some((p) => p.baseUrl && (s.backupLlmBaseUrl || "").startsWith(p.baseUrl));
  const bkPresetRow = $("backupPresetRow");
  bkPresetRow.innerHTML = LLM_PRESETS.map((p) => {
    const isActive =
      (p.baseUrl && (s.backupLlmBaseUrl || "").startsWith(p.baseUrl)) || (!p.baseUrl && !bkMatchesNamed);
    return `<button class="chip ${isActive ? "active" : ""}" data-bk-preset="${p.id}">${p.name}</button>`;
  }).join("");
  bkPresetRow.querySelectorAll(".chip").forEach((btn) => {
    btn.onclick = () => {
      const p = LLM_PRESETS.find((x) => x.id === btn.dataset.bkPreset);
      if (!p) return;
      if (p.baseUrl) {
        state.settings = saveSettings({ backupLlmBaseUrl: p.baseUrl, backupLlmModel: p.model });
        syncSettingsUi();
      } else {
        if (bkMatchesNamed) {
          state.settings = saveSettings({ backupLlmBaseUrl: "https://" });
          syncSettingsUi();
        }
        $("setBackupUrl").focus();
      }
    };
  });
  $("setBackupUrl").value = s.backupLlmBaseUrl || "";
  $("setBackupModel").value = s.backupLlmModel || "";
  $("setBackupKey").value = s.backupLlmApiKey || "";

  $("setFontSize").value = s.fontSizePx;
  $("valFontSize").textContent = s.fontSizePx;
  $("setDarkMode").checked = s.darkMode;
  $("setKeepScreenOn").checked = s.keepScreenOn;
}

function bindEvents() {
  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.onclick = () => switchTab(btn.dataset.tab);
  });
  $("btnGoSettings").onclick = () => switchTab("settings");
  $("iosBannerClose").onclick = () => {
    localStorage.setItem("arcflow_ios_banner_dismissed", "1");
    $("iosInstallBanner").classList.add("hidden");
  };

  $("liveCourseSelect").onchange = (ev) => {
    state.settings = saveSettings({ activeCourseId: Number(ev.target.value) });
    state.glossaryCourseId = Number(ev.target.value);
  };
  $("btnFontDec").onclick = () => {
    state.settings = saveSettings({ fontSizePx: Math.max(14, (state.settings.fontSizePx || 17) - 1) });
    renderLiveTranscript();
  };
  $("btnFontInc").onclick = () => {
    state.settings = saveSettings({ fontSizePx: Math.min(26, (state.settings.fontSizePx || 17) + 1) });
    renderLiveTranscript();
  };
  $("btnThemeToggle").onclick = () => {
    state.settings = saveSettings({ darkMode: !state.settings.darkMode });
    applyTheme();
  };

  const scrollArea = $("liveScrollArea");
  scrollArea.addEventListener("scroll", () => {
    const dist = scrollArea.scrollHeight - scrollArea.scrollTop - scrollArea.clientHeight;
    state.autoScroll = dist < 80;
    $("btnScrollBottom").classList.toggle("hidden", state.autoScroll || state.segments.length === 0);
  });
  $("btnScrollBottom").onclick = () => {
    state.autoScroll = true;
    scrollArea.scrollTop = scrollArea.scrollHeight;
    $("btnScrollBottom").classList.add("hidden");
  };

  $("btnStart").onclick = startLecture;
  $("btnPause").onclick = togglePause;
  $("btnStop").onclick = stopLecture;
  $("btnStarLatest").onclick = async () => {
    const latest = state.segments[state.segments.length - 1];
    if (latest) await toggleSegmentStar(latest);
  };

  $("btnNewCourse").onclick = openNewCourseModal;
  $("btnDeleteCourse").onclick = openDeleteCourseModal;
  $("btnAddTerm").onclick = () => openTermEditModal(null);
  $("btnCsvImport").onclick = openCsvImportModal;
  $("btnAiExtract").onclick = openAiExtractModal;
  $("glossarySearch").oninput = renderGlossary;

  $("historySearch").oninput = renderHistory;
  $("btnDetailBack").onclick = () => switchTab("history");
  $("btnFilterAll").onclick = () => {
    state.detailStarredOnly = false;
    renderDetail();
  };
  $("btnFilterStarred").onclick = () => {
    state.detailStarredOnly = true;
    renderDetail();
  };
  $("btnDetailRename").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    if (!s) return;
    const wrap = document.createElement("div");
    wrap.innerHTML = `<input id="renameInput" class="input" value="${escapeHtml(s.title)}">`;
    openModal({
      title: "修改课程标题",
      bodyEl: wrap,
      buttons: [
        { label: "取消", className: "btn btn-outline", onClick: closeModal },
        {
          label: "保存",
          className: "btn btn-primary",
          onClick: async () => {
            const val = wrap.querySelector("#renameInput").value.trim();
            if (val) await store.updateSession(s.id, { title: val });
            closeModal();
            renderDetail();
          },
        },
      ],
    });
  };
  $("btnBatchPolish").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    const segs = await store.getSegmentsBySession(state.detailSessionId);
    if (!s || !segs.length) return;
    const hasLlm = Boolean(
      state.settings.llmApiKey?.trim() ||
        (state.settings.backupLlmEnabled && state.settings.backupLlmApiKey?.trim())
    );
    if (!hasLlm) {
      showToast("请先在「设置」填写主力或备用 LLM API Key");
      return;
    }
    const degraded = segs.filter((x) => isDegradedSegment(x));
    const targets = degraded.length > 0 ? degraded : segs;
    const { courseTerms, generalTerms } = getCourseAndGeneralTerms(s.courseId);
    const glossary = [...courseTerms, ...generalTerms];
    const polishSettings = { ...state.settings, translationMode: "LLM_ONLY" };

    const btn = $("btnBatchPolish");
    btn.disabled = true;
    let okCount = 0;
    const segMap = new Map(segs.map((x) => [x.id, { ...x }]));

    try {
      for (let i = 0; i < targets.length; i++) {
        const seg = targets[i];
        btn.innerHTML = `${ICONS.wand}<span>精译中 ${i + 1}/${targets.length}</span>`;
        const pos = segs.findIndex((x) => x.id === seg.id);
        const ctx = pos > 0
          ? segs
              .slice(Math.max(0, pos - 3), pos)
              .map((x) => segMap.get(x.id))
              .filter((x) => x?.chineseText && x.chineseText !== "翻译中…")
              .map((x) => ({ english: x.englishText, chinese: x.chineseText }))
          : [];
        const { matchedTerms } = matchGlossary(seg.englishText, glossary);
        const outcome = await translateSegment({
          englishText: seg.englishText,
          courseName: s.courseName,
          matchedTerms,
          recentContext: ctx,
          settings: polishSettings,
        });
        if (!outcome.isError) {
          okCount++;
          const matchedRefs = matchedTerms.map((t) => ({
            englishTerm: t.englishTerm,
            chineseTranslation: t.chineseTranslation,
            keepEnglish: t.keepEnglish,
            notes: t.notes,
          }));
          const matchedTermsJson = JSON.stringify(matchedRefs);
          await store.updateSegment(seg.id, {
            chineseText: outcome.chineseText,
            translationEngine: outcome.engineLabel,
            matchedTermsJson,
          });
          segMap.set(seg.id, {
            ...seg,
            chineseText: outcome.chineseText,
            translationEngine: outcome.engineLabel,
            matchedTermsJson,
          });
        }
      }
      showToast(`精译完成：${okCount}/${targets.length} 句已更新`);
    } catch (err) {
      showToast(`精译中断：${err.message}`);
    } finally {
      btn.disabled = false;
      if (state.activeTab === "detail" && state.detailSessionId === s.id) {
        renderDetail();
      }
    }
  };
  $("btnGenSummary").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    const segs = await store.getSegmentsBySession(state.detailSessionId);
    if (!s) return;
    const btn = $("btnGenSummary");
    btn.disabled = true;
    btn.innerHTML = `${ICONS.sparkle}<span>生成中…</span>`;
    try {
      const md = await generateSummaryWithFailover({
        courseName: s.courseName,
        sessionTitle: s.title,
        segments: segs,
        settings: state.settings,
      });
      await store.updateSession(s.id, { summaryMarkdown: md });
      showToast("课后 AI 总结已生成");
      renderDetail();
    } catch (err) {
      showToast(`生成失败：${err.message}`);
    } finally {
      btn.disabled = false;
      btn.innerHTML = `${ICONS.sparkle}<span>AI 总结</span>`;
    }
  };
  $("detailExportSelect").onchange = async (ev) => {
    const fmt = ev.target.value;
    ev.target.value = "";
    if (!fmt) return;
    const s = await store.getSession(state.detailSessionId);
    const segs = await store.getSegmentsBySession(state.detailSessionId);
    if (!s) return;
    const result = await shareOrDownloadExport(s, segs, fmt);
    if (result === "downloaded") showToast(`已导出 .${fmt} 文件`);
  };

  $("btnToggleDgKey").onclick = () => {
    const inp = $("setDgKey");
    inp.type = inp.type === "password" ? "text" : "password";
    $("btnToggleDgKey").innerHTML = inp.type === "password" ? ICONS.eye : ICONS.eyeOff;
  };
  $("btnToggleLlmKey").onclick = () => {
    const inp = $("setLlmKey");
    inp.type = inp.type === "password" ? "text" : "password";
    $("btnToggleLlmKey").innerHTML = inp.type === "password" ? ICONS.eye : ICONS.eyeOff;
  };
  $("setDgKey").oninput = (ev) => {
    state.settings = saveSettings({ deepgramApiKey: ev.target.value.trim() });
    updateMissingKeyBanner();
  };
  document.querySelectorAll("[data-dg-model]").forEach((btn) => {
    btn.onclick = () => {
      state.settings = saveSettings({ deepgramModel: btn.dataset.dgModel });
      syncSettingsUi();
    };
  });
  $("setEndpointing").oninput = (ev) => {
    const v = Number(ev.target.value);
    $("valEndpointing").textContent = v;
    state.settings = saveSettings({ endpointingMs: v });
  };
  $("setUtteranceEnd").oninput = (ev) => {
    const v = Number(ev.target.value);
    $("valUtteranceEnd").textContent = v;
    state.settings = saveSettings({ utteranceEndMs: v });
  };
  $("setAgc").onchange = (ev) => {
    state.settings = saveSettings({ agcEnabled: ev.target.checked });
    if (audioCapturer) audioCapturer.agcEnabled = ev.target.checked;
  };
  document.querySelectorAll('input[name="transMode"]').forEach((r) => {
    r.onchange = () => {
      state.settings = saveSettings({ translationMode: r.value });
    };
  });
  $("setLlmUrl").oninput = (ev) => {
    state.settings = saveSettings({ llmBaseUrl: ev.target.value.trim() });
  };
  $("setLlmModel").oninput = (ev) => {
    state.settings = saveSettings({ llmModel: ev.target.value.trim() });
  };
  $("setLlmKey").oninput = (ev) => {
    state.settings = saveSettings({ llmApiKey: ev.target.value.trim() });
  };
  $("setBackupEnabled").onchange = (ev) => {
    state.settings = saveSettings({ backupLlmEnabled: ev.target.checked });
    $("backupLlmPanel").classList.toggle("hidden", !ev.target.checked);
  };
  $("btnToggleBackupKey").onclick = () => {
    const inp = $("setBackupKey");
    inp.type = inp.type === "password" ? "text" : "password";
    $("btnToggleBackupKey").innerHTML = inp.type === "password" ? ICONS.eye : ICONS.eyeOff;
  };
  $("setBackupUrl").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmBaseUrl: ev.target.value.trim() });
  };
  $("setBackupModel").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmModel: ev.target.value.trim() });
  };
  $("setBackupKey").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmApiKey: ev.target.value.trim() });
  };
  $("btnTestBackupLlm").onclick = async () => {
    const btn = $("btnTestBackupLlm");
    const out = $("testBackupLlmResult");
    btn.disabled = true;
    out.className = "test-result";
    out.textContent = "正在测试备用线路…";
    try {
      const msg = await testLlmTranslation({
        baseUrl: state.settings.backupLlmBaseUrl,
        apiKey: state.settings.backupLlmApiKey,
        model: state.settings.backupLlmModel,
        glossary: state.allTerms,
      });
      out.className = "test-result ok";
      out.textContent = `备用线路验证通过\n${msg}`;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = `备用线路失败 · ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  };
  $("setFontSize").oninput = (ev) => {
    const v = Number(ev.target.value);
    $("valFontSize").textContent = v;
    state.settings = saveSettings({ fontSizePx: v });
  };
  $("setDarkMode").onchange = (ev) => {
    state.settings = saveSettings({ darkMode: ev.target.checked });
    applyTheme();
  };
  $("setKeepScreenOn").onchange = (ev) => {
    state.settings = saveSettings({ keepScreenOn: ev.target.checked });
    audioCapturer?.setWakeLockEnabled(ev.target.checked);
  };

  $("btnTestDg").onclick = async () => {
    const btn = $("btnTestDg");
    const out = $("testDgResult");
    btn.disabled = true;
    out.className = "test-result";
    out.textContent = "正在连接 Deepgram…";
    try {
      const msg = await testDeepgramConnection(state.settings.deepgramApiKey, state.settings.deepgramModel);
      out.className = "test-result ok";
      out.textContent = `验证通过 · ${msg}`;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = `连接失败 · ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  };

  $("btnTestLlm").onclick = async () => {
    const btn = $("btnTestLlm");
    const out = $("testLlmResult");
    btn.disabled = true;
    out.className = "test-result";
    out.textContent = "正在测试专业句翻译…";
    try {
      const msg = await testLlmTranslation({
        baseUrl: state.settings.llmBaseUrl,
        apiKey: state.settings.llmApiKey,
        model: state.settings.llmModel,
        glossary: state.allTerms,
      });
      out.className = "test-result ok";
      out.textContent = `验证通过\n${msg}`;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = `请求失败 · ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  };

  $("modalBackdrop").addEventListener("click", (ev) => {
    if (ev.target === $("modalBackdrop")) closeModal();
  });
}

async function init() {
  initEqualizer();
  applyTheme();
  maybeShowIosInstallBanner();
  bindEvents();
  await loadGlossaryData();
  syncSettingsUi();
  updateMissingKeyBanner();
  updateLiveHeader();

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
}

init();
