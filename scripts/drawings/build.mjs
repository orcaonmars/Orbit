// Writes the drawing libraries that Pagoda packs, and their licence texts. With --check it only says whether the files in
// the repository are the ones this makes. Run `npm ci` in this folder first. See app/src/main/assets/diagram/SOURCE.txt.
import { build, transform } from 'esbuild';
import { createHash } from 'node:crypto';
import { readFile, readdir, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const assets = join(here, '../../app/src/main/assets');
const sha256 = (data) => createHash('sha256').update(data).digest('hex');
const text = async (path) => (await readFile(path, 'utf8')).replace(/\r\n/g, '\n').trimEnd();
const allowed = new Set(['MIT', 'ISC', 'BSD-3-Clause', 'BSD-2-Clause', 'Apache-2.0', '0BSD']);

const compatibility = await text(join(here, 'webview.js'));
const offline = { banner: { js: compatibility } };
const bundle = (entry, more) => build({
  absWorkingDir: here, entryPoints: [entry], bundle: true, minify: true, write: false, metafile: true,
  format: 'iife', platform: 'browser', target: 'chrome69', charset: 'ascii', legalComments: 'none', logLevel: 'warning', ...more
});
const made = await bundle('chart.js', offline);

// The style sheet goes in as text, with its fonts inside. Every WebView reads WOFF2, so the older font files stay out.
const styleText = { name: 'style-text', setup(build) {
  build.onLoad({ filter: /katex\.min\.css$/ }, async ({ path }) => {
    const css = (await readFile(path, 'utf8')).replace(/,url\([^)]*\.(?:woff|ttf)\) format\("(?:woff|truetype)"\)/g, '');
    const fonts = new Map();
    for (const [, name] of css.matchAll(/url\(([^)]*\.woff2)\)/g)) fonts.set(name, (await readFile(join(dirname(path), name))).toString('base64'));
    return { loader: 'text', contents: css.replace(/url\(([^)]*\.woff2)\)/g, (_, name) => `url(data:font/woff2;base64,${fonts.get(name)})`) };
  });
} };
const visuals = {};
for (const name of ['chart', 'three', 'katex']) visuals[name] = await bundle(`visual/${name}.js`, { target: 'chrome88', plugins: [styleText] });
const word = await bundle('word/word.js', offline);
// exceljs and pptxgenjs come with code for Node: files, streams, downloads, CSV and passwords. Pagoda only writes files in a
// page without a network, so each of those is swapped for a small part of its own, and none of their packages is needed.
const swaps = [
  [/^jszip$/, 'zip.ts'],
  [/(?:^|\/)utils\/zip-stream$/, 'zip-writer.ts'],
  [/^(?:node:)?(?:fs|fs\/promises|https|crypto|buffer|events|stream)$|^(?:uuid|saxes|readable-stream|image-size)$|\/csv\/csv$|\/utils\/(?:stream-buf|parse-sax|encryptor)$|^\.\/parse-sax$/, 'left-out.ts'],
];
const officeParts = { name: 'office-parts', setup(build) {
  build.onResolve({ filter: /./ }, ({ path, importer }) => {
    if (!/[\\/]node_modules[\\/](?:exceljs|pptxgenjs)[\\/]/.test(importer)) return undefined;
    const found = swaps.find(([name]) => name.test(path));
    return found && { path: join(here, 'office', found[1]) };
  });
} };
const office = await bundle('office/page.ts', { ...offline, plugins: [officeParts], define: { global: 'globalThis' } });
// These scripts sit inside a page, so text that would end or hide their own tag is written with an escape. It only occurs in strings.
const insidePage = (result) => Buffer.from(result.outputFiles[0].text.replaceAll('<!--', '<\\!--').replaceAll('</script', '<\\/script').trimEnd());

