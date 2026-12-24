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
const EFFECT_UA = { block: 'блокування суперників', multiplier: 'множник балів', shield: 'захист від штрафу', extraAttempt: 'додаткова спроба', extraTime: 'додатковий час', consult: 'допомога наставника', bonus: 'бонус', manual: 'ручна дія' };
const App = { state: null, rev: -1, tab: 'game', questionCache: {}, questionErrors: {}, questionPending: new Map(), drafts: new Map(), selections: new Map(), disclosures: new Map(), media: new Map(), library: null, lastOk: 0, pollTimer: null, polling: null, pollAgain: false, epoch: 0, hello: null, primary: null, keys: {}, busy: false };
function scopeOf(s) { return { boot: s && s.boot, session: s && s.arena ? s.arena.session : 0, expectedRev: s && s.rev }; }
function scopeKey(s) { const x = scopeOf(s); return `${x.boot}:${x.session}`; }
function newPlay(old, next, offline) {
  const a=old?.arena, b=next?.arena;
  if (!a || !b || a.q !== b.q) return true;
  if (a.play || b.play) return a.play !== b.play;
  // Old lamps cannot identify a replay directly. A reconnect with a different
  // revision, or game progression past a finished question, is not proof
  // that an unsubmitted value still belongs to this round.
  return offline && old.rev !== next.rev || a.phase === 'resolved' && b.phase !== 'resolved' ||
    a.q >= 0 && a.status?.[a.q] !== b.status?.[a.q] ||
    next.rev > old.rev + 1 && a.journalTotal !== b.journalTotal;
}
function actionFor(s) { const context = scopeOf(s); return (op, args, okText) => act(op, args, okText, context); }

async function boot() {
  clearTimeout(App.offlineTimer);
  let hello = null;
  for (let attempt = 0; attempt < 3 && !hello; attempt++) {
    try { const r = await BR.json('GET', 'hello'); if (r.status === 200) hello = r; else if (r.status === 401) return pairing(); else await sleep(800); } catch (e) { await sleep(800); }
  }
  if (!hello) { offline(); return; }
  App.hello = hello;
  if (location.hash === '#expired') {
    history.replaceState(null, '', location.pathname);
    setTimeout(() => toast('Посилання з телефону вже використане або застаріле. Відкрийте пульт з телефону ще раз або запросіть доступ.', 7000), 300);
  }
  if (!hello.authorized) return pairing();
  document.getElementById('pairing').classList.add('hidden');
  document.getElementById('app').classList.remove('hidden');
  if (App.booted) { showTab(App.tab); poll(true); return; }
  App.booted = true;
  for (const b of document.querySelectorAll('#tabs button')) b.addEventListener('click', () => showTab(b.dataset.tab));
  document.getElementById('openPublic').addEventListener('click', openPublicScreen);
  if (BR.channel) BR.channel.onmessage = event => {
    const d = event.data || {};
    if (d.tvStatus) { App.tv = Object.assign({ at: Date.now() }, d.tvStatus); tvPaint(); return; }
    if (d.sound) { soundResult(d.sound); return; }
    if (d.questionVideoError) {
      const error = d.questionVideoError, s = App.state;
      if (s?.arena && !s.arena.paused && s.boot === error.boot && s.arena.session === error.session && s.arena.q === error.q)
        toast('У вікні залу не вдалося показати відео. Прочитайте питання вголос або призупиніть гру.', 7000, 'bad');
      return;
    }
    if (d.tv || d.tvAsk || d.soundCheck) return;
    if (d.media) { App.program = null; clearHostMedia(); if (App.state) render(); }
    poll(true);
  };
  document.addEventListener('click', releaseFocus, true);
  document.addEventListener('keydown', hotkey);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) poll(true); });
  showTab(location.hash.slice(1) || 'game');
  poll();
  setInterval(tickTimers, 100);
  setInterval(() => setConn(Date.now() - App.lastOk < 3500), 500);
}
function accessView(...content) {
  return el('div', { class: 'center' }, el('div', { class: 'panel access' },
    el('div', { class: 'access-logo' }, el('i', { 'aria-hidden': 'true' }), el('b', {}, 'Brain', el('em', {}, 'Ring'))),
    el('div', { class: 'access-inner' }, ...content)));
}
// The lamp did not answer at all: explain and keep retrying by itself.
function offline() {
  document.getElementById('app').classList.add('hidden');
  const box = document.getElementById('pairing'); box.classList.remove('hidden');
  box.replaceChildren(accessView(
    el('h1', {}, 'Немає зв’язку з лампою'),
    el('p', {},  
      'Перевірте, що лампа увімкнена, а цей пристрій у тій самій мережі Wi‑Fi. Адреса пульта: brainring.local/arena (або IP лампи, його показує застосунок).'),
    el('p', { class: 'access-status', role: 'status' }, el('span', { class: 'spinner' }), 'Повторюємо з’єднання автоматично…'),
    el('button', { class: 'primary', onclick: () => boot() }, 'Спробувати зараз')));
  clearTimeout(App.offlineTimer); App.offlineTimer = setTimeout(boot, 5000);
}
// One login screen for every lamp version (see Access in api.js).
function pairing() {
  if (App.pairing) return;
  App.pairing = true; App.lastOk = 0; App.epoch++; App.rev = -1; App.renderFailed = true;
  clearTimeout(App.checkTimer); App.check = null;
  App.keys = {}; setDock(null); clearHostMedia();
  if (window.Editor) Editor.clearPreviews();
  // Drop the lamp snapshot and ephemeral answers immediately on revocation.
  // Do not discard the operator's unsaved editor work on this computer.
  App.state = App.pkgInfo = App.tv = App.program = App.classic = App.signal = null;
  invalidateLibrary(); App.homeTeams = App.preferred = null; App.homeTeamsEdited = false; App.usePackageTeams = true;
  App.questionCache = {}; App.questionErrors = {}; App.questionPending = new Map();
  App.selections.clear(); App.disclosures.clear();
  for (const n of document.querySelectorAll('#banners,#tab-history,#tab-library,#settings-content')) n.replaceChildren();
  for (const m of document.querySelectorAll('.modal')) { m.dispatchEvent(new Event('dismiss')); m.remove(); }
  document.getElementById('tab-game').replaceChildren();
  document.getElementById('toasts')?.replaceChildren();
  document.title = 'BrainRing · Вхід';
  document.getElementById('app').classList.add('hidden');
  const box = document.getElementById('pairing'); box.classList.remove('hidden');
  const body = el('div', { class: 'access-body' }), status = el('p', { class: 'access-status', role: 'status' });
  let timer = null, busy = false;
  const finish = () => { clearTimeout(timer); App.pairing = false; box.classList.add('hidden'); box.replaceChildren(); boot(); };
  const show = async step => {
    clearTimeout(timer);
    if (step.done) return finish();
    status.textContent = step.message || '';
    if (step.mode === 'code') {
      const inputs = [0, 1, 2, 3].map(i => el('input', { inputmode: 'numeric', maxlength: 1, autocomplete: 'one-time-code', 'aria-label': `Цифра ${i + 1}` }));
      const submit = async () => {
        const digits = inputs.map(i => i.value).join('');
        if (digits.length < 4 || busy) return;
        busy = true; status.textContent = 'Перевіряємо…';
        const r = await Access.code(digits); busy = false;
        if (r.done) return finish();
        status.textContent = r.message; inputs.forEach(i => { i.value = ''; }); inputs[0].focus();
      };
      inputs.forEach((input, i) => {
        input.addEventListener('input', () => { input.value = input.value.replace(/\D/g, '').slice(-1); if (input.value && inputs[i + 1]) inputs[i + 1].focus(); submit(); });
        input.addEventListener('keydown', e => { if (e.key === 'Backspace' && !input.value && inputs[i - 1]) inputs[i - 1].focus(); });
        input.addEventListener('paste', e => { const d = (e.clipboardData.getData('text') || '').replace(/\D/g, '').slice(0, 4); if (d.length === 4) { e.preventDefault(); d.split('').forEach((c, n) => { inputs[n].value = c; }); submit(); } });
      });
      body.replaceChildren(el('p', {}, 'На телефоні відкрийте BrainRing → ', el('b', {}, 'Налаштування → Пульт на комп’ютері'), '. Введіть тут чотиризначний код із телефона.'),
        el('div', { class: 'code', id: 'code' }, inputs));
      inputs[0].focus();
    } else if (step.mode === 'request') {
      body.replaceChildren(el('p', {}, 'Відкрийте BrainRing на телефоні ведучого. Надішліть запит із цього вікна й підтвердьте його на телефоні.'),
        el('button', { class: 'primary big', id: 'accessRequest', onclick: async e => { e.target.disabled = true; show(await Access.request()); } }, 'Запросити доступ'));
    } else if (step.mode === 'waiting') {
      body.replaceChildren(el('p', {}, 'Звірте код із тим, що на телефоні ведучого. Якщо коди збігаються, натисніть на телефоні ', el('b', {}, '«Дозволити»'), '.'),
        el('div', { class: 'access-code', 'aria-label': 'Код для порівняння' }, String(step.code || '')));
      if (!step.message) status.textContent = 'Чекаємо на підтвердження…';
      timer = setTimeout(async () => show(await Access.resume()), 1500);
    } else {
      body.replaceChildren(el('p', {}, 'Лампа не відповідає. Перевірте, що вона увімкнена, а цей пристрій у тій самій мережі Wi‑Fi.'),
        el('button', { class: 'primary', onclick: async () => show(await Access.resume()) }, 'Спробувати ще раз'));
      timer = setTimeout(async () => show(await Access.resume()), 4000);
    }
  };
  box.replaceChildren(accessView(
    el('h1', {}, 'Пульт ведучого'), body, status,
    el('a', { class: 'access-hall', href: SCENARIO_BASE + '/public' }, el('i', { 'aria-hidden': 'true' }), 'Відкрити лише екран залу')));
  body.replaceChildren(el('p', { class: 'muted' }, 'З’єднуємося з лампою…'));
  Access.resume().then(show);
}

// ------------------------------------------------------------------ polling
async function poll(now) {
  clearTimeout(App.pollTimer);
  if (App.pairing) return;
  if (App.polling) { if (now) App.pollAgain = true; return App.polling; }
  let started, ok;
  App.polling = (async () => {
    do {
      App.pollAgain = false;
      const epoch = App.epoch;
      started = performance.now(); ok = false;
      try {
        // Cheap poll: an unchanged revision of this lamp boot answers {same:true}.
        const save = App.state?.persist;
        const known = App.rev >= 0 && App.state ? `?rev=${App.rev}&boot=${App.state.boot}` +
          (save ? '&persist=' + (save.pending ? 2 : save.ok ? 1 : 0) : '') +
          '&timerGate=' + (App.state.arena?.timerCorrectionPending === true ? 1 : 0) +
          (App.state.hardware?.sig ? '&hw=' + App.state.hardware.sig : '') : '';
        const r = await BR.json('GET', 'state' + known);
        // A GET started before command completion cannot confirm its result.
        if (epoch !== App.epoch) continue;
        if (r.status === 401) { App.lastOk = 0; pairing(); return; }
        if (performance.now() - started >= 3500 || (r.status === 204 || r.same) &&
            (!known || App.rev < 0 || r.rev != null && r.rev !== App.rev || r.boot != null && r.boot !== App.state.boot)) {
          App.lastOk = 0; throw Error('stale snapshot');
        }
        if (r.status === 409 && r.err === 'other_mode_active') {
          App.lastOk = 0; App.otherMode = true; setConn(false); continue;
        }
        if (r.status !== 200 && r.status !== 204) throw Error(explain(r));
        // Another screen lacks a picture: this computer may have it.
        if (r.relay) { delete r.relay; Relay.serve(); }
        if (r.status === 200 && !r.same) {
          if (!Array.isArray(r.teams) || !Number.isInteger(r.rev) || r.rev < 0 ||
              App.state && r.boot === App.state.boot && r.rev < App.state.rev) throw Error('bad state');
          // Elapsed timer values change on every snapshot. Rebuilding controls
          // for those alone loses keyboard focus and closes open selectors.
          // Each accepted press is saved a moment later. While that goes well and
          // nothing on screen waits for it, it is not a reason to rebuild either.
          const quietSave = value => value?.persist && (value.persist.pending || value.persist.ok) &&
            value.arena?.state === 'running' && !value.arena.paused;
          const hideSave = quietSave(App.state) && quietSave(r);
          const visualState = value => JSON.stringify(value, (key, item) =>
            key === 'left' || key === 'hardware' || hideSave && key === 'persist' ? undefined : item);
          const unchanged = !App.renderFailed && App.state && !App.state.hardware === !r.hardware && visualState(App.state) === visualState(r);
          if (App.state && r.boot !== App.state.boot) invalidateLibrary();
          if (scopeKey(r) !== scopeKey(App.state)) {
            for (const note of document.querySelectorAll('#toasts .library-added')) note.remove();
            App.questionCache = {}; App.questionErrors = {}; App.questionPending = new Map(); App.drafts.clear(); App.selections.clear(); App.disclosures.clear(); clearHostMedia();
          } else if (r.arena && App.state?.arena && newPlay(App.state, r, document.getElementById('conn').dataset.connection !== 'online')) {
            let discarded = false;
            for (const map of [App.drafts, App.selections]) for (const key of map.keys()) {
              if (/^\d+\./.test(key)) { map.delete(key); discarded = true; }
            }
            const previous = scopeKey(App.state) + ':' + App.state.arena.q;
            App.disclosures.delete(previous + ':answer'); App.disclosures.delete(previous + ':fix');
            if (discarded) toast('Розіграш змінився. Незбережені значення попереднього розіграшу не надсилались.', 5000);
          }
          App.receipt = observedAward(App.state, r);
          if (App.state && r.rev !== App.state.rev) BR.channel?.postMessage({ hallRev: r.rev });
          App.state = r; App.rev = r.rev; App.fetchedAt = (started + performance.now()) / 2; // when the lamp read its clock
          App.lastOk = Date.now();
          try {
            if (unchanged) { refreshClock(r); refreshButtons(r); } else render();
            App.renderFailed = false;
          } catch (error) {
            App.renderFailed = true; App.rev = -1; App.lastOk = 0;
            throw error;
          }
        }
        App.lastOk = Date.now(); App.otherMode = false; setConn(true); ok = true;
        checkSignal();
        if (App.classic && App.tab === 'game' &&
            (App.classic.rev !== App.rev || performance.now() - App.classic.at > 1600)) readClassic(App.state, App.classic);
      } catch (e) { App.otherMode = false; setConn(Date.now() - App.lastOk < 3500); }
    } while (App.pollAgain);
  })();
  try { await App.polling; }
  finally { App.polling = null; if (!App.pairing) App.pollTimer = setTimeout(poll, BR.pollDelay(App.tab === 'game' && App.state?.arena, ok, performance.now() - started, false, document.hidden)); }
}
function setConn(ok) {
  const c = document.getElementById('conn');
  if (!c) return;
  if (!ok) App.rev = -1; // recovery requires a full snapshot, not a revision-only reply
  const waiting = !ok && App.otherMode;
  const status = ok ? 'online' : waiting ? 'waiting' : 'offline';
  if (!ok) {
    App.signal = null;
    paintSignal();
  }
  if (c.dataset.connection === status) return;
  c.dataset.connection = status;
  c.dataset.short = ok ? 'Онлайн' : waiting ? 'Зайнято' : 'Офлайн';
  c.replaceChildren(el('i', { class: 'dot ' + (ok ? 'ok' : waiting ? 'warn' : 'bad') }),
    el('span', { class: 'label' }, ok ? 'Лампа на зв’язку' : waiting ? 'Лампа зайнята' : 'Немає зв’язку'));
  const banner = document.getElementById('recovery');
  banner.classList.toggle('hidden', ok);
  banner.textContent = ok ? '' : waiting ? 'На лампі триває інша гра. Пульт стане доступним автоматично, коли її завершать.' :
    'Відновлюємо зв’язок із лампою. Дії зупинено до оновлення даних.';
  for (const n of document.querySelectorAll('#tab-game, #dock, #banners')) n.inert = !ok;
  c.title = ok ? 'Лампа на зв’язку' : banner.textContent;
  if (!ok) for (const entry of App.media.values()) for (const media of entry.node.querySelectorAll('audio,video')) media.pause();
}
// The POST may already have succeeded. Only retry the read, never the command.
async function confirmState() {
  App.rev = -1;
  const epoch = App.epoch;
  await poll(true);
  if (App.rev < 0 && !App.pairing && !App.otherMode && epoch === App.epoch && App.lastOk && Date.now() - App.lastOk < 3500) {
    await new Promise(resolve => setTimeout(resolve, 180));
    if (App.rev < 0 && !App.pairing && epoch === App.epoch) await poll(true);
  }
  if (App.rev < 0 && epoch === App.epoch && !App.pairing) { App.lastOk = 0; setConn(false); }
}
async function act(op, args, okText, context) {
  if (App.busy) {
    const note = document.getElementById('sending');
    if (note) note.textContent = 'Зачекайте: попередня дія ще виконується.';
    return { ok: false, err: 'busy' };
  }
  if (App.pairing || App.rev < 0 || !App.state || Date.now() - App.lastOk >= 3500) { toast('Немає свіжого стану лампи. Зачекайте відновлення зв\'язку.', 3500, 'bad'); return { ok: false, err: 'network' }; }
  if (App.state.persist && App.state.persist.recoveryFailed && op !== 'session.start') { toast('Збережену гру не вдалося відновити. Почніть нову лише після перевірки підсумків.', 5000, 'bad'); return { ok: false, err: 'recovery' }; }
  context = context || scopeOf(App.state);
  const latest = scopeOf(App.state);
  if (context.boot !== latest.boot || context.session !== latest.session || context.expectedRev !== latest.expectedRev) {
    toast(ERR.stale, 3500, 'bad'); return { ok: false, err: 'stale' };
  }
  App.busy = true; document.body.classList.add('command-pending');
  const sending = document.getElementById('sending');
  const progress = setTimeout(() => { if (sending) sending.textContent = 'Очікуємо підтвердження…'; }, 900);
  try {
    const r = await BR.cmd(op, Object.assign({}, args || {}, context));
    if (r.status === 401) { pairing(); return r; }
    if (!r.ok) toast(op === 'unselect' && r.err === 'locked' ? 'Питання вже розпочато. Завершіть його перед поверненням на поле.' : explain(r), 4500, 'bad'); else if (okText) toast(okText);
    App.epoch++;
    await confirmState();
    if (op === 'judge' && args?.ok && r.ok) returnAfterAward(App.state, r.rev, args.q);
    return r;
  } finally {
    App.busy = false; document.body.classList.remove('command-pending');
    clearTimeout(progress);
    if (sending) sending.textContent = '';
  }
}
function showTab(t) {
  if (!document.getElementById('tab-' + t)) t = 'game';
  if (App.tab === 'game' && t !== 'game') clearHostMedia();
  if (App.tab === 'editor' && t !== 'editor' && window.Editor) Editor.clearPreviews();
  // Do not restore the bottom of a previous round over a new recovery
  // checkpoint. The browser may restore scroll *after* the first render.
  if ('scrollRestoration' in history) history.scrollRestoration = t === 'game' ? 'manual' : 'auto';
  App.tab = t; if (location.hash !== '#' + t) history.replaceState(null, '', '#' + t);
  for (const b of document.querySelectorAll('#tabs button')) {
    b.classList.toggle('active', b.dataset.tab === t);
    if (b.dataset.tab === t) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current');
  }
  for (const s of document.querySelectorAll('main > section')) s.classList.toggle('hidden', s.id !== 'tab-' + t);
  if (t === 'settings' && !writingRules) loadLibrary(true);
  if (t === 'library') renderLibrary();
  if (t === 'history') renderHistory();
  if (t === 'editor' && window.Editor) Editor.show();
  render();
  window.scrollTo(0, 0);
}

// ------------------------------------------------------------------ keyboard
// Space/Enter advances, but is NEVER a judgement. An active native button
// keeps its own Space/Enter semantics. Ignore auto-repeat across phase changes.
// A mouse or finger leaves the focus on the button it pressed, and Space would
// press that button again instead of the one labelled «Пробіл». Keyboard and
// screen-reader activation (detail 0) keeps its place.
function releaseFocus(e) {
  if (!e.detail) return;
  const control = e.target.closest?.('button,summary,a[href]');
  if (control?.closest('#tab-game,#dock,#banners,header,#tabs') && document.activeElement === control) control.blur();
}
function hotkey(e) {
  if (App.pairing || Date.now() - App.lastOk >= 3500 || e.ctrlKey || e.metaKey || e.altKey || e.isComposing || App.tab !== 'game' || document.querySelector('.modal')) return;
  const advance = e.key === ' ' || e.key === 'Enter';
  if (advance && e.repeat && e.target.closest?.('#tab-game button, #dock button')) { e.preventDefault(); return; }
  const path = e.composedPath ? e.composedPath() : [e.target];
  const inside = selector => path.some(t => t && t.closest && t.closest(selector));
  if (path.some(t => t && t.isContentEditable) || inside('input,textarea,select,video,audio,[role="textbox"],[role="combobox"]')) return;
  const k = e.key.toLowerCase();
  // A button reached with Tab owns Space and Enter, but the verdict
  // digits and P must keep working. Near a score, digits could mean the score.
  if (inside('button,summary,a[href],label,[role="button"]') && (advance || k === '+' || k === '-' || inside('.score-panel'))) return;
  // The next buzz may arrive before the operator releases Space. In the
  // verdict phase the neutral keys should neither score nor scroll a timer away.
  if (advance && (App.keys.ok || App.keys.explicit)) { e.preventDefault(); return; }
  const fn = advance ? App.keys.primary : (k === '1' || k === '+') ? App.keys.ok : (k === '0' || k === '-') ? App.keys.bad : k === 'p' || k === 'з' ? App.keys.pause : null;
  if (!fn) return;
  e.preventDefault(); if (!e.repeat) fn();
}

