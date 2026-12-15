// BrainRing operator console. Every operator screen is equal; the lamp
// decides. The UI shows what the controller reports and sends intents with the
// question/team they refer to, so an outdated screen cannot score twice.
// The same files run in a browser (served by the lamp) and inside the Android
// app (bundled, transport through the modern Android host).
'use strict';
const QTYPES = ['buzzer', 'cascade', 'written', 'numeric', 'auction', 'manual', 'info'];
const QTYPE_UA = { buzzer: 'Кнопки', cascade: 'Каскад підказок', written: 'Письмова', numeric: 'Число', auction: 'Аукціон', manual: 'Ручне оцінювання', info: 'Інформація' };
const PHASE_UA = { idle: 'Вибір питання', ready: 'Питання обрано', open: 'Прийом натискань', answer: 'Відповідає команда', writing: 'Пишуть відповіді', entry: 'Внесення відповідей', bidding: 'Ставки', resolved: 'Питання завершено' };
const CLASSIC_UA = { reading: 'Читання питання', open: 'Прийом натискань', answer: 'Відповідає команда', resolved: 'Питання завершено', results: 'Підсумки' };
const KIND_UA = { award: 'Нараховано', penalty: 'Штраф', falseStart: 'Фальстарт', adjust: 'Корекція', purchase: 'Купівля карти', ability: 'Карта', grant: 'Видано карту', undo: 'Скасування', void: 'Анулювання', reset: 'Скидання', stake: 'Ставка' };
const EFFECT_UA = { multiplier: 'множник балів', shield: 'захист від штрафу', extraAttempt: 'додаткова спроба', extraTime: 'додатковий час', consult: 'допомога наставника', bonus: 'бонус', manual: 'ручна дія' };
const App = { state: null, rev: -1, tab: 'game', questionCache: {}, questionErrors: {}, questionPending: new Set(), drafts: new Map(), selections: new Map(), disclosures: new Map(), boardMetadata: null, media: new Map(), library: null, lastOk: 0, pollTimer: null, polling: null, pollAgain: false, hello: null, primary: null, keys: {}, busy: false };
function scopeOf(s) { return { boot: s && s.boot, session: s && s.arena ? s.arena.session : 0, expectedRev: s && s.rev }; }
function scopeKey(s) { const x = scopeOf(s); return `${x.boot}:${x.session}`; }
function actionFor(s) { const context = scopeOf(s); return (op, args, okText) => act(op, args, okText, context); }

async function boot() {
  let hello = null;
  for (let attempt = 0; attempt < 3 && !hello; attempt++) {
    try { const r = await BR.json('GET', 'hello'); if (r.status === 200) hello = r; else if (r.status === 401) return pairing(); } catch (e) { await sleep(800); }
  }
  if (!hello) { offline(); return; }
  App.hello = hello;
  document.body.classList.toggle('native', Native.on);
  if (location.hash === '#expired') {
    history.replaceState(null, '', location.pathname);
    setTimeout(() => toast('Посилання з телефону вже використане або застаріле (діє 60 с, один раз). Відкрийте пульт з Android ще раз або запросіть доступ.', 7000), 300);
  }
  if (!hello.authorized) return pairing();
  document.getElementById('app').classList.remove('hidden');
  for (const b of document.querySelectorAll('#tabs button')) b.addEventListener('click', () => showTab(b.dataset.tab));
  const pub = document.getElementById('openPublic');
  pub.addEventListener('click', openPublicScreen);
  if (BR.channel) BR.channel.onmessage = event => { if (event.data && event.data.media) { clearHostMedia(); if (App.state) render(); } poll(true); };
  document.addEventListener('keydown', hotkey);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) poll(true); });
  showTab(location.hash.slice(1) || 'game');
  poll();
  setInterval(tickTimers, 100);
  setInterval(() => setConn(Date.now() - App.lastOk < 3500), 500);
}
function offline() {
  document.body.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
    el('div', { class: 'eyebrow' }, 'BrainRing'), el('h1', {}, 'Немає зв\'язку з лампою'),
    el('p', { class: 'muted' }, Native.on ? 'Перевірте, що лампа увімкнена й телефон у тій самій мережі Wi‑Fi. Адреса лампи налаштовується на головному екрані застосунку.' :
      'Перевірте, що лампа увімкнена, а цей комп\'ютер у тій самій мережі Wi‑Fi. Адреса лампи — http://brainring.local/arena або її IP (показано в застосунку: Налаштування → Пристрій → Пульт на комп\'ютері).'),
    el('button', { class: 'primary', onclick: () => location.reload() }, 'Спробувати ще раз'))));
}
// Access is shared with the current controller console. There is one cookie,
// one pairing flow and one revocation list for both modes.
function pairing() {
  document.getElementById('app').classList.add('hidden');
  const box = document.getElementById('pairing'); box.classList.remove('hidden');
  box.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
    el('div', { class: 'brand' }, el('i'), 'BRAINRING'), el('h1', {}, 'Потрібен доступ до лампи'),
    el('p', { class: 'muted' }, 'Увійдіть у головному пульті за кодом лампи. Сценарії використовують той самий доступ. Після входу поверніться сюди.'),
    el('a', { class: 'button primary', href: '/arena' }, 'Відкрити головний пульт'),
    el('button', { onclick: () => location.reload() }, 'Перевірити доступ'),
    el('p', {}, Native.on ? el('button', { onclick: openPublicScreen }, 'Екран залу') : el('a', { href: SCENARIO_BASE + '/public' }, 'Екран залу')))));
}

// ------------------------------------------------------------------ polling
async function poll(now) {
  clearTimeout(App.pollTimer);
  if (App.polling) { if (now) App.pollAgain = true; return App.polling; }
  App.polling = (async () => {
    do {
      App.pollAgain = false;
      try {
        const r = await BR.json('GET', `state?rev=${App.rev}`);
        if (r.status === 401) { App.lastOk = 0; pairing(); return; }
        if (r.status !== 200 && r.status !== 204) throw Error(explain(r));
        if (r.status === 200) {
          if (!Array.isArray(r.teams) || !Number.isInteger(r.rev)) throw Error('bad state');
          // Elapsed timer values change on every snapshot. Rebuilding controls
          // for those alone loses keyboard focus and closes open selectors.
          const visualState = value => JSON.stringify(value, (key, item) => key === 'left' ? undefined : item);
          const unchanged = App.state && visualState(App.state) === visualState(r);
          if (scopeKey(r) !== scopeKey(App.state)) {
            App.questionCache = {}; App.questionErrors = {}; App.questionPending.clear(); App.drafts.clear(); App.selections.clear(); App.disclosures.clear(); App.boardMetadata = null; clearHostMedia();
          } else if (r.arena && App.state && App.state.arena && r.arena.q !== App.state.arena.q) {
            let discarded = false;
            for (const key of App.drafts.keys()) if (!key.startsWith('team.')) { App.drafts.delete(key); discarded = true; }
            if (discarded) toast('На лампі вже інше питання. Незбережені числа попереднього питання не надсилались.', 5000);
          }
          App.state = r; App.rev = r.rev; App.fetchedAt = performance.now();
          App.lastOk = Date.now();
          if (unchanged) refreshClock(r); else render();
        }
        App.lastOk = Date.now(); setConn(true);
      } catch (e) { setConn(Date.now() - App.lastOk < 3500); }
    } while (App.pollAgain);
  })();
  try { await App.polling; }
  finally { App.polling = null; App.pollTimer = setTimeout(poll, document.hidden ? 2000 : 400); }
}
function setConn(ok) {
  const c = document.getElementById('conn');
  if (!c) return;
  const via = Native.on ? ' · Wi‑Fi' : '';
  const status = ok ? 'online' : 'offline';
  if (c.dataset.connection === status) return;
  c.dataset.connection = status;
  c.replaceChildren(el('i', { class: 'dot ' + (ok ? 'ok' : 'bad') }), el('span', { class: 'label' }, ok ? 'Лампа на зв\'язку' + via : 'Немає зв\'язку'));
  c.title = ok ? 'лампа на зв\'язку' : 'немає зв\'язку з лампою: дії не надсилаються, стан може бути застарілим';
  if (!ok) for (const entry of App.media.values()) for (const media of entry.node.querySelectorAll('audio,video')) media.pause();
}
async function act(op, args, okText, context) {
  if (App.busy) return { ok: false, err: 'busy' };
  if (!App.state || Date.now() - App.lastOk >= 3500) { toast('Немає свіжого стану лампи. Зачекайте відновлення зв\'язку.', 3500, 'bad'); return { ok: false, err: 'network' }; }
  if (App.state.persist && App.state.persist.recoveryFailed && op !== 'session.start') { toast('Збережену гру не вдалося відновити. Почніть нову лише після перевірки підсумків.', 5000, 'bad'); return { ok: false, err: 'recovery' }; }
  context = context || scopeOf(App.state);
  const latest = scopeOf(App.state);
  if (context.boot !== latest.boot || context.session !== latest.session || context.expectedRev !== latest.expectedRev) {
    toast(ERR.stale, 3500, 'bad'); return { ok: false, err: 'stale' };
  }
  App.busy = true; document.body.classList.add('command-pending');
  try {
    const r = await BR.cmd(op, Object.assign({}, args || {}, context));
    if (!r.ok) toast(op === 'unselect' && r.err === 'locked' ? 'Питання вже розпочато. Завершіть його перед поверненням на поле.' : explain(r), 4500, 'bad'); else if (okText) toast(okText);
    if (r.err === 'unconfirmed') App.lastOk = 0;
    App.rev = -1; await poll(true);
    return r;
  } finally { App.busy = false; document.body.classList.remove('command-pending'); }
}
function showTab(t) {
  if (!document.getElementById('tab-' + t)) t = 'game';
  if (App.tab === 'game' && t !== 'game') clearHostMedia();
  App.tab = t; if (location.hash !== '#' + t) history.replaceState(null, '', '#' + t);
  for (const b of document.querySelectorAll('#tabs button')) b.classList.toggle('active', b.dataset.tab === t);
  for (const s of document.querySelectorAll('main > section')) s.classList.toggle('hidden', s.id !== 'tab-' + t);
  if (t === 'library') renderLibrary();
  if (t === 'history') renderHistory();
  if (t === 'devices') renderDevices();
  if (t === 'editor' && window.Editor) Editor.show();
  render();
}

