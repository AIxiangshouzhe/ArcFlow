// Safe Markdown + KaTeX LaTeX renderer for 声弧 · ArcFlow AI summaries
// Protects math blocks & code blocks prior to inline Markdown formatting so underscores/asterisks
// inside equations (e.g. V_d = R_s i_d + L_d di_d/dt) are never corrupted.

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function renderTex(tex, displayMode) {
  const clean = String(tex || "").trim();
  const attr = escapeHtml(clean);
  if (typeof window !== "undefined" && window.katex && typeof window.katex.renderToString === "function") {
    try {
      const html = window.katex.renderToString(clean, {
        displayMode,
        throwOnError: false,
        strict: false,
        trust: false,
        output: "htmlAndMathml",
      });
      if (displayMode) {
        return `<div class="math-block" data-tex="${attr}" title="点击复制公式 LaTeX">${html}</div>`;
      }
      return `<span class="math-inline" data-tex="${attr}">${html}</span>`;
    } catch {}
  }
  return displayMode
    ? `<pre class="math-fallback">${escapeHtml(clean)}</pre>`
    : `<code class="math-fallback-inline">${escapeHtml(clean)}</code>`;
}

function extractInlineAndMath(text, tokens) {
  const stash = (html) => {
    const id = `\u0000TOK${tokens.length}\u0000`;
    tokens.push(html);
    return id;
  };

  // 1. Inline code spans first so $ inside `code` isn't treated as math
  let out = text.replace(/`([^`\n]+)`/g, (_, code) => stash(`<code>${escapeHtml(code)}</code>`));

  // 2. Display math: $$...$$ and \[...\]
  out = out.replace(/\$\$([\s\S]+?)\$\$/g, (_, tex) => stash(renderTex(tex, true)));
  out = out.replace(/\\\[([\s\S]+?)\\\]/g, (_, tex) => stash(renderTex(tex, true)));

  // 3. Inline math: \(...\)
  out = out.replace(/\\\((.+?)\\\)/g, (_, tex) => stash(renderTex(tex, false)));

  // 4. Inline math: $...$ (avoid matching currency like "$100" or empty "$$")
  out = out.replace(/(?<!\\)\$(?!\s)([^$\n]+?)(?<!\s)\$/g, (match, tex) => {
    if (/^\d[\d,.\s]*$/.test(tex.trim())) return match;
    return stash(renderTex(tex, false));
  });

  // 5. Escape remaining raw HTML before applying Markdown inline syntax
  out = escapeHtml(out);

  // 6. Bold, italic, strikethrough
  out = out.replace(/\*\*([^*\n]+?)\*\*/g, "<strong>$1</strong>");
  out = out.replace(/__([^_\n]+?)__/g, "<strong>$1</strong>");
  out = out.replace(/(?<!\*)\*([^*\n]+?)\*(?!\*)/g, "<em>$1</em>");
  out = out.replace(/~~([^~\n]+?)~~/g, "<del>$1</del>");

  // 7. Restore stashed HTML tokens
  out = out.replace(/\u0000TOK(\d+)\u0000/g, (_, idx) => tokens[Number(idx)] ?? "");
  return out;
}

function isTableSeparator(line) {
  return /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(line);
}

function splitTableRow(line) {
  let s = line.trim();
  if (s.startsWith("|")) s = s.slice(1);
  if (s.endsWith("|") && !s.endsWith("\\|")) s = s.slice(0, -1);
  const cells = [];
  let cur = "";
  let inMath = false;
  let inCode = false;
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (ch === "\\" && i + 1 < s.length) {
      if (s[i + 1] === "|") {
        cur += "|";
        i++;
        continue;
      }
      cur += ch + s[i + 1];
      i++;
      continue;
    }
    if (ch === "`" && !inMath) {
      inCode = !inCode;
      cur += ch;
      continue;
    }
    if (ch === "$" && !inCode) {
      inMath = !inMath;
      cur += ch;
      continue;
    }
    if (ch === "|" && !inMath && !inCode) {
      cells.push(cur.trim());
      cur = "";
      continue;
    }
    cur += ch;
  }
  cells.push(cur.trim());
  return cells;
}