// ------------------------------------------------------------------ render
function render() {
  const s = App.state; if (!s || App.pairing) return;
  if (App.classic && (!knownClassic(s) || s.boot !== App.classic.boot)) App.classic = null;
  const name = document.getElementById('gameName');
  name.textContent = s.mode === 'arena' ? (s.arena.rehearsal ? 'Репетиція · ' : '') + (s.arena.title || 'Гра') : 'Пульт ведучого';
  document.body.classList.toggle('in-game', s.mode === 'arena');
  document.title = s.mode === 'arena' ? `${s.arena.title || 'Гра'} · BrainRing` : 'BrainRing · Пульт ведучого';
  if (window.Editor && !Editor.pkg) Editor.restoreDraft();
  const editorTab = document.getElementById('editorTab'); if (editorTab) editorTab.classList.toggle('hidden', !(window.Editor && Editor.pkg && (Editor.dirty || App.tab === 'editor')));
  renderBanners(s);
  if (App.tab === 'game' && s.arena?.state === 'running' && !s.arena.technical &&
      !s.arena.packageMissing && s.arena.view === 'final') {
    document.getElementById('banners').append(el('div', {class:'banner warn', id:'finish-pending'},
      el('strong',{class:'grow',role:'status'},'Гру ще не завершено. У залі вже відкрито сцену фіналу.'),
      el('button',{onclick:() => returnToGame(s)},'Повернутися до гри'),
      el('button',{onclick:() => finishGame(s)},s.arena.rehearsal ? 'Завершити репетицію' : 'Завершити й зберегти')));
  }
  if (App.tab === 'game') renderGame(s);
  else {
    setDock(null);
    if (s.arena?.state === 'running' && !s.arena.technical) {
      document.getElementById('banners').append(el('div', { class: 'banner on-air' },
        el('span', { class: 'grow' }, (s.arena.rehearsal ? 'Репетиція: ' : 'Триває гра: ') + (s.arena.title || s.arena.scenario)),
        el('button', { class: 'primary', onclick: () => showTab('game') }, 'До гри')));
    }
  }
  checkSignal();
  if (App.tab === 'settings') renderSettings(s);
  if (App.tab === 'history' && s.persist?.ok && App.historyScope !== historyScope(s)) renderHistory();
}
// Pausing suppresses the question on /public without clearing its reveal
// flag. Only Auto will project it immediately on resume: blackouts, logos,
// scores, the board and explicit scenes stay on their own view.
function projectsAnswer(a) {
  return a.state === 'running' && !a.packageMissing && a.questionSealed !== true && a.q >= 0 && a.answerShown &&
    (!a.view || a.view === 'auto');
}
async function resumeGame(s) {
  const send = actionFor(s), a = s.arena;
  if (!a?.paused || a.packageMissing || a.state !== 'running' || clockPersistence(s)) return;
  if (projectsAnswer(a) && !await ask('Продовжити з відповіддю в залі?',
      'Глядачі знову побачать правильну відповідь. Щоб її приховати, скасуйте дію й оберіть «Заставка» перед продовженням.',
      'Продовжити й показати', { danger:true })) return;
  // Keep the pre-dialog boot/session/revision even if a second host acted.
  return send('session.resume');
}
function timerChoices(a) {
  if (a?.state !== 'running' || !a.paused || !a.technical || a.packageMissing || !Number.isInteger(a.q) || a.q < 0) return [];
  return [['main','Основний таймер',a.timer], ['consult','Таймер допомоги',a.consult]].flatMap(([clock,title,timer]) => {
    const max = a.timerCorrection?.[clock];
    return Number.isSafeInteger(max) && max > 0 && timer && Number.isSafeInteger(timer.left) && timer.left >= 0 ?
      [{clock,title,max,left:Math.min(timer.left,max)}] : [];
  });
}
function clockPersistence(s) {
  // A normal recovery can still be flushing its checkpoint. Only a hand
  // correction explicitly marked uncommitted may hold Resume.
  if (s?.arena?.timerCorrectionPending !== true) return '';
  const save = s.persist;
  return save && !save.pending && !save.ok ? 'failed' : 'pending';
}
function correctionSeconds(ms) {
  const whole = String(Math.floor(ms / 1000)), fraction = String(ms % 1000).padStart(3,'0').replace(/0+$/,'');
  return fraction ? whole + ',' + fraction : whole;
}
async function correctTime(s) {
  const choices = timerChoices(s.arena), send = actionFor(s);
  if (!choices.length || document.querySelector('.modal')) return;
  const select = el('select',{},choices.map(c => el('option',{value:c.clock},c.title)));
  const input = el('input',{type:'text', inputmode:'decimal', autocomplete:'off', spellcheck:'false',
    'aria-describedby':'timer-correction-hint timer-correction-error'});
  const hint = el('span',{id:'timer-correction-hint',class:'muted'});
  const error = el('span',{id:'timer-correction-error',role:'alert'});
  const selected = () => choices.find(c => c.clock === select.value);
  const milliseconds = () => {
    const [match,whole,fraction=''] = /^(\d+)(?:[.,](\d{1,3}))?$/.exec(input.value.trim()) || [];
    if (!match) return null;
    const ms = Number(whole) * 1000 + Number(fraction.padEnd(3,'0'));
    const c = selected();
    return c && Number.isSafeInteger(ms) && ms <= c.max ? ms : null;
  };
  const refresh = () => {
    const c = selected();
    input.value = correctionSeconds(c.left);
    hint.textContent = `Від 0 до ${correctionSeconds(c.max)} с, з точністю до 0,001 с. 0 — завершити відлік після продовження гри.`;
    error.textContent = ''; input.removeAttribute('aria-invalid');
  };
  const validate = () => {
    if (milliseconds() !== null) return true;
    error.textContent = 'Введіть секунди із зазначеного діапазону: ціле число або до трьох знаків після коми.';
    input.setAttribute('aria-invalid','true'); input.focus(); return false;
  };
  select.addEventListener('change',refresh);
  input.addEventListener('input', () => { error.textContent = ''; input.removeAttribute('aria-invalid'); });
  refresh();
  const controls = el('span',{class:'timer-correction'},
    el('span',{},'Звірте залишок часу на момент збою. Гра залишиться на паузі.'),
    choices.length > 1 ? el('label',{},'Який таймер',select) : el('strong',{},choices[0].title),
    el('label',{},'Залишок у секундах',input), hint, error);
  if (!await ask('Скоригувати час', controls, 'Зберегти час', { focus:input, validate })) return;
  const choice = selected(), value = milliseconds();
  if (!choice || value === null) return;
  const result = await send('timer.correct',{q:s.arena.q,clock:choice.clock,remainingMs:value});
  const latest = App.state;
  if (result.ok && latest && scopeKey(latest) === scopeKey(s) && latest.rev === result.rev &&
      latest.persist?.ok && !latest.persist.pending && latest.arena?.timerCorrectionPending !== true)
    toast('Час збережено. Гра залишається на паузі.');
}
// The clock is frozen but the restored phase still matters to the person
// holding the microphone. Use only the private, current session snapshot.
function pausedContext(s) {
  const a = s.arena;
  const teamName = i => {
    const t = Number.isInteger(i) && i >= 0 ? s.teams?.[i] : null;
    return t && t.active !== false && typeof t.name === 'string' ? t.name.trim() : '';
  };
  if (a.consult && (a.consult.left > 0 || a.timerCorrection?.consult > 0)) {
    const name = teamName(a.consult.team);
    return name ? `Обговорює: ${name}` : 'Обговорення з наставником';
  }
  switch (a.phase) {
    case 'open': return 'Прийом відповідей';
    case 'answer': {
      const name = teamName(a.player);
      return name ? `Відповідає: ${name}` : 'Відповідає команда';
    }
    case 'bidding': return 'Прийом ставок';
    case 'writing': return 'Письмова відповідь';
    case 'entry': return 'Оцінювання відповідей';
    case 'ready': return 'Питання готове';
    case 'resolved': return 'Питання завершено';
    case 'idle': return 'Вибір питання';
    default: return 'Перевірте перебіг гри';
  }
}
// This is the lamp's output signal, not a claim that the projector works.
// Do not use an older question's "answerShown" or a remembered view after
// a disconnect. The lightweight state heartbeat renews the same revision.
function signalKey(s) { return scopeKey(s) + ':' + s.rev; }
function signalLabel(s, view) {
  const a = s.arena;
  if (view === 'question') {
    if (a.questionSealed) return 'ставки';
    if (a.answerShown) return 'відповідь';
    if (a.scenario === QUICK_ID) return 'гра на кнопках';
    return a.textShown ? 'питання' : 'текст приховано';
  }
  if (view === 'logo' && (a.stage?.view === 'card' && a.stage.team ||
      a.stage?.view === 'lineup' && Array.isArray(a.stage.lineup))) view = a.stage.view;
  return { pause:'пауза', board:'поле', scores:'рахунок', logo:'заставка', blank:'чорний екран',
    team:'представлення команди', card:'картка команди', lineup:'усі команди', dice:'жеребкування',
    prize:'призи', intro:'вступ', final:'оголошення місць', results:'підсумки' }[view];
}
function paintSignal() {
  const s = App.state, live = !App.pairing && s?.arena && Date.now() - App.lastOk < 3500;
  const label = live && App.signal?.key === signalKey(s) && App.signal.label;
  for (const tag of document.querySelectorAll('.hall-signal')) {
    const text = 'Зал · ' + (label || 'стан невідомий');
    if (tag.textContent !== text) tag.textContent = text;
    tag.classList.toggle('unknown', !label);
    tag.classList.toggle('exposed', label === 'відповідь');
  }
}
async function checkSignal() {
  const s = App.state;
  if (!s?.arena || !document.querySelector('#banners .hall-signal,#tab-game:not(.hidden) .hall-signal')) return;
  const key = signalKey(s);
  if (App.signal?.key === key && App.signal.label) return paintSignal();
  if (s.arena.publicView) {
    App.signal = {key, label:signalLabel(s,s.arena.publicView)};
    return paintSignal();
  }
  // Older firmware: only one in-flight read and at most one extra successful
  // read per revision. A later boot/revision cannot inherit that response.
  if (App.readingSignal || (App.signal?.key === key && Date.now() < App.signal.retry)) return;
  const request = App.signal = {key, retry:Date.now()+2500};
  App.readingSignal = true;
  try {
    const r = await BR.json('GET','public');
    if (App.signal === request && App.state?.arena && signalKey(App.state) === key &&
        r.status === 200 && r.boot === s.boot && r.session === s.arena.session && r.rev === s.rev &&
        (r.view !== 'question' || r.question?.index === s.arena.q))
      request.label = signalLabel(s,r.view);
  } catch { /* no confirmed signal */ }
  finally { App.readingSignal = false; paintSignal(); }
}
function hallSignal() {
  return el('span', {class:'hall-signal',role:'status',title:'Сигнал лампи для залу. Підключення проєктора перевірте окремо.'},'Зал · стан невідомий');
}
function pauseSummary(s) {
  const a = s.arena, t = stageClock(a);
  return el('div',{class:'grow technical-message'},
    el('div',{class:'pause-label'},el('span',{},'Технічна пауза'),hallSignal()),
    el('div',{class:'pause-lead'},el('strong',{class:'technical-context'},pausedContext(s)),
      t ? el('span',{class:'saved-time',title:correctionSeconds(t.left)+' с'},'Залишок ',el('b',{},fmtTime(t.left)), t.left <= 59000 ? ' с' : '') : null),
    scoreStrip(s,a.phase === 'answer' ? a.player : -1),
    el('span',{class:'recovery-note'},'Відновлено останній збережений стан. Перед продовженням звірте час і рахунок.'),
    projectsAnswer(a) ? el('strong',{class:'resume-warning'},'Після продовження зал знову побачить відповідь.') : null);
}
function scoreStrip(s,team) {
  const rows = s.teams.map((x,i) => x.active === false ? null :
    el('div',{class:i === team ? 'answering' : '',style:{'--c':x.color}},
      el('i'),el('span',{},x.name),el('strong',{},x.score)));
  return el('div',{class:'pause-score',role:'group','aria-label':'Рахунок'},rows);
}
function renderBanners(s) {
  const b = document.getElementById('banners'); b.replaceChildren();
  if (s.persist && s.persist.recoveryFailed) {
    b.append(el('div', { class: 'banner bad' }, 'Попередню гру після перезапуску лампи відновити не вдалося. Нічого не перезаписано. Оберіть гру нижче, щоб почати нову.')); return;
  }
  const saving = clockPersistence(s);
  if (s.persist && !s.persist.pending && !s.persist.ok && !s.arena?.canRecoverSource && saving !== 'failed') b.append(el('div', { class: 'banner bad' }, 'Лампа не змогла зберегти стан гри. Не вимикайте її: останні дії можуть бути втрачені. Перевірте вільне місце в розділі «Ігри».'));
  if (s.arena && s.arena.technical && !s.arena.packageMissing) b.append(el('div', { class: 'banner warn technical-pause' },
    pauseSummary(s),
    el('div',{class:'recovery-actions'},
      timerChoices(s.arena).length ? el('button',{onclick:() => correctTime(s),disabled:saving === 'pending','data-focus':'technical:correct-time'},'Скоригувати залишок') : null,
      el('button', { class:'primary', disabled:!!saving, onclick:() => resumeGame(s) }, 'Продовжити гру')),
    saving ? el('span', { class:'technical-status',role:'status' }, saving === 'pending' ?
      'Зберігаємо стан на лампі…' : 'Лампа не підтвердила запис. Гра на паузі. Спробуйте ще раз скоригувати залишок; не вимикайте лампу.') : null));
}

// The lamp reports one row per role, [role, state, percent?], with the best of
// its buttons: 0 none, 1 offline, 2 asleep, 3 linked. Role 32 is the host.
function buttonsByTeam(s) {
  const map = {};
  for (const row of s.hardware?.buttons || []) if (Array.isArray(row) && row[1]) map[row[0]] = { state: row[1], percent: row[2] ?? -1 };
  return map;
}
// With both inputs on, the first four teams may simply use the lamp's own wires.
function buttonState(b, role, input) {
  if (!b) return { cls: '', text: input === 3 && role < 4 ? 'дротовий вхід' : 'без кнопки', level: 0 };
  if (b.state === 3) return b.percent >= 0 && b.percent < 15 ? { cls: 'warn', text: `кнопка · ${b.percent}% — зарядіть`, level: 1 } : { cls: 'ok', text: b.percent >= 0 ? `кнопка · ${b.percent}%` : 'кнопка на зв’язку', level: 0 };
  return b.state === 2 ? { cls: 'warn', text: 'кнопка спить — натисніть її', level: 1 } : { cls: 'bad', text: 'кнопка не на зв’язку', level: 2 };
}
// Several polls a minute change only a charge or a link. Touch those labels
// alone: a rebuild would close open selectors and move the focus.
function refreshButtons(s) {
  if (!s.hardware) return;
  const map = buttonsByTeam(s);
  for (const node of document.querySelectorAll('.btn-state[data-role]')) {
    const st = buttonState(map[node.dataset.role], Number(node.dataset.role), s.hardware.input), cls = 'btn-state ' + st.cls;
    if (node.textContent !== st.text) node.textContent = st.text;
    if (node.className !== cls) node.className = cls;
  }
  const old = document.querySelector('.readiness');
  if (old && old._teams) old.replaceWith(readinessPanel(s, old._teams));
}
function teamCards(s, opts) {
  opts = opts || {};
  const floor = opts.floor, btn = buttonsByTeam(s), wireless = !!s.hardware && s.hardware.input !== 1;
  return el('div', { class: 'teams' }, s.teams.map((t, i) => {
    const st = wireless ? buttonState(btn[i], i, s.hardware.input) : null;
    const cardRows = Array.isArray(t.cards) ? t.cards.map(c => [((s.arena.header.abilities || [])[c[0]] || {}).id || String(c[0]), { have: c[1], used: c[2] }]) : Object.entries(t.cards || {});
    const unavailable = t.active && t.eligible === false && ['ready','open','answer'].includes(s.arena?.phase) && i !== floor;
    const blocked = unavailable && !t.blocked ? 'Заблоковано до наступної спроби' : t.blocked ? 'Пропускає це питання' + (t.blockedFor ? ` і ще ${plural(t.blockedFor, 'питання', 'питання', 'питань')}` : '') : t.blockedFor ? `Пропустить ${plural(t.blockedFor, 'наступне питання', 'наступні питання', 'наступних питань').replace(/^1 /, '')}` : '';
    return el('div', { class: 'team' + (i === floor ? ' floor' : '') + (t.active ? '' : ' off') + (t.blocked || unavailable ? ' blocked' : ''), style: { '--c': t.color } },
      el('div', {}, el('div', { class: 'name' }, el('span', {}, t.name)),
        blocked ? el('div', { class: 'blocked-note' }, '🔒 ' + blocked) : null,
        st ? el('div', { class: 'btn-state ' + st.cls, 'data-role': i }, st.text) : null,
        cardRows.length ? el('div', { class: 'cards' }, cardRows.map(([id, c]) => `${abilityTitle(s, id)}: ${c.have}${c.used ? ` (вик. ${c.used})` : ''}`).join(' · ')) : null),
      el('div', { class: 'score' }, String(t.score)),
      opts.adjust ? el('div', { class: 'adj' },
        el('button', { class: 'small', title: `Відняти бали: ${t.name}`, 'aria-label': `Відняти бали: ${t.name}`, 'data-focus': `${scopeKey(s)}:score:${i}:minus`, onclick: () => { const step = opts.step(); if (step !== null) opts.adjust(i, -step); } }, '−'),
        el('button', { class: 'small', title: `Додати бали: ${t.name}`, 'aria-label': `Додати бали: ${t.name}`, 'data-focus': `${scopeKey(s)}:score:${i}:plus`, onclick: () => { const step = opts.step(); if (step !== null) opts.adjust(i, step); } }, '+')) : null);
  }));
}
function abilityTitle(s, id) {
  const h = s.arena && s.arena.header;
  const a = h && h.abilities && h.abilities.find(x => x.id === id);
  return (a && a.title) || id;
}
function clockView(t, at = App.fetchedAt || performance.now()) {
  const ring = el('div', { class: 'ring' + (t && t.total ? '' : ' idle') });
  const e = el('span', { class: 'timer', id: 'timer' }, t ? fmtTime(t.left) : '—');
  if (t) { e.dataset.left = t.left; e.dataset.total = t.total || t.left || 1; e.dataset.running = t.running ? '1' : ''; e.dataset.at = at; e._ring = ring; ring.style.setProperty('--p', t.total ? t.left / t.total : 1); }
  return el('div', { class: 'clock' }, ring, e);
}
function refreshClock(s) {
  const a = s.arena, t = a && (a.consult || a.timer);
  if (!t) return;
  for (const e of document.querySelectorAll('#tab-game #timer,#dock .remaining')) {
    e.dataset.left = t.left; e.dataset.total = t.total || t.left || 1;
    e.dataset.running = t.running ? '1' : ''; e.dataset.at = App.fetchedAt;
  }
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
  // Follows the question's price until the host types an own step.
  const owner = scopeKey(App.state), old = document.getElementById('adjStep');
  const own = old?.dataset.owner === owner && old.dataset.own;
  return el('label', { class: 'inline', title: 'На скільки змінюють рахунок кнопки − і +' }, 'Крок', el('input', { id: 'adjStep', 'data-owner':owner, 'data-focus': owner + ':step', type: 'number', value: own ? old.value : def, 'data-own': own || '', oninput: e => { e.target.dataset.own = '1'; }, min: 1, max: 9999, style: { width: '86px' } }));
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
  if (!content) {
    if (d) { App.dockSize?.disconnect(); d.remove(); document.documentElement.style.removeProperty('--dock-space'); }
    return;
  }
  if (!d) {
    d = el('div', { id: 'dock', class: 'dock', role: 'group', 'aria-label': 'Керування грою' }); document.body.append(d);
    if (typeof ResizeObserver !== 'undefined') {
      App.dockSize = new ResizeObserver(() => {
        if (d.isConnected) document.documentElement.style.setProperty('--dock-space', d.offsetHeight + 8 + 'px');
      });
      App.dockSize.observe(d);
    }
  }
  d.inert = document.getElementById('conn').dataset.connection === 'offline';
  const inner = el('div', {}, content);
  if (inner.querySelector('.score-now')) {
    inner.classList.add('verdict-strip');
    if (inner.querySelector('.extend-time') && !inner.querySelector('.advance-clue')) inner.classList.add('with-time');
  }
  d.replaceChildren(inner);
}
function key(label, k) { return [label, k ? el('kbd', {}, k) : null]; }

