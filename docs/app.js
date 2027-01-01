// Main UI controller for 声弧 · ArcFlow Web (Minimalist Workspace Edition)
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
import { renderMarkdownWithMath } from "./markdown-math.js";
import { extractSlideFile } from "./slide-parser.js";
import {
  extractTermsWithFailover,
  generateSummaryWithFailover,
  generateTitleWithFailover,
  testLlmTranslation,
  translateSegment,
} from "./translator.js";

const $ = (id) => document.getElementById(id);

const ICONS = {
  plus: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 5v14M5 12h14"/></svg>`,
  liveDot: `<span class="dot connected"></span>`,
  pausedDot: `<span class="dot paused"></span>`,
  sun: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>`,
  moon: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/></svg>`,
  eye: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>`,
  eyeOff: `<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/><path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c7 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3 7 10 7a9.74 9.74 0 0 0 5.39-1.61"/><path d="m2 2 20 20"/></svg>`,
  refresh: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/></svg>`,
  note: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z"/></svg>`,
  starFilled: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><path d="m12 2.5 2.9 5.88 6.5.94-4.7 4.58 1.11 6.47L12 17.3l-5.81 3.07 1.11-6.47-4.7-4.58 6.5-.94L12 2.5Z"/></svg>`,
  starOutline: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linejoin="round"><path d="m12 2.5 2.9 5.88 6.5.94-4.7 4.58 1.11 6.47L12 17.3l-5.81 3.07 1.11-6.47-4.7-4.58 6.5-.94L12 2.5Z"/></svg>`,
  trash: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>`,
  pause: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><rect x="6" y="4" width="4" height="16" rx="1.2"/><rect x="14" y="4" width="4" height="16" rx="1.2"/></svg><span>暂停</span>`,
  play: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><path d="M6 4.5v15a1 1 0 0 0 1.52.85l12.2-7.5a1 1 0 0 0 0-1.7L7.52 3.65A1 1 0 0 0 6 4.5Z"/></svg><span>继续</span>`,
  sparkle: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="m12 3-1.9 5.8a2 2 0 0 1-1.3 1.3L3 12l5.8 1.9a2 2 0 0 1 1.3 1.3L12 21l1.9-5.8a2 2 0 0 1 1.3-1.3L21 12l-5.8-1.9a2 2 0 0 1-1.3-1.3L12 3Z"/></svg>`,
  wand: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="m15 4-1 2 2 1-2 1 1 2-2-1-1 2-1-2-2 1 1-2-2-1 2-1-1-2 2 1 1-2 1 2 2-1Z"/><path d="M5 19 14 10"/></svg>`,
  check: `<svg class="dropdown-check" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>`,
  more: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="currentColor"><circle cx="5" cy="12" r="1.75"/><circle cx="12" cy="12" r="1.75"/><circle cx="19" cy="12" r="1.75"/></svg>`,
  folder: `<svg class="folder-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/></svg>`,
  folderSm: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/></svg>`,
  chevRight: `<svg class="folder-chev" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="m9 6 6 6-6 6"/></svg>`,
  book: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H20v20H6.5a2.5 2.5 0 0 1 0-5H20"/></svg>`,
  download: `<svg class="ico ico-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><path d="m7 10 5 5 5-5"/><path d="M12 15V3"/></svg>`,
};

const EQ_BAR_COUNT = 7;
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
    const bell = 1 - Math.abs(i - mid) / (mid + 1.4);
    const wave = 0.55 + 0.45 * Math.sin(now + i * 0.78);
    const h = level < 0.01 ? 4 : Math.round(4 + level * bell * wave * 14);
    eqBars[i].style.height = `${h}px`;
    eqBars[i].classList.toggle("active", level > 0.04);
  }
}

const state = {
  settings: loadSettings(),
  courses: [],
  folders: [],
  allTerms: [],
  glossaryCourseId: null,
  activeFolderId: null,
  activeView: "live", // live | detail | glossary
  settingsPane: "asr",
  detailSessionId: null,
  detailStarredOnly: false,
  summaryPanelOpen: false,
  summaryGeneratingSessionId: null,
  summaryEditing: false,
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
let detailRenderToken = 0;
let batchPolishSessionId = null;
let batchPolishCancelled = false;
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
  toastTimer = setTimeout(() => el.classList.add("hidden"), 2400);
}