// ------------------------------------------------------------------ keyboard
// Space/Enter = main action, 1 = correct, 0 = wrong, P = pause. Never while typing.
function hotkey(e) {
  if (e.ctrlKey || e.metaKey || e.altKey || e.isComposing || App.tab !== 'game' || document.querySelector('.modal')) return;
  const path = e.composedPath ? e.composedPath() : [e.target];
  if (path.some(t => t && (t.isContentEditable || t.closest && t.closest('input,textarea,select,button,summary,a[href],label,[role="button"],[role="textbox"],[role="combobox"]')))) return;
  const k = e.key.toLowerCase();
  const fn = (k === ' ' || k === 'enter') ? App.keys.primary : (k === '1' || k === '+') ? App.keys.ok : (k === '0' || k === '-') ? App.keys.bad : k === 'p' || k === 'з' ? App.keys.pause : null;
  if (!fn) return;
  e.preventDefault(); if (!e.repeat) fn();
}

// ------------------------------------------------------------------ render
function render() {
  const s = App.state; if (!s) return;
  const mode = document.getElementById('mode');
  mode.textContent = 'Зараз: ' + (s.mode === 'arena' ? (s.arena.rehearsal ? 'репетиція' : 'сценарій') : s.mode === 'lamp' ? 'світильник' : 'класична гра');
  mode.className = 'pill ' + (s.mode === 'arena' ? (s.arena.rehearsal ? 'warn' : 'accent') : '');
  renderBanners(s);
  if (App.tab === 'game') renderGame(s); else setDock(null);
  if (App.tab === 'settings') renderSettings(s);
}
function renderBanners(s) {
  const act = actionFor(s);
  const b = document.getElementById('banners'); b.replaceChildren();
  if (s.persist && s.persist.recoveryFailed) {
    b.append(el('div', { class: 'banner bad' }, el('span', { class: 'grow' }, 'Не вдалося відновити збережену гру. Дані не перезаписані. Перевірте підсумки перед початком нової гри.'),
      el('button', { onclick: () => showTab('library') }, 'Обрати сценарій нової гри'))); return;
  }
  if (s.persist && !s.persist.ok) b.append(el('div', { class: 'banner bad' }, 'Лампа не змогла зберегти стан гри у пам\'ять. Гра триває, але після вимкнення живлення останні дії можуть бути втрачені. Видаліть зайві сценарії або історію, щоб звільнити місце.'));
  if (s.arena && s.arena.technical && !s.arena.packageMissing) b.append(el('div', { class: 'banner warn' },
    el('span', { class: 'grow' }, 'Технічна пауза після перезапуску лампи. Відновлено останній збережений стан: таймери зупинено, бали повторно не нараховувались. Перевірте рахунок і продовжте.'),
    el('button', { class: 'primary', onclick: () => act('session.resume') }, 'Продовжити гру')));
}

// Paired buttons by team, from the lamp's readiness summary.
function buttonsByTeam(s) {
  const map = {}; const hw = s.hardware || {};
  for (const b of hw.buttons || []) if (b.role < 32) (map[b.role] = map[b.role] || []).push(b);
  return map;
}
function batteryPercent(mv) {
  if (!mv || mv < 2500 || mv > 4500) return -1;
  const v = [3000, 3300, 3500, 3600, 3700, 3800, 3900, 4000, 4100, 4200], p = [0, 5, 10, 20, 40, 60, 75, 85, 93, 100];
  if (mv <= v[0]) return 0;
  for (let i = 1; i < v.length; i++) if (mv <= v[i]) return Math.round(p[i - 1] + (mv - v[i - 1]) * (p[i] - p[i - 1]) / (v[i] - v[i - 1]));
  return 100;
}
function buttonState(list) {
  if (!list || !list.length) return { cls: '', text: 'без кнопки', level: 0 };
  const b = list.find(x => x.linked) || list[0];
  const pct = batteryPercent(b.mv);
  if (b.linked) return pct >= 0 && pct < 15 ? { cls: 'warn', text: `кнопка · ${pct}% — зарядіть`, level: 1 } : { cls: 'ok', text: pct >= 0 ? `кнопка · ${pct}%` : 'кнопка на зв\'язку', level: 0 };
  return b.asleep ? { cls: 'warn', text: 'кнопка спить — натисніть її', level: 1 } : { cls: 'bad', text: 'кнопка не на зв\'язку', level: 2 };
}
function teamCards(s, opts) {
  opts = opts || {};
  const floor = opts.floor, btn = buttonsByTeam(s), wireless = !!s.hardware && s.hardware.input !== 1;
  return el('div', { class: 'teams' }, s.teams.map((t, i) => {
    const st = wireless ? buttonState(btn[i]) : null;
    const cardRows = Array.isArray(t.cards) ? t.cards.map(c => [((s.arena.header.abilities || [])[c[0]] || {}).id || String(c[0]), { have: c[1], used: c[2] }]) : Object.entries(t.cards || {});
    return el('div', { class: 'team' + (i === floor ? ' floor' : '') + (t.active ? '' : ' off'), style: { '--c': t.color } },
      el('div', {}, el('div', { class: 'name' }, el('span', {}, t.name)),
        st ? el('div', { class: 'btn-state ' + st.cls }, st.text) : null,
        cardRows.length ? el('div', { class: 'cards' }, cardRows.map(([id, c]) => `${abilityTitle(s, id)}: ${c.have}${c.used ? ` (вик. ${c.used})` : ''}`).join(' · ')) : null),
      el('div', { class: 'score' }, String(t.score)),
      opts.adjust ? el('div', { class: 'adj' },
        el('button', { class: 'small', title: `Відняти бали: ${t.name}`, 'aria-label': `Відняти бали: ${t.name}`, onclick: () => { const step = opts.step(); if (step !== null) opts.adjust(i, -step); } }, '−'),
        el('button', { class: 'small', title: `Додати бали: ${t.name}`, 'aria-label': `Додати бали: ${t.name}`, onclick: () => { const step = opts.step(); if (step !== null) opts.adjust(i, step); } }, '+')) : null);
  }));
}
function abilityTitle(s, id) {
  const h = s.arena && s.arena.header;
  const a = h && h.abilities && h.abilities.find(x => x.id === id);
  return (a && a.title) || id;
}
function clockView(t) {
  const ring = el('div', { class: 'ring' + (t && t.total ? '' : ' idle') });
  const e = el('span', { class: 'timer', id: 'timer' }, t ? fmtTime(t.left) : '—');
  if (t) { e.dataset.left = t.left; e.dataset.total = t.total || t.left || 1; e.dataset.running = t.running ? '1' : ''; e.dataset.at = App.fetchedAt || performance.now(); e._ring = ring; ring.style.setProperty('--p', t.total ? t.left / t.total : 1); }
  return el('div', { class: 'clock' }, ring, e);
}
function refreshClock(s) {
  const e = document.querySelector('#tab-game #timer'), a = s.arena;
  const t = a && (a.consult || a.timer);
  if (!e || !t) return;
  e.dataset.left = t.left; e.dataset.total = t.total || t.left || 1;
  e.dataset.running = t.running ? '1' : ''; e.dataset.at = App.fetchedAt;
}
function tickTimers() {
  if (Date.now() - App.lastOk >= 3500) return; // do not invent a countdown while disconnected
  for (const e of document.querySelectorAll('[data-left]')) {
    const left = e.dataset.running ? Math.max(0, Number(e.dataset.left) - (performance.now() - Number(e.dataset.at))) : Number(e.dataset.left);
    const text = fmtTime(left); if (e.textContent !== text) e.textContent = text;
    e.classList.toggle('low', left < 5000 && left > 0);
    if (e._ring) { e._ring.style.setProperty('--p', Math.min(1, left / Number(e.dataset.total))); e._ring.classList.toggle('low', left < 5000 && left > 0); }
  }
}
function stepInput(def) {
  const old = document.getElementById('adjStep');
  return el('label', { class: 'inline', title: 'На скільки змінюють рахунок кнопки − і +' }, 'Крок', el('input', { id: 'adjStep', type: 'number', value: old ? old.value : def, min: 1, max: 9999, style: { width: '86px' } }));
}
function stepValue(def) {
  const e = document.getElementById('adjStep'), value = Number(e ? e.value : def);
  if (!Number.isInteger(value) || value < 1 || value > 9999) { toast('Укажіть крок від 1 до 9999 цілими балами.'); if (e) e.focus(); return null; }
  return value;
}

// The dock keeps the actions of the current moment in one place at the bottom.
function setDock(content) {
  document.body.classList.toggle('has-dock', !!content);
  let d = document.getElementById('dock');
  if (!content) { if (d) d.remove(); return; }
  if (!d) { d = el('div', { id: 'dock', class: 'dock' }); document.body.append(d); }
  const inner = el('div', {}, content);
  d.replaceChildren(inner);
}
function key(label, k) { return [label, k ? el('kbd', {}, k) : null]; }