function renderGame(s) {
  const root = document.getElementById('tab-game');
  App.keys = {};
  if (s.persist && s.persist.recoveryFailed) { clearHostMedia(); root.replaceChildren(renderHome(s)); return; }
  const active = document.activeElement;
  const focus = active && root.contains(active) && active.dataset.draft;
  const focusKey = active && (root.contains(active) || active.closest('#dock')) && active.dataset.focus;
  const selection = focus && active.selectionStart !== null ? [active.selectionStart, active.selectionEnd, active.selectionDirection] : null;
  const keep = root.querySelector('.journal'); const scroll = keep ? keep.scrollTop : 0;
  const mediaKey = s.arena ? `${scopeKey(s)}:${s.arena.q}` : '';
  if (mediaKey !== App.mediaKey) { clearHostMedia(); App.disclosures.delete(App.mediaKey + ':answer'); App.disclosures.delete(App.mediaKey + ':fix'); App.mediaKey = mediaKey; }
  const view = s.mode === 'arena' ? renderArena(s) : App.classic ? renderClassic(s) : renderHome(s);
  root.replaceChildren(view);
  const scene = s.arena && openingBlock(s.arena) ? `${s.arena.view}:${s.arena.stage?.team?.index}` :
    inCeremony(s.arena) ? 'final:' + s.arena.view : '';
  const step = App.classic ? `classic:${s.question}:${s.classicPhase}` : `${mediaKey}:${s.arena?.state}:${s.arena?.phase}:${s.arena?.paused}:${scene}`;
  if (App.gameStep !== step && !focus) window.scrollTo(0, 0);
  App.gameStep = step;
  // Only a *changed* lamp cue deserves a visual beat. A heartbeat, media
  // lookup or the same view being rebuilt must never pulse the controls.
  const a = s.arena, moment = a && [step,a.player,a.stage?.final?.shown,a.clue].join(':');
  if (moment && App.moment && moment !== App.moment) {
    const marker = a.technical ? '.technical-context' : inCeremony(a) ? '.order-of-show .reveal-cue' :
      openingBlock(a) ? '.cue-info h1' : a.phase === 'answer' && !a.paused ? '#dock .score-now b' :
      a.phase === 'resolved' ? '.total-now,.pause-score .answering strong' : '.clues .cur';
    document.querySelector(marker)?.classList.add('cue-arrival');
  }
  App.moment = moment;
  const j = root.querySelector('.journal'); if (j) j.scrollTop = scroll;
  if (focus) {
    const input = [...root.querySelectorAll('[data-draft]')].find(e => e.dataset.draft === focus);
    if (input) { input.focus({ preventScroll: true }); try { if (selection) input.setSelectionRange(...selection); } catch (e) { /* number/color inputs */ } }
  } else if (focusKey) {
    const control = [...document.querySelectorAll('#tab-game [data-focus], #dock [data-focus]')].find(e => e.dataset.focus === focusKey);
    if (control && !control.disabled) control.focus({ preventScroll: true });
  }
}
function draftInput(key, attrs) {
  const value = String(attrs.value === undefined ? '' : attrs.value), old = App.drafts.get(key);
  const input = el('input', Object.assign({}, attrs, { value: old ? old.value : value, 'data-draft': key }));
  if (old && old.base !== value) { input.classList.add('conflict'); input.title = `На лампі зараз: ${value || 'не вказано'}. Ваше незбережене значення залишено.`; }
  input.addEventListener('input', () => {
    // Leave a partial sign/decimal/exponent as text until the host commits.
    // Returning to the confirmed spelling cancels only this row's edit.
    input.removeAttribute('aria-invalid');
    if (attrs.inputmode && input.value === value) {
      App.drafts.delete(key); input.classList.remove('dirty', 'conflict'); input.removeAttribute('title'); return;
    }
    App.drafts.set(key, { value: input.value, base: old ? old.base : value });
    input.classList.add('dirty');
  });
  if (old) input.classList.add('dirty');
  return input;
}
function clearDraft(key, submitted) {
  return submitted && App.drafts.get(key) === submitted && App.drafts.delete(key);
}
function rememberSelect(input, key) {
  const stored = App.selections.get(key);
  if ([...input.options].some(o => o.value === stored && !o.disabled)) input.value = stored;
  input.addEventListener('change', () => App.selections.set(key, input.value));
  return input;
}
async function saveEntry(action, op, args, key, input) {
  if (input) {
    const value = entryNumber(op === 'mark' ? 'points' : op, input.value);
    if (value === undefined) { invalidEntry(input); return; }
    args[op === 'mark' ? 'points' : 'value'] = value;
  }
  // A direct verdict supersedes this team's pending points, not a later
  // edit (even to the same value) made while the lamp was acknowledging it.
  const submitted = App.drafts.get(key);
  const r = await action(op, args);
  if (r.ok && clearDraft(key, submitted)) render();
}
// The commit buttons save what the host typed but did not save row by row:
// one press of «Зафіксувати результати» / «Закрити ставки» is enough.
// Each accepted command moves the lamp revision, so the following command
// takes a fresh scope, but only while the same game is on the same question.
// Returns the action for the final command, or null when a save failed.
async function flushDrafts(action, s, q, kind) {
  const pending = [];
  // Validate every row before sending the first one. An invalid final row
  // must not cause earlier edits to be written behind the host's back.
  for (const [i, t] of s.teams.entries()) {
    if (!t.active || t.blocked) continue;
    const key = `${q}.${kind}.${i}`, draft = App.drafts.get(key);
    if (!draft) continue;
    const value = entryNumber(kind, draft.value);
    if (value === undefined) {
      invalidEntry(document.querySelector(`[data-draft="${key}"]`), t.name); return null;
    }
    pending.push({i,key,draft,value});
  }
  for (const {i,key,draft,value} of pending) {
    if (App.drafts.get(key) !== draft) { toast(ERR.stale, 3500, 'bad'); return null; }
    const r = kind === 'points' ? await action('mark', { q, team: i, mark: 'points', points: value }) :
      await action(kind, { q, team: i, value });
    if (!r.ok) return null;
    if (!clearDraft(key, draft) && App.drafts.has(key)) { toast('Значення змінилося. Перевірте його й підтвердьте ще раз.', 3500, 'bad'); return null; }
    const now = App.state;
    if (!now || r.rev !== undefined && now.rev !== r.rev || now.boot !== s.boot || now.arena?.session !== s.arena.session || now.arena?.q !== q || now.arena.play !== s.arena.play) { toast(ERR.stale, 3500, 'bad'); return null; }
    action = actionFor(now);
  }
  if (s.teams.some((t, i) => t.active && !t.blocked && App.drafts.has(`${q}.${kind}.${i}`))) {
    toast('Є нові зміни. Перевірте їх і підтвердьте ще раз.', 3500, 'bad'); return null;
  }
  return action;
}
// Native number inputs expose an empty value while a sign or exponent is
// incomplete. A text draft survives polling; parse exactly once on submission.
function entryNumber(kind, raw) {
  const text = String(raw).trim().replace(',', '.');
  if (!text) return kind === 'points' ? undefined : null;
  if (!/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:e[+-]?\d+)?$/i.test(text)) return undefined;
  const n = Number(text);
  if (!Number.isFinite(n)) return undefined;
  if (kind === 'bid' && (!Number.isInteger(n) || n < 0 || n > 9999)) return undefined;
  if (kind === 'points' && (!Number.isInteger(n) || Math.abs(n)>2147483647)) return undefined;
  return n;
}
function invalidEntry(input, name) {
  if (input) { input.setAttribute('aria-invalid', 'true'); input.focus(); }
  toast(name ? `Введіть допустиме число для команди ${name}.` : 'Введіть допустиме число.', 4000, 'bad');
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
    // Not on this computer: another one sends it through the lamp.
    const copied = () => {
      const file = Relay.get(md);
      placeholder.dataset.relay = md.sha256; placeholder.textContent = Relay.label(md.sha256);
      return file;
    };
    if (md.type === 'text') {
      Media.text(md).then(text => text !== null || !Relay.can(md) ? text : copied().then(file => file && Media.text(md))).then(text => { if (entry.active) placeholder.replaceWith(typeof text === 'string' ? el('pre', { class: 'media-text' }, text) : el('span', { class: 'pill warn' }, 'Текстовий медіафайл не підготовлено')); }).catch(e => { if (entry.active) placeholder.textContent = e.message; });
      continue;
    }
    Media.url(md).then(url => url || !Relay.can(md) ? url : copied().then(file => file && URL.createObjectURL(file))).then(url => {
      if (!entry.active) { if (url && url.startsWith('blob:')) URL.revokeObjectURL(url); return; }
      if (url && url.startsWith('blob:')) entry.urls.push(url);
      placeholder.replaceWith(url && ['image', 'video', 'audio'].includes(md.type) ? el(md.type === 'image' ? 'img' : md.type, { src: url, 'data-media': md.sha256, controls: md.type !== 'image', alt: md.alt || '', preload: 'metadata' }) : el('span', { class: 'pill warn' }, `Файлу ${md.src || (md.sha256 || '').slice(0, 8)} немає на цьому пристрої`));
    }).catch(() => { if (entry.active) placeholder.textContent = 'Медіа недоступне на цьому пристрої'; });
  }
  return entry.node;
}
// ------------------------------------------------------------------ home
// No game is running: choose what to play. Games come from the lamp; the
// "buttons only" game needs no preparation at all.
const QUICK_ID = 'knopky';
const SCENES = ['team', 'intro', 'dice', 'card', 'lineup'];
function quickPackage(rules = quickRules()) {
  const questions = [];
  for (let i = 1; i <= 200; i++) questions.push({ id: 'k' + i, type: 'buzzer', price: 1 });
  return { format: 'brainring.arena', version: 1, id: QUICK_ID, title: 'Гра на кнопках',
    description: 'Без підготовлених питань: ведучий читає питання, лампа визначає, хто натиснув першим, і веде рахунок.',
    rules,
    blocks: [{ id: 'free', title: 'Гра на кнопках', kind: 'sequence', questions }], ext: { brainring: { builtin: 'buttons' } } };
}
function invalidateLibrary() {
  App.libraryGeneration = (App.libraryGeneration || 0) + 1;
  App.libraryRequest = (App.libraryRequest || 0) + 1;
  App.library = App.libraryLoading = App.libraryError = App.program = null;
}
async function loadLibrary(force) {
  if (App.library && !force && Date.now() - App.libraryAt < 15000) return App.library;
  if (App.libraryLoading) return App.libraryLoading;
  const generation = App.libraryGeneration;
  App.libraryLoading = (async () => {
    try {
      const lib = await BR.scenarios();
      if (lib.status !== 200) throw Error(explain(lib));
      if (App.libraryGeneration !== generation) return null;
      const item = lib.scenarios.find(g => g.id === QUICK_ID);
      if (item) {
        const pkg = BRPack.parse(await BR.scenario(QUICK_ID, { rev: item.meta?.rev }));
        item.builtin = isQuickPackage(pkg);
        if (item.builtin) item.quick = pkg;
      }
      if (App.libraryGeneration !== generation) return null;
      App.library = lib; App.libraryAt = Date.now(); App.libraryError = null;
    } catch (e) {
      if (App.libraryGeneration !== generation) return null;
      App.libraryError = e.message || 'Помилка';
    } finally { if (App.libraryGeneration === generation) App.libraryLoading = null; }
    if (App.tab === 'settings' && App.state) renderSettings(App.state);
    if (App.tab === 'game' && App.state && App.state.mode !== 'arena') render();
    return App.library;
  })();
  return App.libraryLoading;
}
function userGames() { return ((App.library && App.library.scenarios) || []).filter(g => g.id !== QUICK_ID || !g.builtin); }
function homeTeams(s) {
  const lamp = s.teams.map(t => ({ name: t.name, color: t.color }));
  const key = JSON.stringify(lamp);
  if (!App.homeTeams || (!App.homeTeamsEdited && App.homeTeamsKey !== key)) { App.homeTeams = lamp; App.homeTeamsKey = key; }
  return App.homeTeams;
}
const TEAM_PALETTE = ['#2f8cff', '#19c8e6', '#ff3fbf', '#ffb000', '#4ee06a', '#a970ff', '#ff6b3d', '#f4f1ea'];
// Only remember a file revision, never names, rosters, questions or answers.
// A changed or absent file falls back to a visible choice, never auto-starts.
function preferGame(id, rev) {
  App.preferred = id;
  if (Number.isInteger(rev) && rev > 0) try { localStorage.setItem('br.show.rev', String(rev)); } catch (_) { /* session only */ }
}
function selectedGame(games) {
  const pick = games.find(g => g.id === App.preferred);
  if (pick) return pick;
  let rev;
  try { rev = Number(localStorage.getItem('br.show.rev')); } catch (_) { /* storage is optional */ }
  return (rev && games.find(g => g.meta?.rev === rev)) || games[0];
}
// Only inspect the chosen file (pinned by revision). Blob handles are enough
// for availability: no video decoding, no URLs, no sending media to the lamp.
function programPreview(g) {
  const key = JSON.stringify([App.state.boot, g.id, g.meta?.rev]);
  if (App.program?.key === key) return App.program.data;
  const request = App.program = { key, id: g.id };
  BR.scenario(g.id, { rev: g.meta?.rev }).then(async text => {
    if (App.program !== request) return;
    const pkg = BRPack.parse(text);
    const refs = new Map(gameMediaRefs(pkg).map(m => [JSON.stringify([m.sha256, mediaPath(m)]), m]));
    request.refs = [...refs.values()];
    const missing = [], digests = [];
    for (const ref of refs.values()) {
      if (App.program !== request) return;
      const file = await Media.best(ref);
      if (!(file instanceof Blob && file.size)) { missing.push(Media.filename(ref.src) || 'Без назви'); digests.push(ref.sha256); }
    }
    fetchMissing([...refs.values()]);
    Shelf.keep(g.id, [...refs.values()]);
    request.data = {
      subtitle: pkg.subtitle, files: refs.size, missing, digests, aliases: [...refs.values()].filter(m => !m.sha256).length,
      teams: (pkg.teams || []).map((t, i) => ({ name: t.name || 'Команда ' + (i + 1), color: t.color || TEAM_PALETTE[i % TEAM_PALETTE.length] })),
    };
  }).catch(() => { request.data = { failed: true }; }).finally(() => {
    if (App.program === request && App.tab === 'game' && App.state && !App.state.arena && !App.pairing) render();
  });
  return null;
}
// Copy what this computer lacks from the one where the game was loaded.
function fetchMissing(refs) {
  const wanted = refs.filter(m => Relay.can(m));
  (async () => {
    for (const m of wanted) if (!await Media.get(m.sha256).catch(() => null)) Relay.get(m, true);
  })();
}
Relay.onfile = sha => {
  const info = App.program?.data; if (!info?.digests) return;
  for (let i = info.digests.length; i--;) if (info.digests[i] === sha) { info.digests.splice(i, 1); info.missing.splice(i, 1); }
  if (!Relay.jobs.size && App.program.refs) Shelf.keep(App.program.id, App.program.refs);
  // Redraw at most twice a second while files keep coming.
  App.relayTimer ||= setTimeout(() => {
    App.relayTimer = null;
    if (App.state && !App.state.arena && App.tab === 'game' && !App.pairing) render();
  }, 500);
};
// Small copies of this game's pictures live on the lamp (MediaShelf.h), so any
// computer shows them while this one is off. Saving happens only between
// games: writing the lamp's flash must never meet a button press.
const Shelf = {
  running: false, wanted: '', text: '', offer: false, STEPS: [[960, .75], [720, .7], [560, .6]],
  WHY: { update: 'Картинки збережемо на лампі, коли завершиться оновлення.', unconfirmed: 'Картинки збережемо на лампі, щойно вона перевірить нову прошивку.',
    wait: 'Готуємо місце для картинок на лампі…', game: 'Картинки збережемо на лампі після гри.' },
  setOf(id) { let h = 2166136261; for (const c of new TextEncoder().encode(id)) h = Math.imul(h ^ c, 16777619) >>> 0; return h || 1; },
  note(text, offer = false) {
    this.text = text; this.offer = offer;
    const node = document.getElementById('shelfNote'); if (node) node.replaceWith(this.view());
  },
  view() {
    const id = App.program?.id;
    return el('div', { id: 'shelfNote', class: 'files-note', role: 'status' }, this.text,
      this.offer ? el('button', { class: 'small', 'data-focus': 'shelf', onclick: () => { this.wanted = id; this.keep(id, App.program?.refs || []); } }, 'Зберегти картинки цієї гри') : null);
  },
  async small(blob, kind, [side, quality]) {
    if (kind !== 'image' || blob.size <= 40000) return blob;
    let bitmap; try { bitmap = await createImageBitmap(blob); } catch (e) { return blob; }
    const scale = Math.min(1, side / Math.max(bitmap.width, bitmap.height)), canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(bitmap.width * scale)); canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height); bitmap.close();
    const encode = type => new Promise(ok => canvas.toBlob(ok, type, quality));
    let out = await encode('image/webp'); if (out?.type !== 'image/webp') out = await encode('image/jpeg');
    return out && out.size < blob.size ? out : blob;
  },
  async keep(id, refs) {
    if (this.running || !id || App.state?.arena) return;
    this.running = true; let again = 0;
    try {
      const status = await BR.patient(() => BR.json('GET', 'media-shelf'));
      if (status.status !== 200 || !Array.isArray(status.files)) { this.note(''); return; }
      if (App.program?.id !== id) return;
      if (status.state !== 'ok') { this.note(this.WHY[status.state] || ''); again = status.state === 'game' ? 0 : 5000; return; }
      const files = new Map(); for (const m of refs) if (m.sha256 && m.type !== 'video' && !files.has(m.sha256)) files.set(m.sha256, m.type || 'image');
      if (!files.size) { this.note(''); return; }
      const set = this.setOf(id), mine = status.set === set, there = new Set(mine ? status.files : []);
      const lacking = [...files].filter(([sha]) => !there.has(sha));
      if (!lacking.length) { this.done(files.size, files.size); return; }
      const sources = new Map();
      for (const [sha, kind] of lacking) {
        const original = await Media.get(sha).catch(() => null), copy = original ? null : await Media.get('copy:' + sha).catch(() => null);
        if ((original || copy) instanceof Blob) sources.set(sha, { blob: original || copy, kind, ready: !original });
      }
      const others = !mine && status.files.length > 0;
      if (!sources.size) { this.done(files.size - lacking.length, files.size); return; }
      if (others && this.wanted !== id) { this.note('На лампі зараз картинки іншої гри.', true); return; }
      // Leftovers of an edited game: start over once they stand in the way.
      const room = blobs => blobs.reduce((sum, b) => sum + Math.ceil(b.size / 4096) * 4096, 0);
      let made, fits = false, reset = !mine;
      for (const step of this.STEPS) {
        made = [];
        for (const [sha, { blob, kind, ready }] of sources) {
          this.note(`Готуємо картинки для лампи: ${made.length + 1} із ${sources.size}`);
          made.push([sha, ready ? blob : await this.small(blob, kind, step)]);
        }
        const need = room(made.map(x => x[1]));
        if (!reset && need > status.free && status.files.some(sha => !files.has(sha))) { reset = true; again = 0; }
        if (need <= (reset ? status.size : status.free)) { fits = true; break; }
      }
      if (reset) {
        const r = await BR.json('POST', `media-shelf?set=${set}&from=${status.generation}`);
        if (!r.ok) { if (r.err === 'conflict') again = 1500; else this.note(this.WHY[r.why] || 'Не вдалося зберегти картинки на лампі.'); return; }
      }
      let kept = reset ? 0 : files.size - lacking.length; const total = files.size;
      for (const [sha, blob] of made) {
        this.note(`Зберігаємо картинки на лампі: ${kept} із ${total}`);
        const digest = await hashBlob(blob); let r;
        for (let at = 0; at < blob.size; at += Relay.CHUNK) {
          if (App.state?.arena) { this.note(this.WHY.game); return; }
          const part = await blob.slice(at, at + Relay.CHUNK).arrayBuffer();
          r = await BR.patient(() => BR.json('PUT', `media-shelf?sha=${sha}&copy=${digest}&offset=${at}&total=${blob.size}`, part));
          if (!r.ok || r.stored) break;
        }
        if (r?.stored) { kept++; continue; }
        if (r?.err === 'full') continue;
        if (r?.err === 'blocked') { this.note(this.WHY[r.why] || ''); again = r.why === 'game' ? 0 : 5000; return; }
        if (r?.err === 'busy' || r?.err === 'conflict') { again = 3000; return; } // another pult is saving
        this.note('Не вдалося зберегти картинки на лампі. Повторимо, коли відкриєте гру знову.'); return;
      }
      if (reset && mine) again = 500; // the pictures that were there before go back too
      this.wanted = '';
      this.done(kept, total);
    } catch (e) { this.note('Немає зв’язку з лампою: картинки збережено не всі.'); again = 5000; }
    finally {
      this.running = false; clearTimeout(this.timer);
      if (again) this.timer = setTimeout(() => { if (App.program?.id === id) this.keep(id, refs); }, again);
    }
  },
  done(kept, total) {
    this.note(kept === total ? 'Картинки гри збережено на лампі. Їх побачать усі комп’ютери.' :
      kept ? `На лампі ${kept} із ${total} картинок. Решту показує цей комп’ютер, поки відкрито пульт.` :
        'На лампі немає картинок цієї гри. Відкрийте пульт на комп’ютері, де її завантажено.');
  }
};
function localFiles(info) {
  const files = mediaFiles(info);
  return info?.files ? el('div', {}, files, Shelf.view()) : files;
}
function mediaFiles(info) {
  if (!info) return el('span', { class: 'files-note', role: 'status' }, el('span', { class: 'spinner' }), 'Перевіряємо склад і медіа…');
  if (info.failed) return el('div', { class: 'files-note missing' }, 'Склад і медіа не перевірено. ',
    el('button', { class: 'small', onclick: () => { App.program = null; render(); } }, 'Повторити'));
  if (!info.files) return null;
  if (!info.missing.length) return el('span', { class: 'files-note', role: 'status' },
    info.aliases ? `Медіа: ${info.files}. За назвою знайдено ${info.aliases}. Звірте на репетиції.` : 'На цьому пристрої є всі медіафайли: ' + info.files);
  const status = el('span', { role: 'status' });
  const input = el('input', { type: 'file', multiple: true, class: 'visually-hidden', accept: '.brainring,.zip,application/zip,image/*,audio/*,video/*,text/plain,.txt' });
  input.addEventListener('change', async () => {
    if (!input.files.length) return;
    input.disabled = true;
    try {
      const result = await prepareMediaFiles(input.files, text => { status.textContent = text; });
      if (App.pairing) return;
      if (result.failed.length) toast('Не додано: ' + result.failed.join('; '), 5000, 'bad');
      App.program = null;
      if (!App.state?.arena && App.tab === 'game') render();
    } finally { input.value = ''; input.disabled = false; }
  });
  return rememberedDetails('program:' + App.program.key, 'files-note missing',
    `Бракує медіафайлів: ${info.missing.length} із ${info.files}. Як додати?`, [
      Relay.off ? null : el('p', {}, 'Файли надходять самі, поки на комп’ютері, де завантажено гру, відкрито пульт. Або додайте їх тут:'),
      el('p', {}, 'На пристрої, з якого показуєте гру в залі, виберіть оригінальні файли. Або відкрийте повний архів гри.'),
      el('p', {}, info.missing.slice(0, 6).join(', ') + (info.missing.length > 6 ? '…' : '')),
      el('label', { class: 'button' }, 'Додати медіа', input), status
    ]);
}
function launchActions(id, play, extra) {
  return el('div', { class: 'game-card-actions' },
    el('button', { class: 'primary', 'data-focus': id + ':play', onclick: () => play(false) }, 'Грати'),
    el('button', { class: 'practice', 'data-focus': id + ':practice', 'aria-describedby': id + ':note', onclick: () => play(true) }, 'Репетиція'),
    extra, el('small', { id: id + ':note' }, 'Репетиція не потрапить в історію.'));
}
function programCard(g, info, roster) {
  const m = g.meta || {};
  const useFile = App.usePackageTeams !== false && info?.teams?.length;
  return el('section', { class: 'game-card program', 'aria-label': 'Обраний сценарій' },
    el('div', { class: 'game-card-body' },
      el('span', { class: 'eyebrow' }, 'Сценарій на лампі'),
      el('h1', {}, m.title || g.id),
      info?.subtitle ? el('p', { class: 'program-sub' }, info.subtitle) : null,
      el('div', { class: 'credits' }, el('strong', {}, plural(m.questions || 0, 'питання', 'питання', 'питань')),
        info && !info.failed ? el('button', { class: 'roster-link', 'data-focus': 'roster', onclick: () => focusHomeCheck('home-teams') },
          plural(roster.length, 'команда', 'команди', 'команд') + (useFile ? ' зі сценарію' : ' на пульті')) : null),
      localFiles(info)),
    launchActions('show.' + g.id, rehearsal => startScenario(g.id, rehearsal, m.rev),
      el('button', { class: 'ghost small', 'data-focus': g.id + ':edit', onclick: () => Editor.openRemote(g.id, m.rev) }, 'Змінити')),
    el('div', { class: 'rig', 'aria-hidden': 'true' }, [0, 1, 2, 3].map(() => el('i'))));
}
function renderHome(s) {
  setDock(null);
  if (!App.libraryError) loadLibrary();
  resumeButtonCheck();
  const running = (s.closedScenarioHall === true || hasClassicProgress(s)) && !s.persist?.recoveryFailed;
  const games = App.library && !App.libraryError ? userGames() : [];
  const selected = selectedGame(games);
  if (!selected) App.program = null;
  const info = selected ? programPreview(selected) : null;
  const roster = App.usePackageTeams !== false && info?.teams?.length ? info.teams : homeTeams(s);
  const picker = games.length > 1 ? el('label', { class: 'program-pick' }, 'Гра на лампі',
    el('select', { 'data-focus': 'program-picker', onchange: e => {
      const g = games.find(item => item.id === e.target.value);
      if (g) { preferGame(g.id, g.meta?.rev); render(); }
    } }, games.map(g => el('option', { value: g.id, selected: g.id === selected.id }, g.meta?.title || g.id)))) : null;
  const quick = el('section', { class: 'game-card quick' + (selected ? ' secondary' : '') },
    el('div', { class: 'game-card-body' }, el('span', { class: 'eyebrow' }, selected ? 'Без сценарію' : 'Швидкий старт'),
      el(selected ? 'h2' : 'h1', {}, 'Гра на кнопках'),
      el('small', {}, selected ? 'Свої питання й команди з пульта.' : 'Читайте питання вголос. Лампа визначить, хто натиснув першим, і підрахує бали.')),
    launchActions('quick', startQuick,
      el('button', { class: 'ghost small', 'data-focus': 'quick-rules', onclick: () => {
        showTab('settings'); document.getElementById('quick-rules').scrollIntoView({ block: 'center' });
      } }, 'Правила')));
  return el('div', { class: 'home' },
    running ? classicChoice(s) : null,
    s.mode === 'lamp' ? el('div', { class: 'banner' }, 'Лампа зараз світить як світильник. Почніть гру — і вона повернеться в режим гри.') : null,
    el('div', { class: 'layout' }, el('div', { id: 'home-start', tabindex: '-1' },
      el('nav', { class: 'home-setup-links', 'aria-label': 'Перевірка перед грою' },
        el('button', { onclick: () => focusHomeCheck('home-button-check') }, 'Перевірка кнопок'),
        el('button', { onclick: () => focusHomeCheck('home-hall-check') }, 'Екран залу та звук')),
      picker,
      el('div', { class: 'game-grid' },
        selected ? programCard(selected, info, roster) : null,
        quick,
        App.library && !App.libraryError ? null : el('div', { class: 'game-card muted-card', role: 'status' }, App.libraryError ? ['Не вдалося прочитати ігри з лампи. ', el('button', { class: 'small', onclick: () => loadLibrary(true) }, 'Повторити')] : [el('span', { class: 'spinner' }), 'Читаємо ігри з лампи…']),
        el('div', { class: 'game-card add' },
          el('div', { class: 'game-card-body' }, el('b', {}, 'Додати сценарій'), el('small', {}, 'Файл .brainring, ZIP, JSON або JSONL.')),
          el('div', { class: 'game-card-actions' }, gameFileButton('Відкрити файл', 'primary'),
            el('button', { class: 'ghost small', onclick: createGame }, 'Створити нову'))))),
      el('div', { class: 'side' }, teamsPanel(s, info), buttonCheckPanel(s, roster),
        el('div', { class: 'panel', id: 'home-hall-check', tabindex: '-1' }, el('h2', {}, 'Екран залу'), el('p', { class: 'muted small-text' }, 'Відкрийте «Екран залу ↗» у вікні проєктора. На іншому пристрої додайте медіа й перевірте звук окремо.'), hallSoundRow()),
        readinessPanel(s, roster),
        el('button', { class: 'back-start', onclick: () => focusHomeCheck('home-start') }, 'До вибору гри ↑'))));
}
function focusHomeCheck(id) {
  const panel = document.getElementById(id);
  if (!panel) return;
  panel.focus({ preventScroll: true });
  panel.scrollIntoView({ block: 'start' });
}
function plural(n, one, few, many) {
  const m10 = Math.abs(n) % 10, m100 = Math.abs(n) % 100;
  return `${n} ${m10 === 1 && m100 !== 11 ? one : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? few : many}`;
}
function teamsPanel(s, info) {
  const teams = homeTeams(s);
  const file = App.usePackageTeams !== false && info?.teams?.length ? info.teams : null;
  const edited = () => {
    App.homeTeamsEdited = true;
    if (!file) { App.usePackageTeams = false; packageTeams.checked = false; }
    reset.classList.remove('hidden');
  };
  const reset = el('button', { class: 'ghost small' + (App.homeTeamsEdited ? '' : ' hidden'), onclick: () => { App.homeTeamsEdited = false; App.homeTeams = null; render(); } }, 'Як на лампі');
  const rows = teams.map((t, i) => {
    const name = el('input', { value: t.name, maxlength: 40, 'data-draft': 'home.' + i, 'data-team': i, 'data-k': 'name', 'aria-label': `Назва команди ${i + 1}` });
    name.addEventListener('input', () => { t.name = name.value; edited(); });
    const color = el('input', { type: 'color', value: t.color, 'data-focus': 'color.' + i, 'data-team': i, 'data-k': 'color', 'aria-label': `Колір команди ${i + 1}` });
    color.addEventListener('input', () => { t.color = color.value; edited(); });
    return el('div', { class: 'team-row' }, color, name,
      el('button', { class: 'ghost small', 'aria-label': `Прибрати команду ${i + 1}`, title: 'Прибрати команду', disabled: teams.length <= 1, onclick: () => { teams.splice(i, 1); edited(); render(); } }, '×'));
  });
  const packageTeams = el('input', { type: 'checkbox', id: 'usePackageTeams', 'data-focus': 'roster-source',
    checked: App.usePackageTeams !== false, onchange: e => { App.usePackageTeams = e.target.checked; render(); } });
  const editor = [
    el('div', { class: 'team-list' }, rows),
    el('div', { class: 'row', style: { marginTop: '10px' } },
      el('button', { class: 'small', disabled: teams.length >= 32, onclick: () => { teams.push({ name: `Команда ${teams.length + 1}`, color: TEAM_PALETTE[teams.length % TEAM_PALETTE.length] }); edited(); render(); } }, '+ команда'),
      reset)
  ];
  return el('div', { class: 'panel', id: 'home-teams', tabindex: '-1' },
    el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Команди'), el('span', { class: 'pill' }, String((file || teams).length))),
    file ? el('ul', { class: 'file-teams' }, file.map(t => el('li', {}, el('i', { style: { backgroundColor: t.color } }), t.name))) : editor,
    el('label', { class: 'inline check-line' }, packageTeams, info?.teams?.length ? 'Для сценарію взяти команди з файлу' : 'Якщо в сценарії є команди, грають вони'),
    file ? rememberedDetails('home:local-roster', 'quick-roster', 'Склад для гри на кнопках', editor) : null);
}
// Button check: press every button, see which team lit up. Uses the classic
// controller check, so presses never score and the lamp flashes the colour.
function buttonCheckPanel(s, roster) {
  const c = App.check;
  if (!c) return el('div', { class: 'panel', id: 'home-button-check', tabindex: '-1' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Перевірка кнопок'),
    el('button', { class: 'small', onclick: startButtonCheck }, 'Почати')),
    el('p', { class: 'muted small-text' }, 'Натисніть кожну кнопку по черзі — тут засвітиться її команда. Бали не нараховуються.'));
  const file = App.program?.data?.teams;
  const teams = roster || (App.usePackageTeams !== false && file?.length ? file : homeTeams(s));
  const checked = teams.filter((_, i) => c.seen.includes(i + 1)).length;
  return el('div', { class: 'panel check-panel', id: 'home-button-check', tabindex: '-1' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Перевірка кнопок'),
    el('button', { class: 'primary small', onclick: stopButtonCheck }, 'Готово')),
    el('div', { class: 'check-grid' }, teams.map((t, i) => el('div', { class: 'check-team' + (c.seen.includes(i + 1) ? ' seen' : '') + (c.last === i + 1 && c.age < 1500 ? ' flash' : ''), style: { '--c': t.color } },
      el('i'), el('span', {}, t.name), el('b', {}, c.seen.includes(i + 1) ? '✓' : '')))),
    el('p', { class: 'muted small-text', role: 'status' }, c.offline ? 'Чекаємо на дані з лампи…' : checked === teams.length ? 'Є сигнал від кожної команди.' : `Є сигнал: ${checked} з ${teams.length}.`));
}
async function startButtonCheck() {
  if (App.check || App.checkBusy) return;
  App.checkBusy = true;
  try {
    const r = await Classic.cmd('check_on');
    if (App.pairing || App.state?.arena) return;
    if (!r.ok) { toast(r.res === 'unavailable' ? 'Зараз перевірка недоступна: спершу завершіть гру.' : 'Лампа не почала перевірку. Спробуйте між питаннями.', 4000, 'bad'); return; }
    followButtonCheck({ seen: [], last: 0, age: 0 });
  } catch (e) { toast('Немає зв’язку з лампою.', 3000, 'bad'); }
  finally { App.checkBusy = false; }
}
// A check left running (page reloaded, another laptop) is shown again with
// its «Готово», instead of looking like a Classic game on the lamp.
async function resumeButtonCheck() {
  if (App.check || App.checkBusy || App.checkProbed) return;
  App.checkProbed = true;
  try {
    const st = await Classic.state();
    if (!App.check && !App.pairing && !App.state?.arena && st?.status === 200 && Array.isArray(st.check?.seen))
      followButtonCheck(Object.assign({ seen: [], last: 0, age: 0 }, st.check));
  } catch (_) { /* nothing to resume */ }
}
function followButtonCheck(initial) {
  const check = App.check = initial; render();
  const tick = async () => {
    if (App.check !== check) return;
    const visual = () => JSON.stringify([check.seen, check.last, check.age < 1500, check.offline]);
    const before = visual();
    let st;
    try { st = await Classic.state(); } catch (e) { /* retry */ }
    if (App.check !== check) return;
    if (App.state?.arena) { App.check = null; return; }
    if (st?.status !== 200) { check.offline = true; check.last = 0; }
    else if (Array.isArray(st.check?.seen)) Object.assign(check, st.check, { offline: false });
    else App.check = null;
    if (!App.check || before !== visual()) {
      const panel = document.getElementById('home-button-check');
      if (panel) {
        const focused = panel.contains(document.activeElement), next = buttonCheckPanel(App.state);
        panel.replaceWith(next);
        if (focused) next.querySelector('button').focus({ preventScroll: true });
      }
    }
    if (App.check) App.checkTimer = setTimeout(tick, check.offline ? 1200 : 300);
  };
  tick();
}
async function stopButtonCheck() {
  clearTimeout(App.checkTimer); App.check = null; render();
  try { await Classic.cmd('check_off'); } catch (e) { /* the lamp ends the check by itself on the next game action */ }
}
async function startQuick(rehearsal = false) {
  if (App.preparingQuick || App.starting) return;
  App.preparingQuick = true;
  try { await prepareQuick(scopeKey(App.state), App.state?.rev, rehearsal === true); }
  finally { App.preparingQuick = false; }
}
async function prepareQuick(scope, revision, rehearsal) {
  if (writingRules && !(await writingRules)) return;
  const lib = await loadLibrary(true);
  if (!lib || App.libraryError) return toast('Не вдалося перевірити правила. Повторіть.', 3500, 'bad');
  const item = lib.scenarios.find(g => g.id === QUICK_ID);
  if (item && !item.builtin) return toast(quickConflict, 6000, 'bad');
  let rev = item?.meta?.rev;
  if (!item) {
    try {
      const r = await BR.upload(QUICK_ID, BRPack.toJsonl(quickPackage()), 0);
      if (!r.ok) return notify('Не вдалося підготувати гру', explain(r));
      rev = r.rev;
      await loadLibrary(true);
    } catch (e) { return toast(e.message, 3500, 'bad'); }
  }
  if (scope !== scopeKey(App.state) || revision !== App.state?.rev || App.tab !== 'game' || App.pairing)
    return toast(ERR.stale, 3500, 'bad');
  await startScenario(QUICK_ID, rehearsal, rev);
}
async function createGame() {
  // An untouched new game is not «unsaved changes»: the first edit makes it so.
  if (await Editor.load(BRPack.newPackage(Editor.freshId(), 'Нова гра'), null, null)) showTab('editor');
}
// One button that opens any game file: .brainring (zip with media), JSON, JSONL.
function gameFileButton(label, cls) {
  const input = el('input', { type: 'file', class: 'visually-hidden', accept: '.brainring,.zip,.json,.jsonl,application/zip,application/json' });
  input.addEventListener('change', () => fileAction(async () => { const f = input.files[0]; input.value = ''; if (f) await importGameFile(f); }));
  return el('label', { class: 'button ' + (cls || '') }, label, input);
}
// A game started on Android or on the lamp belongs to Classic, not to a
// "buttons" scenario. Joining it is a local UI action, not session.start.
// v1 and v2 have DISTINCT boot IDs. Match each one against its own API.
const CLASSIC_PHASES = { 0: 'Читання питання', 2: 'Кнопки відкриті', 3: 'Команда відповідає', 4: 'Питання завершено', 6: 'Час на відповідь вийшов', 7: 'Гру завершено' };
function knownClassic(s) {
  return s?.mode === 'classic' && s.closedScenarioHall !== true && !s.persist?.recoveryFailed && s.classicProgress === true &&
    Number.isInteger(s.question) && s.question > 0 && Number.isInteger(s.classicPhase) && !!CLASSIC_PHASES[s.classicPhase] &&
    !leftoverScores(s);
}
// Closing a finished game keeps its score on the lamp board (question 1,
// reading). That is the last result, not a Classic game to «continue».
function leftoverScores(s) {
  return s?.mode === 'classic' && s.question === 1 && s.classicPhase === 0 && !!s.teams?.some(t => t.score !== 0);
}
function classicChoice(s) {
  if (s.closedScenarioHall === true) return el('div', { class: 'banner', role: 'status' },
    'Гру закрито. Зал не бачить підсумків. Оберіть наступну гру.');
  if (leftoverScores(s)) return el('div', { class: 'banner', role: 'status' },
    'На лампі залишився рахунок попередньої гри. Нова гра почне з нуля.');
  if (!knownClassic(s) || s.classicPhase === 7) return el('div', { class: 'banner warn' },
    'На лампі є попередній рахунок. Перевірте його на телефоні: нова гра або репетиція обнулить бали.');
  return el('div', { class: 'resume-classic' },
    el('div', { class: 'eyebrow' }, 'Класична гра на лампі'),
    el('h2', {}, `Питання ${s.question} · ${CLASSIC_PHASES[s.classicPhase]}`),
    el('button', { class: 'primary', 'data-focus': 'classic:join', onclick: () => {
      if (App.state.boot !== s.boot || App.state.rev !== s.rev || !knownClassic(App.state)) return toast(ERR.stale);
      App.classic = { boot: s.boot }; render();
    } }, 'Продовжити гру'),
    el('span', { class: 'muted' }, 'Рахунок залишиться. Новий старт нижче обнулить його.'));
}
function classicMatches(s, c, owner) {
  return c?.status === 200 && c.v === 2 && !c.arena && !c.scenariosActive && !c.recoveryFailed && !c.lamp &&
    [c.g, c.q, c.ph, c.tm, c.tk, c.boot].every(Number.isInteger) && (owner == null || owner === c.boot) &&
    c.q === s.question && c.ph === s.classicPhase && c.teams?.length === s.teams.length &&
    s.teams.every((t,i) => c.teams[i]?.score === t.score && c.teams[i].name === t.name);
}
function classicStamp(c) { return [c.boot,c.g,c.q,c.ph,c.tm,c.tk].join(':'); }
async function readClassic(s, follow) {
  if (follow.pending || App.busy) return;
  const ticket = follow.pending = {}, start = performance.now();
  let c;
  try { c = await Classic.state(); } catch (_) { /* no controls on an unverified view */ }
  if (App.classic !== follow || ticket !== follow.pending) return;
  follow.pending = null;
  if (App.state?.rev !== s.rev || App.tab !== 'game') return;
  if (c?.status === 401) return pairing();
  const previous = follow.data;
  follow.data = performance.now() - start < 3000 && classicMatches(s, c, follow.owner) ? c : null;
  follow.rev = s.rev; follow.at = performance.now();
  if (follow.data) follow.owner = c.boot;
  // Elapsed time, radio diagnostics and free heap are not new controls.
  const visual = v => v && JSON.stringify([classicStamp(v), v.screen, v.available, v.maintenance, !!v.check, v.teams, v.openError, v.total]);
  if (visual(previous) !== visual(follow.data) || !document.querySelector('#classic-current')) render();
  else if (follow.data?.total) {
    const timer = document.querySelector('#classic-current #timer');
    if (timer) { timer.dataset.left = c.left; timer.dataset.at = follow.at; }
  }
}
function leaveClassic() { App.classic = null; render(); window.scrollTo(0, 0); }
async function classicAction(s, c, op) {
  const follow = App.classic;
  if (op === 'finish' && !await ask('Завершити класичну гру?', 'Гру не можна буде продовжити. Перевірте рахунок перед завершенням.', 'Завершити', {danger:true})) return;
  if (op === 'skip' && !await ask('Пропустити питання?', 'Завершити це питання без нових балів?', 'Пропустити', {danger:true})) return;
  const current = () => follow && follow === App.classic && follow.data && App.tab === 'game' && !App.pairing &&
    App.state?.boot === s.boot && App.rev === s.rev && Date.now() - App.lastOk < 3500 &&
    classicStamp(follow.data) === classicStamp(c) && !follow.data.check;
  if (App.busy || !current()) return toast(ERR.stale);
  App.busy = true; document.body.classList.add('command-pending');
  follow.pending = null;
  try {
    // Re-read after a dialog / an absent tab / a competing host. Only this
    // exact generation, team and round token may be judged. Never retry a POST.
    const fresh = await Classic.state();
    if (!current() || !classicMatches(s, fresh, c.boot) || !fresh.available || fresh.check || fresh.maintenance ||
        classicStamp(c) !== classicStamp(fresh)) return toast(ERR.stale, 4000, 'bad');
    const { g, q, ph, tm, tk } = c;
    const r = await Classic.call('POST', 'cmd', { cid: Classic.cid, n: ++Classic.n, op, g, q, ph, tm, tk });
    if (r.status === 401) return pairing();
    if (r.status !== 200 || !['accepted', 'duplicate'].includes(r.res))
      toast(r.res === 'stale' ? ERR.stale : 'Дію не підтверджено. Звірте рахунок із лампою.', 4500, 'bad');
  } catch (_) { toast('Немає підтвердження. Звірте стан із лампою перед наступною дією.', 4500, 'bad'); }
  finally {
    follow.data = null; follow.rev = null;
    App.busy = false; document.body.classList.remove('command-pending');
    App.epoch++; App.rev = -1; App.renderFailed = true;
    if (!App.pairing) {
      await confirmState();
    }
  }
}
function renderClassic(s) {
  const follow = App.classic, back = el('button', { class:'ghost', onclick:leaveClassic }, 'До вибору гри');
  if (follow.rev !== s.rev || performance.now() - follow.at > 3200) readClassic(s, follow);
  const c = follow.rev === s.rev && performance.now() - follow.at <= 3200 ? follow.data : null;
  if (!c || !c.available || c.check || c.maintenance) {
    setDock(null);
    return el('div', { class:'panel row', id: follow.rev === s.rev ? 'classic-current' : null },
      el('strong', { class:'grow', role:'status' }, follow.pending ? 'Звіряємо стан гри…' : c?.check ?
        'Триває перевірка кнопок. Завершіть її на пульті.' : 'Керування недоступне. Перевіряємо стан лампи…'), back);
  }
  const judging = c.ph === 3 || c.ph === 6, team = judging && c.teams[c.tm - 1];
  const send = op => () => classicAction(s, c, op);
  const actions = [], tools = [];
  if (team) {
    App.keys.ok = send('correct'); App.keys.bad = send('wrong');
    actions.push(...verdictButtons(team, 'classic:' + classicStamp(c)));
  } else if (c.ph === 0 || c.ph === 4) {
    if (!c.openError || c.ph === 4) {
      App.keys.primary = send(c.ph === 0 ? 'open' : 'next');
      actions.push(el('button', { class:'primary big', onclick:App.keys.primary }, key(c.ph === 0 ? 'Відкрити кнопки' : 'Наступне питання','Пробіл')));
    }
  } else if (c.ph === 2) actions.push(el('button', { class:'big', onclick:send('skip') }, 'Ніхто не відповів'));
  if (c.ph !== 7) {
    if ([0,3,6].includes(c.ph)) tools.push(el('button', { onclick:send('skip') }, 'Пропустити питання'));
    tools.push(el('button', { class:'warn', onclick:send('finish') }, 'Завершити гру'));
  }
  setDock(actions.length ? actions : null);
  const line = team ? 'Відповідає ' + team.name : CLASSIC_PHASES[c.ph];
  return el('div', { class:'layout live quick-live', id:'classic-current' }, el('div', { class:'live-main' },
    el('div', { class:'panel stage', style:team ? { '--c':team.color } : null },
      el('div', { class:'eyebrow' }, 'Класична гра · питання ' + c.q),
      el('div', { class:'stage-top' }, el('div', { class:'stage-line grow', role:'status' }, line),
        c.total ? clockView({ ...c, running:true }, follow.at) : null),
      c.ph === 6 ? el('p', {class:'muted'}, 'Час вийшов. Оцініть відповідь.') : null,
      c.openError ? el('p', {class:'muted'}, 'Зараз немає команд, які можуть натиснути. Пропустіть питання або перевірте команди на телефоні.') : null,
      c.ph === 7 ? resultsTable(c) : null)),
    c.ph !== 7 ? el('div', { class:'side live-side' }, el('div', { class:'panel score-panel' },
      el('h2', {}, 'Рахунок'), teamCards(c, {floor: team ? c.tm - 1 : -1}))) : null,
    el('div', {class:'live-extra row'}, back, tools));
}