function escapeHtml(s) {
  return String(s ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function isMobileViewport() {
  return window.innerWidth < 768;
}

function setMobileSidebarOpen(open) {
  document.body.classList.toggle("mobile-sidebar-open", open);
  $("sidebarBackdrop").classList.toggle("hidden", !open);
}

function toggleSidebar() {
  if (isMobileViewport()) {
    setMobileSidebarOpen(!document.body.classList.contains("mobile-sidebar-open"));
  } else {
    const collapsed = document.body.classList.toggle("sidebar-collapsed");
    try {
      localStorage.setItem("arcflow_sidebar_collapsed", collapsed ? "1" : "0");
    } catch {}
  }
}

function restoreSidebarPreference() {
  try {
    if (localStorage.getItem("arcflow_sidebar_collapsed") === "1") {
      document.body.classList.add("sidebar-collapsed");
    }
    if (localStorage.getItem("arcflow_split_layout") === "1") {
      document.body.classList.add("layout-split");
      $("btnLayoutToggle")?.classList.add("is-active");
    }
  } catch {}
}

function toggleSplitLayout() {
  const split = document.body.classList.toggle("layout-split");
  $("btnLayoutToggle")?.classList.toggle("is-active", split);
  try {
    localStorage.setItem("arcflow_split_layout", split ? "1" : "0");
  } catch {}
}

function applyTheme() {
  const dark = Boolean(state.settings.darkMode);
  document.body.classList.toggle("theme-dark", dark);
  document.body.classList.toggle("theme-light", !dark);
  $("metaThemeColor").content = dark ? "#131314" : "#FFFFFF";
  $("btnThemeToggle").innerHTML = dark ? ICONS.sun : ICONS.moon;
  $("btnSetDark")?.classList.toggle("active", dark);
  $("btnSetLight")?.classList.toggle("active", !dark);
}

function updateKeyIndicators() {
  const hasDgKey = Boolean(state.settings.deepgramApiKey?.trim());
  $("missingKeyBanner").classList.toggle("hidden", hasDgKey || state.isRunning);
  $("settingsWarnDot").classList.toggle("hidden", hasDgKey);
  updateDockModelPill();
}

function updateDockModelPill() {
  const s = state.settings;
  const asr = s.deepgramModel || "nova-3";
  let trans = "免费直译";
  if (s.translationMode !== "FREE_SHIELDED") {
    if (s.llmApiKey?.trim()) {
      const preset = LLM_PRESETS.find((p) => p.baseUrl && (s.llmBaseUrl || "").startsWith(p.baseUrl));
      trans = preset ? preset.name : s.llmModel || "AI";
    } else if (s.backupLlmEnabled && s.backupLlmApiKey?.trim()) {
      trans = s.backupLlmModel || "备用 AI";
    }
  }
  $("dockModelLabel").textContent = `${asr} · ${trans}`;
}

function switchView(view) {
  state.activeView = view;
  document.querySelectorAll(".view").forEach((s) => s.classList.remove("active"));
  $(`tab-${view}`).classList.add("active");

  $("headerDetailContext").classList.toggle("hidden", view !== "detail");
  $("headerDetailActions").classList.toggle("hidden", view !== "detail");
  $("headerGlossaryContext").classList.toggle("hidden", view !== "glossary");

  $("btnNavGlossary").classList.toggle("active", view === "glossary");
  closeAllDropdowns();
  if (view !== "detail") closeDetailFindBar();
  updateSidebarLiveNav();
  updateLiveChrome();
  highlightSidebarHistory();

  if (view === "glossary") renderGlossary();
  if (view === "live" && state.autoScroll) {
    const area = $("liveScrollArea");
    area.scrollTop = area.scrollHeight;
  }
  if (isMobileViewport()) setMobileSidebarOpen(false);
}

function updateSidebarLiveNav() {
  const btn = $("btnNewSession");
  const iconEl = $("newSessionIcon");
  const labelEl = $("newSessionLabel");
  const timerEl = $("sidebarLiveTimer");

  if (state.isRunning) {
    btn.classList.toggle("is-live", !state.isPaused);
    btn.classList.toggle("is-paused", state.isPaused);
    btn.classList.toggle("active", state.activeView === "live");
    iconEl.innerHTML = state.isPaused ? ICONS.pausedDot : ICONS.liveDot;
    labelEl.textContent = state.isPaused ? "已暂停" : "正在同传";
    timerEl.textContent = formatDuration(state.elapsedSeconds);
    timerEl.classList.remove("hidden");
  } else {
    btn.classList.remove("is-live", "is-paused");
    btn.classList.toggle("active", state.activeView === "live" && state.activeFolderId == null);
    iconEl.innerHTML = ICONS.plus;
    labelEl.textContent = "新课堂";
    timerEl.classList.add("hidden");
  }
}

function updateLiveChrome() {
  const isEmpty = !state.isRunning && state.segments.length === 0;
  const isLiveView = state.activeView === "live";
  const activeFolder =
    state.activeFolderId != null ? state.folders.find((f) => f.id === state.activeFolderId) || null : null;
  if (state.activeFolderId != null && !activeFolder) {
    state.activeFolderId = null;
  }

  $("tab-live").classList.toggle("is-empty", isEmpty);
  // Show topbar live context whenever recording/has transcript OR when inside an active folder
  const showFolder = isLiveView && Boolean(activeFolder);
  const showCourseInHeader = isLiveView && !isEmpty;
  $("headerLiveContext").classList.toggle("hidden", !showFolder && !showCourseInHeader);
  $("headerFolderBadge").classList.toggle("hidden", !showFolder);
  $("headerFolderBadge").classList.toggle("no-close", state.isRunning);
  $("btnClearActiveFolder").classList.toggle("hidden", state.isRunning);
  if (activeFolder) {
    $("headerFolderName").textContent = activeFolder.name;
  }
  $("headerFolderSep").classList.toggle("hidden", !(showFolder && showCourseInHeader));
  $("headerCourseDropdown").classList.toggle("hidden", !showCourseInHeader);
  $("headerFontGroup").classList.toggle("hidden", state.activeView === "glossary" || (isLiveView && isEmpty));

  const labelMap = {
    idle: "就绪",
    connecting: "连接中",
    connected: "在线",
    reconnecting: "重连中",
    error: "异常",
  };
  const statusText = state.isPaused ? "已暂停" : labelMap[state.asrState] || "就绪";
  const dotClass = "dot " + (state.isPaused ? "paused" : state.asrState);

  const dockDot = $("statusPill").querySelector(".dot");
  if (dockDot) dockDot.className = dotClass;
  $("statusLabel").textContent = statusText;
  $("sessionMetrics").textContent = `${formatDuration(state.elapsedSeconds)} · ${state.segments.length} 句`;
  $("interimTime").textContent = formatDuration(state.elapsedSeconds);

  // Only show inline message for errors or reconnecting states (keep calm & minimal)
  const msgEl = $("statusMessage");
  const showMsg = Boolean(state.statusMessage && (state.asrState === "error" || state.asrState === "reconnecting"));
  msgEl.textContent = showMsg ? state.statusMessage : "";
  msgEl.classList.toggle("hidden", !showMsg);
  msgEl.classList.toggle("error", state.asrState === "error");
  $("dockCard").classList.toggle("has-status-msg", showMsg);

  const lockCourse = state.isRunning || isStarting;
  $("btnHeaderCourse").disabled = lockCourse;
  $("btnDockCourse").disabled = lockCourse;

  // Dock states: idle vs running vs post-session saved
  const isPostSaved = !state.isRunning && state.segments.length > 0;
  $("dockIdleMeta").classList.toggle("hidden", state.isRunning || isPostSaved);
  $("dockLiveMeta").classList.toggle("hidden", !state.isRunning);
  $("dockSavedMeta").classList.toggle("hidden", !isPostSaved);
  if (isPostSaved) {
    $("savedSummaryText").textContent = `已保存 · ${state.segments.length} 句`;
  }

  $("btnStart").classList.toggle("hidden", state.isRunning);
  $("btnStart").disabled = isStarting;
  const startSpan = $("btnStart").querySelector("span");
  if (startSpan) startSpan.textContent = isStarting ? "连接中…" : isPostSaved ? "新录制" : "开始同传";

  $("btnPause").classList.toggle("hidden", !state.isRunning);
  $("btnStarLatest").classList.toggle("hidden", !state.isRunning);
  $("btnStop").classList.toggle("hidden", !state.isRunning);
  $("btnPause").disabled = isStopping;
  $("btnStarLatest").disabled = isStopping;
  $("btnStop").disabled = isStopping;
  const stopSpan = $("btnStop").querySelector("span");
  if (stopSpan) stopSpan.textContent = isStopping ? "保存中…" : "结束";
  $("btnPause").innerHTML = state.isPaused ? ICONS.play : ICONS.pause;

  $("interimBar").classList.toggle("hidden", !state.isRunning || state.isPaused);
  $("liveEmpty").classList.toggle("hidden", state.isRunning || state.segments.length > 0);
  $("liveEmptyTitle").textContent = "准备好开始同传";

  updateKeyIndicators();
  updateSidebarLiveNav();
}

function closeAllDropdowns() {
  document.querySelectorAll(".dropdown.open").forEach((d) => {
    d.classList.remove("open");
    d.querySelector(".dropdown-trigger")?.setAttribute("aria-expanded", "false");
    d.querySelector(".dropdown-menu")?.classList.add("hidden");
  });
}

function toggleDropdown(dropdownId) {
  const el = $(dropdownId);
  if (!el) return;
  const trigger = el.querySelector(".dropdown-trigger");
  if (trigger?.disabled) return;
  const willOpen = !el.classList.contains("open");
  closeAllDropdowns();
  if (willOpen) {
    el.classList.add("open");
    trigger?.setAttribute("aria-expanded", "true");
    el.querySelector(".dropdown-menu")?.classList.remove("hidden");
  }
}

function renderCourseSelects() {
  const activeId = state.courses.some((c) => c.id === state.settings.activeCourseId)
    ? state.settings.activeCourseId
    : state.courses[0]?.id;

  if (activeId && activeId !== state.settings.activeCourseId) {
    state.settings = saveSettings({ activeCourseId: activeId });
  }

  const activeCourse = state.courses.find((c) => c.id === activeId) || state.courses[0];
  const label = activeCourse?.name || "选择课程";
  $("headerCourseLabel").textContent = label;
  $("dockCourseLabel").textContent = label;

  const menuHtml = state.courses
    .map((c) => {
      const cid = Number(c.id);
      const selected = cid === activeId;
      return `<button type="button" class="dropdown-item${selected ? " selected" : ""}" data-course-id="${escapeHtml(String(cid))}" role="option" aria-selected="${selected}">
        <span class="ellipsis">${escapeHtml(c.name)}</span>
        ${selected ? ICONS.check : ""}
      </button>`;
    })
    .join("");

  for (const menuId of ["headerCourseMenu", "dockCourseMenu"]) {
    const menu = $(menuId);
    if (!menu) continue;
    menu.innerHTML = menuHtml;
    menu.querySelectorAll("[data-course-id]").forEach((btn) => {
      btn.onclick = () => {
        setSelectedCourse(Number(btn.dataset.courseId));
        closeAllDropdowns();
      };
    });
  }
}

function setSelectedCourse(courseId) {
  const cid = Number(courseId);
  state.settings = saveSettings({ activeCourseId: cid });
  state.glossaryCourseId = cid;
  renderCourseSelects();
}

function renderHighlightedEnglish(englishText, matchedTerms) {
  const text = String(englishText || "");
  // Prioritize segment's matchedTerms, then fall back to all glossary terms so cross-course
  // or newly added terms still get subtle inline dotted underlines & 1-click definitions.
  const combined = [];
  const seen = new Set();
  for (const t of [...(matchedTerms || []), ...(state.allTerms || [])]) {
    const k = (t?.englishTerm || "").trim().toLowerCase();
    if (!k || seen.has(k)) continue;
    seen.add(k);
    combined.push(t);
  }
  if (!combined.length) {
    return { html: escapeHtml(text), inlineKeys: new Set(), lookupTerms: combined };
  }
  const indexByKey = new Map();
  combined.forEach((t, idx) => {
    const k = (t.englishTerm || "").trim().toLowerCase();
    if (k && !indexByKey.has(k)) indexByKey.set(k, idx);
  });
  const { spans } = matchGlossary(text, combined);
  if (!spans.length) {
    return { html: escapeHtml(text), inlineKeys: new Set(), lookupTerms: combined };
  }
  let html = "";
  let cursor = 0;
  const inlineKeys = new Set();
  for (const span of spans) {
    if (span.start > cursor) html += escapeHtml(text.slice(cursor, span.start));
    const key = (span.term.englishTerm || "").trim().toLowerCase();
    const idx = indexByKey.get(key) ?? 0;
    inlineKeys.add(key);
    const tip = span.term.notes
      ? `${span.term.chineseTranslation} · ${span.term.notes}`
      : span.term.chineseTranslation;
    html += `<button type="button" class="term-inline" data-term-idx="${idx}" title="${escapeHtml(tip)}">${escapeHtml(
      text.slice(span.start, span.end)
    )}</button>`;
    cursor = span.end;
  }
  if (cursor < text.length) html += escapeHtml(text.slice(cursor));
  return { html, inlineKeys, lookupTerms: combined };
}

function buildSegmentCard(seg, { onStar, onNote, onRetranslate }) {
  const div = document.createElement("article");
  div.className = `utterance${seg.isStarred ? " starred" : ""}`;
  div.dataset.segId = String(seg.id);

  let matched = [];
  try {
    matched = Array.isArray(seg.matchedTerms) ? seg.matchedTerms : JSON.parse(seg.matchedTermsJson || "[]");
  } catch {
    matched = [];
  }

  const rawFont = Number(state.settings.fontSizePx);
  const fontSize = Number.isFinite(rawFont) ? Math.min(26, Math.max(14, Math.round(rawFont))) : 17;
  const isTranslating = !seg.chineseText || seg.chineseText === "翻译中…";
  const { html: englishHtml, inlineKeys, lookupTerms } = renderHighlightedEnglish(seg.englishText, matched);
  // Only show bottom chip fallback for matched terms that did not appear inline
  const chipsHtml = matched
    .map((t, idx) => ({ t, idx }))
    .filter(({ t }) => !inlineKeys.has((t.englishTerm || "").trim().toLowerCase()))
    .map(
      ({ t, idx }) =>
        `<button class="term-chip" data-chip-idx="${idx}">${escapeHtml(t.englishTerm)} · ${escapeHtml(
          t.chineseTranslation
        )}</button>`
    )
    .join("");

  div.innerHTML = `
    <div class="utterance-gutter">
      <span class="utterance-time tabular">${formatDuration((seg.startOffsetMs || 0) / 1000)}</span>
      ${!isTranslating && isDegradedSegment(seg) ? `<span class="utterance-pending">待精译</span>` : ""}
    </div>
    <div class="utterance-body">
      <div class="utterance-content">
        <div class="utterance-en" style="font-size:${Math.max(13, fontSize - 3)}px">${englishHtml}</div>
        <div class="utterance-zh${isTranslating ? " is-translating" : ""}" style="font-size:${fontSize}px">${escapeHtml(
    seg.chineseText || "翻译中…"
  )}</div>
      </div>
      ${seg.userNote ? `<div class="utterance-note">${escapeHtml(seg.userNote)}</div>` : ""}
      <div class="utterance-footer">
        <div class="term-chips">${chipsHtml}</div>
        <div class="utterance-tools">
          ${seg.translationEngine ? `<span class="utterance-engine">${escapeHtml(seg.translationEngine)}</span>` : ""}
          <button class="icon-btn icon-btn-sm" data-act="retrans" title="重新翻译" aria-label="重新翻译">${ICONS.refresh}</button>
          <button class="icon-btn icon-btn-sm" data-act="note" title="笔记" aria-label="笔记">${ICONS.note}</button>
          <button class="icon-btn icon-btn-sm ${seg.isStarred ? "starred" : ""}" data-act="star" title="标记重点" aria-label="标记重点">${
            seg.isStarred ? ICONS.starFilled : ICONS.starOutline
          }</button>
        </div>
      </div>
    </div>
  `;

  div.querySelector('[data-act="star"]').onclick = () => onStar(seg);
  div.querySelector('[data-act="note"]').onclick = () => onNote(seg);
  div.querySelector('[data-act="retrans"]').onclick = () => onRetranslate(seg);
  div.querySelectorAll(".term-inline").forEach((btn) => {
    btn.onclick = (ev) => {
      ev.stopPropagation();
      const term = lookupTerms[Number(btn.dataset.termIdx)];
      if (term) openTermInfoModal(term);
    };
  });
  div.querySelectorAll(".term-chip").forEach((btn) => {
    btn.onclick = (ev) => {
      ev.stopPropagation();
      const term = matched[Number(btn.dataset.chipIdx)];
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
  updateLiveChrome();
  if (state.autoScroll && state.activeView === "live") {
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
  updateLiveChrome();
  if (state.autoScroll) {
    const area = $("liveScrollArea");
    area.scrollTop = area.scrollHeight;
  }
}

function applyFontSizeToOpenViews() {
  if (state.activeView === "live") renderLiveTranscript();
  else if (state.activeView === "detail") renderDetail();
}

async function loadGlossaryData() {
  state.courses = await store.getCourses();
  state.allTerms = await store.getAllTerms();
  if (!state.glossaryCourseId || !state.courses.some((c) => c.id === state.glossaryCourseId)) {
    state.glossaryCourseId = state.settings.activeCourseId || state.courses[0]?.id || 1;
  }
  $("sidebarTermCount").textContent = state.allTerms.length ? String(state.allTerms.length) : "";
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

function resetLiveCanvas() {
  if (state.isRunning) return;
  state.sessionId = null;
  state.segments = [];
  state.recentTurns = [];
  state.elapsedSeconds = 0;
  state.asrState = "idle";
  state.statusMessage = "";
  $("btnScrollBottom").classList.add("hidden");
  renderLiveTranscript();
}

async function startLecture() {
  if (state.isRunning || isStarting || isStopping) return;
  if (!state.settings.deepgramApiKey?.trim()) {
    openSettings("asr");
    $("setDgKey").focus();
    showToast("请先配置 Deepgram API Key");
    return;
  }

  isStarting = true;
  updateLiveChrome();
  try {
    const courseId = Number(state.settings.activeCourseId || state.courses[0]?.id || 1);
    const course = state.courses.find((c) => c.id === courseId) || state.courses[0];
    state.courseId = course?.id || 1;
    state.courseName = course?.name || "EE & EV";

    const { courseTerms, generalTerms } = getCourseAndGeneralTerms(state.courseId);
    const seen = new Set();
    state.courseGlossary = [...courseTerms, ...generalTerms].filter((t) => {
      const k = t.englishTerm.toLowerCase();
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    });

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
        updateLiveChrome();
      },
    });
    audioCapturer.agcEnabled = state.settings.agcEnabled;

    try {
      await audioCapturer.start(state.settings.keepScreenOn);
    } catch (err) {
      showToast(err.message);
      state.asrState = "error";
      state.statusMessage = err.message;
      updateLiveChrome();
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

    try {
      const cleanTitle = await generateCleanSessionTitle(state.courseName);
      const targetFolder =
        state.activeFolderId != null ? state.folders.find((f) => f.id === state.activeFolderId) : null;
      if (targetFolder?.collapsed) {
        await store.updateFolder(targetFolder.id, { collapsed: false });
      }
      state.sessionId = await store.createSession({
        courseId: state.courseId,
        courseName: state.courseName,
        title: cleanTitle,
        folderId: targetFolder ? targetFolder.id : null,
      });
    } catch (err) {
      await audioCapturer?.stop().catch(() => {});
      audioCapturer = null;
      state.isRunning = false;
      state.isPaused = false;
      state.asrState = "error";
      state.statusMessage = err.message || "创建课堂记录失败";
      showToast(`无法开始录制：${err.message || err}`);
      updateLiveChrome();
      return;
    }

    state.asrState = "connecting";
    state.statusMessage = "";
    renderLiveTranscript();
    renderSidebarHistory();

    deepgramClient = new DeepgramClient({
      onEvent: handleDeepgramEvent,
      onStateChange: (asrState, msg) => {
        state.asrState = asrState;
        state.statusMessage = asrState === "error" || asrState === "reconnecting" ? msg || "" : "";
        updateLiveChrome();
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
      updateLiveChrome();
      if (state.sessionId && state.elapsedSeconds % 5 === 0) {
        store.updateSession(state.sessionId, {
          durationSec: state.elapsedSeconds,
          segmentCount: state.segments.length,
        });
      }
    }, 1000);
  } finally {
    isStarting = false;
    updateLiveChrome();
  }
}

function computeMonotonicOffsetMs(eventSec, advanceFloor) {
  const rawMs =
    Number.isFinite(eventSec) && eventSec >= 0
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
    $("interimText").textContent = state.isPaused ? "已暂停" : out.interimDisplayText || "正在聆听…";
    if (state.autoScroll && state.activeView === "live") {
      const area = $("liveScrollArea");
      area.scrollTop = area.scrollHeight;
    }
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "UtteranceEnd") {
    const fallbackMs = computeMonotonicOffsetMs(event.lastWordEndSec, true);
    const out = assembler.onUtteranceEnd(fallbackMs);
    $("interimText").textContent = out.interimDisplayText || "正在聆听…";
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "Error") {
    state.asrState = "error";
    state.statusMessage = event.message;
    updateLiveChrome();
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
    if (state.activeView === "detail" && state.detailSessionId === sid) {
      renderDetail();
    }
    if (!outcome.isError && outcome.chineseText && state.sessionId === sid) {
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
    $("interimText").textContent = "已暂停";
  } else {
    $("interimText").textContent = "正在聆听…";
  }
  updateLiveChrome();
}

async function stopLecture() {
  if (!state.isRunning || isStopping) return;
  isStopping = true;
  updateLiveChrome();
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
    const endedSessionId = state.sessionId;
    const endedCourseName = state.courseName;
    const endedSegments = [...state.segments];
    let expectedTitle = "";
    let expectedStartedAt = null;

    if (endedSessionId) {
      const existingSession = await store.getSession(endedSessionId);
      expectedTitle = existingSession?.title || "";
      expectedStartedAt = existingSession?.startedAt ?? null;
      await store.updateSession(endedSessionId, {
        endedAt: Date.now(),
        durationSec: state.elapsedSeconds,
        segmentCount: finalCount,
      });
    }
    state.isRunning = false;
    state.isPaused = false;
    state.asrState = "idle";
    state.statusMessage = "";
    updateEqualizer(0);
    await renderSidebarHistory();
    showToast(`已保存（${finalCount} 句）`);

    if (endedSessionId && endedSegments.length > 0) {
      autoTitleSessionInBackground({
        sessionId: endedSessionId,
        courseName: endedCourseName,
        segments: endedSegments,
        expectedTitle,
        expectedStartedAt,
      });
    }
  } finally {
    isStopping = false;
    updateLiveChrome();
  }
}

function hasLlmConfigured() {
  return Boolean(
    state.settings.llmApiKey?.trim() ||
      (state.settings.backupLlmEnabled && state.settings.backupLlmApiKey?.trim())
  );
}

async function autoTitleSessionInBackground({ sessionId, courseName, segments, expectedTitle, expectedStartedAt }) {
  if (!hasLlmConfigured()) return;
  const totalChars = segments.reduce((sum, s) => sum + (s.englishText || "").trim().length, 0);
  if (totalChars < 20) return;
  try {
    const aiTitle = await generateTitleWithFailover({
      courseName,
      segments,
      settings: state.settings,
    });
    const current = await store.getSession(sessionId);
    if (!current) return;
    if (expectedTitle && current.title !== expectedTitle) return;
    if (expectedStartedAt != null && current.startedAt !== expectedStartedAt) return;
    await store.updateSession(sessionId, { title: aiTitle });
    await renderSidebarHistory();
    if (state.activeView === "detail" && state.detailSessionId === sessionId) {
      $("detailTitle").textContent = aiTitle;
    }
    showToast(`已自动命名：${aiTitle}`);
  } catch {
    // Silent fallback: keep clean default course title
  }
}

async function manualAiTitleSession(session) {
  if (!hasLlmConfigured()) {
    openSettings("llm");
    showToast("请先配置 LLM API Key");
    return;
  }
  const segs = await store.getSegmentsBySession(session.id);
  if (!segs.length) {
    showToast("本节暂无转写内容");
    return;
  }
  showToast("正在生成标题…");
  try {
    const aiTitle = await generateTitleWithFailover({
      courseName: session.courseName,
      segments: segs,
      settings: state.settings,
    });
    await store.updateSession(session.id, { title: aiTitle });
    await renderSidebarHistory();
    if (state.activeView === "detail" && state.detailSessionId === session.id) {
      $("detailTitle").textContent = aiTitle;
    }
    showToast(`已命名：${aiTitle}`);
  } catch (err) {
    showToast(`命名失败：${err.message}`);
  }
}

async function toggleSegmentStar(seg) {
  const next = !seg.isStarred;
  await store.updateSegment(seg.id, { isStarred: next });
  seg.isStarred = next;
  if (state.activeView === "detail") renderDetail();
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
  const recentContext =
    idx > 0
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
  showToast(`已重译 · ${outcome.engineLabel}`);
  if (state.activeView === "detail") renderDetail();
  else upsertLiveSegmentCard(seg);
}

// ============================================================================
// Sidebar Folders, Session History & Three-Dot Context Menu
// ============================================================================
let activeContextOwner = null;
let draggedSessionId = null;

async function generateCleanSessionTitle(courseName) {
  const base = (courseName || "课堂记录").trim();
  const existing = await store.getSessions();
  const titles = new Set(existing.map((s) => (s.title || "").trim()));
  if (!titles.has(base)) return base;
  let n = 2;
  while (titles.has(`${base} ${n}`)) n++;
  return `${base} ${n}`;
}

function closeContextMenu() {
  const menu = $("contextMenu");
  if (!menu) return;
  menu.classList.add("hidden");
  menu.innerHTML = "";
  if (activeContextOwner) {
    activeContextOwner.classList.remove("menu-open");
    activeContextOwner = null;
  }
}

function openContextMenu(anchorBtn, ownerEl, items) {
  const menu = $("contextMenu");
  if (!menu) return;
  const wasSame = activeContextOwner === ownerEl && !menu.classList.contains("hidden");
  closeContextMenu();
  if (wasSame) return;

  activeContextOwner = ownerEl;
  ownerEl?.classList.add("menu-open");

  menu.innerHTML = "";
  for (const item of items) {
    if (item.sep) {
      const sep = document.createElement("div");
      sep.className = "context-sep";
      menu.appendChild(sep);
      continue;
    }
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `context-item${item.danger ? " danger" : ""}`;
    btn.setAttribute("role", "menuitem");
    btn.innerHTML = `${item.icon || ""}<span>${escapeHtml(item.label)}</span>`;
    btn.onclick = (ev) => {
      ev.stopPropagation();
      closeContextMenu();
      item.onClick?.();
    };
    menu.appendChild(btn);
  }

  menu.classList.remove("hidden");
  const rect = anchorBtn.getBoundingClientRect();
  const menuRect = menu.getBoundingClientRect();
  let left = rect.right + 6;
  if (left + menuRect.width > window.innerWidth - 10) {
    left = Math.max(10, rect.right - menuRect.width);
  }
  let top = rect.top;
  if (top + menuRect.height > window.innerHeight - 10) {
    top = Math.max(10, window.innerHeight - menuRect.height - 10);
  }
  menu.style.left = `${Math.round(left)}px`;
  menu.style.top = `${Math.round(top)}px`;
}

function openNewFolderModal(onCreated = null) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `<input id="folderNameInput" class="input" placeholder="文件夹名称">`;
  const submit = async () => {
    const name = wrap.querySelector("#folderNameInput").value.trim();
    if (!name) return showToast("请输入文件夹名称");
    const newId = await store.addFolder({ name });
    closeModal();
    if (onCreated) {
      await onCreated(newId, name);
    } else {
      await renderSidebarHistory();
      if (!state.isRunning) selectActiveFolder(newId);
      showToast(`已创建「${name}」`);
    }
  };
  openModal({
    title: "新建文件夹",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      { label: "创建", className: "cta-btn btn-sm", onClick: submit },
    ],
  });
  const inp = wrap.querySelector("#folderNameInput");
  inp?.addEventListener("keydown", (e) => {
    if (e.key === "Enter") submit();
  });
  setTimeout(() => inp?.focus(), 20);
}

function openRenameFolderModal(folder) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `<input id="folderRenameInput" class="input" value="${escapeHtml(folder.name)}">`;
  const submit = async () => {
    const name = wrap.querySelector("#folderRenameInput").value.trim();
    if (!name) return showToast("请输入文件夹名称");
    await store.updateFolder(folder.id, { name });
    closeModal();
    await renderSidebarHistory();
  };
  openModal({
    title: "重命名文件夹",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      { label: "保存", className: "cta-btn btn-sm", onClick: submit },
    ],
  });
  const inp = wrap.querySelector("#folderRenameInput");
  inp?.addEventListener("keydown", (e) => {
    if (e.key === "Enter") submit();
  });
  setTimeout(() => {
    inp?.focus();
    inp?.select();
  }, 20);
}

function openRenameSessionModal(session) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `<input id="renameInput" class="input" value="${escapeHtml(session.title)}">`;
  const submit = async () => {
    const val = wrap.querySelector("#renameInput").value.trim();
    if (!val) return showToast("请输入标题");
    await store.updateSession(session.id, { title: val });
    closeModal();
    await renderSidebarHistory();
    if (state.activeView === "detail" && state.detailSessionId === session.id) {
      renderDetail();
    }
  };
  openModal({
    title: "重命名",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      { label: "保存", className: "cta-btn btn-sm", onClick: submit },
    ],
  });
  const inp = wrap.querySelector("#renameInput");
  inp?.addEventListener("keydown", (e) => {
    if (e.key === "Enter") submit();
  });
  setTimeout(() => {
    inp?.focus();
    inp?.select();
  }, 20);
}

