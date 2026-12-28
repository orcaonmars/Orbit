// Draws one Mermaid diagram or Vega-Lite chart at a time and reports only whether it worked and how large it is.
// The app sends each one as JSON data through a message port. Nothing here builds script or HTML from it.
(() => {
  'use strict';

  // The two offline libraries also need a few methods missing from Android 11's WebView.
  // Keep these local to the drawing page and leave newer WebViews' own implementations alone.
  if (!Object.hasOwn) Object.defineProperty(Object, 'hasOwn', {
    value: (object, key) => Object.prototype.hasOwnProperty.call(object, key)
  });
  for (const proto of [Array.prototype, String.prototype]) {
    if (!proto.at) Object.defineProperty(proto, 'at', {
      value(index) {
        const i = Math.trunc(index) || 0;
        const pos = i < 0 ? this.length + i : i;
        return pos < 0 || pos >= this.length ? undefined : this[pos];
      }
    });
  }
  if (!String.prototype.replaceAll) Object.defineProperty(String.prototype, 'replaceAll', {
    value(search, value) {
      if (search instanceof RegExp) {
        if (!search.global) throw new TypeError('global search required');
        return this.replace(search, value);
      }
      const literal = String(search).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      return this.replace(new RegExp(literal, 'g'), value);
    }
  });
  // Vega-Lite copies JSON chart specifications and the options we supply to it.
  if (!window.structuredClone) window.structuredClone = function copy(value) {
    if (Array.isArray(value)) return value.map(copy);
    if (!value || typeof value !== 'object') return value;
    if (value instanceof Date) return new Date(value);
    if (Object.getPrototypeOf(value) !== Object.prototype && Object.getPrototypeOf(value) !== null) {
      throw new TypeError('Unsupported chart value');
    }
    return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, copy(item)]));
  };

  // The page has no use for these, and they are ways out that a content policy doesn't cover everywhere.
  for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport', 'open']) {
    try { delete window[name]; window[name] = undefined; } catch (_) { /* already gone */ }
  }

  // Elements that load something. A content policy doesn't stop every one of them: a "preconnect" link opens a
  // connection anyway. So the page can't make them at all, neither by name nor from text.
  const makeElement = Document.prototype.createElement;
  const LOADERS = 'link|script|iframe|frame|object|embed|img|image|feimage|picture|source|video|audio|track|base|meta|portal|fencedframe';
  const byName = new RegExp('^(?:svg:)?(?:' + LOADERS + ')$', 'i');
  const inText = new RegExp('<(?:svg:)?(?:' + LOADERS + ')(?![a-z0-9-])', 'i');
  for (const [name, place] of [['createElement', 0], ['createElementNS', 1]]) {
    const make = Document.prototype[name];
    Object.defineProperty(Document.prototype, name, {
      value(...args) {
        if (byName.test(String(args[place]))) throw new TypeError('refused');
        return make.apply(this, args);
      }
    });
  }
  if (window.trustedTypes) {
    trustedTypes.createPolicy('default', {
      createHTML(text) {
        if (inText.test(text)) throw new TypeError('refused');
        return text;
      },
      createScriptURL(url) {
        if (url !== 'mermaid.min.js' && url !== 'chart.js') throw new TypeError('refused');
        return url;
      }
    });
  }

  // The two libraries, each loaded when the first drawing needs it. Only this can still make a script element.
  const loading = {};
  const library = (file) => loading[file] || (loading[file] = new Promise((done, failed) => {
    const script = makeElement.call(document, 'script');
    script.onload = done;
    script.onerror = failed;
    script.src = file;
    document.head.append(script);
  }));

  function show(element) {
    document.body.textContent = '';
    if (element) document.body.append(element);
  }

  // What a drawing may be made of. Pictures, frames, HTML inside SVG and anything that runs or loads is not here.
  const SHAPES = new Set(['svg', 'g', 'defs', 'symbol', 'use', 'marker', 'path', 'rect', 'circle', 'ellipse', 'line', 'polyline',
    'polygon', 'text', 'tspan', 'textpath', 'title', 'desc', 'style', 'lineargradient', 'radialgradient', 'stop', 'clippath',
    'mask', 'pattern', 'filter', 'fedropshadow', 'fegaussianblur', 'feoffset', 'feflood', 'fecomposite', 'femerge', 'femergenode']);

  function check(svg) {
    for (const link of [...svg.querySelectorAll('a')]) link.replaceWith(...link.childNodes);
    for (const part of [svg, ...svg.querySelectorAll('*')]) {
      if (!SHAPES.has(part.localName.toLowerCase())) throw new Error('part');
      for (const { name, value } of [...part.attributes]) {
        const key = name.toLowerCase();
        if (key.startsWith('on')) part.removeAttribute(name);
        if ((key === 'href' || key === 'xlink:href') && !value.startsWith('#')) part.removeAttribute(name);
      }
    }
  }

  /** Colours for slices and branches that the text can be read on. */
  function slices({ dark, colors: { text, border, fill } }) {
    const colors = dark ? ['#2f4c66', '#6b4a30', '#35573a', '#553f66', '#62592b', '#2c5856', '#67404c', '#4a4c54']
      : ['#cfe3f5', '#f5dcc8', '#d5ebd3', '#e8d9f0', '#f5efc4', '#cde9e7', '#f3d3dc', '#dcdce0'];
    const all = { git0: fill, gitBranchLabel0: text };
    for (let i = 0; i < 12; i++) {
      const color = colors[i % colors.length];
      Object.assign(all, { ['pie' + (i + 1)]: color, ['cScale' + i]: color, ['cScaleLabel' + i]: text, ['cScaleInv' + i]: border });
    }
    return all;
  }

  function settings(job) {
    const c = job.colors;
    return {
      startOnLoad: false,
      securityLevel: 'stricter',
      linkSchemes: [],
      // What a diagram may not change from its own text. Mermaid itself guards its security and limit settings.
      secure: ['theme', 'themeVariables', 'themeCSS', 'fontFamily', 'altFontFamily', 'look', 'htmlLabels'],
      limits: { maxSourceLength: job.maxChars, maxEdges: job.maxEdges, maxNodes: 500, maxDepth: 30, maxOutputLength: 2000000 },
      gantt: { useWidth: 900 },
      fontFamily: 'Orbit, sans-serif',
      theme: 'base',
      themeVariables: {
        darkMode: job.dark, background: c.background, mainBkg: c.fill,
        primaryColor: c.fill, primaryTextColor: c.text, primaryBorderColor: c.border, nodeBorder: c.border, nodeTextColor: c.text,
        secondaryColor: c.second, secondaryTextColor: c.text, secondaryBorderColor: c.border,
        tertiaryColor: c.background, tertiaryTextColor: c.text, tertiaryBorderColor: c.border,
        clusterBkg: c.background, clusterBorder: c.border, edgeLabelBackground: c.background, labelBackgroundColor: c.background,
        lineColor: c.line, textColor: c.text, titleColor: c.text, dropShadow: 'none',
        ...slices(job), pieStrokeColor: c.border, pieOuterStrokeColor: c.border, pieTitleTextColor: c.text, pieSectionTextColor: c.text, pieLegendTextColor: c.text,
        attributeBackgroundColorOdd: c.fill, attributeBackgroundColorEven: c.second,
        noteBkgColor: c.second, noteTextColor: c.text, noteBorderColor: c.border,
        actorLineColor: c.border, signalColor: c.line, signalTextColor: c.text
      }
    };
  }

  /** Without HTML labels, Mermaid starts the name of a short state at the left of its box. */
  function centreLabels(svg, zoom) {
    for (const node of svg.querySelectorAll('g.node')) {
      const label = node.querySelector('g.label');
      const shape = node.querySelector('rect, path');
      if (!label || !shape || !label.textContent.trim()) continue;
      const [a, b] = [shape.getBoundingClientRect(), label.getBoundingClientRect()];
      const shift = (a.left + a.width / 2 - b.left - b.width / 2) / zoom;
      label.setAttribute('transform', `translate(${shift}, 0) ${label.getAttribute('transform') || ''}`);
    }
  }

  async function mermaidSvg(job) {
    await library('mermaid.min.js');
    mermaid.initialize(settings(job));
    // Some diagrams fill the width they are given, so it is always the same one, whatever size the last picture had.
    const stage = document.createElement('div');
    stage.style.width = '640px';
    show(stage);
    return (await mermaid.render('diagram-' + job.id, job.source, stage)).svg;
  }

  async function chartSvg(job) {
    await library('chart.js');
    // Larger words mean a chart with fewer of them, not a wider one.
    return vegaLiteSvg(job, Math.max(200, Math.floor(job.width / job.zoom)));
  }

  async function draw(job) {
    if (job.live) {
      while (window.innerWidth < 100 || window.innerHeight < 100) await new Promise((next) => setTimeout(next, 10));
      Object.assign(job, { width: window.innerWidth - 32, zoom: 1, minZoom: 0 });
    }
    // Words are measured while drawing, so the typeface has to be here first. Without it the phone's own is used.
    await document.fonts.load('14px Orbit').catch(() => {});
    const text = await (job.chart ? chartSvg(job) : mermaidSvg(job));
    // Parsed into a document that runs and loads nothing, checked, and only then shown.
    const svg = new DOMParser().parseFromString(text, 'text/html').querySelector('svg');
    check(svg);
    const box = (svg.getAttribute('viewBox') || '').trim().split(/[\s,]+/).map(Number);
    if (box.length !== 4 || !box.every(Number.isFinite) || box[2] <= 0 || box[3] <= 0) throw new Error('size');
    let zoom = Math.min(job.zoom, job.maxSide / box[2], job.maxSide / box[3], Math.sqrt(job.maxArea / (box[2] * box[3])));
    if (zoom < job.minZoom) throw new Error('size');
    // On screen it starts as large as fits, and the reader zooms from there.
    if (job.live) zoom = Math.min((window.innerWidth - 32) / box[2], (window.innerHeight - 32) / box[3], 3);
    const width = Math.ceil(box[2] * zoom);
    const height = Math.ceil(box[3] * zoom);
    svg.style.maxWidth = 'none';
    svg.setAttribute('width', width);
    svg.setAttribute('height', height);
    svg.style.width = width + 'px';
    svg.style.height = height + 'px';
    if (job.live) {
      document.documentElement.style.overflow = document.body.style.overflow = 'auto';
      Object.assign(document.body.style, { display: 'grid', placeItems: 'center', minHeight: window.innerHeight + 'px' });
    }
    show(document.adoptNode(svg));
    if (svg.getAttribute('aria-roledescription') === 'stateDiagram') centreLabels(svg, zoom);
    return { width, height };
  }

  window.addEventListener('message', (first) => {
    const port = first.ports[0];
    port.onmessage = async (message) => {
      const job = JSON.parse(message.data);
      let answer = { id: job.id, ok: false };
      if (job.fits) {
        // The app has made the page as large as the picture. Say so once the page knows.
        while (window.innerWidth < job.fits.width || window.innerHeight < job.fits.height) await new Promise((next) => setTimeout(next, 10));
        port.postMessage(JSON.stringify({ id: job.id, ok: true, ...job.fits }));
        return;
      }
      try {
        answer = { id: job.id, ok: true, ...(await draw(job)) };
      } catch (_) {
        show();
      }
      port.postMessage(JSON.stringify(answer));
    };
  }, { once: true });
})();
