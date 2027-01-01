// Safe Markdown + KaTeX LaTeX renderer for ArcFlow Android offline WebView
(function (global) {
  function escapeHtml(str) {
    return String(str == null ? "" : str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function renderTex(tex, displayMode) {
    var clean = String(tex || "").trim();
    var attr = escapeHtml(clean);
    if (global.katex && typeof global.katex.renderToString === "function") {
      try {
        var html = global.katex.renderToString(clean, {
          displayMode: displayMode,
          throwOnError: false,
          strict: false,
          trust: false,
          output: "htmlAndMathml"
        });
        if (displayMode) {
          return '<div class="math-block" data-tex="' + attr + '">' + html + "</div>";
        }
        return '<span class="math-inline" data-tex="' + attr + '">' + html + "</span>";
      } catch (e) {}
    }
    return displayMode
      ? '<pre class="math-fallback">' + escapeHtml(clean) + "</pre>"
      : '<code class="math-fallback-inline">' + escapeHtml(clean) + "</code>";
  }

  function extractInlineAndMath(text, tokens) {
    function stash(html) {
      var id = "\u0000TOK" + tokens.length + "\u0000";
      tokens.push(html);
      return id;
    }

    var out = text.replace(/`([^`\n]+)`/g, function (_, code) {
      return stash("<code>" + escapeHtml(code) + "</code>");
    });

    out = out.replace(/\$\$([\s\S]+?)\$\$/g, function (_, tex) {
      return stash(renderTex(tex, true));
    });
    out = out.replace(/\\\[([\s\S]+?)\\\]/g, function (_, tex) {
      return stash(renderTex(tex, true));
    });

    out = out.replace(/\\\((.+?)\\\)/g, function (_, tex) {
      return stash(renderTex(tex, false));
    });

    out = out.replace(/(^|[^\\])\$(?!\s)([^$\n]+?)\$/g, function (match, prefix, tex) {
      if (/\s$/.test(tex)) return match;
      if (/^\d[\d,.\s]*$/.test(tex.trim())) return match;
      return prefix + stash(renderTex(tex, false));
    });

    out = escapeHtml(out);

    out = out.replace(/\*\*([^*\n]+?)\*\*/g, "<strong>$1</strong>");
    out = out.replace(/__([^_\n]+?)__/g, "<strong>$1</strong>");
    out = out.replace(/(^|[^*])\*([^*\n]+?)\*(?!\*)/g, "$1<em>$2</em>");
    out = out.replace(/~~([^~\n]+?)~~/g, "<del>$1</del>");

    out = out.replace(/\u0000TOK(\d+)\u0000/g, function (_, idx) {
      return tokens[Number(idx)] || "";
    });
    return out;
  }

  function isTableSeparator(line) {
    return /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(line);
  }

  function splitTableRow(line) {
    var s = line.trim();
    if (s.charAt(0) === "|") s = s.slice(1);
    if (s.charAt(s.length - 1) === "|" && s.slice(-2) !== "\\|") s = s.slice(0, -1);
    var cells = [];
    var cur = "";
    var inMath = false;
    var inCode = false;
    for (var i = 0; i < s.length; i++) {
      var ch = s.charAt(i);
      if (ch === "\\" && i + 1 < s.length) {
        if (s.charAt(i + 1) === "|") { cur += "|"; i++; continue; }
        cur += ch + s.charAt(i + 1);
        i++;
        continue;
      }
      if (ch === "`" && !inMath) { inCode = !inCode; cur += ch; continue; }
      if (ch === "$" && !inCode) { inMath = !inMath; cur += ch; continue; }
      if (ch === "|" && !inMath && !inCode) { cells.push(cur.trim()); cur = ""; continue; }
      cur += ch;
    }
    cells.push(cur.trim());
    return cells;
  }

  function renderMarkdownWithMath(markdown) {
    var src = String(markdown || "").replace(/\r\n?/g, "\n").trim();
    if (!src) return "";

    var blocks = [];
    function stashBlock(html) {
      var id = "@@BLOCK_" + blocks.length + "@@";
      blocks.push(html);
      return "\n" + id + "\n";
    }

    var text = src.replace(/```([a-zA-Z0-9_-]*)\n([\s\S]*?)```/g, function (_, lang, body) {
      var l = (lang || "").toLowerCase();
      if (l === "math" || l === "latex" || l === "tex") {
        return stashBlock(renderTex(body, true));
      }
      return stashBlock('<pre class="md-code"><code>' + escapeHtml(body.replace(/\n$/, "")) + "</code></pre>");
    });

    var inlineCodeBackup = [];
    text = text.replace(/`([^`\n]+)`/g, function (m) {
      var id = "\u0001IC" + inlineCodeBackup.length + "\u0001";
      inlineCodeBackup.push(m);
      return id;
    });

    text = text.replace(/\$\$([\s\S]+?)\$\$/g, function (_, tex) {
      return stashBlock(renderTex(tex, true));
    });
    text = text.replace(/\\\[([\s\S]+?)\\\]/g, function (_, tex) {
      return stashBlock(renderTex(tex, true));
    });

    text = text.replace(/\u0001IC(\d+)\u0001/g, function (_, idx) {
      return inlineCodeBackup[Number(idx)] || "";
    });

    var lines = text.split("\n");
    var htmlParts = [];
    var inlineTokens = [];
    function fmt(s) {
      return extractInlineAndMath(s, inlineTokens);
    }

    var i = 0;
    while (i < lines.length) {
      var line = lines[i];
      var trimmed = line.trim();

      if (!trimmed) {
        i++;
        continue;
      }

      var blockMatch = trimmed.match(/^@@BLOCK_(\d+)@@$/);
      if (blockMatch) {
        htmlParts.push(blocks[Number(blockMatch[1])]);
        i++;
        continue;
      }

      if (/^(-{3,}|\*{3,}|_{3,})$/.test(trimmed)) {
        htmlParts.push("<hr>");
        i++;
        continue;
      }

      var heading = trimmed.match(/^(#{1,4})\s+(.+)$/);
      if (heading) {
        var level = heading[1].length;
        htmlParts.push("<h" + level + ">" + fmt(heading[2].trim()) + "</h" + level + ">");
        i++;
        continue;
      }

      if (line.indexOf("|") !== -1 && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
        var headers = splitTableRow(line);
        i += 2;
        var rows = [];
        while (i < lines.length && lines[i].trim() && lines[i].indexOf("|") !== -1) {
          rows.push(splitTableRow(lines[i]));
          i++;
        }
        var thHtml = headers.map(function (h) {
          return "<th>" + fmt(h) + "</th>";
        }).join("");
        var trHtml = rows.map(function (r) {
          return "<tr>" + headers.map(function (_, ci) {
            return "<td>" + fmt(r[ci] || "") + "</td>";
          }).join("") + "</tr>";
        }).join("");
        htmlParts.push('<div class="md-table-wrap"><table><thead><tr>' + thHtml + "</tr></thead><tbody>" + trHtml + "</tbody></table></div>");
        continue;
      }

      if (/^>\s?/.test(trimmed)) {
        var quoteLines = [];
        while (i < lines.length && /^>\s?/.test(lines[i].trim())) {
          quoteLines.push(lines[i].trim().replace(/^>\s?/, ""));
          i++;
        }
        htmlParts.push("<blockquote>" + quoteLines.map(fmt).join("<br>") + "</blockquote>");
        continue;
      }

      if (/^[-*•]\s+/.test(trimmed)) {
        var ulItems = [];
        while (i < lines.length && /^\s*[-*•]\s+/.test(lines[i])) {
          ulItems.push(lines[i].replace(/^\s*[-*•]\s+/, ""));
          i++;
        }
        htmlParts.push("<ul>" + ulItems.map(function (it) {
          return "<li>" + fmt(it) + "</li>";
        }).join("") + "</ul>");
        continue;
      }

      if (/^\d+\.\s+/.test(trimmed)) {
        var olItems = [];
        while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
          olItems.push(lines[i].replace(/^\s*\d+\.\s+/, ""));
          i++;
        }
        htmlParts.push("<ol>" + olItems.map(function (it) {
          return "<li>" + fmt(it) + "</li>";
        }).join("") + "</ol>");
        continue;
      }

      var para = [trimmed];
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
        !(lines[i].indexOf("|") !== -1 && i + 1 < lines.length && isTableSeparator(lines[i + 1]))
      ) {
        para.push(lines[i].trim());
        i++;
      }
      htmlParts.push("<p>" + para.map(fmt).join("<br>") + "</p>");
    }

    return htmlParts.join("\n");
  }

  global.renderMarkdownWithMath = renderMarkdownWithMath;
})(window);