function renderGame(s) {
  const root = document.getElementById('tab-game');
  App.keys = {};
  if (s.persist && s.persist.recoveryFailed) { setDock(null); clearHostMedia(); root.replaceChildren(el('div', { class: 'panel' }, el('h2', {}, 'Попередню гру не відновлено'), el('p', { class: 'muted' }, 'Автоматичний запис і керування грою зупинено. Ви можете переглянути історію, підготувати сценарій та явно почати нову гру.'), el('button', { class: 'primary', onclick: () => showTab('library') }, 'Сценарії'))); return; }
  const active = document.activeElement;
  const focus = active && root.contains(active) && active.dataset.draft;
  const focusKey = active && (root.contains(active) || active.closest('#dock')) && active.dataset.focus;
  const selection = focus && active.selectionStart;
  const keep = root.querySelector('.journal'); const scroll = keep ? keep.scrollTop : 0;
  const mediaKey = s.arena ? `${scopeKey(s)}:${s.arena.q}` : '';
  if (mediaKey !== App.mediaKey) { clearHostMedia(); App.disclosures.delete(App.mediaKey + ':answer'); App.mediaKey = mediaKey; }
  const view = s.mode === 'lamp' ? renderLampMode(s) : s.mode === 'arena' ? renderArena(s) : renderClassic(s);
  root.replaceChildren(view);
  const j = root.querySelector('.journal'); if (j) j.scrollTop = scroll;
  if (focus) {
    const input = [...root.querySelectorAll('[data-draft]')].find(e => e.dataset.draft === focus);
    if (input) { input.focus({ preventScroll: true }); try { if (selection !== null) input.setSelectionRange(selection, selection); } catch (e) { /* number/color inputs */ } }
  } else if (focusKey) {
    const control = [...document.querySelectorAll('#tab-game [data-focus], #dock [data-focus]')].find(e => e.dataset.focus === focusKey);
    if (control && !control.disabled) control.focus({ preventScroll: true });
  }
}
function draftInput(key, attrs) {
  const value = String(attrs.value === undefined ? '' : attrs.value), old = App.drafts.get(key);
  const input = el('input', Object.assign({}, attrs, { value: old ? old.value : value, 'data-draft': key }));
  if (old && old.base !== value) { input.classList.add('conflict'); input.title = `На лампі зараз: ${value || 'не вказано'}. Ваше незбережене значення залишено.`; }
  input.addEventListener('input', () => { App.drafts.set(key, { value: input.value, base: old ? old.base : value }); input.classList.add('dirty'); });
  if (old) input.classList.add('dirty');
  return input;
}
function clearDraft(key, submitted) {
  const draft = App.drafts.get(key);
  if (draft && draft.value === submitted) App.drafts.delete(key);
}
function rememberSelect(input, key) {
  const stored = App.selections.get(key);
  if ([...input.options].some(o => o.value === stored && !o.disabled)) input.value = stored;
  input.addEventListener('change', () => App.selections.set(key, input.value));
  return input;
}
async function saveEntry(action, op, args, key, input) {
  const value = input.value;
  if (!input.checkValidity() || value !== '' && !Number.isFinite(Number(value))) { toast('Введіть допустиме число.', 3000, 'bad'); return; }
  const r = await action(op, args);
  if (r.ok) { clearDraft(key, value); render(); }
}
function clearHostMedia() {
  for (const entry of App.media.values()) {
    entry.active = false;
    for (const m of entry.node.querySelectorAll('audio,video')) { m.pause(); m.removeAttribute('src'); m.load(); }
    for (const url of entry.urls) URL.revokeObjectURL(url);
  }
  App.media.clear();
}
function hostMedia(key, list) {
  const prior = App.media.get(key); if (prior) return prior.node;
  const entry = { node: el('div', { class: 'media row' }), urls: [], active: true };
  App.media.set(key, entry);
  for (const md of list) {
    const placeholder = el('span', { class: 'pill' }, 'Завантаження медіа…'); entry.node.append(placeholder);
    if (md.type === 'text') {
      Media.text(md).then(text => { if (entry.active) placeholder.replaceWith(text !== null ? el('pre', { class: 'media-text' }, text) : el('span', { class: 'pill warn' }, 'Текстовий медіафайл не підготовлено')); }).catch(e => { if (entry.active) placeholder.textContent = e.message; });
      continue;
    }
    Media.url(md).then(url => {
      if (!entry.active) { if (url && url.startsWith('blob:')) URL.revokeObjectURL(url); return; }
      if (url && url.startsWith('blob:')) entry.urls.push(url);
      placeholder.replaceWith(url && ['image', 'video', 'audio'].includes(md.type) ? el(md.type === 'image' ? 'img' : md.type, { src: url, controls: md.type !== 'image', alt: md.alt || '', preload: 'metadata' }) : el('span', { class: 'pill warn' }, `Файлу ${md.src || (md.sha256 || '').slice(0, 8)} немає на цьому пристрої`));
    }).catch(() => { if (entry.active) placeholder.textContent = 'Медіа недоступне на цьому пристрої'; });
  }
  return entry.node;
}
function renderLampMode(s) { return renderClassic(s); }
function renderClassic(s) {
  setDock(null);
  const card = (n, title, text, go) => el('button', { class: 'choice', onclick: go },
    el('span', { class: 'choice-n' }, n), el('strong', {}, title), el('small', {}, text));
  return el('div', {}, el('div', { class: 'panel hero' },
    el('div', { class: 'eyebrow' }, 'Сценарії BrainRing'), el('h1', {}, 'З чого почнемо?'),
    el('p', { class: 'muted' }, 'Сценарій — це готова гра з раундами й питаннями. Команди, правила й рахунок веде лампа.'),
    el('div', { class: 'choices' },
      card('1', 'Запустити сценарій', 'Оберіть гру, уже збережену на лампі', () => showTab('library')),
      card('2', 'Створити нову гру', 'Редактор питань або імпорт JSON / JSONL', () => showTab('editor')),
      card('3', 'Класична гра й турнір', 'Звичайний брейн-ринг на кнопках', () => { location.href = '/arena'; }))), readinessPanel(s, null));
}

// ---------------------------------------------------------------- arena game
function rememberedDetails(key, className, label, children, forceOpen) {
  const details = el('details', { class: className, open: forceOpen || App.disclosures.get(key) === true },
    el('summary', { 'data-focus': key + ':summary' }, label), children);
  details.addEventListener('toggle', () => {
    if (!details.isConnected) return;
    if (!forceOpen) App.disclosures.set(key, details.open);
    if (!details.open) for (const media of details.querySelectorAll('audio,video')) media.pause();
  });
  return details;
}

// Going back is a controller transition, never the engine's "next" command:
// next on a resolved board question would silently select another cell.
function boardContinuation(source, result, question, phase) {
  const current = App.state, a = current && current.arena;
  if (!a || scopeKey(current) !== scopeKey(source) || a.block !== source.arena.block ||
      a.q !== question || a.phase !== phase || a.state !== 'running' ||
      !Number.isInteger(result.rev) || current.rev !== result.rev) {
    toast('Стан змінився. Перевірте поточне питання перед поверненням на поле.', 4000, 'bad');
    return null;
  }
  return current;
}
async function goToBoard(s, targetBlock) {
  const a = s.arena;
  if (a.paused) { toast('Продовжіть гру, щоб повернутися на поле.'); return; }
  if (a.state !== 'running') return;
  if (a.q < 0 || a.phase === 'resolved') return actionFor(s)('block', { block: targetBlock });
  let current = s;
  if (a.phase === 'ready') {
    const result = await actionFor(s)('unselect');
    if (result.ok) {
      current = boardContinuation(s, result, -1, 'idle');
      return current && targetBlock !== a.block ? actionFor(current)('block', { block: targetBlock }) : result;
    }
    if (result.err !== 'locked') return result;
    // Ready can also mean another circle, a used card or a false start. Only
    // the controller knows whether the selection is still untouched.
    current = boardContinuation(s, { rev: s.rev }, a.q, 'ready');
    if (!current) return result;
  }
  if (!await ask('Завершити питання й повернутися на поле?',
    'Поточне питання буде позначено як зігране. Уже нараховані бали залишаться. Незбережені відповіді не буде зараховано.',
    targetBlock === a.block ? 'На поле' : 'Перейти на інше поле')) return;
  const result = await actionFor(current)('question.close', { q: a.q });
  if (!result.ok) return result;
  const refreshed = boardContinuation(current, result, a.q, 'resolved');
  if (refreshed) return actionFor(refreshed)('block', { block: targetBlock });
}
function boardNavigation(s) {
  const a = s.arena;
  const pages = a.header.blocks.map((block, index) => ({ block, index })).filter(page => page.block.kind === 'board');
  return el('nav', { class: 'board-nav', 'aria-label': 'Ігрові поля' }, pages.map((page, i) => el('button', {
    class: 'board-page' + (page.index === a.block ? ' active' : ''),
    'aria-current': page.index === a.block ? 'page' : null,
    'data-focus': `${scopeKey(s)}:board-page:${page.index}`,
    disabled: a.paused || (page.index === a.block && a.q < 0),
    onclick: () => goToBoard(s, page.index)
  }, el('span', { class: 'page-number', 'aria-hidden': 'true' }, String(i + 1)), page.block.title || `Поле ${i + 1}`)));
}

