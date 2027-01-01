// Local courseware document text extractor for Web / PWA:
// Supports .pdf (vendored pdfjs-dist), .pptx & .docx (zero-dep ZIP + XML), and .txt / .md / .srt / .csv.

const MAX_FILE_BYTES = 25 * 1024 * 1024;
const MAX_EXTRACTED_CHARS = 30000;
const MAX_ZIP_ENTRIES = 1000;
const MAX_UNCOMPRESSED_BYTES = 20 * 1024 * 1024;

let pdfjsPromise = null;

async function loadPdfJs() {
  if (!pdfjsPromise) {
    pdfjsPromise = import("./vendor/pdfjs/pdf.min.mjs")
      .then((mod) => {
        mod.GlobalWorkerOptions.workerSrc = new URL("./vendor/pdfjs/pdf.worker.min.mjs", import.meta.url).href;
        return mod;
      })
      .catch((err) => {
        pdfjsPromise = null;
        throw err;
      });
  }
  return pdfjsPromise;
}

function isOle2Header(bytes) {
  const sig = [0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1];
  if (bytes.length < sig.length) return false;
  for (let i = 0; i < sig.length; i++) {
    if (bytes[i] !== sig[i]) return false;
  }
  return true;
}

function getUint64LE(view, offset) {
  if (typeof view.getBigUint64 === "function") {
    return Number(view.getBigUint64(offset, true));
  }
  const lo = view.getUint32(offset, true);
  const hi = view.getUint32(offset + 4, true);
  return hi * 0x100000000 + lo;
}

function cleanAndTruncate(raw, hitLimit = false) {
  const normalized = String(raw || "")
    .replace(/\r\n?/g, "\n")
    .replace(/[ \t]{2,}/g, " ")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
  if (normalized.length > MAX_EXTRACTED_CHARS) {
    return { text: normalized.slice(0, MAX_EXTRACTED_CHARS).trim(), truncated: true };
  }
  return { text: normalized, truncated: Boolean(hitLimit) };
}

async function inflateRawBytes(compressedBytes, maxBytes = MAX_UNCOMPRESSED_BYTES) {
  if (!compressedBytes || compressedBytes.byteLength === 0) {
    return new Uint8Array(0);
  }
  if (typeof DecompressionStream !== "function") {
    throw new Error("当前浏览器不支持内置 ZIP 解压，请改用新版 Chrome/Safari 或直接粘贴文本");
  }
  const ds = new DecompressionStream("deflate-raw");
  const writer = ds.writable.getWriter();
  const writeTask = writer
    .write(compressedBytes)
    .then(() => writer.close())
    .catch(() => {});
  const reader = ds.readable.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => {});
        throw new Error("课件解压后体积过大（超过 20 MB），请拆分后再试");
      }
      chunks.push(value);
    }
  } catch (err) {
    await reader.cancel().catch(() => {});
    throw err;
  } finally {
    await writeTask;
  }
  const out = new Uint8Array(total);
  let off = 0;
  for (const c of chunks) {
    out.set(c, off);
    off += c.byteLength;
  }
  return out;
}

/**
 * Minimal ZIP Central Directory reader supporting Stored (0), Deflate (8), ZIP64, and encrypted checks.
 */