async function openMoveSessionModal(session) {
  const folders = await store.getFolders();
  const wrap = document.createElement("div");
  wrap.className = "picker-list";

  const makeBtn = (label, icon, selected, onClick) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `picker-item${selected ? " selected" : ""}`;
    btn.innerHTML = `<span class="picker-item-left">${icon}<span class="ellipsis">${escapeHtml(label)}</span></span>${
      selected ? ICONS.check : ""
    }`;
    btn.onclick = onClick;
    return btn;
  };

  if (session.folderId != null) {
    wrap.appendChild(
      makeBtn("移出文件夹", "", false, async () => {
        await store.updateSession(session.id, { folderId: null });
        closeModal();
        await renderSidebarHistory();
        showToast("已移出文件夹");
      })
    );
  }

  for (const f of folders) {
    wrap.appendChild(
      makeBtn(f.name, ICONS.folderSm, session.folderId === f.id, async () => {
        await store.updateSession(session.id, { folderId: f.id });
        if (f.collapsed) await store.updateFolder(f.id, { collapsed: false });
        closeModal();
        await renderSidebarHistory();
        showToast(`已移至「${f.name}」`);
      })
    );
  }

  if (!folders.length) {
    const hint = document.createElement("div");
    hint.className = "sidebar-empty";
    hint.style.padding = "14px 8px";
    hint.textContent = "暂无文件夹";
    wrap.appendChild(hint);
  }

  openModal({
    title: "移至文件夹",
    bodyEl: wrap,
    buttons: [
      {
        label: "新建文件夹",
        className: "subtle-btn btn-sm",
        onClick: () => {
          closeModal();
          openNewFolderModal(async (newFolderId, name) => {
            await store.updateSession(session.id, { folderId: newFolderId });
            await renderSidebarHistory();
            showToast(`已移至「${name}」`);
          });
        },
      },
      { label: "关闭", className: "cta-btn btn-sm", onClick: closeModal },
    ],
  });
}

