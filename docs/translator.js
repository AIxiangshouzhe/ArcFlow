// Hybrid translator: OpenAI-compatible LLM with EE/EV glossary injection
// + zero-key MyMemory online fallback with deterministic glossary annotation.

import { annotateForFallbackTranslation, matchGlossary } from "./core.js";

async function callChatCompletion({ baseUrl, apiKey, model, systemPrompt, userPrompt, temperature = 0.2 }) {
  const endpoint = `${(baseUrl || "").trim().replace(/\/+$/, "")}/chat/completions`;
  const resp = await fetch(endpoint, {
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
  });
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

  return callChatCompletion({ baseUrl, apiKey, model, systemPrompt, userPrompt, temperature: 0.2 });
}

export async function translateWithFreeFallback(englishText, matchedTerms) {
  const url = `https://api.mymemory.translated.net/get?q=${encodeURIComponent(englishText.slice(0, 480))}&langpair=en|zh-CN`;
  const resp = await fetch(url);
  if (!resp.ok) throw new Error(`免费翻译接口异常 (HTTP ${resp.status})`);
  const data = await resp.json();
  const translated = data?.responseData?.translatedText || "";
  if (!translated) throw new Error("免费翻译返回为空");
  return annotateForFallbackTranslation(translated, matchedTerms);
}

export async function translateSegment({ englishText, courseName, matchedTerms, recentContext, settings }) {
  const mode = settings.translationMode || "AUTO";

  if (mode === "FREE_FALLBACK") {
    try {
      const zh = await translateWithFreeFallback(englishText, matchedTerms);
      return { chineseText: zh, engineLabel: "免费直译+术语", isError: false };
    } catch (err) {
      return {
        chineseText: annotateForFallbackTranslation(`（翻译暂不可用：${err.message}）`, matchedTerms),
        engineLabel: "失败",
        isError: true,
      };
    }
  }

  if (mode === "LLM_ONLY") {
    if (!settings.llmApiKey?.trim()) {
      return { chineseText: "（请先在设置填写 LLM API Key，或切换到智能混合模式）", engineLabel: "未配置", isError: true };
    }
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
      return { chineseText: zh, engineLabel: settings.llmModel || "LLM", isError: false };
    } catch (err) {
      return { chineseText: `（LLM 失败：${err.message.slice(0, 80)}，可点重译）`, engineLabel: "LLM 失败", isError: true };
    }
  }

  // AUTO: LLM first -> graceful fallback to free MyMemory + deterministic glossary annotation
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
      return { chineseText: zh, engineLabel: settings.llmModel || "LLM", isError: false };
    } catch {
      // fall through to free fallback
    }
  }

  try {
    const zh = await translateWithFreeFallback(englishText, matchedTerms);
    return {
      chineseText: zh,
      engineLabel: settings.llmApiKey?.trim() ? "降级直译" : "免费直译+术语",
      isError: false,
    };
  } catch (err) {
    return {
      chineseText: annotateForFallbackTranslation(`（翻译失败：${err.message}）`, matchedTerms),
      engineLabel: "失败",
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

export async function extractTermsFromSlideText({ slideText, courseName, baseUrl, apiKey, model }) {
  if (!apiKey?.trim()) throw new Error("请先在设置中填写 LLM API Key");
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
  if (!apiKey?.trim()) throw new Error("请先在设置中填写 LLM API Key");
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
    "使用简体中文，保持专业严谨、排版整洁。",
  ].join("\n");

  return callChatCompletion({
    baseUrl,
    apiKey,
    model,
    systemPrompt,
    userPrompt: `课程：${courseName}\n标题：${sessionTitle}\n\n课堂记录：\n${sample}`,
    temperature: 0.3,
  });
}
