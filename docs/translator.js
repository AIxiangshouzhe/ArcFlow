// Dual-LLM failover translator with EE/EV glossary injection
// + inline placeholder term shielding for zero-key free fallback (MyMemory).

import { matchGlossary, restoreTerms, shieldTerms } from "./core.js";

async function fetchWithTimeout(url, options, timeoutMs) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } catch (err) {
    if (err.name === "AbortError") throw new Error(`请求超时 (${Math.round(timeoutMs / 1000)}s)`);
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

function validateChatBaseUrl(baseUrl) {
  const cleaned = (baseUrl || "").trim().replace(/\/+$/, "");
  if (!cleaned) throw new Error("未配置 LLM Base URL");
  let parsed;
  try {
    parsed = new URL(cleaned);
  } catch {
    throw new Error("LLM Base URL 格式无效");
  }
  if ((parsed.protocol !== "https:" && parsed.protocol !== "http:") || !parsed.host) {
    throw new Error("LLM Base URL 需以 https:// 或 http:// 开头并包含有效域名");
  }
  return cleaned;
}

function safeTruncatePreservingTokens(text, maxLen = 480) {
  if (text.length <= maxLen) return text;
  let cut = maxLen;
  // Avoid cutting inside an ARCX<n>X placeholder token
  const tokenRe = /ARCX\d+X/gi;
  let m;
  while ((m = tokenRe.exec(text)) !== null) {
    const start = m.index;
    const end = start + m[0].length;
    if (start < cut && end > cut) {
      cut = start;
      break;
    }
  }
  const lastSpace = text.lastIndexOf(" ", cut);
  if (lastSpace > maxLen * 0.6) cut = lastSpace;
  return text.slice(0, cut).trim();
}

async function callChatCompletion({
  baseUrl,
  apiKey,
  model,
  systemPrompt,
  userPrompt,
  temperature = 0.2,
  timeoutMs = 12000,
}) {
  const endpoint = `${validateChatBaseUrl(baseUrl)}/chat/completions`;
  const resp = await fetchWithTimeout(
    endpoint,
    {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${apiKey.trim()}`,
      },
      body: JSON.stringify({
        model: (model || "deepseek-chat").trim(),
        temperature,
        stream: false,
        messages: [
          { role: "system", content: systemPrompt },
          { role: "user", content: userPrompt },
        ],
      }),
    },
    timeoutMs
  );
  const bodyText = await resp.text();
  if (!resp.ok) {
    throw new Error(`LLM 请求失败 (HTTP ${resp.status}): ${bodyText.slice(0, 180)}`);
  }
  const data = JSON.parse(bodyText);
  const content = data?.choices?.[0]?.message?.content;
  if (!content) throw new Error("LLM 响应缺少 message.content");
  return content.trim();
}

export async function translateWithLlm({
  englishText,
  courseName,
  matchedTerms,
  recentContext,
  baseUrl,
  apiKey,
  model,
}) {
  if (!apiKey?.trim()) throw new Error("未配置 LLM API Key");
  if (!baseUrl?.trim()) throw new Error("未配置 LLM Base URL");

  const glossaryBlock =
    matchedTerms && matchedTerms.length > 0
      ? matchedTerms
          .map((t) => {
            const fmt = t.keepEnglish ? `${t.chineseTranslation}（${t.englishTerm}）` : t.chineseTranslation;
            const note = t.notes ? ` —— 备注：${t.notes}` : "";
            return `- ${t.englishTerm} -> ${fmt}${note}`;
          })
          .join("\n")
      : "（本句未命中自定义术语，请按电气工程与电动汽车行业标准学术译法翻译）";

  const tailCtx = (recentContext || []).slice(-4);
  const contextBlock =
    tailCtx.length > 0
      ? tailCtx.map((turn, idx) => `[前${tailCtx.length - idx}句] EN: ${turn.english}\nZH: ${turn.chinese}`).join("\n")
      : "（开场第一句）";

  const systemPrompt = [
    "你是精通电气工程（Electrical Engineering）与电动汽车（Electric Vehicles）的大学课堂同声传译专家。",
    `当前课程：${courseName}`,
    "任务：将英文课堂实时转写句子准确、自然、流畅地翻译为简体中文。",
    "要求：",
    "1. 严格遵守以下术语对照表，若标注了保留英文，请译为“中文（English）”。",
    "2. 结合前文语境修正可能的轻微语音识别误差，保持专业表述准确。",
    "3. 只输出最终中文译文，不要添加解释、前缀、引号或多余内容。",
    "",
    "【本句命中术语表】",
    glossaryBlock,
  ].join("\n");

  const userPrompt = [
    "【最近上下文（仅供参考，不要重复翻译）】",
    contextBlock,
    "",
    "【请翻译以下当前课堂英文原句】",
    englishText,
  ].join("\n");

  return callChatCompletion({ baseUrl, apiKey, model, systemPrompt, userPrompt, temperature: 0.2, timeoutMs: 12000 });
}

export async function translateWithFreeShielded(englishText, matchedTerms) {
  const shielded = shieldTerms(englishText, matchedTerms);
  const url = `https://api.mymemory.translated.net/get?q=${encodeURIComponent(
    safeTruncatePreservingTokens(shielded.maskedText, 480)
  )}&langpair=en|zh-CN`;
  const resp = await fetchWithTimeout(url, { method: "GET" }, 10000);
  if (!resp.ok) throw new Error(`免费翻译接口异常 (HTTP ${resp.status})`);
  const data = await resp.json();
  const status = Number(data?.responseStatus ?? 200);
  const translated = String(data?.responseData?.translatedText || "").trim();
  if (status !== 200 || !translated || /^(MYMEMORY WARNING|INVALID )/i.test(translated)) {
    const detail = data?.responseDetails || translated || `status ${status}`;
    throw new Error(`免费翻译限流或异常 (${String(detail).slice(0, 60)})`);
  }
  return restoreTerms(translated, shielded);
}

async function tryPrimaryThenBackupLlm({ englishText, courseName, matchedTerms, recentContext, settings }) {
  let lastError = null;
  if (settings.llmApiKey?.trim()) {
    try {
      const zh = await translateWithLlm({
        englishText,
        courseName,
        matchedTerms,
        recentContext,
        baseUrl: settings.llmBaseUrl,
        apiKey: settings.llmApiKey,
        model: settings.llmModel,
      });
      return { outcome: { chineseText: zh, engineLabel: settings.llmModel || "主力 LLM", isError: false }, error: null };
    } catch (err) {
      lastError = err.message;
    }
  }
  if (settings.backupLlmEnabled && settings.backupLlmApiKey?.trim()) {
    try {
      const zh = await translateWithLlm({
        englishText,
        courseName,
        matchedTerms,
        recentContext,
        baseUrl: settings.backupLlmBaseUrl,
        apiKey: settings.backupLlmApiKey,
        model: settings.backupLlmModel,
      });
      return {
        outcome: { chineseText: zh, engineLabel: `备·${settings.backupLlmModel || "LLM"}`, isError: false },
        error: null,
      };
    } catch (err) {
      lastError = err.message || lastError;
    }
  }
  return { outcome: null, error: lastError };
}

export async function translateSegment({ englishText, courseName, matchedTerms, recentContext, settings }) {
  const mode = settings.translationMode || "AUTO";

  if (mode === "FREE_SHIELDED") {
    try {
      const zh = await translateWithFreeShielded(englishText, matchedTerms);
      return { chineseText: zh, engineLabel: "免费直译", isError: false };
    } catch (err) {
      return {
        chineseText: `（免费翻译暂不可用：${err.message.slice(0, 60)}，可稍后一键精译）`,
        engineLabel: "翻译失败",
        isError: true,
      };
    }
  }

  if (mode === "LLM_ONLY") {
    const hasAnyKey = Boolean(
      settings.llmApiKey?.trim() || (settings.backupLlmEnabled && settings.backupLlmApiKey?.trim())
    );
    if (!hasAnyKey) {
      return { chineseText: "（请先在设置填写主力或备用 LLM API Key）", engineLabel: "未配置", isError: true };
    }
    const { outcome, error } = await tryPrimaryThenBackupLlm({
      englishText,
      courseName,
      matchedTerms,
      recentContext,
      settings,
    });
    if (outcome) return outcome;
    return {
      chineseText: `（LLM 失败：${(error || "未知错误").slice(0, 70)}，可点重译）`,
      engineLabel: "LLM 失败",
      isError: true,
    };
  }

  // AUTO: Primary LLM -> Backup LLM -> Inline-shielded free fallback
  const hasAnyKey = Boolean(
    settings.llmApiKey?.trim() || (settings.backupLlmEnabled && settings.backupLlmApiKey?.trim())
  );
  const { outcome, error } = await tryPrimaryThenBackupLlm({
    englishText,
    courseName,
    matchedTerms,
    recentContext,
    settings,
  });
  if (outcome) return outcome;

  try {
    const zh = await translateWithFreeShielded(englishText, matchedTerms);
    return { chineseText: zh, engineLabel: hasAnyKey ? "降级直译" : "免费直译", isError: false };
  } catch (freeErr) {
    return {
      chineseText: `（翻译暂失败：${(error || freeErr.message).slice(0, 60)}，可稍后一键精译）`,
      engineLabel: "翻译失败",
      isError: true,
    };
  }
}

export async function testLlmTranslation({ baseUrl, apiKey, model, glossary }) {
  const sample = "The SiC MOSFET inverter reduces switching loss in 800V PMSM drivetrains.";
  const { matchedTerms } = matchGlossary(sample, glossary);
  const zh = await translateWithLlm({
    englishText: sample,
    courseName: "电力电子与电机驱动",
    matchedTerms,
    recentContext: [],
    baseUrl,
    apiKey,
    model,
  });
  return `测试原句：${sample}\n译文：${zh}`;
}

async function runWithLlmFailover(settings, fn) {
  let lastError = null;
  if (settings?.llmApiKey?.trim()) {
    try {
      return await fn({
        baseUrl: settings.llmBaseUrl,
        apiKey: settings.llmApiKey,
        model: settings.llmModel,
      });
    } catch (err) {
      lastError = err;
    }
  }
  if (settings?.backupLlmEnabled && settings?.backupLlmApiKey?.trim()) {
    try {
      return await fn({
        baseUrl: settings.backupLlmBaseUrl,
        apiKey: settings.backupLlmApiKey,
        model: settings.backupLlmModel,
      });
    } catch (err) {
      lastError = err || lastError;
    }
  }
  throw lastError || new Error("请先在设置中填写主力或备用 LLM API Key");
}

export async function extractTermsWithFailover({ slideText, courseName, settings }) {
  return runWithLlmFailover(settings, ({ baseUrl, apiKey, model }) =>
    extractTermsFromSlideText({ slideText, courseName, baseUrl, apiKey, model })
  );
}

export async function generateSummaryWithFailover({ courseName, sessionTitle, segments, settings }) {
  return runWithLlmFailover(settings, ({ baseUrl, apiKey, model }) =>
    generateLectureSummary({ courseName, sessionTitle, segments, baseUrl, apiKey, model })
  );
}

export async function generateTitleWithFailover({ courseName, segments, settings }) {
  return runWithLlmFailover(settings, ({ baseUrl, apiKey, model }) =>
    generateLectureTitle({ courseName, segments, baseUrl, apiKey, model })
  );
}

export async function generateLectureTitle({ courseName, segments, baseUrl, apiKey, model }) {
  if (!apiKey?.trim()) throw new Error("请先在设置中填写主力或备用 LLM API Key");
  if (!segments?.length) throw new Error("暂无转写内容");

  const sample = segments
    .slice(0, 28)
    .map((seg) => `${seg.englishText}${seg.chineseText && seg.chineseText !== "翻译中…" ? ` / ${seg.chineseText}` : ""}`)
    .join("\n")
    .slice(0, 4200);

  const systemPrompt = [
    "你是大学课堂记录助手。请根据课堂双语内容提炼一个简短、精准的中文主题标题。",
    "要求：",
    "1. 长度控制在 6～14 个字左右，核心英文专业缩写（如 SiC、PMSM、FOC、BMS、SVPWM）可直接保留。",
    "2. 只输出标题本身，不要引号、书名号、序号、日期、时间或句尾标点。",
  ].join("\n");

  const raw = await callChatCompletion({
    baseUrl,
    apiKey,
    model,
    systemPrompt,
    userPrompt: `课程：${courseName}\n\n课堂片段：\n${sample}`,
    temperature: 0.2,
    timeoutMs: 12000,
  });

  const cleaned = raw
    .split(/\r?\n/)[0]
    .replace(/^(标题|主题)\s*[:：]\s*/i, "")
    .replace(/^["'“”‘’「」『』《》【】\s]+|["'“”‘’「」『』《》【】。.!！?？\s]+$/g, "")
    .trim()
    .slice(0, 32);

  if (!cleaned) throw new Error("AI 未返回有效标题");
  return cleaned;
}

export async function extractTermsFromSlideText({ slideText, courseName, baseUrl, apiKey, model }) {
  if (!apiKey?.trim()) throw new Error("请先在设置中填写主力或备用 LLM API Key");
  const systemPrompt = [
    "你是电气工程与电动汽车专业的助教。请从用户粘贴的课件/PPT/大纲文本中，提取最值得在课堂实时语音识别和翻译中重点保护的专业术语（最多 25 条）。",
    "请严格返回 JSON 数组，不要包含 Markdown 代码块或任何解释。格式如下：",
    '[{"english":"term","chinese":"中文规范译名","keepEnglish":true,"notes":"简短解释"}]',
  ].join("\n");

  const raw = await callChatCompletion({
    baseUrl,
    apiKey,
    model,
    systemPrompt,
    userPrompt: `课程：${courseName}\n\n课件文本：\n${slideText.slice(0, 6000)}`,
    temperature: 0.1,
    timeoutMs: 45000,
  });

  const cleaned = raw.replace(/```json\s*/gi, "").replace(/```/g, "").trim();
  const start = cleaned.indexOf("[");
  const end = cleaned.lastIndexOf("]");
  const slice = start >= 0 && end > start ? cleaned.slice(start, end + 1) : cleaned;
  const arr = JSON.parse(slice);
  if (!Array.isArray(arr)) throw new Error("AI 返回格式不是数组");
  return arr
    .filter((item) => item?.english && item?.chinese)
    .map((item) => ({
      englishTerm: String(item.english).trim(),
      chineseTranslation: String(item.chinese).trim(),
      keepEnglish: item.keepEnglish !== false,
      boostInAsr: true,
      notes: String(item.notes || "").trim(),
    }));
}

export async function generateLectureSummary({ courseName, sessionTitle, segments, baseUrl, apiKey, model }) {
  if (!apiKey?.trim()) throw new Error("请先在设置中填写主力或备用 LLM API Key");
  if (!segments?.length) throw new Error("本节课暂无转写内容");

  const sample = segments
    .map((seg) => {
      const star = seg.isStarred ? " [★重点]" : "";
      const note = seg.userNote ? ` (笔记: ${seg.userNote})` : "";
      return `- EN: ${seg.englishText}\n  ZH: ${seg.chineseText}${star}${note}`;
    })
    .join("\n")
    .slice(0, 18000);

  const systemPrompt = [
    "你是电气工程与电动汽车专业的学习助手。请根据课堂双语记录生成一份结构清晰、适合考前复习的 Markdown 课后总结，包含：",
    "1. **本节核心脉络**（3-5 条要点）",
    "2. **关键公式/原理与工程结论**（如有提及）",
    "3. **重点标记与批注回顾**（结合 ★ 重点句）",
    "4. **本节专业词汇表**（Markdown 表格：英文 | 中文 | 简要说明）",
    "5. 所有数学公式、变量符号与变换矩阵请使用标准 LaTeX 语法：行内公式用 `$...$`，独立公式块用 `$$...$$`（独占一行）。",
    "使用简体中文，保持专业严谨、排版整洁。",
  ].join("\n");

  return callChatCompletion({
    baseUrl,
    apiKey,
    model,
    systemPrompt,
    userPrompt: `课程：${courseName}\n标题：${sessionTitle}\n\n课堂记录：\n${sample}`,
    temperature: 0.3,
    timeoutMs: 45000,
  });
}
