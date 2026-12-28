// Only the offline drawing and document pages need these methods on Android 8's WebView.
// Keep the native methods where available. A page can load both drawing libraries.
if (typeof globalThis === 'undefined') Object.defineProperty(window, 'globalThis', { value: window });
if (!window.queueMicrotask) window.queueMicrotask = (action) => { Promise.resolve().then(action); };
if (!Object.fromEntries) Object.defineProperty(Object, 'fromEntries', {
  value(entries) {
    const result = {};
    for (const [key, value] of entries) {
      Object.defineProperty(result, key, { value, writable: true, configurable: true, enumerable: true });
    }
    return result;
  }
});

// The bundled parsers use global expressions. Advance past empty matches without splitting a Unicode pair.
if (!String.prototype.matchAll) Object.defineProperty(String.prototype, 'matchAll', {
  *value(pattern) {
    if (!(pattern instanceof RegExp) || !pattern.global) throw new TypeError('Expected a global expression');
    const search = new RegExp(pattern.source, pattern.flags);
    search.lastIndex = pattern.lastIndex;
    const text = String(this);
    let match;
    while ((match = search.exec(text)) !== null) {
      yield match;
      if (!match[0]) search.lastIndex += search.unicode && text.codePointAt(search.lastIndex) > 65535 ? 2 : 1;
    }
  }
});
