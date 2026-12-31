// Local-first persistence for 声弧 · ArcFlow Web/PWA:
// IndexedDB for courses, EE/EV terms, lecture sessions, and transcript segments.
// localStorage for user API keys and preferences (never leaves the device).

import { PRELOADED_COURSES } from "./glossary-data.js";

const SETTINGS_KEY = "arcflow_settings_v1";

export const LLM_PRESETS = [
  { id: "deepseek", name: "DeepSeek", baseUrl: "https://api.deepseek.com/v1", model: "deepseek-chat" },
  { id: "qwen", name: "通义千问", baseUrl: "https://dashscope.aliyuncs.com/compatible-mode/v1", model: "qwen-turbo" },
  { id: "zhipu", name: "智谱 GLM Flash", baseUrl: "https://open.bigmodel.cn/api/paas/v4", model: "glm-4-flash" },
  { id: "siliconflow", name: "硅基流动", baseUrl: "https://api.siliconflow.cn/v1", model: "Qwen/Qwen2.5-7B-Instruct" },
  { id: "gemini", name: "Gemini", baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai", model: "gemini-2.0-flash" },
  { id: "groq", name: "Groq", baseUrl: "https://api.groq.com/openai/v1", model: "llama-3.3-70b-versatile" },
  { id: "openai", name: "OpenAI", baseUrl: "https://api.openai.com/v1", model: "gpt-4o-mini" },
  { id: "custom", name: "自定义", baseUrl: "", model: "" },
];

export const DEFAULT_SETTINGS = {
  deepgramApiKey: "",
  deepgramModel: "nova-3",
  endpointingMs: 500,
  utteranceEndMs: 1200,
  translationMode: "AUTO", // AUTO | LLM_ONLY | FREE_SHIELDED
  llmBaseUrl: "https://api.deepseek.com/v1",
  llmApiKey: "",
  llmModel: "deepseek-chat",
  backupLlmEnabled: false,
  backupLlmBaseUrl: "https://open.bigmodel.cn/api/paas/v4",
  backupLlmApiKey: "",
  backupLlmModel: "glm-4-flash",
  activeCourseId: 1,
  agcEnabled: true,
  fontSizePx: 17,
  darkMode: true,
  keepScreenOn: true,
};

export function loadSettings() {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { ...DEFAULT_SETTINGS };
    const parsed = JSON.parse(raw);
    if (parsed.translationMode === "FREE_FALLBACK" || parsed.translationMode === "MLKIT_OFFLINE") {
      parsed.translationMode = "FREE_SHIELDED";
    }
    return { ...DEFAULT_SETTINGS, ...parsed };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

export function saveSettings(partial) {
  const merged = { ...loadSettings(), ...partial };
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(merged));
  } catch {}
  return merged;
}

const DB_NAME = "ArcFlowDB";
const DB_VERSION = 2;

