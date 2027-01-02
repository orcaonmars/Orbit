import {
  AlignmentType, BorderStyle, Document, ExternalHyperlink, Footer, HeadingLevel, ImageRun, LevelFormat, Packer, PageNumber,
  Paragraph, ShadingType, Table, TableCell, TableLayoutType, TableRow, TextRun, WidthType
} from 'docx';
import { latexToMath, Math as Equation, MathParagraph } from 'docx/math';

// Makes a Word file from the blocks that Pagoda read from a document (WordExport.kt), so the file says what the PDF says.
// Formulas become Word's own equations, which stay editable. The page has no network and nothing of the document runs here.

const INK = '15181B', QUIET = '5F666E', LINE = 'C9CDD2', TINT = 'F1F3F4';
/** A4 less its margins, in twentieths of a point and in CSS pixels. */
const ROOM = { twips: 9026, width: 600, height: 860 };
const STEP = 480, DEEPEST = 4;
const HEADINGS = [HeadingLevel.HEADING_1, HeadingLevel.HEADING_2, HeadingLevel.HEADING_3, HeadingLevel.HEADING_4,
  HeadingLevel.HEADING_5, HeadingLevel.HEADING_6];
const ALIGN = { start: AlignmentType.LEFT, center: AlignmentType.CENTER, end: AlignmentType.RIGHT };

function equation(latex, display) {
  const children = latexToMath(latex);
  return display ? new MathParagraph({ children: [new Equation({ children })] }) : new Equation({ children });
}

const id = (latex, display) => (display ? 'd' : 'i') + latex;

/** The formulas Word has no equation for. Pagoda draws those and asks again with the pictures. */
function missing({ blocks, formulas }) {
  const found = new Map();
  const look = (latex, display) => {
    if (id(latex, display) in formulas || found.has(id(latex, display))) return;
    try { equation(latex, display); } catch { found.set(id(latex, display), { latex, display }); }
  };
  const spans = (list) => list.forEach((span) => span.math != null && look(span.math, false));
  for (const block of blocks) {
    if (block.is === 'math' && block.latex != null) look(block.latex, true);
    else if (block.is === 'table') [block.header, ...block.rows].forEach((row) => row.forEach(spans));
    else if (block.spans) spans(block.spans);
  }
  return [...found.values()];
}

function image({ png, width, height, alt }) {
  const scale = Math.min(1, ROOM.width / width, ROOM.height / height);
  const name = alt.slice(0, 1000);
  return new ImageRun({
    type: 'png', data: Uint8Array.from(atob(png), (c) => c.charCodeAt(0)), altText: { name: 'Picture', title: '', description: name },
    transformation: { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) }
  });
}

const lines = (text, look) => text.split('\n').map((line, index) => new TextRun({ ...look, text: line, ...(index && { break: 1 }) }));