function renderArena(s) {
  const act = actionFor(s);
  const a = s.arena, h = a.header || { blocks: [], abilities: [] };
  if (a.packageMissing) {
    setDock(null);
    return el('div', { class: 'panel' }, el('h2', {}, 'Сценарій недоступний після відновлення'),
      el('p', { class: 'muted' }, 'Рахунок збережено. Джерело сценарію не пройшло перевірку, тому продовжити гру неможливо. Завершіть її, щоб зберегти підсумки, або закрийте після перевірки рахунку.'),
      teamCards(s), el('div', { class: 'row' },
        el('button', { class: 'primary', onclick: () => act('session.finish') }, 'Завершити й зберегти підсумки'),
        el('button', { class: 'warn', onclick: async () => { if (await ask('Закрити відновлену гру?', 'Поточний сценарій буде закрито. Для збереження підсумків спочатку натисніть «Завершити».', 'Закрити', { danger: true })) act('session.close'); } }, 'Закрити сценарій')));
  }
  const block = h.blocks[a.block] || {};
  const finished = a.state === 'finished';
  const q = a.q;
  const boardMode = block.kind === 'board' && !finished;
  if (boardMode) loadBoardMetadata(s);
  App.keys.pause = finished ? null : () => act(a.paused ? 'session.resume' : 'session.pause');
  const chips = [el('span', { class: 'pill ' + (a.paused ? 'warn' : 'accent') }, finished ? 'Гру завершено' : a.paused ? 'Пауза' : PHASE_UA[a.phase] || a.phase)];
  if (q >= 0) {
    chips.push(el('span', { class: 'pill' }, QTYPE_UA[a.type] || a.type));
    if (!boardMode || !questionPresentation(s, q).hidePoints) chips.push(el('span', { class: 'pill' }, `ціна ${a.price}`));
  }
  if (a.circles > 1 && q >= 0) chips.push(el('span', { class: 'pill' }, `коло ${a.circle + 1}/${a.circles}`));
  if (a.consult) chips.push(el('span', { class: 'pill warn' }, `Допомога: ${s.teams[a.consult.team].name}`));
  if (a.rehearsal) chips.push(el('span', { class: 'pill warn', title: 'Репетиція не потрапляє в історію' }, 'репетиція'));
  const clock = a.consult || a.timer;
  const head = el('div', { class: 'stagehead' + (boardMode ? ' arena-stagehead' : '') },
    el('div', { class: 'grow' }, el('div', { class: 'eyebrow' }, a.title || a.scenario),
      el('h2', { class: 'title' }, block.title || ('Блок ' + (a.block + 1))), el('div', { class: 'sub' }, chips)),
    clock && (!boardMode || clock.total > 0 || clock.left > 0) ? clockView(clock) : null,
    finished ? null : el('button', { onclick: App.keys.pause, title: 'Клавіша P' }, a.paused ? 'Продовжити' : 'Пауза'));
  dock(s);
  const main = el('div', {});
  if (finished) main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'eyebrow' }, 'Фінал'), el('div', { class: 'qtext' }, a.rehearsal ? 'Репетицію завершено. Підсумки показано глядачам; репетиція не записується в історію.' : 'Гру завершено. Підсумки показано на публічному екрані й збережено в історії.'), resultsTable(s)));
  else if (q >= 0) main.append(questionPanel(s));
  else if (block.kind === 'board') main.append(boardPanel(s, block));
  else if (block.kind === 'info') main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'eyebrow' }, 'Інформаційний блок'), el('h2', {}, block.title || ''), el('div', { class: 'qtext' }, block.text || '')));
  else main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'qtext muted' }, 'Натисніть «Далі», щоб перейти до наступного питання.')));
  if (boardMode) {
    if (q >= 0) main.prepend(boardQuestionControls(s));
    const teams = el('div', { class: 'panel arena-teams' },
      el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Команди'), stepInput(100)),
      teamCards(s, { floor: a.phase === 'answer' ? a.player : -1, adjust: (t, d) => act('score.adjust', { team: t, delta: d, q }), step: () => stepValue(100) }));
    const tools = [gameControls(s, block)];
    if (a.abilities && a.abilities.length) tools.push(abilitiesPanel(s));
    tools.push(publicPanel(s), journalPanel(s));
    return el('div', { class: 'arena-stage ' + (q >= 0 ? 'is-question' : 'is-board') }, head, boardNavigation(s), main, teams,
      rememberedDetails(`${scopeKey(s)}:tools`, 'panel arena-tools', 'Керування грою', el('div', { class: 'arena-tools-content' }, tools)));
  }
  if (!finished) main.append(gameControls(s, block));
  if (a.abilities && a.abilities.length) main.append(abilitiesPanel(s));
  main.append(journalPanel(s));
  const side = el('div', { class: 'side' },
    el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Команди'), stepInput(100)),
      teamCards(s, { floor: a.phase === 'answer' ? a.player : -1, adjust: (t, d) => act('score.adjust', { team: t, delta: d, q }), step: () => stepValue(100) })),
    publicPanel(s));
  return el('div', {}, head, el('div', { class: 'layout' }, main, side));
}
// Main actions of the moment: verdict while a team answers, otherwise the next step.
function dock(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q;
  if (a.state === 'finished') { setDock([el('span', { class: 'grow muted' }, 'Гру завершено.'), el('button', { class: 'primary big', onclick: () => act('session.close') }, 'Закрити сценарій')]); return; }
  const items = [];
  if (a.phase === 'answer' && !a.paused) {
    const t = s.teams[a.player] || {};
    App.keys.ok = () => act('judge', { q, team: a.player, ok: true });
    App.keys.bad = () => act('judge', { q, team: a.player, ok: false });
    App.keys.primary = App.keys.ok;
    items.push(el('div', { class: 'who grow', style: { '--c': t.color } }, el('i'), `Відповідає: ${t.name || '?'}`),
      el('button', { class: 'ok big', onclick: App.keys.ok }, key('Вірно', '1')),
      el('button', { class: 'bad big', onclick: App.keys.bad }, key('Невірно', '0')));
  } else if (a.phase === 'open' && !a.paused && a.rules && a.rules.buzzer === false) {
    const choice = rememberSelect(el('select', { 'aria-label': 'Команда для ручної відповіді' }, el('option', { value: -1 }, 'Оберіть команду'),
      s.teams.map((t, i) => t.active && t.eligible !== false ? el('option', { value: i }, t.name) : null)), `${q}.manualTeam`);
    const judge = ok => { const team = Number(choice.value); if (team < 0) { toast('Оберіть команду, що відповідає.'); return; } act('judge', { q, team, ok }); };
    items.push(el('label', { class: 'inline grow' }, 'Ручний вибір відповідача', choice),
      el('button', { class: 'ok big', onclick: () => judge(true) }, 'Вірно'), el('button', { class: 'bad big', onclick: () => judge(false) }, 'Невірно'),
      el('button', { onclick: () => act('capture.close') }, 'Ніхто не відповів'));
  } else {
    const block = a.header.blocks[a.block] || {}, lastBlock = a.block + 1 >= a.header.blocks.length;
    const boardGrid = block.kind === 'board' && q < 0;
    const boardResolved = block.kind === 'board' && q >= 0 && a.phase === 'resolved';
    const nextQuestion = a.questions.some((row, i) => row[1] === a.block && !a.status[i] && (block.kind === 'board' || q < 0 || i > q));
    const canFinish = !a.paused && lastBlock && !nextQuestion && ['idle', 'resolved'].includes(a.phase);
    const label = a.paused ? 'Продовжити' : boardResolved ? 'Назад на поле' : canFinish ? 'Завершити гру' : boardGrid ? null : { idle: 'Далі', ready: { buzzer: 'Сигнал: відкрити прийом', cascade: 'Сигнал: відкрити прийом', written: 'Почати час на запис', numeric: 'Почати час на запис', auction: 'Почати ставки', info: 'Показано, далі', manual: 'Перейти до оцінювання' }[a.type] || 'Далі', resolved: 'Далі', writing: 'Зупинити час' }[a.phase];
    if (label) {
      App.keys.primary = !a.paused && boardResolved ? () => goToBoard(s, a.block) : canFinish ? async () => { if (await ask('Завершити гру?', a.rehearsal ? 'Показати підсумки репетиції? Вона не записується в історію.' : 'Показати підсумки глядачам і зберегти повний журнал гри?', 'Завершити')) act('session.finish'); } : () => act(a.paused ? 'session.resume' : 'next');
      items.push(el('button', { class: 'primary big', 'data-focus': `${scopeKey(s)}:${q}:primary`, onclick: App.keys.primary }, key(label, 'Пробіл')));
    }
    if (boardGrid && !a.paused && !canFinish) items.push(el('span', { class: 'muted board-instruction' }, nextQuestion ? 'Оберіть питання на полі' : 'Поле зіграно. Оберіть інше поле.'));
    if (a.phase === 'open') items.push(el('button', { class: 'big', onclick: () => act('capture.close') }, 'Ніхто не відповів'));
    items.push(el('span', { class: 'grow' }));
  }
  if (q >= 0 && a.type === 'cascade' && a.clues && a.clue + 1 < a.clues && ['ready', 'open', 'answer'].includes(a.phase)) items.push(el('button', { onclick: () => act('clue.next') }, 'Наступна підказка'));
  if (!a.paused && ((a.timer && a.timer.running && a.timer.left > 0) || (a.consult && a.consult.left > 0))) items.push(el('button', { onclick: () => act('timer.add', { seconds: 10 }), title: 'Додати 10 секунд до поточного таймера' }, '+10 с'));
  setDock(items.some(item => item && (item.tagName === 'BUTTON' || item.querySelector && item.querySelector('button'))) ? items : null);
}
function gameControls(s, block) {
  const act = actionFor(s);
  const a = s.arena, q = a.q, h = a.header || { blocks: [] };
  const row = el('div', { class: 'panel row' });
  if (q >= 0 && block.kind !== 'board') {
    row.append(...revealControls(s));
    if (a.phase !== 'resolved') row.append(el('button', { class: 'warn', onclick: () => act('question.close', { q }) }, 'Закрити питання'));
    if (a.phase === 'ready') row.append(el('button', { class: 'ghost', onclick: () => act('unselect') }, 'Повернутись до вибору'));
  }
  row.append(el('span', { class: 'grow' }));
  if (block.kind === 'board') row.append(el('label', { class: 'inline' }, 'Обирає', el('select', { onchange: e => act('chooser', { team: Number(e.target.value) }) },
    el('option', { value: -1 }, 'ведучий'), s.teams.map((t, i) => el('option', { value: i, selected: a.chooser === i }, t.name)))));
  row.append(el('label', { class: 'inline' }, 'Блок', el('select', { 'data-focus': `${scopeKey(s)}:block`, onchange: async e => {
    const select = e.target, target = Number(select.value);
    if (block.kind === 'board') { await goToBoard(s, target); if (select.isConnected && App.state.arena) select.value = String(App.state.arena.block); }
    else act('block', { block: target });
  } },
    h.blocks.map((b, i) => el('option', { value: i, selected: i === a.block }, `${i + 1}. ${b.title || b.kind}`)))));
  return row;
}
function revealControls(s) {
  const act = actionFor(s), a = s.arena, key = `${scopeKey(s)}:${a.q}`;
  return [el('button', { class: a.textShown ? 'on' : '', 'data-focus': key + ':text', onclick: () => act('reveal', { text: !a.textShown }), title: 'Показати або сховати текст питання на публічному екрані' }, a.textShown ? 'Текст показано' : 'Показати текст'),
    el('button', { class: a.answerShown ? 'on' : '', 'data-focus': key + ':reveal', onclick: () => act('reveal', { answer: !a.answerShown }), title: 'Показати або сховати відповідь на публічному екрані' }, a.answerShown ? 'Відповідь показано' : 'Показати відповідь')];
}
function boardQuestionControls(s) {
  const a = s.arena;
  return el('div', { class: 'panel row question-tools' },
    el('button', { class: 'ghost', disabled: a.paused, 'data-focus': `${scopeKey(s)}:${a.q}:back`, onclick: () => goToBoard(s, a.block) }, 'Назад на поле'),
    el('span', { class: 'grow' }), revealControls(s));
}
function publicPanel(s) {
  const act = actionFor(s);
  const a = s.arena, finished = a.state === 'finished';
  const views = ['auto', 'scores', 'board', 'blank', 'logo'];
  const cur = views.includes(a.view) ? a.view : 'auto';
  return el('div', { class: 'panel' }, el('h2', {}, 'Екран залу'),
    el('div', { class: 'seg', role: 'group', 'aria-label': 'Що показувати глядачам' }, views.map(v => el('button', { class: v === cur ? 'on' : '', onclick: () => act('view', { view: v }) },
      { auto: 'Авто', scores: 'Рахунок', board: 'Табло', blank: 'Чорний', logo: 'Логотип' }[v]))),
    el('p', { class: 'muted', style: { fontSize: '.85em', margin: '10px 0 12px' } }, '«Авто» показує те, що відбувається в грі. Перемикання вкладок пульту глядачі не бачать.'),
    finished ? el('button', { class: 'warn', onclick: () => act('session.close') }, 'Закрити сценарій') :
      el('button', { class: 'warn', onclick: async () => { if (await ask('Завершити гру?', 'Підсумки буде показано глядачам і збережено в історії. Продовжити цю гру потім не вийде.', 'Завершити гру')) act('session.finish'); } }, 'Завершити гру'));
}
function resultsTable(s) {
  const rank = s.teams.map((t, i) => ({ t, i })).sort((x, y) => y.t.score - x.t.score);
  return el('table', { style: { marginTop: '14px' } }, rank.map((r, n) => el('tr', {}, el('td', { style: { width: '40px' } }, String(n + 1)), el('td', {}, r.t.name), el('td', { style: { textAlign: 'right', fontWeight: 700 } }, String(r.t.score)))));
}
function originalPresentation(question) {
  const original = question && question.ext && question.ext.original_question;
  const result = {};
  if (!original || typeof original !== 'object') return result;
  if (typeof original.board_cell_label === 'string' || Number.isFinite(original.board_cell_label)) result.label = String(original.board_cell_label).slice(0, 80);
  if (typeof original.hide_points === 'boolean') result.hidePoints = original.hide_points;
  return result;
}
function questionPresentation(s, index, question) {
  const row = s.arena.questions[index] || [];
  const projected = { label: typeof row[5] === 'string' ? row[5] : '', hidePoints: row[6] === true };
  const fallback = App.boardMetadata && App.boardMetadata.key === scopeKey(s) && App.boardMetadata.cells.get(row[0]);
  const cached = question || App.questionCache[`${scopeKey(s)}:${index}`];
  return Object.assign(projected, fallback || {}, originalPresentation(cached));
}
function loadBoardMetadata(s) {
  // New controllers project a small, explicit presentation suffix. Older
  // controllers keep five-field tuples; read their authorized scenario once,
  // retaining only display labels. Nothing from this cache goes to the hall.
  if (s.arena.questions.some(row => row.length > 5)) return;
  const key = scopeKey(s);
  if (App.boardMetadata && App.boardMetadata.key === key) return;
  const metadata = { key, cells: new Map() };
  App.boardMetadata = metadata;
  BR.download(`scenario?id=${encodeURIComponent(s.arena.scenario)}`, 96 * 1024).then(text => {
    const pkg = BRPack.parse(text);
    if (pkg.id !== s.arena.scenario || !Array.isArray(pkg.blocks)) return;
    for (const block of pkg.blocks) for (const question of block.questions || []) {
      const presentation = originalPresentation(question);
      if (Object.keys(presentation).length) metadata.cells.set(question.id, presentation);
    }
    if (App.boardMetadata === metadata && scopeKey(App.state) === key && metadata.cells.size && App.tab === 'game') render();
  }).catch(() => { /* The controller's normal prices remain a usable fallback. */ });
}
function boardPanel(s, block) {
  const act = actionFor(s);
  const a = s.arena;
  const cols = block.columns || [], rows = block.rows || [];
  const grid = el('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, minmax(0, 1fr))` } });
  for (const c of cols) grid.append(el('div', { class: 'col' }, c));
  const byCell = {};
  a.questions.forEach((q, i) => { if (q[1] === a.block) byCell[q[2] + ',' + q[3]] = i; });
  let left = 0;
  for (let r = 0; r < rows.length; r++) for (let c = 0; c < cols.length; c++) {
    const i = byCell[c + ',' + r];
    if (i === undefined) { grid.append(el('div')); continue; }
    const st = Number(a.status[i]) & 3; if (!st) left++;
    const presentation = questionPresentation(s, i);
    const label = presentation.label || (presentation.hidePoints ? '?' : String(a.questions[i][4]));
    const description = `${cols[c] || ''} · ${label} · питання ${r + 1}${st === 1 ? ' (зіграно)' : st === 2 ? ' (анульовано)' : ''}`;
    grid.append(el('button', { class: `cell s${st}`, title: description, 'aria-label': description, 'data-focus': `${scopeKey(s)}:board-cell:${i}`, disabled: a.paused, onclick: async () => {
      if (st && !await ask('Зіграти питання повторно?', 'Бали попередньої гри цього питання залишаються в журналі.', 'Зіграти повторно')) return;
      act('select', { q: i, replay: st > 0 });
    } }, label));
  }
  const chooser = a.chooser >= 0 && s.teams[a.chooser] ? `Обирає: ${s.teams[a.chooser].name}` : 'Питання обирає ведучий';
  return el('div', { class: 'panel arena-board' }, el('div', { class: 'row board-instruction' },
    el('h2', { class: 'grow' }, 'Оберіть питання'), el('span', { class: 'muted' }, `${chooser} · залишилось ${left}`)), grid);
}
function questionPanel(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q;
  const block = a.header.blocks[a.block] || {}, boardMode = block.kind === 'board';
  const panel = el('div', { class: 'panel qcard' + (boardMode ? ' question-stage' : '') });
  const cacheKey = `${scopeKey(s)}:${q}`;
  const data = App.questionCache[cacheKey];
  const ref = a.questions[q] || [];
  const number = Number.isInteger(ref[3]) && ref[3] >= 0 ? ref[3] + 1 : q + 1;
  const category = boardMode ? (data && data.category) || (block.columns || [])[ref[2]] || '' : data && data.category;
  panel.append(el('div', { class: 'qmeta' }, boardMode ? [
    category ? el('span', { class: 'pill' }, category) : null,
    el('span', { class: 'eyebrow' }, `Питання ${number}`)
  ] : el('span', { class: 'eyebrow' }, `Питання ${a.qid || ref[0] || ''} (№${q + 1})`)));
  if (!data) {
    if (!App.questionPending.has(cacheKey) && !App.questionErrors[cacheKey]) {
      App.questionPending.add(cacheKey);
      BR.json('GET', `question?q=${q}&session=${encodeURIComponent(a.session)}&boot=${encodeURIComponent(s.boot)}`).then(r => {
        if (r.status !== 200 || !r.data) throw Error(explain(r));
        if (r.status === 200 && r.data && scopeKey(s) === scopeKey(App.state)) { App.questionCache[cacheKey] = r.data; if (App.tab === 'game') render(); }
      }).catch(() => { if (scopeKey(s) === scopeKey(App.state)) { App.questionErrors[cacheKey] = true; if (App.tab === 'game') render(); } }).finally(() => App.questionPending.delete(cacheKey));
    }
    panel.append(App.questionErrors[cacheKey] ? el('p', { class: 'row muted' }, 'Не вдалося прочитати питання. ', el('button', { onclick: () => { delete App.questionErrors[cacheKey]; render(); } }, 'Повторити')) :
      el('p', { class: 'row muted' }, el('span', { class: 'spinner' }), 'Завантаження питання…'));
  } else {
    if (boardMode) { if (data.title && ![category, `${category} · ${number}`, `Питання ${number}`].includes(data.title)) panel.append(el('h3', {}, data.title)); }
    else if (data.title || data.category) panel.append(el('h3', {}, [data.category, data.title].filter(Boolean).join(' · ')));
    if (data.text) panel.append(el('div', { class: 'qtext' }, data.text));
    if (data.clues) panel.append(el('ol', { class: 'clues' }, data.clues.map((c, i) => el('li', { class: i === a.clue ? 'cur' : '', style: { opacity: i <= a.clue ? 1 : .45 } }, `${c.text || ''}${c.price !== undefined ? ` · ${c.price}` : ''}`))));
    if (data.props) panel.append(el('div', { class: 'notes' }, 'Реквізит: ' + data.props));
    const media = data.media || [], questionMedia = media.filter(m => m.show !== 'answer' && m.show !== 'host');
    if (questionMedia.length) panel.append(hostMedia(cacheKey + ':question', questionMedia));
    const answer = [];
    if (data.answer) answer.push(el('div', { class: 'answer' }, 'Відповідь: ', el('b', {}, data.answer)));
    if (data.target !== undefined) answer.push(el('div', { class: 'answer' }, 'Правильне число: ', el('b', {}, String(data.target))));
    if (data.notes) answer.push(el('div', { class: 'notes' }, 'Для ведучого: ' + data.notes));
    const answerMedia = media.filter(m => m.show === 'answer' || m.show === 'host');
    if (answerMedia.length) answer.push(hostMedia(cacheKey + ':answer', answerMedia));
    if (answer.length) panel.append(rememberedDetails(cacheKey + ':answer', 'host-answer', 'Відповідь для ведучого', answer, a.answerShown));
  }
  if (['written', 'numeric', 'manual'].includes(a.type) && ['writing', 'entry'].includes(a.phase)) panel.append(entriesPanel(s));
  if (a.type === 'auction' && a.phase === 'bidding') panel.append(bidsPanel(s));
  if (a.type === 'auction' && a.phase === 'answer') {
    const bid = (a.entries.find(e => e.team === a.player) || {}).bid;
    panel.append(el('p', { class: 'qtext' }, `Грає ${s.teams[a.player].name}, ставка ${bid}`));
  }
  if (a.phase === 'resolved') panel.append(el('div', { class: 'row', style: { marginTop: '14px' } },
    el('button', { class: 'small', onclick: async () => { if (await ask('Анулювати питання?', 'Усі нарахування за нього буде скасовано компенсуючими записами. Питання позначиться як анульоване.', 'Анулювати', { danger: true })) act('question.void', { q }); } }, 'Анулювати питання'),
    el('button', { class: 'small', onclick: async () => { if (await ask('Скинути питання?', 'Питання повернеться в «не зіграно», нарахування за нього буде скасовано.', 'Скинути', { danger: true })) act('question.reset', { q }); } }, 'Скинути')));
  return panel;
}
function entriesPanel(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q, numeric = a.type === 'numeric';
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, numeric ? 'Число' : 'Оцінка')));
  s.teams.forEach((t, i) => {
    if (!t.active) return;
    const e = a.entries.find(x => x.team === i) || {};
    let cell;
    if (numeric) {
      const key = `${q}.value.${i}`, inp = draftInput(key, { type: 'number', step: 'any', value: e.value !== undefined ? e.value : '', style: { width: '140px' }, 'aria-label': `Число команди ${t.name}` });
      cell = el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => saveEntry(act, 'value', { q, team: i, value: inp.value === '' ? null : Number(inp.value) }, key, inp) }, 'Зберегти'));
    } else {
      const key = `${q}.points.${i}`, pts = draftInput(key, { type: 'number', value: e.mark === 'points' ? e.points : '', placeholder: 'бали', style: { width: '90px' }, 'aria-label': `Бали команди ${t.name}` });
      cell = el('div', { class: 'row' },
        el('button', { class: 'small ' + (e.mark === 'correct' ? 'ok' : ''), onclick: () => act('mark', { q, team: i, mark: 'correct' }) }, 'Вірно'),
        el('button', { class: 'small ' + (e.mark === 'wrong' ? 'bad' : ''), onclick: () => act('mark', { q, team: i, mark: 'wrong' }) }, 'Невірно'),
        pts, el('button', { class: 'small', onclick: () => saveEntry(act, 'mark', { q, team: i, mark: 'points', points: Number(pts.value || 0) }, key, pts) }, 'Бали'),
        el('button', { class: 'small ghost', title: 'Прибрати оцінку', onclick: () => act('mark', { q, team: i, mark: 'none' }) }, '×'));
    }
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, cell)));
  });
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, numeric ? 'Числа команд — бали за місцями нарахує лампа' : 'Оцінки команд'), table,
    el('p'), el('button', { class: 'primary', onclick: () => {
      if ([...App.drafts.keys()].some(k => k.startsWith(`${q}.`))) { toast('Спочатку збережіть введені числа / бали для кожної команди.', 4500, 'bad'); return; }
      act('entries.commit', { q }, 'Результати зафіксовано');
    } }, 'Зафіксувати результати'));
}
function bidsPanel(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q;
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, 'Ставка')));
  s.teams.forEach((t, i) => {
    if (!t.active) return;
    const e = a.entries.find(x => x.team === i) || {};
    const key = `${q}.bid.${i}`, inp = draftInput(key, { type: 'number', min: 0, max: 9999, value: e.bid !== undefined ? e.bid : '', style: { width: '110px' }, 'aria-label': `Ставка команди ${t.name}` });
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => saveEntry(act, 'bid', { q, team: i, value: inp.value === '' ? null : Number(inp.value) }, key, inp) }, 'Зберегти')))));
  });
  const choose = rememberSelect(el('select', {}, el('option', { value: -1 }, 'найвища ставка'), s.teams.map((t, i) => el('option', { value: i }, t.name))), `${q}.bidTie`);
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, 'Ставки — глядачі не бачать їх до закриття'), table, el('p'),
    el('div', { class: 'row' }, el('button', { class: 'primary', onclick: async () => {
      if ([...App.drafts.keys()].some(k => k.startsWith(`${q}.bid.`))) { toast('Спочатку збережіть введені ставки кожної команди.', 4000, 'bad'); return; }
      const r = await act('bids.close', { q, team: Number(choose.value) });
      if (r.err === 'tie') toast('Однакові ставки: оберіть команду в списку «При нічиї грає» й закрийте ще раз', 5000);
    } }, 'Закрити ставки'), el('label', { class: 'inline' }, 'При нічиї грає', choose)));
}
function abilitiesPanel(s) {
  const act = actionFor(s);
  const a = s.arena;
  const team = rememberSelect(el('select', { 'aria-label': 'Команда для карти' }, el('option', { value: -1 }, 'Оберіть команду'), s.teams.map((t, i) => el('option', { value: i }, t.name))), 'abilityTeam');
  const cardAction = (op, ab, extra) => { const selected = Number(team.value); if (selected < 0) { toast('Оберіть команду для карти.'); return; } act(op, Object.assign({ team: selected, ability: ab.id }, extra || {})); };
  const list = el('div', { class: 'grid2' });
  for (const ab of a.abilities) {
    list.append(el('div', { class: 'list item', style: { display: 'block' } }, el('b', {}, abilityTitle(s, ab.id)),
      el('div', { class: 'muted', style: { fontSize: '.86em', margin: '2px 0 8px' } }, `${EFFECT_UA[ab.effect] || ab.effect}${ab.value ? ' ' + ab.value : ''}${ab.cost ? ` · ціна ${ab.cost}` : ''}${ab.limit ? ` · ліміт ${ab.limit}` : ''}`),
      el('div', { class: 'row' },
        el('button', { class: 'small primary', onclick: () => cardAction('ability.use', ab) }, 'Застосувати'),
        ab.cost ? el('button', { class: 'small', onclick: () => cardAction('ability.buy', ab) }, 'Купити') : null,
        el('button', { class: 'small', onclick: () => cardAction('ability.grant', ab, { count: 1 }) }, 'Видати'))));
  }
  return el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Карти та допомоги'), el('label', { class: 'inline' }, 'Команда', team)), list);
}
function journalPanel(s) {
  const act = actionFor(s);
  const a = s.arena;
  const rows = a.journal.slice().reverse().map(e => el('tr', { class: e.undone ? 'undone' : '' },
    el('td', {}, KIND_UA[e.kind] || e.kind), el('td', {}, e.team >= 0 && s.teams[e.team] ? s.teams[e.team].name : ''),
    el('td', {}, e.delta ? (e.delta > 0 ? '+' : '') + e.delta : ''), el('td', { class: 'muted' }, e.q >= 0 && a.questions[e.q] ? a.questions[e.q][0] : ''),
    el('td', { style: { textAlign: 'right' } }, !e.undone && e.undoable !== false && ['award', 'penalty', 'falseStart', 'adjust', 'purchase', 'ability', 'grant'].includes(e.kind) ? el('button', { class: 'small ghost', onclick: () => act('undo', { seq: e.seq }, 'Скасовано') }, 'Скасувати') : '')));
  const d = el('details', { class: 'panel', open: App.journalOpen !== false }, el('summary', {}, 'Останні нарахування', el('span', { class: 'pill' }, String(a.journal.length))),
    el('p', { class: 'muted' }, 'Тут показано останні записи поточної гри. «Скасувати» додає компенсуючий запис; повний журнал завершеної гри — у вкладці «Історія».'),
    a.journal.length ? el('div', { class: 'journal' }, el('table', {}, rows)) : el('p', { class: 'muted' }, 'Тут з\'являтимуться нарахування, штрафи й корекції.'));
  d.addEventListener('toggle', () => { App.journalOpen = d.open; });
  return d;
}

