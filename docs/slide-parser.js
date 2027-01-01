// Local courseware document text extractor for Web / PWA:
// Supports .pdf (vendored pdfjs-dist), .pptx & .docx (zero-dep ZIP + XML), and .txt / .md / .srt / .csv.

const MAX_FILE_BYTES = 25 * 1024 * 1024;
const MAX_EXTRACTED_CHARS = 30000;
const MAX_ZIP_ENTRIES = 1000;
const MAX_UNCOMPRESSED_BYTES = 20 * 1024 * 1024;

let pdfjsPromise = null;

async function loadPdfJs() {
  if (!pdfjsPromise) {
    pdfjsPromise = import("./vendor/pdfjs/pdf.min.mjs").then((mod) => {
      mod.GlobalWorkerOptions.workerSrc = new URL("./vendor/pdfjs/pdf.worker.min.mjs", import.meta.url).href;
      return mod;
    });
  }
  return pdfjsPromise;
}

function cleanAndTruncate(raw) {
  const normalized = String(raw || "")
    .replace(/\r\n?/g, "\n")
    .replace(/[ \t]{2,}/g, " ")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
  if (normalized.length > MAX_EXTRACTED_CHARS) {
    return { text: normalized.slice(0, MAX_EXTRACTED_CHARS).trim(), truncated: true };
  }
  return { text: normalized, truncated: false };
}

async function inflateRawBytes(compressedBytes) {
  if (typeof DecompressionStream !== "function") {
    throw new Error("当前浏览器不支持内置 ZIP 解压，请改用新版 Chrome/Safari 或直接粘贴文本");
  }
  const ds = new DecompressionStream("deflate-raw");
  const writer = ds.writable.getWriter();
  writer.write(compressedBytes);
  writer.close();
  const reader = ds.readable.getReader();
  const chunks = [];
  let total = 0;
  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_UNCOMPRESSED_BYTES) {
      await reader.cancel();
      throw new Error("课件解压后体积过大（超过 20 MB），请拆分后再试");
    }
    chunks.push(value);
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
 * Minimal ZIP Central Directory reader supporting method 0 (Stored) and method 8 (Deflate).
 */
