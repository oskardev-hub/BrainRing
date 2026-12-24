// BrainRing scenario public screen. Reads only the public projection: the
// controller removes answers before reveal, bids before closing, notes and
// host media. Media files come from this computer's local store (by SHA-256).
'use strict';
(function () {
  const screenEl = document.getElementById('screen');
  let rev = -1, state = null, fetchedAt = 0, timerEl = null, barEl = null, lastOk = Date.now(), lastScores = {}, mediaEntry = null;
  const net = document.getElementById('net');
  // Hide the pointer and the button after a few quiet seconds (projector use).
  let idleTimer = null, introHold = null;
  const wake = () => { document.body.classList.remove('idle'); clearTimeout(idleTimer); idleTimer = setTimeout(() => document.body.classList.add('idle'), 3000); };
  for (const event of ['mousemove', 'pointerdown', 'focusin']) document.addEventListener(event, wake);
  wake();
  const channel = BR.channel;
  if (channel) channel.onmessage = event => {
    const d = event.data || {};
    if (d.hallRev && d.hallRev === rev) return;
    if (d.tv) { tvCommand(d.tv); return; }
    if (d.tvAsk) { tvReport(); return; }
    if (d.soundCheck) { soundCheck(); return; }
    if (d.tvStatus || d.sound || d.questionVideoError) return; // another hall window talking to the pult
    if (d.media) mediaChanged();
    poll();
  };
  function mediaChanged() {
    // A restored local file does not change the lamp's team, key or revision.
    // Retry a failed lookup, but never rewind an active presentation.
    // A public-only import changes storage, not the show cue. Detaching
    // a good video to redraw the same scene restarts or pauses playback.
    if (document.querySelector('#screen .intro-scene video') || TV.node && TV.state !== 'error' ||
        mediaEntry?.node.querySelector('audio,video') ||
        (mediaEntry?.node.querySelector('img') && !mediaEntry.node.querySelector('.sub'))) return;
    if (TV.state === 'missing' || TV.state === 'error' || (TV.state === 'loading' && !TV.node)) tvStop();
    freeMedia(); lastKey = ''; rev = -1;
  }
  const fsButton = document.getElementById('fullscreen');
  const prepareInput = document.getElementById('prepareMedia'), mediaStatus = document.getElementById('mediaStatus');
  prepareInput.addEventListener('change', async () => {
    prepareInput.disabled = true;
    try {
      const result = await prepareMediaFiles(prepareInput.files, text => { mediaStatus.textContent = text; }, true);
      mediaStatus.textContent = `Підготовлено: ${result.added}` + (result.failed.length ? `; помилок: ${result.failed.length}` : '');
      if (result.added) { mediaChanged(); poll(); }
      else mediaStatus.textContent = result.failed.length ? mediaStatus.textContent + '. Перевірте ZIP або додайте файли окремо.' :
        'У цьому файлі немає медіа для залу.';
    } catch (error) { mediaStatus.textContent = 'Не вдалося додати медіа. Перевірте файл і спробуйте ще раз.'; }
    finally { prepareInput.disabled = false; prepareInput.value = ''; wake(); }
  });
  const fullscreenMode = matchMedia('(display-mode: fullscreen)');
  const place = document.getElementById('place');
  const placementOpen = () => !document.body.classList.contains('placed') && !document.body.classList.contains('fs');
  const syncPlacement = () => {
    const open = placementOpen();
    fsButton.inert = open;
    // One accessible picker before and after placement. Its live status and
    // in-flight import survive fullscreen changes without a second copy.
    const picker = prepareInput.parentNode;
    const target = open ? document.getElementById('placeFiles') : document.body;
    if (picker && picker.parentNode !== target) target.append(picker);
    if (open && !place.contains?.(document.activeElement)) document.getElementById('placeGo').focus?.({ preventScroll: true });
  };
  const updateFullscreen = () => {
    const fillsScreen = window.screen.width > 0 && window.screen.height > 0 &&
      Math.abs(innerWidth - window.screen.width) <= 4 && Math.abs(innerHeight - window.screen.height) <= 4;
    document.body.classList.toggle('fs', !!document.fullscreenElement || fullscreenMode.matches || fillsScreen);
    syncPlacement();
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
  const placed = () => { document.body.classList.add('placed'); syncPlacement(); try { sessionStorage.setItem('br.hall.placed', '1'); } catch (e) { /* private mode */ } };
  document.getElementById('placeGo').addEventListener('click', () => { placed(); toggleFullscreen(); });
  document.getElementById('placeSkip').addEventListener('click', placed);
  document.addEventListener('keydown', event => {
    if (placementOpen() && event.key === 'Tab') {
      const controls = [...place.querySelectorAll('select,input,button')].filter(c => !c.disabled);
      const at = controls.indexOf(document.activeElement);
      if (controls.length) { event.preventDefault(); controls[(at + (event.shiftKey ? -1 : 1) + controls.length) % controls.length].focus(); }
      return;
    }
    if (placementOpen() && event.key === 'Escape') { placed(); return; }
    if (event.defaultPrevented || event.repeat || event.altKey || event.ctrlKey || event.metaKey ||
        event.target.closest?.('input,textarea,select,[contenteditable]')) return;
    if (!placementOpen() && (event.key === 'PageDown' || event.key === 'PageUp')) {
      const box = document.querySelector('#screen .q-wrap.paged');
      if (box) {
        event.preventDefault();
        box.scrollTop += (event.key === 'PageDown' ? 1 : -1) * box.clientHeight * .88;
        return;
      }
    }
    if (event.code === 'KeyF' || event.key.toLowerCase() === 'f') {
      event.preventDefault();
      placed();
      toggleFullscreen();
    } else if (event.key === 'Escape') placed();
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
  const freshMs = 4000;
  let timeout = null, polling = false, pollAgain = false, stale = true;
  async function poll() {
    clearTimeout(timeout);
    if (polling) { pollAgain = true; return; }
    polling = true;
    const started = performance.now();
    let ok = false;
    try {
      const known = !stale && rev > 0 && state ? `?rev=${rev}&boot=${state.boot}${StageLight.query()}` : '';
      const r = await BR.json('GET', 'public' + known);
      if (r.status !== 200 && r.status !== 204) return;
      const same = r.status === 204 || r.same === true;
      if (same && (!known || rev < 0 || r.rev !== undefined && r.rev !== rev || r.boot !== undefined && r.boot !== state.boot)) {
        rev = -1; return;
      }
      // Older lamps explicitly suppress the projection of another game without
      // sending a revision. Do not fetch classic scores in that mode.
      if (!same && r.mode === 'lamp' && r.view === 'logo' && r.teams?.length === 0 && r.rev === undefined) {
        r.quiet = true; r.rev = 0;
      }
      if (!same && (!Array.isArray(r.teams) || !Number.isInteger(r.rev) || r.rev < 0 ||
          !r.quiet && state && r.boot === state.boot && r.rev < state.rev ||
          !['arena', 'lamp', 'classic'].includes(r.mode))) return;
      const next = same ? state : r;
      const classic = next.mode !== 'arena' && !next.quiet ? await classicState() : null;
      // ScenarioRuntime and OperatorWeb issue independent boot IDs. Compare
      // only within one API, never v2.boot against the scenario snapshot.
      // A mode change between requests, or a v2 restart during a v1 poll,
      // invalidates the pair; fetch both projections from scratch.
      if (classic && (classic.scenariosActive || !stale && state?.boot === next.boot &&
          state?.classic?.boot != null && classic.boot != null && state.classic.boot !== classic.boot)) {
        lastOk = 0; rev = -1; return;
      }
      // A reply from before a disconnect can contain the previous question
      // or even a previously revealed answer. Require a fresh full snapshot.
      if (performance.now() - started >= freshMs || known && (stale || rev < 0)) return;
      // Half the round trip is the best guess of when the lamp read its clock.
      StageLight.update(same ? undefined : next.light, r.px, (started + performance.now()) / 2);
      if (!same || classic && JSON.stringify(classic) !== JSON.stringify(state.classic)) {
        if (state && (state.boot !== next.boot || state.session !== next.session || state.mode !== next.mode)) {
          introHold = null;
          freeMedia(); lastScores = {}; lastKey = '';
        } else if (next.mode === 'arena' && next.view === 'pause' && showCueId(state?.stage)) {
          // The lamp withholds the clip while the game is paused. Hold only
          // a real cue from the same session, not an arbitrary old picture.
          rememberIntro(state);
          if (state.view === 'team') tvRemember(true);
        }
        if (!stale && !same) lampChange(state, next);
        state = classic ? { ...next, classic, teams: classic.teams } : next;
        // The lamp read its clock in the middle of the trip. Counting from there keeps
        // the hall, the pult and the lamp's own signal on the same second.
        fetchedAt = classic ? performance.now() : (started + performance.now()) / 2; stale = false;
        // Do not acknowledge an unrendered snapshot: retry it on the next poll.
        try { render(); } catch (error) { rev = -1; lastKey = ''; throw error; }
        rev = next.rev;
      }
      lastOk = Date.now(); ok = true;
      followLight();
    } catch (e) { /* keep the last picture through a short Wi-Fi gap */ }
    finally {
      polling = false; checkNetwork();
      const elapsed = performance.now() - started;
      let delay = BR.pollDelay(state?.mode === 'arena' && state, ok, elapsed, true, document.hidden);
      if (ok && !document.hidden && elapsed < 100 && state?.mode === 'arena' && !state.technical)
        delay = Math.min(delay, Math.max(160, Math.ceil(elapsed * 2)));
      timeout = setTimeout(poll, pollAgain ? 0 : delay); pollAgain = false;
    }
  }
  function checkNetwork() {
    const lost = Date.now() - lastOk >= freshMs;
    net.classList.toggle('on', lost);
    net.setAttribute('aria-hidden', String(!lost));
    if (lost && !stale) {
      stale = true; rev = -1; lastKey = '';
      followLight();
      rememberIntro(state);
      tvRemember(true); tvStop(); freeScene(); freeMedia();
      timerEl = barEl = null;
      document.body.classList.remove('live');
      // Blackout is a deliberate cue. Keep it dark until the lamp
      // confirms another scene, rather than projecting a bright logo.
      if (document.body.classList.contains('blank')) screenEl.replaceChildren();
      else screenEl.replaceChildren(center('', 'Зв’язок із лампою втрачено'));
    }
  }
  setInterval(checkNetwork, 250);
  // Only the classic public API can decide which teams and scores may be
  // shown. Never merge a possibly private roster from a second projection.
  async function classicState() {
    const controller = new AbortController(), timeout = setTimeout(() => controller.abort(), 3000);
    try {
      const r = await fetch('/arena/api/v2/public', { cache: 'no-store', credentials: 'same-origin', signal: controller.signal });
      if (!r.ok) throw Error('classic unavailable');
      const c = await r.json();
      if (!c || c.v !== 2) throw Error('bad classic state');
      const live = c.live === true, scores = live && c.scores === true;
      const teams = live && Array.isArray(c.teams) ? c.teams.filter(t => t && Number.isInteger(t.i)).map(t => ({
        i: t.i, name: t.name, color: t.color, score: scores ? t.score : undefined
      })) : [];
      const phase = { answering: 'answer', result: 'resolved', final: 'results' }[c.phase] || c.phase;
      return { boot: c.boot, scenariosActive: c.scenariosActive, phase, q: c.q, left: c.left, total: c.total,
        team: teams.findIndex(t => t.i === c.tm), screen: c.screen, scores, live, teams };
    } finally { clearTimeout(timeout); }
  }
  function visibleTeams(s) {
    // Never manufacture a zero, place or delta for hidden totals. The lamp
    // may withhold all of them, or just some during the award ceremony.
    return s.teams.filter(t => t.active !== false && Number.isFinite(t.score));
  }
  function hasQuestionContent(q) {
    return !!(q && !q.sealed && (q.text || q.media?.length || q.clues?.length || q.answer));
  }
  // The room asks one thing after a verdict: who took it, and how much. The
  // lamp clears the player on a resolved question, so remember who answered.
  let answered = null;
  function award(s, floor) {
    const key = [s.boot, s.session, s.question?.index].join(':'), phase = s.question?.phase ?? s.phase;
    if (floor >= 0 && Number.isFinite(s.teams[floor]?.score)) { answered = { key, team: floor, score: s.teams[floor].score }; return null; }
    if (answered && (answered.key !== key || phase !== 'resolved')) answered = null;
    const gain = answered ? s.teams[answered.team]?.score - answered.score : 0;
    return gain > 0 ? { team: answered.team, gain } : null;
  }
  function scores(s, opts) {
    const floor = opts && opts.floor;
    const won = award(s, Number.isInteger(floor) ? floor : -1);
    const shown = visibleTeams(s);
    if (!shown.length) return null;
    // Rank only a complete public field. A tied score is not a sole lead.
    const best = Math.max(...shown.map(t => t.score));
    const leader = shown.length > 1 && shown.length === s.teams.filter(t => t.active !== false).length &&
      shown.filter(t => t.score === best).length === 1 ? shown.find(t => t.score === best) : null;
    const rows = shown.length <= 5 ? 1 : Math.max(2, Math.ceil(shown.length / 8));
    const columns = Math.ceil(shown.length / rows);
    return h('div', { class: 'scores' + (shown.length > 5 ? ' compact' : ''), style: { '--cols': columns } }, shown.map(t => {
      const i = s.teams.indexOf(t);
      const id = t.i ?? i;
      const before = lastScores[id], delta = before !== undefined ? t.score - before : 0;
      lastScores[id] = t.score;
      const live = i === floor, timeUp = !!opts?.timeUp, winner = won?.team === i;
      return h('div', { class: 'team' + (live ? ' on floor' : '') + (winner ? ' won' : '') + (delta ? ' bump' : '') + (leader === t ? ' lead' : '') + (t.blocked ? ' blocked' : ''), style: { '--c': t.color } },
        h('b', {}, t.name), points(t.score),
        live ? h('small', { class: 'role', role: 'status',
          'aria-label': (timeUp ? 'Час вийшов: ' + t.name : t.name + ' відповідає') + (leader === t ? ', лідер' : '') },
          timeUp ? 'Час вийшов' : 'Відповідає') :
          winner ? h('small', { class: 'role', role: 'status', 'aria-label': `${t.name}: плюс ${won.gain}` }, 'Вірно +' + won.gain) :
          t.blocked ? h('small', { class: 'lock' }, shown.length > 5 ? 'Пропуск' : 'Пропускає питання') :
          shown.length <= 5 && leader === t ? h('small', { class: 'role' }, 'Лідер') : null,
        delta && !winner ? h('em', { class: 'delta' + (delta < 0 ? ' neg' : '') }, (delta > 0 ? '+' : '') + delta) : null);
    }));
  }
  function points(score, cls = '') {
    const n = String(score);
    return h('span', { class: cls + (n.length > 5 ? ' wide' : '') }, n);
  }
  function standings(s) {
    const shown = visibleTeams(s);
    const head = top(s, h('b', {}, 'Рахунок'));
    if (!shown.length || shown.length !== s.teams.filter(t => t.active !== false).length)
      return [center('score-hold', logo(), h('div', { class: 'sub' }, 'Рахунок приховано'))];
    if (shown.length === 1) return [head, center('solo', floorCard(shown[0], 'Команда'), h('h1', {}, String(shown[0].score)))];
    const rank = rankedTeams(shown);
    // Leave room for two-line Ukrainian names; at 32 teams a fourth
    // column would cut off distinguishing words and numbers.
    const cols = Math.min(3, Math.ceil(rank.length / 8));
    const rows = Math.ceil(rank.length / cols);
    return [head, center('standings',
      h('h1', {}, 'Турнірна таблиця'),
      h('div', { class: 'rank-table' + (cols > 1 ? ' many' : ''), role: 'list',
        style: { '--rows': rows, '--cols': cols, '--size': Math.min(6.4, 33 / rows) + 'vh' } },
        rank.map(t => h('div', { class: 'rank-row' + (t.place === 1 && rank[rank.length - 1].place !== 1 ? ' leading' : ''),
          role: 'listitem', style: { '--c': t.color } },
          h('span', { class: 'rank-place', 'aria-label': 'Місце ' + t.place }, t.place),
          h('b', { class: t.name.length > 20 ? 'long-name' : '' }, t.name), points(t.score, 'rank-score')))))];
  }
  function timer(t, small, linear = false) {
    if (!t || !t.total) { timerEl = barEl = null; return null; }
    timerEl = h('div', { class: 'timer' }, fmt(t.left));
    timerEl.dataset.left = t.left; timerEl.dataset.total = t.total; timerEl.dataset.running = t.running ? '1' : '';
    if (linear) {
      barEl = null;
      timerEl.setAttribute('role', 'timer');
      const label = fmt(t.left);
      timerEl.classList.toggle('minutes', label.includes(':'));
      timerEl.style.setProperty('--digits', String(label.length));
      return h('div', { class:'clock linear' }, timerEl);
    }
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
    if (state?.tickSteps && state.phase === 'open' && state.view === 'question' &&
        !state.consult && timerEl.dataset.running && left > 0 && Date.now()-lastOk < 1500 &&
        performance.now() >= nextTick && !document.hidden) {
      nextTick = performance.now() + (left <= 2000 ? 180 : 210 + 990 * left / total);
      soundCheck(state.tickSteps);
    }
    const text = fmt(left);
    if (timerEl.textContent !== text) timerEl.textContent = text;
    timerEl.classList.toggle('minutes', text.includes(':'));
    const clock = timerEl.parentNode;
    clock.classList.toggle('low', left < 5000);
    if (total > 0 && clock.classList.contains('linear')) {
      timerEl.style.setProperty('--digits', String(text.length));
    }
    // Keep the team's identity on expiry. Only the host, not this clock, decides the verdict.
    const line = clock.parentNode;
    if (line?.classList.contains('question-cue')) line.classList.toggle('expired', left === 0);
    if (barEl && total > 0) barEl.setAttribute('stroke-dashoffset', String(282.7 * (1 - left / total)));
  }
  function refreshTimer(t) {
    if (!timerEl || !t || !t.total) return;
    timerEl.dataset.left = t.left; timerEl.dataset.total = t.total; timerEl.dataset.running = t.running ? '1' : '';
    updateTimer();
  }
  let nextTick = 0;
  setInterval(updateTimer, 100);
  function freeMedia() {
    if (!mediaEntry) return;
    mediaEntry.active = false;
    if (mediaEntry.node.querySelector('video')) soundGate(false);
    for (const m of mediaEntry.node.querySelectorAll('video,audio')) { m.pause(); m.removeAttribute('src'); m.load(); }
    for (const u of mediaEntry.urls) URL.revokeObjectURL(u);
    mediaEntry.node.replaceChildren(); mediaEntry = null;
  }
  // A question gains content during play: an answer, a team, a photo after
  // decoding. Preserve the normal large typography until it actually collides
  // with the score rail. Very long questions stay scrollable at a legible size.
  function fitQuestion() {
    const box = document.querySelector('#screen .q-wrap');
    if (!box) return;
    const over = () => box.scrollHeight > box.clientHeight + 1;
    const top = box.scrollTop;
    box.classList.remove('paged', 'dense', 'compact');
    if (over()) box.classList.add('compact');
    if (over()) box.classList.add('dense');
    if (box.classList.toggle('paged', over())) {
      box.tabIndex = 0;
      box.setAttribute('aria-label', 'Питання. Гортайте клавішами Page Up та Page Down.');
      box.scrollTop = top;
    } else {
      box.removeAttribute('tabindex'); box.removeAttribute('aria-label');
    }
  }
  addEventListener('resize', fitQuestion);
  for (const name of ['load', 'error', 'loadedmetadata']) screenEl.addEventListener(name, fitQuestion, true);
  // A question can be the first clip in the show. Do not treat a playable
  // soundtrack as a picture, or let native controls unmute it before a frame.
  function questionVideo(entry, placeholder, url) {
    const v = h('video', { class: 'frame-probe', preload: 'auto', playsinline: '' });
    const current = () => entry.active && v.parentNode === entry.node;
    const play = h('button', { class: 'play-media', type: 'button' }, 'Відтворити відео');
    const failed = () => {
      if (!current()) return;
      play.remove();
      placeholder.className = 'scene-video-notice';
      placeholder.setAttribute('role', 'status');
      placeholder.textContent = 'Відео недоступне. Ведучий продовжить гру.';
      v.replaceWith(placeholder); releaseVideo(v); fitQuestion();
      if (channel) channel.postMessage({ questionVideoError: {
        boot: state.boot, session: state.session, q: state.question?.index
      } });
    };
    v.muted = true;
    placeholder.before(v);
    verifyFrames(v, current, () => {
      placeholder.remove(); v.classList.remove('frame-probe'); v.controls = true;
      v.addEventListener('error', failed, {once:true});
      videoSound(v); fitQuestion();
    }, failed);
    const start = () => {
      play.remove();
      v.play().then(() => { if (current()) videoSound(v); }).catch(error => {
        if (!current() || error.name === 'AbortError') return;
        if (error.name !== 'NotAllowedError') { failed(); return; }
        placeholder.remove(); v.after(play); fitQuestion();
      });
    };
    play.addEventListener('click', start);
    v.src = url;
    start();
  }
  // The file is on another computer: it comes through the lamp, and the
  // scene is drawn again once it is here.
  const copying = new Set();
  function copyFile(m, node) {
    if (!Relay.can(m)) return false;
    const file = Relay.get(m);
    if (node) { node.dataset.relay = m.sha256; node.textContent = Relay.label(m.sha256); }
    if (!copying.has(m.sha256)) {
      copying.add(m.sha256);
      file.then(blob => { copying.delete(m.sha256); if (blob) { mediaChanged(); poll(); } });
    }
    return true;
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
        Media.text(m).then(text => { if (entry.active && !(text === null && copyFile(m, placeholder))) placeholder.replaceWith(text !== null ? h('pre', { class: 'media-text' }, text) : h('span', { class: 'sub' }, 'Текстовий медіафайл не підготовлено')); }).catch(e => { if (entry.active) placeholder.textContent = e.message; }).finally(fitQuestion);
        continue;
      }
      Media.url(m).then(u => {
        if (!entry.active) { if (u && u.startsWith('blob:')) URL.revokeObjectURL(u); return; }
        if (!u && copyFile(m, placeholder)) return;
        if (!u || !['image', 'video', 'audio'].includes(m.type)) { placeholder.textContent = 'Медіафайл не підготовлено на цьому пристрої'; return; }
        if (u.startsWith('blob:')) entry.urls.push(u);
        if (m.type === 'video') { questionVideo(entry, placeholder, u); return; }
        const element = h(m.type === 'image' ? 'img' : m.type, { src: u, 'data-media': m.sha256, alt: m.alt || '', controls: m.type !== 'image', preload: 'metadata' });
        element.addEventListener('error', () => { if (entry.active) { placeholder.textContent = 'Не вдалося відкрити медіафайл'; element.replaceWith(placeholder); } });
        placeholder.replaceWith(element);
        if (m.type !== 'image') element.play().catch(() => {
          if (!entry.active) return;
          const play = h('button', { class: 'play-media', type: 'button' }, 'Відтворити медіа');
          play.addEventListener('click', () => element.play().then(() => play.remove()).catch(() => { play.textContent = 'Формат не відтворюється на цьому пристрої'; }));
          element.after(play);
        });
      }).catch(() => { if (entry.active) placeholder.textContent = 'Локальне медіасховище недоступне'; }).finally(fitQuestion);
    }
    return entry.node;
  }
  let lastKey = '', lastRail = '', lastScene = '';
  const cueScope = s => JSON.stringify([s.boot, s.session]);
  function introCue(s) {
    const m = s?.mode === 'arena' && s.view === 'intro' && s.stage?.intro, asset = m && (m.sha256 || m.src);
    return m?.type === 'video' && asset ? JSON.stringify([s.boot, s.session, 'intro', showCueId(s.stage), asset]) : '';
  }
  function rememberIntro(s) {
    const cue = introCue(s);
    const v = cue && screenEl.querySelector('.intro-scene video');
    if (!v || v.readyState < 1 || !Number.isFinite(v.currentTime) || v.error || v.seeking) return;
    // If a second disconnect occurs before a parked frame has finished loading,
    // don't accidentally replace a known time with the new element's zero.
    if (introHold?.cue === cue && introHold.time > v.currentTime) return;
    introHold = { cue, scope: cueScope(s), id: showCueId(s.stage), rev: s.rev, time: Math.max(0, v.currentTime),
      muted: v.muted, stopped: v.paused || v.ended };
  }
  let lastSpeaker = '';
  function markSpeaker(s) {
    // Only a confirmed handover deserves a pulse. A paused projection can
    // omit the question; retain its last turn across pause and reconnect.
    const c = s.classic;
    let turn;
    if (c?.live) {
      if (c.screen === 'splash' || c.screen === 'scores' || c.phase === 'overtime') return;
      turn = c.phase === 'answer' && c.team >= 0 ? JSON.stringify(['classic', c.boot, c.q, s.teams[c.team]?.i]) : '';
    } else if (s.mode === 'arena') {
      if (s.view !== 'question') return;
      turn = s.phase === 'answer' && s.team >= 0 ? JSON.stringify([s.session, s.question?.index, s.team]) : '';
    } else turn = '';
    if (turn && turn !== lastSpeaker && !document.hidden &&
        !matchMedia('(prefers-reduced-motion: reduce)').matches && !document.documentElement?.hasAttribute('data-still')) {
      const row = document.querySelector('#screen .scores .team.floor');
      if (row) {
        row.classList.add('new-turn');
        row.addEventListener('animationend', () => row.classList.remove('new-turn'), { once:true });
      }
    }
    lastSpeaker = turn;
  }
  function render() {
    // A 603 projector sees a safe logo rather than treating a new scene as
    // a question. Only a complete, explicit stage can replace that logo.
    const stage = state.stage;
    const guest = state.mode === 'arena' && state.view === 'logo' &&
      (stage?.view === 'card' && stage.team || stage?.view === 'lineup' && Array.isArray(stage.lineup));
    const s = guest ? { ...state, view: stage.view } : state;
    const c = s.mode !== 'arena' ? s.classic : null;
    // Re-rendering identical media would restart videos: keep the DOM when nothing visible changed.
    const t = c ? (c.total ? { left: c.left, total: c.total, running: c.phase === 'open' || c.phase === 'answer' } : null) : s.consult || s.timer;
    const consult = s.consult && { ...s.consult, left: undefined };
    const scene = JSON.stringify([s.boot, s.session, s.mode, s.view, c ? c.q : s.question?.index]);
    const track = s.mode === 'arena' && s.view === 'question';
    const rail = track ? JSON.stringify(s.teams.map(v => v.score)) : '';
    const teams = track ? s.teams.map(({ score, ...t }) => [t, Number.isFinite(score)]) : s.teams;
    // The host may correct points during a clip. Do not move a playing
    // video through a detached DOM tree for a change to the score rail.
    const portrait = s.mode === 'arena' && (s.view === 'team' || s.view === 'card') && stage?.team;
    const cue = introCue(s);
    // An opening clip replaces the whole screen. The standings, timers and
    // other stage metadata are not part of it and cannot cue the video again.
    const key = cue ? 'intro:' + cue : JSON.stringify([scene, s.title, portrait
      ? [{ ...portrait, score: undefined }, s.view === 'team' ? showCueId(stage) : null]
      : [s.subtitle, s.logo, stage, s.scenario, s.phase, s.question, teams, s.cells, s.currentCell, s.ranking,
        s.block, s.team, s.expired, s.bids, consult, s.technical, s.used, s.bid, s.buzzer, t && t.total, t && t.running,
        c && [c.phase, c.team, c.screen, c.scores, c.live]]]);
    if (key === lastKey) {
      if (rail === lastRail) { refreshTimer(t); return; }
      const bar = document.querySelector('#screen > .scores');
      const next = bar && scores(s, { floor: s.phase === 'answer' ? s.team : -1 });
      if (next) { bar.replaceWith(next); lastRail = rail; refreshTimer(t); fitQuestion(); return; }
    }
    if (s.view !== 'question' || !s.question) freeMedia();
    if (c || s.view !== 'team') tvStop();
    if (s.view === 'final' || s.view === 'blank' || c && !c.scores) lastScores = {};
    freeScene();
    timerEl = barEl = null;
    const hold = introHold, id = cue ? showCueId(s.stage) : null;
    const resume = cue && hold?.cue === cue && (id === null ? hold.rev === s.rev : hold.id === id) ? hold : null;
    if (!resume && !(hold?.id && hold.scope === cueScope(s) && s.mode === 'arena' && s.view === 'pause')) introHold = null;
    const keptTeam = s.view === 'team' && portrait && TV.key === teamMediaKey(s, portrait) &&
      TV.scene?.isConnected && TV.wrap?.isConnected;
    const parts = keptTeam ? null : c ? classicView(s, c) : cue ? introScene(s, resume) : view(s);
    const live = (c ? c.phase : s.phase);
    const floorTeam = (c ? c.phase === 'answer' && c.team : s.phase === 'answer' && s.team);
    const team = floorTeam !== false && floorTeam >= 0 ? s.teams[floorTeam] : null;
    document.body.style.setProperty('--live', team ? team.color : '#ffb224');
    document.body.classList.toggle('expired', !!(track && team && s.expired));
    document.body.dataset.lamp = !track ? '' : live === 'open' && s.buzzer !== false ? 'rainbow' : team ? 'team' : '';
    document.body.classList.toggle('live', live === 'open' || live === 'answer');
    if (keptTeam) {
      // Updating the name, photos or color must not detach a running clip.
      // Rebuild only the still layers; `TV.wrap` stays connected throughout.
      const sceneEl = TV.scene;
      sceneEl.style.setProperty('--c', portrait.color || '#ffb224');
      for (const child of [...sceneEl.children]) if (child !== TV.wrap) child.remove();
      sceneEl.append(...teamPortrait(portrait));
      tvFeedback();
      screenEl.querySelector('.top')?.replaceWith(top(s, h('b', {}, 'Знайомтеся')));
    } else screenEl.replaceChildren(...parts.flat().filter(Boolean));
    document.body.dataset.view = s.view || '';
    // Only the initial entrance gets the full reveal. Keep text and the
    // timer steady when a buzzer, consultation or answer changes in place.
    screenEl.classList.toggle('steady', !!lastKey && lastScene === scene && track);
    lastScene = scene; lastRail = rail;
    document.body.classList.toggle('blank', s.view === 'blank');
    fitQuestion();
    markSpeaker(s);
    lastKey = key;
    refreshTimer(t);
  }
  const isQuick = s => s.title === 'Гра на кнопках';
  function top(s, where) {
    const title = !s.title || isQuick(s) ? 'BrainRing' : s.title;
    const word = title === 'BrainRing' ? h('span', {class:'wordmark'}, 'Brain', h('em', {}, 'Ring')) : h('span', {}, title);
    return h('div', { class: 'top' }, h('div', { class: 'brand' }, h('i'), word), where ? h('div', { class: 'where' }, where) : h('span'));
  }
  function center(cls, ...kids) { return h('div', { class: 'center enter' + (cls ? ' ' + cls : '') }, ...kids); }
  function eyebrow(text) { return h('div', { class: 'eyebrow' }, h('i'), h('span', {}, text), h('i')); }
  function call(text, quiet) { return h('div', { class: 'call' + (quiet ? ' quiet' : '') }, h('div', { class: 'orb' }, h('i'), h('i'), h('i'), h('span', { class: 'core' })), h('b', {}, text)); }
  function floorCard(team, label) { return h('div', { class: 'floor floor-card', style: { '--c': team.color } }, h('small', {}, label || 'Відповідає'), h('b', {}, team.name)); }
  function classicView(s, c) {
    const fresh = c.phase === 'reading' && c.screen !== 'scores' && c.q <= 1 && s.teams.every(t => !t.score);
    if (!c.live || c.screen === 'splash' || fresh) return [h('div', { class: 'center enter' }, logo(), h('div', { class: 'sub' }, fresh && c.live ? 'Скоро почнемо' : ''))];
    if (c.screen === 'scores' && c.phase !== 'results') return standings(s);
    if (c.phase === 'results') return c.scores ? results(s, s.teams.map((x, i) => i).sort((x, y) => s.teams[y].score - s.teams[x].score)) : [center('', logo())];
    const play = c.phase === 'open' || c.phase === 'answer', timeUp = c.phase === 'overtime';
    const floor = c.phase === 'answer' || timeUp ? c.team : -1;
    const t = play && c.total ? { left: c.left, total: c.total, running: true } : null;
    return [top(s, h('b', {}, `Питання ${c.q}`)),
      buttonStage(s, c.phase, floor, t),
      c.scores ? scores(s, { floor, timeUp }) : null];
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
      case 'team': case 'card': return teamScene(s);
      case 'lineup': return lineup(s);
      case 'intro':
        if (s.stage?.intro || !block.title && !block.text ||
            !s.block && (!block.text || block.text === s.subtitle || block.text === s.title)) return introScene(s);
        return [head, center('', h('h1', {}, block.title || s.title || ''), block.text && block.text !== block.title ? h('div', { class: 'q' }, block.text) : null), scores(s)];
      case 'dice': return diceScene(s, head);
      case 'final': return finalScene(s);
      case 'prize': return prizeScene(s);
      case 'pause': return [head, center('',
        h('div', { class: s.technical ? 'pause technical' : 'pause' }, s.technical ? 'Технічна пауза' : 'Пауза'),
        h('div', { class: 'sub' }, s.technical ? 'Зараз продовжимо' : '')), scores(s)];
      case 'scores': return standings(s);
      case 'results': return results(s, s.ranking || []);
      case 'board': {
        const cells = s.cells || [], left = cells.filter(c => !c[4]).length;
        return [top(s, [block.title ? h('span', {}, block.title) : null,
          cells.length ? h('b', {}, 'Залишилося: ' + left + '/' + cells.length) : null]), board(s, block), scores(s)];
      }
      case 'question': return [head, question(s), scores(s, { floor: s.phase === 'answer' ? s.team : -1 })];
      default: return [splash(s)];
    }
  }
  function results(s, ranking) {
    const rank = rankedTeams(ranking.map(team => s.teams[team] && { ...s.teams[team], team }));
    if (rank.length > 4) {
      return finalStage(s, { title: 'Підсумки гри', shown: rank.length, total: rank.length, ranking: rank });
    }
    const confetti = rank.length ? confettiLayer(rank.slice(0, 3).map(t => t.color)) : null;
    const podium = rank.slice();
    if (rank.length >= 3 && rank[0].place !== rank[1].place) [podium[0], podium[1]] = [rank[1], rank[0]];
    return [top(s, h('b', {}, 'Підсумки')), center('winners',
      ...heading('Підсумки гри', rank.length ? 'Переможці' : 'Підсумки'),
      h('div', { class: 'podium' }, podium.map(t => h('div', { class: 'step ' + ['', 'first', 'second', 'third', 'fourth'][t.place], style: { '--c': t.color } },
        t.place === 1 ? h('div', { class: 'crown', 'aria-hidden': 'true' }) : null, h('div', { class: 'name' }, t.name), h('div', { class: 'score' }, String(t.score)),
        h('div', { class: 'block' }, String(t.place)))))), confetti];
  }
  function board(s, block) {
    const cols = block.columns || [], rows = block.rows || [];
    const g = h('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, minmax(0,1fr))`, gridTemplateRows: `auto repeat(${rows.length}, minmax(0,1fr))` } });
    for (const c of cols) g.append(h('div', { class: 'col' }, c));
    const at = {};
    for (const c of s.cells || []) at[c[1] + ',' + c[2]] = c;
    const cur = s.currentCell ?? s.question?.index ?? -1;
    for (let r = 0; r < rows.length; r++) for (let c = 0; c < cols.length; c++) {
      const cell = at[c + ',' + r];
      const label = cell && (typeof cell[5] === 'string' && cell[5] ? cell[5] : cell[6] === true ? '?' : String(cell[3]));
      g.append(cell ? h('div', { 'data-question': cell[0], class: 'cell' + (cell[4] ? ' done' : cell[0] === cur ? ' cur' : '') + (label === '?' ? ' mystery' : '') }, cell[4] ? '' : label) : h('div'));
    }
    return g;
  }
  function teamName(s, index) {
    const team = s.teams[index];
    return team ? team.name : null;
  }
  // No separate speaker box when the public score row already has one.
  // The centre clock has its own slot, including unlimited capture rounds.
  function buttonStage(s, phase, floor, t, label = null, extra = []) {
    const team = floor >= 0 ? s.teams[floor] : null;
    const timedOut = phase === 'overtime';
    const heading = team && !visibleTeams(s).includes(team) ?
      floorCard(team, timedOut ? 'Час вийшов' : 'Відповідає') :
      team ? h('h1', {}, timedOut ? 'Час вийшов' : t?.total ? 'Час на відповідь' : 'Відповідь команди') :
      phase === 'open' ? call(s.buzzer === false ? 'Хто відповідає?' : 'Тисніть!', s.buzzer === false) :
      h('h1', {}, { overtime: 'Час вийшов', resolved: 'Питання завершено',
        writing: 'Пишемо відповіді', entry: 'Очікуємо на оцінку' }[phase] || 'Слухаємо питання');
    return [center('button-stage' + (s.classic ? ' classic-buttons' : ''),
      label, heading, extra),
      questionCue(t, null, 'button-cue ' + (team ? 'row-floor' : phase))];
  }
  function questionCue(t, action, cls, expired = 'Час вийшов', caption = '') {
    return h('div', { class: 'question-cue ' + cls },
      h('div', { class: 'cue-message', role: 'status' }, action,
        t?.total && caption ? h('span', { class:'clock-caption' }, caption) : null,
        t?.total ? h('div', { class: 'time-up' }, expired) : null),
      t?.total ? timer(t, true, true) : null);
  }
  function question(s) {
    const q = s.question || {};
    const floor = s.phase === 'answer' && s.team >= 0 ? s.teams[s.team] : null;
    const sc = s.scenario || { blocks: [] };
    const block = sc.blocks[s.block] || {};
    const col = q.column !== undefined && block.columns ? block.columns[q.column] : null;
    const category = q.title || col;
    const price = !q.hidePrice && q.price > 1 && !isQuick(s) ? h('b', {}, String(q.price)) : null;
    const label = category || price ? h('div', { class: category ? 'cat named' : 'cat' }, category, price) : null;
    const text = q.text || '';
    // A judged round can retain the previous player's frozen countdown.
    // That is history, not a time limit for the next question.
    const t = s.phase === 'resolved' || s.phase === 'ready' || s.phase === 'entry' ? null : s.consult || s.timer;
    // The lamp has kept this question sealed until bids close. Show the
    // stage cue and countdown, not the generic "listen to the question".
    if (q.sealed === true) {
      freeMedia();
      return center('', eyebrow('Аукціон'),
        h('h1',{},s.phase === 'resolved' ? 'Питання пропущено' : s.phase === 'bidding' ? 'Ставки' : 'Готуємо ставки'),
        t && t.total ? timer(t,true) : null);
    }
    const hasMedia = q.media && q.media.length;
    const open = s.phase === 'open';
    const visual = !text && !q.clues?.length && hasMedia === 1 && ['image', 'video'].includes(q.media[0].type);
    // Without a question text the stage itself is the message (button-only play).
    if (!hasQuestionContent(q)) return buttonStage(s, s.phase, floor ? s.team : -1, t, label, extras(s));
    const sizeClass = text.length > 260 ? ' xlong' : text.length > 140 ? ' long' : '';
    // The cue and clock stay in one place outside scrollable question
    // content. A buzzer press must not re-wrap the clue or hide the player.
    const content = h('div', { class: 'center enter q-wrap' + (hasMedia ? ' has-media' : '') + (visual ? ' visual' : '') },
      label,
      text ? h('div', { class: 'q-row' }, h('div', { class: 'q' + sizeClass }, text)) : null,
      q.clues && q.clues.length ? h('ol', { class: 'clues' }, q.clues.map(c => h('li', {}, c))) : null,
      visual ? h('div', { class: 'still-row' }, media(q.media)) : media(q.media),
      q.answer ? h('div', { class: 'answer' }, h('small', {}, 'Відповідь'), q.answer) : null, extras(s, true));
    // One visible speaker indicator: the actual score row, or text only
    // when that team's score is withheld from the audience.
    const action = floor ? (visibleTeams(s).includes(floor) ? null :
      h('div', { class: 'floor' }, 'Відповідає: ', h('b', {}, floor.name))) :
      open ? h('div', { class: 'mini-floor' }, s.buzzer === false ? 'Хто відповідає?' : 'Тисніть кнопки!') :
      s.phase === 'resolved' && !q.answer ? h('div', { class: 'closed' }, 'Питання завершено') :
      s.phase !== 'resolved' ? h('div', { class: 'step-name' }, {
        ready: 'Слухаємо питання', writing: 'Пишемо відповіді', bidding: 'Ставки', entry: 'Очікуємо на оцінку'
      }[s.phase] || 'Питання') : null;
    if (!action && !floor) return content;
    return [content, questionCue(t, action, floor ? 'row-floor' : s.phase,
      s.consult ? 'Час підказки вийшов' : 'Час вийшов', floor && !action && !s.consult ? 'На відповідь' : '')];
  }
  function extras(s, hasCue = false) {
    const q = s.question || {};
    return [q.values ? h('div', { class: 'sub' }, q.values.filter(v => teamName(s, v.team) !== null).map(v => `${teamName(s, v.team)}: ${v.value}`).join(' · ')) : null,
      Array.isArray(s.bids) && s.bids.length ? h('div', { class: 'bids' }, s.bids.filter(b => teamName(s, b.team) !== null).map(b => h('div', { class: 'bid' + (b.ok === true ? ' ok' : b.ok === false ? ' no' : ''), style: { '--c': s.teams[b.team].color } },
        h('b', {}, teamName(s, b.team)), h('span', {}, String(b.value)), b.ok === undefined ? null : h('em', {}, b.ok ? '✓' : '✗')))) : null,
      s.bid && teamName(s, s.bid.team) !== null ? h('div', { class: 'sub' }, `${teamName(s, s.bid.team)} · ставка ${s.bid.value}`) : null,
      hasCue ? null : s.phase === 'writing' ? h('div', { class: 'sub' }, 'Пишемо відповіді') : s.phase === 'bidding' ? h('div', { class: 'sub' }, 'Ставки') : null,
      s.consult && teamName(s, s.consult.team) !== null ? h('div', { class: 'used' }, `Допомога наставника: ${teamName(s, s.consult.team)}`) : null,
      s.used && s.used.length ? h('div', { class: 'used' }, s.used.filter(u => teamName(s, u.team) !== null).map(u => `${teamName(s, u.team)}: ${abilityTitle(s, u.ability)}`).join(' · ')) : null].filter(Boolean);
  }
  function logo() { return h('div', { class: 'logo' }, h('i'), h('b', {}, 'Brain', h('em', {}, 'Ring'))); }
  // Head of a scene: a big title with a gold eyebrow above it.
  function heading(kicker, title) { return [kicker ? eyebrow(kicker) : null, h('h1', {}, title)]; }
  // ---- show scenes (team presentation, intro video, dice, final, prizes)
  let sceneUrls = [];
  const decodedFrames = new WeakSet();
  function releaseVideo(v) {
    v.muted = true; v.pause(); v.removeAttribute('src'); v.load();
  }
  function freeScene() {
    for (const v of screenEl.querySelectorAll('.pic video')) releaseVideo(v);
    for (const u of sceneUrls) URL.revokeObjectURL(u);
    sceneUrls = [];
  }
  // A browser can happily play only the AAC track of an unsupported HEVC
  // video: metadata, the play promise, and readyState are not visual proof.
  // Keep it muted until a frame. Missing wall-clock time is never a verdict:
  // only a progressing audio-only timeline, end, or an actual decoder error.
  function verifyFrames(v, current, ready, fail) {
    let request, started = null, settled = false;
    const events = ['loadeddata','timeupdate','seeking','seeked','playing','ended','error'];
    const finish = (ok, reason) => {
      if (settled) return;
      settled = true;
      for (const type of events) v.removeEventListener(type, inspect);
      if (request != null) v.cancelVideoFrameCallback?.(request);
      if (!current()) return;
      if (ok) { decodedFrames.add(v); ready(); } else fail(reason);
    };
    const size = () => v.videoWidth > 0 && v.videoHeight > 0;
    const inspect = function (event) {
      if (!current()) { finish(false); return; }
      if (v.error) { finish(false, v.error.code === 4 ? 'format' : v.error.code === 3 ? 'decode' : 'file'); return; }
      const frames = v.getVideoPlaybackQuality?.();
      if (size() && v.readyState >= 2 &&
          (!v.requestVideoFrameCallback && v.webkitDecodedFrameCount === undefined ||
           frames && frames.totalVideoFrames > frames.droppedVideoFrames || v.webkitDecodedFrameCount > 0)) {
        finish(true); return;
      }
      if (v.ended) { finish(false, size() ? 'decode' : 'format'); return; }
      if (v.seeking || event?.type === 'seeked') { started = null; return; }
      if (v.paused || !Number.isFinite(v.currentTime) || v.readyState < 2) return;
      if (started === null || v.currentTime < started) started = v.currentTime;
      if (!size() && v.currentTime - started >= 1) finish(false, 'format');
    };
    for (const type of events) v.addEventListener(type, inspect);
    if (v.requestVideoFrameCallback) request = v.requestVideoFrameCallback(() => {
      if (size()) finish(true); else inspect();
    });
  }
  function videoSound(v) {
    if (!decodedFrames.has(v) || v.paused || v.ended) return;
    const allowed = !navigator.userActivation || navigator.userActivation.hasBeenActive;
    v.muted = !allowed;
    soundGate(!allowed);
  }
  // A picture/video from this device's media store; `fallback` shows while missing.
  function pic(m, cls, fallback, resume = null) {
    const box = h('div', { class: 'pic ' + (cls || '') }, fallback || null);
    const list = (Array.isArray(m) ? m : [m]).filter(Boolean);
    if (!list.length || stale) return box;
    const urls = sceneUrls;
    (async () => { for (const x of list) { const u = await Media.url(x).catch(() => null); if (u) { m = x; return u; } if (urls === sceneUrls) copyFile(x); } return null; })().then(u => {
      if (!u) return;
      // IndexedDB can finish after the host has already left this scene.
      if (urls !== sceneUrls || !box.isConnected) { URL.revokeObjectURL(u); return; }
      urls.push(u);
      if (m.type !== 'video') {
        const img = h('img', { src: u, alt: m.alt || '', 'data-media': m.sha256 });
        img.addEventListener('error', () => {
          if (urls !== sceneUrls) return;
          box.replaceChildren(...(fallback ? [fallback] : [])); box.classList.remove('ready');
        }, {once:true});
        box.replaceChildren(img); box.classList.add('ready'); return;
      }
      const node = h('video', { preload: 'auto', playsinline: '', class: 'frame-probe', loop: cls === 'bg' ? '' : null });
      node.muted = true;
      box.prepend(node);
      const current = () => urls === sceneUrls && box.isConnected && node.isConnected;
      const failed = () => {
        if (!current()) return;
        releaseVideo(node); URL.revokeObjectURL(u); node.remove();
        box.classList.remove('ready'); soundGate(false);
        box.append(h('p', {class:'scene-video-notice', role:'status'}, 'Відео недоступне. Показуємо заставку.'));
      };
      const sound = () => {
        if (cls === 'bg' || !decodedFrames.has(node) || node.paused || node.ended) return;
        if (resume?.muted && node.muted) soundGate(true); else videoSound(node);
      };
      verifyFrames(node, current, () => {
        fallback?.remove(); node.classList.remove('frame-probe'); box.classList.add('ready');
        sound();
      }, failed);
      node.src = u;
      const play = () => {
        if (!current()) return;
        node.play().then(() => { if (current()) sound(); })
          .catch(error => { if (current() && error.name !== 'AbortError') failed(); });
      };
      if (!resume) { play(); return; }
      // After losing the link, hide and stop the previous picture. Only a
      // fresh full snapshot of the identical cue AND revision may resume it.
      const seek = () => {
        if (!current()) return;
        const last = Number.isFinite(node.duration) ? node.duration : Infinity;
        const proceed = !resume.stopped && resume.time < last;
        if (proceed) node.addEventListener('seeked', play, {once:true});
        node.currentTime = Math.min(resume.time, last);
        if (proceed && !node.seeking) {
          node.removeEventListener('seeked', play); play();
        }
      };
      if (node.readyState >= 1) seek(); else node.addEventListener('loadedmetadata', seek, {once:true});
    }).catch(() => {});
    return box;
  }
  function initials(name) { return String(name || '?').split(/\s+/).filter(Boolean).slice(0, 2).map(w => [...w][0]).join('').toUpperCase(); }
  function splash(s) {
    const custom = s.logo && !isQuick(s);
    return h('div', { class: 'center enter splash' }, custom ? pic(s.logo, 'brand-logo', logo()) : logo(),
      s.title && (custom || s.title !== 'BrainRing') && !isQuick(s) ? h('h1', { class: 'splash-title' }, s.title) : null,
      s.subtitle && !isQuick(s) ? eyebrow(s.subtitle) : null);
  }
  function person(p, cls, caption) {
    return h('div', { class: 'person ' + (cls || '') }, pic(p.photo, 'face', h('span', { class: 'initials' }, initials(p.name))), caption ? h('small', {}, caption) : null, p.name ? h('b', {}, p.name) : null);
  }
  function lineup(s) {
    const rows = (s.stage?.lineup || []).filter(r => s.teams[r.index] && s.teams[r.index].active !== false);
    const cols = rows.length <= 4 ? Math.min(2, rows.length) : Math.ceil(Math.sqrt(rows.length * 1.55));
    if (!rows.length) return [splash(s)];
    return [top(s, h('b', {}, 'Команди')),
      h('div', { class: 'lineup enter' + (rows.length > 4 ? ' many' : ''), style: { '--cols': cols, '--rows': Math.ceil(rows.length / cols) } },
        rows.map(r => {
          const t = s.teams[r.index];
          return h('div', { class: 'cast', style: { '--c': t.color } },
            pic(r.photo, 'cast-picture', h('span', { class: 'initials' }, initials(t.name))), h('b', {}, t.name));
        }))];
  }
  function teamPortrait(t) {
    const members = t.members || [];
    return [h('div', { class: 'team-hero' }, pic(t.photo, 'hero', h('div', { class: 'hero-mark' }, initials(t.name))),
      h('div', { class: 'team-title' }, h('small', {}, 'Команда'), h('h1', {}, t.name || ''), t.captain ? h('div', { class: 'sub' }, 'Капітан: ', h('b', {}, t.captain)) : null,
        t.video ? h('p', {class:'scene-video-notice', role:'status', hidden:''}) : null)),
    members.length || t.mentor ? h('div', { class: 'members' + (members.length > 8 ? ' many' : '') },
      members.map(m => person(m)), t.mentor ? person(t.mentor, 'mentor', 'Наставник') : null) : null].filter(Boolean);
  }
  function teamScene(s) {
    const t = (s.stage && s.stage.team) || {};
    const scene = h('div', { class: 'team-scene enter', style: { '--c': t.color || '#ffb224' } });
    const video = s.view === 'team' ? tvAttach(s, t, scene) : null;
    scene.append(...[video, ...teamPortrait(t)].filter(Boolean));
    if (video) tvFeedback();
    return [top(s, h('b', {}, 'Знайомтеся')), scene];
  }
  // ---- team videos. They play only on this computer (never through the lamp);
  // the pult steers them over BroadcastChannel and sees their state. One video
  // element lives across re-renders (a score change or a Wi‑Fi gap must not
  // restart it). Position survives closing the hall window (localStorage), so a
  // reopened hall continues the same video. Any failure shows the team photo.
  const TV = { key: '', wrap: null, node: null, url: '', team: -1, session: 0, cueId: null, state: 'none', reason: '', name: '', scene: null, sent: 0 };
  function tvSaved() { try { return JSON.parse(localStorage.getItem('br.tv') || 'null'); } catch (e) { return null; } }
  function tvRemember(hold = false) {
    const v = TV.node;
    if (!TV.key || (!v && TV.state !== 'skipped') || v?.error || TV.state === 'error' || TV.state === 'loading') return;
    try { localStorage.setItem('br.tv', JSON.stringify({ key: TV.key, time: v ? v.currentTime : 0, paused: !v || v.paused, done: TV.state === 'ended' || TV.state === 'skipped', at: Date.now(), hold })); } catch (e) { /* private mode */ }
  }
  function tvReport() {
    if (!channel) return;
    const v = TV.node;
    channel.postMessage({ tvStatus: { boot: TV.boot, session: TV.session, team: TV.team, cueId: TV.cueId,
      state: stale ? 'offline' : TV.state, reason: TV.reason, name: TV.name,
      time: v ? v.currentTime : 0, duration: v && isFinite(v.duration) ? v.duration : 0, muted: !!(v && v.muted) } });
  }
  function tvFeedback() {
    const notice = TV.scene?.querySelector('.scene-video-notice');
    if (!notice) return;
    // A missing file is the host's business: the pult already says how to add
    // it. The room just sees the team card, without a technical caption.
    notice.hidden = TV.state !== 'error';
    notice.textContent = TV.state === 'error' ? 'Відео недоступне. Показуємо команду.' : '';
  }
  function tvSet(state, reason) {
    TV.state = state; TV.reason = reason || '';
    if (['paused', 'ended', 'skipped', 'error'].includes(state)) soundGate(false);
    if (TV.scene) TV.scene.classList.toggle('has-video', decodedFrames.has(TV.node) && ['loading', 'playing', 'paused'].includes(state));
    tvFeedback(); tvRemember(); tvReport();
  }
  function tvFailure(v, reason) {
    if (TV.node !== v) return;
    TV.node = null;
    releaseVideo(v); v.remove();
    if (TV.url) URL.revokeObjectURL(TV.url);
    TV.url = '';
    tvSet('error', reason);
  }
  function tvStop() {
    const v = TV.node;
    if (v) releaseVideo(v);
    if (TV.url) URL.revokeObjectURL(TV.url);
    Object.assign(TV, { key: '', wrap: null, node: null, url: '', state: 'none', reason: '', name: '', scene: null });
    if (!mediaEntry?.node.querySelector('video')) soundGate(false);
    if (stale) tvReport();
  }
  function teamMediaKey(s, t) {
    const m = t.video, asset = m?.type === 'video' && (m.sha256 || m.src);
    if (!asset || !Number.isInteger(t.index)) return '';
    const id = showCueId(s.stage);
    // Preserve already saved positions on lamps that do not speak cue IDs.
    return id === null ? [s.boot, s.session, t.index, asset].join(':') :
      JSON.stringify([s.boot, s.session, 'team', t.index, id, asset]);
  }
  function tvAttach(s, t, scene) {
    const key = teamMediaKey(s, t);
    if (key !== TV.key) tvStop();
    TV.boot = s.boot; TV.team = t.index; TV.session = s.session; TV.scene = scene; TV.cueId = showCueId(s.stage);
    if (!key) { tvSet('none'); return null; }
    const m = t.video;
    TV.name = Media.filename(m.src) || 'відео';
    if (TV.wrap) { tvSet(TV.state, TV.reason); return TV.wrap; }
    const wrap = TV.wrap = h('div', { class: 'team-video' });
    TV.key = key; TV.command = null; tvSet('loading');
    Media.url(m).then(u => {
      if (TV.wrap !== wrap) { if (u) URL.revokeObjectURL(u); return; }
      if (!u) { tvSet('missing'); copyFile(m); return; }
      TV.url = u;
      const v = TV.node = h('video', { playsinline: '', preload: 'auto' });
      v.muted = true; wrap.classList.add('frame-probe');
      const ready = () => {
        if (TV.node !== v || !decodedFrames.has(v) || TV.state === 'skipped') return;
        wrap.classList.remove('frame-probe');
        if (!v.paused) { tvSet('playing'); videoSound(v); tvReport(); }
        else tvSet(TV.state, TV.reason);
      };
      verifyFrames(v, () => TV.node === v && wrap.isConnected, ready, reason => tvFailure(v, reason));
      v.addEventListener('playing', ready);
      v.addEventListener('pause', () => { if (TV.node === v && v.paused && !v.error && !v.ended && TV.state !== 'skipped') tvSet('paused'); });
      v.addEventListener('ended', () => { if (TV.node === v && v.ended) tvSet('ended'); });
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
        const at = saved.time + (saved.paused || saved.hold ? 0 : (Date.now() - saved.at) / 1000);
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
    v.muted = true;
    v.play().then(() => {
      if (TV.node === v && TV.state !== 'skipped') { videoSound(v); tvReport(); }
    }).catch(error => {
      if (TV.node === v && TV.state !== 'skipped' && error?.name !== 'AbortError' && !v.error) tvFailure(v, 'play');
    });
  }
  function tvCommand(c) {
    const v = TV.node;
    if (stale || !TV.wrap || c.boot !== TV.boot || c.session !== TV.session || c.team !== TV.team ||
        (c.cueId ?? null) !== TV.cueId || !['skip', 'restart', 'play', 'pause'].includes(c.cmd) ||
        TV.cueId !== null && (c.cmd === 'restart' || c.cmd === 'play' && ['ended', 'skipped'].includes(TV.state)) ||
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
    gate = h('button', { class: 'sound-gate', type: 'button' }, 'Увімкнути звук');
    gate.addEventListener('click', allowSound);
    document.body.append(gate);
  }
  function allowSound() {
    if (!gate) return;
    const v = TV.node || screenEl.querySelector('.intro-scene video');
    if (v && !decodedFrames.has(v)) return;
    for (const clip of screenEl.querySelectorAll('.media video')) {
      if (decodedFrames.has(clip) && !clip.paused && !clip.ended && clip.muted) clip.muted = false;
    }
    soundGate(false);
    if (v && !v.paused && !v.ended && v.muted) {
      v.muted = false;
      if (v === TV.node) tvReport();
    }
  }
  document.addEventListener('pointerdown', allowSound, true);
  let pulseTimer;
  // Every scene of a running game except full-screen clips and portraits. The
  // host's blackout stays black.
  function followLight() {
    const on = !stale && state?.mode === 'arena' && !['blank', 'intro', 'team', 'card'].includes(state.view);
    document.body.classList.toggle('lit', StageLight.show(on));
  }
  function lampChange(prev, next) {
    if (!prev || prev.boot !== next.boot || prev.session !== next.session || next.mode !== 'arena') return;
    if (next.view === 'question' && prev.view === 'board') {
      const cell = screenEl.querySelector('[data-question="' + next.question?.index + '"]');
      if (cell && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
        const rect = cell.getBoundingClientRect();
        const flash = cell.cloneNode(true);
        flash.className = 'chosen-cell';
        Object.assign(flash.style, { left: rect.left+'px', top: rect.top+'px', width: rect.width+'px', height: rect.height+'px' });
        document.body.append(flash);
        setTimeout(() => flash.remove(), 380);
      }
    }
    if (next.view !== 'question') { delete document.body.dataset.pulse; return; }
    const cue = next.signal && next.signalAt !== prev.signalAt ? next.signal : 0;
    const changed = prev.phase !== next.phase || prev.team !== next.team || prev.question?.index !== next.question?.index;
    if (changed && next.phase === 'open') nextTick = performance.now() + 750;
    if (cue && cue !== 6) {
      clearTimeout(pulseTimer);
      document.body.dataset.pulse = cue === 3 ? 'yes' : 'no';
      pulseTimer = setTimeout(() => delete document.body.dataset.pulse, 650);
    }
    if (next.phase !== 'ready' && (cue || changed && (next.phase === 'answer' || next.phase === 'open' && next.buzzer !== false))) soundCheck(next.cueSteps || true);
  }
  function soundCheck(automatic = false) {
    const allowed = !navigator.userActivation || navigator.userActivation.hasBeenActive;
    const C = window.AudioContext || window.webkitAudioContext;
    if (!allowed || !C) { soundGate(true); if (!automatic && channel) channel.postMessage({ sound: 'blocked' }); return; }
    try {
      audio = audio || new C();
      const go = () => {
        if (Array.isArray(automatic)) {
          let at = audio.currentTime;
          for (let i = 0; i + 1 < automatic.length; i += 2) {
            const end = at + automatic[i + 1] / 1000;
            if (automatic[i]) {
              const source = audio.createOscillator(), level = audio.createGain();
              source.frequency.value = automatic[i];
              level.gain.setValueAtTime(0, at);
              level.gain.linearRampToValueAtTime(.12, at + .005);
              level.gain.linearRampToValueAtTime(0, end);
              source.connect(level).connect(audio.destination);
              source.start(at); source.stop(end);
            }
            at = end;
          }
          return;
        }
        const o = audio.createOscillator(), g = audio.createGain(), t0 = audio.currentTime;
        o.frequency.value = 660; g.gain.setValueAtTime(0.0001, t0); g.gain.exponentialRampToValueAtTime(0.3, t0 + 0.05); g.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.8);
        o.connect(g).connect(audio.destination); o.start(t0); o.stop(t0 + 0.85);
        if (!automatic && channel) channel.postMessage({ sound: 'ok' });
      };
      if (audio.state === 'running') go(); else audio.resume().then(go).catch(() => { soundGate(true); if (!automatic && channel) channel.postMessage({ sound: 'blocked' }); });
    } catch (e) { if (!automatic && channel) channel.postMessage({ sound: 'blocked' }); }
  }
  addEventListener('pagehide', () => { tvRemember(); });
  setInterval(() => { if (TV.scene && TV.scene.isConnected) tvReport(); }, 1500); // the pult knows the hall is there, also while paused
  function introScene(s, resume) {
    const m = s.stage && s.stage.intro;
    if (!m) return [splash(s)];
    return [h('div', { class: 'intro-scene' }, pic(m, 'full', splash(s), resume))];
  }
  const PIPS = { 1: [4], 2: [0, 8], 3: [0, 4, 8], 4: [0, 2, 6, 8], 5: [0, 2, 4, 6, 8], 6: [0, 2, 3, 5, 6, 8] };
  function die(value, sides, i) {
    const face = h('div', { class: 'die', style: { animationDelay: (i * 0.12) + 's' } });
    if (sides === 6 && PIPS[value]) { for (let k = 0; k < 9; k++) face.append(h('i', { class: PIPS[value].includes(k) ? 'pip' : '' })); }
    else face.append(h('b', {}, String(value)));
    return face;
  }
  let rolled = '';
  function diceScene(s, head) {
    const d = (s.stage && s.stage.dice) || { values: [], sides: 6 };
    const values = d.values || [];
    const sum = values.reduce((a, b) => a + b, 0);
    // A score change redraws the scene. Only a new roll may throw the dice.
    const roll = [s.boot, s.session, d.seq].join(':'), again = roll === rolled;
    rolled = roll;
    return [head, center('dice-scene' + (again ? ' settled' : ''), h('div', { class: 'dice' }, values.map((v, i) => die(v, d.sides, i))),
      values.length > 1 ? h('div', { class: 'dice-sum' }, 'Разом: ', h('b', {}, String(sum))) : null), scores(s)];
  }
  function finalScene(s) {
    const f = (s.stage && s.stage.final) || { ranking: [], shown: 0, total: 0 };
    return finalStage(s, f);
  }
  function finalStage(s, f) {
    const shown = Number.isInteger(f.shown) ? Math.max(0, f.shown) : 0;
    const rows = shown ? (f.ranking || []).slice(-shown).filter(r =>
      s.teams[r.team] && s.teams[r.team].active !== false && Number.isFinite(r.score)) : [];
    const hiddenCount = Math.max(0, (f.total || 0) - (f.shown || 0));
    const top1 = rows.length && hiddenCount === 0 ? rows.filter(r => r.place === 1) : [];
    const confetti = top1.length ? confettiLayer(top1.map(r => s.teams[r.team].color)) : null;
    return [top(s, hiddenCount ? h('b', {}, 'Відкрито: ' + shown + '/' + f.total) : null), center('final-scene',
      eyebrow('Фінал'), h('h1', {}, f.title || 'Переможці'),
      h('div', { class: 'final-list' + (f.total > 4 ? ' compact' : ''), style: { '--cols': f.total > 18 ? 4 : f.total > 10 ? 3 : 2 } },
        hiddenCount ? Array.from({ length: Math.min(hiddenCount, 3) }, (_, i) => h('div', { class: 'final-row hidden' }, h('span', { class: 'place' }, '?'), h('b', {}, '· · ·'))).reverse() : null,
        rows.map((r, i) => { const t = s.teams[r.team]; return h('div', { class: 'final-row p' + Math.min(r.place, 4) + (r.place === 1 && !hiddenCount ? ' first' : '') + (i === 0 ? ' fresh' : ''), style: { '--c': t.color } },
          h('span', { class: 'place' }, String(r.place)), h('b', {}, t.name), r.prize ? h('em', {}, r.prize) : h('span'), points(r.score, 'pts')); }))), confetti];
  }
  function prizeScene(s) {
    const list = (s.stage && s.stage.prizes) || [];
    return [top(s, h('b', {}, 'Призи')), center('prize-scene', ...heading('Нагородження', list.length === 1 ? `${list[0].place} місце` : 'Призи'),
      h('div', { class: 'prizes' + (list.length === 1 ? ' one' : '') }, list.map(p => h('div', { class: 'prize' },
        pic(p.image, 'prize-img', h('span', { class: 'initials' }, '🏆')), h('small', {}, `${p.place} місце`), p.title ? h('b', {}, p.title) : null))))];
  }
  function confettiLayer(base) {
    if (matchMedia('(prefers-reduced-motion: reduce)').matches || document.documentElement?.hasAttribute('data-still')) return null;
    const confetti = h('div', { class: 'confetti', 'aria-hidden': 'true' });
    const colors = base.concat(['#ffb224', '#ffd58a', '#f6f2ea']);
    for (let i = 0; i < 90; i++) confetti.append(h('i', { style: { left: (Math.random() * 100) + 'vw', background: colors[i % colors.length], animationDuration: (3.5 + Math.random() * 3.5) + 's', animationDelay: (0.6 + Math.random() * 3) + 's', '--dx': ((Math.random() - .5) * 30) + 'vw', '--r': (Math.random() * 900) + 'deg' } }));
    return confetti;
  }
  function abilityTitle(s, id) { const a = ((s.scenario || {}).abilities || []).find(x => x.id === id); return (a && a.title) || id; }
  poll();
})();