// ------------------------------------------------------------------ readiness
// What the scenario needs versus what is connected. Only real problems are
// highlighted; a team without a button is allowed (manual or paper play).
function readinessPanel(s, teams) {
  const hw = s.hardware;
  if (!hw) return null;
  const btn = buttonsByTeam(s), list = teams || s.teams, wireless = hw.input !== 1;
  const rows = [];
  let problems = 0;
  list.forEach((t, i) => {
    const st = wireless ? buttonState(btn[i]) : { cls: 'ok', text: 'дротові входи', level: 0 };
    if (st.level) problems++;
    rows.push(el('div', {}, el('i', { class: 'dot', style: { background: t.color } }), el('div', { class: 'grow' }, el('div', {}, t.name), el('div', { class: 'btn-state ' + st.cls }, st.text))));
  });
  const host = (hw.buttons || []).find(b => b.role === 32);
  const extra = (hw.buttons || []).filter(b => b.role < 32 && b.role >= list.length).length;
  return el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Готовність обладнання'),
    el('span', { class: 'pill ' + (problems ? 'warn' : 'ok') }, problems ? `потрібна увага: ${problems}` : 'усе готово')),
    el('div', { class: 'ready' }, rows),
    el('p', { class: 'muted', style: { fontSize: '.86em', margin: '10px 0 0' } },
      [host ? `Кнопка ведучого ${host.linked ? 'на зв\'язку' : 'не на зв\'язку'}.` : 'Кнопку ведучого не прив\'язано (необов\'язково).',
        extra ? `Ще ${extra} кнопок прив'язано до команд, яких немає в цій грі — вони не заважають.` : '',
        'Кнопки, що сплять, прокидаються від натискання. Команда без кнопки може грати з ручним зарахуванням.'].filter(Boolean).join(' ')));
}