// ---------------------------------------------------------------- arena game
function rememberedDetails(key, className, label, children, forceOpen, openFirst = false) {
  const details = el('details', { class: className, open: forceOpen || (App.disclosures.get(key) ?? openFirst) },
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
// Advance only from this pult's acknowledged verdict. A newer action wins.
function returnAfterAward(s, rev, q) {
  const a = s?.arena;
  if (!a || s.rev !== rev || a.q !== q || a.phase !== 'resolved' ||
      a.state !== 'running' || a.paused || a.technical || a.view !== 'auto' ||
      a.header.blocks[a.block]?.kind !== 'board') return;
  const key = scopeKey(s);
  setTimeout(() => {
    if (!document.activeElement?.dataset?.focus?.endsWith(':reveal') &&
        !App.busy && !App.pairing && App.tab === 'game' && App.state?.rev === rev &&
        scopeKey(App.state) === key && !document.querySelector('.modal:not(.hidden)'))
      actionFor(s)('block', { block: a.block });
  }, 1800);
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
  return actionFor(current)('question.close', { q: a.q, board: targetBlock });
}
function boardNavigation(s) {
  const a = s.arena;
  const pages = a.header.blocks.map((block, index) => ({ block, index })).filter(page => page.block.kind === 'board');
  return el('nav', { class: 'board-nav', 'aria-label': 'Ігрові поля' }, pages.map((page, i) => el('button', {
    class: 'board-page' + (page.index === a.block ? ' active' : '') + (page.block.locked ? ' locked' : ''),
    'aria-current': page.index === a.block ? 'page' : null,
    'data-focus': `${scopeKey(s)}:board-page:${page.index}`,
    title: page.block.locked ? lockText(s, page.block) : null,
    disabled: a.paused || page.block.locked || (page.index === a.block && a.q < 0),
    onclick: () => goToBoard(s, page.index)
  }, page.block.locked ? el('span', { class: 'page-number', 'aria-hidden': 'true' }, '🔒') : null, page.block.title || `Поле ${i + 1}`)));
}
// "Opens after N played questions" for a locked round.
function lockText(s, block) {
  const left = Math.max(0, (block.requires || 0) - (s.arena.played || 0));
  return left ? `Відкриється після ще ${plural(left, 'питання', 'питань', 'питань')}` : 'Відкриється після поточного питання';
}

function inCeremony(a) {
  return a?.state === 'finished' && a.stage?.final && (a.view === 'final' || a.stage.final.staged === true);
}
function awardsPending(a) {
  return inCeremony(a) && a.stage.final.shown < a.stage.final.total;
}
function renderArena(s) {
  const act = actionFor(s), a = s.arena, q = a.q;
  const finished = a.state === 'finished', block = a.header.blocks[a.block] || {};
  if (a.packageMissing) {
    setDock(null);
    if (!finished && a.canRecoverSource) {
      const title = q >= 0 ? 'Пауза · питання №' + (q + 1) : 'Технічна пауза';
      return el('div', { class: 'panel' }, el('h2', {}, title),
        el('p', {}, 'Рахунок збережено, але лампа не змогла прочитати питання. Спробуйте ще раз.'),
        el('p', { class: 'muted' }, 'Потрібна та сама версія гри. Після відновлення таймер залишиться на паузі.'),
        el('button', { class: 'primary', onclick: () => {
          // The technical-pause banner is the success message. A fast retry
          // must not leave the previous rejection on top of the restored game.
          for (const note of document.querySelectorAll('#toasts .bad'))
            if (note.textContent === ERR.source_unavailable) note.remove();
          return act('session.recover', {}, null, scopeOf(s));
        } }, 'Відновити питання'),
        resultsTable(s), el('div', { class: 'row' },
          el('button', { onclick: () => showTab('library') }, 'Перевірити ігри'),
          el('button', { onclick: () => finishGame(s) }, 'Завершити гру')));
    }
    return el('div', { class: 'panel' }, el('h2', {}, finished ? 'Гру завершено' : 'Гру не вдалося відновити після перезапуску'),
      el('p', { class: 'muted' }, finished ? saveMessage(s) : 'Питання гри недоступні. Перевірте відновлений рахунок і завершіть гру.'),
      resultsTable(s), el('div', { class: 'row' },
        finished ? el('button', { class: 'primary', onclick: () => act('session.close') }, 'Закрити гру') :
          el('button', { class: 'primary', onclick: () => finishGame(s) }, 'Завершити гру')));
  }
  if (!finished) App.keys.pause = a.paused ? () => resumeGame(s) : () => act('session.pause');
  dock(s);
  if (openingBlock(a)) return publicPanel(s, block);
  const board = block.kind === 'board' && !finished;
  const main = board ? boardStage(s, block) : el('div', { class: 'live-main' }, stageCard(s, block, finished));
  if (!finished && !board && a.scenario === QUICK_ID && a.questions.length === 200) {
    // Keep the score within the first phone screen. Skipping is not a
    // verdict, so don't put it next to the team currently answering.
    return el('div', { class: 'layout live quick-live' }, main,
      el('div', { class: 'side live-side' }, scorePanel(s, 1), journalPanel(s),
        a.paused ? null : gameControls(s, block)),
      el('div', { class: 'live-extra' }, publicPanel(s)));
  }
  const extra = el('div', { class: 'live-extra' });
  if (!finished && !a.paused) (board ? extra : main).append(gameControls(s, block));
  if (!finished && !a.paused && a.abilities?.length) extra.append(abilitiesPanel(s));
  extra.append(journalPanel(s));
  const step = board && a.q < 0 ? block.rows?.[0] || 1 :
    board && questionPresentation(s,a.q).hidePoints ? 1 : a.price || 1;
  const ceremony = inCeremony(a);
  // On a phone the stage manager must reach the next announcement before
  // the *private* standings. Keep a single action, not a second dock copy.
  if (ceremony) main.prepend(el('section',{class:'panel awards order-of-show','aria-label':'Оголошення місць'},
    hallSignal(), ceremonyPanel(s)));
  const side = el('div', { class: 'side live-side' }, finished ? null : scorePanel(s, Math.max(1,step)), publicPanel(s));
  return el('div', { class: 'layout live' + (board ? ' board-live' : ceremony ? ' hall-panel' : '') }, main, side, extra);
}
function observedAward(before, after) {
  const previous = before?.arena, a = after.arena;
  if (!a || !previous || scopeKey(before) !== scopeKey(after) || a.q < 0 ||
      previous.q !== a.q || a.phase !== 'resolved' || a.state !== 'running') return null;
  // Only announce a newly observed, single award. A question number is
  // reusable. Searching its entire journal would announce an old score
  // on a replay nobody won, or after reloading an already completed round.
  if (previous.phase === 'resolved') return before.rev === after.rev ? App.receipt : null;
  if (!['buzzer', 'cascade'].includes(a.type) || !Number.isInteger(previous.journalTotal)) return null;
  const fresh = a.journal.filter(e => e.q === a.q && e.seq > previous.journalTotal &&
    e.kind === 'award' && !e.undone && e.delta > 0 && after.teams[e.team]);
  return fresh.length === 1 && fresh[0].seq === a.journalTotal ? fresh[0] : null;
}
function correctAward(s) {
  const e = App.receipt;
  if (!e || e.undoable === false || s.arena.paused) return null;
  const act = actionFor(s), who = s.teams[e.team].name;
  return el('button', { class:'last-receipt', onclick:async () => {
    if (await ask(`Скасувати +${e.delta}?`,
      `Зняти ${plural(e.delta, 'бал', 'бали', 'балів')} з команди «${who}»? Питання залишиться зіграним.`,
      'Зняти бали', { danger:true })) {
      const current = App.state, game = current?.arena;
      if (!game || scopeKey(current) !== scopeKey(s) || current.rev !== s.rev ||
          game.q !== e.q || game.phase !== 'resolved' || game.paused || game.state !== 'running' ||
          current.teams[e.team]?.score !== s.teams[e.team].score ||
          !game.journal.some(x => x.seq === e.seq && x.q === e.q && x.team === e.team &&
            x.kind === 'award' && x.delta === e.delta && !x.undone && x.undoable !== false))
        return toast(ERR.stale, 3500, 'bad');
      await act('undo', {seq:e.seq}, 'Бали скасовано. Питання залишається зіграним.');
    }
  } }, `Скасувати +${e.delta}`);
}
function stageClock(a) {
  if (a.q < 0 || a.phase === 'resolved') return null;
  const timer = a.consult || a.timer;
  return timer && (timer.running || a.paused || a.answerExpired) && (timer.total || timer.left) ? timer : null;
}
function boardStage(s, block) {
  const a = s.arena, clock = a.technical ? null : stageClock(a);
  const line = phaseLine(s), grid = a.q < 0;
  const meta = [];
  if (a.rehearsal) meta.push('Репетиція');
  if (!grid) {
    meta.push(block.title || 'Поле');
    if (a.type !== 'buzzer') meta.push(QTYPE_UA[a.type] || a.type);
    if (!questionPresentation(s, a.q).hidePoints) meta.push(plural(a.price, 'бал', 'бали', 'балів'));
    if (a.circles > 1) meta.push(`коло ${a.circle + 1}/${a.circles}`);
  }
  if (a.consult && s.teams[a.consult.team]) meta.push(`Допомога: ${s.teams[a.consult.team].name}`);
  const head = el('div', { class: 'stagehead arena-stagehead' },
    el('div', { class: 'grow' },
      meta.length ? el('div', { class:'eyebrow' }, meta.join(' · ')) : null,
      (!grid || a.paused) && !a.technical ? el('h1', { class:'stage-line', role:'status' },
        line.color ? el('i', {style:{'--c':line.color}}) : null, line.text) : null,
      grid ? boardNavigation(s) : null),
    clock ? clockView(clock) : null,
    correctAward(s),
    a.paused ? null : el('button', { class:'small', onclick:App.keys.pause, title:'Клавіша P' }, 'Пауза'));
  return el('div', { class:'live-main arena-stage ' + (grid ? 'is-board' : 'is-question') },
    head, !a.technical ? questionSignal(s) : null,
    !a.technical && a.phase === 'resolved' ? scoreStrip(s,App.receipt?.team) : null,
    grid ? boardPanel(s, block) : questionPanel(s),
    !grid && !a.paused ? boardQuestionControls(s) : null);
}
function saveMessage(s) {
  if (s.arena.rehearsal) return 'Репетиція не потрапляє в історію.';
  if (s.persist?.pending) return 'Зберігаємо підсумки…';
  return s.persist?.ok ? 'Підсумки збережено в історії.' : 'Збереження підсумків не підтверджено. Не вимикайте лампу.';
}
function scorePanel(s, step) {
  const act = actionFor(s), a = s.arena;
  return el('div', { class: 'panel score-panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Рахунок'), a.paused ? null : stepInput(step)),
    teamCards(s, a.paused ? {} : { floor: a.phase === 'answer' ? a.player : -1, adjust: (t, d) => act('score.adjust', { team: t, delta: d, q: a.q }), step: () => stepValue(step) }));
}
// What is happening now, in words a host reads at a glance.
function phaseLine(s) {
  const a = s.arena, q = a.q;
  if (a.state === 'finished') return { text: 'Гру завершено' };
  if (a.paused) return { text: a.technical ? 'Технічна пауза' : 'Пауза' };
  if (q < 0) { const b = a.header.blocks[a.block] || {}; return { text: b.kind === 'info' ? b.title || 'Заставка' : (a.status || []).some(x => x & 3) ? 'Готові до наступного питання' : 'Гра готова: почніть перше питання' }; }
  const team = s.teams[a.player];
  switch (a.phase) {
    case 'ready': return { text: { written: 'Прочитайте завдання', numeric: 'Прочитайте завдання', auction: 'Аукціон: прочитайте тему', manual: 'Оцініть команди', info: 'Інформація для залу' }[a.type] || 'Читайте питання' };
    case 'open': return { text: a.rules && a.rules.buzzer === false ? 'Хто відповідає?' : 'Тисніть кнопки!', live: true };
    case 'answer': return { text: a.answerExpired ? `Час вийшов · ${team?.name || 'команда'}` : `Відповідає ${team ? team.name : 'команда'}`, color: team && team.color, live: true };
    case 'writing': return { text: 'Команди пишуть відповіді', live: true };
    case 'entry': return { text: 'Внесіть відповіді команд' };
    case 'bidding': return { text: 'Ставки команд' };
    case 'resolved': {
      const e = App.receipt;
      return e ? { text: `${s.teams[e.team].name}: +${e.delta}`, color: s.teams[e.team].color } :
        { text: (a.status[q] & 3) === 2 ? 'Питання анульовано' : a.type === 'info' ? 'Показано залу' : 'Питання завершено' };
    }
    default: return { text: PHASE_UA[a.phase] || '' };
  }
}
function stageCard(s, block, finished) {
  const a = s.arena, q = a.q;
  if (finished) return el('div', { class: 'panel stage finished' },
    el('div', { class: 'eyebrow' }, a.title || 'Підсумки'),
    el('h1', { class: 'stage-line' }, a.rehearsal ? 'Репетицію завершено' : 'Гру завершено'),
    !inCeremony(a) ? hallSignal() : null,
    awardsPending(a) ? el('p',{class:'closed-results'},'Повна таблиця тільки на пульті') : null,
    el('p', { class: 'muted', role: 'status' }, saveMessage(s)), resultsTable(s));
  const rows = a.questions.filter(r => r[1] === a.block), at = q >= 0 ? rows.indexOf(a.questions[q]) : -1;
  const line = phaseLine(s), clock = a.technical ? null : stageClock(a);
  const quick = a.scenario === QUICK_ID;
  const eyebrow = [a.header.blocks.length > 1 ? block.title || `Раунд ${a.block + 1}` : null, at >= 0 ? (quick ? `Питання ${at + 1}` : `Питання ${at + 1}/${rows.length}`) : null].filter(Boolean).join(' · ');
  const chips = [];
  if (q >= 0 && a.type !== 'buzzer') chips.push(el('span', { class: 'pill' }, QTYPE_UA[a.type] || a.type));
  if (q >= 0 && a.price && a.price !== 1) chips.push(el('span', { class: 'pill' }, plural(a.price, 'бал', 'бали', 'балів')));
  if (a.circles > 1 && q >= 0) chips.push(el('span', { class: 'pill' }, `коло ${a.circle + 1} з ${a.circles}`));
  if (a.consult && s.teams[a.consult.team]) chips.push(el('span', { class: 'pill warn' }, `Допомога: ${s.teams[a.consult.team].name}`));
  if (a.rehearsal) chips.push(el('span', { class: 'pill warn', title: 'Репетиція не потрапляє в історію' }, 'репетиція'));
  const card = el('div', { class: 'panel stage' + (line.live ? ' live' : '') + (a.paused ? ' paused' : ''), style: line.color ? { '--c': line.color } : null },
    el('div', { class: 'stage-top' }, el('div', { class: 'grow' },
      eyebrow ? el('div', { class: 'eyebrow' }, eyebrow) : null,
      el('div', { class: 'stage-line' + (line.color ? ' team-line' : ''), role: 'status' }, line.color ? el('i') : null, line.text),
      chips.length ? el('div', { class: 'sub' }, chips) : null),
      clock ? clockView(clock) : null, correctAward(s),
      a.paused ? null : el('button', { class: 'ghost small', onclick: App.keys.pause, title: 'Клавіша P' }, 'Пауза')));
  const tip = quick && !a.paused && q >= 0 && { ready: 'Прочитайте питання вголос, потім відкрийте кнопки.',
    open: 'Лампа визначить, хто натиснув першим.', answer: 'Вислухайте відповідь і виберіть «Вірно» або «Невірно».' }[a.phase];
  if (!a.technical && !quick) {
    const outcome = a.phase === 'resolved';
    const awarded = outcome && App.receipt && s.teams[App.receipt.team];
    card.append(el('div',{class:'row stage-summary'}, questionSignal(s),
      awarded ? el('strong',{class:'total-now'},'Рахунок: ' + plural(awarded.score,'бал','бали','балів')) : null));
    // A resumed or reloaded game may have no fresh award receipt.
    // Report the committed standings without guessing who just scored.
    if (outcome && !awarded) card.append(scoreStrip(s));
  }
  if (tip) card.append(el('p', { class: 'quick-tip' }, tip));
  if (q >= 0) { const body = questionPanel(s); body.querySelector('.qmeta')?.remove(); card.append(...body.childNodes); }
  else if (block.kind === 'info' && block.text && block.text !== block.title) card.append(el('div', { class: 'qtext' }, block.text));
  return card;
}
async function finishGame(s, label = 'Завершити гру') {
  const a = s.arena, send = actionFor(s);
  // Respect a deliberate blackout, logo or a reveal already in progress.
  const keep = a.packageMissing || ['logo','blank','final'].includes(a.view);
  const offer = !keep && a.scenario !== QUICK_ID && s.teams.filter(t => t.active !== false).length > 1;
  const history = a.rehearsal ? 'Репетиція не потрапить в історію.' :
    s.persist?.ok || s.persist?.pending ? 'Лампа збереже підсумки в історії.' : 'Немає гарантії, що підсумки збережуться. Запишіть рахунок.';
  const message = el('span', {}, `Цю гру не вдасться продовжити. ${history} `);
  let staged;
  if (offer) {
    const show = a.header.blocks[0]?.kind === 'info' && a.header.blocks.some(b => b.kind === 'board');
    staged = el('input', {type:'checkbox', checked:show, 'aria-describedby':'finish-effect'});
    const hint = el('span',{id:'finish-effect'});
    const update = () => { hint.textContent = staged.checked ? 'У залі відкриєте команди від останньої до першої.' :
      'Зал одразу побачить повний рахунок.'; };
    staged.addEventListener('change',update); update();
    message.append(el('label',{class:'finish-choice'},staged,'Оголошувати місця по черзі'),hint);
  } else message.append(keep ? 'Екран залу не зміниться.' : 'Глядачі побачать підсумки.');
  if (!await ask('Завершити гру?', message, label, {danger:true})) return;
  if (!staged?.checked) return send('session.finish');

  // The lamp's FinalView excludes undisclosed positions and team scores from
  // the public JSON. Enter it BEFORE finishing: no flash of the entire podium.
  // Never advance the reveal here. A second operator or a reboot between
  // these two scoped commands must not finish a different revision.
  const curtain = await send('view', {view:'final'});
  if (!curtain.ok) return;
  const current = App.state, game = current?.arena;
  if (!game || scopeKey(current) !== scopeKey(s) || game.state !== 'running' || game.view !== 'final' ||
      !Number.isInteger(curtain.rev) || current.rev !== curtain.rev || !game.stage?.final)
    return toast('Сцена змінилася. Гру не завершено цим пультом. Звірте стан із лампою.', 5000, 'bad');
  return actionFor(current)('session.finish');
}
function verdictButtons(t, verdict, timer) {
  return [
    el('div', { class: 'who grow' + (timer !== undefined ? ' score-now' : ''), style: { '--c': t.color } },
      el('i'), timer === undefined ? 'Відповідає: ' + (t.name || '?') : el('b',{},t.name || '?'), timer !== undefined ? el('span',{},plural(t.score,'бал','бали','балів')) : null,
      timer ? el('span',{class:'remaining','data-left':timer.left,'data-running':timer.running?'1':'','data-at':App.fetchedAt},fmtTime(timer.left)) : null),
    el('button', { class: 'ok big', 'aria-keyshortcuts': '1', 'data-focus': verdict + ':yes', onclick: App.keys.ok }, key('Вірно', '1')),
    el('button', { class: 'bad big', 'aria-keyshortcuts': '0', 'data-focus': verdict + ':no', onclick: App.keys.bad }, key('Невірно', '0'))
  ];
}
// Main actions of the moment: verdict while a team answers, otherwise the next step.
function dock(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q;
  if (a.state === 'finished') {
    // Starting a new scenario enables every slot. Never silently reactivate
    // a withdrawn team: the host must pick a lineup on the start screen.
    const live = a.rehearsal && s.teams.every(t => t.active);
    const pending = awardsPending(a);
    const close = el('button', { class: live || pending ? 'ghost close-show' : 'primary big', onclick: async () => {
      if (pending && !await ask('Закрити гру до кінця оголошення?',
          'Не всі місця оголошено. Якщо закрити гру, продовжити оголошення не вдасться.',
          'Закрити без оголошення', {danger:true})) return;
      return act('session.close');
    } }, 'Закрити гру');
    setDock(live ? [close, el('button', { class: pending ? 'ghost' : 'primary big', onclick: () => afterRehearsal(s) }, 'Почати гру з нуля')] :
      [el('span', { class: 'grow muted' }, pending ? 'Не всі місця оголошено.' :
        a.rehearsal ? 'Не всі команди грають. Закрийте репетицію й перевірте склад.' : 'Закрийте гру, щоб обрати наступну.'), close]);
    return;
  }
  if (a.paused && a.technical) {
    // Bring the one action bar to the checkpoint itself, not a competing
    // fixed prompt that covers the scores it asks the host to verify.
    setDock(null);
    document.querySelector('#banners .recovery-actions').id = 'dock';
    App.keys.explicit = true;
    return;
  }
  const items = [];
  if (a.phase === 'answer' && !a.paused) {
    const t = s.teams[a.player] || {};
    App.keys.ok = () => act('judge', { q, team: a.player, ok: true });
    App.keys.bad = () => act('judge', { q, team: a.player, ok: false });
    const verdict = `${scopeKey(s)}:${q}:${a.player}:${s.rev}:verdict`;
    items.push(...verdictButtons(t, verdict, a.scenario === QUICK_ID ? undefined : stageClock(a)));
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
    if (!a.paused && (boardGrid || boardResolved) && !nextQuestion) {
      // Turn a completed field into an explicit transfer, not a second
      // selection of a played cell. Never auto-advance an active replay.
      const target = nextUnplayedBlock(a);
      if (target >= 0) {
        const title = a.header.blocks[target].title || 'Раунд ' + (target + 1);
        setDock([el('button', { class: 'primary big', 'data-focus': scopeKey(s) + ':round:' + target,
          onclick: () => goToBoard(s, target) }, (target > a.block ? 'Далі: ' : 'Залишились питання: ') + title)]);
        return;
      }
    }
    const canFinish = !a.paused && lastBlock && !nextQuestion && ['idle', 'resolved'].includes(a.phase);
    const label = a.paused ? 'Продовжити' : boardResolved ? 'Назад на поле' : canFinish ? 'Завершити гру' : boardGrid ? null : block.kind === 'info' && q < 0 ? (a.block === 0 ? 'Почати гру' : 'Далі') : { idle: 'Наступне питання', ready: { buzzer: 'Відкрити кнопки', cascade: 'Відкрити кнопки', written: 'Почати відлік', numeric: 'Почати відлік', auction: 'Почати ставки', info: 'Далі', manual: 'Оцінити команди' }[a.type] || 'Далі', resolved: 'Наступне питання', writing: 'Зупинити час' }[a.phase];
    if (label) {
      const proceed = a.paused ? () => resumeGame(s) : boardResolved ? () => goToBoard(s, a.block) :
        canFinish ? () => finishGame(s, 'Завершити') : () => act('next');
      // During a scene, Space normally means play/pause. It must not cut a
      // video short and put the board on screen unless the host chose Start.
      // A restored clock must not restart just because Space/Enter was left
      // pressed during a reboot or after entering a correction. The labelled,
      // explicitly focused button still works normally with a keyboard.
      App.keys.explicit = (openingBlock(a) && a.view !== 'auto') || a.view === 'final' || timerChoices(a).length > 0;
      if (!App.keys.explicit) App.keys.primary = proceed;
      items.push(el('button', { class: 'primary big', 'data-focus': `${scopeKey(s)}:${q}:primary:${label}`,
        disabled: a.paused && !!clockPersistence(s), onclick: proceed }, key(label, App.keys.explicit ? null : 'Пробіл')));
    }
    if (boardGrid && !a.paused && !canFinish) items.push(el('span', { class: 'muted board-instruction' }, nextQuestion ? 'Оберіть питання на полі' : 'Поле зіграно. Оберіть інше поле.'));
    if (!a.paused && a.phase === 'open') items.push(el('button', { class: 'big', onclick: () => act('capture.close') }, 'Ніхто не відповів'));
    items.push(el('span', { class: 'grow' }));
  }
  if (!a.paused && q >= 0 && a.type === 'cascade' && a.clues && a.clue + 1 < a.clues && ['ready', 'open', 'answer'].includes(a.phase)) items.push(el('button', { class:'advance-clue', 'data-focus': `${scopeKey(s)}:${q}:clue`, onclick: () => act('clue.next') }, 'Наступна підказка'));
  if (!a.paused && ((a.timer && a.timer.running && a.timer.left > 0) || (a.consult && a.consult.left > 0))) items.push(el('button', { class:'extend-time', 'data-focus': `${scopeKey(s)}:${q}:extend`, onclick: () => act('timer.add', { seconds: 10 }), title: 'Додати 10 секунд до поточного таймера' }, '+10 с'));
  setDock(items.some(item => item && (item.tagName === 'BUTTON' || item.querySelector && item.querySelector('button'))) ? items : null);
}
function gameControls(s, block) {
  const act = actionFor(s);
  const a = s.arena, q = a.q, h = a.header || { blocks: [] };
  const row = el('div', { class: 'panel row controls' });
  if (q >= 0 && block.kind !== 'board') {
    const output = questionOutput(s); if (output) row.append(output);
    if (a.phase !== 'resolved') row.append(el('button', { onclick: async () => {
      if (a.phase === 'ready' || await ask('Пропустити питання?', 'Питання вже розпочато. Закрити його без нових балів?', 'Пропустити', { danger: true })) act('question.close', { q });
    }, title: 'Закрити питання без нарахування балів' }, 'Пропустити питання'));
    if (a.phase === 'ready' && a.scenario !== QUICK_ID) row.append(el('button', { class: 'ghost', onclick: () => act('unselect') }, 'Назад'));
  }
  row.append(el('span', { class: 'grow' }));
  const boardTabsOnly = block.kind === 'board' && h.blocks.every(b => b.kind === 'board');
  if (h.blocks.length > 1 && !boardTabsOnly && (block.kind === 'board' || ['idle', 'resolved'].includes(a.phase))) row.append(el('label', { class: 'inline' }, 'Раунд', el('select', { 'data-focus': `${scopeKey(s)}:block`, onchange: async e => {
    const select = e.target, target = Number(select.value);
    if (block.kind === 'board') { await goToBoard(s, target); if (select.isConnected && App.state.arena) select.value = String(App.state.arena.block); }
    else act('block', { block: target });
  } },
    h.blocks.map((b, i) => el('option', { value: i, selected: i === a.block, disabled: b.locked && i !== a.block }, `${b.locked ? '🔒 ' : ''}${i + 1}. ${b.title || 'Раунд ' + (i + 1)}${b.locked ? ' — ' + lockText(s, b).toLowerCase() : ''}`)))));
  return row.children.length > 1 ? row : document.createDocumentFragment();
}
async function returnToGame(s) {
  const act = actionFor(s), a = s.arena;
  const final = a.stage?.final;
  if (a.state === 'finished' && final && final.staged !== false) {
    if (final.shown < final.total && !await ask('Показати всі місця одразу?',
      'Зал побачить повний підсумковий рахунок разом із переможцями.', 'Показати всі місця', {danger:true})) return;
    return act('view', { view: 'auto', publishFinal: true });
  }
  if (a.questionSealed !== true && a.answerShown && a.q >= 0 && !a.paused && a.state !== 'finished' &&
      !await ask('Повернути питання з відповіддю?', 'Разом із питанням зал побачить правильну відповідь. Щоб не показувати її, спочатку сховайте відповідь на пульті.', 'Показати в залі', { danger: true })) return;
  return act('view', { view: 'auto' });
}
function revealControls(s) {
  const act = actionFor(s), a = s.arena, key = `${scopeKey(s)}:${a.q}`, data = App.questionCache[key];
  if (a.questionSealed === true) return [];
  // Text and answer flags survive a cut to the logo, scores or a show scene.
  // Don't claim anything is currently visible or arm a reveal off-stage.
  if (a.view && a.view !== 'auto') return [
    el('span', { class: 'muted' }, 'Питання не на екрані залу.'),
    a.answerShown ? el('button', { onclick: () => act('reveal', { answer: false }) }, 'Сховати відповідь') : null,
    el('button', { onclick: () => returnToGame(s) }, a.answerShown ? 'Повернути з відповіддю' : 'Повернути питання в зал')
  ].filter(Boolean);
  if (!data) return [];
  const media = data.media || [], controls = [];
  if (data.text || data.clues?.length || media.some(m => !m.show || m.show === 'question')) {
    controls.push(el('button', { class: a.textShown ? 'on' : '', 'aria-pressed': String(!!a.textShown), 'data-focus': key + ':text',
      onclick: () => act('reveal', { text: !a.textShown }), title: 'Текст і медіа питання на екрані залу. Діє для цього й наступних питань гри' }, a.textShown ? 'Текст показано' : 'Показати текст'));
  }
  const answer = answerButton(s, false);
  if (answer) controls.push(answer);
  return controls;
}
// Once judged, the host can show the answer or advance. Put the one reveal
// next to the confirmed hall signal, not underneath a variable-length question.
// Before judgement keep it below the private hint, with its confirmation.
function questionSignal(s) {
  const answer = answerButton(s, true);
  return answer ? el('div', {class:'result-output', role:'group', 'aria-label':'Екран залу'},
    hallSignal(), answer) : hallSignal();
}
function answerButton(s, atResult) {
  const a = s.arena;
  const resolved = a.phase === 'resolved' && a.scenario !== QUICK_ID;
  if (atResult !== resolved || a.q < 0 || a.paused || a.questionSealed === true || (a.view && a.view !== 'auto')) return null;
  const key = `${scopeKey(s)}:${a.q}`, data = App.questionCache[key];
  if (!data || !(data.answer || data.target !== undefined || data.media?.some(m => m.show === 'answer'))) return null;
  const act = actionFor(s);
  const reveal = async () => {
    if (!a.answerShown && a.phase !== 'resolved' && !await ask('Показати відповідь у залі?',
      ['buzzer','cascade'].includes(a.type) ? 'Питання завершиться без нарахування нових балів. Таймер зупиниться, кнопки закриються. Приховування відповіді не відновить гру.' :
      'Питання ще триває. Відповідь побачать гравці. Щоб переглянути її лише на пульті, відкрийте «Відповідь для ведучого».',
      'Показати в залі', { danger: true })) return;
    await act('reveal', { answer: !a.answerShown });
  };
  return el('button', { class: a.answerShown ? 'on' : '', 'aria-pressed': String(!!a.answerShown), 'data-focus': key + ':reveal',
    title: 'Відповідь на екрані залу', onclick: reveal }, a.answerShown ? 'Відповідь показано' : 'Показати відповідь');
}
function questionOutput(s) {
  const controls = revealControls(s), a = s.arena;
  if (!controls.length) return null;
  const visible = (!a.view || a.view === 'auto') && a.answerShown;
  return el('div', {class:'row projection' + (visible ? ' revealing' : ''),role:'group','aria-label':'Екран залу'},
    el('span',{class:'eyebrow'},'Показ у залі'), controls);
}
function nextUnplayedBlock(a) {
  return a.header.blocks.findIndex((b, i) => !b.locked &&
    (b.kind === 'info' ? i === a.block + 1 : a.questions.some((row, j) => row[1] === i && !a.status[j])));
}
function boardQuestionControls(s) {
  const a = s.arena;
  // Usually the dock returns to this board. Once it leads to a new round,
  // retain a secondary way to inspect or replay the current board.
  const transfer = !a.paused && a.phase === 'resolved' &&
    !a.questions.some((row, i) => row[1] === a.block && !a.status[i]) && nextUnplayedBlock(a) >= 0;
  return el('div', { class:'panel row question-tools' },
    questionOutput(s),
    (a.phase !== 'resolved' || transfer) ? el('button', {class:'ghost', 'data-focus':`${scopeKey(s)}:${a.q}:back`,
      onclick:() => goToBoard(s, a.block)}, 'Назад на поле') : null);
}
// The lamp, not a local counter, owns the cue. Reading a saved stage is
// deliberately silent: no POST on reload or on a second host joining.
function openingBlock(a) {
  return a.state === 'running' && !a.paused && a.block === 0 && a.q < 0 &&
    a.header.blocks[0]?.kind === 'info' && a.header.blocks.length > 1;
}
function openingRules(s, info) {
  const rules = info?.rules || {};
  const hasBuzz = info?.hasBuzz;
  const time = n => n === 0 ? 'без обмеження' : n + ' с';
  const penalty = {ignore:'не враховується',block:'команда пропускає питання',penalty:'штраф','block+penalty':'штраф і пропуск питання'};
  const price = p => p === 'price' ? 'вартість питання' : p === 'none' || p === 0 ? 'без зміни балів' : p;
  const lines = [
    rules.buzzer === false ? 'Ведучий сам обирає команду, яка відповідає.' :
      rules.buzzer === true && 'Прочитайте питання, відкрийте кнопки й вислухайте першу команду.',
    Number.isInteger(rules.captureSeconds) && rules.buzzer !== false && `Час на натискання: ${time(rules.captureSeconds)}.`,
    Number.isInteger(rules.answerSeconds) && `Час на відповідь: ${time(rules.answerSeconds)}.`,
    rules.falseStart in penalty && rules.buzzer !== false && `Фальстарт: ${penalty[rules.falseStart]}.`,
    rules.correct !== undefined && `Правильна відповідь: ${price(rules.correct)}.`,
    rules.wrong !== undefined && `Помилка: ${rules.wrong && rules.wrong !== 'none' ? 'мінус ' : ''}${price(rules.wrong)}.`,
    rules.chooser === 'lastCorrect' && 'Наступне питання обирає команда, яка відповіла правильно.'
  ].filter(text => hasBuzz && text);
  lines.push(
    info?.auction === 'mixed' && 'Аукціон: в одних питаннях грають усі команди зі ставками, в інших — переможець торгів.',
    info?.auction === 'each' && 'Аукціон: прийміть ставки команд і оцініть кожну відповідь окремо.',
    info?.auction === 'highest' && 'Аукціон: зафіксуйте ставки й вислухайте переможця торгів.'
  );
  if (!lines.some(Boolean)) lines.push('Умови дивіться в кожному питанні.');
  const game = s.arena.title || 'гра';
  return notify(`Правила · ${game}`, lines.filter(Boolean).join('\n') + '\n\nЦе підказка для ведучого. Окремі раунди й питання можуть мати власні правила.');
}
const supportsShowCues = stage => stage?.cueSupported === true || showCueId(stage) !== null;
function introControl(s, label) {
  const a = s.arena, active = a.view === 'intro', replay = active && supportsShowCues(a.stage);
  return el('button', { class: active ? 'on' : '', 'aria-pressed': replay ? null : String(active),
    'data-focus': 'scene:intro', disabled: !!a.paused || active && !replay,
    onclick: () => actionFor(s)('view', {view:'intro'}) }, replay ? 'Повторити інтро' : label);
}
function showOpening(s, block, info, team, output, finalRow) {
  const a = s.arena, act = actionFor(s), stage = a.stage || {};
  // New lamps have validated private defaults ready before the authored
  // package is available. Use the same facts as Android, never a guessed rule.
  const opening = stage.opening;
  if (opening) info = {...info, ...opening, rules:opening.rules, hasBuzz:!!opening.rules};
  const supports = stage.lineupSupported === true;
  const cards = supports && a.view === 'card';
  const current = (a.view === 'team' || cards) && stage.team;
  const order = s.teams.map((t, i) => t.active === false ? -1 : i).filter(i => i >= 0);
  const pos = current ? order.indexOf(current.index) : -1;
  const next = pos >= 0 ? order[pos + 1] : undefined;
  const values = a.view === 'dice' && stage.dice?.values;
  const names = {
    intro:'Інтро', lineup:'Усі команди', logo:'Заставка', blank:'Чорний екран', scores:'Рахунок',
    prize:'Призи', final:'Підсумки', board:'Ігрове поле'
  };
  const heading = current ? current.name : values ? values.join(' + ') + ' = ' + values.reduce((n,v) => n + v, 0) :
    names[a.view] || block.title || 'Відкриття';
  const scene = current ? `Команда ${pos + 1} з ${order.length}` : values ? 'Жеребкування' : 'Відкриття';
  const subtitle = a.view === 'auto' && block.text && block.text !== heading ? block.text :
    a.view === 'intro' ? (info?.introVideo ? 'Після ролика представте команди або почніть гру.' :
      'Представте команди або почніть гру.') :
    cards ? 'Лише картки · без відео' : a.view === 'lineup' ? 'Усі в зборі. Можна починати гру.' : '';
  const show = view => act('view', {view});
  const present = (i, view) => {
    if (!order.includes(i) || !(view === 'team' || view === 'card' && supports)) return;
    const silentAfterBoot = view === 'team' && supportsShowCues(stage) && showCueId(stage) === null;
    if (current && a.view === view && i === current.index && !silentAfterBoot) return toast('Цю команду вже обрано.');
    return act('view', { view, team:i });
  };
  const cue = (name, view, fn) => el('button', {
    'aria-pressed': String(a.view === view), class: a.view === view ? 'on' : '',
    onclick: fn || (() => { if (a.view !== view) return show(view); })
  }, name);
  const together = supports ? cue('Показати всі команди','lineup') : null;
  const last = current && pos === order.length - 1;
  const advance = next != null ? el('button', { class:'follow', onclick:() => present(next, a.view) }, `Далі: ${s.teams[next].name}`) :
    last && together ? together : null;
  if (advance) advance.classList.add('follow');
  const hero = el('header', { class:'cue-head' },
    el('div', {class:'cue-type'}, el('div',{class:'cue-context'},
      el('span', {class:'eyebrow'}, (a.rehearsal ? 'Репетиція · ' : '') + scene), hallSignal()),
      el('button', {class:'ghost small',onclick:App.keys.pause, title:'Клавіша P'}, 'Пауза')),
    el('div', { class:'cue-info', role:'status' },
      el('h1', {}, heading), subtitle ? el('p',{},subtitle) : null),
    advance,
    current?.photo && current.photo.type === 'image' ?
      hostMedia(`${scopeKey(s)}:opening:${current.index}`, [current.photo]) :
      el('div', { class:'rig', 'aria-hidden':'true' }, [0, 1, 2, 3].map(() => el('i'))));
  const scenes = el('div', {class:'cue-scenes',role:'group','aria-label':'Відкриття гри'},
    info?.intro ? introControl(s, 'Інтро') : null,
    el('button', {class:'host-rules',disabled:!info || info.failed && !opening,
      onclick:() => openingRules(s, info), 'aria-label':'Правила', 'aria-description':'Тільки на пульті'},
      'Правила',el('small',{},'Лише на пульті')),
    cue('Кубики','dice', () => act('dice.roll', { count:2, sides:6 })),
    info?.prizes ? cue('Призи','prize') : null);
  const pick = el('div', { class:'cue-pick' },
    el('h2',{},'Представлення команд'),
    el('div',{class:'cue-actions'}, team,
      el('button', { class:'present', disabled:!team.options.length, onclick:() => present(Number(team.value),'team') }, 'Представити'),
      supports ? el('button', { disabled:!team.options.length, onclick:() => present(Number(team.value),'card') }, 'Лише картка') : null),
    !last ? together : null);
  return el('div', {class:'layout live hall-panel opening-live'},
    el('div', {class:'live-main'},
      el('section', {class:'panel curtain'}, hero, teamVideoControls(s, false), scenes,
        info?.failed ? el('p', {class:'muted',role:'status'}, 'Не вдалося прочитати правила й список сцен. ',
          el('button', {class:'small',onclick:() => {App.pkgInfo = null; render();}},'Повторити')) : null,
        pick),
      el('p', {class:'muted cue-continue'}, 'Відкриття можна пропустити. «Почати гру» веде до першого раунду.')),
    el('div', {class:'side live-side'},
      el('div', {class:'panel'}, el('h2',{},'Екран залу'), output, hallSoundRow()),
      el('div', {class:'panel show-roster'}, el('h2',{},'Порядок виходу'), order.map((i,k) =>
        el('div',{class:'row','aria-current': i === current?.index ? 'step' : null },
          el('b',{},String(k+1).padStart(2,'0')), el('i',{class:'dot',style:{background:s.teams[i].color}}), s.teams[i].name))),
      el('button',{class:'ghost warn', onclick: () => finishGame(s)},'Завершити гру')),
    el('div',{class:'live-extra'},
      rememberedDetails('curtain:extra','panel','Раунд, бали й журнал',[
        gameControls(s,block),scorePanel(s,1),a.abilities?.length ? abilitiesPanel(s) : null,
        journalPanel(s), finalRow
      ])));
}
function ceremonyPanel(s) {
  const a = s.arena, act = actionFor(s), finished = a.state === 'finished';
  const final = a.stage?.final, shown = final?.shown || 0;
  const total = final?.total ?? s.teams.filter(t=>t.active !== false).length;
  if (!total) return null;
  if (a.view !== 'final' && awardsPending(a)) {
    return el('div',{class:'row final-tools'},
      el('span',{class:'reveal-count',role:'status'},'Відкрито команд: ' + shown + ' з ' + total),
      el('button',{class:'primary',onclick:() => act('view',{view:'final'})},'Повернути оголошення'));
  }
  const staged = a.view === 'final', next = final?.ranking?.[total - shown - 1];
  const name = next && s.teams[next.team]?.name;
  const announce = async () => {
    if (!finished && !staged && !await ask('Оголосити місця до завершення гри?',
      'Зал побачить поточне місце команди. Рахунок ще може змінитися. Щоб оголосити остаточні місця, спершу завершіть гру.',
      'Оголосити зараз',{danger:true})) return;
    if (App.busy) return;
    const button = document.querySelector('.final-tools button.primary');
    if (button) button.disabled = true;
    try { return await act('final.next'); }
    finally { if (button?.isConnected) button.disabled = false; }
  };
  return el('div',{class:'row final-tools'},
    staged ? el('span',{class:'reveal-count',role:'status'},`Відкрито команд: ${shown} з ${total}`) : null,
    staged && finished && name ? el('div',{class:'reveal-cue',id:'next-honour'},
      el('span',{class:'eyebrow'},'Далі в залі · місце ' + next.place),
      el('strong',{},name),
      Number.isInteger(next.score) ? el('span',{class:'award-total'}, plural(next.score,'бал','бали','балів')) : null) : null,
    shown < total ? el('button', {class:finished && staged ? 'primary' : '',onclick:announce,
      'aria-describedby':staged && finished && name ? 'next-honour' : null},
      // The hall already shows the full table: offer the ceremony, quietly.
      finished && !staged ? 'Оголосити місця по черзі' : finished ? 'Оголосити наступну команду' : staged && shown > 0 ? 'Відкрити наступне місце' : 'Оголосити переможців') :
      staged ? null : el('button',{onclick:() => act('view',{view:'final'})},'Показати всі місця'),
    staged && shown ? el('button',{class:'ghost',onclick:() => act('final.prev')},'Сховати місце') : null);
}
function publicPanel(s, opening) {
  const act = actionFor(s);
  const a = s.arena, finished = a.state === 'finished', info = packageInfo(s);
  const hasBoard = a.header.blocks[a.block]?.kind === 'board';
  const views = ['auto', !finished && !a.paused && 'scores', hasBoard && !finished && !a.paused && 'board', 'logo', 'blank'].filter(Boolean);
  const cur = (finished || a.paused) && ['scores', 'board'].includes(a.view) ? 'auto' : a.view;
  const names = { auto: finished ? 'Підсумки' : a.paused ? 'Пауза' : 'Гра', scores: 'Рахунок', board: 'Поле', blank: 'Чорний', logo: 'Заставка' };
  const team = rememberSelect(el('select', { 'aria-label': 'Яку команду представити' }, s.teams.map((t, i) => t.active === false ? null : el('option', { value: i }, t.name))), 'presentTeam');
  const ceremony = inCeremony(a), finalRow = ceremony ? null : ceremonyPanel(s);
  const output = el('div', { class: 'seg', role: 'group', 'aria-label': 'Що показувати глядачам' }, views.map(v => el('button', {
    class: v === cur ? 'on' : '', 'aria-pressed': String(v === cur), 'data-focus': `scene:${v}`,
    onclick: () => { if (v !== cur) return v === 'auto' ? returnToGame(s) : act('view', { view: v }); }
  }, names[v])));
  if (opening) return showOpening(s, opening, info, team, output, finalRow);
  const show = el('div', { class: 'show-tools' },
    el('div', { class: 'row' }, el('span', { class: 'inline grow' }, team),
      el('button', { class: a.view === 'team' ? 'on' : '', disabled: !team.options.length, onclick: () => act('view', { view: 'team', team: Number(team.value) }) }, 'Представити')),
    el('div', { class: 'row' },
      el('button', { class: a.view === 'dice' ? 'on' : '', onclick: () => act('dice.roll', { count: 2, sides: 6 }), title: 'Лампа кидає два кубики, зал бачить результат' }, '🎲 Кубики'),
      info?.intro ? introControl(s, '▶ Інтро') : null,
      info && info.prizes ? el('button', { class: a.view === 'prize' ? 'on' : '', onclick: () => act('view', { view: 'prize' }) }, '🏆 Призи') : null,
      el('button', { class: 'ghost', onclick: soundCheck, title: 'Короткий сигнал на екрані залу: чи чути зал' }, '🔊 Перевірити звук')));
  const hint = cur !== 'final' && awardsPending(a) ?
    '«Повернути оголошення» покаже лише вже відкриті місця.' : cur === 'final' && finished ? (a.stage?.final?.shown < a.stage?.final?.total ?
    'У залі видно лише відкриті місця. «Підсумки» покаже всю таблицю.' : 'Усі місця відкрито.') : cur === 'auto' ? (finished ? '«Підсумки» відкривають повний рахунок.' : a.paused ? 'Гра залишається на паузі.' : 'У режимі «Гра» сигнал для залу змінюється разом із грою.') :
    !finished && SCENES.includes(a.view) ? 'Сцена зникне, коли оберете наступне питання.' : `Щоб повернутися, натисніть «${names.auto}».`;
  return el('div', { class: 'panel' + (ceremony ? '' : ' hall-panel') + (finished ? ' awards' : '') },
    el('h2', {}, 'Екран залу'),
    finished ? finalRow : null, output,
    el('p', { class: 'muted hint' }, hint),
    el('h3', {}, 'Шоу'), show, teamVideoControls(s),
    info?.failed ? el('p', { class: 'muted small-text', role: 'status' }, 'Не вдалося прочитати список сцен. ',
      el('button', { class: 'small', onclick: () => { App.pkgInfo = null; render(); } }, 'Повторити')) : null,
    !finished && finalRow ? [el('h3', {}, 'Фінал'), finalRow] : null,
    finished ? null :
      el('button', { class: 'warn', onclick: () => finishGame(s) }, 'Завершити гру'));
}
// ------------------------------------------------------------------ team video
// Team videos play on this computer's hall window only (never through the lamp,
// never with sound on the pult). An explicit replay goes through the lamp on
// newer firmware. The same browser can also play, pause or skip that specific
// cue over BroadcastChannel and report a missing/broken file to the host.
function tvMine(s) {
  const t = s && s.arena && s.arena.stage && s.arena.stage.team, v = App.tv;
  return t && v && v.boot === s.boot && v.session === s.arena.session && v.team === t.index &&
    (v.cueId ?? null) === showCueId(s.arena.stage) && Date.now() - v.at < 4000 ? v : null;
}
function tvSend(cmd, s) {
  const a = s.arena, t = a.stage?.team;
  if (!t || a.paused) return;
  const cueId = showCueId(a.stage);
  if (cmd === 'restart' && supportsShowCues(a.stage)) return actionFor(s)('view', {view:'team', team:t.index});
  if (BR.channel && tvMine(s) && Date.now() - App.lastOk < 3500)
    BR.channel.postMessage({tv:{cmd, boot:s.boot, session:a.session, team:t.index, cueId}});
}
function tvClock(sec) { sec = Math.max(0, Math.floor(sec || 0)); return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`; }
function tvText(s) {
  const t = s.arena.stage && s.arena.stage.team;
  if (!t) return ['', false];
  if (!t.video) return ['У команди немає відео — на екрані фото або назва команди.', false];
  if (s.arena.paused) return ['Гра на паузі. Відео в залі зупинено.', false];
  const v = tvMine(s);
  if (!v) return [supportsShowCues(s.arena.stage) ?
    'На іншому пристрої перевірте відео в залі. «Спочатку» повторить його на всіх екранах.' :
    'На іншому пристрої перевірте відео в залі. Керувати ним можна лише у вікні цього браузера.', false];
  const time = v.duration ? ` · ${tvClock(v.time)} / ${tvClock(v.duration)}` : '';
  switch (v.state) {
    case 'offline': return ['Екран залу відновлює зв’язок. Відео зупинено.', true];
    case 'loading': return ['Відео завантажується…', false];
    case 'playing': return v.muted ? [`▶ ${v.name}${time} · без звуку: клацніть один раз по екрану залу на проекторі`, true] : [`▶ ${v.name}${time}`, false];
    case 'paused': return [`❚❚ Пауза · ${v.name}${time}`, false];
    case 'ended': return ['Відео завершилося. На екрані фото команди.', false];
    case 'skipped': return ['Відео пропущено. На екрані фото команди.', false];
    case 'missing': return ['Файлу відео немає на цьому комп’ютері. На екрані фото. Відкрийте гру з файлу .brainring або додайте відео в редакторі.', true];
    case 'error': return [v.reason === 'format' ? 'Браузер не відтворює зображення відео. Зал бачить картку команди. Оберіть «Лише картка» або замініть файл на MP4 (H.264) чи WebM.' : 'Відеофайл пошкоджено або не відкривається. На екрані фото. Замініть відео в редакторі.', true];
    default: return ['', false];
  }
}
function tvPaint() {
  const s = App.state, line = document.getElementById('tvLine'), toggle = document.getElementById('tvToggle');
  if (!s || !s.arena || !line) return;
  const [text, bad] = tvText(s), v = tvMine(s);
  line.textContent = text; line.classList.toggle('bad', bad);
  if (toggle) toggle.textContent = v && v.state === 'playing' ? 'Пауза відео' : 'Відтворити відео';
  // No file or a broken one: only «next team» makes sense.
  const usable = !!v && !['missing', 'error', 'offline'].includes(v.state);
  const remoteReplay = s.arena.view === 'team' && supportsShowCues(s.arena.stage);
  document.getElementById('tvCard')?.classList.toggle('hidden',
    !['missing', 'error'].includes(v?.state) || !!s.arena.paused);
  for (const b of document.querySelectorAll('.tv-media')) {
    if (b.id === 'tvRestart' && remoteReplay) { b.classList.remove('hidden'); continue; }
    b.classList.toggle('hidden', !usable || s.arena.paused || (['skipped', 'ended'].includes(v.state) && b.id !== 'tvRestart'));
  }
}
function teamVideoControls(s, navigation = true) {
  const a = s.arena, t = a.stage && a.stage.team, act = actionFor(s);
  if (a.view !== 'team' || !t) return null;
  const active = s.teams.map((x, i) => x.active === false ? -1 : i).filter(i => i >= 0);
  const next = navigation && active.indexOf(t.index) >= 0 ? active[active.indexOf(t.index) + 1] : -1;
  const row = el('div', { class: 'row tv-tools' },
    t.video && a.stage.lineupSupported === true ? el('button', {id:'tvCard', class:'primary hidden',
      onclick:() => act('view', {view:'card', team:t.index})}, 'Показати картку') : null,
    t.video ? el('button', { id: 'tvToggle', class: 'tv-media', onclick: () => { const v = tvMine(s); tvSend(v && v.state === 'playing' ? 'pause' : 'play', s); } }, 'Відтворити відео') : null,
    t.video ? el('button', { id: 'tvRestart', class: 'tv-media', disabled: !!a.paused,
      'data-focus': 'scene:team-replay', onclick: () => tvSend('restart', s), title: 'Почати відео спочатку' }, '↺ Спочатку') : null,
    t.video ? el('button', { class: 'ghost tv-media', onclick: () => tvSend('skip', s), title: 'Зупинити відео й показати фото команди' }, '⏭ Пропустити') : null,
    next >= 0 && next !== t.index ? el('button', { class: 'ghost', onclick: () => act('view', { view: 'team', team: next }) }, `Далі: ${s.teams[next].name} →`) : null);
  const box = el('div', { class: 'tv-box' }, el('div', { id: 'tvLine', class: 'tv-line', role: 'status', 'aria-live': 'polite' }), row);
  if (BR.channel) BR.channel.postMessage({ tvAsk: 1 });
  clearInterval(App.tvTimer); App.tvTimer = setInterval(() => { if (!document.getElementById('tvLine')) clearInterval(App.tvTimer); else tvPaint(); }, 1000);
  setTimeout(tvPaint, 0);
  return box;
}
// One short tone on the hall window: tells the host before the game whether the
// browser lets that window play sound (it needs one click on it first).
function soundCheck() {
  if (!BR.channel) { toast('Цей браузер не підтримує зв’язок між вікнами. Відкрийте пульт і екран залу в Chrome або Edge.', 5000, 'bad'); return; }
  clearTimeout(App.soundTimer);
  App.soundTimer = setTimeout(() => soundResult('none'), 1500);
  BR.channel.postMessage({ soundCheck: 1 });
}
function soundResult(result) {
  clearTimeout(App.soundTimer);
  App.hallSound = result;
  toast(result === 'ok' ? 'Браузер відтворив сигнал. Перевірте, чи чути його в залі.' :
    result === 'blocked' ? 'Екран залу ще без дозволу на звук. Клацніть один раз по вікну залу на проекторі й перевірте ще раз.' :
      'Відкрийте «Екран залу ↗» у цьому браузері. На іншому пристрої перевірте звук окремо.', 5500, result === 'blocked' ? 'bad' : undefined);
  const pill = document.getElementById('hallSound');
  if (pill) pill.replaceWith(hallSoundRow());
}
function hallSoundRow() {
  const r = App.hallSound;
  return el('div', { id: 'hallSound', class: 'row', style: { marginTop: '10px' } },
    el('div', { class: 'grow' }, el('div', {}, 'Звук у цьому браузері'), el('div', { class: 'btn-state ' + (r === 'ok' ? 'ok' : r === 'blocked' ? 'bad' : '') },
      r === 'ok' ? 'працює' : r === 'blocked' ? 'клацніть один раз по вікну залу' : r === 'none' ? 'немає відповіді в цьому браузері' : 'ще не перевірено')),
    el('button', { class: 'small', onclick: soundCheck }, 'Перевірити'));
}
// Use the immutable match source. A same-id edit in the library must not
// enable scenes which do not exist in the game currently on stage.
function packageInfo(s) {
  const key = `${scopeKey(s)}:${s.arena.scenario}`;
  if (App.pkgInfo && App.pkgInfo.key === key) return App.pkgInfo.info;
  const request = App.pkgInfo = { key, info: null };
  BR.scenario(s.arena.scenario, { session: s.arena.session, boot: s.boot }).then(text => {
    const pkg = BRPack.parse(text);
    const questions = pkg.blocks.flatMap(b => b.questions || []);
    fetchMissing(gameMediaRefs(pkg));
    const auctions = questions.filter(q => q.type === 'auction');
    const modes = new Set(auctions.map(q => q.auction?.judge === 'each' ? 'each' : 'highest'));
    request.info = { intro: !!pkg.intro, prizes: Array.isArray(pkg.final?.prizes) && pkg.final.prizes.some(p => p.image || p.title),
      introVideo:pkg.intro?.type === 'video', hasBuzz:questions.some(q => !q.type || ['buzzer','cascade'].includes(q.type)),
      rules: pkg.rules, auction: modes.size === 1 ? [...modes][0] : modes.size > 1 ? 'mixed' : null };
  }).catch(() => { request.info = { failed: true }; }).finally(() => {
    if (App.pkgInfo === request && App.tab === 'game' && scopeKey(App.state) === scopeKey(s)) render();
  });
  return null;
}
function resultsTable(s) {
  const ranking = s.arena?.stage?.final?.ranking;
  const rank = Array.isArray(ranking)
    ? ranking.map(row => ({ ...s.teams[row.team], place: row.place, score: row.score }))
    : rankedTeams(s.teams);
  return el('table', { class: 'standings', 'aria-label': 'Підсумки гри' },
    el('thead', {}, el('tr', {}, ['Місце', 'Команда', 'Бали'].map(text => el('th', { scope: 'col' }, text)))),
    el('tbody', {}, rank.map(t => el('tr', { class: t.place === 1 ? 'winner' : '' },
      el('td', {}, String(t.place)), el('td', {}, el('i', { class: 'dot', style: { background: t.color } }), t.name), el('td', {}, String(t.score))))));
}
// Board cell caption: the lamp projects an optional label ("?") and hidePrice after the price.
function questionPresentation(s, index) {
  const row = s.arena.questions[index] || [];
  return { label: typeof row[5] === 'string' ? row[5] : '', hidePoints: row[6] === true };
}
function boardPanel(s, block) {
  const act = actionFor(s);
  const a = s.arena;
  const cols = block.columns || [], rows = block.rows || [];
  const grid = el('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, minmax(54px, 1fr))` } });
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
    grid.append(el('button', { class: `cell s${st}` + (label.length > 3 ? ' word' : ''), title: description, 'aria-label': description, 'data-focus': `${scopeKey(s)}:board-cell:${i}`, disabled: a.paused, onclick: async e => {
      const cell = e.currentTarget;
      if (st && !await ask('Зіграти питання повторно?', 'Бали попередньої гри цього питання залишаються в журналі.', 'Зіграти повторно')) return;
      cell.classList.add('picked');
      try { await act('select', { q: i, replay: st > 0 }); }
      finally { cell.classList.remove('picked'); }
    } }, label));
  }
  const chooser = el('label', { class: 'inline' }, 'Обирає', el('select', {
    'data-focus': `${scopeKey(s)}:chooser`, disabled: a.paused, onchange: e => act('chooser', { team: Number(e.target.value) })
  }, el('option', { value: -1 }, 'ведучий'), s.teams.map((t, i) => t.active === false ? null : el('option', { value: i, selected: a.chooser === i }, t.name))));
  return el('div', { class: 'panel arena-board' }, el('div', { class: 'row board-instruction' },
    el('h2', { class: 'grow' }, left ? 'Оберіть питання' : 'Поле зіграно', el('small', { class: 'muted' }, 'Залишилося: ' + left)), chooser), grid);
}
function correctionTools(s) {
  const a = s.arena, q = a.q, act = actionFor(s);
  const confirm = async reset => {
    const title = reset ? 'Скинути питання?' : 'Анулювати питання?';
    const action = reset ? 'Скинути' : 'Анулювати';
    const consequence = reset ? 'Питання знову буде доступне.' : 'Питання позначиться як анульоване.';
    if (await ask(title, `Скасуються всі бали й штрафи за це питання, включно з повторними розіграшами. ${consequence}`,
      action, { danger:true })) return act(reset ? 'question.reset' : 'question.void', { q });
  };
  return rememberedDetails(`${scopeKey(s)}:${q}:fix`, 'panel question-fix', 'Виправити результат питання',
    el('div', {class:'row'}, el('button', {onclick:() => confirm(false)}, 'Анулювати питання'),
      el('button', {onclick:() => confirm(true)}, 'Скинути')));
}
// Reading is safe to repeat, and the host is about to read the question aloud.
// Keep asking while it is on the pult: a busy lamp or a lost packet right after
// the choice must not become the host's job. The button only skips the wait.
async function loadQuestion(s, q, cacheKey) {
  if (App.questionPending.has(cacheKey)) return;
  let wake = null;
  const pending = App.questionPending; // replaced when another game or login takes over
  pending.set(cacheKey, () => wake?.());
  const wanted = () => !App.pairing && scopeKey(s) === scopeKey(App.state) && App.state.arena?.q === q;
  try {
    for (let attempt = 0; wanted(); attempt++) {
      let r = null;
      try { r = await BR.json('GET', `question?q=${q}&session=${encodeURIComponent(s.arena.session)}&boot=${encodeURIComponent(s.boot)}`); }
      catch (e) { /* no answer: ask again */ }
      if (r?.status === 200 && r.data && scopeKey(s) === scopeKey(App.state)) {
        App.questionCache[cacheKey] = r.data; delete App.questionErrors[cacheKey];
        if (wanted() && App.tab === 'game') render();
        return;
      }
      if (!wanted()) return;
      if (r?.status === 401) return pairing();
      if (attempt === 5) { App.questionErrors[cacheKey] = true; if (App.tab === 'game') render(); }
      await new Promise(resolve => { wake = resolve; setTimeout(resolve, Math.min(2000, 120 * 2 ** attempt)); });
    }
  } finally { pending.delete(cacheKey); if (!App.questionCache[cacheKey]) delete App.questionErrors[cacheKey]; }
}
function questionPanel(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q, sealed = a.questionSealed === true;
  const block = a.header.blocks[a.block] || {}, boardMode = block.kind === 'board';
  const panel = el('div', { class: 'panel qcard' + (boardMode ? ' question-stage' : '') });
  const cacheKey = `${scopeKey(s)}:${q}`;
  const data = App.questionCache[cacheKey];
  const ref = a.questions[q] || [];
  const number = Number.isInteger(ref[3]) && ref[3] >= 0 ? ref[3] + 1 : q + 1;
  const category = boardMode ? (!sealed && data?.category) || (block.columns || [])[ref[2]] || '' : !sealed && data?.category;
  if (sealed) clearHostMedia();
  if (sealed) panel.append(el('div',{class:'sealed-auction-note',role:'status'},
    el('strong',{},a.phase === 'resolved' ? 'Ставки не закрито' : 'Спочатку закрийте ставки'),
    el('span',{class:'muted'},a.phase === 'resolved' ? 'Питання пропущено, тому текст і медіа не відкрито.' :
      a.phase === 'bidding' ? 'Питання й медіа приховано до закриття ставок.' :
        'Почніть прийом ставок. Текст питання поки приховано.')));
  else panel.append(el('div', { class: 'qmeta' }, boardMode ? [
    category ? el('span', { class: 'pill' }, category) : null,
    el('span', { class: 'eyebrow' }, `Питання ${number}`)
  ] : el('span', { class: 'eyebrow' }, `Питання ${a.qid || ref[0] || ''} (№${q + 1})`)));
  if (!data) {
    loadQuestion(s, q, cacheKey);
    panel.append(App.questionErrors[cacheKey] ? el('p', { class: 'row muted' }, 'Лампа поки не віддала питання. Повторюємо самі. ', el('button', { onclick: () => { App.questionPending.get(cacheKey)?.(); } }, 'Повторити')) :
      el('p', { class: 'row muted' }, el('span', { class: 'spinner' }), 'Завантаження питання…'));
  } else if (!sealed) {
    if (boardMode) { if (data.title && ![category, `${category} · ${number}`, `Питання ${number}`].includes(data.title)) panel.append(el('h3', {}, data.title)); }
    else if (data.title || data.category) panel.append(el('h3', {}, [data.category, data.title].filter(Boolean).join(' · ')));
    if (data.text) panel.append(el('div', { class: 'qtext' }, data.text));
    if (data.clues && a.type === 'cascade') panel.append(el('ol', { class: 'clues' }, data.clues.map((c, i) => el('li', { class: i === a.clue ? 'cur' : '', style: { opacity: i <= a.clue ? 1 : .45 } }, `${c.text || ''}${c.price !== undefined ? ` · ${c.price}` : ''}`))));
    if (data.props) panel.append(el('div', { class: 'notes' }, 'Реквізит: ' + data.props));
    const media = data.media || [], questionMedia = media.filter(m => m.show !== 'answer' && m.show !== 'host');
    if (questionMedia.length) panel.append(hostMedia(cacheKey + ':question', questionMedia));
    const answer = [];
    if (data.answer) answer.push(el('div', { class: 'answer' }, 'Відповідь: ', el('b', {}, data.answer)));
    if (data.target !== undefined) answer.push(el('div', { class: 'answer' }, 'Правильне число: ', el('b', {}, String(data.target))));
    if (data.notes) answer.push(el('div', { class: 'notes' }, 'Для ведучого: ' + data.notes));
    const answerMedia = media.filter(m => m.show === 'answer' || m.show === 'host');
    if (answerMedia.length) answer.push(hostMedia(cacheKey + ':answer', answerMedia));
    if (answer.length) panel.append(rememberedDetails(cacheKey + ':answer', 'host-answer', 'Відповідь для ведучого', [
      el('span',{class:'private-note'}, !a.paused && projectsAnswer(a) ? 'Відповідь також відкрита для залу.' :
        a.paused && projectsAnswer(a) ? 'На паузі відповідь приховано. Після продовження зал знову її побачить.' :
        'Лише для ведучого. У залі її не видно.'), ...answer
    ], a.answerShown, true)); // the host needs it at once and may fold it for this question
  }
  if (a.paused) return panel;
  if (['written', 'numeric', 'manual'].includes(a.type) && ['writing', 'entry'].includes(a.phase)) panel.append(entriesPanel(s));
  // The private data fetch is still used for the auction rules/form.
  // The lamp's questionSealed flag, not judge/header heuristics or cache
  // contents, decides whether we render text, answers and media.
  if (a.type === 'auction' && a.phase === 'bidding' && (!sealed || data))
    panel.append(bidsPanel(s, data?.auction?.judge === 'each'));
  if (a.type === 'auction' && a.phase === 'entry') panel.append(entriesPanel(s));
  if (a.type === 'auction' && a.phase === 'answer') {
    const bid = (a.entries.find(e => e.team === a.player) || {}).bid;
    panel.append(el('p', { class: 'qtext' }, `Грає ${s.teams[a.player].name}, ставка ${bid}`));
  }
  if (a.phase === 'resolved' && a.type !== 'info') panel.append(correctionTools(s));
  return panel;
}
function entriesPanel(s) {
  const act = actionFor(s);
  const a = s.arena, q = a.q, numeric = a.type === 'numeric', each = a.type === 'auction';
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, numeric ? 'Число' : 'Оцінка')));
  s.teams.forEach((t, i) => {
    if (!t.active || t.blocked) return;
    const e = a.entries.find(x => x.team === i) || {};
    if (each && e.bid === undefined) return;
    let cell;
    if (each) {
      cell = el('div', { class: 'row' }, el('span', { class: 'pill' }, String(e.bid)),
        el('button', { class: 'small ' + (e.mark === 'correct' ? 'ok' : ''), onclick: () => act('mark', { q, team: i, mark: 'correct' }) }, 'Вірно'),
        el('button', { class: 'small ' + (e.mark === 'wrong' ? 'bad' : ''), onclick: () => act('mark', { q, team: i, mark: 'wrong' }) }, 'Невірно'),
        el('button', { class: 'small ghost', onclick: () => act('mark', { q, team: i, mark: 'none' }) }, 'Без оцінки'));
    } else if (numeric) {
      const key = `${q}.value.${i}`, inp = draftInput(key, { type: 'text', inputmode: 'decimal', spellcheck: 'false', value: e.value !== undefined ? e.value : '', style: { width: '140px' }, 'aria-label': `Число команди ${t.name}` });
      cell = el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => saveEntry(act, 'value', { q, team: i }, key, inp) }, 'Зберегти'));
    } else {
      const key = `${q}.points.${i}`, pts = draftInput(key, { type: 'text', inputmode: 'decimal', spellcheck: 'false', value: e.mark === 'points' ? e.points : '', placeholder: 'або бали', style: { width: '100px' }, 'aria-label': `Бали команди ${t.name}` });
      const verdict = mark => saveEntry(act, 'mark', { q, team: i, mark }, key);
      cell = el('div', { class: 'row' },
        el('button', { class: 'small ' + (e.mark === 'correct' ? 'ok' : ''), onclick: () => verdict('correct') }, 'Вірно'),
        el('button', { class: 'small ' + (e.mark === 'wrong' ? 'bad' : ''), onclick: () => verdict('wrong') }, 'Невірно'),
        pts, el('button', { class: 'small', onclick: () => saveEntry(act, 'mark', { q, team: i, mark: 'points' }, key, pts) }, 'Внести'),
        el('button', { class: 'small ghost', title: 'Прибрати оцінку', onclick: () => verdict('none') }, '×'));
    }
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, cell)));
  });
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, numeric ? 'Числа команд — бали за місцями нарахує лампа' : each ? 'Оцінки ставок' : 'Оцінки команд'), table,
    el('p'), el('button', { class: 'primary', onclick: async () => {
      let commit = each ? act : await flushDrafts(act, s, q, numeric ? 'value' : 'points');
      if (!commit) return;
      // Say what is missing instead of the lamp's generic «waiting».
      const now = (App.state || s).arena, rows = now.entries || [], teams = (App.state || s).teams;
      const playing = i => teams[i] && teams[i].active && !teams[i].blocked;
      const missing = each ? rows.filter(e => playing(e.team) && e.bid !== undefined && e.mark !== 'correct' && e.mark !== 'wrong').length > 0 :
        numeric ? !rows.some(e => playing(e.team) && e.value !== undefined && e.value !== null) :
        !rows.some(e => playing(e.team) && e.mark && e.mark !== 'none');
      if (missing) {
        toast(each ? 'Оцініть кожну ставку: «Вірно» або «Невірно».' : numeric ? 'Внесіть число хоча б однієї команди.' : 'Оцініть хоча б одну команду.', 4500, 'bad');
        return;
      }
      // Results can be entered while teams still write. Committing then
      // means «time is over»: stop the clock first, as the dock button would.
      if (now.phase === 'writing') {
        const stop = await commit('next');
        if (!stop?.ok) return;
        const after = App.state;
        if (!after || after.arena?.q !== q || after.arena?.phase !== 'entry') { toast(ERR.stale, 3500, 'bad'); return; }
        commit = actionFor(after);
      }
      commit('entries.commit', { q }, 'Результати зафіксовано');
    } }, 'Зафіксувати результати'));
}
function bidsPanel(s, each = false) {
  const act = actionFor(s);
  const a = s.arena, q = a.q;
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, 'Ставка')));
  s.teams.forEach((t, i) => {
    if (!t.active || t.blocked) return;
    const e = a.entries.find(x => x.team === i) || {};
    const key = `${q}.bid.${i}`, inp = draftInput(key, { type: 'text', inputmode: 'numeric', spellcheck: 'false', value: e.bid !== undefined ? e.bid : '', style: { width: '110px' }, 'aria-label': `Ставка команди ${t.name}` });
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => saveEntry(act, 'bid', { q, team: i }, key, inp) }, 'Зберегти')))));
  });
  const choose = each ? null : rememberSelect(el('select', { 'aria-label': 'При нічиї грає' }, el('option', { value: -1 }, 'найвища ставка'), s.teams.map((t, i) => t.active && !t.blocked ? el('option', { value: i }, t.name) : null)), `${q}.bidTie`);
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, 'Ставки — глядачі не бачать їх до закриття'), table, el('p'),
    el('div', { class: 'row' }, el('button', { class: 'primary', onclick: async () => {
      const close = await flushDrafts(act, s, q, 'bid');
      if (!close) return;
      if (!((App.state || s).arena.entries || []).some(e => e.bid !== undefined && e.bid !== null)) {
        toast('Внесіть ставку хоча б однієї команди.', 4500, 'bad'); return;
      }
      const r = await close('bids.close', { q, team: choose ? Number(choose.value) : -1 });
      if (r.err === 'tie') toast('Однакові ставки: оберіть команду в списку «При нічиї грає» й закрийте ще раз', 5000);
    } }, 'Закрити ставки'), choose ? el('label', { class: 'inline' }, 'При нічиї грає', choose) : null));
}
function abilityLine(ab) {
  if (ab.effect === 'block') return ab.target === 'chosen' ? `Обрана команда пропускає ${plural(ab.questions || 1, 'питання', 'питання', 'питань')}` : `Суперники пропускають ${ab.questions > 1 ? plural(ab.questions, 'питання', 'питання', 'питань') : 'це питання'}`;
  if (ab.effect === 'multiplier') return `Бали за питання ×${ab.value}`;
  if (ab.effect === 'consult') return `${ab.value || 30} с порадитися з наставником`;
  if (ab.effect === 'extraTime') return `+${ab.value} с на відповідь`;
  if (ab.effect === 'bonus') return `${ab.value > 0 ? '+' : ''}${ab.value} балів`;
  return EFFECT_UA[ab.effect] || ab.effect;
}
function abilitiesPanel(s) {
  const act = actionFor(s);
  const a = s.arena;
  const team = rememberSelect(el('select', { 'aria-label': 'Команда, що грає карту' }, el('option', { value: -1 }, 'Оберіть команду'), s.teams.map((t, i) => el('option', { value: i }, t.name))), 'abilityTeam');
  const cardAction = (op, ab, extra) => { const selected = Number(team.value); if (selected < 0) { toast('Спершу оберіть команду, що грає карту.'); return; } return act(op, Object.assign({ team: selected, ability: ab.id }, extra || {})); };
  // Show how many cards the chosen team holds and when a card can be played,
  // so «Зіграти» is not a guess that ends in «Зараз ця дія недоступна».
  team.addEventListener('change', () => render());
  const chosen = Number(team.value), holder = chosen >= 0 ? s.teams[chosen] : null;
  const list = el('div', { class: 'cards-list' });
  for (const [index, ab] of a.abilities.entries()) {
    const blockCard = ab.effect === 'block';
    const target = blockCard && ab.target === 'chosen' ? rememberSelect(el('select', { 'aria-label': 'Кого блокує карта' }, el('option', { value: -1 }, 'Кого блокуємо?'), s.teams.map((t, i) => el('option', { value: i }, t.name))), `abilityTarget.${ab.id}`) : null;
    const held = holder ? ((holder.cards || []).find(c => c[0] === index) || [index, 0, 0])[1] : null;
    const when = abilityWhen(a, ab, chosen);
    const notNow = !!when || held === 0;
    const use = () => {
      if (target && Number(target.value) < 0) { toast('Оберіть команду, яку блокує карта.'); return; }
      if (target && Number(target.value) === Number(team.value)) { toast('Команда не може заблокувати сама себе.'); return; }
      cardAction('ability.use', ab, target ? { target: Number(target.value) } : null);
    };
    list.append(el('div', { class: 'card-item' },
      el('div', { class: 'grow' }, el('b', {}, abilityTitle(s, ab.id)),
        el('div', { class: 'muted small-text' }, abilityLine(ab) + (ab.cost ? ` · ціна ${ab.cost}` : '') + (when ? ' · ' + when : '')),
        held !== null ? el('div', { class: 'small-text ' + (held ? '' : 'muted') }, held ? `У команди: ${held}` : 'У команди немає цієї карти') : null),
      el('div', { class: 'row' }, target,
        el('button', { class: 'small primary', disabled: notNow, onclick: use }, 'Зіграти'),
        ab.cost ? el('button', { class: 'small', onclick: () => cardAction('ability.buy', ab) }, `Купити`) : null,
        el('button', { class: 'small ghost', onclick: () => cardAction('ability.grant', ab, { count: 1 }), title: 'Дати карту безкоштовно' }, 'Видати'))));
  }
  return el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Карти'), el('label', { class: 'inline' }, 'Грає', team)), list);
}
// When the lamp accepts «Зіграти» (ScenarioEngine abilityCommand), as a hint.
function abilityWhen(a, ab, team) {
  if (a.q < 0 || ['idle', 'resolved'].includes(a.phase)) return 'під час питання';
  if (ab.effect === 'block') return a.phase === 'ready' ? '' : 'лише до відкриття питання';
  if (ab.effect === 'consult') {
    if (!['answer', 'writing', 'bidding'].includes(a.phase)) return 'коли команда відповідає';
    return a.phase === 'answer' && team >= 0 && a.player !== team ? 'лише для команди, що відповідає' : '';
  }
  if (ab.effect === 'extraTime') return a.timer?.running ? '' : 'коли йде час';
  if (ab.effect === 'extraAttempt') return ['buzzer', 'cascade'].includes(a.type) ? '' : 'лише в питаннях на кнопках';
  return '';
}
function journalPanel(s) {
  const act = actionFor(s);
  const a = s.arena;
  const rows = a.journal.slice().reverse().map(e => el('tr', { class: e.undone ? 'undone' : '' },
    el('td', {}, KIND_UA[e.kind] || e.kind), el('td', {}, e.team >= 0 && s.teams[e.team] ? s.teams[e.team].name : ''),
    el('td', {}, e.delta ? (e.delta > 0 ? '+' : '') + e.delta : ''), el('td', { class: 'muted' }, e.q >= 0 ? `пит. ${e.q + 1}` : ''),
    el('td', { style: { textAlign: 'right' } }, a.state !== 'finished' && !a.paused && !e.undone && e.undoable !== false && ['award', 'penalty', 'falseStart', 'adjust', 'purchase', 'ability', 'grant'].includes(e.kind) ? el('button', { class: 'small ghost', onclick: () => act('undo', { seq: e.seq }, 'Скасовано') }, 'Скасувати') : '')));
  const d = el('details', { class: 'panel', open: !!App.journalOpen }, el('summary', {}, 'Журнал балів', el('span', { class: 'pill' }, String(a.journal.length))),
    a.journal.length ? el('div', { class: 'journal' }, el('table', {}, rows)) : el('p', { class: 'muted small-text' }, 'Тут з’являтимуться нараховані бали. Помилку можна скасувати одним натиском.'));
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
  let problems = 0, manual = 0;
  list.forEach((t, i) => {
    const st = wireless ? buttonState(btn[i], i, hw.input) : { cls: '', text: 'дротові входи', level: 0 };
    if (wireless && !(hw.input === 3 && i < 4) && !btn[i]) manual++;
    if (st.level) problems++;
    rows.push(el('div', {}, el('i', { class: 'dot', style: { background: t.color } }), el('div', { class: 'grow' }, el('div', {}, t.name), el('div', { class: 'btn-state ' + st.cls }, st.text))));
  });
  const host = btn[32];
  const extra = Object.keys(btn).filter(role => role < 32 && role >= list.length).length;
  const panel = el('div', { class: 'panel readiness' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Готовність обладнання'),
    el('span', { class: 'pill ' + (problems ? 'warn' : manual || !wireless ? '' : 'ok') }, problems ? `потрібна увага: ${problems}` : manual ? `без кнопки: ${manual}` : wireless ? 'на зв’язку' : 'дротові входи')),
    el('div', { class: 'ready' }, rows),
    el('p', { class: 'muted', style: { fontSize: '.86em', margin: '10px 0 0' } },
      [host ? `Кнопка ведучого ${host.state === 3 ? 'на зв’язку' : host.state === 2 ? 'спить' : 'не на зв’язку'}.` : 'Кнопку ведучого не прив\'язано (необов\'язково).',
        extra ? `Є кнопки для команд, яких немає в цій грі (${extra}). Вони не заважають.` : '',
        'Кнопки, що сплять, прокидаються від натискання. Команда без кнопки може грати з ручним зарахуванням.'].filter(Boolean).join(' ')));
  panel._teams = list;
  return panel;
}

