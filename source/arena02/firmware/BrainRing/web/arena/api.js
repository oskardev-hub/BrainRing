// Bible Arena browser client: API calls, idempotent commands, local media store.
// The controller is authoritative; this file only sends intents and reads state.
'use strict';
const API = '/arena/api/v2/';
// Android app bridge: the console runs from the app's own copy of these files and
// reaches the lamp over Wi-Fi or Bluetooth through the app (window.BRNative).
const Native = {
  on: typeof window.BRNative === 'object' && window.BRNative !== null,
  seq: 0, waiting: new Map(),
  request(method, url, body) {
    return new Promise(async (ok, fail) => {
      const id = ++this.seq;
      let data = '', binary = false;
      if (body instanceof Blob) body = new Uint8Array(await body.arrayBuffer());
      if (body instanceof ArrayBuffer) body = new Uint8Array(body);
      if (ArrayBuffer.isView(body)) { binary = true; let t = ''; for (let i = 0; i < body.length; i += 8192) t += String.fromCharCode.apply(null, body.subarray(i, i + 8192)); data = btoa(t); }
      else if (typeof body === 'string') data = body;
      this.waiting.set(id, { ok, fail, at: Date.now() });
      try { window.BRNative.request(id, method, url, data, binary); } catch (e) { this.waiting.delete(id); fail(e); }
    });
  },
  reply(id, status, headers, body) {
    const w = this.waiting.get(id); if (!w) return;
    this.waiting.delete(id);
    if (!status) { w.fail(new Error(body || 'transport')); return; }
    // Bodies arrive base64-encoded so chunked transfers keep every byte.
    let bytes = null;
    if (status !== 204 && body) { const t = atob(body); bytes = new Uint8Array(t.length); for (let i = 0; i < t.length; i++) bytes[i] = t.charCodeAt(i); }
    w.ok(new Response(bytes, { status, headers: headers || {} }));
  },
  call(name, ...args) { try { return this.on && typeof window.BRNative[name] === 'function' ? window.BRNative[name](...args) : undefined; } catch (e) { return undefined; } }
};
window.BRNativeReply = (id, status, headers, body) => Native.reply(id, status, headers, body);
const BR = {
  // Each tab is one client id; n increases per intent and is reused on retry,
  // so a lost reply never applies a command twice.
  cid: sessionStorage.getItem('br.cid') || (() => { const v = 'w' + Math.random().toString(36).slice(2, 10); sessionStorage.setItem('br.cid', v); return v; })(),
  n: Number(sessionStorage.getItem('br.n') || 0),
  channel: 'BroadcastChannel' in window ? new BroadcastChannel('brainring-arena') : null,
  async request(method, path, body, extra) {
    const headers = { 'X-BrainRing': '1' };
    if (body !== undefined && typeof body !== 'string' && !(body instanceof Blob) && !(body instanceof ArrayBuffer) && !ArrayBuffer.isView(body)) { body = JSON.stringify(body); headers['Content-Type'] = 'application/json'; }
    else if (body !== undefined) headers['Content-Type'] = 'application/octet-stream';
    if (Native.on) return Native.request(method, API + path, body);
    const r = await fetch(API + path, Object.assign({ method, headers, body, credentials: 'same-origin', cache: 'no-store' }, extra || {}));
    return r;
  },
  async json(method, path, body) {
    const r = await this.request(method, path, body);
    if (r.status === 204) return { status: 204 };
    let data = null;
    try { data = await r.json(); } catch (e) { data = { ok: false, err: 'bad_reply' }; }
    data.status = r.status;
    return data;
  },
  async cmd(op, args) {
    const n = ++this.n; sessionStorage.setItem('br.n', String(n));
    const body = Object.assign({ cid: this.cid, n, op }, args || {});
    for (let attempt = 0; attempt < 4; attempt++) {
      try {
        const r = await this.json('POST', 'cmd', body);
        if (r.status === 503 && attempt < 3) { await sleep(300 * (attempt + 1)); continue; }
        if (this.channel) this.channel.postMessage({ poke: Date.now() });
        return r;
      } catch (e) { if (attempt === 3) return { ok: false, err: 'network', message: 'Немає зв\'язку з лампою' }; await sleep(400 * (attempt + 1)); }
    }
    return { ok: false, err: 'busy' };
  },
  // Chunked download of a raw controller file (scenario, history, journal).
  async download(path) {
    let text = '', offset = 0;
    const decoder = new TextDecoder();
    const parts = [];
    for (let guard = 0; guard < 400; guard++) {
      const sep = path.includes('?') ? '&' : '?';
      const r = await this.request('GET', `${path}${sep}offset=${offset}`);
      if (!r.ok) throw new Error(`download failed (${r.status})`);
      const buf = new Uint8Array(await r.arrayBuffer());
      const total = Number(r.headers.get('X-Total') || 0);
      if (!buf.length) break;
      parts.push(buf); offset += buf.length;
      // Bluetooth replies carry no headers: without X-Total read until the empty
      // chunk at the end (chunk size depends on the lamp's free buffer).
      if (total && offset >= total) break;
    }
    const all = new Uint8Array(offset); let at = 0;
    for (const p of parts) { all.set(p, at); at += p.length; }
    text = decoder.decode(all);
    return text;
  },
  // Chunked upload with validation on the controller. base = library revision the edit started from.
  async upload(id, text, base) {
    const bytes = new TextEncoder().encode(text);
    const chunk = 8000;
    for (let offset = 0; offset < bytes.length || offset === 0; offset += chunk) {
      const last = offset + chunk >= bytes.length;
      let q = `scenario?id=${encodeURIComponent(id)}&offset=${offset}${last ? '&final=1' : ''}`;
      if (last && base !== undefined && base !== null) q += `&base=${base}`;
      const r = await this.json('PUT', q, bytes.slice(offset, offset + chunk));
      if (!r.ok || last) return r;
    }
    return { ok: false, err: 'empty' };
  }
};
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }
function el(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k === 'style' && typeof v === 'object') { for (const [sk, sv] of Object.entries(v)) if (sk.startsWith('--')) e.style.setProperty(sk, sv); else e.style[sk] = sv; }
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'value') e.value = v;
    else if (v === true) e.setAttribute(k, '');
    else e.setAttribute(k, v);
  }
  for (const c of children.flat()) if (c !== null && c !== undefined && c !== false) e.append(c instanceof Node ? c : String(c));
  return e;
}
function toast(text, ms, kind) {
  let box = document.getElementById('toasts');
  if (!box) { box = el('div', { id: 'toasts', 'aria-live': 'polite' }); document.body.append(box); }
  // The same message twice in a row restarts its timer instead of stacking.
  const last = box.lastElementChild;
  if (last && last.textContent === text) { clearTimeout(last._t); last._t = setTimeout(() => last.remove(), ms || 2600); return; }
  const t = el('div', { class: 'toast' + (kind ? ' ' + kind : ''), role: 'status' }, text);
  box.append(t); while (box.children.length > 2) box.firstChild.remove();
  t._t = setTimeout(() => t.remove(), ms || 2600);
}
// In-page dialog instead of confirm()/alert(): same look everywhere, works in the
// Android app, Escape cancels, a click outside does not close it by accident.
function ask(title, text, okLabel, opts) {
  opts = opts || {};
  return new Promise(done => {
    const prev = document.activeElement;
    const close = v => { m.remove(); document.removeEventListener('keydown', key, true); if (prev && prev.focus) prev.focus(); done(v); };
    const key = e => { if (e.key === 'Escape') { e.preventDefault(); close(false); } };
    const ok = el('button', { class: opts.danger ? 'bad' : 'primary', onclick: () => close(true) }, okLabel || 'Гаразд');
    const m = el('div', { class: 'modal', role: 'dialog', 'aria-modal': 'true' }, el('div', {},
      el('h2', {}, title), text ? el('p', {}, text) : null,
      el('div', { class: 'row' }, opts.alert ? null : el('button', { class: 'ghost', onclick: () => close(false) }, opts.cancel || 'Скасувати'), ok)));
    document.body.append(m); document.addEventListener('keydown', key, true); ok.focus();
  });
}
function notify(title, text) { return ask(title, text, 'Зрозуміло', { alert: true }); }
function fmtTime(ms) { const s = Math.ceil(ms / 1000); return s >= 60 ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` : String(s); }
const ERR = {
  stale: 'Стан змінився (інший оператор або кнопка вже діяли). Дія не виконана.',
  bad_phase: 'Зараз ця дія недоступна.', paused: 'Гра на паузі.', not_running: 'Сценарій не запущено.',
  locked: 'Неможливо: запис уже скасовано.', limit: 'Ліміт досягнуто.', bad_arg: 'Невірні дані.', funds: 'Недостатньо балів.', waiting: 'Очікування дії гравців.', bad_request: 'Невірний запит.', forbidden: 'Заборонено.', storage: 'Помилка сховища лампи.', conflict: 'Сценарій змінено на іншому пристрої.', invalid: 'Сценарій не пройшов перевірку.', tie: 'Нічия: оберіть команду.',
  network: 'Немає зв\'язку з лампою.', busy: 'Лампа зайнята, повторіть.', unauthorized: 'Цей комп\'ютер не авторизовано.'
};
function explain(r) { return (r && (r.message || ERR[r.err])) || (r && r.err) || 'Помилка'; }

// Media live only on computers (IndexedDB by SHA-256), never on the controller.
const Media = {
  db: null,
  open() {
    if (this.db) return Promise.resolve(this.db);
    return new Promise((ok, fail) => {
      const r = indexedDB.open('brainring-media', 1);
      r.onupgradeneeded = () => r.result.createObjectStore('files');
      r.onsuccess = () => { this.db = r.result; ok(this.db); };
      r.onerror = () => fail(r.error);
    });
  },
  async put(blob) {
    const hash = await sha256(await blob.arrayBuffer());
    const db = await this.open();
    await new Promise((ok, fail) => { const t = db.transaction('files', 'readwrite'); t.objectStore('files').put(blob, hash); t.oncomplete = ok; t.onerror = () => fail(t.error); });
    return hash;
  },
  async get(hash) {
    if (!hash) return null;
    const db = await this.open();
    return new Promise(ok => { const t = db.transaction('files').objectStore('files').get(hash); t.onsuccess = () => ok(t.result || null); t.onerror = () => ok(null); });
  },
  async url(m) {
    const blob = await this.get(m.sha256).catch(() => null);
    if (blob) return URL.createObjectURL(blob);
    if (m.src && /^(https:|blob:|data:)/.test(m.src)) return m.src;
    return null;
  }
};
// crypto.subtle exists only in secure contexts; plain http://lamp uses the JS fallback.
async function sha256(buffer) {
  if (window.crypto && crypto.subtle) {
    const d = await crypto.subtle.digest('SHA-256', buffer);
    return Array.from(new Uint8Array(d)).map(b => b.toString(16).padStart(2, '0')).join('');
  }
  return sha256js(new Uint8Array(buffer));
}
function sha256js(data) {
  const K = new Uint32Array([0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2]);
  const h = new Uint32Array([0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19]);
  const len = data.length, total = ((len + 9 + 63) >> 6) << 6, m = new Uint8Array(total);
  m.set(data); m[len] = 0x80;
  const bits = len * 8, view = new DataView(m.buffer);
  view.setUint32(total - 4, bits >>> 0); view.setUint32(total - 8, Math.floor(bits / 4294967296));
  const w = new Uint32Array(64), r = (x, n) => (x >>> n) | (x << (32 - n));
  for (let o = 0; o < total; o += 64) {
    for (let i = 0; i < 16; i++) w[i] = view.getUint32(o + 4 * i);
    for (let i = 16; i < 64; i++) w[i] = (w[i-16] + (r(w[i-15],7) ^ r(w[i-15],18) ^ (w[i-15] >>> 3)) + w[i-7] + (r(w[i-2],17) ^ r(w[i-2],19) ^ (w[i-2] >>> 10))) >>> 0;
    let [a, b, c, d, e, f, g, hh] = h;
    for (let i = 0; i < 64; i++) {
      const t1 = (hh + (r(e,6) ^ r(e,11) ^ r(e,25)) + ((e & f) ^ (~e & g)) + K[i] + w[i]) >>> 0;
      const t2 = ((r(a,2) ^ r(a,13) ^ r(a,22)) + ((a & b) ^ (a & c) ^ (b & c))) >>> 0;
      hh = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = b; b = a; a = (t1 + t2) >>> 0;
    }
    h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh;
  }
  return Array.from(h).map(x => x.toString(16).padStart(8, '0')).join('');
}
function saveText(name, text, type) {
  if (Native.on) { Native.call('save', name, type || 'application/json', text); return; }
  const a = el('a', { href: URL.createObjectURL(new Blob([text], { type: type || 'application/json' })), download: name });
  document.body.append(a); a.click(); setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 500);
}