export function renderMarkdownWithMath(markdown) {
  const src = String(markdown || "").replace(/\r\n?/g, "\n").trim();
  if (!src) return "";

  const blocks = [];
  const stashBlock = (html) => {
    const id = `@@BLOCK_${blocks.length}@@`;
    blocks.push(html);
    return `\n${id}\n`;
  };

  // Protect fenced code blocks (treat ```math / ```latex as display math!)
  let text = src.replace(/```([a-zA-Z0-9_-]*)\n([\s\S]*?)```/g, (_, lang, body) => {
    const l = (lang || "").toLowerCase();
    if (l === "math" || l === "latex" || l === "tex") {
      return stashBlock(renderTex(body, true));
    }
    return stashBlock(`<pre class="md-code"><code>${escapeHtml(body.replace(/\n$/, ""))}</code></pre>`);
  });

  // Protect inline code spans before global display-math extraction so `$$...$$` stays literal code
  const inlineCodeBackup = [];
  text = text.replace(/`([^`\n]+)`/g, (m) => {
    const id = `\u0001IC${inlineCodeBackup.length}\u0001`;
    inlineCodeBackup.push(m);
    return id;
  });

  // Protect multi-line or standalone display math blocks $$...$$ and \[...\]
  text = text.replace(/\$\$([\s\S]+?)\$\$/g, (_, tex) => stashBlock(renderTex(tex, true)));
  text = text.replace(/\\\[([\s\S]+?)\\\]/g, (_, tex) => stashBlock(renderTex(tex, true)));

  // Restore inline code spans so extractInlineAndMath() handles them properly
  text = text.replace(/\u0001IC(\d+)\u0001/g, (_, idx) => inlineCodeBackup[Number(idx)] ?? "");

  const lines = text.split("\n");
  const htmlParts = [];
  const inlineTokens = [];
  const fmt = (s) => extractInlineAndMath(s, inlineTokens);

  let i = 0;
  while (i < lines.length) {
    const line = lines[i];
    const trimmed = line.trim();

    if (!trimmed) {
      i++;
      continue;
    }

    // Stashed block placeholder
    const blockMatch = trimmed.match(/^@@BLOCK_(\d+)@@$/);
    if (blockMatch) {
      htmlParts.push(blocks[Number(blockMatch[1])]);
      i++;
      continue;
    }

    // Horizontal rule
    if (/^(-{3,}|\*{3,}|_{3,})$/.test(trimmed)) {
      htmlParts.push("<hr>");
      i++;
      continue;
    }

    // Headings
    const heading = trimmed.match(/^(#{1,4})\s+(.+)$/);
    if (heading) {
      const level = heading[1].length;
      htmlParts.push(`<h${level}>${fmt(heading[2].trim())}</h${level}>`);
      i++;
      continue;
    }

    // GFM Table
    if (line.includes("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
      const headers = splitTableRow(line);
      i += 2;
      const rows = [];
      while (i < lines.length && lines[i].trim() && lines[i].includes("|")) {
        rows.push(splitTableRow(lines[i]));
        i++;
      }
      const thHtml = headers.map((h) => `<th>${fmt(h)}</th>`).join("");
      const trHtml = rows
        .map((r) => `<tr>${headers.map((_, ci) => `<td>${fmt(r[ci] || "")}</td>`).join("")}</tr>`)
        .join("");
      htmlParts.push(`<div class="md-table-wrap"><table><thead><tr>${thHtml}</tr></thead><tbody>${trHtml}</tbody></table></div>`);
      continue;
    }

    // Blockquote
    if (/^>\s?/.test(trimmed)) {
      const quoteLines = [];
      while (i < lines.length && /^>\s?/.test(lines[i].trim())) {
        quoteLines.push(lines[i].trim().replace(/^>\s?/, ""));
        i++;
      }
      htmlParts.push(`<blockquote>${quoteLines.map((l) => fmt(l)).join("<br>")}</blockquote>`);
      continue;
    }

    // Unordered list
    if (/^[-*•]\s+/.test(trimmed)) {
      const items = [];
      while (i < lines.length && /^\s*[-*•]\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*[-*•]\s+/, ""));
        i++;
      }
      htmlParts.push(`<ul>${items.map((it) => `<li>${fmt(it)}</li>`).join("")}</ul>`);
      continue;
    }

    // Ordered list
    if (/^\d+\.\s+/.test(trimmed)) {
      const items = [];
      while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*\d+\.\s+/, ""));
        i++;
      }
      htmlParts.push(`<ol>${items.map((it) => `<li>${fmt(it)}</li>`).join("")}</ol>`);
      continue;
    }

    // Paragraph (absorb consecutive normal text lines)
    const para = [trimmed];
    i++;
    while (
      i < lines.length &&
      lines[i].trim() &&
      !/^@@BLOCK_\d+@@$/.test(lines[i].trim()) &&
      !/^#{1,4}\s+/.test(lines[i].trim()) &&
      !/^[-*•]\s+/.test(lines[i].trim()) &&
      !/^\d+\.\s+/.test(lines[i].trim()) &&
      !/^>\s?/.test(lines[i].trim()) &&
      !/^(-{3,}|\*{3,}|_{3,})$/.test(lines[i].trim()) &&
      !(lines[i].includes("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1]))
    ) {
      para.push(lines[i].trim());
      i++;
    }
    htmlParts.push(`<p>${para.map((l) => fmt(l)).join("<br>")}</p>`);
  }

  return htmlParts.join("\n");
}
