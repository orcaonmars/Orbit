// Writes the drawing libraries that Orbit packs, and their licence texts. With --check it only says whether the files in
// the repository are the ones this makes. Run `npm ci` in this folder first. See app/src/main/assets/diagram/SOURCE.txt.
import { build } from 'esbuild';
import { createHash } from 'node:crypto';
import { readFile, readdir, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const assets = join(here, '../../app/src/main/assets');
const sha256 = (data) => createHash('sha256').update(data).digest('hex');
const text = async (path) => (await readFile(path, 'utf8')).replace(/\r\n/g, '\n').trimEnd();
const allowed = new Set(['MIT', 'ISC', 'BSD-3-Clause', 'BSD-2-Clause', 'Apache-2.0', '0BSD']);

const made = await build({
  absWorkingDir: here, entryPoints: ['chart.js'], bundle: true, minify: true, write: false, metafile: true,
  format: 'iife', platform: 'browser', target: 'chrome80', charset: 'ascii', legalComments: 'none', logLevel: 'warning'
});

/** The licence of every package with code in the chart file. */
async function chartNotices() {
  const inputs = Object.entries(Object.values(made.metafile.outputs)[0].inputs).filter(([, part]) => part.bytesInOutput > 0);
  const folders = new Set();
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
  return 'The libraries inside assets/diagram/chart.js. scripts/drawings builds that file.\n\n' + parts.join('\n\n\n') + '\n';
}

const mermaid = join(here, 'node_modules/mermaid');
const version = JSON.parse(await readFile(join(mermaid, 'package.json'), 'utf8')).version;
const files = {
  'diagram/chart.js': Buffer.from(made.outputFiles[0].contents),
  'diagram/mermaid.min.js': await readFile(join(mermaid, 'dist/mermaid.min.js')),
  'licenses/charts.txt': Buffer.from(await chartNotices()),
  'licenses/mermaid.txt': Buffer.from(`Mermaid ${version}\nhttps://github.com/mermaid-js/mermaid\n\n` +
    'Orbit packs dist/mermaid.min.js from the npm package unchanged, as assets/diagram/mermaid.min.js.\n\n' +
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