function openChangeSessionCourseModal(session) {
  const wrap = document.createElement("div");
  wrap.className = "picker-list";
  for (const c of state.courses) {
    const selected = Number(session.courseId) === Number(c.id);
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `picker-item${selected ? " selected" : ""}`;
    btn.innerHTML = `<span class="picker-item-left">${ICONS.book}<span class="ellipsis">${escapeHtml(c.name)}</span></span>${
      selected ? ICONS.check : ""
    }`;
    btn.onclick = async () => {
      await store.updateSession(session.id, { courseId: c.id, courseName: c.name });
      closeModal();
      await renderSidebarHistory();
      if (state.activeView === "detail" && state.detailSessionId === session.id) {
        renderDetail();
      }
      showToast(`已切换至「${c.name}」`);
    };
    wrap.appendChild(btn);
  }
  openModal({
    title: "所属课程",
    bodyEl: wrap,
    buttons: [{ label: "关闭", className: "subtle-btn btn-sm", onClick: closeModal }],
  });
}

function openExportSessionModal(session) {
  const wrap = document.createElement("div");
  wrap.className = "picker-list";
  const formats = [
    { fmt: "md", label: "Markdown (.md)" },
    { fmt: "srt", label: "SRT 字幕 (.srt)" },
    { fmt: "txt", label: "纯文本 (.txt)" },
  ];
  for (const f of formats) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "picker-item";
    btn.innerHTML = `<span class="picker-item-left">${ICONS.download}<span>${f.label}</span></span>`;
    btn.onclick = async () => {
      const segs = await store.getSegmentsBySession(session.id);
      closeModal();
      const result = await shareOrDownloadExport(session, segs, f.fmt);
      if (result === "downloaded") showToast(`已导出 .${f.fmt}`);
    };
    wrap.appendChild(btn);
  }
  openModal({
    title: "导出记录",
    bodyEl: wrap,
    buttons: [{ label: "取消", className: "subtle-btn btn-sm", onClick: closeModal }],
  });
}

async function deleteSessionWithConfirm(s) {
  if (state.isRunning && state.sessionId === s.id) {
    showToast("请先结束当前录制再删除");
    return;
  }
  if (!confirm(`删除「${s.title}」？`)) return;
  if (batchPolishSessionId === s.id) batchPolishCancelled = true;
  await store.deleteSession(s.id);
  if (state.activeView === "detail" && state.detailSessionId === s.id) {
    state.detailSessionId = null;
    switchView("live");
  }
  if (state.sessionId === s.id && !state.isRunning) {
    resetLiveCanvas();
  }
  await renderSidebarHistory();
  showToast("已删除");
}

function getDateGroupLabel(timestampMs) {
  const now = new Date();
  const d = new Date(timestampMs || Date.now());
  const startToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startYesterday = startToday - 86400000;
  const startWeek = startToday - 6 * 86400000;
  const t = d.getTime();
  if (t >= startToday) return "今天";
  if (t >= startYesterday) return "昨天";
  if (t >= startWeek) return "近 7 天";
  return "更早";
}

function highlightSidebarHistory() {
  document.querySelectorAll(".history-row").forEach((el) => {
    const active = state.activeView === "detail" && Number(el.dataset.sid) === state.detailSessionId;
    el.classList.toggle("active", active);
  });
  document.querySelectorAll(".folder-row").forEach((el) => {
    const active = state.activeView === "live" && Number(el.dataset.fid) === state.activeFolderId;
    el.classList.toggle("active", active);
  });
}

function selectActiveFolder(folderId) {
  if (state.isRunning) {
    showToast("请先结束当前录制再切换文件夹");
    return;
  }
  state.activeFolderId = folderId != null ? Number(folderId) : null;
  if (state.segments.length > 0) {
    resetLiveCanvas();
  }
  switchView("live");
  highlightSidebarHistory();
}

function buildSessionRow(s) {
  const row = document.createElement("div");
  row.className = "history-row";
  row.dataset.sid = String(s.id);
  row.setAttribute("role", "listitem");
  row.draggable = true;
  row.innerHTML = `
    <span class="history-row-title" title="${escapeHtml(s.title)}">${escapeHtml(s.title)}</span>
    <button class="row-more-btn" data-act="more" title="更多设置" aria-label="更多设置">${ICONS.more}</button>
  `;
  row.addEventListener("dragstart", (ev) => {
    draggedSessionId = s.id;
    row.classList.add("dragging");
    ev.dataTransfer?.setData("text/plain", String(s.id));
  });
  row.addEventListener("dragend", () => {
    draggedSessionId = null;
    row.classList.remove("dragging");
    document.querySelectorAll(".drag-over").forEach((el) => el.classList.remove("drag-over"));
  });
  row.onclick = (ev) => {
    if (ev.target.closest('[data-act="more"]')) return;
    openSessionDetail(s.id);
  };
  const moreBtn = row.querySelector('[data-act="more"]');
  moreBtn.onclick = (ev) => {
    ev.stopPropagation();
    const isLiveSession = state.isRunning && state.sessionId === s.id;
    const menuItems = [
      { label: "重命名", icon: ICONS.note, onClick: () => openRenameSessionModal(s) },
      { label: "AI 命名", icon: ICONS.sparkle, onClick: () => manualAiTitleSession(s) },
      { label: "移至文件夹", icon: ICONS.folderSm, onClick: () => openMoveSessionModal(s) },
      { label: "所属课程", icon: ICONS.book, onClick: () => openChangeSessionCourseModal(s) },
      { label: "导出记录", icon: ICONS.download, onClick: () => openExportSessionModal(s) },
    ];
    if (!isLiveSession) {
      menuItems.push({ sep: true });
      menuItems.push({ label: "删除", icon: ICONS.trash, danger: true, onClick: () => deleteSessionWithConfirm(s) });
    }
    openContextMenu(moreBtn, row, menuItems);
  };
  return row;
}

async function renderSidebarHistory() {
  closeContextMenu();
  const q = $("historySearch").value.trim().toLowerCase();
  const [sessions, folders] = await Promise.all([store.getSessions(), store.getFolders()]);
  state.folders = folders;
  if (state.activeFolderId != null && !folders.some((f) => f.id === state.activeFolderId)) {
    state.activeFolderId = null;
  }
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

  const folderSection = $("folderSection");
  const folderListEl = $("folderList");
  folderListEl.innerHTML = "";

  const validFolderIds = new Set(folders.map((f) => f.id));
  const showFolders = !q;
  folderSection.classList.toggle("hidden", !showFolders);

  if (showFolders) {
    for (const f of folders) {
      const children = sessions.filter((s) => s.folderId === f.id);
      const block = document.createElement("div");
      block.className = `folder-block${f.collapsed ? " collapsed" : ""}`;

      const head = document.createElement("div");
      head.className = "folder-row";
      head.dataset.fid = String(f.id);
      head.innerHTML = `
        <button type="button" class="folder-chev-btn" data-act="toggle" title="展开或折叠" aria-label="展开或折叠">${ICONS.chevRight}</button>
        ${ICONS.folder}
        <span class="folder-name" title="${escapeHtml(f.name)}">${escapeHtml(f.name)}</span>
        ${children.length ? `<span class="folder-count tabular">${children.length}</span>` : ""}
        <button class="row-more-btn" data-act="fmore" title="文件夹设置" aria-label="文件夹设置">${ICONS.more}</button>
      `;

      head.querySelector('[data-act="toggle"]').onclick = async (ev) => {
        ev.stopPropagation();
        await store.updateFolder(f.id, { collapsed: !f.collapsed });
        renderSidebarHistory();
      };

      head.onclick = async (ev) => {
        if (ev.target.closest('[data-act="fmore"]') || ev.target.closest('[data-act="toggle"]')) return;
        if (state.isRunning) {
          await store.updateFolder(f.id, { collapsed: !f.collapsed });
          renderSidebarHistory();
          return;
        }
        if (f.collapsed) {
          await store.updateFolder(f.id, { collapsed: false });
          await renderSidebarHistory();
        }
        selectActiveFolder(f.id);
      };

      // Drag-and-drop dropzone on folder
      head.addEventListener("dragover", (ev) => {
        if (draggedSessionId == null) return;
        ev.preventDefault();
        head.classList.add("drag-over");
      });
      head.addEventListener("dragleave", () => head.classList.remove("drag-over"));
      head.addEventListener("drop", async (ev) => {
        ev.preventDefault();
        head.classList.remove("drag-over");
        const sid = draggedSessionId ?? Number(ev.dataTransfer?.getData("text/plain"));
        if (!sid) return;
        await store.updateSession(sid, { folderId: f.id });
        if (f.collapsed) await store.updateFolder(f.id, { collapsed: false });
        await renderSidebarHistory();
        showToast(`已移至「${f.name}」`);
      });

      const fmoreBtn = head.querySelector('[data-act="fmore"]');
      fmoreBtn.onclick = (ev) => {
        ev.stopPropagation();
        openContextMenu(fmoreBtn, head, [
          { label: "重命名", icon: ICONS.note, onClick: () => openRenameFolderModal(f) },
          { sep: true },
          {
            label: "删除文件夹",
            icon: ICONS.trash,
            danger: true,
            onClick: async () => {
              if (!confirm(`删除文件夹「${f.name}」？（里面的课堂记录会保留）`)) return;
              await store.deleteFolder(f.id);
              await renderSidebarHistory();
              showToast("已删除文件夹");
            },
          },
        ]);
      };

      const childWrap = document.createElement("div");
      childWrap.className = "folder-children";
      for (const s of children) {
        childWrap.appendChild(buildSessionRow(s));
      }

      block.appendChild(head);
      block.appendChild(childWrap);
      folderListEl.appendChild(block);
    }
  }

  const rootSessions = showFolders
    ? filtered.filter((s) => s.folderId == null || !validFolderIds.has(s.folderId))
    : filtered;

  const list = $("historyList");
  list.innerHTML = "";
  const totalVisible = showFolders ? folders.length + rootSessions.length : filtered.length;
  $("historyEmpty").classList.toggle("hidden", totalVisible > 0);
  $("historyEmpty").textContent = q ? "无匹配记录" : "暂无记录";

  const groups = new Map();
  for (const s of rootSessions) {
    const label = getDateGroupLabel(s.startedAt);
    if (!groups.has(label)) groups.set(label, []);
    groups.get(label).push(s);
  }

  for (const [label, items] of groups) {
    const groupEl = document.createElement("div");
    groupEl.innerHTML = `<div class="history-group-label">${label}</div>`;
    const rowsWrap = document.createElement("div");
    rowsWrap.className = "history-group-list";

    for (const s of items) {
      rowsWrap.appendChild(buildSessionRow(s));
    }

    groupEl.appendChild(rowsWrap);
    list.appendChild(groupEl);
  }

  highlightSidebarHistory();
  updateLiveChrome();
}

// ============================================================================
// In-Session Find & Match Jump (⌘F inside Detail View)
// ============================================================================
let detailFindMatches = [];
let detailFindIdx = -1;

function clearDetailHighlights() {
  const box = $("detailSegmentList");
  if (!box) return;
  box.querySelectorAll("mark.search-hit").forEach((mark) => {
    const parent = mark.parentNode;
    if (!parent) return;
    parent.replaceChild(document.createTextNode(mark.textContent || ""), mark);
    parent.normalize();
  });
  detailFindMatches = [];
  detailFindIdx = -1;
}