function openDb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains("courses")) {
        db.createObjectStore("courses", { keyPath: "id", autoIncrement: true });
      }
      if (!db.objectStoreNames.contains("terms")) {
        const s = db.createObjectStore("terms", { keyPath: "id", autoIncrement: true });
        s.createIndex("courseId", "courseId", { unique: false });
      }
      if (!db.objectStoreNames.contains("sessions")) {
        const s = db.createObjectStore("sessions", { keyPath: "id", autoIncrement: true });
        s.createIndex("startedAt", "startedAt", { unique: false });
      }
      if (!db.objectStoreNames.contains("segments")) {
        const s = db.createObjectStore("segments", { keyPath: "id", autoIncrement: true });
        s.createIndex("sessionId", "sessionId", { unique: false });
      }
      if (!db.objectStoreNames.contains("folders")) {
        db.createObjectStore("folders", { keyPath: "id", autoIncrement: true });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function txReq(req) {
  return new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

class ArcFlowStore {
  constructor() {
    this.dbPromise = null;
  }

  async init() {
    if (!this.dbPromise) {
      this.dbPromise = openDb();
    }
    const db = await this.dbPromise;
    await this.seedIfEmpty(db);
    await this.cleanLegacyTimestampTitles(db);
    return db;
  }

  async cleanLegacyTimestampTitles(db) {
    if (this._cleanedLegacyTitles) return;
    this._cleanedLegacyTitles = true;
    try {
      const sessions = await txReq(db.transaction("sessions", "readonly").objectStore("sessions").getAll());
      const legacyPattern = /\s*·\s*\d{2}\/\d{2}\s+\d{2}:\d{2}$/;
      const toUpdate = sessions.filter((s) => legacyPattern.test(s.title || ""));
      if (!toUpdate.length) return;
      const tx = db.transaction("sessions", "readwrite");
      const os = tx.objectStore("sessions");
      for (const s of toUpdate) {
        const cleaned = s.title.replace(legacyPattern, "").trim();
        if (cleaned) os.put({ ...s, title: cleaned });
      }
      await new Promise((resolve, reject) => {
        tx.oncomplete = resolve;
        tx.onerror = () => reject(tx.error);
      });
    } catch {}
  }

  async seedIfEmpty(db) {
    const existing = await txReq(db.transaction("courses", "readonly").objectStore("courses").count());
    if (existing > 0) return;

    for (const c of PRELOADED_COURSES) {
      const courseId = await txReq(
        db.transaction("courses", "readwrite").objectStore("courses").add({
          name: c.name,
          domain: c.domain,
          description: c.description,
          isGeneral: Boolean(c.isGeneral),
          createdAt: Date.now(),
        })
      );
      const tx = db.transaction("terms", "readwrite");
      const store = tx.objectStore("terms");
      for (const [en, zh, keepEn, boost, notes] of c.terms) {
        store.add({
          courseId,
          englishTerm: en,
          chineseTranslation: zh,
          keepEnglish: keepEn,
          boostInAsr: boost,
          notes: notes || "",
        });
      }
      await new Promise((resolve, reject) => {
        tx.oncomplete = resolve;
        tx.onerror = () => reject(tx.error);
      });
    }
  }

  async getCourses() {
    const db = await this.init();
    const list = await txReq(db.transaction("courses", "readonly").objectStore("courses").getAll());
    return list
      .map((c) => ({ ...c, isGeneral: c.isGeneral ?? (c.name === "EE & EV 综合通用") }))
      .sort((a, b) => a.id - b.id);
  }

  async addCourse({ name, domain, description }) {
    const db = await this.init();
    return txReq(
      db.transaction("courses", "readwrite").objectStore("courses").add({
        name: name.trim(),
        domain: (domain || "EE & EV").trim(),
        description: (description || "").trim(),
        isGeneral: false,
        createdAt: Date.now(),
      })
    );
  }

  async deleteCourse(id) {
    const db = await this.init();
    const numId = Number(id);
    const terms = await this.getTermsByCourse(numId);
    const tx = db.transaction(["courses", "terms"], "readwrite");
    tx.objectStore("courses").delete(numId);
    const termStore = tx.objectStore("terms");
    for (const t of terms) termStore.delete(t.id);
    await new Promise((resolve, reject) => {
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });
  }

  async getAllTerms() {
    const db = await this.init();
    return txReq(db.transaction("terms", "readonly").objectStore("terms").getAll());
  }

  async getTermsByCourse(courseId) {
    const db = await this.init();
    const list = await txReq(
      db.transaction("terms", "readonly").objectStore("terms").index("courseId").getAll(Number(courseId))
    );
    return list.sort((a, b) => a.englishTerm.localeCompare(b.englishTerm, "en", { sensitivity: "base" }));
  }

  async upsertTerm(term) {
    const db = await this.init();
    const store = db.transaction("terms", "readwrite").objectStore("terms");
    const clean = {
      courseId: Number(term.courseId),
      englishTerm: term.englishTerm.trim(),
      chineseTranslation: term.chineseTranslation.trim(),
      keepEnglish: Boolean(term.keepEnglish),
      boostInAsr: Boolean(term.boostInAsr),
      notes: (term.notes || "").trim(),
    };
    if (term.id) {
      clean.id = Number(term.id);
      return txReq(store.put(clean));
    }
    return txReq(store.add(clean));
  }

  async bulkInsertTerms(courseId, terms) {
    const existing = await this.getTermsByCourse(courseId);
    const seen = new Set(existing.map((t) => t.englishTerm.toLowerCase()));
    const db = await this.init();
    const tx = db.transaction("terms", "readwrite");
    const store = tx.objectStore("terms");
    let added = 0;
    for (const t of terms) {
      const en = (t.englishTerm || "").trim();
      const zh = (t.chineseTranslation || "").trim();
      if (!en || !zh || seen.has(en.toLowerCase())) continue;
      seen.add(en.toLowerCase());
      store.add({
        courseId: Number(courseId),
        englishTerm: en,
        chineseTranslation: zh,
        keepEnglish: t.keepEnglish !== false,
        boostInAsr: t.boostInAsr !== false,
        notes: (t.notes || "").trim(),
      });
      added++;
    }
    await new Promise((resolve, reject) => {
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });
    return added;
  }

  async deleteTerm(id) {
    const db = await this.init();
    return txReq(db.transaction("terms", "readwrite").objectStore("terms").delete(Number(id)));
  }

  async getFolders() {
    const db = await this.init();
    const list = await txReq(db.transaction("folders", "readonly").objectStore("folders").getAll());
    return list.sort((a, b) => a.createdAt - b.createdAt || a.id - b.id);
  }

  async addFolder({ name }) {
    const db = await this.init();
    return txReq(
      db.transaction("folders", "readwrite").objectStore("folders").add({
        name: String(name || "").trim(),
        collapsed: false,
        createdAt: Date.now(),
      })
    );
  }

  async updateFolder(id, patch) {
    const db = await this.init();
    const current = await txReq(db.transaction("folders", "readonly").objectStore("folders").get(Number(id)));
    if (!current) return;
    await txReq(db.transaction("folders", "readwrite").objectStore("folders").put({ ...current, ...patch }));
  }

  async deleteFolder(id) {
    const db = await this.init();
    const numId = Number(id);
    const sessions = await txReq(db.transaction("sessions", "readonly").objectStore("sessions").getAll());
    const tx = db.transaction(["folders", "sessions"], "readwrite");
    tx.objectStore("folders").delete(numId);
    const sessionStore = tx.objectStore("sessions");
    for (const s of sessions) {
      if (s.folderId === numId) {
        sessionStore.put({ ...s, folderId: null });
      }
    }
    await new Promise((resolve, reject) => {
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });
  }

  async createSession({ courseId, courseName, title, folderId = null }) {
    const db = await this.init();
    return txReq(
      db.transaction("sessions", "readwrite").objectStore("sessions").add({
        courseId: Number(courseId),
        courseName,
        title,
        folderId: folderId != null ? Number(folderId) : null,
        startedAt: Date.now(),
        endedAt: null,
        durationSec: 0,
        segmentCount: 0,
        summaryMarkdown: "",
      })
    );
  }

  async getSessions() {
    const db = await this.init();
    const list = await txReq(db.transaction("sessions", "readonly").objectStore("sessions").getAll());
    return list.sort((a, b) => b.startedAt - a.startedAt);
  }

  async getSession(id) {
    const db = await this.init();
    return txReq(db.transaction("sessions", "readonly").objectStore("sessions").get(Number(id)));
  }

  async updateSession(id, patch) {
    const db = await this.init();
    const current = await txReq(db.transaction("sessions", "readonly").objectStore("sessions").get(Number(id)));
    if (!current) return;
    await txReq(db.transaction("sessions", "readwrite").objectStore("sessions").put({ ...current, ...patch }));
  }

  async deleteSession(id) {
    const db = await this.init();
    const segs = await this.getSegmentsBySession(id);
    const tx = db.transaction(["sessions", "segments"], "readwrite");
    tx.objectStore("sessions").delete(Number(id));
    const segStore = tx.objectStore("segments");
    for (const s of segs) segStore.delete(s.id);
    await new Promise((resolve, reject) => {
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });
  }

  async addSegment(seg) {
    const db = await this.init();
    return txReq(db.transaction("segments", "readwrite").objectStore("segments").add(seg));
  }

  async getSegmentsBySession(sessionId) {
    const db = await this.init();
    const list = await txReq(
      db.transaction("segments", "readonly").objectStore("segments").index("sessionId").getAll(Number(sessionId))
    );
    return list.sort((a, b) => a.seqIndex - b.seqIndex || a.id - b.id);
  }

  async getAllSegments() {
    const db = await this.init();
    return txReq(db.transaction("segments", "readonly").objectStore("segments").getAll());
  }

  async updateSegment(id, patch) {
    const db = await this.init();
    const current = await txReq(db.transaction("segments", "readonly").objectStore("segments").get(Number(id)));
    if (!current) return null;
    const updated = { ...current, ...patch };
    await txReq(db.transaction("segments", "readwrite").objectStore("segments").put(updated));
    return updated;
  }

  async exportBackup() {
    const db = await this.init();
    const tx = db.transaction(["courses", "terms", "folders", "sessions", "segments"], "readonly");
    const [courses, terms, folders, sessions, segments] = await Promise.all([
      txReq(tx.objectStore("courses").getAll()),
      txReq(tx.objectStore("terms").getAll()),
      txReq(tx.objectStore("folders").getAll()),
      txReq(tx.objectStore("sessions").getAll()),
      txReq(tx.objectStore("segments").getAll()),
    ]);
    const s = loadSettings();
    const safePreferences = {
      deepgramModel: s.deepgramModel,
      endpointingMs: s.endpointingMs,
      utteranceEndMs: s.utteranceEndMs,
      translationMode: s.translationMode,
      llmBaseUrl: s.llmBaseUrl,
      llmModel: s.llmModel,
      backupLlmEnabled: s.backupLlmEnabled,
      backupLlmBaseUrl: s.backupLlmBaseUrl,
      backupLlmModel: s.backupLlmModel,
      activeCourseId: s.activeCourseId,
      agcEnabled: s.agcEnabled,
      fontSizePx: s.fontSizePx,
      darkMode: s.darkMode,
      keepScreenOn: s.keepScreenOn,
    };
    return {
      schema: "arcflow-backup",
      version: 2,
      exportedAt: new Date().toISOString(),
      data: { courses, terms, folders, sessions, segments },
      preferences: safePreferences,
    };
  }

  async importBackup(payload) {
    if (!payload || payload.schema !== "arcflow-backup" || !payload.data) {
      throw new Error("无效的声弧备份文件");
    }
    const { courses, terms, folders = [], sessions, segments } = payload.data;
    if (
      !Array.isArray(courses) ||
      !Array.isArray(terms) ||
      !Array.isArray(folders) ||
      !Array.isArray(sessions) ||
      !Array.isArray(segments)
    ) {
      throw new Error("备份文件数据结构不完整");
    }
    if (courses.length === 0) {
      throw new Error("备份文件中至少需要包含一个课程");
    }

    const db = await this.init();
    const storeNames = ["courses", "terms", "folders", "sessions", "segments"];
    const tx = db.transaction(storeNames, "readwrite");
    for (const name of storeNames) tx.objectStore(name).clear();

    for (const c of courses) tx.objectStore("courses").put(c);
    for (const t of terms) tx.objectStore("terms").put(t);
    for (const f of folders) tx.objectStore("folders").put(f);
    for (const s of sessions) tx.objectStore("sessions").put(s);
    for (const seg of segments) tx.objectStore("segments").put(seg);

    await new Promise((resolve, reject) => {
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });

    if (payload.preferences && typeof payload.preferences === "object") {
      const { deepgramApiKey, llmApiKey, backupLlmApiKey, ...safePrefs } = payload.preferences;
      saveSettings(safePrefs);
    }

    return {
      courses: courses.length,
      terms: terms.length,
      folders: folders.length,
      sessions: sessions.length,
      segments: segments.length,
    };
  }
}

export const store = new ArcFlowStore();