// ------------------------------------------------------------------ library & start
async function fileAction(action) {
  try { return await action(); } catch (e) { if (e.name !== 'AbortError') await notify('Не вдалося виконати дію з файлом', e.message || String(e)); return false; }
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
  const status = el('p', { class: 'muted small-text', role: 'status' }, 'Виберіть окремі файли або архів гри. Медіа залишаться в цьому браузері. Для іншого пристрою збережіть «Медіа для залу» біля потрібної гри.');
  const input = el('input', { type: 'file', multiple: true, class: 'visually-hidden', accept: '.brainring,.zip,application/zip,image/*,audio/*,video/*,text/plain,.txt' });
  input.addEventListener('change', async () => {
    input.disabled = true;
    try {
      const result = await prepareMediaFiles(input.files, text => { status.textContent = text; });
      status.textContent = `Додано файлів: ${result.added}.` + (result.failed.length ? ' Не додано: ' + result.failed.join('; ') : '');
      App.program = null; clearHostMedia();
    } finally { input.disabled = false; input.value = ''; }
  });
  return App.mediaPreparation = el('div', { class: 'panel' }, el('h2', {}, 'Картинки й звуки окремо'), status, el('label', { class: 'button small' }, 'Вибрати файли', input));
}
async function renderLibrary() {
  const root = document.getElementById('tab-library'), generation = App.libraryRequest = (App.libraryRequest || 0) + 1;
  if (!root.children.length) root.replaceChildren(el('p', { class: 'muted', role: 'status' }, el('span', { class: 'spinner' }), 'Читаємо ігри з лампи…'));
  const lib = await loadLibrary(true);
  if (generation !== App.libraryRequest) return;
  if (!lib || App.libraryError) { root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати список ігор. ', el('button', { onclick: renderLibrary }, 'Повторити'))); return; }
  const list = el('div', { class: 'list' });
  for (const g of userGames()) {
    const m = g.meta || {};
    list.append(el('div', { class: 'item game-row' },
      el('div', { class: 'grow' }, el('b', {}, m.title || g.id), el('div', { class: 'muted small-text' }, `${plural(m.questions || 0, 'питання', 'питання', 'питань')} · ${Math.max(1, Math.round((m.size || 0) / 1024))} КБ`)),
      el('div', { class: 'row' },
        el('button', { class: 'primary small', onclick: () => startScenario(g.id, false, m.rev) }, 'Грати'),
        el('button', { class: 'small', onclick: () => Editor.openRemote(g.id, m.rev) }, 'Змінити'),
        el('button', { class: 'ghost small', title: 'Зберегти файл гри разом з медіа з цього пристрою', onclick: () => fileAction(() => exportGame(g.id, m.rev)) }, 'Файл гри'),
        el('button', { class: 'ghost small', title: 'ZIP для окремого проєктора без сценарію та нотаток',
          onclick: () => fileAction(() => exportHallMedia(g.id, m.rev)) }, 'Медіа для залу'),
        el('button', { class: 'ghost small', onclick: async () => {
          if (await ask(`Видалити «${m.title || g.id}»?`, 'Гру буде видалено з лампи. Історія вже зіграних ігор залишиться.', 'Видалити', { danger: true })) removeFile('scenario', g.id, renderLibrary, m.rev);
        } }, 'Видалити'))));
  }
  if (!userGames().length) list.append(el('div', { class: 'empty' }, 'На лампі ще немає ігор. Відкрийте файл гри або створіть нову.'));
  const free = (lib.storage || {}).free || 0;
  root.replaceChildren(el('div', { class: 'layout' }, el('div', {},
    el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Ігри на лампі'),
      gameFileButton('Відкрити файл гри', 'primary small'), el('button', { class: 'small', onclick: createGame }, 'Створити нову')), list,
      el('p', { class: 'muted small-text' }, `Вільне місце на лампі: ${Math.round(free / 1024)} КБ (≈ ${Math.max(0, Math.floor(free / 20000))} ігор середнього розміру).`))),
    el('div', { class: 'side' },
      el('div', { class: 'panel' }, el('h2', {}, 'Гра від ШІ'),
        el('p', { class: 'muted small-text' }, 'Скопіюйте завдання для ChatGPT чи іншого помічника, допишіть тему — він підготує файл гри, який можна відкрити тут.'),
        el('button', { class: 'small', onclick: () => fileAction(() => saveText('BrainRing-zavdannia-dlia-SHI.txt', AI_PROMPT, 'text/plain')) }, 'Завантажити завдання')),
      mediaPreparation())));
}
// A short brief for an AI assistant; the full format is docs/arena/SCENARIO_FORMAT.md.
const AI_PROMPT = `Створи гру для BrainRing: один JSON-файл, лише JSON без пояснень.
Тема: <опишіть тему, вік гравців, кількість питань>.
Формат:
{"format":"brainring.arena","version":1,"id":"<латиниця до 15 символів>","title":"Назва","language":"uk",
 "rules":{"captureSeconds":20,"answerSeconds":30,"falseStart":"block","wrong":"none"},
 "blocks":[
  {"id":"r1","title":"Раунд 1","kind":"sequence","questions":[
    {"id":"q1","type":"buzzer","price":100,"text":"Питання","answer":"Відповідь"}]},
  {"id":"r2","title":"Поле","kind":"board","columns":["Тема 1","Тема 2"],"rows":[100,200,300],"questions":[
    {"id":"q2","col":0,"row":0,"type":"buzzer","text":"Питання","answer":"Відповідь"}]}]}
Види питань (type): buzzer — хто перший натисне; cascade — "clues":[{"text":"..."}] від 2 до 8 підказок; numeric — "target": число; written — письмова відповідь; manual — оцінює ведучий; auction — ставки; info — лише текст.
На полі (board) кожне питання має "col" і "row" (номери з 0), ціна береться з "rows". Унікальні id, до 300 питань, текст українською.`;
// Download the lamp's copy, add this device's media files, save one .brainring file.
async function exportGame(id, rev) {
  const pkg = BRPack.parse(await BR.scenario(id, { rev }));
  return saveGameFile(pkg);
}
// For an independent projector. The host package is private: never put
// game.json, notes, author filenames or answer-only files into this archive.
// A digest shared by a question and a host-only cue belongs here only because
// the author also selected that exact content for the audience.
async function exportHallMedia(id, rev) {
  if (!Number.isInteger(rev) || rev < 1) throw Error('Оновіть список ігор і повторіть.');
  const game = BRPack.parse(await BR.scenario(id, { rev }));
  const refs = gameMediaRefs(game).filter(m => m.show === undefined || m.show === 'question');
  if (!refs.length) return notify('Немає медіа для ZIP', 'У грі немає файлів шоу чи питань. Окремі файли відповідей і підказки ведучого до ZIP не додаються.');
  if (!await ask('Підготувати медіа для залу?', 'ZIP міститиме оригінальні файли шоу й питань. Вони можуть розкрити завдання. ' +
    'Передайте ZIP лише тому, хто виводить гру на екран. Сценарій, нотатки й окремі файли відповідей не потраплять до ZIP.',
    'Зберегти ZIP')) return;
  const files = [], seen = new Set(), progress = toastProgress('Готуємо ZIP для залу…');
  try {
    for (const m of refs) {
      if (!m.sha256) throw Error('Медіа вказано лише за назвою. Відкрийте повний файл гри на пульті й повторіть.');
      if (seen.has(m.sha256)) continue;
      const blob = await Media.get(m.sha256);
      if (!blob?.size || await hashBlob(blob) !== m.sha256)
        throw Error('Не всі медіа є на пульті. Додайте файли на цьому пристрої та повторіть.');
      const types = Object.keys(MEDIA_TYPES);
      const ext = types.find(k => MEDIA_TYPES[k] === blob.type) || types.find(k => MEDIA_TYPES[k] === mimeOf(m.src));
      if (!ext) throw Error('Невідомий формат медіафайлу. Перевірте його в редакторі гри.');
      seen.add(m.sha256);
      files.push({ name: 'media/' + m.sha256 + '.' + ext, data: blob });
    }
    const archive = await BRZip.write(files);
    if (archive.size > 512 * 1024 * 1024) throw Error('ZIP більший за 512 МБ. Зменште відео або інші медіа.');
    return saveText('BrainRing-hall.zip', archive, 'application/zip');
  } finally { progress(null); }
}
// Pin local files to their contents, not a device's mutable filename alias.
// A valid game near the header, question or package size limit still has to
// fit on the lamp. In that case keep its original name-based references.
function pinGameMedia(pkg, lookup) {
  const added = [];
  for (const m of gameMediaRefs(pkg)) if (!m.sha256) {
    const hash = lookup(m);
    if (hash) { m.sha256 = hash; added.push(m); }
  }
  if (added.length && BRPack.validate(pkg).errors.length) for (const m of added) delete m.sha256;
}
async function saveGameFile(source) {
  // Never modify a draft or let an edit during an asynchronous lookup change
  // the manifest after we have already selected the files to write.
  const pkg = JSON.parse(JSON.stringify(source));
  requireUniqueMedia(pkg);
  const files = [], missing = [], resolved = new Map(), seen = new Set();
  for (const m of gameMediaRefs(pkg)) {
    const blob = await Media.resolve(m).catch(() => null);
    if (!blob) { missing.push(m.src || (m.sha256 || '').slice(0, 10)); continue; }
    resolved.set(m, { hash: m.sha256 || await hashBlob(blob), blob });
  }
  pinGameMedia(pkg, m => resolved.get(m)?.hash);
  for (const [m, { hash, blob }] of resolved) {
    // A near-full package cannot afford a hash in its manifest. Write those
    // files at the same safe relative path the receiving projector will read.
    const relative = mediaPath(m);
    if (!m.sha256 && (!relative || relative.split('/').some(part => !part || part === '.' || part === '..' || /[:\x00-\x1f]/.test(part))))
      throw Error('Не вдалося зберегти відносний шлях медіа. Перевиберіть файл у редакторі.');
    const name = m.sha256 ? hash.slice(0, 12) + '-' + (Media.filename(m.src) || hash.slice(0, 16)) : relative;
    const key = m.sha256 || 'name:' + relative;
    if (seen.has(key)) continue;
    seen.add(key);
    files.push({ name: 'media/' + name, data: blob });
  }
  files.unshift({ name: 'game.json', data: new Blob([JSON.stringify(pkg, null, 2)], { type: 'application/json' }) });
  if (missing.length && !await ask('Не всі медіа є на цьому пристрої', `Без них файл буде неповним: ${missing.slice(0, 5).join(', ')}${missing.length > 5 ? '…' : ''}. Зберегти все одно?`, 'Зберегти')) return false;
  const zip = await BRZip.write(files);
  if (zip.size > 512 * 1024 * 1024) throw Error('Файл гри більший за 512 МБ. Зменште відео або інші медіа й повторіть.');
  const name = String(pkg.title || pkg.id).replace(/[\\/:*?"<>|\u0000-\u001f]+/g, ' ').trim().slice(0, 60) + '.brainring';
  return saveText(name, zip, 'application/zip');
}
// A finished rehearsal can go straight to the show. Keep the lineup actually
// tested on stage, not cached defaults. Session and library sources may differ
// even with the same name: compare both, then pin the revision in the command.
// A single session.start avoids a vulnerable close → start interval in Classic.
async function afterRehearsal(s) {
  if (App.starting || App.busy) return;
  const a = s.arena, id = a.scenario;
  const current = () => !App.pairing && App.tab === 'game' && scopeKey(App.state) === scopeKey(s) && App.state.rev === s.rev;
  const changed = 'Сценарій на лампі змінився. Закрийте репетицію й оберіть потрібну версію.';
  App.starting = true;
  try {
    if (!await ask('Почати гру з нуля?', 'Ті самі команди й сценарій. Рахунок репетиції обнулиться. Гру буде видно в залі.',
      'Почати з нуля', { danger: true })) return;
    if (!current()) return toast(ERR.stale, 3500, 'bad');
    const progress = toastProgress('Звіряємо сценарій репетиції…');
    let rev;
    try {
      const lib = await BR.scenarios();
      if (lib.status !== 200) throw Error(explain(lib));
      rev = lib.scenarios.find(g => g.id === id)?.meta?.rev;
      if (!Number.isInteger(rev) || rev <= 0) return toast(changed, 6500, 'bad');
      const rehearsal = await BR.scenario(id, { session: a.session, boot: s.boot });
      if (rehearsal !== await BR.scenario(id, { rev })) return toast(changed, 6500, 'bad');
    } catch (error) { return toast(error.message || 'Перевірте зв’язок із лампою.', 5500, 'bad'); }
    finally { progress(null); }
    if (!current()) return toast(ERR.stale, 3500, 'bad');
    const teams = s.teams.map(t => ({ name: t.name, color: t.color }));
    const r = await actionFor(s)('session.start', { scenario: id, scenarioRev: rev, rehearsal: false,
      teams, replace: true, epoch: Math.floor(Date.now() / 1000) });
    if (!r.ok) return;
    App.homeTeamsEdited = false;
    if (id === QUICK_ID && App.state?.arena?.scenario === id && App.state.rev === r.rev && App.state.arena.q < 0)
      await actionFor(App.state)('next');
  } finally { App.starting = false; }
}
function hasClassicProgress(s) {
  return s.mode !== 'arena' && (s.classicProgress === true || s.teams?.some(t => t.score !== 0));
}
async function replacingClassic(s) {
  if (s.mode === 'arena') return false;
  if (hasClassicProgress(s)) return true;
  if (s.classicProgress === false) return false;
  // A 602 scenario snapshot has scores but no question/phase. Only the
  // separate Classic operator API can positively identify a clean start.
  try {
    const c = await Classic.state();
    return !(c.status === 200 && !c.recoveryFailed && !c.scenariosActive && c.q === 1 &&
      c.ph === 0 && !c.undo && !c.falseStarts && c.teams?.length &&
      c.teams.every(t => t.score === 0 && !t.attempts));
  } catch (e) { return true; }
}
async function startScenario(id, rehearsal, scenarioRev) {
  if (App.starting) return;
  App.starting = true;
  try {
    const s = App.state, context = scopeOf(s);
    if (!s) return;
    const failed = s.persist?.recoveryFailed === true;
    if (!failed && s.mode === 'classic' && [2, 3, 6].includes(s.classicPhase))
      return toast('Спершу завершіть поточне питання на телефоні.', 4000, 'bad');
    const replacing = !failed && await replacingClassic(s);
    if (replacing && !await ask(rehearsal ? 'Почати репетицію з нуля?' : 'Почати гру з нуля?',
      'Рахунок на лампі обнулиться. Збережіть попередній результат, якщо він вам потрібен.',
      'Почати з нуля', { danger: true })) return;
    if (failed && !await ask('Почати нову гру?', 'Попередню гру не вдалося відновити. Нова гра почнеться з нульового рахунку.', 'Почати нову гру', { danger: true })) return;
    if (!failed && s.mode === 'arena' && s.arena.state === 'running' && !await ask('Замінити поточну гру?', 'Незавершену гру буде закрито. Історія завершених ігор залишиться.', 'Закрити й почати', { danger: true })) return;
    if (App.check) await stopButtonCheck();
    const teams = homeTeams(s).map(t => ({ name: String(t.name || '').trim(), color: t.color }));
    const args = { scenario: id, rehearsal, replace: failed || replacing || s.mode === 'arena', epoch: Math.floor(Date.now() / 1000) };
    if (Number.isInteger(scenarioRev) && scenarioRev > 0) args.scenarioRev = scenarioRev;
    if (App.usePackageTeams === false || id === QUICK_ID) {
      const bad = teams.findIndex(t => !t.name || new TextEncoder().encode(t.name).length > 96);
      if (bad >= 0) {
        showTab('game');
        document.querySelector(`[data-team="${bad}"][data-k=name]`)?.focus();
        return toast(teams[bad].name ? 'Скоротіть назву команди ' + (bad + 1) + '.' : 'Введіть назву команди ' + (bad + 1) + '.', 3500, 'bad');
      }
      args.teams = teams;
    }
    const r = await act('session.start', args, null, context);
    if (r.err === 'conflict') {
      if (App.tab === 'library') await renderLibrary(); else await loadLibrary(true);
      return;
    }
    if (r.ok) {
      if (id !== QUICK_ID) preferGame(id, scenarioRev);
      App.homeTeamsEdited = false; showTab('game');
      // Button-only play has no question list to look at: go straight to question 1.
      if (id === QUICK_ID && App.state?.arena?.scenario === id && App.state.rev === r.rev && App.state.arena.q < 0)
        await actionFor(App.state)('next');
    }
  } finally { App.starting = false; }
}
// Opens any game file and puts the game on the lamp. Media from a .brainring
// file go to this device's media store (and from there to the hall screen).
async function importGameFile(file) {
  if (file.size > 512 * 1024 * 1024) throw Error('Файл більший за 512 МБ.');
  let text = null, media = [], zip = null, main = null;
  const head = new Uint8Array(await file.slice(0, 4).arrayBuffer());
  if (head[0] === 0x50 && head[1] === 0x4b) {
    zip = await BRZip.read(file);
    main = BRZip.gameEntry(zip);
    if (!main) throw Error('У файлі гри немає game.json.');
    text = await (await main.blob()).text();
    const base = main.name.slice(0, main.name.lastIndexOf('/') + 1);
    media = zip.filter(e => !e.dir && e.name.startsWith(base) && /^media\//i.test(e.name.slice(base.length)));
  } else {
    if (file.size > 1024 * 1024) throw Error('Файл питань більший за 1 МБ — це не схоже на гру BrainRing.');
    text = await file.text();
  }
  let pkg;
  try { pkg = BRPack.parse(text); } catch (e) { throw Error('Файл не схожий на гру BrainRing: ' + e.message); }
  if (BROriginal.isOriginal(pkg)) {
    // Misha's original game folder (game.html + game.json + pictures), zipped or just game.json.
    const hashes = await importOriginalMedia(pkg, zip, main);
    if (!hashes) return false;
    pkg = BROriginal.convert(pkg, BRPack.slug(pkg.title || 'bible-arena'), src => hashes.get(src) || null);
    media = [];
  }
  const v = BRPack.validate(pkg);
  if (v.errors.length) {
    if (await ask('У грі є помилки', `Знайдено помилок: ${v.errors.length}. Перша: ${v.errors[0]}\nВідкрити гру в редакторі, щоб виправити?`, 'Відкрити в редакторі') && await Editor.load(pkg, null, file.name, null, true)) showTab('editor');
    return false;
  }
  if (media.length) {
    const progress = toastProgress('Медіа гри…');
    try {
      const paths = new Map(), legacy = new Map(), names = mediaNames(pkg);
      const byName = new Set(gameMediaRefs(pkg).filter(m => !m.sha256).map(mediaPath));
      const remember = (map, key, hash) => map.set(key, map.has(key) && map.get(key) !== hash ? null : hash);
      const base = main.name.lastIndexOf('/') + 1;
      let n = 0;
      for (const entry of media) {
        progress(`Медіа гри: ${++n} з ${media.length}`);
        const name = entry.name.split('/').pop(), blob = await entry.blob();
        const path = entry.name.slice(base).replace(/^media\//i, '');
        // A partial package must never substitute host/note.txt for a
        // missing team/note.txt, including via IndexedDB after a failed import.
        const alias = byName.has(path) && names.get(name) === path;
        const hash = await Media.put(new File([blob], name, { type: mimeOf(entry.name) }), alias);
        remember(paths, path, hash);
        // Earlier exports prefixed the file but omitted its hash in game.json.
        if (name.startsWith(hash.slice(0, 12) + '-')) remember(legacy, name.slice(13), hash);
      }
      pinGameMedia(pkg, m => {
        const path = mediaPath(m), name = Media.filename(m.src);
        const hash = paths.has(path) ? paths.get(path) : names.get(name) === null ? null : legacy.get(name);
        if (hash === null) throw Error(`У файлі гри кілька різних медіа «${m.src}». Уточніть шлях або sha256.`);
        return hash;
      });
    } finally { progress(null); }
    if (BR.channel) BR.channel.postMessage({ media: Date.now() });
  }
  requireUniqueMedia(pkg);
  const missing = [], checked = new Set();
  for (const m of gameMediaRefs(pkg)) {
    if (!m || !m.sha256 || checked.has(m.sha256)) continue;
    checked.add(m.sha256);
    if (!await Media.get(m.sha256).catch(() => null)) missing.push(m.src || m.sha256.slice(0, 10));
  }
  if (missing.length && !await ask('Не всі медіа доступні', `Гра імпортується без цих файлів: ${missing.slice(0, 5).join(', ')}${missing.length > 5 ? '…' : ''}. Продовжити?`, 'Імпортувати без файлів')) return false;
  const saved = await saveGameToLamp(pkg);
  if (saved) { App.program = null; Shelf.wanted = pkg.id; toast(`Гру «${pkg.title || pkg.id}» додано на лампу`, 3500, 'library-added'); await loadLibrary(true); if (App.tab === 'library') renderLibrary(); else showTab('game'); }
  return saved;
}
// Pictures and videos of an original game sit next to its game.json; keep them
// on this device and return src -> sha256 so every screen finds the same file.
async function importOriginalMedia(game, zip, main) {
  const hashes = new Map();
  if (!zip) return hashes;
  let files = BROriginal.archiveMedia(game, zip, main);
  const missing = files.filter(f => f.error);
  if (missing.length) {
    // A photos-only copy can still be played. Never attach a stale clip of
    // the same name, or skip a missing question image or ambiguous entry.
    const required = new Set(BROriginal.mediaPaths({ ...game, intro: null,
      teams: (game.teams || []).map(t => t && typeof t === 'object' ? { ...t, video: null } : t) }));
    const invalid = missing.find(f => !f.absent || required.has(f.src));
    if (invalid) throw Error(invalid.error);
    const omit = new Set(missing.map(f => f.src));
    if (!await ask('У ZIP бракує відео', `Не знайдено відео: ${omit.size}. Можна провести гру без них. Оригінальний архів не зміниться.`, 'Продовжити без відео')) return null;
    if (omit.has(game.intro)) delete game.intro;
    for (const t of game.teams || []) if (omit.has(t?.video)) delete t.video;
    files = files.filter(f => !f.error);
  }
  const progress = toastProgress('Медіа гри…');
  try {
    let n = 0;
    for (const { src, entry } of files) {
      progress(`Медіа гри: ${++n} з ${files.length}`);
      const blob = await entry.blob();
      hashes.set(src, await Media.put(new File([blob], entry.name.split('/').pop(), { type: mimeOf(entry.name) }), false));
    }
  } finally { progress(null); }
  if (hashes.size && BR.channel) BR.channel.postMessage({ media: Date.now() });
  return hashes;
}
function toastProgress(text) {
  let box = document.getElementById('toasts');
  if (!box) { box = el('div', { id: 'toasts', 'aria-live': 'polite' }); document.body.append(box); }
  const t = el('div', { class: 'toast', role: 'status' }, el('span', { class: 'spinner' }), el('span', {}, text)); box.append(t);
  return value => { if (value === null) t.remove(); else t.lastChild.textContent = value; };
}
// Upload a checked package; asks before replacing a different game with the same id.
async function saveGameToLamp(pkg) {
  if (pkg.id === QUICK_ID) { toast(quickConflict, 6000, 'bad'); return false; }
  const lib = await BR.scenarios();
  if (lib.status !== 200 || !Array.isArray(lib.scenarios)) throw Error(explain(lib));
  const existing = lib.scenarios.find(g => g.id === pkg.id);
  if (existing && !await ask('Оновити гру на лампі?', `На лампі вже є «${(existing.meta || {}).title || pkg.id}». Замінити її цією версією? Історія зіграних ігор не зміниться.`, 'Замінити')) return false;
  const r = await BR.upload(pkg.id, BRPack.toJsonl(pkg), existing ? existing.meta.rev : 0);
  if (!r.ok) { await notify('Лампа не прийняла гру', explain(r) + (r.line ? ` (рядок ${r.line})` : '')); return false; }
  preferGame(pkg.id, r.rev);
  return true;
}

// ------------------------------------------------------------------ history
// Rank active teams exactly as the hall does. Keep the rest as unranked
// records without changing the original slot order used by journal entries.
function historyTeams(teams) {
  return rankedTeams(teams).concat(teams.filter(t => t?.active === false).map(t => ({ ...t, place: null })));
}
// A co-host may already be looking at History when the score is saved.
// Refresh on session transitions, not on every buzz or final-reveal step.
function historyScope(s) { return scopeKey(s) + ':' + (s.arena?.state || 'classic'); }
async function renderHistory() {
  const root = document.getElementById('tab-history'), request = App.historyRequest = {};
  App.historyScope = App.state?.persist?.ok ? historyScope(App.state) : null;
  let h = { games: [] };
  try {
    let offset = 0;
    for (let guard = 0; guard < 256; guard++) {
      const page = await BR.json('GET', 'history?offset=' + offset);
      if (request !== App.historyRequest) return;
      if (page.status !== 200 || !Array.isArray(page.games)) throw Error(explain(page));
      h.games.push(...page.games);
      if (page.next === undefined) break;
      if (!Number.isSafeInteger(page.next) || page.next <= offset || guard === 255) throw Error('Неповний список історії');
      offset = page.next;
    }
  } catch (e) {
    if (request === App.historyRequest) root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати історію. ', el('button', { onclick: renderHistory }, 'Повторити')));
    return;
  }
  const games = (h.games || []).slice().sort((a, b) => ((b.summary || {}).epoch || 0) - ((a.summary || {}).epoch || 0));
  const list = el('div', { class: 'list' });
  for (const g of games) {
    const s = g.summary || {};
    const ranking = historyTeams(s.teams || []);
    list.append(el('div', { class: 'item' },
      el('div', { class: 'grow' }, el('b', {}, s.title || s.scenario), el('div', { class: 'muted', style: { fontSize: '.86em' } }, s.legacy ? 'Перенесено з версії 588: рахунок на момент оновлення лампи, гру не завершено' : `${s.epoch ? new Date(s.epoch * 1000).toLocaleString('uk-UA') : ''} · ${s.scenario === QUICK_ID ? `зіграно питань: ${s.played}` : `зіграно ${s.played}/${s.questions}`}${s.cancelled ? `, анульовано ${s.cancelled}` : ''}`),
        el('div', { style: { marginTop: '4px' } }, ranking.map(t => t.place === null
          ? el('div', { class: 'muted small-text' }, `${t.name} — ${t.score} · поза заліком`)
          : el('span', { class: 'pill' + (t.place === 1 ? ' accent' : ''), style: { marginRight: '6px' } }, `${t.place}. ${t.name} — ${t.score}`)))),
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
  const out = [row(['Команда', 'Бали', 'Місце'])];
  for (const t of historyTeams(sum.teams)) out.push(row([t.name, t.score, t.place ?? 'поза заліком']));
  out.push('', row(['seq', 'дія', 'команда', 'бали', 'питання', 'скасовано']));
  for (const e of lines.slice(1)) out.push(row([e.seq, KIND_UA[e.kind] || e.kind, e.team >= 0 && sum.teams[e.team] ? sum.teams[e.team].name : '', e.delta, Number.isInteger(e.q) && e.q >= 0 ? e.q + 1 : '', e.undone ? 'так' : '']));
  return '\uFEFF' + out.join('\r\n');
}

// Access and device configuration use the existing controller screens.
function renderSettings(s) {
  const root = document.getElementById('settings-content');
  const action = actionFor(s), active = s.mode === 'arena' && s.arena.state === 'running' && !s.arena.paused && !s.arena.packageMissing;
  const scope = scopeKey(s) + ':' + active;
  if (root.dataset.scope === scope && root.contains(document.activeElement) && !['BUTTON', 'SELECT'].includes(document.activeElement.tagName)) return;
  root.dataset.scope = scope;
  const teamsPanel = active ? el('div', { class: 'panel' }, el('h2', {}, 'Команди цієї гри'),
    el('div', { class: 'team-list' }, s.teams.map((t, i) => {
      const name = draftInput(`team.${i}.name`, { value: t.name, maxlength: 40, class: 'grow', 'aria-label': `Назва команди ${i + 1}` });
      const color = draftInput(`team.${i}.color`, { type: 'color', value: t.color, 'aria-label': `Колір команди ${i + 1}` });
      const save = async () => {
        const n = name.value.trim(), c = color.value;
        if (!n || [...n].length > 40 || new TextEncoder().encode(n).length > 96) { toast('Назва: від 1 до 40 символів.', 3000, 'bad'); return; }
        // Snapshot both drafts at the click. Their inputs may keep changing
        // until the lamp acknowledges the first (rename) and second (colour) commands.
        const nk = name.dataset.draft, ck = color.dataset.draft;
        const sentName = App.drafts.get(nk), sentColor = App.drafts.get(ck);
        if (scopeKey(s) !== scopeKey(App.state) || s.rev !== App.state.rev) {
          toast(ERR.stale, 3500, 'bad'); renderSettings(App.state); return;
        }
        if (n !== t.name && !(await action('team.rename', { team: i, name: n })).ok) return;
        clearDraft(nk, sentName);
        if (c !== t.color) {
          // A co-host may have edited the team between the two commands.
          // Never rebase this colour onto a different team or a newer choice.
          const team = App.state.teams[i];
          if (scopeKey(s) !== scopeKey(App.state) || team?.name !== n ||
              (team.color !== t.color && team.color !== c)) {
            toast('Команда змінилася. Колір не надіслано. Перевірте його перед збереженням.', 5500, 'bad');
            renderSettings(App.state); return;
          }
          if (team.color !== c && !(await actionFor(App.state)('team.color', { team: i, color: c })).ok) return;
        }
        clearDraft(ck, sentColor);
        toast(App.drafts.has(nk) || App.drafts.has(ck) ? 'Нові зміни ще не збережено.' : 'Збережено');
        renderSettings(App.state);
      };
      return el('div', { class: 'team-row' }, color, name, el('button', { class: 'small', onclick: save }, 'Зберегти'),
        el('label', { class: 'inline' }, el('input', { type: 'checkbox', checked: t.active, onchange: e => action('team.active', { team: i, on: e.target.checked }) }), 'грає'));
    })), el('p', { class: 'muted small-text' }, 'Команда, яку вимкнули, зберігає свій рахунок. Нову команду можна додати під час гри.'),
    el('button', { class: 'small', disabled: s.teams.length >= 32, onclick: () => action('team.add', { name: `Команда ${s.teams.length + 1}` }) }, '+ команда')) : null;
  const rules = quickRules(), source = quickItem();
  const blocked = !App.library || App.libraryError || App.libraryLoading || (source && !source.builtin);
  const rule = (key, label, options) => el('label', {}, label, el('select', { disabled: !!blocked, onchange: e => {
    const value = options[e.target.selectedIndex][0];
    saveQuickRules(Object.assign(quickRules(), { [key]: value }), source);
  } },
    options.map(([v, t]) => el('option', { selected: JSON.stringify(rules[key]) === JSON.stringify(v) }, t))));
  const quick = el('div', { class: 'panel', id: 'quick-rules' }, el('h2', {}, 'Гра на кнопках'),
    el('p', { class: 'muted small-text' }, 'Ці правила діють для «Гри на кнопках». Для власних ігор правила задаються в редакторі.'),
    el('div', { class: 'grid2' },
      rule('answerSeconds', 'Час на відповідь', [[0, 'без обмеження'], [10, '10 секунд'], [20, '20 секунд'], [30, '30 секунд'], [60, '1 хвилина'], [120, '2 хвилини']]),
      rule('captureSeconds', 'Час, щоб натиснути', [[0, 'без обмеження'], [5, '5 секунд'], [10, '10 секунд'], [20, '20 секунд'], [30, '30 секунд']]),
      rule('falseStart', 'Натиснули до сигналу', [['ignore', 'не зважати'], ['block', 'команда пропускає питання'], ['penalty', 'мінус бал'], ['block+penalty', 'пропуск і мінус бал']]),
      rule('wrong', 'За неправильну відповідь', [['none', 'нічого'], [1, 'мінус бал']])));
  if (blocked) quick.append(el('p', { role: 'status' }, App.libraryError ? 'Помилка читання правил' :
    source && !source.builtin ? quickConflict : 'Читаємо правила з лампи…'),
    el('button', { onclick: () => loadLibrary(true) }, 'Оновити'));
  root.replaceChildren(el('div', { class: 'layout' }, el('div', {}, teamsPanel, quick,
    el('div', { class: 'panel' }, el('h2', {}, 'Екран залу'), screensHelp())),
    el('div', { class: 'side' }, readinessPanel(s, null),
      el('div', { class: 'panel' }, el('h2', {}, 'Цей пристрій'),
        el('p', { class: 'muted small-text' }, 'Пульт запам’ятовує цей браузер. Щоб інший пристрій не міг керувати грою, вийдіть з нього або скасуйте доступ у застосунку на телефоні.'),
        el('button', { class: 'small', onclick: async () => {
          if (!await ask('Вийти з пульта?', 'Щоб повернутися, знадобиться дозвіл з телефону ведучого.', 'Вийти')) return;
          try { await Classic.call('POST', 'logout', {}); } catch (e) { /* already signed out */ }
          location.reload();
        } }, 'Вийти з пульта')))));
}
// Keep edits in memory until the lamp confirms them. Coalesce rapid changes
// into one pending snapshot so parallel uploads never reuse a stale revision.
let queuedRules, writingRules;
const quickConflict = 'Ідентифікатор knopky зайнятий. Експортуйте гру й імпортуйте копію з іншим ID.';
function isQuickPackage(pkg) {
  const block = pkg.blocks && pkg.blocks[0];
  return pkg.id === QUICK_ID && pkg.ext?.brainring?.builtin === 'buttons' &&
    pkg.blocks.length === 1 && block.id === 'free' && block.questions.length === 200;
}
function quickItem() { return App.library?.scenarios.find(g => g.id === QUICK_ID); }
function quickRules() {
  return Object.assign({ captureSeconds: 0, answerSeconds: 60, falseStart: 'block', wrong: 'none' },
    queuedRules || quickItem()?.quick?.rules);
}
function saveQuickRules(rules, source = quickItem()) {
  if (!App.library || App.libraryError || (source && !source.builtin)) {
    toast(source && !source.builtin ? quickConflict : 'Спочатку оновіть правила', 4500, 'bad');
    return Promise.resolve(false);
  }
  queuedRules = rules;
  if (!writingRules) writingRules = flushRules(source);
  return writingRules;
}
async function flushRules(source) {
  // Bind the edit to the revision actually displayed, never a newer list.
  let rev = source ? source.meta.rev : 0;
  try {
    while (queuedRules) {
      const draft = queuedRules;
      const pkg = source ? { ...source.quick, rules: draft } : quickPackage(draft);
      const r = await BR.upload(QUICK_ID, BRPack.toJsonl(pkg), rev);
      if (!r.ok) throw Error(explain(r));
      rev = r.rev;
      if (queuedRules === draft) queuedRules = null;
    }
    toast('Правила збережено');
    return true;
  } catch (e) {
    queuedRules = null;
    toast('Зміни не записано. Перевірте оновлені правила. ' + e.message, 5000, 'bad');
    return false;
  } finally {
    writingRules = null;
    loadLibrary(true);
    if (App.tab === 'settings') renderSettings(App.state);
  }
}

// ------------------------------------------------------------------ public screen & monitors
async function openPublicScreen() {
  // Opening an existing named window with a URL reloads it mid-video.
  // Only reuse a window still showing our own projector.
  const url = '/arena/scenarios/public';
  const current = App.publicWindow;
  try {
    if (current && !current.closed && current.location.pathname === url) {
      current.focus(); return;
    }
  } catch (e) { /* navigated away */ }
  // Open during the original click, before requesting display permission.
  // Awaiting getScreenDetails first can exhaust transient user activation and
  // make even the manual fallback a blocked popup.
  const w = window.open(url, current && !current.closed ? '_blank' : 'brainring-public', 'width=1280,height=720');
  if (!w) { notify('Браузер заблокував вікно', 'Дозвольте спливаючі вікна для адреси лампи (значок у рядку адреси) і натисніть «Екран залу ↗» ще раз. Або відкрийте http://brainring.local/arena/scenarios/public вручну.'); return; }
  App.publicWindow = w;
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
  const secure = window.isSecureContext, api = 'getScreenDetails' in window;
  return el('div', {},
    el('p', {}, 'Екран залу показує лише те, що можна бачити гравцям: без відповідей до показу, без ставок до закриття, без нотаток ведучого.'),
    el('p', { class: 'muted' }, secure && api ? 'Браузер підтримує автоматичне розміщення на другому моніторі: натисніть «Екран залу ↗» і дозвольте доступ до екранів.' :
      'Лампа працює через HTTP у локальній мережі, а автоматичне розміщення вікон на моніторах браузери дозволяють лише для HTTPS. Тому: натисніть «Екран залу ↗», перетягніть вікно на проектор і натисніть «На весь екран».'),
    el('button', { onclick: openPublicScreen }, 'Відкрити екран залу'));
}

document.addEventListener('DOMContentLoaded', boot);
