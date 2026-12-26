// Exercise the shipped page with the JavaScript methods available on Android 11's stock WebView.
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createContext, runInContext } from 'node:vm';

const source = (name) => readFile(new URL('../../app/src/main/assets/diagram/' + name, import.meta.url), 'utf8');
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
assert.equal(run('const original = { a: [{ x: 2 }] }; structuredClone(original).a[0].x = 3; original.a[0].x'), 2);

// A flow chart needs the same compatibility methods while parsing its nodes.
run(await source('mermaid.min.js'));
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
