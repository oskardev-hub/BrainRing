// BrainRing scenario public screen. Reads only the public projection: the
// controller removes answers before reveal, bids before closing, notes and
// host media. Media files come from this computer's local store (by SHA-256).
'use strict';
(function () {
  const screenEl = document.getElementById('screen');
  let rev = -1, state = null, fetchedAt = 0, timerEl = null, barEl = null, lastOk = 0, lastScores = {}, mediaEntry = null;
  const net = document.getElementById('net');
  // Hide the pointer and the button after a few quiet seconds (projector use).
  let idleTimer = null;
  const wake = () => { document.body.classList.remove('idle'); clearTimeout(idleTimer); idleTimer = setTimeout(() => document.body.classList.add('idle'), 3000); };
  document.addEventListener('mousemove', wake); wake();
  const channel = BR.channel;
  if (channel) channel.onmessage = event => {
    const d = event.data || {};
    if (d.tv) { tvCommand(d.tv); return; }
    if (d.tvAsk) { tvReport(); return; }
    if (d.soundCheck) { soundCheck(); return; }
    if (d.tvStatus || d.sound) return; // another hall window talking to the pult
    if (d.media) mediaChanged();
    poll();
  };
  function mediaChanged() {
    // A restored local file does not change the lamp's team, key or revision.
    // Retry a failed lookup, but never rewind an active presentation.
    if (TV.state === 'missing' || TV.state === 'error' || (TV.state === 'loading' && !TV.node)) tvStop();
    freeMedia(); lastKey = ''; rev = -1;
  }
  const fsButton = document.getElementById('fullscreen');
  const prepareInput = document.getElementById('prepareMedia'), mediaStatus = document.getElementById('mediaStatus');
  prepareInput.addEventListener('change', async () => {
    prepareInput.disabled = true;
    try {
      const result = await prepareMediaFiles(prepareInput.files, text => { mediaStatus.textContent = text; });
      mediaStatus.textContent = `Підготовлено: ${result.added}` + (result.failed.length ? `; помилок: ${result.failed.length}` : '');
      mediaChanged(); poll();
    } finally { prepareInput.disabled = false; prepareInput.value = ''; }
  });
  const fullscreenMode = matchMedia('(display-mode: fullscreen)');
  const updateFullscreen = () => {
    const fillsScreen = window.screen.width > 0 && window.screen.height > 0 &&
      Math.abs(innerWidth - window.screen.width) <= 4 && Math.abs(innerHeight - window.screen.height) <= 4;
    document.body.classList.toggle('fs', !!document.fullscreenElement || fullscreenMode.matches || fillsScreen);
  };
  const hintFullscreen = () => { fsButton.textContent = 'На весь екран · натисніть F11 у браузері'; };
  const toggleFullscreen = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(hintFullscreen);
    else if (document.documentElement.requestFullscreen) document.documentElement.requestFullscreen().catch(hintFullscreen);
    else hintFullscreen();
  };
  fsButton.addEventListener('click', toggleFullscreen);
  // First-run help: move the window to the projector, then one click for full screen.
  try { if (sessionStorage.getItem('br.hall.placed')) document.body.classList.add('placed'); } catch (e) { /* private mode */ }
  const placed = () => { document.body.classList.add('placed'); try { sessionStorage.setItem('br.hall.placed', '1'); } catch (e) { /* private mode */ } };
  document.getElementById('placeGo').addEventListener('click', () => { placed(); toggleFullscreen(); });
  document.getElementById('placeSkip').addEventListener('click', placed);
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
    const started = performance.now();
    let ok = false;
    try {
      const r = await BR.json('GET', 'public' + (rev >= 0 && state ? `?rev=${rev}&boot=${state.boot}` : ''));
      if (r.same) r.status = 204;
      if (r.status === 200) {
        if (!Array.isArray(r.teams) || !Number.isInteger(r.rev)) throw Error('bad public state');
        if (state && state.session && !r.session) { freeMedia(); lastScores = {}; lastKey = ''; }
        if (state && (state.boot !== r.boot || state.session !== r.session)) { freeMedia(); lastScores = {}; lastKey = ''; }
        if (r.mode !== 'arena') r.classic = await classicState();
        state = r; fetchedAt = performance.now(); stale = false;
        // Do not acknowledge an unrendered snapshot: retry it on the next poll.
        try { render(); } catch (error) { rev = -1; lastKey = ''; throw error; }
        rev = r.rev; lastOk = Date.now();
      } else if (r.status === 204 && state) {
        lastOk = Date.now(); stale = false;
        if (state.mode !== 'arena') { const c = await classicState(); if (JSON.stringify(c) !== JSON.stringify(state.classic)) { state.classic = c; fetchedAt = performance.now(); render(); } }
      }
      ok = r.status === 200 || r.status === 204;
    } catch (e) { /* keep the last picture: a short Wi-Fi gap must not blank the projector */ }
    finally {
      polling = false; checkNetwork();
      timeout = setTimeout(poll, pollAgain ? 0 : BR.pollDelay(state?.mode === 'arena' && state, ok, performance.now() - started, true, document.hidden)); pollAgain = false;
    }
  }
  function checkNetwork() {
    const lost = Date.now() - lastOk > 4000;
    net.classList.toggle('on', lost);
    if (lost && !stale) { stale = true; freeMedia(); lastKey = ''; rev = -1; }
  }
  setInterval(checkNetwork, 250);
  // A classic game run from the phone: its phase and timer come from the
  // classic public API, the scores from the engine's projection of the core.
  async function classicState() {
    try {
      const r = await fetch('/arena/api/v2/public', { cache: 'no-store', credentials: 'same-origin' });
      if (!r.ok) return null;
      const c = await r.json();
      return c && c.v === 2 ? { phase: c.phase, q: c.q, left: c.left, total: c.total, team: c.tm ? c.tm - 1 : -1, screen: c.screen, scores: c.scores, live: c.live } : null;
    } catch (e) { return null; }
  }
  function scores(s, opts) {
    const floor = opts && opts.floor;
    const shown = s.teams.filter(t => t.active !== false);
    const best = Math.max(...shown.map(t => t.score));
    return h('div', { class: 'scores' + (shown.length > 8 ? ' compact' : '') }, shown.map(t => {
      const i = s.teams.indexOf(t);
      const before = lastScores[i], delta = before !== undefined ? t.score - before : 0;
      lastScores[i] = t.score;
      return h('div', { class: 'team' + (i === floor ? ' on' : '') + (delta ? ' bump' : '') + (best > 0 && t.score === best ? ' lead' : '') + (t.blocked ? ' blocked' : ''), style: { '--c': t.color } },
        h('b', {}, t.name), h('span', {}, String(t.score)), t.blocked ? h('small', { class: 'lock' }, 'Пропускає питання') : null,
        delta ? h('em', { class: 'delta' + (delta < 0 ? ' neg' : '') }, (delta > 0 ? '+' : '') + delta) : null);
    }));
  }
  function timer(t, small) {
    if (!t || !t.total) { timerEl = barEl = null; return null; }
    timerEl = h('div', { class: 'timer' }, fmt(t.left));
    timerEl.dataset.left = t.left; timerEl.dataset.total = t.total; timerEl.dataset.running = t.running ? '1' : '';
    // SVG ring: circumference of r=45 in a 100x100 box.
    const ns = 'http://www.w3.org/2000/svg', svg = document.createElementNS(ns, 'svg');
    svg.setAttribute('viewBox', '0 0 100 100');
    for (const c of ['track', 'arc']) { const e = document.createElementNS(ns, 'circle'); e.setAttribute('cx', 50); e.setAttribute('cy', 50); e.setAttribute('r', 45); e.setAttribute('class', c); svg.append(e); }
    barEl = svg.lastChild; barEl.setAttribute('stroke-dasharray', '282.7'); barEl.setAttribute('stroke-dashoffset', String(282.7 * (1 - t.left / t.total)));
    return h('div', { class: 'clock' + (small ? ' small' : '') }, svg, timerEl);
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
    const c = s.mode !== 'arena' ? s.classic : null;
    // Re-rendering identical media would restart videos: keep the DOM when nothing visible changed.
    const t = c ? (c.total ? { left: c.left, total: c.total, running: c.phase === 'open' || c.phase === 'answer' } : null) : s.consult || s.timer;
    const consult = s.consult && { ...s.consult, left: undefined };
    const key = JSON.stringify([s.boot, s.session, s.title, s.subtitle, s.logo, s.stage, s.scenario, s.mode, s.view, s.phase, s.question, s.teams, s.cells, s.ranking, s.block, s.team, s.bids, consult, s.technical, s.used, s.bid, s.buzzer, t && t.total, t && t.running, c && [c.phase, c.q, c.team, c.screen, c.scores]]);
    if (key === lastKey) { refreshTimer(t); return; }
    if (s.view !== 'question' || !s.question) freeMedia();
    if (c || s.view !== 'team') tvStop();
    freeScene();
    timerEl = barEl = null;
    const parts = c ? classicView(s, c) : view(s);
    const live = (c ? c.phase : s.phase);
    const floorTeam = (c ? c.phase === 'answer' && c.team : s.phase === 'answer' && s.team);
    const team = floorTeam !== false && floorTeam >= 0 ? s.teams[floorTeam] : null;
    document.body.style.setProperty('--live', team ? team.color : '#ffb224');
    document.body.classList.toggle('live', live === 'open' || live === 'answer');
    screenEl.replaceChildren(...parts.flat().filter(Boolean));
    document.body.dataset.view = s.view || '';
    document.body.classList.toggle('blank', s.view === 'blank');
    lastKey = key;
    refreshTimer(t);
  }
  const isQuick = s => s.title === 'Гра на кнопках';
  function top(s, where) {
    const title = !s.title || isQuick(s) ? 'BrainRing' : s.title;
    return h('div', { class: 'top' }, h('div', { class: 'brand' }, h('i'), h('span', {}, title)), where ? h('div', { class: 'where' }, where) : h('span'));
  }
  function center(cls, ...kids) { return h('div', { class: 'center enter' + (cls ? ' ' + cls : '') }, ...kids); }
  function eyebrow(text) { return h('div', { class: 'eyebrow' }, h('i'), h('span', {}, text), h('i')); }
  function call(text, quiet) { return h('div', { class: 'call' + (quiet ? ' quiet' : '') }, h('div', { class: 'orb' }, h('i'), h('i'), h('i'), h('span', { class: 'core' })), h('b', {}, text)); }
  function floorCard(team, label) { return h('div', { class: 'floor', style: { '--c': team.color } }, h('small', {}, label || 'Відповідає'), h('b', {}, team.name)); }
  function classicView(s, c) {
    const fresh = c.phase === 'reading' && c.q <= 1 && s.teams.every(t => !t.score);
    if (!c.live || c.screen === 'splash' || fresh) return [h('div', { class: 'center enter' }, logo(), h('div', { class: 'sub' }, fresh && c.live ? 'Скоро почнемо' : ''))];
    if (c.screen === 'scores') return [top(s, h('b', {}, 'Рахунок')), center('', ...heading('Турнірна таблиця', 'Рахунок')), scores(s)];
    const team = c.team >= 0 ? s.teams[c.team] : null;
    const where = h('b', {}, `Питання ${c.q}`);
    const timerView = c.total ? timer({ left: c.left, total: c.total, running: true }) : null;
    let main;
    if (c.phase === 'open') main = center('', call('Тисніть!'), timerView);
    else if (c.phase === 'answer' && team) main = center('', floorCard(team), timerView ? timer({ left: c.left, total: c.total, running: true }, true) : null);
    else if (c.phase === 'results') return results(s, s.teams.map((x, i) => i).sort((x, y) => s.teams[y].score - s.teams[x].score));
    else main = center('', h('h1', {}, c.phase === 'resolved' ? 'Наступне питання' : 'Слухаємо питання'));
    return [top(s, where), main, scores(s, { floor: c.phase === 'answer' ? c.team : -1 })];
  }
  function view(s) {
    if (s.mode === 'lamp') return [h('div', { class: 'center enter' }, logo())];
    const sc = s.scenario || { blocks: [], abilities: [] };
    const block = sc.blocks[s.block] || {};
    const where = [block.title && sc.blocks.length > 1 ? h('span', {}, block.title) : null, s.question && !isQuick(s) ? null : s.question ? h('b', {}, `Питання ${s.question.index + 1}`) : null];
    const head = top(s, where);
    switch (s.view) {
      case 'blank': return [];
      case 'logo': return [splash(s)];
      case 'team': return teamScene(s);
      case 'intro': return introScene(s);
      case 'dice': return diceScene(s, head);
      case 'final': return finalScene(s);
      case 'prize': return prizeScene(s);
      case 'pause': return [head, center('', h('div', { class: 'pause' }, s.technical ? 'Технічна пауза' : 'Пауза'), h('div', { class: 'sub' }, s.technical ? 'Зараз продовжимо' : '')), scores(s)];
      case 'scores': return [head, center('', ...heading('Турнірна таблиця', 'Рахунок')), scores(s)];
      case 'results': return results(s, s.ranking || []);
      case 'board': return [head, board(s, block), scores(s)];
      case 'intro': if (s.block === 0 && !block.text && !block.title) return [splash(s)];
        return [head, center('', h('h1', {}, block.title || s.title || ''), block.text ? h('div', { class: 'q' }, block.text) : null), scores(s)];
      case 'question': default: return [head, question(s), scores(s, { floor: s.phase === 'answer' ? s.team : -1 })];
    }
  }
  function results(s, ranking) {
    const rank = ranking.map(i => s.teams[i]).filter(Boolean);
    const podium = [rank[1], rank[0], rank[2]];
    const confetti = h('div', { class: 'confetti', 'aria-hidden': 'true' });
    const colors = rank.slice(0, 3).map(t => t.color).concat(['#ffb224', '#ffd58a', '#f6f2ea']);
    for (let i = 0; i < 90; i++) confetti.append(h('i', { style: { left: (Math.random() * 100) + 'vw', background: colors[i % colors.length], animationDuration: (3.5 + Math.random() * 3.5) + 's', animationDelay: (1.4 + Math.random() * 3) + 's', '--dx': ((Math.random() - .5) * 30) + 'vw', '--r': (Math.random() * 900) + 'deg' } }));
    return [top(s, h('b', {}, 'Підсумки')), center('',
      ...heading('Підсумки гри', rank.length ? 'Переможці' : 'Підсумки'),
      h('div', { class: 'podium' }, podium.map((t, n) => t ? h('div', { class: 'step ' + ['second', 'first', 'third'][n], style: { '--c': t.color } },
        n === 1 ? h('div', { class: 'crown' }, '👑') : null, h('div', { class: 'name' }, t.name), h('div', { class: 'score' }, String(t.score)),
        h('div', { class: 'block' }, String([2, 1, 3][n]))) : h('div', { class: 'step' }))),
      rank.length > 3 ? h('div', { class: 'rest' }, rank.slice(3).map((t, n) => h('span', {}, `${n + 4}. `, h('b', {}, t.name), ` — ${t.score}`))) : null), confetti];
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
      const label = cell && (typeof cell[5] === 'string' && cell[5] ? cell[5] : cell[6] === true ? '?' : String(cell[3]));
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
    const label = [q.title || col, !q.hidePrice && q.price && !isQuick(s) ? h('b', {}, String(q.price)) : null].filter(Boolean);
    const text = q.text || '';
    const t = s.consult || s.timer;
    const hasMedia = q.media && q.media.length;
    const open = s.phase === 'open';
    // Without a question text the stage itself is the message (button-only play).
    if (!text && !hasMedia && !q.clues && !q.answer) {
      return center('', label.length ? h('div', { class: 'cat' }, label) : null,
        floor ? floorCard(floor) : open ? call(s.buzzer === false ? 'Хто відповідає?' : 'Тисніть!', s.buzzer === false) : h('h1', {}, s.phase === 'resolved' ? 'Наступне питання' : s.phase === 'writing' ? 'Пишемо відповіді' : 'Слухаємо питання'),
        t && t.total ? timer(t, !!floor) : null, extras(s));
    }
    const sizeClass = text.length > 260 ? ' xlong' : text.length > 140 ? ' long' : '';
    return h('div', { class: 'center enter q-wrap' + (hasMedia ? ' has-media' : '') },
      label.length ? h('div', { class: 'cat' }, label) : null,
      text ? h('div', { class: 'q-row' }, h('div', { class: 'q' + sizeClass }, text), t && t.total && !floor ? timer(t, true) : null) : (t && t.total && !floor ? timer(t, true) : null),
      q.clues && q.clues.length ? h('ol', { class: 'clues' }, q.clues.map(c => h('li', {}, c))) : null,
      media(q.media),
      q.answer ? h('div', { class: 'answer' }, h('small', {}, 'Відповідь'), q.answer) : null,
      floor ? h('div', { class: 'row-floor' }, floorCard(floor), t && t.total ? timer(t, true) : null) : open ? h('div', { class: 'mini-floor', style: { '--c': '#ffb224' } }, s.buzzer === false ? 'Хто відповідає?' : 'Тисніть кнопки!') : null,
      extras(s));
  }
  function extras(s) {
    const q = s.question || {};
    return [q.values ? h('div', { class: 'sub' }, q.values.filter(v => teamName(s, v.team) !== null).map(v => `${teamName(s, v.team)}: ${v.value}`).join('   ')) : null,
      Array.isArray(s.bids) && s.bids.length ? h('div', { class: 'bids' }, s.bids.filter(b => teamName(s, b.team) !== null).map(b => h('div', { class: 'bid' + (b.ok === true ? ' ok' : b.ok === false ? ' no' : ''), style: { '--c': s.teams[b.team].color } },
        h('b', {}, teamName(s, b.team)), h('span', {}, String(b.value)), b.ok === undefined ? null : h('em', {}, b.ok ? '✓' : '✗')))) : null,
      s.bid && teamName(s, s.bid.team) !== null ? h('div', { class: 'sub' }, `Ставка ${teamName(s, s.bid.team)}: ${s.bid.value}`) : null,
      s.phase === 'writing' ? h('div', { class: 'sub' }, 'Пишемо відповіді') : s.phase === 'bidding' ? h('div', { class: 'sub' }, 'Ставки') : null,
      s.consult && teamName(s, s.consult.team) !== null ? h('div', { class: 'used' }, `Допомога наставника: ${teamName(s, s.consult.team)}`) : null,
      s.used && s.used.length ? h('div', { class: 'used' }, s.used.filter(u => teamName(s, u.team) !== null).map(u => `${teamName(s, u.team)}: ${abilityTitle(s, u.ability)}`).join(' · ')) : null].filter(Boolean);
  }
  function logo() { return h('div', { class: 'logo' }, h('i'), h('b', {}, 'Brain', h('em', {}, 'Ring'))); }
  // Head of a scene: a big title with a gold eyebrow above it.
  function heading(kicker, title) { return [kicker ? eyebrow(kicker) : null, h('h1', {}, title)]; }
  // ---- show scenes (team presentation, intro video, dice, final, prizes)
  let sceneUrls = [];
  function freeScene() {
    for (const v of screenEl.querySelectorAll('.pic video')) { v.pause(); v.removeAttribute('src'); v.load(); }
    for (const u of sceneUrls) URL.revokeObjectURL(u);
    sceneUrls = [];
  }
  // A picture/video from this device's media store; `fallback` shows while missing.
  function pic(m, cls, fallback) {
    const box = h('div', { class: 'pic ' + (cls || '') }, fallback || null);
    const list = (Array.isArray(m) ? m : [m]).filter(Boolean);
    if (!list.length || stale) return box;
    const urls = sceneUrls;
    (async () => { for (const x of list) { const u = await Media.url(x).catch(() => null); if (u) { m = x; return u; } } return null; })().then(u => {
      if (!u) return;
      // IndexedDB can finish after the host has already left this scene.
      if (urls !== sceneUrls || !box.isConnected) { URL.revokeObjectURL(u); return; }
      urls.push(u);
      const node = m.type === 'video' ? h('video', { src: u, autoplay: '', playsinline: '', muted: cls === 'bg' ? '' : null, loop: cls === 'bg' ? '' : null }) : h('img', { src: u, alt: m.alt || '' });
      node.addEventListener('error', () => {
        if (urls !== sceneUrls) return;
        box.replaceChildren(...(fallback ? [fallback] : [])); box.classList.remove('ready');
      }, { once: true });
      box.replaceChildren(node); box.classList.add('ready');
      if (m.type === 'video') node.play().catch(error => {
        if (urls === sceneUrls && box.isConnected && error.name === 'NotAllowedError') {
          node.muted = true; node.play().catch(() => {});
        }
      });
    }).catch(() => {});
    return box;
  }
  function initials(name) { return String(name || '?').split(/\s+/).filter(Boolean).slice(0, 2).map(w => [...w][0]).join('').toUpperCase(); }
  function splash(s) {
    const custom = s.logo && !isQuick(s);
    return h('div', { class: 'center enter splash' }, custom ? pic(s.logo, 'brand-logo', logo()) : logo(),
      s.title && !isQuick(s) ? h('h1', { class: 'splash-title' }, s.title) : null,
      s.subtitle && !isQuick(s) ? eyebrow(s.subtitle) : null);
  }
  function person(p, cls, caption) {
    return h('div', { class: 'person ' + (cls || '') }, pic(p.photo, 'face', h('span', { class: 'initials' }, initials(p.name))), caption ? h('small', {}, caption) : null, p.name ? h('b', {}, p.name) : null);
  }
  function teamScene(s) {
    const t = (s.stage && s.stage.team) || {};
    const members = t.members || [];
    const scene = h('div', { class: 'team-scene enter', style: { '--c': t.color || '#ffb224' } });
    const video = tvAttach(s, t, scene);
    scene.append(...[video,
      h('div', { class: 'team-hero' }, pic(t.photo, 'hero', h('div', { class: 'hero-mark' }, initials(t.name))),
        h('div', { class: 'team-title' }, h('small', {}, 'Команда'), h('h1', {}, t.name || ''), t.captain ? h('div', { class: 'sub' }, 'Капітан: ', h('b', {}, t.captain)) : null)),
      members.length || t.mentor ? h('div', { class: 'members' + (members.length > 8 ? ' many' : '') },
        members.map(m => person(m)), t.mentor ? person(t.mentor, 'mentor', 'Наставник') : null) : null].filter(Boolean));
    return [top(s, h('b', {}, 'Знайомтеся')), scene];
  }
  // ---- team videos. They play only on this computer (never through the lamp);
  // the pult steers them over BroadcastChannel and sees their state. One video
  // element lives across re-renders (a score change or a Wi‑Fi gap must not
  // restart it). Position survives closing the hall window (localStorage), so a
  // reopened hall continues the same video. Any failure shows the team photo.
  const TV = { key: '', wrap: null, node: null, url: '', team: -1, session: 0, state: 'none', reason: '', name: '', scene: null, sent: 0 };
  function tvSaved() { try { return JSON.parse(localStorage.getItem('br.tv') || 'null'); } catch (e) { return null; } }
  function tvRemember() {
    const v = TV.node;
    if (!TV.key || (!v && TV.state !== 'skipped') || v?.error || TV.state === 'error' || TV.state === 'loading') return;
    try { localStorage.setItem('br.tv', JSON.stringify({ key: TV.key, time: v ? v.currentTime : 0, paused: !v || v.paused, done: TV.state === 'ended' || TV.state === 'skipped', at: Date.now() })); } catch (e) { /* private mode */ }
  }
  function tvReport() {
    if (!channel) return;
    const v = TV.node;
    channel.postMessage({ tvStatus: { session: TV.session, team: TV.team, state: TV.state, reason: TV.reason, name: TV.name,
      time: v ? v.currentTime : 0, duration: v && isFinite(v.duration) ? v.duration : 0, muted: !!(v && v.muted) } });
  }
  function tvSet(state, reason) {
    TV.state = state; TV.reason = reason || '';
    if (['paused', 'ended', 'skipped', 'error'].includes(state)) soundGate(false);
    if (TV.scene) TV.scene.classList.toggle('has-video', ['loading', 'playing', 'paused'].includes(state));
    tvRemember(); tvReport();
  }
  function tvStop() {
    const v = TV.node;
    if (v) { v.pause(); v.removeAttribute('src'); v.load(); }
    if (TV.url) URL.revokeObjectURL(TV.url);
    Object.assign(TV, { key: '', wrap: null, node: null, url: '', state: 'none', reason: '', name: '', scene: null });
    soundGate(false);
  }
  function tvAttach(s, t, scene) {
    const m = t.video && t.video.type === 'video' ? t.video : null;
    const team = Number.isInteger(t.index) ? t.index : -1;
    const key = m ? [s.boot, s.session, team, m.sha256 || m.src].join(':') : '';
    if (key !== TV.key) tvStop();
    TV.team = team; TV.session = s.session; TV.scene = scene;
    if (!m) { tvSet('none'); return null; }
    TV.name = Media.filename(m.src) || 'відео';
    if (TV.wrap) { tvSet(TV.state, TV.reason); return TV.wrap; }
    const wrap = TV.wrap = h('div', { class: 'team-video' });
    TV.key = key; TV.command = null; tvSet('loading');
    Media.url(m).then(u => {
      if (TV.wrap !== wrap) { if (u) URL.revokeObjectURL(u); return; }
      if (!u) { tvSet('missing'); return; }
      TV.url = u;
      const v = TV.node = h('video', { playsinline: '', preload: 'auto' });
      v.addEventListener('playing', () => { if (TV.node === v && !v.paused) tvSet('playing'); });
      v.addEventListener('pause', () => { if (TV.node === v && v.paused && !v.error && !v.ended && TV.state !== 'skipped') tvSet('paused'); });
      v.addEventListener('ended', () => { if (TV.node === v && v.ended) tvSet('ended'); });
      v.addEventListener('error', () => { if (TV.node !== v) return; const code = v.error ? v.error.code : 0; tvSet('error', code === 4 ? 'format' : code === 3 ? 'decode' : 'file'); });
      v.addEventListener('loadedmetadata', () => { if (TV.node === v) tvReport(); });
      v.addEventListener('timeupdate', () => { const now = Date.now(); if (TV.node === v && now - TV.sent > 900) { TV.sent = now; tvRemember(); tvReport(); } });
      v.src = u; wrap.append(v);
      // The latest host action takes precedence over autoplay and saved position,
      // including a skip received while IndexedDB was still reading this clip.
      if (TV.command) { tvCommand(TV.command); return; }
      // A reopened hall continues where the same video was; a new game or team starts fresh.
      const saved = tvSaved();
      if (saved && saved.key === key) {
        if (saved.done) { tvSet('ended'); return; }
        const at = saved.time + (saved.paused ? 0 : (Date.now() - saved.at) / 1000);
        v.addEventListener('loadedmetadata', () => {
          if (TV.node !== v || TV.command || TV.state !== 'loading') return;
          if (isFinite(v.duration) && at >= v.duration) { tvSet('ended'); return; }
          v.currentTime = Math.max(0, at);
          if (saved.paused) tvSet('paused'); else tvPlay();
        }, { once: true });
      } else tvPlay();
    }).catch(() => { if (TV.wrap === wrap) tvSet('missing'); });
    return wrap;
  }
  function tvPlay() {
    const v = TV.node; if (!v) return;
    v.muted = false;
    v.play().then(() => { if (TV.node === v) soundGate(false); }).catch(error => {
      if (TV.node !== v || TV.state === 'skipped' || error && error.name === 'AbortError') return;
      if (error && error.name === 'NotAllowedError') {
        // The browser wants one click on this window before sound: play muted, ask for the click.
        v.muted = true; v.play().catch(() => {}); soundGate(true); tvReport();
      } else if (!v.error) tvSet('error', 'play');
    });
  }
  function tvCommand(c) {
    const v = TV.node;
    if (!TV.wrap || c.session !== TV.session || c.team !== TV.team ||
        !['skip', 'restart', 'play', 'pause'].includes(c.cmd) ||
        TV.state === 'missing' || TV.state === 'error') { tvReport(); return; }
    TV.command = c;
    if (!v) { tvSet(c.cmd === 'skip' ? 'skipped' : c.cmd === 'pause' ? 'paused' : 'loading'); return; }
    if (c.cmd === 'pause') { if (v.paused) tvSet('paused'); else v.pause(); }
    else if (c.cmd === 'play') { if (TV.state === 'ended' || TV.state === 'skipped') v.currentTime = 0; tvSet('loading'); tvPlay(); }
    else if (c.cmd === 'restart') { v.currentTime = 0; if (v.paused) tvSet('loading'); tvPlay(); }
    else if (c.cmd === 'skip') { TV.state = 'skipped'; v.pause(); tvSet('skipped'); }
  }
  // One click on the hall window (or its full-screen button) lets the browser play sound.
  let gate = null, audio = null;
  function soundGate(on) {
    if (!on) { if (gate) gate.remove(); gate = null; return; }
    if (gate) return;
    gate = h('button', { class: 'sound-gate', type: 'button' }, '🔊 Натисніть тут, щоб увімкнути звук');
    document.body.append(gate);
  }
  document.addEventListener('pointerdown', () => {
    if (gate) { soundGate(false); if (TV.node && TV.node.muted && !TV.node.paused) { TV.node.muted = false; tvReport(); } }
  }, true);
  function soundCheck() {
    const allowed = !navigator.userActivation || navigator.userActivation.hasBeenActive;
    const C = window.AudioContext || window.webkitAudioContext;
    if (!allowed || !C) { soundGate(true); if (channel) channel.postMessage({ sound: 'blocked' }); return; }
    try {
      audio = audio || new C();
      const go = () => {
        const o = audio.createOscillator(), g = audio.createGain(), t0 = audio.currentTime;
        o.frequency.value = 660; g.gain.setValueAtTime(0.0001, t0); g.gain.exponentialRampToValueAtTime(0.3, t0 + 0.05); g.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.8);
        o.connect(g).connect(audio.destination); o.start(t0); o.stop(t0 + 0.85);
        if (channel) channel.postMessage({ sound: 'ok' });
      };
      if (audio.state === 'running') go(); else audio.resume().then(go).catch(() => { soundGate(true); if (channel) channel.postMessage({ sound: 'blocked' }); });
    } catch (e) { if (channel) channel.postMessage({ sound: 'blocked' }); }
  }
  addEventListener('pagehide', () => { tvRemember(); });
  setInterval(() => { if (TV.scene && TV.scene.isConnected) tvReport(); }, 1500); // the pult knows the hall is there, also while paused
  function introScene(s) {
    const m = s.stage && s.stage.intro;
    if (!m) return [splash(s)];
    return [h('div', { class: 'intro-scene' }, pic(m, 'full', splash(s)))];
  }
  const PIPS = { 1: [4], 2: [0, 8], 3: [0, 4, 8], 4: [0, 2, 6, 8], 5: [0, 2, 4, 6, 8], 6: [0, 2, 3, 5, 6, 8] };
  function die(value, sides, i) {
    const face = h('div', { class: 'die', style: { animationDelay: (i * 0.12) + 's' } });
    if (sides === 6 && PIPS[value]) { for (let k = 0; k < 9; k++) face.append(h('i', { class: PIPS[value].includes(k) ? 'pip' : '' })); }
    else face.append(h('b', {}, String(value)));
    return face;
  }
  function diceScene(s, head) {
    const d = (s.stage && s.stage.dice) || { values: [], sides: 6 };
    const values = d.values || [];
    const sum = values.reduce((a, b) => a + b, 0);
    return [head, center('dice-scene', h('div', { class: 'dice' }, values.map((v, i) => die(v, d.sides, i))),
      values.length > 1 ? h('div', { class: 'dice-sum' }, 'Разом: ', h('b', {}, String(sum))) : null), scores(s)];
  }
  function finalScene(s) {
    const f = (s.stage && s.stage.final) || { ranking: [], shown: 0, total: 0 };
    const rows = (f.ranking || []).filter(r => s.teams[r.team]);
    const hiddenCount = Math.max(0, (f.total || 0) - (f.shown || 0));
    const top1 = rows.length && hiddenCount === 0 ? rows.filter(r => r.place === 1) : [];
    const confetti = top1.length ? confettiLayer(top1.map(r => s.teams[r.team].color)) : null;
    return [top(s, h('b', {}, f.title || 'Фінал')), center('final-scene',
      eyebrow('Фінал'), h('h1', {}, f.title || 'Переможці'),
      h('div', { class: 'final-list' },
        hiddenCount ? Array.from({ length: Math.min(hiddenCount, 3) }, (_, i) => h('div', { class: 'final-row hidden' }, h('span', { class: 'place' }, '?'), h('b', {}, '· · ·'))).reverse() : null,
        rows.map((r, i) => { const t = s.teams[r.team]; return h('div', { class: 'final-row p' + Math.min(r.place, 4) + (r.place === 1 ? ' first' : '') + (i === 0 ? ' fresh' : ''), style: { '--c': t.color } },
          h('span', { class: 'place' }, String(r.place)), h('b', {}, t.name), r.prize ? h('em', {}, r.prize) : h('span'), h('span', { class: 'pts' }, String(r.score))); }))), confetti];
  }
  function prizeScene(s) {
    const list = (s.stage && s.stage.prizes) || [];
    return [top(s, h('b', {}, 'Призи')), center('prize-scene', ...heading('Нагородження', list.length === 1 ? `${list[0].place} місце` : 'Призи'),
      h('div', { class: 'prizes' + (list.length === 1 ? ' one' : '') }, list.map(p => h('div', { class: 'prize' },
        pic(p.image, 'prize-img', h('span', { class: 'initials' }, '🏆')), h('small', {}, `${p.place} місце`), p.title ? h('b', {}, p.title) : null))))];
  }
  function confettiLayer(base) {
    const confetti = h('div', { class: 'confetti', 'aria-hidden': 'true' });
    const colors = base.concat(['#ffb224', '#ffd58a', '#f6f2ea']);
    for (let i = 0; i < 90; i++) confetti.append(h('i', { style: { left: (Math.random() * 100) + 'vw', background: colors[i % colors.length], animationDuration: (3.5 + Math.random() * 3.5) + 's', animationDelay: (0.6 + Math.random() * 3) + 's', '--dx': ((Math.random() - .5) * 30) + 'vw', '--r': (Math.random() * 900) + 'deg' } }));
    return confetti;
  }
  function abilityTitle(s, id) { const a = ((s.scenario || {}).abilities || []).find(x => x.id === id); return (a && a.title) || id; }
  poll();
})();