function updateDetailFindCounter() {
  const q = $("detailSearchInput").value.trim();
  const countEl = $("detailSearchCount");
  if (!q) {
    countEl.textContent = "";
    $("btnFindPrev").disabled = true;
    $("btnFindNext").disabled = true;
    return;
  }
  const total = detailFindMatches.length;
  countEl.textContent = total > 0 ? `${detailFindIdx + 1}/${total}` : "0/0";
  $("btnFindPrev").disabled = total === 0;
  $("btnFindNext").disabled = total === 0;
}

function focusDetailMatch(idx) {
  if (!detailFindMatches.length) {
    updateDetailFindCounter();
    return;
  }
  detailFindMatches.forEach((el) => el.classList.remove("current"));
  const len = detailFindMatches.length;
  detailFindIdx = ((idx % len) + len) % len;
  const target = detailFindMatches[detailFindIdx];
  target.classList.add("current");
  target.scrollIntoView({ behavior: "smooth", block: "center" });
  updateDetailFindCounter();
}

function applyDetailSearch(query) {
  clearDetailHighlights();
  const q = String(query || "").trim();
  if (!q) {
    updateDetailFindCounter();
    return;
  }
  const lowerQ = q.toLowerCase();
  const box = $("detailSegmentList");
  if (!box) return;

  const targets = box.querySelectorAll(".utterance-en, .utterance-zh, .utterance-note");
  for (const el of targets) {
    const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
    const textNodes = [];
    let node;
    while ((node = walker.nextNode())) {
      if (node.nodeValue && node.nodeValue.toLowerCase().includes(lowerQ)) {
        textNodes.push(node);
      }
    }
    for (const textNode of textNodes) {
      const val = textNode.nodeValue;
      const lowerVal = val.toLowerCase();
      const frag = document.createDocumentFragment();
      let pos = 0;
      let hitPos;
      while ((hitPos = lowerVal.indexOf(lowerQ, pos)) !== -1) {
        if (hitPos > pos) frag.appendChild(document.createTextNode(val.slice(pos, hitPos)));
        const mark = document.createElement("mark");
        mark.className = "search-hit";
        mark.textContent = val.slice(hitPos, hitPos + q.length);
        frag.appendChild(mark);
        detailFindMatches.push(mark);
        pos = hitPos + q.length;
      }
      if (pos < val.length) frag.appendChild(document.createTextNode(val.slice(pos)));
      textNode.parentNode?.replaceChild(frag, textNode);
    }
  }

  if (detailFindMatches.length > 0) {
    focusDetailMatch(0);
  } else {
    updateDetailFindCounter();
  }
}

function openDetailFindBar() {
  if (state.activeView !== "detail") return;
  $("detailFindBar").classList.remove("hidden");
  $("btnDetailSearch").classList.add("is-active");
  const inp = $("detailSearchInput");
  inp.focus();
  inp.select();
  if (inp.value.trim()) applyDetailSearch(inp.value);
  else updateDetailFindCounter();
}

function closeDetailFindBar() {
  const bar = $("detailFindBar");
  if (!bar || bar.classList.contains("hidden")) return;
  bar.classList.add("hidden");
  $("btnDetailSearch")?.classList.remove("is-active");
  $("detailSearchInput").value = "";
  clearDetailHighlights();
  updateDetailFindCounter();
}

function openSessionDetail(sessionId) {
  closeDetailFindBar();
  state.detailSessionId = Number(sessionId);
  state.detailStarredOnly = false;
  state.summaryEditing = false;
  state.summaryPanelOpen = false;
  switchView("detail");
  renderDetail({ autoOpenSummary: true });
}

function isSummaryGeneratingFor(sessionId) {
  return state.summaryGeneratingSessionId !== null && state.summaryGeneratingSessionId === Number(sessionId);
}

function setSummaryPanelOpen(open) {
  state.summaryPanelOpen = Boolean(open);
  $("detailSummaryPanel").classList.toggle("hidden", !state.summaryPanelOpen);
  $("btnGenSummary").classList.toggle("is-active", state.summaryPanelOpen);
  if (!state.summaryPanelOpen) {
    state.summaryEditing = false;
  }
}

function renderSummaryPanel(session) {
  const md = session?.summaryMarkdown?.trim() || "";
  const hasMd = Boolean(md);
  const isGenerating = isSummaryGeneratingFor(session?.id);
  const editing = state.summaryEditing && !isGenerating;

  $("detailSummaryPanel").classList.toggle("hidden", !state.summaryPanelOpen);
  $("btnGenSummary").classList.toggle("is-active", state.summaryPanelOpen);

  $("summaryReadView").classList.toggle("hidden", editing);
  $("summaryEditView").classList.toggle("hidden", !editing);

  $("btnSummaryEdit").disabled = isGenerating;
  $("btnSummaryCopy").disabled = !hasMd || isGenerating;
  $("btnSummaryRegen").disabled = isGenerating;

  const genBtn = $("btnGenSummary");
  if (genBtn) {
    genBtn.disabled = isGenerating;
    genBtn.innerHTML = isGenerating ? `${ICONS.sparkle}<span>生成中…</span>` : `${ICONS.sparkle}<span>总结</span>`;
  }

  if (editing) {
    $("summaryEditorInput").value = session?.summaryMarkdown || "";
    return;
  }

  $("summaryLoadingState").classList.toggle("hidden", !isGenerating);
  $("summaryEmptyState").classList.toggle("hidden", isGenerating || hasMd);

  const body = $("detailSummaryBody");
  if (!isGenerating && hasMd) {
    body.innerHTML = renderMarkdownWithMath(md);
    body.classList.remove("hidden");
    body.querySelectorAll(".math-block").forEach((block) => {
      block.onclick = async () => {
        const tex = block.dataset.tex || "";
        if (!tex) return;
        try {
          await navigator.clipboard.writeText(tex);
          showToast("已复制公式 LaTeX");
        } catch {
          showToast("复制失败");
        }
      };
    });
  } else {
    body.innerHTML = "";
    body.classList.add("hidden");
  }
}

async function runGenerateSummary() {
  if (state.summaryGeneratingSessionId !== null || !state.detailSessionId) return;
  const targetId = state.detailSessionId;
  const s = await store.getSession(targetId);
  const segs = await store.getSegmentsBySession(targetId);
  if (!s) return;

  state.summaryEditing = false;
  state.summaryGeneratingSessionId = targetId;
  setSummaryPanelOpen(true);
  renderSummaryPanel(s);

  try {
    const md = await generateSummaryWithFailover({
      courseName: s.courseName,
      sessionTitle: s.title,
      segments: segs,
      settings: state.settings,
    });
    const stillExists = await store.getSession(targetId);
    if (!stillExists) return;
    await store.updateSession(targetId, { summaryMarkdown: md });
    if (state.activeView === "detail" && state.detailSessionId === targetId) {
      showToast("AI 总结已生成");
    }
  } catch (err) {
    if (state.activeView === "detail" && state.detailSessionId === targetId) {
      showToast(`生成失败：${err.message}`);
    }
  } finally {
    if (state.summaryGeneratingSessionId === targetId) {
      state.summaryGeneratingSessionId = null;
    }
    if (state.activeView === "detail" && state.detailSessionId != null) {
      const latest = await store.getSession(state.detailSessionId);
      if (latest) renderSummaryPanel(latest);
    }
  }
}

function initSummaryResizer() {
  const handle = $("summaryResizer");
  const panel = $("detailSummaryPanel");
  if (!handle || !panel) return;
  try {
    const saved = Number(localStorage.getItem("arcflow_summary_width"));
    if (saved >= 320 && saved <= 760) {
      panel.style.setProperty("--summary-w", `${saved}px`);
    }
  } catch {}

  handle.addEventListener("mousedown", (ev) => {
    ev.preventDefault();
    handle.classList.add("dragging");
    const startX = ev.clientX;
    const startW = panel.getBoundingClientRect().width;
    const onMove = (e) => {
      const maxW = Math.min(760, window.innerWidth * 0.56);
      const next = Math.max(320, Math.min(maxW, Math.round(startW + (startX - e.clientX))));
      panel.style.setProperty("--summary-w", `${next}px`);
    };
    const onUp = () => {
      handle.classList.remove("dragging");
      document.removeEventListener("mousemove", onMove);
      document.removeEventListener("mouseup", onUp);
      try {
        localStorage.setItem("arcflow_summary_width", String(Math.round(panel.getBoundingClientRect().width)));
      } catch {}
    };
    document.addEventListener("mousemove", onMove);
    document.addEventListener("mouseup", onUp);
  });
}

async function renderDetail({ autoOpenSummary = false } = {}) {
  if (!state.detailSessionId) return;
  const myToken = ++detailRenderToken;
  const targetId = state.detailSessionId;
  const session = await store.getSession(targetId);
  const segs = await store.getSegmentsBySession(targetId);
  if (myToken !== detailRenderToken || state.detailSessionId !== targetId) return;
  if (!session) return switchView("live");

  const degradedCount = segs.filter((s) => isDegradedSegment(s)).length;
  const starredCount = segs.filter((s) => s.isStarred).length;

  $("detailTitle").textContent = session.title;
  $("detailMetaLine").textContent = `${session.courseName} · ${new Date(session.startedAt).toLocaleString("zh-CN", {
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
  })} · ${formatDuration(session.durationSec)} · ${segs.length} 句`;

  $("btnFilterAll").textContent = "全部";
  $("btnFilterStarred").textContent = starredCount > 0 ? `重点 (${starredCount})` : "重点";
  $("btnFilterAll").classList.toggle("active", !state.detailStarredOnly);
  $("btnFilterStarred").classList.toggle("active", state.detailStarredOnly);

  const polishBtn = $("btnBatchPolish");
  if (polishBtn && !polishBtn.disabled) {
    polishBtn.innerHTML = `${ICONS.wand}<span>${degradedCount > 0 ? `精译 (${degradedCount})` : "精译"}</span>`;
  }

  if (autoOpenSummary && session.summaryMarkdown?.trim() && window.innerWidth >= 1024) {
    state.summaryPanelOpen = true;
  }
  renderSummaryPanel(session);

  const displayed = state.detailStarredOnly ? segs.filter((s) => s.isStarred) : segs;
  const box = $("detailSegmentList");
  box.innerHTML = "";
  if (!displayed.length) {
    box.innerHTML = `<div class="sidebar-empty">${state.detailStarredOnly ? "暂无重点标记" : "暂无转写内容"}</div>`;
    return;
  }
  for (const seg of displayed) {
    box.appendChild(
      buildSegmentCard(seg, {
        onStar: toggleSegmentStar,
        onNote: openNoteModal,
        onRetranslate: (s) => retranslateSeg(s, session.courseId, session.courseName),
      })
    );
  }
  if (!$("detailFindBar").classList.contains("hidden") && $("detailSearchInput").value.trim()) {
    applyDetailSearch($("detailSearchInput").value);
  }
}

// ============================================================================
// Modals (Generic & Settings)
// ============================================================================
function openModal({ title, bodyEl, buttons }) {
  $("modalTitle").textContent = title;
  const body = $("modalBody");
  body.innerHTML = "";
  body.appendChild(bodyEl);
  const footer = $("modalFooter");
  footer.innerHTML = "";
  for (const b of buttons) {
    const btn = document.createElement("button");
    btn.className = b.className || "subtle-btn";
    btn.textContent = b.label;
    btn.onclick = () => b.onClick?.();
    footer.appendChild(btn);
  }
  $("modalBackdrop").classList.remove("hidden");
}

function closeModal() {
  $("modalBackdrop").classList.add("hidden");
}

function openSettings(pane) {
  if (pane) state.settingsPane = pane;
  syncSettingsUi();
  switchSettingsPane(state.settingsPane);
  $("settingsBackdrop").classList.remove("hidden");
  if (isMobileViewport()) setMobileSidebarOpen(false);
}

function closeSettings() {
  $("settingsBackdrop").classList.add("hidden");
  updateKeyIndicators();
  if (state.activeView === "glossary") renderGlossary();
}