async function readZipEntries(arrayBuffer, predicate) {
  const bytes = new Uint8Array(arrayBuffer);
  if (isOle2Header(bytes)) {
    throw new Error("该 Office 文档已加密（或为旧版二进制格式），请先解除密码保护或另存为未加密的 .pptx/.docx");
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (bytes.length < 22) {
    throw new Error("文件不是有效的 Office ZIP 文档");
  }

  // Locate End of Central Directory (0x06054b50) with exact trailing comment-length check
  const minPos = Math.max(0, bytes.length - 65557);
  let eocdPos = -1;
  for (let i = bytes.length - 22; i >= minPos; i--) {
    if (view.getUint32(i, true) === 0x06054b50) {
      const commentLen = view.getUint16(i + 20, true);
      if (i + 22 + commentLen === bytes.length) {
        eocdPos = i;
        break;
      }
    }
  }
  if (eocdPos < 0) {
    throw new Error("未找到 ZIP 目录索引，文件可能已损坏");
  }

  let totalEntries = view.getUint16(eocdPos + 10, true);
  let cdOffset = view.getUint32(eocdPos + 16, true);

  // ZIP64 EOCD Locator (0x07064b50) -> ZIP64 EOCD (0x06064b50)
  if ((totalEntries === 0xffff || cdOffset === 0xffffffff) && eocdPos >= 20) {
    const locPos = eocdPos - 20;
    if (view.getUint32(locPos, true) === 0x07064b50) {
      const z64Off = getUint64LE(view, locPos + 8);
      if (z64Off + 56 <= bytes.length && view.getUint32(z64Off, true) === 0x06064b50) {
        totalEntries = getUint64LE(view, z64Off + 32);
        cdOffset = getUint64LE(view, z64Off + 48);
      }
    }
  }

  if (totalEntries > MAX_ZIP_ENTRIES) {
    throw new Error("课件压缩包条目过多，无法安全解析");
  }
  const decoder = new TextDecoder("utf-8");
  const results = [];
  let pos = cdOffset;
  let totalOutBytes = 0;

  for (let i = 0; i < totalEntries; i++) {
    if (pos + 46 > bytes.length || view.getUint32(pos, true) !== 0x02014b50) break;
    const flags = view.getUint16(pos + 8, true);
    const method = view.getUint16(pos + 10, true);
    let compSize = view.getUint32(pos + 20, true);
    let uncompSize = view.getUint32(pos + 24, true);
    const nameLen = view.getUint16(pos + 28, true);
    const extraLen = view.getUint16(pos + 30, true);
    const commentLen = view.getUint16(pos + 32, true);
    let localHeaderOff = view.getUint32(pos + 42, true);

    const nameStart = pos + 46;
    if (nameStart + nameLen > bytes.length) break;
    const name = decoder.decode(bytes.subarray(nameStart, nameStart + nameLen)).replace(/\\/g, "/");

    const extraStart = nameStart + nameLen;
    const extraEnd = Math.min(bytes.length, extraStart + extraLen);
    if (uncompSize === 0xffffffff || compSize === 0xffffffff || localHeaderOff === 0xffffffff) {
      let ex = extraStart;
      while (ex + 4 <= extraEnd) {
        const headerId = view.getUint16(ex, true);
        const dataSize = view.getUint16(ex + 2, true);
        const fieldEnd = ex + 4 + dataSize;
        if (fieldEnd > extraEnd) break;
        if (headerId === 0x0001) {
          let zpos = ex + 4;
          if (uncompSize === 0xffffffff && zpos + 8 <= fieldEnd) {
            uncompSize = getUint64LE(view, zpos);
            zpos += 8;
          }
          if (compSize === 0xffffffff && zpos + 8 <= fieldEnd) {
            compSize = getUint64LE(view, zpos);
            zpos += 8;
          }
          if (localHeaderOff === 0xffffffff && zpos + 8 <= fieldEnd) {
            localHeaderOff = getUint64LE(view, zpos);
          }
          break;
        }
        ex = fieldEnd;
      }
    }

    pos += 46 + nameLen + extraLen + commentLen;

    if (!predicate(name)) continue;
    if ((flags & 0x0001) !== 0) {
      throw new Error("该 Office 文档已加密，请先解除密码保护后再导入");
    }
    if (localHeaderOff + 30 > bytes.length || view.getUint32(localHeaderOff, true) !== 0x04034b50) continue;

    const lNameLen = view.getUint16(localHeaderOff + 26, true);
    const lExtraLen = view.getUint16(localHeaderOff + 28, true);
    const dataStart = localHeaderOff + 30 + lNameLen + lExtraLen;
    const dataEnd = dataStart + compSize;
    if (dataEnd > bytes.length) continue;

    const remaining = MAX_UNCOMPRESSED_BYTES - totalOutBytes;
    if (remaining <= 0) {
      throw new Error("课件解压后体积过大（超过 20 MB），请拆分后再试");
    }

    const slice = bytes.subarray(dataStart, dataEnd);
    let contentBytes;
    if (method === 0) {
      if (slice.byteLength > remaining) {
        throw new Error("课件解压后体积过大（超过 20 MB），请拆分后再试");
      }
      contentBytes = slice;
    } else if (method === 8) {
      contentBytes = await inflateRawBytes(slice, remaining);
    } else {
      throw new Error(`不支持的 ZIP 压缩方式 (${method})`);
    }
    totalOutBytes += contentBytes.byteLength;
    if (totalOutBytes > MAX_UNCOMPRESSED_BYTES) {
      throw new Error("课件解压后体积过大（超过 20 MB），请拆分后再试");
    }
    results.push({ name, text: decoder.decode(contentBytes) });
  }
  return results;
}

function extractXmlParagraphText(xmlText) {
  const parser = new DOMParser();
  const doc = parser.parseFromString(xmlText, "application/xml");
  if (doc.querySelector("parsererror")) return { text: "", count: 0 };

  const paragraphStack = [];
  const paragraphs = [];
  let loose = "";

  const appendText = (s) => {
    if (!s) return;
    if (paragraphStack.length > 0) {
      paragraphStack[paragraphStack.length - 1] += s;
    } else {
      loose += s;
    }
  };

  const walk = (node) => {
    if (!node || node.nodeType !== 1) return; // ELEMENT_NODE
    const local = node.localName;
    if (local === "p") {
      paragraphStack.push("");
      for (let child = node.firstChild; child; child = child.nextSibling) {
        walk(child);
      }
      const trimmed = (paragraphStack.pop() || "").trim();
      if (trimmed) paragraphs.push(trimmed);
      return;
    }
    if (local === "br" || local === "cr") {
      appendText("\n");
      return;
    }
    if (local === "tab") {
      appendText(" ");
      return;
    }
    if (local === "t") {
      appendText(node.textContent || "");
      return;
    }
    for (let child = node.firstChild; child; child = child.nextSibling) {
      walk(child);
    }
  };

  if (doc.documentElement) walk(doc.documentElement);
  if (paragraphs.length > 0) {
    return { text: paragraphs.join("\n"), count: paragraphs.length };
  }
  const fallback = loose.trim();
  return { text: fallback, count: fallback ? 1 : 0 };
}

async function extractPptxBuffer(arrayBuffer) {
  const slideRe = /^ppt\/slides\/slide(\d+)\.xml$/i;
  const noteRe = /^ppt\/notesSlides\/notesSlide(\d+)\.xml$/i;
  const entries = await readZipEntries(arrayBuffer, (name) => slideRe.test(name) || noteRe.test(name));

  const slides = new Map();
  const notes = new Map();
  for (const e of entries) {
    const sm = e.name.match(slideRe);
    const nm = e.name.match(noteRe);
    const { text } = extractXmlParagraphText(e.text);
    if (!text) continue;
    if (sm) slides.set(Number(sm[1]), text);
    else if (nm) notes.set(Number(nm[1]), text);
  }
  const allNums = Array.from(new Set([...slides.keys(), ...notes.keys()])).sort((a, b) => a - b);
  let out = "";
  let hitLimit = false;
  for (let i = 0; i < allNums.length; i++) {
    const num = allNums[i];
    const body = slides.get(num);
    const note = notes.get(num);
    out += `[Slide ${num}]\n`;
    if (body) out += `${body}\n`;
    if (note) out += `Notes: ${note}\n`;
    out += "\n";
    if (out.length >= MAX_EXTRACTED_CHARS) {
      if (i < allNums.length - 1) hitLimit = true;
      break;
    }
  }
  return { raw: out, unitCount: allNums.length, unitLabel: "页", hitLimit };
}

async function extractDocxBuffer(arrayBuffer) {
  const entries = await readZipEntries(arrayBuffer, (name) => name.toLowerCase() === "word/document.xml");
  if (!entries.length) {
    throw new Error("未找到 DOCX 正文（word/document.xml）");
  }
  const { text, count } = extractXmlParagraphText(entries[0].text);
  return { raw: text, unitCount: count, unitLabel: "段", hitLimit: false };
}

async function extractPdfBuffer(arrayBuffer) {
  const pdfjs = await loadPdfJs();
  const loadingTask = pdfjs.getDocument({
    data: new Uint8Array(arrayBuffer),
    useWorkerFetch: false,
    isEvalSupported: false,
  });
  let doc = null;
  try {
    doc = await loadingTask.promise;
    let out = "";
    let hitLimit = false;
    const pageCount = doc.numPages || 0;
    for (let p = 1; p <= pageCount; p++) {
      const page = await doc.getPage(p);
      try {
        const content = await page.getTextContent();
        const pageText = (content.items || [])
          .map((it) => it.str || "")
          .join(" ")
          .replace(/\s{2,}/g, " ")
          .trim();
        if (pageText) {
          out += `${pageText}\n\n`;
        }
      } finally {
        try {
          page.cleanup();
        } catch {}
      }
      if (out.length >= MAX_EXTRACTED_CHARS) {
        if (p < pageCount) hitLimit = true;
        break;
      }
    }
    return { raw: out, unitCount: pageCount, unitLabel: "页", hitLimit };
  } catch (err) {
    if (err?.name === "PasswordException") {
      throw new Error("该 PDF 已加密，请先解除密码保护后再导入");
    }
    throw err;
  } finally {
    try {
      await doc?.destroy();
    } catch {}
    try {
      await loadingTask?.destroy();
    } catch {}
  }
}

export async function extractSlideFile(file) {
  if (!file) throw new Error("未选择文件");
  if (file.size > MAX_FILE_BYTES) {
    throw new Error("课件文件过大（超过 25 MB），请拆分或导出节选后再试");
  }
  if (file.size === 0) {
    throw new Error("文件内容为空");
  }
  const fileName = file.name || "courseware";
  const ext = fileName.includes(".") ? fileName.split(".").pop().toLowerCase() : "";
  const mime = String(file.type || "").toLowerCase();

  if (ext === "ppt" || ext === "doc") {
    throw new Error("暂不支持 .ppt/.doc 旧版二进制格式，请另存为 .pptx/.docx/.pdf 后导入");
  }

  let res;
  if (ext === "pdf" || mime === "application/pdf") {
    res = await extractPdfBuffer(await file.arrayBuffer());
  } else if (ext === "pptx" || mime.includes("presentationml")) {
    res = await extractPptxBuffer(await file.arrayBuffer());
  } else if (ext === "docx" || mime.includes("wordprocessingml")) {
    res = await extractDocxBuffer(await file.arrayBuffer());
  } else if (["txt", "md", "markdown", "srt", "csv"].includes(ext) || mime.startsWith("text/")) {
    const txt = (await file.text()).replace(/^\uFEFF/, "");
    const lines = txt.split(/\r?\n/).filter((l) => l.trim()).length;
    res = { raw: txt, unitCount: lines, unitLabel: "行" };
  } else {
    throw new Error("暂不支持此文件格式，请选择 PDF / PPTX / DOCX / TXT / MD");
  }

  const { text, truncated } = cleanAndTruncate(res.raw, res.hitLimit);
  if (!text) {
    if (ext === "pdf" || mime === "application/pdf") {
      throw new Error("该 PDF 未包含可提取文字（可能是纯图片扫描件），请转为文字版或复制文本");
    }
    throw new Error("未从文件中提取到有效文字");
  }

  return {
    fileName,
    text,
    unitCount: res.unitCount,
    unitLabel: res.unitLabel,
    truncated,
  };
}
