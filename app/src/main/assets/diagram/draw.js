// Draws one Mermaid diagram at a time and reports only whether it worked and how large it is.
// The app sends each diagram as JSON data through a message port. Nothing here builds script or HTML from it.
(() => {
  'use strict';

  // The page has no use for these, and they are ways out that a content policy doesn't cover everywhere.
  for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport', 'open']) {
    try { delete window[name]; window[name] = undefined; } catch (_) { /* already gone */ }
  }

  // Elements that load something. A content policy doesn't stop every one of them: a "preconnect" link opens a
  // connection anyway. So the page can't make them at all, neither by name nor from text.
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
      }
    });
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

  /** Pie colours that the text can be read on. */
  function slices(dark) {
    const colors = dark ? ['#2f4c66', '#6b4a30', '#35573a', '#553f66', '#62592b', '#2c5856', '#67404c', '#4a4c54']
      : ['#cfe3f5', '#f5dcc8', '#d5ebd3', '#e8d9f0', '#f5efc4', '#cde9e7', '#f3d3dc', '#dcdce0'];
    return Object.fromEntries(Array.from({ length: 12 }, (_, i) => ['pie' + (i + 1), colors[i % colors.length]]));
  }

  function settings(job) {
    const c = job.colors;
    const config = {
      startOnLoad: false,
      securityLevel: 'strict',
      suppressErrorRendering: true,
      maxTextSize: job.maxChars,
      maxEdges: job.maxEdges,
      htmlLabels: false,
      flowchart: { htmlLabels: false, useMaxWidth: false },
      class: { htmlLabels: false, useMaxWidth: false },
      fontFamily: 'sans-serif',
      theme: 'base',
      themeCSS: '',
      themeVariables: {
        darkMode: job.dark, background: c.background, fontFamily: 'sans-serif', fontSize: '16px',
        primaryColor: c.fill, primaryTextColor: c.text, primaryBorderColor: c.border,
        secondaryColor: c.second, secondaryTextColor: c.text, secondaryBorderColor: c.border,
        tertiaryColor: c.background, tertiaryTextColor: c.text, tertiaryBorderColor: c.border,
        dropShadow: 'none', ...slices(job.dark), pieStrokeColor: c.border, pieOuterStrokeColor: c.border,
        pieTitleTextColor: c.text, pieSectionTextColor: c.text, pieLegendTextColor: c.text,
        lineColor: c.line, textColor: c.text, titleColor: c.text, mainBkg: c.fill, nodeBorder: c.border,
        clusterBkg: c.background, clusterBorder: c.border, edgeLabelBackground: c.background, labelBackgroundColor: c.background,
        noteBkgColor: c.second, noteTextColor: c.text, noteBorderColor: c.border,
        actorLineColor: c.border, signalColor: c.line, signalTextColor: c.text, errorBkgColor: c.second, errorTextColor: c.text
      }
    };
    // A diagram may not change any setting from its own text.
    config.secure = [...new Set([...Object.keys(mermaid.mermaidAPI.defaultConfig), ...Object.keys(config), 'secure'])];
    return config;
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

  async function draw(job) {
    mermaid.initialize(settings(job));
    // Some diagrams fill the width they are given, so it is always the same one, whatever size the last picture had.
    const stage = document.createElement('div');
    stage.style.width = '640px';
    document.body.replaceChildren(stage);
    const { svg: text } = await mermaid.render('diagram-' + job.id, job.source, stage);
    // Parsed into a document that runs and loads nothing, checked, and only then shown.
    const svg = new DOMParser().parseFromString(text, 'text/html').querySelector('svg');
    check(svg);
    const box = (svg.getAttribute('viewBox') || '').trim().split(/[\s,]+/).map(Number);
    if (box.length !== 4 || !box.every(Number.isFinite) || box[2] <= 0 || box[3] <= 0) throw new Error('size');
    const zoom = Math.min(job.zoom, job.maxSide / box[2], job.maxSide / box[3], Math.sqrt(job.maxArea / (box[2] * box[3])));
    if (zoom < job.minZoom) throw new Error('size');
    const width = Math.ceil(box[2] * zoom);
    const height = Math.ceil(box[3] * zoom);
    svg.style.maxWidth = 'none';
    svg.setAttribute('width', width);
    svg.setAttribute('height', height);
    svg.style.width = width + 'px';
    svg.style.height = height + 'px';
    document.body.replaceChildren(document.adoptNode(svg));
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
        document.body.replaceChildren();
      }
      port.postMessage(JSON.stringify(answer));
    };
  }, { once: true });
})();
