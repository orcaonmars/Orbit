// Runs first on a visual's page. The page has an opaque origin and a policy without any address, so this is only how the
// visual talks to Orbit: its height, its first mistake, and a message the person may choose to send.
(() => {
  'use strict';
  const TALLEST = 720, SIZES = 30;
  const above = Number(document.currentScript.dataset.line);
  let port, waiting = [], told = false, sizes = 0;
  const tell = report => { const text = JSON.stringify(report); if (port) port.postMessage(text); else if (waiting.length < 40) waiting.push(text); };
  addEventListener('message', event => {
    if (port || event.data !== 'port' || !event.ports[0]) return;
    port = event.ports[0];
    for (const text of waiting) port.postMessage(text);
    waiting = [];
  });
  const problem = (message, line) => {
    if (told) return;
    told = true;
    tell({ is: 'problem', message: String(message).slice(0, 300), line: line > above ? line - above : 0 });
  };
  addEventListener('error', event => {
    // WebView's note that a size change waits for the next frame. Charts cause it now and then, and nothing is wrong.
    if (!event.error && String(event.message).startsWith('ResizeObserver loop')) return;
    problem(event.message, event.lineno);
  });
  addEventListener('unhandledrejection', event => problem(event.reason && event.reason.message || event.reason));
  document.addEventListener('securitypolicyviolation', event => problem('Blocked: ' + event.blockedURI + ' (' + event.effectiveDirective + ')', event.lineNumber));
  const height = () => {
    const root = document.documentElement, high = Math.ceil(root.getBoundingClientRect().height);
    // A scrollbar that shows only until the view has grown would make the page narrower, and so stay.
    root.style.overflowY = high > TALLEST || ++sizes >= SIZES ? 'auto' : 'hidden';
    tell({ is: 'height', height: high });
  };
  addEventListener('DOMContentLoaded', () => new ResizeObserver(height).observe(document.documentElement));
  addEventListener('load', () => { tell({ is: 'ready' }); height(); });
  Object.defineProperty(window, 'orbit', { value: Object.freeze({ ask: text => tell({ is: 'ask', text: String(text).slice(0, 2000) }) }) });
})();