async function write({ title, language, asianFont, blocks, formulas }) {
  const lists = [];
  /** The number each depth of list has reached. An item that doesn't follow it starts a list of its own. */
  let reached = [];

  function formula(latex, display, source) {
    try { return equation(latex, display); } catch {
      const drawn = formulas[id(latex, display)];
      return drawn ? image({ ...drawn, alt: latex }) : new TextRun({ text: source, style: 'CodeWords' });
    }
  }

  function inline(spans, more = {}) {
    return spans.flatMap((span) => {
      if (span.math != null) return [formula(span.math, false, span.text)];
      const look = { ...more, ...(span.bold && { bold: true }), ...(span.italic && { italics: true }), ...(span.code && { style: 'CodeWords' }) };
      if (span.url) return [new ExternalHyperlink({ link: span.url, children: lines(span.text, { ...look, style: 'Hyperlink' }) })];
      return lines(span.text, look);
    });
  }

  function numbering({ number, depth }) {
    const before = reached[depth];
    reached = reached.slice(0, depth);
    if (before && before.number === number - 1) reached[depth] = { list: before.list, number };
    else {
      reached[depth] = { list: lists.length, number };
      lists.push(number);
    }
    return { reference: 'list' + reached[depth].list, level: depth };
  }

  function table({ header, align, rows }) {
    const all = [header, ...rows], columns = header.length;
    const size = (cell) => cell ? cell.reduce((sum, span) => sum + span.text.length, 0) : 0;
    // Wide columns for long text, but never so narrow that a number breaks.
    const share = header.map((_, column) => Math.min(40, Math.max(6, ...all.map((row) => size(row[column])))));
    const total = share.reduce((sum, value) => sum + value, 0);
    const widths = share.map((value) => Math.floor(ROOM.twips * value / total));
    const border = { style: BorderStyle.SINGLE, size: 4, color: LINE };
    return new Table({
      columnWidths: widths, width: { size: widths.reduce((sum, value) => sum + value, 0), type: WidthType.DXA }, layout: TableLayoutType.AUTOFIT,
      borders: { top: border, bottom: border, left: border, right: border, insideHorizontal: border, insideVertical: border },
      rows: all.map((row, index) => new TableRow({
        cantSplit: true, ...(index === 0 && { tableHeader: true }),
        children: Array.from({ length: columns }, (_, column) => new TableCell({
          width: { size: widths[column], type: WidthType.DXA }, margins: { top: 60, bottom: 60, left: 110, right: 110 },
          ...(index === 0 && { shading: { type: ShadingType.CLEAR, fill: TINT, color: 'auto' } }),
          children: [new Paragraph({ spacing: { after: 0 }, alignment: ALIGN[align[column]], children: inline(row[column] ?? [], index ? {} : { bold: true }) })]
        }))
      }))
    });
  }

  function block(item) {
    // Numbers go on after a picture or code inside a list, but not after a heading, words or a table.
    if (!['item', 'code', 'picture'].includes(item.is)) reached = [];
    const centered = (child) => [new Paragraph({ alignment: AlignmentType.CENTER, children: [child] })];
    switch (item.is) {
      case 'heading': return [new Paragraph({ heading: HEADINGS[item.level - 1], children: inline(item.spans) })];
      case 'paragraph': return [new Paragraph({ children: inline(item.spans) })];
      case 'quote': return [new Paragraph({ indent: { left: 240 }, border: { left: { style: BorderStyle.SINGLE, size: 12, space: 10, color: LINE } }, children: inline(item.spans) })];
      case 'item': {
        const depth = Math.min(DEEPEST, item.depth);
        if (item.number == null) reached = reached.slice(0, depth);
        return [new Paragraph({ spacing: { after: 40 }, children: inline(item.spans),
          numbering: item.number == null ? { reference: 'bullets', level: depth } : numbering({ number: item.number, depth }) })];
      }
      case 'math': return centered(item.latex == null ? new TextRun({ text: item.source, style: 'CodeWords' }) : formula(item.latex, true, item.source));
      case 'picture': return centered(image(item));
      case 'code': return [new Paragraph({ style: 'CodeBlock', shading: { type: ShadingType.CLEAR, fill: TINT, color: 'auto' }, children: lines(item.code) })];
      case 'table': return [table(item), new Paragraph({ spacing: { after: 80 } })];
      case 'rule': return [new Paragraph({ border: { bottom: { style: BorderStyle.SINGLE, size: 6, space: 1, color: LINE } } })];
      default: return [];
    }
  }

  const children = blocks.flatMap(block);
  const face = (name) => ({ ascii: name, hAnsi: name, cs: name, eastAsia: asianFont });
  const font = face('Segoe UI'), mono = face('Consolas');
  const heading = (size, before) => ({ run: { font, size, bold: true, color: INK }, paragraph: { spacing: { before, after: 100 }, keepNext: true } });
  const levels = (format, text, start) => Array.from({ length: DEEPEST + 1 }, (_, level) => ({
    level, format, text: text(level), start, alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: STEP * (level + 1), hanging: 360 } } }
  }));
  const file = new Document({
    title, creator: 'Pagoda', description: '',
    styles: {
      default: {
        document: { run: { font, size: 21, color: INK, language: { value: 'en-US', eastAsia: language } }, paragraph: { spacing: { after: 140, line: 288 } } },
        heading1: heading(36, 0), heading2: heading(28, 320), heading3: heading(24, 260),
        heading4: heading(22, 220), heading5: heading(21, 200), heading6: heading(21, 200)
      },
      paragraphStyles: [{ id: 'CodeBlock', name: 'Code block', basedOn: 'Normal', run: { font: mono, size: 18 }, paragraph: { spacing: { before: 80, after: 160, line: 252 } } }],
      characterStyles: [{ id: 'CodeWords', name: 'Code words', run: { font: mono, size: 19 } }]
    },
    numbering: { config: [
      { reference: 'bullets', levels: levels(LevelFormat.BULLET, () => '•', 1) },
      ...lists.map((start, index) => ({ reference: 'list' + index, levels: levels(LevelFormat.DECIMAL, (level) => `%${level + 1}.`, start) }))
    ] },
    sections: [{
      properties: { page: { size: { width: 11906, height: 16838 }, margin: { top: 1300, bottom: 1300, left: 1440, right: 1440 } } },
      footers: { default: new Footer({ children: [new Paragraph({ alignment: AlignmentType.CENTER, children: [
        new TextRun({ children: [PageNumber.CURRENT, ' / ', PageNumber.TOTAL_PAGES], size: 17, color: QUIET })] })] }) },
      children
    }]
  });
  return Packer.toBase64String(file);
}

async function answer(job) {
  try {
    job.formulas = Object.assign(Object.create(null), job.formulas);
    const need = missing(job);
    return need.length ? { need } : { file: await write(job) };
  } catch (error) {
    return { error: String(error).slice(0, 300) };
  }
}

addEventListener('message', (event) => {
  const port = event.ports[0];
  if (event.data !== 'port' || !port) return;
  port.onmessage = async ({ data }) => port.postMessage(JSON.stringify(await answer(JSON.parse(data))));
}, { once: true });
