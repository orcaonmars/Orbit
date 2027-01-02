import { makeOffice } from './make';
import { asMarkdown, readSpec, SpecError, type OfficeKind } from './spec';
import { toBase64 } from './zip';

// Makes a PowerPoint or an Excel file from the JSON a model wrote (OfficeExport.kt). The page has no network and nothing
// of the JSON runs here. Every other file in this folder is the same as in Pagoda Desktop, in src/office.
interface Job { kind: OfficeKind; text: string; title: string; asianFont: string; chart: string }

async function answer({ kind, text, title, asianFont, chart }: Job): Promise<object> {
  try {
    const spec = readSpec(kind, text);
    const file = toBase64(await makeOffice(kind, text, { title, font: 'Segoe UI', asianFont, chart }));
    return { file, count: spec.kind === 'slides' ? spec.slides.length : spec.sheets.length, text: asMarkdown(spec, 50) };
  } catch (error) {
    return error instanceof SpecError ? { problem: error.problems.join(' ') } : { error: String(error).slice(0, 300) };
  }
}

addEventListener('message', event => {
  const port = event.ports[0];
  if (event.data !== 'port' || !port) return;
  port.onmessage = async ({ data }) => port.postMessage(JSON.stringify(await answer(JSON.parse(data))));
}, { once: true });
