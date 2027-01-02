import { parse, View } from 'vega';
import { compile } from 'vega-lite';
import { expressionInterpreter } from 'vega-interpreter';

// Series colours in a fixed order. Neighbours stay apart for colour-blind readers on Pagoda's light and dark surfaces.
const SERIES = {
  dark: ['#338CED', '#E76624', '#00A888', '#D28E05', '#E24D8B', '#0AAC23', '#9887EF', '#EB6263'],
  light: ['#257DE0', '#F47230', '#00B894', '#F2A600', '#EE7FAC', '#008A17', '#6A4CE2', '#EC4647']
};
const GRID = { dark: '#33383E', light: '#DDE0E3' };
const FONT = 'Orbit, sans-serif';

function config({ dark, colors }) {
  const theme = dark ? 'dark' : 'light';
  const { text, border } = colors;
  const words = {
    labelColor: text, titleColor: text, labelFont: FONT, titleFont: FONT,
    labelFontSize: 12, titleFontSize: 12, titleFontWeight: 600
  };
  return {
    background: 'transparent',
    range: { category: SERIES[theme] },
    axis: { ...words, gridColor: GRID[theme], domainColor: border, tickColor: border },
    // A phone is narrow, so the names of the series go under the chart.
    legend: { ...words, orient: 'bottom', columns: 3 },
    title: { color: text, subtitleColor: text, font: FONT, subtitleFont: FONT, fontSize: 14, fontWeight: 600, anchor: 'start' },
    style: { 'guide-label': { fill: text, font: FONT }, 'guide-title': { fill: text, font: FONT } },
    view: { stroke: null }, header: words, mark: { color: SERIES[theme][0] }, text: { color: text },
    line: { strokeWidth: 2 }, point: { size: 64 }, bar: { cornerRadiusEnd: 4 },
    scale: { barBandPaddingInner: 0.4 }, axisXDiscrete: { labelAngle: -35 }
  };
}

// Charts hold their own data. Nothing is fetched, opened or linked.
const refuse = () => Promise.reject(new Error('A chart can only use data written in it.'));
const CLOSED = { load: refuse, sanitize: refuse, http: refuse, file: refuse };

/** Whether a data source anywhere in the chart points outside it. */
function outside(value) {
  if (Array.isArray(value)) return value.some(outside);
  if (!value || typeof value !== 'object') return false;
  const { data, values: _rows, ...rest } = value;
  return Boolean(data && typeof data === 'object' && 'url' in data) || Object.values(rest).some(outside);
}

/** Leaves out "nearest" from selections. It only finds the point under a mouse, and these charts are still pictures. */
function still(value) {
  if (Array.isArray(value)) return value.map(still);
  if (!value || typeof value !== 'object') return value;
  return Object.fromEntries(Object.entries(value).map(([key, item]) => {
    if (key === 'data' || key === 'datasets') return [key, item];
    if (key !== 'select' || !item || typeof item !== 'object') return [key, still(item)];
    const { nearest: _nearest, ...select } = item;
    return [key, select];
  }));
}

/** SVG text for a Vega-Lite chart. An interpreter reads its formulas, because the page allows no eval. */
async function vegaLiteSvg(job, width) {
  const spec = JSON.parse(job.source);
  if (!spec || typeof spec !== 'object' || Array.isArray(spec)) throw new Error('not a chart');
  if (outside(spec)) await refuse();
  const single = 'mark' in spec || 'layer' in spec;
  if (!single && !['hconcat', 'vconcat', 'concat', 'facet', 'repeat', 'spec'].some((key) => key in spec)) throw new Error('no mark');
  const lite = { ...still(spec) };
  // One plot is as wide as its place on the phone, whatever width it asks for. Steps and grids of plots keep theirs.
  if (single && (typeof spec.width !== 'object' || spec.width === null)) Object.assign(lite, { width, autosize: { type: 'fit-x', contains: 'padding' } });
  if (spec.height === 'container') lite.height = 260;
  const problems = [];
  const logger = {
    warn: () => logger, info: () => logger, debug: () => logger, level: () => logger,
    error: (...args) => { problems.push(args.map(String).join(' ')); return logger; }
  };
  const compiled = compile(lite, { config: config(job), logger }).spec;
  const view = new View(parse(compiled, undefined, { ast: true }), { expr: expressionInterpreter, loader: CLOSED, renderer: 'none', logger });
  try {
    const svg = await view.toSVG();
    if (problems.length) throw new Error(problems[0]);
    return svg;
  } finally {
    view.finalize();
  }
}

globalThis.vegaLiteSvg = vegaLiteSvg;