// ------------------------------------------------------------------ library & start
async function fileAction(action) {
  try { return await action(); } catch (e) { if (e.name !== 'AbortError') await notify('Не вдалося виконати дію з файлом', e.message || String(e)); return false; }
}
async function importScenario(name, text) {
  if (new TextEncoder().encode(text).length > 1024 * 1024) throw Error('Файл більший за 1 МБ. Сценарій на лампі має вміститися у 96 КБ JSONL.');
  const pkg = BRPack.parse(text), v = BRPack.validate(pkg);
  if (v.errors.length) throw Error(v.errors.slice(0, 20).join('\n'));
  if (window.Editor && await Editor.load(pkg, null, name)) {
    showTab('editor');
    if (v.warnings.length) toast(`Попереджень: ${v.warnings.length}. Перегляньте їх у редакторі.`);
  }
}
async function removeFile(kind, id, refresh, base) {
  return fileAction(async () => {
    const r = await BR.json('DELETE', `${kind}?${kind === 'history' ? 'file' : 'id'}=${encodeURIComponent(id)}${base === undefined ? '' : '&base=' + encodeURIComponent(base)}`);
    if (!r.ok) throw Error(explain(r));
    await refresh();
  });
}
function mediaPreparation() {
  if (App.mediaPreparation) return App.mediaPreparation;
  const status = el('p', { class: 'muted', role: 'status' }, 'На кожному комп’ютері або телефоні виберіть ті самі оригінальні файли. Вони впізнаються за хешем; сценарій не змінюється. Екран залу на цьому пристрої користується тим самим сховищем.');
  const input = el('input', { type: 'file', multiple: true, accept: 'image/*,audio/*,video/*,text/plain,.txt', 'aria-label': 'Підготувати медіафайли на цьому пристрої' });
  input.addEventListener('change', async () => {
    input.disabled = true;
    try {
      const result = await prepareMediaFiles(input.files, text => { status.textContent = text; });
      status.textContent = `Підготовлено файлів: ${result.added}.` + (result.failed.length ? '\nНе додано:\n' + result.failed.join('\n') : ' Тепер їх можна показувати на цьому пристрої.');
      clearHostMedia();
    } finally { input.disabled = false; input.value = ''; }
  });
  return App.mediaPreparation = el('div', { class: 'panel' }, el('h2', {}, 'Медіа на цьому пристрої'), status, input);
}
async function renderLibrary() {
  const root = document.getElementById('tab-library'), generation = App.libraryRequest = (App.libraryRequest || 0) + 1;
  root.replaceChildren(el('p', { class: 'muted', role: 'status' }, 'Завантажуємо сценарії…'));
  let lib;
  try { lib = await BR.scenarios(); if (lib.status !== 200) throw Error(explain(lib)); }
  catch (e) { if (generation === App.libraryRequest) root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати список сценаріїв. ', el('button', { onclick: renderLibrary }, 'Повторити'))); return; }
  if (generation !== App.libraryRequest) return;
  App.library = lib;
  const s = App.state || { teams: [] }, list = el('div', { class: 'list' });
  for (const sc of lib.scenarios || []) {
    const m = sc.meta || {};
    list.append(el('div', { class: 'item' },
      el('div', { class: 'grow' }, el('b', {}, m.title || sc.id), el('div', { class: 'muted', style: { fontSize: '.86em' } }, `${m.questions || 0} питань · ${Math.max(1, Math.round((m.size || 0) / 1024))} КБ · версія ${m.rev}`)),
      el('button', { class: 'primary', onclick: () => startScenario(sc.id, false) }, 'Почати гру'),
      el('button', { onclick: () => startScenario(sc.id, true), title: 'Пробний прогін: не потрапляє в історію' }, 'Репетиція'),
      el('button', { class: 'ghost', onclick: () => Editor.openRemote(sc.id, m.rev) }, 'Редагувати'),
      el('button', { class: 'ghost', onclick: () => fileAction(async () => saveText(sc.id + '.jsonl', await BR.download(`scenario?id=${encodeURIComponent(sc.id)}`, 96 * 1024), 'application/x-ndjson')) }, 'Завантажити'),
      el('button', { class: 'ghost', onclick: async () => {
        if (await ask(`Видалити «${m.title || sc.id}»?`, 'Сценарій буде видалено з лампи. Історія вже зіграних ігор залишиться.', 'Видалити', { danger: true })) removeFile('scenario', sc.id, renderLibrary, m.rev);
      } }, 'Видалити')));
  }
  if (!(lib.scenarios || []).length) list.append(el('div', { class: 'empty' }, 'На лампі ще немає сценаріїв. Створіть новий, імпортуйте файл або відкрийте приклад нижче.'));
  const file = window.brAndroidFiles ? el('button', { onclick: () => fileAction(async () => { const f = await brAndroidFiles.open(); await importScenario(f.name, f.text); }) }, 'Вибрати JSON / JSONL') :
    el('input', { type: 'file', accept: '.json,.jsonl,application/json,application/x-ndjson,text/plain', style: { maxWidth: '260px' } });
  if (!window.brAndroidFiles) file.addEventListener('change', () => fileAction(async () => {
    const f = file.files[0]; if (!f) return;
    try { if (f.size > 1024 * 1024) throw Error('Файл більший за 1 МБ'); await importScenario(f.name, await f.text()); } finally { file.value = ''; }
  }));
  const teamsBox = el('div', { class: 'grid2' }, s.teams.map((t, i) => el('div', { class: 'row' },
    el('input', { type: 'color', value: t.color, 'data-team': i, 'data-k': 'color', 'aria-label': `Колір команди ${i + 1}` }), el('input', { class: 'grow', value: t.name, 'data-team': i, 'data-k': 'name', maxlength: 80, 'aria-label': `Назва команди ${i + 1}` }))));
  const example = (name, title) => el('button', { class: 'ghost', onclick: () => fileAction(async () => {
    const r = await fetch(`${SCENARIO_BASE}/examples/${name}`); if (!r.ok) throw Error('Приклад недоступний'); await importScenario(name, await r.text());
  }) }, title);
  const exportSpec = async () => { const r = await fetch(SCENARIO_BASE + '/spec.md'); if (!r.ok) throw Error('Специфікація недоступна'); return saveText('BrainRing_Arena_format.md', await r.text(), 'text/markdown'); };
  root.replaceChildren(el('div', { class: 'layout' }, el('div', {},
    el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Сценарії на лампі'),
      el('button', { onclick: async () => { if (await Editor.load(BRPack.newPackage('new-game', 'Нова гра'), null, 'Нова гра')) showTab('editor'); } }, 'Створити новий')), list,
      el('p', { class: 'muted' }, `Вільно у сховищі лампи: ${Math.round(((lib.storage || {}).free || 0) / 1024)} КБ. Медіафайли зберігаються на пристроях ведучих.`)),
    el('div', { class: 'panel' }, el('h2', {}, 'Імпорт і приклади'),
      el('label', {}, 'Файл сценарію (JSON або JSONL)', file),
      el('p', { class: 'muted' }, 'Імпорт відкриває перевірений файл у редакторі. Збережіть його на лампу, коли підготовку завершено.'),
      el('div', { class: 'row' }, el('button', { class: 'ghost', onclick: () => fileAction(exportSpec) }, 'Специфікація формату'),
        el('button', { class: 'ghost', onclick: () => fileAction(async () => { const r = await fetch(SCENARIO_BASE + '/scenario.schema.json'); if (!r.ok) throw Error('Схема недоступна'); return saveText('brainring-arena.schema.json', await r.text(), 'application/json'); }) }, 'JSON Schema'),
        example('quick-quiz.json', 'Приклад: швидкий квіз'), example('arena-template.json', 'Приклад: велика гра'))), mediaPreparation()),
    el('div', { class: 'side' }, el('div', { class: 'panel' }, el('h2', {}, 'Команди нової гри'),
      el('label', { class: 'inline' }, el('input', { type: 'checkbox', id: 'usePackageTeams', checked: true }), 'Взяти команди зі сценарію, якщо вони там є'),
      el('p', { class: 'muted' }, 'Інакше гратимуть команди нижче. Додати або видалити команди перед грою можна в редакторі сценарію.'), teamsBox), readinessPanel(s, null))));
}
async function startScenario(id, rehearsal) {
  if (App.starting) return;
  App.starting = true;
  try {
    const s = App.state, context = scopeOf(s);
    if (s && s.persist && s.persist.recoveryFailed && !await ask('Почати нову гру після помилки відновлення?', 'Нова гра почнеться з нульового рахунку. Пошкоджений прогрес попередньої гри не продовжуватиметься.', 'Почати нову гру', { danger: true })) return;
    if (s && !(s.persist && s.persist.recoveryFailed) && s.mode === 'arena' && s.arena.state === 'running' && !await ask('Замінити поточну гру?', 'Незавершений сценарій буде закрито після перевірки нового. Збережена історія завершених ігор залишиться.', 'Закрити й почати', { danger: true })) return;
    const teams = (s ? s.teams : []).map((t, i) => {
      const n = document.querySelector(`[data-team="${i}"][data-k=name]`), c = document.querySelector(`[data-team="${i}"][data-k=color]`);
      return { name: n ? n.value.trim() : t.name, color: c ? c.value : t.color };
    });
    if (teams.some(t => !t.name)) { toast('Усі команди мають мати назву.', 3500, 'bad'); return; }
    const usePackage = document.getElementById('usePackageTeams');
    const args = { scenario: id, rehearsal, replace: !!(s && s.mode === 'arena'), epoch: Math.floor(Date.now() / 1000) };
    if (!(usePackage && usePackage.checked)) args.teams = teams;
    const r = await act('session.start', args, rehearsal ? 'Репетицію розпочато' : 'Гру розпочато', context);
    if (r.ok) showTab('game');
  } finally { App.starting = false; }
}