/** The licence of every package with code in these files. [inside] names packages that another one already holds in its own files. */
async function notices(intro, results, inside = []) {
  const inputs = results.flatMap((result) => Object.entries(Object.values(result.metafile.outputs)[0].inputs)).filter(([, part]) => part.bytesInOutput > 0);
  const folders = new Set(inside.map((name) => `node_modules/${name}`));
  for (const [file] of inputs) {
    const found = /^(.*node_modules\/(?:@[^/]+\/)?[^/]+)\//.exec(file);
    if (found) folders.add(found[1]);
  }
  const parts = [];
  for (const folder of [...folders].sort()) {
    const about = JSON.parse(await readFile(join(here, folder, 'package.json'), 'utf8'));
    if (!allowed.has(about.license)) throw new Error(`${about.name} has the licence ${about.license}`);
    const file = (await readdir(join(here, folder))).sort().find((name) => /^licen[cs]e(\.|$)/i.test(name));
    if (!file) throw new Error(`${about.name} has no licence file`);
    parts.push(`${about.name} ${about.version} (${about.license})\n${'='.repeat(60)}\n\n${await text(join(here, folder, file))}`);
  }
  return intro + '\n\n' + parts.join('\n\n\n') + '\n';
}

const mermaid = join(here, 'node_modules/mermaid');
const version = JSON.parse(await readFile(join(mermaid, 'package.json'), 'utf8')).version;
// Check the published input before lowering syntax that older Android WebViews cannot parse.
const published = await readFile(join(mermaid, 'dist/mermaid.min.js'));
if (sha256(published) !== 'bf855332d909c8a5ec994c173e012110dea009ff1fc5d562cd736a76d4971bc5') {
  throw new Error('The published Mermaid file changed. Check its source and notices before updating the checksum.');
}
const diagram = await transform(published, {
  target: 'chrome69', banner: compatibility, charset: 'ascii', minifyWhitespace: true, legalComments: 'inline'
});
const files = {
  'visual/chart.js': insidePage(visuals.chart),
  'visual/three.js': insidePage(visuals.three),
  'visual/katex.js': insidePage(visuals.katex),
  'licenses/visuals.txt': Buffer.from(await notices('The libraries inside assets/visual. scripts/drawings builds those files.', Object.values(visuals))),
  'document/word.js': Buffer.from(word.outputFiles[0].contents),
  'licenses/word.txt': Buffer.from(await notices('The libraries inside assets/document/word.js. scripts/drawings builds that file.', [word], ['fflate', 'nanoid'])),
  'document/office.js': Buffer.from(office.outputFiles[0].contents),
  'licenses/office.txt': Buffer.from(await notices('The libraries inside assets/document/office.js. scripts/drawings builds that file.', [office])),
  'diagram/chart.js': Buffer.from(made.outputFiles[0].contents),
  // Escape the two line-ending tabs in the parser's whitespace strings so editors cannot trim them.
  'diagram/mermaid.min.js': Buffer.from(diagram.code.replaceAll('` \t\n', '` \\t\n')),
  'licenses/charts.txt': Buffer.from(await notices('The libraries inside assets/diagram/chart.js. scripts/drawings builds that file.', [made])),
  'licenses/mermaid.txt': Buffer.from(`Mermaid ${version}\nhttps://github.com/mermaid-js/mermaid\n\n` +
    'Pagoda builds assets/diagram/mermaid.min.js from dist/mermaid.min.js with esbuild for Chrome 69.\n\n' +
    await text(join(mermaid, 'LICENSE')) + '\n\n\n' + await text(join(mermaid, 'THIRD_PARTY_NOTICES')) + '\n')
};

let different = false;
for (const [name, data] of Object.entries(files)) {
  const path = join(assets, name);
  if (process.argv.includes('--check')) {
    const same = await readFile(path).then((old) => old.equals(data), () => false);
    if (!same) { different = true; console.error(`${name} is not what this builds`); }
  } else {
    await writeFile(path, data);
  }
  console.log(`${sha256(data)}  ${name}  ${data.length}`);
}
if (different) process.exit(1);