function switchSettingsPane(pane) {
  state.settingsPane = pane;
  document.querySelectorAll(".settings-nav-item").forEach((b) => {
    b.classList.toggle("active", b.dataset.settingsPane === pane);
  });
  document.querySelectorAll(".settings-pane").forEach((p) => {
    p.classList.toggle("active", p.id === `pane-${pane}`);
  });
}

function openTermInfoModal(term) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <div style="font-size:15px;font-weight:500">${escapeHtml(term.chineseTranslation)}</div>
    ${term.notes ? `<div class="muted">${escapeHtml(term.notes)}</div>` : ""}
  `;
  openModal({
    title: term.englishTerm,
    bodyEl: wrap,
    buttons: [{ label: "关闭", className: "cta-btn btn-sm", onClick: closeModal }],
  });
}

function openNoteModal(seg) {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <textarea id="modalNoteInput" class="textarea" placeholder="添加课堂笔记…">${escapeHtml(seg.userNote || "")}</textarea>
  `;
  openModal({
    title: "课堂笔记",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      {
        label: "保存",
        className: "cta-btn btn-sm",
        onClick: async () => {
          const val = wrap.querySelector("#modalNoteInput").value.trim();
          await store.updateSegment(seg.id, { userNote: val });
          seg.userNote = val;
          closeModal();
          if (state.activeView === "detail") renderDetail();
          else upsertLiveSegmentCard(seg);
        },
      },
    ],
  });
  setTimeout(() => wrap.querySelector("#modalNoteInput")?.focus(), 20);
}

// ============================================================================
// Glossary Workspace
// ============================================================================
function renderGlossary() {
  const tabs = $("glossaryCourseTabs");
  tabs.innerHTML = state.courses
    .map(
      (c) => {
        const cid = Number(c.id);
        return `<button class="course-tab ${cid === state.glossaryCourseId ? "active" : ""}" data-cid="${escapeHtml(String(cid))}">${escapeHtml(
          c.name
        )}</button>`;
      }
    )
    .join("");
  tabs.querySelectorAll(".course-tab").forEach((btn) => {
    btn.onclick = () => {
      state.glossaryCourseId = Number(btn.dataset.cid);
      renderGlossary();
    };
  });

  const delBtn = $("btnDeleteCourse");
  if (delBtn) delBtn.disabled = state.courses.length <= 1;

  const { courseTerms, generalTerms } = getCourseAndGeneralTerms(state.glossaryCourseId);
  const budget = selectKeytermBudget(courseTerms, generalTerms, state.settings.deepgramModel);
  $("budgetLabel").textContent = `${budget.selectedCount} 词 · ${budget.estimatedTokens}/${budget.tokenLimit}`;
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
  if (!filtered.length) {
    list.innerHTML = `<div class="sidebar-empty">暂无匹配术语</div>`;
    return;
  }

  for (const term of filtered) {
    const row = document.createElement("div");
    row.className = "term-row";
    row.innerHTML = `
      <div class="term-main">
        <div class="term-line">
          <span class="term-en">${escapeHtml(term.englishTerm)}</span>
          <span class="term-zh">${escapeHtml(term.chineseTranslation)}</span>
        </div>
        ${term.notes ? `<div class="term-note">${escapeHtml(term.notes)}</div>` : ""}
      </div>
      <div class="term-right">
        ${term.boostInAsr ? '<span class="tag">热词</span>' : ""}
        ${term.keepEnglish ? '<span class="tag">保留英文</span>' : ""}
        <div class="term-row-ops">
          <button class="icon-btn icon-btn-sm" data-act="edit" title="编辑" aria-label="编辑">${ICONS.note}</button>
          <button class="icon-btn icon-btn-sm danger-ico-btn" data-act="del" title="删除" aria-label="删除">${ICONS.trash}</button>
        </div>
      </div>
    `;
    row.querySelector('[data-act="edit"]').onclick = () => openTermEditModal(term);
    row.querySelector('[data-act="del"]').onclick = async () => {
      await store.deleteTerm(term.id);
      await loadGlossaryData();
      renderGlossary();
    };
    list.appendChild(row);
  }
}

function openTermEditModal(term = null) {
  const wrap = document.createElement("div");
  wrap.className = "field-group";
  wrap.style.gap = "12px";
  wrap.innerHTML = `
    <div class="field-group">
      <label class="field-label" for="tEn">英文术语</label>
      <input id="tEn" class="input" value="${escapeHtml(term?.englishTerm || "")}" placeholder="SiC MOSFET">
    </div>
    <div class="field-group">
      <label class="field-label" for="tZh">中文译名</label>
      <input id="tZh" class="input" value="${escapeHtml(term?.chineseTranslation || "")}" placeholder="碳化硅场效应管">
    </div>
    <div class="field-group">
      <label class="field-label" for="tNote">备注</label>
      <input id="tNote" class="input" value="${escapeHtml(term?.notes || "")}" placeholder="可选">
    </div>
    <label class="setting-row"><span class="setting-label">译文保留英文</span><input id="tKeep" type="checkbox" class="toggle" ${
      term?.keepEnglish !== false ? "checked" : ""
    }></label>
    <label class="setting-row"><span class="setting-label">加入 ASR 热词</span><input id="tBoost" type="checkbox" class="toggle" ${
      term?.boostInAsr !== false ? "checked" : ""
    }></label>
  `;
  openModal({
    title: term ? "编辑术语" : "添加术语",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      {
        label: "保存",
        className: "cta-btn btn-sm",
        onClick: async () => {
          const en = wrap.querySelector("#tEn").value.trim();
          const zh = wrap.querySelector("#tZh").value.trim();
          if (!en || !zh) return showToast("请填写中英文术语");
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
          showToast(`已保存 ${en}`);
        },
      },
    ],
  });
}

