// Exercise the shipped pages with the JavaScript methods available on the Android 8 emulator.
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createContext, runInContext } from 'node:vm';

const source = (name) => readFile(new URL('../../app/src/main/assets/diagram/' + name, import.meta.url), 'utf8');
const androidEight = `
  delete Object.fromEntries;
  delete String.prototype.matchAll;
  delete globalThis.queueMicrotask;
  delete globalThis.globalThis;
`;
const page = createContext({ setTimeout, clearTimeout, setInterval, clearInterval, performance });
const run = (code) => runInContext(code, page);
run(`
  globalThis.window = globalThis;
  globalThis.addEventListener = () => {};
  globalThis.Document = class {
    createElement() { return { getContext() { return null; } }; }
    createElementNS() {}
  };
  globalThis.document = new Document();
  delete Array.prototype.at;
  delete String.prototype.at;
  delete String.prototype.replaceAll;
  delete Object.hasOwn;
  delete globalThis.structuredClone;
  ${androidEight}
`);

const draw = await source('draw.js');
for (const script of [draw, await source('mermaid.min.js'), await source('chart.js')]) {
  assert.doesNotMatch(script, /\|\|=|&&=|\?\?=/, 'WebView 83 cannot parse logical assignment');
}
assert.ok(!draw.includes('replaceChildren('));
run(draw);
assert.equal(run('[1, 2, 3].at(-1)'), 3);
assert.equal(run('[1].at(-2)'), undefined);
assert.equal(run('"abc".at(-2)'), 'b');
assert.equal(run('"a.b.c".replaceAll(".", "-")'), 'a-b-c');
assert.equal(run('"a,b,c".replaceAll(/,/g, "-")'), 'a-b-c');
assert.equal(run('Object.hasOwn(Object.create({ a: 1 }), "a")'), false);

// A flow chart needs the same compatibility methods while parsing its nodes.
run(await source('mermaid.min.js'));
assert.equal(run('globalThis === window'), true);
assert.equal(await run('new Promise(resolve => queueMicrotask(() => resolve(5)))'), 5);
assert.equal(run('const original = { a: [{ x: 2 }] }; structuredClone(original).a[0].x = 3; original.a[0].x'), 2);
assert.equal(run('Object.fromEntries([["title", 1], ["title", 2]]).title'), 2);
assert.equal(run('const pattern = /a/g; pattern.lastIndex = 1; [..."aa".matchAll(pattern)][0].index'), 1);
assert.equal(run('pattern.lastIndex'), 1);
assert.equal(run('[..."𝄞".matchAll(/(?:)/gu)].length'), 2);
await run('mermaid.parse("flowchart LR\\nA[One] --> B[Two]")');

// Load the real chart library. Some missing methods stop the script before it can register the renderer.
run(await source('chart.js'));
const svg = await run(`vegaLiteSvg({
  colors: { text: '#111', border: '#555' }, dark: false,
  source: JSON.stringify({
    data: { values: [{ name: 'Clouds', value: 3 }] },
    mark: 'bar', encoding: { x: { field: 'name', type: 'nominal' }, y: { field: 'value', type: 'quantitative' } }
  })
}, 300)`);
assert.match(svg, /<svg/);
assert.match(svg, /Clouds/);

// Each document opens its own page. Neither can rely on a drawing having run first.
async function exportFile(script, job) {
  let connect, result;
  const context = createContext({
    TextEncoder, TextDecoder, setTimeout, clearTimeout, atob, btoa,
    addEventListener(name, listen) { if (name === 'message') connect = listen; }
  });
  runInContext('globalThis.window = globalThis;' + androidEight, context);
  runInContext(await source('../document/' + script), context);
  const port = { postMessage(data) { result = JSON.parse(data); } };
  connect({ data: 'port', ports: [port] });
  await port.onmessage({ data: JSON.stringify({ title: 'Tides', asianFont: 'Arial', ...job }) });
  assert.match(result.file ?? '', /^UEsDB/, result.error ?? result.problem ?? script);
  return result;
}

await exportFile('word.js', {
  language: 'en', blocks: [{ is: 'paragraph', spans: [{ text: 'High tide' }] }], formulas: {}
});
const book = await exportFile('office.js', {
  kind: 'sheets', text: JSON.stringify({ sheets: [{ name: 'Heights', columns: ['Depth'], rows: [[2]] }] })
});
assert.equal(book.count, 1);
