// Bible Arena public screen. Reads only /arena/api/v2/public: the
// controller removes answers before reveal, bids before closing, notes and
// host media. Media files come from this computer's local store (by SHA-256).
'use strict';
(function () {
  const screen = document.getElementById('screen');
  let rev = -1, state = null, fetchedAt = 0, timerEl = null, barEl = null, mediaUrls = [], lastOk = Date.now(), lastScores = {};
  // In the Android app the same page runs on an external display; the app feeds it.
  const native = typeof window.BRNative === 'object' && window.BRNative !== null;
  if (native && !window.BRPublicFetch) {
    // The app's bridge for this page answers only GET /arena/api/v2/public.
    const waiting = new Map(); let seq = 0;
    window.BRNativeReply = (id, status, headers, body) => {
      const w = waiting.get(id); if (!w) return; waiting.delete(id);
      if (!status) { w.fail(new Error(body || 'transport')); return; }
      let bytes = null;
      if (status !== 204 && body) { const t = atob(body); bytes = new Uint8Array(t.length); for (let i = 0; i < t.length; i++) bytes[i] = t.charCodeAt(i); }
      w.ok(new Response(bytes, { status, headers: headers || {} }));
    };
    window.BRPublicFetch = r => new Promise((ok, fail) => { const id = ++seq; waiting.set(id, { ok, fail }); window.BRNative.request(id, 'GET', `/arena/api/v2/public?rev=${r}`, '', false); });
  }
  const net = document.getElementById('net');
  // Hide the pointer and the button after a few quiet seconds (projector use).
  let idleTimer = null;
  const wake = () => { document.body.classList.remove('idle'); clearTimeout(idleTimer); idleTimer = setTimeout(() => document.body.classList.add('idle'), 3000); };
  document.addEventListener('mousemove', wake); wake();
  const channel = 'BroadcastChannel' in window ? new BroadcastChannel('brainring-arena') : null;
  if (channel) channel.onmessage = () => poll();
  const fsButton = document.getElementById('fullscreen');
  if (native) document.body.classList.add('fs'); // an external display is already full screen
  const fullscreenMode = matchMedia('(display-mode: fullscreen)');
  const updateFullscreen = () => {
    const fillsScreen = screen.width > 0 && screen.height > 0 &&
      Math.abs(innerWidth - screen.width) <= 4 && Math.abs(innerHeight - screen.height) <= 4;
    document.body.classList.toggle('fs', !!document.fullscreenElement || fullscreenMode.matches || fillsScreen);
  };
  const hintFullscreen = () => { fsButton.textContent = 'На весь екран · натисніть F11 у браузері'; };
  const toggleFullscreen = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(hintFullscreen);
    else if (document.documentElement.requestFullscreen) document.documentElement.requestFullscreen().catch(hintFullscreen);
    else hintFullscreen();
  };
  fsButton.addEventListener('click', toggleFullscreen);
  document.addEventListener('keydown', event => {
    if (event.defaultPrevented || event.repeat || event.altKey || event.ctrlKey || event.metaKey ||
        event.target.closest?.('input,textarea,select,[contenteditable]')) return;
    if (event.code === 'KeyF' || event.key.toLowerCase() === 'f') {
      event.preventDefault();
      toggleFullscreen();
    }
  });
  document.addEventListener('fullscreenchange', updateFullscreen);
  addEventListener('resize', updateFullscreen);
  fullscreenMode.addEventListener?.('change', updateFullscreen);
  updateFullscreen();

  function h(tag, attrs, ...kids) {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) { if (v === undefined || v === null || v === false) continue; if (k === 'class') e.className = v; else if (k === 'style') { for (const [sk, sv] of Object.entries(v)) if (sk.startsWith('--')) e.style.setProperty(sk, sv); else e.style[sk] = sv; } else e.setAttribute(k, v); }
    for (const k of kids.flat()) if (k !== null && k !== undefined && k !== false) e.append(k instanceof Node ? k : String(k));
    return e;
  }
  function fmt(ms) { const s = Math.ceil(ms / 1000); return s >= 60 ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` : String(s); }
  let timeout = null;
  async function poll() {
    clearTimeout(timeout);
    try {
      const r = native ? await window.BRPublicFetch(rev) : await fetch(`/arena/api/v2/public?rev=${rev}`, { cache: 'no-store' });
      if (r.status === 200) { state = await r.json(); rev = state.rev; fetchedAt = performance.now(); render(); }
      if (r.status === 200 || r.status === 204) lastOk = Date.now();
    } catch (e) { /* keep the last picture: a short Wi-Fi gap must not blank the projector */ }
    net.classList.toggle('on', Date.now() - lastOk > 4000);
    // Over Bluetooth the app shares one slow lane with the console: poll gently.
    const slow = native && window.BRNative.transport && window.BRNative.transport() === 'ble';
    timeout = setTimeout(poll, document.hidden ? 1500 : slow ? 1000 : 350);
  }
  function scores(s, opts) {
    const floor = opts && opts.floor;
    return h('div', { class: 'scores' + (s.teams.length > 8 ? ' compact' : '') }, s.teams.filter(t => t.active !== false).map(t => {
      const i = s.teams.indexOf(t);
      const bump = lastScores[t.name] !== undefined && lastScores[t.name] !== t.score;
      lastScores[t.name] = t.score;
      return h('div', { class: 'team' + (i === floor ? ' on' : '') + (bump ? ' bump' : ''), style: { '--c': t.color } }, h('b', {}, t.name), h('span', {}, String(t.score)));
    }));
  }
  function timer(t) {
    if (!t || !t.total) { timerEl = barEl = null; return null; }
    timerEl = h('div', { class: 'timer' }, fmt(t.left));
    timerEl.dataset.left = t.left; timerEl.dataset.total = t.total; timerEl.dataset.running = t.running ? '1' : '';
    // SVG ring: circumference of r=45 in a 100x100 box.
    const ns = 'http://www.w3.org/2000/svg', svg = document.createElementNS(ns, 'svg');
    svg.setAttribute('viewBox', '0 0 100 100');
    for (const c of ['track', 'arc']) { const e = document.createElementNS(ns, 'circle'); e.setAttribute('cx', 50); e.setAttribute('cy', 50); e.setAttribute('r', 45); e.setAttribute('class', c); svg.append(e); }
    barEl = svg.lastChild; barEl.setAttribute('stroke-dasharray', '282.7'); barEl.setAttribute('stroke-dashoffset', String(282.7 * (1 - t.left / t.total)));
    return h('div', { class: 'clock' }, svg, timerEl);
  }
  setInterval(() => {
    if (!timerEl || !timerEl.dataset.running) return;
    const left = Math.max(0, Number(timerEl.dataset.left) - (performance.now() - fetchedAt));
    timerEl.textContent = fmt(left); timerEl.parentNode.classList.toggle('low', left < 5000);
    if (barEl) barEl.setAttribute('stroke-dashoffset', String(282.7 * (1 - left / Number(timerEl.dataset.total))));
  }, 100);
  function freeMedia() { for (const u of mediaUrls) URL.revokeObjectURL(u); mediaUrls = []; }
  async function mediaUrl(m) {
    if (m.sha256) {
      const blob = await new Promise(ok => {
        const r = indexedDB.open('brainring-media', 1);
        r.onupgradeneeded = () => r.result.createObjectStore('files');
        r.onsuccess = () => { const t = r.result.transaction('files').objectStore('files').get(m.sha256); t.onsuccess = () => ok(t.result || null); t.onerror = () => ok(null); };
        r.onerror = () => ok(null);
      });
      if (blob) { const u = URL.createObjectURL(blob); mediaUrls.push(u); return u; }
    }
    return /^(https:|data:)/.test(m.src || '') ? m.src : null;
  }
  function media(list) {
    const box = h('div', { class: 'media' });
    for (const m of list || []) mediaUrl(m).then(u => {
      if (!u) return; // not on this computer: nothing private is revealed by its absence
      box.append(m.type === 'image' ? h('img', { src: u, alt: m.alt || '' }) : m.type === 'video' ? h('video', { src: u, autoplay: true, controls: true }) : m.type === 'audio' ? h('audio', { src: u, autoplay: true, controls: true }) : '');
    });
    return box;
  }
  let lastKey = '';
  function render() {
    const s = state;
    // Re-rendering identical media would restart videos: keep the DOM when nothing visible changed.
    const key = JSON.stringify([s.mode, s.view, s.phase, s.question, s.teams, s.cells, s.ranking, s.block, s.team, s.consult, s.technical, s.used, s.bid, s.timer && s.timer.total, s.timer && s.timer.running]);
    if (key === lastKey) { if (timerEl && s.timer) { timerEl.dataset.left = s.timer.left; timerEl.dataset.total = s.timer.total; } return; }
    lastKey = key;
    document.body.classList.toggle('blank', s.view === 'blank');
    freeMedia();
    const parts = view(s);
    screen.replaceChildren(...parts);
    screen.classList.remove('enter'); void screen.offsetWidth; screen.classList.add('enter');
  }
  function view(s) {
    if (s.mode === 'lamp') return [h('div', { class: 'center' }, logo())];
    if (s.mode === 'classic') {
      const floor = s.team;
      const label = { reading: 'Слухаємо питання', open: 'Тисніть кнопку!', answer: 'Відповідає', resolved: 'Питання завершено', results: 'Підсумки' }[s.phase] || '';
      return [h('div', { class: 'title' }, `Питання ${s.question}`),
        h('div', { class: 'center' }, h('div', { class: 'q' }, label), floor >= 0 && s.teams[floor] ? h('div', { class: 'floor', style: { '--c': s.teams[floor].color } }, s.teams[floor].name) : null, timer(s.timer)),
        scores(s, { floor })];
    }
    const sc = s.scenario || { blocks: [], abilities: [] };
    const block = sc.blocks[s.block] || {};
    const head = h('div', { class: 'title' }, h('span', {}, s.title || ''), h('b', {}, block.title || ''));
    switch (s.view) {
      case 'blank': return [];
      case 'logo': return [h('div', { class: 'center' }, logo(), h('div', { class: 'sub' }, s.title || ''))];
      case 'pause': return [head, h('div', { class: 'center' }, h('div', { class: 'pause' }, s.technical ? 'Технічна пауза' : 'Пауза')), scores(s)];
      case 'scores': return [head, h('div', { class: 'center' }, h('h1', {}, 'Рахунок')), scores(s)];
      case 'results': {
        const rank = (s.ranking || []).map(i => s.teams[i]);
        return [head, h('div', { class: 'center' }, h('h1', {}, 'Підсумки'), h('ol', { class: 'rank' }, rank.map((t, n) => h('li', { style: { '--c': t.color, animationDelay: `${0.15 * (rank.length - n)}s` } }, h('b', {}, `${n + 1}. ${t.name}`), h('span', {}, String(t.score))))))];
      }
      case 'board': return [head, board(s, block), scores(s)];
      case 'intro': return [head, h('div', { class: 'center' }, h('h1', {}, block.title || s.title || ''), block.text ? h('div', { class: 'q' }, block.text) : null), scores(s)];
      case 'question': default: return [head, question(s), scores(s, { floor: s.phase === 'answer' ? s.team : -1 })];
    }
  }
  function board(s, block) {
    const cols = block.columns || [], rows = block.rows || [];
    const g = h('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, 1fr)`, gridTemplateRows: `auto repeat(${rows.length}, 1fr)` } });
    for (const c of cols) g.append(h('div', { class: 'col' }, c));
    const at = {};
    for (const c of s.cells || []) at[c[1] + ',' + c[2]] = c;
    const cur = s.question ? s.question.index : -1;
    for (let r = 0; r < rows.length; r++) for (let c = 0; c < cols.length; c++) {
      const cell = at[c + ',' + r];
      g.append(cell ? h('div', { class: 'cell' + (cell[4] ? ' done' : '') + (cell[0] === cur ? ' cur' : '') }, cell[4] ? '' : String(cell[3])) : h('div'));
    }
    return g;
  }
  function question(s) {
    const q = s.question || {};
    const floor = s.phase === 'answer' && s.team >= 0 ? s.teams[s.team] : null;
    const sc = s.scenario || { blocks: [] };
    const block = sc.blocks[s.block] || {};
    const col = q.column !== undefined && block.columns ? block.columns[q.column] : null;
    return h('div', { class: 'center' },
      h('div', { class: 'cat' }, [q.title || col, q.price ? `${q.price}` : null].filter(Boolean).join(' · ')),
      q.text ? h('div', { class: 'q' }, q.text) : null,
      q.clues && q.clues.length ? h('ol', { class: 'clues' }, q.clues.map(c => h('li', {}, c))) : null,
      media(q.media),
      q.answer ? h('div', { class: 'answer' }, q.answer) : null,
      q.values ? h('div', { class: 'sub' }, q.values.map(v => `${s.teams[v.team].name}: ${v.value}`).join('   ')) : null,
      s.bid ? h('div', { class: 'sub' }, `Ставка ${s.teams[s.bid.team].name}: ${s.bid.value}`) : null,
      floor ? h('div', { class: 'floor', style: { '--c': floor.color } }, floor.name) : null,
      s.phase === 'open' ? h('div', { class: 'call' }, 'Тисніть кнопку!') : s.phase === 'writing' ? h('div', { class: 'sub' }, 'Пишемо відповіді') : s.phase === 'bidding' ? h('div', { class: 'sub' }, 'Ставки') : null,
      s.consult ? h('div', { class: 'used' }, `Допомога наставника: ${s.teams[s.consult.team].name}`) : null,
      s.used && s.used.length ? h('div', { class: 'used' }, s.used.map(u => `${s.teams[u.team].name}: ${abilityTitle(s, u.ability)}`).join(' · ')) : null,
      timer(s.timer || (s.consult ? { left: s.consult.left, total: s.consult.left, running: true } : null)));
  }
  function logo() { return h('div', { class: 'logo' }, h('i'), h('b', {}, 'BRAINRING')); }
  function abilityTitle(s, id) { const a = ((s.scenario || {}).abilities || []).find(x => x.id === id); return (a && a.title) || id; }
  poll();
})();