function openNewCourseModal() {
  const wrap = document.createElement("div");
  wrap.className = "field-group";
  wrap.style.gap = "12px";
  wrap.innerHTML = `
    <div class="field-group">
      <label class="field-label" for="cName">课程名称</label>
      <input id="cName" class="input" placeholder="电力系统分析">
    </div>
    <div class="field-group">
      <label class="field-label" for="cDomain">领域</label>
      <input id="cDomain" class="input" value="Electrical Engineering & EV">
    </div>
  `;
  openModal({
    title: "新建课程",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      {
        label: "创建",
        className: "cta-btn btn-sm",
        onClick: async () => {
          const name = wrap.querySelector("#cName").value.trim();
          if (!name) return showToast("请输入课程名称");
          const newId = await store.addCourse({
            name,
            domain: wrap.querySelector("#cDomain").value,
            description: "",
          });
          state.glossaryCourseId = newId;
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已创建 ${name}`);
        },
      },
    ],
  });
  setTimeout(() => wrap.querySelector("#cName")?.focus(), 20);
}

function openDeleteCourseModal() {
  if (state.courses.length <= 1) return showToast("至少保留一个课程");
  const course = state.courses.find((c) => c.id === state.glossaryCourseId);
  if (!course) return;
  if (state.isRunning && state.courseId === course.id) {
    return showToast("请先结束当前录制");
  }
  const termCount = state.allTerms.filter((t) => t.courseId === course.id).length;
  const wrap = document.createElement("div");
  wrap.innerHTML = `<p style="margin:0;line-height:1.55">删除「<strong>${escapeHtml(
    course.name
  )}</strong>」及其 ${termCount} 条术语？历史课堂记录不受影响。</p>`;
  openModal({
    title: "删除课程",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      {
        label: "删除",
        className: "danger-btn btn-sm",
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
          showToast(`已删除 ${course.name}`);
        },
      },
    ],
  });
}

function openCsvImportModal() {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <textarea id="csvInput" class="textarea" placeholder="每行一条：英文,中文,备注&#10;PMSM,永磁同步电机&#10;SOC,荷电状态"></textarea>
  `;
  openModal({
    title: "批量导入",
    bodyEl: wrap,
    buttons: [
      { label: "取消", className: "subtle-btn btn-sm", onClick: closeModal },
      {
        label: "导入",
        className: "cta-btn btn-sm",
        onClick: async () => {
          const lines = wrap
            .querySelector("#csvInput")
            .value.split(/\r?\n/)
            .map((l) => l.trim())
            .filter(Boolean);
          const batch = [];
          for (const line of lines) {
            const parts = line
              .split(/[,，\t=]/)
              .map((p) => p.trim())
              .filter(Boolean);
            if (parts.length >= 2) {
              batch.push({ englishTerm: parts[0], chineseTranslation: parts[1], notes: parts[2] || "" });
            }
          }
          if (!batch.length) return showToast("未识别到有效内容");
          const added = await store.bulkInsertTerms(state.glossaryCourseId, batch);
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已导入 ${added} 条`);
        },
      },
    ],
  });
}

function openAiExtractModal() {
  const course = state.courses.find((c) => c.id === state.glossaryCourseId);
  const wrap = document.createElement("div");
  wrap.className = "slide-drop-zone";
  wrap.innerHTML = `
    <div class="slide-upload-bar">
      <input type="file" id="slideFileInput" accept=".pdf,.pptx,.docx,.txt,.md,.markdown,.srt,.csv" hidden>
      <button type="button" id="btnPickSlideFile" class="subtle-btn btn-sm">导入课件文件</button>
      <span class="slide-file-hint">支持 PDF / PPTX / DOCX / TXT / MD，可拖拽至此</span>
    </div>
    <div id="slideFileBadge" class="slide-file-badge hidden"></div>
    <textarea id="slideInput" class="textarea" placeholder="粘贴英文课件文本，或点击上方导入课件文件…"></textarea>
    <div id="extractStatus" class="muted"></div>
    <div id="extractResults"></div>
  `;
  let extracted = [];
  let isBusy = false;
  let dragDepth = 0;

  const fileInput = wrap.querySelector("#slideFileInput");
  const pickBtn = wrap.querySelector("#btnPickSlideFile");
  const badge = wrap.querySelector("#slideFileBadge");
  const inputEl = wrap.querySelector("#slideInput");
  const status = wrap.querySelector("#extractStatus");
  const resultsEl = wrap.querySelector("#extractResults");

  const setBusy = (flag) => {
    isBusy = flag;
    pickBtn.disabled = flag;
    const footer = $("modalFooter");
    if (footer) {
      footer.querySelectorAll("button").forEach((btn) => {
        if (btn.textContent === "提取" || btn.textContent === "添加选中") {
          btn.disabled = flag;
        }
      });
    }
  };

  const handleFile = async (file) => {
    if (!file || isBusy) return;
    extracted = [];
    resultsEl.innerHTML = "";
    setBusy(true);
    pickBtn.textContent = "解析中…";
    status.textContent = "正在本地解析课件…";
    badge.classList.add("hidden");
    try {
      const doc = await extractSlideFile(file);
      inputEl.value = doc.text;
      const suffix = doc.truncated ? "（已截取前部分）" : "";
      badge.textContent = `已导入：${doc.fileName} · ${doc.unitCount} ${doc.unitLabel} · ${doc.text.length} 字${suffix}`;
      badge.classList.remove("hidden");
      status.textContent = "解析完成，点击「提取」交由 AI 识别专业术语";
    } catch (err) {
      status.textContent = `解析失败：${err.message}`;
    } finally {
      setBusy(false);
      pickBtn.textContent = "导入课件文件";
    }
  };

  pickBtn.onclick = () => {
    fileInput.value = "";
    fileInput.click();
  };
  fileInput.onchange = () => {
    const f = fileInput.files?.[0];
    if (f) handleFile(f);
  };
  wrap.addEventListener("dragenter", (ev) => {
    ev.preventDefault();
    dragDepth++;
    wrap.classList.add("slide-drop-active");
  });
  wrap.addEventListener("dragover", (ev) => {
    ev.preventDefault();
  });
  wrap.addEventListener("dragleave", () => {
    dragDepth = Math.max(0, dragDepth - 1);
    if (dragDepth === 0) {
      wrap.classList.remove("slide-drop-active");
    }
  });
  wrap.addEventListener("drop", (ev) => {
    ev.preventDefault();
    dragDepth = 0;
    wrap.classList.remove("slide-drop-active");
    const f = ev.dataTransfer?.files?.[0];
    if (f) handleFile(f);
  });

  const doExtract = async () => {
    if (isBusy) return;
    const text = inputEl.value.trim();
    if (!text) return showToast("请先导入课件文件或粘贴文本");
    setBusy(true);
    status.textContent = "提取中…";
    try {
      extracted = await extractTermsWithFailover({
        slideText: text,
        courseName: course?.name || "课程",
        settings: state.settings,
      });
      status.textContent = `已提取 ${extracted.length} 条`;
      resultsEl.innerHTML = extracted
        .map(
          (t, i) => `
          <label class="extract-item">
            <input type="checkbox" checked data-ex-idx="${i}">
            <div>
              <div><strong>${escapeHtml(t.englishTerm)}</strong> · ${escapeHtml(t.chineseTranslation)}</div>
              ${t.notes ? `<div class="muted">${escapeHtml(t.notes)}</div>` : ""}
            </div>
          </label>
        `
        )
        .join("");
    } catch (err) {
      status.textContent = `失败：${err.message}`;
    } finally {
      setBusy(false);
    }
  };

  openModal({
    title: "AI 课件提取",
    bodyEl: wrap,
    buttons: [
      { label: "关闭", className: "subtle-btn btn-sm", onClick: closeModal },
      { label: "提取", className: "subtle-btn btn-sm", onClick: doExtract },
      {
        label: "添加选中",
        className: "cta-btn btn-sm",
        onClick: async () => {
          if (!extracted.length) return showToast("请先点击提取");
          const chosen = [];
          wrap.querySelectorAll("input[data-ex-idx]:checked").forEach((chk) => {
            chosen.push(extracted[Number(chk.dataset.exIdx)]);
          });
          if (!chosen.length) return showToast("请至少勾选一项");
          const added = await store.bulkInsertTerms(state.glossaryCourseId, chosen);
          await loadGlossaryData();
          closeModal();
          renderGlossary();
          showToast(`已添加 ${added} 条`);
        },
      },
    ],
  });
}

// ============================================================================
// Settings Sync
// ============================================================================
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

  document.querySelectorAll("[data-trans-mode]").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.transMode === s.translationMode);
  });

  const presetLabel = (p) => (p.id === "zhipu" ? "智谱 GLM" : p.name);
  const matchesNamed = LLM_PRESETS.some((p) => p.baseUrl && (s.llmBaseUrl || "").startsWith(p.baseUrl));
  const presetRow = $("llmPresetRow");
  presetRow.innerHTML = LLM_PRESETS.map((p) => {
    const isActive = (p.baseUrl && (s.llmBaseUrl || "").startsWith(p.baseUrl)) || (!p.baseUrl && !matchesNamed);
    return `<button class="preset-chip ${isActive ? "active" : ""}" data-preset="${p.id}" title="${escapeHtml(p.name)}">${presetLabel(p)}</button>`;
  }).join("");
  presetRow.querySelectorAll(".preset-chip").forEach((btn) => {
    btn.onclick = () => {
      const p = LLM_PRESETS.find((x) => x.id === btn.dataset.preset);
      if (!p) return;
      if (p.baseUrl) {
        state.settings = saveSettings({ llmBaseUrl: p.baseUrl, llmModel: p.model });
        syncSettingsUi();
      } else {
        if (matchesNamed) {
          state.settings = saveSettings({ llmBaseUrl: "" });
          syncSettingsUi();
        }
        $("setLlmUrl").focus();
      }
      updateDockModelPill();
    };
  });

  $("setLlmUrl").value = s.llmBaseUrl || "";
  $("setLlmModel").value = s.llmModel || "";
  $("setLlmKey").value = s.llmApiKey || "";

  $("setBackupEnabled").checked = Boolean(s.backupLlmEnabled);
  $("backupLlmPanel").classList.toggle("hidden", !s.backupLlmEnabled);
  $("btnToggleBackupKey").innerHTML = $("setBackupKey").type === "password" ? ICONS.eye : ICONS.eyeOff;

  const bkMatchesNamed = LLM_PRESETS.some((p) => p.baseUrl && (s.backupLlmBaseUrl || "").startsWith(p.baseUrl));
  const bkPresetRow = $("backupPresetRow");
  bkPresetRow.innerHTML = LLM_PRESETS.map((p) => {
    const isActive =
      (p.baseUrl && (s.backupLlmBaseUrl || "").startsWith(p.baseUrl)) || (!p.baseUrl && !bkMatchesNamed);
    return `<button class="preset-chip ${isActive ? "active" : ""}" data-bk-preset="${p.id}" title="${escapeHtml(p.name)}">${presetLabel(p)}</button>`;
  }).join("");
  bkPresetRow.querySelectorAll(".preset-chip").forEach((btn) => {
    btn.onclick = () => {
      const p = LLM_PRESETS.find((x) => x.id === btn.dataset.bkPreset);
      if (!p) return;
      if (p.baseUrl) {
        state.settings = saveSettings({ backupLlmBaseUrl: p.baseUrl, backupLlmModel: p.model });
        syncSettingsUi();
      } else {
        if (bkMatchesNamed) {
          state.settings = saveSettings({ backupLlmBaseUrl: "" });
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
  $("setKeepScreenOn").checked = s.keepScreenOn;
  applyTheme();
}

// ============================================================================
// Event Bindings
// ============================================================================
function bindEvents() {
  // Sidebar toggles
  $("btnSidebarClose").onclick = toggleSidebar;
  $("btnSidebarOpen").onclick = toggleSidebar;
  $("sidebarBackdrop").onclick = () => setMobileSidebarOpen(false);

  // Primary navigation
  const goNewOrLive = () => {
    if (!state.isRunning) {
      state.activeFolderId = null;
      if (state.segments.length > 0) {
        resetLiveCanvas();
      }
    }
    switchView("live");
  };
  $("btnBrandHome").onclick = () => {
    if (!state.isRunning) state.activeFolderId = null;
    switchView("live");
  };
  $("btnNewSession").onclick = goNewOrLive;
  $("btnClearActiveFolder").onclick = () => selectActiveFolder(null);
  $("btnNavGlossary").onclick = () => switchView("glossary");
  $("btnOpenSettings").onclick = () => openSettings(state.settings.deepgramApiKey?.trim() ? state.settingsPane : "asr");
  $("btnGoSettings").onclick = () => {
    openSettings("asr");
    setTimeout(() => $("setDgKey").focus(), 20);
  };
  $("btnDockModelPill").onclick = () => openSettings("llm");
  $("btnOpenSavedDetail").onclick = () => {
    if (state.sessionId) openSessionDetail(state.sessionId);
  };

  // Custom popover dropdown triggers
  $("btnHeaderCourse").onclick = (ev) => {
    ev.stopPropagation();
    toggleDropdown("headerCourseDropdown");
  };
  $("btnDockCourse").onclick = (ev) => {
    ev.stopPropagation();
    toggleDropdown("dockCourseDropdown");
  };
  $("btnExportMenu").onclick = (ev) => {
    ev.stopPropagation();
    toggleDropdown("exportDropdown");
  };
  document.addEventListener("click", (ev) => {
    if (!ev.target.closest(".dropdown")) closeAllDropdowns();
    if (!ev.target.closest("#contextMenu") && !ev.target.closest(".row-more-btn")) {
      closeContextMenu();
    }
  });
  $("sidebarHistory").addEventListener("scroll", closeContextMenu);
  window.addEventListener("resize", closeContextMenu);

  // New folder & drop-out-of-folder zone
  $("btnNewFolder").onclick = () => openNewFolderModal();
  const rootDrop = $("historyList");
  rootDrop.addEventListener("dragover", (ev) => {
    if (draggedSessionId == null) return;
    ev.preventDefault();
    rootDrop.classList.add("drag-over");
  });
  rootDrop.addEventListener("dragleave", () => rootDrop.classList.remove("drag-over"));
  rootDrop.addEventListener("drop", async (ev) => {
    ev.preventDefault();
    rootDrop.classList.remove("drag-over");
    const sid = draggedSessionId ?? Number(ev.dataTransfer?.getData("text/plain"));
    if (!sid) return;
    await store.updateSession(sid, { folderId: null });
    await renderSidebarHistory();
    showToast("已移出文件夹");
  });

  // Topbar layout, typography & theme
  $("btnLayoutToggle").onclick = toggleSplitLayout;
  $("btnFontDec").onclick = () => {
    const v = Math.max(14, (state.settings.fontSizePx || 17) - 1);
    state.settings = saveSettings({ fontSizePx: v });
    $("setFontSize").value = v;
    $("valFontSize").textContent = v;
    applyFontSizeToOpenViews();
  };
  $("btnFontInc").onclick = () => {
    const v = Math.min(26, (state.settings.fontSizePx || 17) + 1);
    state.settings = saveSettings({ fontSizePx: v });
    $("setFontSize").value = v;
    $("valFontSize").textContent = v;
    applyFontSizeToOpenViews();
  };
  $("btnThemeToggle").onclick = () => {
    state.settings = saveSettings({ darkMode: !state.settings.darkMode });
    applyTheme();
  };

  // Live scrolling & transport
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
    if (latest) {
      await toggleSegmentStar(latest);
      showToast(latest.isStarred ? "已标重点" : "已取消重点");
    }
  };

  // Glossary actions
  $("btnNewCourse").onclick = openNewCourseModal;
  $("btnDeleteCourse").onclick = openDeleteCourseModal;
  $("btnAddTerm").onclick = () => openTermEditModal(null);
  $("btnCsvImport").onclick = openCsvImportModal;
  $("btnAiExtract").onclick = openAiExtractModal;
  $("glossarySearch").oninput = renderGlossary;

  // Sidebar search
  $("historySearch").oninput = renderSidebarHistory;

  // Detail actions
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
    openRenameSessionModal(s);
  };

  $("btnBatchPolish").onclick = async () => {
    if (batchPolishSessionId !== null) {
      showToast("已有精译任务进行中，请稍候");
      return;
    }
    const targetSessionId = state.detailSessionId;
    const s = await store.getSession(targetSessionId);
    const segs = await store.getSegmentsBySession(targetSessionId);
    if (!s || !segs.length) return;
    const hasLlm = Boolean(
      state.settings.llmApiKey?.trim() ||
        (state.settings.backupLlmEnabled && state.settings.backupLlmApiKey?.trim())
    );
    if (!hasLlm) {
      openSettings("llm");
      showToast("请先填写 LLM API Key");
      return;
    }
    const degraded = segs.filter((x) => isDegradedSegment(x));
    const targets = degraded.length > 0 ? degraded : segs;
    const { courseTerms, generalTerms } = getCourseAndGeneralTerms(s.courseId);
    const glossary = [...courseTerms, ...generalTerms];
    const polishSettings = { ...state.settings, translationMode: "LLM_ONLY" };

    const btn = $("btnBatchPolish");
    btn.disabled = true;
    batchPolishSessionId = targetSessionId;
    batchPolishCancelled = false;
    let okCount = 0;
    const segMap = new Map(segs.map((x) => [x.id, { ...x }]));

    try {
      for (let i = 0; i < targets.length; i++) {
        if (batchPolishCancelled || !(await store.getSession(targetSessionId))) {
          break;
        }
        const seg = targets[i];
        if (state.activeView === "detail" && state.detailSessionId === targetSessionId) {
          btn.innerHTML = `${ICONS.wand}<span>${i + 1}/${targets.length}</span>`;
        }
        const pos = segs.findIndex((x) => x.id === seg.id);
        const ctx =
          pos > 0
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
        if (!outcome.isError && !batchPolishCancelled) {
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
      if (!batchPolishCancelled) {
        showToast(`已精译 ${okCount}/${targets.length} 句`);
      }
    } catch (err) {
      showToast(`精译中断：${err.message}`);
    } finally {
      batchPolishSessionId = null;
      batchPolishCancelled = false;
      btn.disabled = false;
      if (state.activeView === "detail" && state.detailSessionId === targetSessionId) {
        renderDetail();
      }
    }
  };

  $("btnGenSummary").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    if (!s) return;
    if (s.summaryMarkdown?.trim()) {
      setSummaryPanelOpen(!state.summaryPanelOpen);
      renderSummaryPanel(s);
    } else {
      await runGenerateSummary();
    }
  };
  $("btnSummaryGenerateInline").onclick = runGenerateSummary;
  $("btnSummaryRegen").onclick = runGenerateSummary;
  $("btnSummaryClose").onclick = () => setSummaryPanelOpen(false);
  $("btnSummaryCopy").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    if (!s?.summaryMarkdown?.trim()) return;
    try {
      await navigator.clipboard.writeText(s.summaryMarkdown);
      showToast("已复制总结 Markdown");
    } catch {
      showToast("复制失败");
    }
  };
  $("btnSummaryEdit").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    if (!s) return;
    state.summaryEditing = !state.summaryEditing;
    renderSummaryPanel(s);
    if (state.summaryEditing) {
      setTimeout(() => $("summaryEditorInput")?.focus(), 20);
    }
  };
  $("btnSummaryCancelEdit").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    state.summaryEditing = false;
    if (s) renderSummaryPanel(s);
  };
  $("btnSummarySaveEdit").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    if (!s) return;
    const val = $("summaryEditorInput").value.trim();
    await store.updateSession(s.id, { summaryMarkdown: val });
    s.summaryMarkdown = val;
    state.summaryEditing = false;
    renderSummaryPanel(s);
    showToast("已保存");
  };

  $("exportMenu").querySelectorAll("[data-export-fmt]").forEach((btn) => {
    btn.onclick = async () => {
      const fmt = btn.dataset.exportFmt;
      closeAllDropdowns();
      if (!fmt) return;
      const s = await store.getSession(state.detailSessionId);
      const segs = await store.getSegmentsBySession(state.detailSessionId);
      if (!s) return;
      const result = await shareOrDownloadExport(s, segs, fmt);
      if (result === "downloaded") showToast(`已导出 .${fmt}`);
    };
  });

  // Settings Modal controls
  $("btnCloseSettings").onclick = closeSettings;
  $("settingsBackdrop").addEventListener("click", (ev) => {
    if (ev.target === $("settingsBackdrop")) closeSettings();
  });
  document.querySelectorAll("[data-settings-pane]").forEach((btn) => {
    btn.onclick = () => switchSettingsPane(btn.dataset.settingsPane);
  });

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
  $("btnToggleBackupKey").onclick = () => {
    const inp = $("setBackupKey");
    inp.type = inp.type === "password" ? "text" : "password";
    $("btnToggleBackupKey").innerHTML = inp.type === "password" ? ICONS.eye : ICONS.eyeOff;
  };

  $("setDgKey").oninput = (ev) => {
    state.settings = saveSettings({ deepgramApiKey: ev.target.value.trim() });
    updateKeyIndicators();
  };
  document.querySelectorAll("[data-dg-model]").forEach((btn) => {
    btn.onclick = () => {
      state.settings = saveSettings({ deepgramModel: btn.dataset.dgModel });
      syncSettingsUi();
      updateDockModelPill();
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

  document.querySelectorAll("[data-trans-mode]").forEach((btn) => {
    btn.onclick = () => {
      state.settings = saveSettings({ translationMode: btn.dataset.transMode });
      syncSettingsUi();
      updateDockModelPill();
    };
  });
  $("setLlmUrl").oninput = (ev) => {
    state.settings = saveSettings({ llmBaseUrl: ev.target.value.trim() });
    updateDockModelPill();
  };
  $("setLlmModel").oninput = (ev) => {
    state.settings = saveSettings({ llmModel: ev.target.value.trim() });
    updateDockModelPill();
  };
  $("setLlmKey").oninput = (ev) => {
    state.settings = saveSettings({ llmApiKey: ev.target.value.trim() });
    updateDockModelPill();
  };
  $("setBackupEnabled").onchange = (ev) => {
    state.settings = saveSettings({ backupLlmEnabled: ev.target.checked });
    $("backupLlmPanel").classList.toggle("hidden", !ev.target.checked);
    updateDockModelPill();
  };
  $("setBackupUrl").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmBaseUrl: ev.target.value.trim() });
  };
  $("setBackupModel").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmModel: ev.target.value.trim() });
  };
  $("setBackupKey").oninput = (ev) => {
    state.settings = saveSettings({ backupLlmApiKey: ev.target.value.trim() });
    updateDockModelPill();
  };

  $("btnSetDark").onclick = () => {
    state.settings = saveSettings({ darkMode: true });
    applyTheme();
  };
  $("btnSetLight").onclick = () => {
    state.settings = saveSettings({ darkMode: false });
    applyTheme();
  };
  $("setFontSize").oninput = (ev) => {
    const v = Number(ev.target.value);
    $("valFontSize").textContent = v;
    state.settings = saveSettings({ fontSizePx: v });
    applyFontSizeToOpenViews();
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
    out.textContent = "连接中…";
    try {
      const msg = await testDeepgramConnection(state.settings.deepgramApiKey, state.settings.deepgramModel);
      out.className = "test-result ok";
      out.textContent = msg;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = err.message;
    } finally {
      btn.disabled = false;
    }
  };

  $("btnTestLlm").onclick = async () => {
    const btn = $("btnTestLlm");
    const out = $("testLlmResult");
    btn.disabled = true;
    out.className = "test-result";
    out.textContent = "测试中…";
    try {
      const msg = await testLlmTranslation({
        baseUrl: state.settings.llmBaseUrl,
        apiKey: state.settings.llmApiKey,
        model: state.settings.llmModel,
        glossary: state.allTerms,
      });
      out.className = "test-result ok";
      out.textContent = msg;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = err.message;
    } finally {
      btn.disabled = false;
    }
  };

  $("btnTestBackupLlm").onclick = async () => {
    const btn = $("btnTestBackupLlm");
    const out = $("testBackupLlmResult");
    btn.disabled = true;
    out.className = "test-result";
    out.textContent = "测试中…";
    try {
      const msg = await testLlmTranslation({
        baseUrl: state.settings.backupLlmBaseUrl,
        apiKey: state.settings.backupLlmApiKey,
        model: state.settings.backupLlmModel,
        glossary: state.allTerms,
      });
      out.className = "test-result ok";
      out.textContent = msg;
    } catch (err) {
      out.className = "test-result err";
      out.textContent = err.message;
    } finally {
      btn.disabled = false;
    }
  };

  // In-session find bar controls
  $("btnDetailSearch").onclick = () => {
    if ($("detailFindBar").classList.contains("hidden")) openDetailFindBar();
    else closeDetailFindBar();
  };
  $("detailSearchInput").oninput = (ev) => applyDetailSearch(ev.target.value);
  $("detailSearchInput").addEventListener("keydown", (ev) => {
    if (ev.key === "Enter") {
      ev.preventDefault();
      focusDetailMatch(detailFindIdx + (ev.shiftKey ? -1 : 1));
    } else if (ev.key === "Escape") {
      ev.preventDefault();
      closeDetailFindBar();
    }
  });
  $("btnFindPrev").onclick = () => focusDetailMatch(detailFindIdx - 1);
  $("btnFindNext").onclick = () => focusDetailMatch(detailFindIdx + 1);
  $("btnFindClose").onclick = closeDetailFindBar;

  // Backup export & import
  $("btnExportBackup").onclick = async () => {
    try {
      const backup = await store.exportBackup();
      const json = JSON.stringify(backup, null, 2);
      const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, "");
      const filename = `ArcFlow_backup_${stamp}.json`;
      const blob = new Blob([json], { type: "application/json;charset=utf-8" });
      if (typeof File === "function" && navigator.canShare) {
        try {
          const file = new File([blob], filename, { type: "application/json" });
          if (navigator.canShare({ files: [file] })) {
            await navigator.share({ files: [file], title: filename });
            showToast(`已导出备份（${backup.data.sessions.length} 堂课 · ${backup.data.terms.length} 条术语）`);
            return;
          }
        } catch (err) {
          if (err && err.name === "AbortError") return;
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
      showToast(`已导出备份（${backup.data.sessions.length} 堂课 · ${backup.data.terms.length} 条术语）`);
    } catch (err) {
      showToast(`导出失败：${err.message}`);
    }
  };
  $("btnImportBackup").onclick = () => {
    if (state.isRunning) {
      showToast("请先结束当前录制再导入备份");
      return;
    }
    $("backupFileInput").value = "";
    $("backupFileInput").click();
  };
  $("backupFileInput").onchange = async (ev) => {
    const file = ev.target.files?.[0];
    ev.target.value = "";
    if (!file) return;
    try {
      const text = await file.text();
      const parsed = JSON.parse(text);
      if (parsed?.schema !== "arcflow-backup") {
        throw new Error("不是有效的声弧备份文件");
      }
      if (!confirm("导入备份将覆盖当前本地记录与术语库（API Key 保持不变），确定继续？")) return;
      const stats = await store.importBackup(parsed);
      state.settings = loadSettings();
      state.activeFolderId = null;
      state.detailSessionId = null;
      applyTheme();
      await loadGlossaryData();
      syncSettingsUi();
      await renderSidebarHistory();
      closeSettings();
      switchView("live");
      showToast(`已恢复 ${stats.sessions} 堂课 · ${stats.terms} 条术语`);
    } catch (err) {
      showToast(`导入失败：${err.message}`);
    }
  };

  // Generic modal close
  $("btnModalClose").onclick = closeModal;
  $("modalBackdrop").addEventListener("click", (ev) => {
    if (ev.target === $("modalBackdrop")) closeModal();
  });

  // Keyboard shortcuts (Cursor / ChatGPT polish + Live Classroom Shortcuts)
  document.addEventListener("keydown", (ev) => {
    if (ev.key === "Escape") {
      if (!$("contextMenu").classList.contains("hidden")) {
        closeContextMenu();
      } else if (document.querySelector(".dropdown.open")) {
        closeAllDropdowns();
      } else if (!$("modalBackdrop").classList.contains("hidden")) {
        closeModal();
      } else if (!$("settingsBackdrop").classList.contains("hidden")) {
        closeSettings();
      } else if (!$("detailFindBar").classList.contains("hidden")) {
        closeDetailFindBar();
      } else if (document.body.classList.contains("mobile-sidebar-open")) {
        setMobileSidebarOpen(false);
      }
      return;
    }
    const mod = ev.metaKey || ev.ctrlKey;
    if (!mod) return;
    const tag = (ev.target?.tagName || "").toLowerCase();
    const editing = tag === "input" || tag === "textarea" || tag === "select";
    const modalOpen =
      !$("modalBackdrop").classList.contains("hidden") || !$("settingsBackdrop").classList.contains("hidden");
    const key = ev.key.toLowerCase();

    if (key === "b" && !editing && !modalOpen) {
      ev.preventDefault();
      toggleSidebar();
    } else if (ev.key === ",") {
      ev.preventDefault();
      openSettings();
    } else if (key === "f" && state.activeView === "detail" && !modalOpen) {
      ev.preventDefault();
      openDetailFindBar();
    } else if (key === "k" && state.isRunning && !editing && !modalOpen) {
      ev.preventDefault();
      const latest = state.segments[state.segments.length - 1];
      if (latest) {
        toggleSegmentStar(latest).then(() => {
          showToast(latest.isStarred ? "已标重点" : "已取消重点");
        });
      } else {
        showToast("暂无可标记句子");
      }
    } else if (ev.key === "." && state.isRunning && !editing && !modalOpen) {
      ev.preventDefault();
      togglePause();
    }
  });
}

async function init() {
  initEqualizer();
  initSummaryResizer();
  restoreSidebarPreference();
  applyTheme();
  bindEvents();
  await loadGlossaryData();
  syncSettingsUi();
  await renderSidebarHistory();
  switchView("live");

  window.addEventListener("beforeunload", (ev) => {
    if (state.isRunning) {
      ev.preventDefault();
      ev.returnValue = "";
    }
  });

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
}

init();
