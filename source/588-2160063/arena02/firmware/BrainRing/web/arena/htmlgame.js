// Games made by an AI assistant: one ZIP with game.json ("brainring.html")
// and an ordinary web page. The page is untrusted. It runs in a sandboxed
// frame without network or access to the pult, and talks through a
// short list of checked messages. Buttons and scores stay with the driver:
// the lamp (aigame.js) or the simulator inside the AI kit (proba.html).
'use strict';
const HtmlGame = (() => {
  const FORMAT = 'brainring.html', EVENTS = ['press', 'falseStart', 'closed', 'time', 'action', 'pause', 'resume', 'score', 'key', 'tap', 'season'];
  const LIMIT = { files: 5000, bytes: 512 * 1048576, save: 1048576, teams: 32, actions: 200, fields: 100, seconds: 86400 };
  const TYPES = { html: 'text/html', js: 'text/javascript', mjs: 'text/javascript', wasm: 'application/wasm', txt: 'text/plain', css: 'text/css', json: 'application/json', svg: 'image/svg+xml', png: 'image/png', jpg: 'image/jpeg',
    jpeg: 'image/jpeg', webp: 'image/webp', gif: 'image/gif', mp3: 'audio/mpeg', wav: 'audio/wav', ogg: 'audio/ogg', m4a: 'audio/mp4', mp4: 'video/mp4',
    webm: 'video/webm', woff2: 'font/woff2', woff: 'font/woff', ttf: 'font/ttf' };
  const COLORS = ['#ffcf3f', '#4fc3f7', '#ff6b6b', '#ff9f43', '#7ed957', '#c08bff', '#ff8ad1', '#9aa7ff'];

  // Serialized into the frame with toString(): must not use outer names.
  function sdk(EVENTS) {
    const handlers = {}, files = new Map();
    let teams = [], state = null, look = {}, started = false, ready = null, begun = false, key = '';
    const plain = v => JSON.parse(JSON.stringify(v === undefined ? null : v));
    const send = (op, data) => parent.postMessage({ br: key, op, data: plain(data) }, '*');
    const problem = (message, where) => send('error', { message: String(message).slice(0, 1500), where: String(where || '').slice(0, 600) });
    const crash = e => problem(e && e.message || e, e && e.stack);
    // A handler that returns false asks the base to stay silent about this event.
    const emit = (name, data) => { let loud = true; for (const fn of handlers[name] || []) try { if (fn(data) === false) loud = false; } catch (e) { crash(e); } return loud; };
    // What every game shows even when its author forgot: open buttons, false start, who
    // answers, right or wrong with the points, the last seconds, time is up, pause.
    let plaque = null, gone = 0, count = 0, left = 0, halted = false;
    const show = (title, team, ms, color, more) => {
      if (!plaque || !plaque.isConnected) {
        plaque = document.createElement('div'); plaque.id = 'br-base'; plaque.setAttribute('role', 'status');
        plaque.style.cssText = 'all:initial;position:fixed;z-index:2147483647;left:0;right:0;top:4vh;display:flex;justify-content:center;pointer-events:none';
        attach.call(plaque, { mode: 'open' }).innerHTML = '<style>div{display:grid;gap:.15em;justify-items:center;max-width:80vw;padding:.55em 1.3em;border-radius:.6em;background:#14060af2;border:.12em solid var(--c);box-shadow:0 0 1.4em var(--c);color:#fff;font:800 clamp(20px,4.6vmin,64px)/1.15 system-ui,sans-serif;text-align:center;overflow-wrap:anywhere;animation:a .28s ease-out}span{font-size:.72em;font-weight:600}span:empty{display:none}@keyframes a{from{opacity:0;transform:translateY(-40%)}}@media(prefers-reduced-motion:reduce){div{animation:none}}</style><div><b></b><span></span></div>';
        document.documentElement.append(plaque);
      }
      const box = plaque.shadowRoot.querySelector('div'), next = box.cloneNode(true); box.replaceWith(next); // the animation starts again
      next.style.setProperty('--c', color || (team ? team.color : '#ffd23f'));
      next.querySelector('b').textContent = title; next.querySelector('span').textContent = [team && team.name, more].filter(Boolean).join(' · ');
      clearTimeout(gone); if (ms) gone = setTimeout(() => plaque.remove(), ms);
    };
    // The ready show has its own press, clock and verdict.
    const bare = () => !window.Scena, points = n => (n > 0 ? '+' : '−') + Math.abs(n);
    const clock = seconds => {
      clearInterval(count); left = Number(seconds) || 0;
      if (left && bare()) count = setInterval(() => { if (halted) return; if (--left < 1) clearInterval(count); else if (left < 6) show(String(left), null, 1100); }, 1000);
    };
    const tell = (op, o) => { send(op, o); said(op, o); }, said = (op, o) => {
      if (!bare()) return;
      const team = teams.find(t => t.id === o.team);
      if (op === 'open') { clock(o.seconds); show('Тисніть!', null, 1500, '#5be08a'); }
      else if (op === 'verdict' && team) { clock(0); show(o.ok ? 'Правильно!' : 'Неправильно', team, 2600, o.ok ? '#5be08a' : '#ff3b4e', o.delta ? points(o.delta) : ''); }
      else if (op === 'score' && team && o.delta) show(points(o.delta), team, 2200);
      else if (op === 'active' && team && !o.on) show('Вибуває', team, 2600, '#ff3b4e');
    };
    const base = (op, data) => {
      const loud = emit(op, data), team = data && teams.find(t => t.id === data.team);
      if (op === 'falseStart' && loud) { show('Фальстарт!', team, 2600, '#ff3b4e'); send('early', { team: data.team, handled: !!(handlers.falseStart || []).length }); }
      else if (op === 'pause') { halted = true; show('Пауза', null, 0); }
      else if (op === 'resume') { halted = false; if (plaque) plaque.remove(); }
      else if (op === 'press') { clock(0); if (loud && bare()) show(data.place > 1 ? data.place + '-ті натиснули' : 'Відповідають', team, 2600); }
      else if (op === 'closed' || op === 'time') { clock(0); if (loud && bare() && data.reason !== 'all') show('Час вийшов', null, 2000); }
    };
    // One name for every way to write an address: ./a, /a, x/../a, a?v=2, a full
    // address of this page, %20, another letter case or another Unicode form.
    const BASE = new URL('.', document.baseURI).href, names = new Map();
    const clean = p => {
      p = String(p).trim().replace(/\\/g, '/'); if (p.startsWith(BASE)) p = p.slice(BASE.length);
      p = p.split(/[?#]/)[0]; try { p = decodeURIComponent(p); } catch (e) { /* a plain % in the name */ }
      const out = []; for (const x of p.split('/')) if (x === '..') out.pop(); else if (x && x !== '.') out.push(x);
      p = out.join('/').normalize('NFC'); return files.has(p) ? p : names.get(p.toLowerCase()) || p;
    };
    const find = p => files.get(clean(p));
    const absent = (p, where) => problem('Немає файлу «' + p + '» в архіві гри', where);
    const file = p => { const f = find(p); if (!f) absent(p, 'BR.file'); return f ? f.url : ''; };
    const local = v => { v = String(v === undefined || v === null ? '' : v).trim(); return !!v && (v.startsWith(BASE) || !/^([a-z][a-z0-9+.-]*:|#|\/\/)/i.test(v)); };
    const near = (p, base) => local(p) && (find(p.startsWith('/') || p.startsWith(BASE) ? p : (base || '').replace(/[^/]*$/, '') + p) || find(p));
    const css = (text, base) => String(text).replace(/@import\s+(["'])([^"']+)\1/g, '@import url("$2")').replace(/url\(\s*("|'|&quot;|&#39;|&#34;|)(.*?)\1\s*\)/g, (all, q, p) => {
      if (!local(p)) return all;
      const f = near(p, base); if (!f) absent(p, base || 'CSS');
      return f ? 'url(' + f.url + ')' : all;
    });
    // What an attribute must hold so that the browser takes the archive's file.
    const LINKS = ['src', 'srcset', 'poster', 'href', 'xlink:href', 'style', 'data'];
    const swap = (tag, a, v, base) => {
      a = a.toLowerCase(); if (a === 'style') return css(v, base);
      if (a === 'srcset') return v.split(/,\s+|,(?=[^,]*\s)/).map(x => { const [p, ...size] = x.trim().split(/\s+/), f = near(p, base); return [f ? f.url : p, ...size].join(' '); }).join(', ');
      if (!LINKS.includes(a) || a === 'href' && /^a$/i.test(tag) || a === 'data' && !/^object$/i.test(tag)) return v;
      const f = near(v, base); return f ? f.url : v;
    };
    const markup = (text, base) => typeof text !== 'string' ? text : text.replace(/(<style\b[^>]*>)([\s\S]*?)(<\/style)/gi, (all, a, t, b) => a + css(t, base) + b)
      .replace(/<([a-z][\w:-]*)(\s(?:"[^"]*"|'[^']*'|[^'">])*)>/gi, (all, tag, list) => '<' + tag + list.replace(/(\s)([a-z:]+)(\s*=\s*)("[^"]*"|'[^']*'|[^\s"'>]+)/gi, (one, gap, a, eq, v) => {
        if (!LINKS.includes(a.toLowerCase())) return one;
        const q = /^["']/.test(v) ? v[0] : '', raw = q ? v.slice(1, -1) : v, next = swap(tag, a, raw.replace(/&amp;/g, '&'), base);
        return next === raw.replace(/&amp;/g, '&') ? one : gap + a + eq + (q || '"') + next + (q || '"');
      }) + '>');
    const BR = {
      get teams() { return plain(teams); },
      get season() { return look.season || ''; }, get newYear() { return !!look.newYear; }, get still() { return !!look.still; },
      team: id => plain(teams.find(t => t.id === id)),
      ready(fn) { ready = fn; if (started) begin(); },
      on(name, fn) { if (name === 'key' || name === 'tap') send('listen'); if (!EVENTS.includes(name)) problem('Невідома подія «' + name + '». Є: ' + EVENTS.join(', '), 'BR.on'); (handlers[name] = handlers[name] || []).push(fn); },
      buttons: { open: o => { send('open', o || {}); said('open', o || {}); }, close: () => { clock(0); send('close'); } },
      timer: { start: seconds => { send('timer', { seconds }); clock(seconds); }, stop: () => { send('timer', { seconds: 0 }); clock(0); }, add: seconds => { send('more', { seconds }); if (left > 0) left += Number(seconds) || 0; } },
      right: (team, points, reason) => tell('verdict', { team, delta: points || 0, reason, ok: true }),
      wrong: (team, points, reason) => tell('verdict', { team, delta: -(points || 0), reason, ok: false }),
      score: (team, delta, reason) => tell('score', { team, delta, reason }),
      active: (team, on) => tell('active', { team, on: !!on }),
      host: panel => send('host', panel), keys: list => send('keys', list || []), save: data => send('save', data), finish: () => send('finish'), file
    };
    window.BR = new Proxy(BR, { get(t, k) {
      if (typeof k === 'string' && !(k in t)) problem('У BR немає «' + k + '». Дивись LAMPA.md', Error().stack);
      return t[k];
    } });
    function begin() { if (begun || !ready) return; begun = true; try { ready(plain(state)); } catch (e) { crash(e); } }
    // Relative paths work in the page, and in markup the game creates later.
    function patch(n) {
      if (n.nodeType !== 1 || n.tagName === 'SCRIPT') return;
      if (n.tagName === 'STYLE') { const next = css(n.textContent); if (next !== n.textContent) n.textContent = next; }
      for (const a of LINKS) {
        const v = n.getAttribute(a); if (!v) continue;
        const next = swap(n.tagName, a, v); if (next !== v) nativeSet.call(n, a, next);
        else if (a !== 'style' && a !== 'srcset' && local(v) && !(a === 'href' && n.tagName === 'A') && !(a === 'data' && n.tagName !== 'OBJECT')) { n.removeAttribute(a); absent(v, '<' + n.tagName.toLowerCase() + '>'); }
      }
      if (n.shadowRoot) watch(n.shadowRoot);
    }
    const watched = new WeakSet();
    const watch = root => { if (watched.has(root)) return; watched.add(root); root.querySelectorAll('*').forEach(patch);
      new MutationObserver(changes => { for (const c of changes) if (c.type === 'attributes' || c.target.tagName === 'STYLE') patch(c.target); else c.addedNodes.forEach(n => { patch(n); if (n.querySelectorAll) n.querySelectorAll('*').forEach(patch); }); })
        .observe(root, { subtree: true, childList: true, attributes: true, attributeFilter: LINKS }); };
    // Works like the browser's own storage and is saved together with the game.
    const storage = initial => {
      const m = new Map(Object.entries(initial || {})), changed = () => { if (initial) send('storage', Object.fromEntries(m)); };
      const api = { getItem: k => m.has(String(k)) ? m.get(String(k)) : null, setItem(k, v) { m.set(String(k), String(v)); changed(); },
        removeItem(k) { m.delete(String(k)); changed(); }, clear() { m.clear(); changed(); }, key: i => [...m.keys()][i] ?? null };
      return new Proxy(api, { get: (t, k) => k === 'length' ? m.size : k in t ? t[k] : m.get(k), set(t, k, v) { t.setItem(k, v); return true; },
        deleteProperty(t, k) { t.removeItem(k); return true; }, has: (t, k) => m.has(k) || k in t, ownKeys: () => [...m.keys()],
        getOwnPropertyDescriptor: (t, k) => m.has(k) ? { value: m.get(k), enumerable: true, configurable: true, writable: true } : undefined });
    };
    const NativeWorker = window.Worker;
    window.Worker = function (src, o) { return new NativeWorker(local(src) ? file(src) : src, o); };
    const NativeAudio = window.Audio;
    window.Audio = function (src) { return src === undefined ? new NativeAudio() : new NativeAudio(local(src) ? file(src) : src); };
    window.Audio.prototype = NativeAudio.prototype;
    const nativeFetch = window.fetch;
    window.fetch = async (p, o) => {
      p = p && p.url || p; let f = local(p) ? find(p) : [...files.values()].find(x => x.link === String(p));
      if (!f && !local(p)) return nativeFetch(p, o);
      if (!f) { absent(p, 'fetch'); throw Error('Немає файлу ' + p); }
      return new Response(new Blob([f.data], { type: f.type }), { headers: { 'Content-Type': f.type } });
    };
    const xhrOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (method, p, ...more) { const f = local(p) && find(p); if (local(p) && !f) absent(p, 'XMLHttpRequest'); return xhrOpen.call(this, 'GET', f ? URL.createObjectURL(new Blob([f.data], { type: f.type })) : p, ...more); };
    // The page itself is about:srcdoc: relative addresses count from the archive.
    window.URL = class extends URL { constructor(p, base) { super(p, base !== undefined && /^(about|blob):/.test(base) ? BASE : base); } };
    const wrap = (proto, name, fn) => { const own = proto && proto[name]; if (own) proto[name] = function (...a) { return own.apply(this, fn.call(this, a)); }; };
    // The browser asks for a file as soon as it meets the address, before the
    // observer runs, so every door puts the archive's file in by itself.
    const door = (proto, name, change) => { const d = proto && Object.getOwnPropertyDescriptor(proto, name); if (d && d.set) Object.defineProperty(proto, name, { ...d, set(v) { d.set.call(this, change(v, this)); } }); };
    for (const C of [Element, window.ShadowRoot]) for (const k of ['innerHTML', 'outerHTML']) door(C && C.prototype, k, v => markup(v));
    for (const [C, k] of [[HTMLImageElement, 'src'], [HTMLImageElement, 'srcset'], [HTMLMediaElement, 'src'], [HTMLSourceElement, 'src'], [HTMLSourceElement, 'srcset'], [HTMLVideoElement, 'poster'], [HTMLScriptElement, 'src'],
      [HTMLLinkElement, 'href'], [HTMLIFrameElement, 'src'], [HTMLTrackElement, 'src'], [HTMLObjectElement, 'data']]) door(C.prototype, k, (v, e) => {
      const next = swap(e.tagName, k, String(v)); if (next === String(v) && k !== 'srcset' && local(v)) absent(v, '<' + e.tagName.toLowerCase() + '>'); return next;
    });
    const nativeSet = Element.prototype.setAttribute, attach = Element.prototype.attachShadow;
    wrap(Element.prototype, 'setAttribute', function ([a, v]) { return [a, LINKS.includes(String(a).toLowerCase()) ? swap(this.tagName, String(a), String(v)) : v]; });
    wrap(Element.prototype, 'insertAdjacentHTML', ([where, v]) => [where, markup(v)]);
    wrap(Range.prototype, 'createContextualFragment', ([v]) => [markup(v)]);
    wrap(DOMParser.prototype, 'parseFromString', ([v, type]) => [started && type === 'text/html' ? markup(v) : v, type]);
    wrap(Document.prototype, 'write', a => started ? a.map(v => markup(String(v))) : a);
    wrap(CSSStyleSheet.prototype, 'insertRule', ([v, i]) => [css(v), i]);
    wrap(CSSStyleSheet.prototype, 'replaceSync', ([v]) => [css(v)]); wrap(CSSStyleSheet.prototype, 'replace', ([v]) => [css(v)]);
    wrap(CSSStyleDeclaration.prototype, 'setProperty', ([k, v, i]) => [k, typeof v === 'string' ? css(v) : v, i || '']);
    const frames = v => typeof v === 'string' ? css(v) : Array.isArray(v) ? v.map(frames) : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, frames(x)])) : v;
    wrap(Element.prototype, 'animate', ([list, o]) => [frames(list), o]);
    Element.prototype.attachShadow = function (o) { const root = attach.call(this, o); watch(root); return root; };
    window.FontFace = class extends FontFace { constructor(name, src, o) { super(name, typeof src === 'string' ? css(src) : src, o); } };
    // A sandboxed page has no cookies and may not even look: keep them in memory.
    // indexedDB throws there: without it, libraries fall back to localStorage.
    Object.defineProperty(window, 'indexedDB', { configurable: true, value: undefined });
    const jar = new Map(); Object.defineProperty(document, 'cookie', { configurable: true, get: () => [...jar].map(x => x.join('=')).join('; '), set(v) { const [k, ...x] = String(v).split(';')[0].split('='); jar.set(k.trim(), x.join('=')); } });
    // Whatever still asked too early is not an error of the game when its
    // archive has that file: the observer replaces the address right after.
    const early = uri => local(uri) && !!find(uri);
    // innerHTML followed by play(): the observer has not replaced the path yet.
    const play = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () { patch(this); [...this.children].forEach(patch); return play.call(this); };
    function build(list, entry) {
      // ES modules: relative imports become names in one import map, so
      // modules may import each other in any order.
      const map = { imports: {} }, js = /\.m?js$/i, decode = d => new TextDecoder().decode(d);
      // An ordinary script may still say import('./x.js') or importScripts('x.js').
      const classic = (code, base) => code.replace(/(\bimport\s*\(\s*)(["'])(\.{0,2}\/[^"']+)\2/g, (all, lead, q, p) => { const f = near(p, base); return f ? lead + q + 'br-game/' + clean(p.startsWith('/') ? p : base.replace(/[^/]*$/, '') + p) + q : all; })
        .replace(/\bimportScripts\(([^)]*)\)/g, (all, args) => 'importScripts(' + args.replace(/(["'])([^"']+)\1/g, (one, q, p) => { const f = near(p, base); return f ? q + f.url + q : one; }) + ')');
      const modules = (code, base) => code.replace(/\bimport\.meta\.url\b/g, JSON.stringify(BASE + base)).replace(/(\bfrom\s*|\bimport\s*\(?\s*)(["'])(\.{0,2}\/[^"']+)\2/g, (all, lead, q, p) => {
        const n = clean(p.startsWith('/') ? p : base.replace(/[^/]*$/, '') + p); if (!files.has(n)) { absent(p, base); return all; }
        return lead + q + 'br-game/' + n + q;
      });
      // Styles and inner pages point at other files, so theirs are rewritten on first use.
      for (const f of list) {
        const name = f.name.normalize('NFC'), way = { 'text/css': css, 'text/html': markup, 'text/javascript': classic }[f.type];
        files.set(name, { data: f.data, type: f.type, get url() { if (this.link === undefined) { this.link = ''; this.link = URL.createObjectURL(new Blob([way ? way(decode(f.data), name) : f.data], { type: f.type })); } return this.link; } });
        names.set(name.toLowerCase(), name);
      }
      for (const f of list) if (js.test(f.name) && (f.name = f.name.normalize('NFC'))) {
        const code = decode(f.data); if (!/\b(import|export)\b/.test(code)) { map.imports['br-game/' + f.name] = files.get(f.name).url; continue; }
        map.imports['br-game/' + f.name] = URL.createObjectURL(new Blob([modules(code, f.name) + '\n//# sourceURL=' + f.name], { type: 'text/javascript' }));
      }
      const text = n => decode(files.get(n).data);
      const doc = new DOMParser().parseFromString(text(entry), 'text/html');
      for (const l of [...doc.querySelectorAll('link[rel~=stylesheet][href]')]) {
        const n = clean(l.getAttribute('href')), s = doc.createElement('style');
        if (files.has(n)) { s.textContent = css(text(n), n); if (l.media) s.media = l.media; l.replaceWith(s); } else { l.remove(); absent(n, entry); }
      }
      for (const s of doc.querySelectorAll('style')) s.textContent = css(s.textContent);
      for (const s of [...doc.querySelectorAll('script[type=importmap]')]) {
        const own = JSON.parse(s.textContent).imports || {}; s.remove();
        for (const k in own) {
          const n = clean(own[k]) + (k.endsWith('/') && clean(own[k]) ? '/' : ''); if (!local(own[k])) continue;
          if (k.endsWith('/')) { for (const f of files.keys()) if (f.startsWith(n) && js.test(f)) map.imports[k + f.slice(n.length)] = map.imports['br-game/' + f]; }
          else if (files.has(n)) map.imports[k] = map.imports['br-game/' + n]; else absent(own[k], 'importmap');
        }
      }
      let module = false;
      for (const s of doc.querySelectorAll('script[type=module]')) {
        module = true; const src = s.getAttribute('src');
        if (src) { s.removeAttribute('src'); if (files.has(clean(src))) s.textContent = 'import "br-game/' + clean(src) + '";'; else absent(src, entry); }
        else s.textContent = modules(s.textContent, entry);
      }
      if (module || Object.keys(map.imports).length) { const s = doc.createElement('script'); s.type = 'importmap'; s.textContent = JSON.stringify(map); doc.head.prepend(s); }
      for (const s of [...doc.querySelectorAll('script[src]')]) {
        const n = clean(s.getAttribute('src')), late = s.hasAttribute('defer') || s.hasAttribute('async');
        for (const a of ['src', 'defer', 'async']) s.removeAttribute(a);
        if (!files.has(n)) { s.remove(); absent(n, entry); continue; }
        s.textContent = classic(text(n), n).replace(/<\/script/gi, '<\\/script').replace(/<!--/g, '<\\!--') + '\n//# sourceURL=' + n;
        if (late) doc.body.append(s);
      }
      doc.querySelectorAll('*').forEach(patch);
      document.open(); listen(); // open() drops every listener of the old document
      document.write('<!doctype html>' + doc.documentElement.outerHTML); document.close();
      watch(document);
      started = true; begin();
      setTimeout(() => { if (!ready) problem('Гра не викликала BR.ready(...)', entry); }, 3000);
    }
    function message(e) {
      if (!e.data || !e.data.op) return;
      const op = e.data.op, data = e.data.data;
      if (op === 'boot' && !key) {
        // The key, not e.source, proves the sender: in the hall window the pult is not the parent.
        key = e.data.br; teams = data.teams; state = data.state; look = data.look || {};
        for (const [name, value] of [['localStorage', storage(data.storage || {})], ['sessionStorage', storage()]]) Object.defineProperty(window, name, { configurable: true, value });
        try { build(data.files, data.entry); } catch (x) { crash(x); }
      } else if (key && e.data.br === key) {
        if (op === 'season') {
          look = data;
          // A page with season scenes but no handler of its own still follows the pult.
          const root = document.documentElement; root.toggleAttribute('data-still', !!look.still);
          if (!handlers.season && 'season' in root.dataset && look.season) root.dataset.season = look.season;
        }
        if (op === 'teams') teams = data; else if (op === 'ping') send('pong'); else if (EVENTS.includes(op)) base(op, data);
      }
    }
    function listen() {
      // The page has the focus after a click on it: its keys count like the pult's own.
      addEventListener('keydown', e => { if (handlers.key && !e.repeat && !e.ctrlKey && !e.metaKey && !e.altKey && !(e.target.closest && e.target.closest('input,textarea,select'))) send('key', { key: e.key === ' ' ? 'Space' : e.key, code: e.code }); });
      addEventListener('message', message);
      addEventListener('error', e => { if (e.message) problem(e.message, (e.filename || '') + ':' + e.lineno + ' ' + (e.error && e.error.stack || '')); });
      addEventListener('unhandledrejection', e => crash(e.reason));
      addEventListener('securitypolicyviolation', e => /^(img|media|font)-src/.test(e.violatedDirective) && early(e.blockedURI) || problem('Заблоковано звернення поза архів: ' + e.blockedURI, e.violatedDirective));
    }
    const log = console.error; console.error = function (...a) { problem(a.map(x => x && x.message || String(x)).join(' '), 'console.error'); log.apply(console, a); };
    listen(); parent.postMessage({ op: 'hello' }, '*');
  }
  const PAGE = '<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src \'none\'; script-src \'unsafe-inline\' \'unsafe-eval\' blob:; worker-src blob:; style-src \'unsafe-inline\' blob:; frame-src blob:; object-src blob:; connect-src blob: data:; img-src blob: data:; media-src blob: data:; font-src blob: data:"><script>(' +
    String(sdk).replace(/<\/script/gi, '<\\/script').replace(/<!--/g, '<\\!--') + ')(' + JSON.stringify(EVENTS) + ')<\/script>';

  const isGame = meta => !!meta && typeof meta === 'object' && meta.format === FORMAT;
  const text = (v, n) => String(v === undefined || v === null ? '' : v).slice(0, n);
  async function read(blob) {
    const all = (await BRZip.read(blob)).filter(e => !e.dir && !/(^|\/)\./.test(e.name));
    // A chat may return the whole kit with its game inside: only the game is
    // taken, the instructions and the examples are left out.
    const kit = all.find(e => /(^|\/)LAMPA\.md$/.test(e.name)), root = kit && kit.name.slice(0, -8);
    const depth = e => e.name.split('/').length;
    let metas = all.filter(e => /(^|\/)game\.json$/.test(e.name) && !(kit && e.name.startsWith(root + 'pryklady/'))).sort((a, b) => depth(a) - depth(b));
    const sample = async e => { const t = await (await e.blob()).text(); return t.includes('"gra-osnova"') && t.includes('"Поле запитань"'); };
    if (kit) {
      const made = []; for (const e of metas) if (!await sample(e)) made.push(e);
      if (!made.length) throw Error('Це набір для ШІ, а не гра. Дайте його чату, а сюди відкрийте файл, який він поверне.');
      metas = made;
    }
    if (!metas.length) throw Error('В архіві немає game.json. Попросіть ШІ зібрати гру ще раз.');
    if (metas[1] && depth(metas[0]) === depth(metas[1])) throw Error('В архіві кілька ігор. Попросіть ШІ зібрати одну.');
    const base = metas[0].name.slice(0, -9), list = all.filter(e => e.name.startsWith(base));
    if (list.length > LIMIT.files) throw Error('У грі понад ' + LIMIT.files + ' файлів.');
    if (list.reduce((n, e) => n + e.size, 0) > LIMIT.bytes) throw Error('Гра більша за 512 МБ.');
    let meta;
    try { meta = JSON.parse((await (await metas[0].blob()).text()).replace(/^\ufeff/, '')); } catch (e) { throw Error('game.json пошкоджений. Попросіть ШІ виправити його.'); }
    if (!isGame(meta) || meta.version !== 1) throw Error('Це не гра від ШІ: у game.json потрібні format «brainring.html» і version 1.');
    const files = [];
    for (const e of list) files.push({ name: e.name.slice(base.length), data: await (await e.blob()).arrayBuffer(), type: TYPES[e.name.split('.').pop().toLowerCase()] || 'application/octet-stream' });
    const entry = text(meta.entry || 'index.html', 200);
    if (!files.some(f => f.name === entry)) throw Error('В архіві немає сторінки «' + entry + '».');
    const teams = Array.isArray(meta.teams) && meta.teams.length ? meta.teams : [1, 2, 3, 4].map(n => ({ name: 'Команда ' + n }));
    if (teams.length > LIMIT.teams) throw Error('У грі понад ' + LIMIT.teams + ' команди.');
    return { id: text(meta.id, 40) || 'gra', title: text(meta.title, 60).trim() || 'Гра від ШІ', entry, files,
      teams: teams.map((t, i) => ({ id: i + 1, name: text(t && t.name, 40).replace(/[\u0000-\u001f\u007f]/g, ' ').trim() || 'Команда ' + (i + 1),
        color: /^#[0-9a-f]{6}$/i.test(t && t.color) ? t.color : COLORS[i % COLORS.length], score: Number.isInteger(t && t.score) && Math.abs(t.score) <= 1e6 ? t.score : 0, active: true })) };
  }
  // Same calendar as the pult's «Авто · за сезоном» (theme.js).
  function season(date = new Date()) {
    const m = date.getMonth(), d = date.getDate(), name = ['snow', 'spring', 'summer', 'autumn'][Math.floor(((m + 1) % 12) / 3)];
    return { season: name, newYear: m === 11 && d >= 15 || m === 0 && d <= 14 };
  }
  function dom(tag, props, ...children) {
    const e = Object.assign(document.createElement(tag), props); e.append(...children.filter(c => c !== null && c !== undefined)); return e;
  }

  // driver: { open(o), close(), score(team, delta, reason), active(team, on) }.
  // It answers with run.input('press' | 'closed' | 'falseStart') and run.teams().
  function start({ def, teams, state, storage, look, driver, save, finished }) {
    let frame = null, host = null, key = '', booted = false, timer = 0, paused = false, pong = 0, win = null, last = performance.now(), dead = false;
    const errors = [], run = { speed: 1, over: false, errors, own: [], listens: false, state: state === undefined ? null : state, storage: storage || {} };
    let list = structuredClone(teams), early = new Set(), answering = 0, again = false;
    const hostTitle = dom('h2'), hostText = dom('p', { className: 'ai-text' }), answer = dom('p', { className: 'ai-answer' }), note = dom('p', { className: 'ai-note', role: 'status', hidden: true });
    const fields = dom('div', { className: 'ai-fields' }), actions = dom('div', { className: 'ai-actions' }), board = dom('div', { className: 'ai-actions ai-board' });
    const panel = dom('div', { className: 'panel ai-host' }, hostTitle, note, hostText, answer, fields, board, actions);
    const errorText = dom('pre'), manual = dom('textarea', { readOnly: true, hidden: true, ariaLabel: 'Звіт для ШІ' }), copied = dom('span', { role: 'status' });
    const errorBox = dom('div', { className: 'panel ai-errors', hidden: true }, dom('h2', {}, 'Помилки гри'), errorText,
      dom('div', { className: 'row' }, dom('button', { className: 'primary', type: 'button', onclick: copy }, 'Скопіювати для ШІ'), copied), manual);
    run.panel = panel; run.errorBox = errorBox;
    const post = (op, data) => { if (frame && booted && frame.contentWindow) frame.contentWindow.postMessage({ br: key, op, data }, '*'); };
    function fail(message, where = '') {
      if (dead) return;
      const same = errors.find(e => e.message === message && e.where.split('\n')[0] === where.split('\n')[0]);
      if (same) same.count++; else if (errors.length < 30) errors.push({ message, where, count: 1 });
      showErrors();
    }
    function showErrors() {
      errorBox.hidden = !errors.length;
      errorText.textContent = errors.map(e => e.message + (e.count > 1 ? ` (${e.count} разів)` : '')).join('\n');
    }
    function copy() {
      const report = `Гра «${def.title}» дала помилки. Виправ їх і поверни новий ZIP. Решту гри не змінюй.\n\n` + errors.map((e, i) => `${i + 1}. ${e.message}\n${e.where}`).join('\n');
      const show = () => { manual.hidden = false; manual.value = report; manual.focus(); manual.select(); copied.textContent = 'Скопіюйте цей текст і вставте в чат.'; };
      if (navigator.clipboard) navigator.clipboard.writeText(report).then(() => { copied.textContent = 'Скопійовано. Вставте в той самий чат.'; }, show); else show();
    }
    const known = (id, op) => { const t = list.find(x => x.id === id); if (!t) fail(`${op}: немає команди ${JSON.stringify(id)}. Є: ${list.map(x => x.id).join(', ')}`); return t; };
    const seconds = (v, op) => { if (typeof v === 'number' && v >= 1 && v <= LIMIT.seconds) return true; fail(`${op}: seconds має бути від 1 до ${LIMIT.seconds}, а не ${JSON.stringify(v)}`); return false; };
    const ops = {
      pong() { pong = performance.now(); },
      error(d) { fail(text(d && d.message, 1500), text(d && d.where, 600)); },
      open(d) {
        d = d || {};
        if (d.seconds !== undefined && d.seconds !== null && !seconds(d.seconds, 'BR.buttons.open')) return;
        if (d.teams !== undefined && d.teams !== null && (!Array.isArray(d.teams) || !d.teams.length || !d.teams.every(t => known(t, 'BR.buttons.open')))) { if (!d.teams.length) fail('BR.buttons.open: порожній список teams'); return; }
        let able = list.filter(t => t.active && (!d.teams || d.teams.includes(t.id)));
        if (!able.length) return fail('BR.buttons.open: усі ці команди вибули');
        // A game without its own rule for a false start: the team misses this question.
        const fair = able.filter(t => !early.has(t.id)); if (fair.length) able = fair;
        if (!again) early = new Set(); again = false; answering = 0; tell();
        driver.open({ seconds: d.seconds || 0, teams: able.map(t => t.id), all: d.all === true });
      },
      close() { driver.close(); },
      timer(d) { if (d && d.seconds === 0) timer = 0; else if (seconds(d && d.seconds, 'BR.timer.start')) timer = d.seconds; },
      more(d) { if (seconds(d && d.seconds, 'BR.timer.add') && timer > 0) timer += d.seconds; },
      // The lamp answers with its own light and sound, then the points change.
      verdict(d) { if (known(d && d.team, d.ok ? 'BR.right' : 'BR.wrong')) { again = d.ok !== true; answering = 0; tell(); driver.verdict(d.team, d.ok === true); ops.score(d); } },
      score(d) {
        const t = known(d && d.team, 'BR.score'); if (!t) return;
        if (!Number.isInteger(d.delta) || Math.abs(d.delta) > 1e6) return fail('BR.score: бали мають бути цілим числом, а не ' + JSON.stringify(d.delta));
        // Points for the team that has just pressed are the verdict, even if the game forgot to say so.
        if (d.delta && answering === t.id) { again = d.delta < 0; answering = 0; tell(); driver.verdict(t.id, d.delta > 0); }
        if (d.delta) driver.score(t.id, d.delta, text(d.reason, 60));
      },
      active(d) { const t = known(d && d.team, 'BR.active'); if (t) { t.active = d.on === true; driver.active(t.id, t.active); post('teams', list); } },
      save(d) { if (JSON.stringify(d).length > LIMIT.save) return fail('BR.save: збереження більше за 1 МБ'); run.state = d; if (save) save(); },
      storage(d) { if (JSON.stringify(d).length > LIMIT.save) return fail('localStorage: понад 1 МБ'); run.storage = d; if (save) save(); },
      listen() { run.listens = true; },
      early(d) { const t = list.find(x => x.id === (d && d.team)); if (!t || tooSoon.includes(t.id)) return; if (d.handled !== true) early.add(t.id); tooSoon.push(t.id); tell(true); },
      // These keys belong to the page. 'host' is the lamp's physical host button.
      keys(d) { run.listens = true; run.own = Array.isArray(d) ? d.slice(0, 100).map(String) : []; },
      key(d) { post('key', { key: text(d && d.key, 40), code: text(d && d.code, 40), hold: false }); },
      host(d) { host = d && typeof d === 'object' ? d : {}; draw(); },
      finish() { if (run.over) return; run.over = true; timer = 0; driver.close(); if (finished) finished(); }
    };
    // The host reads the same on the pult and on the phone.
    let tooSoon = [];
    function tell(keep) {
      if (!keep) tooSoon = [];
      note.textContent = tooSoon.length ? 'Фальстарт: ' + tooSoon.map(id => list.find(t => t.id === id).name).join(', ') : ''; note.hidden = !tooSoon.length;
      if (run.drawn) run.drawn();
    }
    function draw() {
      const d = host || {}, seen = new Set();
      const usable = (x, what) => { if (x && typeof x.id === 'string' && x.id && !seen.has(x.id)) { seen.add(x.id); return true; } fail(`BR.host: ${what} потребує власного текстового id`); return false; };
      hostTitle.textContent = text(d.title, 120) || def.title; hostText.textContent = host ? text(d.text, 2000) : 'Гра завантажується…';
      answer.textContent = d.answer === undefined || d.answer === null || d.answer === '' ? '' : 'Відповідь: ' + text(d.answer, 1000);
      fields.replaceChildren(...(Array.isArray(d.fields) ? d.fields : []).slice(0, LIMIT.fields).filter(f => usable(f, 'поле')).map(f => {
        const options = (Array.isArray(f.options) ? f.options : []).slice(0, 100).map(o => o && typeof o === 'object' ? o : { value: o, label: o });
        const input = f.type === 'select' ? dom('select', {}, ...options.map(o => new Option(text(o.label, 100), text(o.value, 200)))) : f.type === 'textarea' ? dom('textarea', { rows: 4 }) : dom('input', { type: ['number', 'checkbox', 'range', 'color'].includes(f.type) ? f.type : 'text' });
        for (const k of ['min', 'max', 'step']) if (Number.isFinite(f[k])) input[k] = f[k];
        if (f.type === 'checkbox') input.checked = !!f.value; else if (f.value !== undefined && f.value !== null) input.value = f.value;
        input.read = () => f.type === 'select' ? (options[input.selectedIndex] || { value: null }).value : f.type === 'checkbox' ? input.checked : f.type === 'number' || f.type === 'range' ? input.value === '' ? null : Number(input.value) : input.value.slice(0, 20000);
        input.dataset.id = f.id; input.ariaLabel = text(f.label, 80);
        // A short choice is a row of buttons: one tap instead of a list to open.
        if (f.type === 'select' && options.length > 1 && options.length < 13) {
          const row = dom('div', { className: 'ai-pick', role: 'group', ariaLabel: text(f.label, 80) }), mark = () => [...row.children].forEach((b, i) => b.setAttribute('aria-pressed', i === input.selectedIndex));
          row.append(...options.map((o, i) => dom('button', { type: 'button', onclick() { input.selectedIndex = i; mark(); } }, text(o.label, 100)))); mark();
          input.hidden = true; return dom('div', {}, text(f.label, 80), row, input);
        }
        return dom('label', {}, text(f.label, 80), input);
      }));
      const act = id => { const values = {}; for (const i of fields.querySelectorAll('[data-id]')) values[i.dataset.id] = i.read(); post('action', { id, values }); };
      const cols = (Array.isArray(d.board) ? d.board : []).slice(0, 12); board.hidden = !cols.length; board.style.setProperty('--n', cols.length);
      board.replaceChildren(...cols.map(c => dom('div', {}, dom('b', {}, text(c.title, 60)), ...(Array.isArray(c.cells) ? c.cells : []).slice(0, 20).map(x =>
        dom('button', { type: 'button', disabled: !!(x.done || x.locked) || paused || run.over, value: String(x.id), ariaLabel: text(c.title, 60) + ' ' + text(x.label, 80), onclick: () => act(String(x.id)) }, text(x.label, 80))))));
      actions.replaceChildren(...(Array.isArray(d.actions) ? d.actions : []).slice(0, LIMIT.actions).filter(a => usable(a, 'дія')).map(a => dom('button', {
        type: 'button', value: a.id, className: { main: 'primary', ok: 'ok', bad: 'bad' }[a.style] || '', disabled: !!a.disabled || paused || run.over, style: /^#[0-9a-f]{6}$/i.test(a.color) ? 'background:' + a.color + ';color:' + (parseInt(a.color.slice(1, 3), 16) * 3 + parseInt(a.color.slice(3, 5), 16) * 6 + parseInt(a.color.slice(5), 16) > 1400 ? '#101312' : '#fff') : '',
        onclick: () => act(a.id)
      }, text(a.label, 80) || a.id)));
      fields.hidden = !fields.children.length; answer.hidden = !answer.textContent;
      if (run.drawn) run.drawn();
    }
    function message(e) {
      const m = e.data;
      if (!frame || e.source !== frame.contentWindow || !m) return;
      if (m.op === 'hello') {
        // Again after location.reload(): the page starts over from the last save.
        if (booted) { driver.close(); timer = 0; host = null; run.own = []; run.listens = false; draw(); }
        booted = true; pong = performance.now(); post('boot', { files: def.files, entry: def.entry, teams: list, state: run.state, storage: run.storage, look: look || season() });
      } else if (m.br === key && Object.hasOwn(ops, m.op)) {
        try { ops[m.op](m.data); } catch (x) { fail('Пульт не зрозумів команду ' + m.op + ': ' + x.message); }
      }
    }
    // Moving a frame reloads it, so another screen starts from the last save.
    run.mount = place => {
      if (win) try { win.removeEventListener('message', message); } catch (e) { /* window closed */ }
      if (frame) { try { frame.remove(); } catch (e) { /* window closed */ } driver.close(); }
      timer = 0; host = null; booted = false; run.own = []; run.listens = false; key = 'g' + Math.random().toString(36).slice(2) + Date.now(); draw();
      win = place.ownerDocument.defaultView; win.addEventListener('message', message);
      frame = place.ownerDocument.createElement('iframe'); frame.setAttribute('sandbox', 'allow-scripts allow-pointer-lock'); frame.allow = 'autoplay *; fullscreen *; gamepad *'; frame.title = 'Екран гри'; frame.srcdoc = PAGE;
      place.replaceChildren(frame);
    };
    run.input = (op, data) => { if (op === 'press') answering = data.place > 1 ? 0 : data.team; else if (op === 'closed') answering = 0; post(op, data); };
    run.look = next => { look = next; post('season', next || season()); };
    // The page always hears the key. True: it asked to handle this one alone.
    run.key = (key, code = '', hold = false) => {
      if (!booted || paused || run.over) return false;
      post('key', { key, code, hold }); return run.own.includes(key) || !!code && run.own.includes(code);
    };
    // The same panel for the phone, and the phone's choice pressed on it here.
    run.sheet = () => {
      const button = b => ({ id: b.value, label: b.textContent, style: b.className || undefined, off: b.disabled || undefined });
      return { title: hostTitle.textContent, text: ((note.textContent && note.textContent + '\n') + hostText.textContent).slice(0, 700), answer: answer.textContent.slice(0, 300),
        fields: [...fields.querySelectorAll('[data-id]')].map(i => ({ id: i.dataset.id, label: i.ariaLabel, type: i.type, value: i.type === 'checkbox' ? i.checked : i.options ? i.selectedIndex : i.value, options: i.options && [...i.options].map(o => o.text) })),
        board: [...board.children].map(c => ({ title: c.firstChild.textContent, cells: [...c.querySelectorAll('button')].map(button) })), actions: [...actions.children].map(button) };
    };
    run.choose = (id, values = {}) => {
      for (const i of fields.querySelectorAll('[data-id]')) if (i.dataset.id in values) { const v = values[i.dataset.id]; if (i.options) i.selectedIndex = v; else if (i.type === 'checkbox') i.checked = !!v; else i.value = v; }
      const b = [...panel.querySelectorAll('.ai-actions button')].find(b => b.value === id && !b.disabled); if (b) b.click();
    };
    run.primary = () => { const main = actions.querySelectorAll('.primary:not(:disabled)'); if (main.length === 1) main[0].click(); };
    run.hostButton = hold => { if (!run.key('host', '', hold) && !hold) run.primary(); };
    run.fail = fail; run.showErrors = showErrors;
    run.teams = (next, by) => {
      const before = list; list = next.map(t => ({ ...t, active: (before.find(x => x.id === t.id) || t).active }));
      post('teams', list);
      for (const t of list) { const old = before.find(x => x.id === t.id); if (old && old.score !== t.score) post('score', { team: t.id, score: t.score, delta: t.score - old.score, by: by ? by(t.id, t.score - old.score) : 'host' }); }
    };
    run.list = () => list;
    run.pause = on => { if (paused === on) return; paused = on; post(on ? 'pause' : 'resume'); draw(); };
    const clock = setInterval(() => {
      const n = performance.now(), d = Math.min((n - last) / 1000, 2) * run.speed; last = n;
      if (paused || !booted || timer <= 0) return;
      timer -= d; if (timer <= 0) { timer = 0; post('time', {}); }
    }, 100);
    const watchdog = setInterval(() => {
      if (!booted || document.hidden) { pong = performance.now(); return; }
      post('ping');
      if (performance.now() - pong > 6000) { pong = performance.now(); fail('Гра не відповідає понад 6 секунд. Можливо, нескінченний цикл.'); }
    }, 1000);
    run.stop = () => { dead = true; clearInterval(clock); clearInterval(watchdog); if (win) try { win.removeEventListener('message', message); } catch (e) { /* closed */ } if (frame) try { frame.remove(); } catch (e) { /* closed */ } frame = null; };
    draw();
    return run;
  }
  return { read, start, isGame, dom, season };
})();
