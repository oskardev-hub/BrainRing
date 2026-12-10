// BrainRing scenario public screen. Reads only the public projection: the
// controller removes answers before reveal, bids before closing, notes and
// host media. Media files come from this computer's local store (by SHA-256).
'use strict';
(function () {
  const screenEl = document.getElementById('screen');
  let rev = -1, state = null, fetchedAt = 0, timerEl = null, barEl = null, lastOk = 0, lastScores = {}, mediaEntry = null;
  const native = Native.on;
  const net = document.getElementById('net');
  // Hide the pointer and the button after a few quiet seconds (projector use).
  let idleTimer = null;
  const wake = () => { document.body.classList.remove('idle'); clearTimeout(idleTimer); idleTimer = setTimeout(() => document.body.classList.add('idle'), 3000); };
  document.addEventListener('mousemove', wake); wake();
  const channel = BR.channel;
  if (channel) channel.onmessage = event => { if (event.data && event.data.media) { freeMedia(); lastKey = ''; rev = -1; } poll(); };
  const fsButton = document.getElementById('fullscreen');
  if (native) document.body.classList.add('fs', 'native'); // an external display is already full screen
  const prepareInput = document.getElementById('prepareMedia'), mediaStatus = document.getElementById('mediaStatus');
  prepareInput.addEventListener('change', async () => {
    prepareInput.disabled = true;
    try {
      const result = await prepareMediaFiles(prepareInput.files, text => { mediaStatus.textContent = text; });
      mediaStatus.textContent = `Підготовлено: ${result.added}` + (result.failed.length ? `; помилок: ${result.failed.length}` : '');
      freeMedia(); lastKey = ''; rev = -1; poll();
    } finally { prepareInput.disabled = false; prepareInput.value = ''; }
  });
  const fullscreenMode = matchMedia('(display-mode: fullscreen)');
  const updateFullscreen = () => {
    const fillsScreen = window.screen.width > 0 && window.screen.height > 0 &&
      Math.abs(innerWidth - window.screen.width) <= 4 && Math.abs(innerHeight - window.screen.height) <= 4;
    document.body.classList.toggle('fs', native || !!document.fullscreenElement || fullscreenMode.matches || fillsScreen);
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
  let timeout = null, polling = false, pollAgain = false, stale = true;
  async function poll() {
    clearTimeout(timeout);
    if (polling) { pollAgain = true; return; }
    polling = true;
    try {
      const r = await BR.json('GET', `public?rev=${rev}`);
      if (r.status === 200) {
        if (!Array.isArray(r.teams) || !Number.isInteger(r.rev)) throw Error('bad public state');
        if (state && state.session && !r.session) { freeMedia(); location.replace('/arena/public'); return; }
        if (state && (state.boot !== r.boot || state.session !== r.session)) { freeMedia(); lastScores = {}; lastKey = ''; }
        state = r; fetchedAt = performance.now(); stale = false;
        // Do not acknowledge an unrendered snapshot: retry it on the next poll.
        try { render(); } catch (error) { rev = -1; lastKey = ''; throw error; }
        rev = r.rev; lastOk = Date.now();
      } else if (r.status === 204 && state) { lastOk = Date.now(); stale = false; }
    } catch (e) { /* keep the last picture: a short Wi-Fi gap must not blank the projector */ }
    finally {
      polling = false; checkNetwork();
      timeout = setTimeout(poll, pollAgain ? 0 : document.hidden ? 1500 : 350); pollAgain = false;
    }
  }
  function checkNetwork() {
    const lost = Date.now() - lastOk > 4000;
    net.classList.toggle('on', lost);
    if (lost && !stale) { stale = true; freeMedia(); lastKey = ''; rev = -1; }
  }
  setInterval(checkNetwork, 250);
  function scores(s, opts) {
    const floor = opts && opts.floor;
    return h('div', { class: 'scores' + (s.teams.length > 8 ? ' compact' : '') }, s.teams.filter(t => t.active !== false).map(t => {
      const i = s.teams.indexOf(t);
      const bump = lastScores[i] !== undefined && lastScores[i] !== t.score;
      lastScores[i] = t.score;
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
  function updateTimer() {
    if (stale || !timerEl || !timerEl.parentNode) return;
    const total = Number(timerEl.dataset.total);
    const elapsed = timerEl.dataset.running ? Math.max(0, performance.now() - fetchedAt) : 0;
    const left = Math.max(0, Math.min(total, Number(timerEl.dataset.left) - elapsed));
    timerEl.textContent = fmt(left); timerEl.parentNode.classList.toggle('low', left < 5000);
    if (barEl && total > 0) barEl.setAttribute('stroke-dashoffset', String(282.7 * (1 - left / total)));
  }
  function refreshTimer(t) {
    if (!timerEl || !t || !t.total) return;
    timerEl.dataset.left = t.left; timerEl.dataset.total = t.total; timerEl.dataset.running = t.running ? '1' : '';
    updateTimer();
  }
  setInterval(updateTimer, 100);
  function freeMedia() {
    if (!mediaEntry) return;
    mediaEntry.active = false;
    for (const m of mediaEntry.node.querySelectorAll('video,audio')) { m.pause(); m.removeAttribute('src'); m.load(); }
    for (const u of mediaEntry.urls) URL.revokeObjectURL(u);
    mediaEntry.node.replaceChildren(); mediaEntry = null;
  }
  function media(list) {
    const key = JSON.stringify([state.boot, state.session, state.question && state.question.index, list]);
    if (mediaEntry && mediaEntry.key === key) return mediaEntry.node;
    freeMedia();
    const entry = mediaEntry = { key, active: true, node: h('div', { class: 'media' }), urls: [] };
    if (stale) return entry.node;
    for (const m of list || []) {
      const placeholder = h('span', { class: 'sub' }, 'Завантаження медіа…'); entry.node.append(placeholder);
      if (m.type === 'text') {
        Media.text(m).then(text => { if (entry.active) placeholder.replaceWith(text !== null ? h('pre', { class: 'media-text' }, text) : h('span', { class: 'sub' }, 'Текстовий медіафайл не підготовлено')); }).catch(e => { if (entry.active) placeholder.textContent = e.message; });
        continue;
      }
      Media.url(m).then(u => {
        if (!entry.active) { if (u && u.startsWith('blob:')) URL.revokeObjectURL(u); return; }
        if (!u || !['image', 'video', 'audio'].includes(m.type)) { placeholder.textContent = 'Медіафайл не підготовлено на цьому пристрої'; return; }
        if (u.startsWith('blob:')) entry.urls.push(u);
        const element = h(m.type === 'image' ? 'img' : m.type, { src: u, alt: m.alt || '', controls: m.type !== 'image', preload: 'metadata' });
        element.addEventListener('error', () => { if (entry.active) { placeholder.textContent = 'Не вдалося відкрити медіафайл'; element.replaceWith(placeholder); } });
        placeholder.replaceWith(element);
        if (m.type !== 'image') element.play().catch(() => {
          if (!entry.active) return;
          const play = h('button', { class: 'play-media', type: 'button' }, 'Відтворити медіа');
          play.addEventListener('click', () => element.play().then(() => play.remove()).catch(() => { play.textContent = 'Формат не відтворюється на цьому пристрої'; }));
          element.after(play);
        });
      }).catch(() => { if (entry.active) placeholder.textContent = 'Локальне медіасховище недоступне'; });
    }
    return entry.node;
  }
  let lastKey = '';
  function render() {
    const s = state;
    // Re-rendering identical media would restart videos: keep the DOM when nothing visible changed.
    const t = s.mode === 'classic' ? s.timer : s.consult || s.timer;
    // Elapsed time is not a visual scene change. In particular a mentor
    // countdown must not rebuild the question/media on every snapshot.
    const consult = s.consult && { ...s.consult, left: undefined };
    const key = JSON.stringify([s.boot, s.session, s.title, s.scenario, s.mode, s.view, s.phase, s.question, s.teams, s.cells, s.ranking, s.block, s.team, consult, s.technical, s.used, s.bid, s.buzzer, t && t.total, t && t.running]);
    if (key === lastKey) { refreshTimer(t); return; }
    if (s.view !== 'question' || !s.question) freeMedia();
    timerEl = barEl = null;
    const parts = view(s);
    screenEl.replaceChildren(...parts);
    document.body.dataset.view = s.view || '';
    document.body.classList.toggle('blank', s.view === 'blank');
    lastKey = key;
    refreshTimer(t);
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
        const rank = (s.ranking || []).map(i => s.teams[i]).filter(Boolean);
        return [head, h('div', { class: 'center' }, h('h1', {}, 'Підсумки'), h('ol', { class: 'rank' + (rank.length > 8 ? ' many' : '') }, rank.map((t, n) => h('li', { style: { '--c': t.color } }, h('b', {}, `${n + 1}. ${t.name}`), h('span', {}, String(t.score))))))];
      }
      case 'board': return [head, board(s, block), scores(s)];
      case 'intro': return [head, h('div', { class: 'center' }, h('h1', {}, block.title || s.title || ''), block.text ? h('div', { class: 'q' }, block.text) : null), scores(s)];
      case 'question': default: return [head, question(s), scores(s, { floor: s.phase === 'answer' ? s.team : -1 })];
    }
  }
  function board(s, block) {
    const cols = block.columns || [], rows = block.rows || [];
    const g = h('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, minmax(0,1fr))`, gridTemplateRows: `auto repeat(${rows.length}, minmax(0,1fr))` } });
    for (const c of cols) g.append(h('div', { class: 'col' }, c));
    const at = {};
    for (const c of s.cells || []) at[c[1] + ',' + c[2]] = c;
    const cur = s.question ? s.question.index : -1;
    for (let r = 0; r < rows.length; r++) for (let c = 0; c < cols.length; c++) {
      const cell = at[c + ',' + r];
      // The controller may supply a safe mystery-cell label. Older lamps
      // retain their numeric prices; never fetch a private package here.
      const label = cell && cell[5] === '?' ? '?' : cell && String(cell[3]);
      g.append(cell ? h('div', { class: 'cell' + (cell[4] ? ' done' : '') + (cell[0] === cur ? ' cur' : '') }, cell[4] ? '' : label) : h('div'));
    }
    return g;
  }
  function teamName(s, index) {
    const team = s.teams[index];
    return team ? team.name : null;
  }
  function question(s) {
    const q = s.question || {};
    const floor = s.phase === 'answer' && s.team >= 0 ? s.teams[s.team] : null;
    const sc = s.scenario || { blocks: [] };
    const block = sc.blocks[s.block] || {};
    const col = q.column !== undefined && block.columns ? block.columns[q.column] : null;
    return h('div', { class: 'center' },
      h('div', { class: 'cat' }, [q.title || col, !q.hidePrice && q.price ? `${q.price}` : null].filter(Boolean).join(' · ')),
      q.text ? h('div', { class: 'q' }, q.text) : null,
      q.clues && q.clues.length ? h('ol', { class: 'clues' }, q.clues.map(c => h('li', {}, c))) : null,
      media(q.media),
      q.answer ? h('div', { class: 'answer' }, q.answer) : null,
      q.values ? h('div', { class: 'sub' }, q.values.filter(v => teamName(s, v.team) !== null).map(v => `${teamName(s, v.team)}: ${v.value}`).join('   ')) : null,
      s.bid && teamName(s, s.bid.team) !== null ? h('div', { class: 'sub' }, `Ставка ${teamName(s, s.bid.team)}: ${s.bid.value}`) : null,
      floor ? h('div', { class: 'floor', style: { '--c': floor.color } }, floor.name) : null,
      s.phase === 'open' ? h('div', { class: 'call' }, s.buzzer === false ? 'Очікуємо відповідь команди' : 'Тисніть кнопку!') : s.phase === 'writing' ? h('div', { class: 'sub' }, 'Пишемо відповіді') : s.phase === 'bidding' ? h('div', { class: 'sub' }, 'Ставки') : null,
      s.consult && teamName(s, s.consult.team) !== null ? h('div', { class: 'used' }, `Допомога наставника: ${teamName(s, s.consult.team)}`) : null,
      s.used && s.used.length ? h('div', { class: 'used' }, s.used.filter(u => teamName(s, u.team) !== null).map(u => `${teamName(s, u.team)}: ${abilityTitle(s, u.ability)}`).join(' · ')) : null,
      timer(s.consult || s.timer));
  }
  function logo() { return h('div', { class: 'logo' }, h('i'), h('b', {}, 'BRAINRING')); }
  function abilityTitle(s, id) { const a = ((s.scenario || {}).abilities || []).find(x => x.id === id); return (a && a.title) || id; }
  poll();
})();



[executed on device: zoom-vnic (3b0e1357-0f03-4f96-bf59-9cf94ad820fc)]

Note: you've used 85% of this month's Desktop Commander usage. Visit https://mcp.desktopcommander.app/ to learn more about usage and resets.