// ------------------------------------------------------------------ history
async function renderHistory() {
  const root = document.getElementById('tab-history');
  let h = { games: [] };
  try {
    let offset = 0;
    for (let guard = 0; guard < 256; guard++) {
      const page = await BR.json('GET', 'history?offset=' + offset);
      if (page.status !== 200 || !Array.isArray(page.games)) throw Error(explain(page));
      h.games.push(...page.games);
      if (page.next === undefined) break;
      if (!Number.isSafeInteger(page.next) || page.next <= offset || guard === 255) throw Error('Неповний список історії');
      offset = page.next;
    }
  } catch (e) { root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати історію. ', el('button', { onclick: renderHistory }, 'Повторити'))); return; }
  const games = (h.games || []).slice().sort((a, b) => ((b.summary || {}).epoch || 0) - ((a.summary || {}).epoch || 0));
  const list = el('div', { class: 'list' });
  for (const g of games) {
    const s = g.summary || {};
    const ranking = (s.teams || []).slice().sort((x, y) => y.score - x.score);
    list.append(el('div', { class: 'item' },
      el('div', { class: 'grow' }, el('b', {}, s.title || s.scenario), el('div', { class: 'muted', style: { fontSize: '.86em' } }, `${s.epoch ? new Date(s.epoch * 1000).toLocaleString('uk-UA') : ''} · зіграно ${s.played}/${s.questions}${s.cancelled ? `, анульовано ${s.cancelled}` : ''}`),
        el('div', { style: { marginTop: '4px' } }, ranking.map((t, i) => el('span', { class: 'pill' + (i === 0 ? ' accent' : ''), style: { marginRight: '6px' } }, `${i + 1}. ${t.name} — ${t.score}`)))),
      el('button', { class: 'ghost', onclick: () => fileAction(async () => saveText(`brainring-${g.file.replace(/\.jsonl?$/, '')}.jsonl`, await BR.download(`history?file=${encodeURIComponent(g.file)}`, 4 * 1024 * 1024), 'application/x-ndjson')) }, 'JSONL'),
      el('button', { class: 'ghost', onclick: () => fileAction(async () => saveText(`brainring-${g.file.replace(/\.jsonl?$/, '')}.csv`, historyCsv(await BR.download(`history?file=${encodeURIComponent(g.file)}`, 4 * 1024 * 1024)), 'text/csv')) }, 'CSV (Excel)'),
      el('button', { class: 'ghost', onclick: async () => { if (await ask('Видалити запис історії?', 'Запис буде видалено з лампи. Збережіть JSONL або CSV, якщо він ще знадобиться.', 'Видалити', { danger: true })) removeFile('history', g.file, renderHistory); } }, 'Видалити')));
  }
  if (!games.length) list.append(el('div', { class: 'empty' }, 'Ще немає завершених ігор. Гра потрапляє сюди після «Завершити гру»; репетиції не зберігаються.'));
  root.replaceChildren(el('div', { class: 'panel' }, el('h2', {}, 'Історія ігор'),
    el('p', { class: 'muted', style: { fontSize: '.9em' } }, 'Підсумки й повний журнал зберігаються на лампі. Перед видаленням збережіть JSONL або CSV; CSV відкривається в Excel чи Google Таблицях.'), list));
}
function historyCsv(text) {
  const lines = text.replace(/^\uFEFF/, '').split('\n').filter(l => l.trim()).map(l => JSON.parse(l));
  const sum = lines[0];
  if (!sum || !Array.isArray(sum.teams)) throw Error('Історія не містить підсумків команд');
  const cell = v => {
    let text = v === undefined || v === null ? '' : String(v);
    // Treat names and other text as text in spreadsheet import, including
    // names that start with a formula marker. Numeric scores stay numeric.
    if (typeof v === 'string' && /^[\s]*[=+\-@\t\r]/.test(text)) text = "'" + text;
    return '"' + text.replace(/"/g, '""') + '"';
  };
  const row = values => values.map(cell).join(';');
  const out = [row(['Команда', 'Бали'])];
  for (const t of sum.teams) out.push(row([t.name, t.score]));
  out.push('', row(['seq', 'дія', 'команда', 'бали', 'питання', 'скасовано']));
  for (const e of lines.slice(1)) out.push(row([e.seq, KIND_UA[e.kind] || e.kind, e.team >= 0 && sum.teams[e.team] ? sum.teams[e.team].name : '', e.delta, e.q, e.undone ? 'так' : '']));
  return '\uFEFF' + out.join('\r\n');
}

// Access and device configuration use the existing controller screens.
function renderDevices() {
  document.getElementById('tab-devices').replaceChildren(el('div', { class: 'panel' },
    el('h2', {}, 'Доступ і підключення'),
    el('p', { class: 'muted' }, 'Сценарії та головний пульт користуються одним доступом до лампи. Підключення командних кнопок, перевірка обладнання та доступ браузера знаходяться в головному пульті й застосунку Android.'),
    el('a', { href: '/arena' }, 'Відкрити головний пульт'), screensHelp()));
}

function renderSettings(s) {
  const root = document.getElementById('tab-settings');
  if (root.contains(document.activeElement) && document.activeElement.tagName !== 'BUTTON') return;
  const action = actionFor(s), active = s.mode === 'arena';
  root.replaceChildren(el('div', { class: 'layout' }, el('div', {},
    el('div', { class: 'panel' }, el('h2', {}, 'Команди сценарію'),
      el('div', { class: 'grid2' }, s.teams.map((t, i) => {
        const name = draftInput(`team.${i}.name`, { value: t.name, maxlength: 80, class: 'grow', 'aria-label': `Назва команди ${i + 1}` });
        const color = draftInput(`team.${i}.color`, { type: 'color', value: t.color, 'aria-label': `Колір команди ${i + 1}` });
        const save = async () => {
          const n = name.value.trim(), c = color.value;
          if (!n || [...n].length > 40 || new TextEncoder().encode(n).length > 96) { toast('Назва: 1–40 символів, до 96 байтів UTF-8.', 3000, 'bad'); return; }
          const initialScope = scopeKey(s);
          if (n !== t.name) {
            const r = await action('team.rename', { team: i, name: n }); if (!r.ok) return;
            clearDraft(`team.${i}.name`, name.value);
          }
          if (c !== t.color) {
            if (initialScope !== scopeKey(App.state)) { toast(ERR.stale, 3500, 'bad'); return; }
            const r = await actionFor(App.state)('team.color', { team: i, color: c }); if (!r.ok) return;
            clearDraft(`team.${i}.color`, color.value);
          }
          toast('Збережено'); renderSettings(App.state);
        };
        return el('div', { class: 'row' }, color, name, el('button', { class: 'small', disabled: !active, onclick: save }, 'Зберегти'),
          active ? el('label', { class: 'inline' }, el('input', { type: 'checkbox', checked: t.active, onchange: e => action('team.active', { team: i, on: e.target.checked }) }), 'грає') : null);
      })), el('p', { class: 'muted' }, active ? 'Нові команди можна додавати до поточної гри; вимкнена команда зберігає рахунок і журнал.' : 'Команди нової гри задаються в сценарії або перед запуском. Команди класичної гри налаштовуються у головному пульті.'),
      active ? el('button', { disabled: s.teams.length >= 32, onclick: () => action('team.add', { name: `Команда ${s.teams.length + 1}` }) }, 'Додати команду') : null),
    el('div', { class: 'panel' }, el('h2', {}, 'Правила й обладнання'),
      el('p', { class: 'muted' }, 'Правила сценарію — у редакторі. Налаштування класичної гри, режим світильника, мережа та кнопки — у головному пульті й Android.'),
      el('a', { href: '/arena' }, 'Відкрити головний пульт'))),
    el('div', { class: 'side' }, el('div', { class: 'panel' }, el('h2', {}, 'Екран залу'), screensHelp()), readinessPanel(s, null))));
}

// ------------------------------------------------------------------ public screen & monitors
async function openPublicScreen() {
  if (Native.on) {
    const r = Native.call('showPublic');
    if (r) toast(r, 6000);
    return;
  }
  // Open during the original click, before requesting display permission.
  // Awaiting getScreenDetails first can exhaust transient user activation and
  // make even the manual fallback a blocked popup.
  const w = window.open('/arena/scenarios/public', 'brainring-public', 'width=1280,height=720');
  if (!w) { notify('Браузер заблокував вікно', 'Дозвольте спливаючі вікна для адреси лампи (значок у рядку адреси) і натисніть «Екран залу ↗» ще раз. Або відкрийте http://brainring.local/arena/scenarios/public вручну.'); return; }
  if ('getScreenDetails' in window && window.isSecureContext) {
    try {
      const details = await window.getScreenDetails();
      const target = details.screens.find(x => x !== details.currentScreen) || details.currentScreen;
      if (target && !w.closed) {
        w.moveTo(target.availLeft, target.availTop);
        w.resizeTo(target.availWidth, target.availHeight);
        toast(`Екран залу відкрито. Перевірте розташування на «${target.label || 'моніторі'}» та натисніть «На весь екран».`, 5000); return;
      }
    } catch (e) { /* permission denied or placement unavailable: use opened window */ }
  }
  if (!w.closed) toast('Перетягніть вікно на проектор і натисніть у ньому «На весь екран» (або F11).', 6000);
}
function screensHelp() {
  if (Native.on) return el('div', {},
    el('p', {}, 'Екран залу показує лише те, що можна бачити гравцям: без відповідей до показу, без ставок до закриття, без нотаток ведучого.'),
    el('p', { class: 'muted' }, 'З телефона його можна вивести на телевізор чи проектор, підключений кабелем (USB‑C → HDMI) або як бездротовий екран Android. На комп\'ютері відкрийте адресу лампи /arena/scenarios/public.'),
    el('button', { onclick: openPublicScreen }, 'Вивести на другий екран'));
  const secure = window.isSecureContext, api = 'getScreenDetails' in window;
  return el('div', {},
    el('p', {}, 'Екран залу показує лише те, що можна бачити гравцям: без відповідей до показу, без ставок до закриття, без нотаток ведучого.'),
    el('p', { class: 'muted' }, secure && api ? 'Браузер підтримує автоматичне розміщення на другому моніторі: натисніть «Екран залу ↗» і дозвольте доступ до екранів.' :
      'Лампа працює через HTTP у локальній мережі, а автоматичне розміщення вікон на моніторах браузери дозволяють лише для HTTPS. Тому: натисніть «Екран залу ↗», перетягніть вікно на проектор і натисніть «На весь екран».'),
    el('button', { onclick: openPublicScreen }, 'Відкрити публічний екран'));
}

document.addEventListener('DOMContentLoaded', boot);