async function readZipEntries(arrayBuffer, predicate) {
  const bytes = new Uint8Array(arrayBuffer);
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (bytes.length < 22) {
    throw new Error("文件不是有效的 Office ZIP 文档");
  }

  // Locate End of Central Directory (0x06054b50) within trailing 65,557 bytes
  const minPos = Math.max(0, bytes.length - 65557);
  let eocdPos = -1;
  for (let i = bytes.length - 22; i >= minPos; i--) {
    if (view.getUint32(i, true) === 0x06054b50) {
      eocdPos = i;
      break;
    }
  }
  if (eocdPos < 0) {
    throw new Error("未找到 ZIP 目录索引，文件可能已损坏");
  }

  const totalEntries = view.getUint16(eocdPos + 10, true);
  if (totalEntries > MAX_ZIP_ENTRIES) {
    throw new Error("课件压缩包条目过多，无法安全解析");
  }
  const cdOffset = view.getUint32(eocdPos + 16, true);
  const decoder = new TextDecoder("utf-8");
  const results = [];
  let pos = cdOffset;
  let totalOutBytes = 0;

  for (let i = 0; i < totalEntries; i++) {
    if (pos + 46 > bytes.length || view.getUint32(pos, true) !== 0x02014b50) break;
    const method = view.getUint16(pos + 10, true);
    const compSize = view.getUint32(pos + 20, true);
    const nameLen = view.getUint16(pos + 28, true);
    const extraLen = view.getUint16(pos + 30, true);
    const commentLen = view.getUint16(pos + 32, true);
    const localHeaderOff = view.getUint32(pos + 42, true);

    const name = decoder.decode(bytes.subarray(pos + 46, pos + 46 + nameLen)).replace(/\\/g, "/");
    pos += 46 + nameLen + extraLen + commentLen;

    if (!predicate(name)) continue;
    if (localHeaderOff + 30 > bytes.length || view.getUint32(localHeaderOff, true) !== 0x04034b50) continue;

    const lNameLen = view.getUint16(localHeaderOff + 26, true);
    const lExtraLen = view.getUint16(localHeaderOff + 28, true);
    const dataStart = localHeaderOff + 30 + lNameLen + lExtraLen;
    const dataEnd = dataStart + compSize;
    if (dataEnd > bytes.length) continue;

    const slice = bytes.subarray(dataStart, dataEnd);
    let contentBytes;
    if (method === 0) {
      contentBytes = slice;
    } else if (method === 8) {
      contentBytes = await inflateRawBytes(slice);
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

  const allNodes = doc.getElementsByTagName("*");
  const paragraphs = [];
  for (let i = 0; i < allNodes.length; i++) {
    const el = allNodes[i];
    if (el.localName === "p") {
      const descendants = el.getElementsByTagName("*");
      let pBuf = "";
      for (let j = 0; j < descendants.length; j++) {
        if (descendants[j].localName === "t") {
          pBuf += descendants[j].textContent || "";
        }
      }
      const trimmed = pBuf.trim();
      if (trimmed) paragraphs.push(trimmed);
    }
  }
  if (paragraphs.length > 0) {
    return { text: paragraphs.join("\n"), count: paragraphs.length };
  }
  const parts = [];
  for (let i = 0; i < allNodes.length; i++) {
    if (allNodes[i].localName === "t") {
      const v = (allNodes[i].textContent || "").trim();
      if (v) parts.push(v);
    }
  }
  return { text: parts.join(" "), count: parts.length > 0 ? 1 : 0 };
}

async function extractPptxBuffer(arrayBuffer) {
  const slideRe = /^ppt\/slides\/slide(\d+)\.xml$/i;
  const noteRe = /^ppt\/notesSlides\/notesSlide(\d+)\.xml$/i;
  const entries = await readZipEntries(arrayBuffer, (name) => slideRe.test(name) || noteRe.test(name));

  const slides = [];
  const notes = new Map();
  for (const e of entries) {
    const sm = e.name.match(slideRe);
    const nm = e.name.match(noteRe);
    const { text } = extractXmlParagraphText(e.text);
    if (!text) continue;
    if (sm) slides.push({ num: Number(sm[1]), text });
    else if (nm) notes.set(Number(nm[1]), text);
  }
  slides.sort((a, b) => a.num - b.num);
  let out = "";
  for (const s of slides) {
    out += `[Slide ${s.num}]\n${s.text}\n`;
    const note = notes.get(s.num);
    if (note) out += `Notes: ${note}\n`;
    out += "\n";
    if (out.length >= MAX_EXTRACTED_CHARS) break;
  }
  return { raw: out, unitCount: slides.length, unitLabel: "页" };
}

async function extractDocxBuffer(arrayBuffer) {
  const entries = await readZipEntries(arrayBuffer, (name) => name.toLowerCase() === "word/document.xml");
  if (!entries.length) {
    throw new Error("未找到 DOCX 正文（word/document.xml）");
  }
  const { text, count } = extractXmlParagraphText(entries[0].text);
  return { raw: text, unitCount: count, unitLabel: "段" };
}

async function extractPdfBuffer(arrayBuffer) {
  const pdfjs = await loadPdfJs();
  const doc = await pdfjs.getDocument({
    data: new Uint8Array(arrayBuffer),
    useWorkerFetch: false,
    isEvalSupported: false,
  }).promise;
  let out = "";
  const pageCount = doc.numPages || 0;
  for (let p = 1; p <= pageCount; p++) {
    const page = await doc.getPage(p);
    const content = await page.getTextContent();
    const pageText = (content.items || [])
      .map((it) => it.str || "")
      .join(" ")
      .replace(/\s{2,}/g, " ")
      .trim();
    if (pageText) {
      out += `${pageText}\n\n`;
    }
    if (out.length >= MAX_EXTRACTED_CHARS) break;
  }
  return { raw: out, unitCount: pageCount, unitLabel: "页" };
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

  const { text, truncated } = cleanAndTruncate(res.raw);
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
