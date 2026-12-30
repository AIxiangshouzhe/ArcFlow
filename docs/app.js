// Main UI controller for 声弧 · ArcFlow Web / PWA
import { BrowserAudioCapturer } from "./audio-capture.js";
import {
  buildDeepgramQueryParams,
  DeepgramClient,
  formatDuration,
  matchGlossary,
  selectKeytermBudget,
  shareOrDownloadExport,
  testDeepgramConnection,
  UtteranceAssembler,
} from "./core.js";
import { LLM_PRESETS, loadSettings, saveSettings, store } from "./storage.js";
import {
  extractTermsFromSlideText,
  generateLectureSummary,
  testLlmTranslation,
  translateSegment,
} from "./translator.js";

const $ = (id) => document.getElementById(id);

const state = {
  settings: loadSettings(),
  courses: [],
  allTerms: [],
  glossaryCourseId: null,
  activeTab: "live",
  detailSessionId: null,
  detailStarredOnly: false,
  // Live session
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
  $("metaThemeColor").content = state.settings.darkMode ? "#0A0F14" : "#F4F7FA";
  $("btnThemeToggle").textContent = state.settings.darkMode ? "☀" : "☾";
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
  const showNav = tab !== "detail";
  $("bottomNav").classList.toggle("hidden", !showNav);
  document.querySelectorAll(".nav-item").forEach((b) => {
    b.classList.toggle("active", b.dataset.tab === tab);
  });
  if (tab === "glossary") renderGlossary();
  if (tab === "history") renderHistory();
  if (tab === "settings") syncSettingsUi();
  if (tab === "live") updateMissingKeyBanner();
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

  $("liveCourseSelect").disabled = state.isRunning;
  $("btnStart").classList.toggle("hidden", state.isRunning);
  $("btnPause").classList.toggle("hidden", !state.isRunning);
  $("btnStarLatest").classList.toggle("hidden", !state.isRunning);
  $("btnStop").classList.toggle("hidden", !state.isRunning);
  $("btnPause").textContent = state.isPaused ? "▶ 继续" : "⏸ 暂停";
  $("interimBar").classList.toggle("hidden", !state.isRunning);
  $("liveEmpty").classList.toggle("hidden", state.segments.length > 0);
  $("liveEmptyTitle").textContent = state.isRunning ? "正在聆听老师发言…" : "准备就绪 · 声弧 ArcFlow";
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
      </div>
      <div class="seg-actions">
        <button class="icon-btn" data-act="retrans" title="重新翻译">↻</button>
        <button class="icon-btn" data-act="note" title="课堂笔记">✎</button>
        <button class="icon-btn ${seg.isStarred ? "starred" : ""}" data-act="star" title="标记重点">${
          seg.isStarred ? "★" : "☆"
        }</button>
      </div>
    </div>
    <div class="seg-en" style="font-size:${Math.max(13, fontSize - 3)}px">${escapeHtml(seg.englishText)}</div>
    <div class="seg-zh" style="font-size:${fontSize}px">${escapeHtml(seg.chineseText || "翻译中…")}</div>
    ${chipsHtml ? `<div class="term-chips">${chipsHtml}</div>` : ""}
    ${seg.userNote ? `<div class="seg-note">📝 ${escapeHtml(seg.userNote)}</div>` : ""}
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
  const generalId = state.courses[0]?.id;
  const generalTerms =
    generalId && generalId !== Number(courseId)
      ? state.allTerms.filter((t) => t.courseId === generalId)
      : [];
  return { courseTerms, generalTerms };
}

async function startLecture() {
  if (state.isRunning) return;
  if (!state.settings.deepgramApiKey?.trim()) {
    switchTab("settings");
    showToast("请先填写 Deepgram API Key");
    return;
  }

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

  // Initialize AudioContext inside user gesture FIRST for iOS Safari
  audioCapturer = new BrowserAudioCapturer({
    onFrame: (pcmBuffer, rms) => {
      $("audioMeterFill").style.width = `${Math.round(Math.min(1, rms) * 100)}%`;
      if (pcmBuffer && !state.isPaused) {
        deepgramClient?.sendAudio(pcmBuffer);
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
    onReconnectReplay: () => audioCapturer?.snapshotRecentAudio(),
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
        segmentCount: state.seqCounter,
      });
    }
  }, 1000);
}

function handleDeepgramEvent(event) {
  if (event.type === "Results") {
    const offsetMs = Number.isFinite(event.startSec)
      ? Math.max(0, Math.round(event.startSec * 1000))
      : Math.max(0, Date.now() - state.sessionStartMs);
    const out = assembler.onTranscript({
      transcript: event.transcript,
      isFinal: event.isFinal,
      speechFinal: event.speechFinal,
      eventStartOffsetMs: offsetMs,
    });
    $("interimText").textContent = state.isPaused ? "已暂停录音" : out.interimDisplayText || "等待语音输入…";
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "UtteranceEnd") {
    const fallbackMs = Number.isFinite(event.lastWordEndSec)
      ? Math.max(0, Math.round(event.lastWordEndSec * 1000))
      : Math.max(0, Date.now() - state.sessionStartMs);
    const out = assembler.onUtteranceEnd(fallbackMs);
    $("interimText").textContent = out.interimDisplayText || "等待语音输入…";
    if (out.finalizedUtterance) persistAndTranslate(out.finalizedUtterance);
  } else if (event.type === "Error") {
    state.statusMessage = event.message;
    updateLiveHeader();
  }
}

async function persistAndTranslate(utterance) {
  if (!state.sessionId) return;
  const { matchedTerms } = matchGlossary(utterance.text, state.courseGlossary);
  const matchedRefs = matchedTerms.map((t) => ({
    englishTerm: t.englishTerm,
    chineseTranslation: t.chineseTranslation,
    keepEnglish: t.keepEnglish,
    notes: t.notes,
  }));

  state.seqCounter++;
  const segObj = {
    sessionId: state.sessionId,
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
  await store.updateSession(state.sessionId, {
    durationSec: state.elapsedSeconds,
    segmentCount: state.seqCounter,
  });
  renderLiveTranscript();

  const outcome = await translateSegment({
    englishText: utterance.text,
    courseName: state.courseName,
    matchedTerms,
    recentContext: state.recentTurns.slice(-4),
    settings: state.settings,
  });

  await store.updateSegment(id, {
    chineseText: outcome.chineseText,
    translationEngine: outcome.engineLabel,
  });
  const localSeg = state.segments.find((s) => s.id === id);
  if (localSeg) {
    localSeg.chineseText = outcome.chineseText;
    localSeg.translationEngine = outcome.engineLabel;
  }
  if (!outcome.isError && outcome.chineseText) {
    state.recentTurns.push({ english: utterance.text, chinese: outcome.chineseText });
    if (state.recentTurns.length > 4) state.recentTurns.shift();
  }
  renderLiveTranscript();
}

function togglePause() {
  if (!state.isRunning) return;
  state.isPaused = !state.isPaused;
  if (audioCapturer) audioCapturer.isPaused = state.isPaused;
  if (state.isPaused) {
    const flushed = assembler.flushAll(Math.max(0, Date.now() - state.sessionStartMs));
    if (flushed) persistAndTranslate(flushed);
    $("audioMeterFill").style.width = "0%";
    $("interimText").textContent = "已暂停录音";
  } else {
    $("interimText").textContent = "等待语音输入…";
  }
  updateLiveHeader();
}

async function stopLecture() {
  if (!state.isRunning) return;
  const flushed = assembler.flushAll(Math.max(0, Date.now() - state.sessionStartMs));
  if (flushed) await persistAndTranslate(flushed);

  clearInterval(timerInterval);
  timerInterval = null;
  deepgramClient?.disconnect();
  deepgramClient = null;
  await audioCapturer?.stop();
  audioCapturer = null;

  if (state.sessionId) {
    await store.updateSession(state.sessionId, {
      endedAt: Date.now(),
      durationSec: state.elapsedSeconds,
      segmentCount: state.seqCounter,
    });
  }
  state.isRunning = false;
  state.isPaused = false;
  state.asrState = "idle";
  state.statusMessage = `课程已保存（共 ${state.seqCounter} 句）`;
  $("audioMeterFill").style.width = "0%";
  updateLiveHeader();
  showToast("课堂记录已保存到本机");
}

async function toggleSegmentStar(seg) {
  const next = !seg.isStarred;
  await store.updateSegment(seg.id, { isStarred: next });
  seg.isStarred = next;
  if (state.activeTab === "detail") renderDetail();
  else renderLiveTranscript();
}

async function retranslateSeg(seg, courseId, courseName) {
  const { courseTerms, generalTerms } = getCourseAndGeneralTerms(courseId);
  const { matchedTerms } = matchGlossary(seg.englishText, [...courseTerms, ...generalTerms]);
  const outcome = await translateSegment({
    englishText: seg.englishText,
    courseName,
    matchedTerms,
    recentContext: [],
    settings: state.settings,
  });
  await store.updateSegment(seg.id, {
    chineseText: outcome.chineseText,
    translationEngine: outcome.engineLabel,
  });
  seg.chineseText = outcome.chineseText;
  seg.translationEngine = outcome.engineLabel;
  showToast(`已重译（${outcome.engineLabel}）`);
  if (state.activeTab === "detail") renderDetail();
  else renderLiveTranscript();
}

// Modal helper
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
    <p><strong>标准译名：</strong>${escapeHtml(term.chineseTranslation)}</p>
    ${term.notes ? `<p><strong>说明：</strong>${escapeHtml(term.notes)}</p>` : ""}
    <p class="muted">${term.keepEnglish ? "翻译策略：保留英文括号（中文（English））" : "翻译策略：直接译为中文"}</p>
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
    <p class="muted">${escapeHtml(seg.chineseText || seg.englishText)}</p>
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
          else renderLiveTranscript();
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
          ${term.boostInAsr ? '<span class="badge">ASR 热词加权</span>' : ""}
          ${term.keepEnglish ? '<span class="badge amber">保留英文</span>' : ""}
        </div>
      </div>
      <div>
        <button class="icon-btn" data-act="edit">✎</button>
        <button class="icon-btn" data-act="del">🗑</button>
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
    <label class="switch-row"><span>译文保留英文括号</span><input id="tKeep" type="checkbox" class="toggle" ${
      term?.keepEnglish !== false ? "checked" : ""
    }></label>
    <label class="switch-row"><span>加入 Deepgram 热词</span><input id="tBoost" type="checkbox" class="toggle" ${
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

function openCsvImportModal() {
  const wrap = document.createElement("div");
  wrap.innerHTML = `
    <p class="muted">每行一条，支持英文逗号、Tab 或等号分隔：<br>SVPWM,空间矢量脉宽调制,逆变器调制</p>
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
    <p class="muted">粘贴本节课 PPT / 讲义英文文本，AI 自动提取适合「${escapeHtml(course?.name || "")}」的专业术语。</p>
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
      extracted = await extractTermsFromSlideText({
        slideText: text,
        courseName: course?.name || "EE & EV",
        baseUrl: state.settings.llmBaseUrl,
        apiKey: state.settings.llmApiKey,
        model: state.settings.llmModel,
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
      status.textContent = `❌ ${err.message}`;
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
        <div class="muted" style="margin-top:4px">${new Date(s.startedAt).toLocaleString("zh-CN")} · ${formatDuration(
      s.durationSec
    )} · ${s.segmentCount} 句</div>
        ${s.summaryMarkdown ? '<div style="margin-top:5px"><span class="badge amber">✨ 已生成 AI 总结</span></div>' : ""}
      </div>
      <button class="icon-btn" data-act="del" title="删除">🗑</button>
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

  $("detailTitle").textContent = session.title;
  $("btnFilterAll").textContent = `全部 (${segs.length})`;
  $("btnFilterStarred").textContent = `★ 仅看重点 (${segs.filter((s) => s.isStarred).length})`;
  $("btnFilterAll").classList.toggle("active", !state.detailStarredOnly);
  $("btnFilterStarred").classList.toggle("active", state.detailStarredOnly);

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

  const presetRow = $("llmPresetRow");
  presetRow.innerHTML = LLM_PRESETS.map(
    (p) =>
      `<button class="chip ${p.baseUrl && s.llmBaseUrl.startsWith(p.baseUrl) ? "active" : ""}" data-preset="${p.id}">${p.name}</button>`
  ).join("");
  presetRow.querySelectorAll(".chip").forEach((btn) => {
    btn.onclick = () => {
      const p = LLM_PRESETS.find((x) => x.id === btn.dataset.preset);
      if (p && p.baseUrl) {
        state.settings = saveSettings({ llmBaseUrl: p.baseUrl, llmModel: p.model });
        syncSettingsUi();
      }
    };
  });

  $("setLlmUrl").value = s.llmBaseUrl || "";
  $("setLlmModel").value = s.llmModel || "";
  $("setLlmKey").value = s.llmApiKey || "";

  $("setFontSize").value = s.fontSizePx;
  $("valFontSize").textContent = s.fontSizePx;
  $("setDarkMode").checked = s.darkMode;
  $("setKeepScreenOn").checked = s.keepScreenOn;
}

function bindEvents() {
  // Navigation
  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.onclick = () => switchTab(btn.dataset.tab);
  });
  $("btnGoSettings").onclick = () => switchTab("settings");
  $("iosBannerClose").onclick = () => {
    localStorage.setItem("arcflow_ios_banner_dismissed", "1");
    $("iosInstallBanner").classList.add("hidden");
  };

  // Live topbar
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

  // Smart scroll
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

  // Transport controls
  $("btnStart").onclick = startLecture;
  $("btnPause").onclick = togglePause;
  $("btnStop").onclick = stopLecture;
  $("btnStarLatest").onclick = async () => {
    const latest = state.segments[state.segments.length - 1];
    if (latest) await toggleSegmentStar(latest);
  };

  // Glossary
  $("btnNewCourse").onclick = openNewCourseModal;
  $("btnAddTerm").onclick = () => openTermEditModal(null);
  $("btnCsvImport").onclick = openCsvImportModal;
  $("btnAiExtract").onclick = openAiExtractModal;
  $("glossarySearch").oninput = renderGlossary;

  // History & Detail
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
  $("btnGenSummary").onclick = async () => {
    const s = await store.getSession(state.detailSessionId);
    const segs = await store.getSegmentsBySession(state.detailSessionId);
    if (!s) return;
    $("btnGenSummary").disabled = true;
    $("btnGenSummary").textContent = "生成中…";
    try {
      const md = await generateLectureSummary({
        courseName: s.courseName,
        sessionTitle: s.title,
        segments: segs,
        baseUrl: state.settings.llmBaseUrl,
        apiKey: state.settings.llmApiKey,
        model: state.settings.llmModel,
      });
      await store.updateSession(s.id, { summaryMarkdown: md });
      showToast("课后 AI 总结已生成");
      renderDetail();
    } catch (err) {
      showToast(`生成失败：${err.message}`);
    } finally {
      $("btnGenSummary").disabled = false;
      $("btnGenSummary").textContent = "✨ AI 总结";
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

  // Settings
  $("btnToggleDgKey").onclick = () => {
    const inp = $("setDgKey");
    inp.type = inp.type === "password" ? "text" : "password";
  };
  $("btnToggleLlmKey").onclick = () => {
    const inp = $("setLlmKey");
    inp.type = inp.type === "password" ? "text" : "password";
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
    out.textContent = "正在连接 Deepgram…";
    try {
      const msg = await testDeepgramConnection(state.settings.deepgramApiKey, state.settings.deepgramModel);
      out.textContent = `✅ ${msg}`;
    } catch (err) {
      out.textContent = `❌ ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  };

  $("btnTestLlm").onclick = async () => {
    const btn = $("btnTestLlm");
    const out = $("testLlmResult");
    btn.disabled = true;
    out.textContent = "正在测试专业句翻译…";
    try {
      const msg = await testLlmTranslation({
        baseUrl: state.settings.llmBaseUrl,
        apiKey: state.settings.llmApiKey,
        model: state.settings.llmModel,
        glossary: state.allTerms,
      });
      out.textContent = `✅ ${msg}`;
    } catch (err) {
      out.textContent = `❌ ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  };

  $("modalBackdrop").addEventListener("click", (ev) => {
    if (ev.target === $("modalBackdrop")) closeModal();
  });
}

async function init() {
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
