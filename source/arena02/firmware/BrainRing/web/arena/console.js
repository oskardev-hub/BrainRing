// BrainRing operator console. Every operator screen is equal; the lamp
// decides. The UI shows what the controller reports and sends intents with the
// question/team they refer to, so an outdated screen cannot score twice.
// The same files run in a browser (served by the lamp) and inside the Android
// app (bundled, transport through window.BRNative).
'use strict';
const QTYPES = ['buzzer', 'cascade', 'written', 'numeric', 'auction', 'manual', 'info'];
const QTYPE_UA = { buzzer: 'Кнопки', cascade: 'Каскад підказок', written: 'Письмова', numeric: 'Число', auction: 'Аукціон', manual: 'Ручне оцінювання', info: 'Інформація' };
const PHASE_UA = { idle: 'Вибір питання', ready: 'Питання обрано', open: 'Прийом натискань', answer: 'Відповідає команда', writing: 'Пишуть відповіді', entry: 'Внесення відповідей', bidding: 'Ставки', resolved: 'Питання завершено' };
const CLASSIC_UA = { reading: 'Читання питання', open: 'Прийом натискань', answer: 'Відповідає команда', resolved: 'Питання завершено', results: 'Підсумки' };
const KIND_UA = { award: 'Нараховано', penalty: 'Штраф', falseStart: 'Фальстарт', adjust: 'Корекція', purchase: 'Купівля карти', ability: 'Карта', grant: 'Видано карту', undo: 'Скасування', void: 'Анулювання', reset: 'Скидання', stake: 'Ставка' };
const EFFECT_UA = { multiplier: 'множник балів', shield: 'захист від штрафу', extraAttempt: 'додаткова спроба', extraTime: 'додатковий час', consult: 'допомога наставника', bonus: 'бонус', manual: 'ручна дія' };
const App = { state: null, rev: -1, tab: 'game', questionCache: {}, library: null, lastOk: 0, pollTimer: null, hello: null, primary: null, keys: {}, busy: false };

async function boot() {
  let hello = null;
  for (let attempt = 0; attempt < 3 && !hello; attempt++) {
    try { hello = await BR.json('GET', 'hello'); } catch (e) { await sleep(800); }
  }
  if (!hello) { offline(); return; }
  App.hello = hello;
  document.body.classList.toggle('native', Native.on);
  if (location.hash === '#expired') {
    history.replaceState(null, '', location.pathname);
    setTimeout(() => toast('Посилання з телефону вже використане або застаріле (діє 60 с, один раз). Відкрийте пульт з Android ще раз або запросіть доступ.', 7000), 300);
  }
  if (!hello.authorized) return Native.on ? nativeDenied() : pairing();
  document.getElementById('app').classList.remove('hidden');
  for (const b of document.querySelectorAll('#tabs button')) b.addEventListener('click', () => showTab(b.dataset.tab));
  const pub = document.getElementById('openPublic');
  pub.addEventListener('click', openPublicScreen);
  if (Native.on && !Native.call('hasPublicDisplay')) pub.title = 'Підключіть другий екран (HDMI або бездротовий) до телефона';
  if (BR.channel) BR.channel.onmessage = () => poll(true);
  document.addEventListener('keydown', hotkey);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) poll(true); });
  showTab(location.hash.slice(1) || 'game');
  poll();
  setInterval(tickTimers, 100);
}
function offline() {
  document.body.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
    el('div', { class: 'eyebrow' }, 'BrainRing'), el('h1', {}, 'Немає зв\'язку з лампою'),
    el('p', { class: 'muted' }, Native.on ? 'Застосунок не зміг зв\'язатися з лампою ні через Wi‑Fi, ні через Bluetooth. Перевірте, що лампа увімкнена й підключена на головному екрані застосунку.' :
      'Перевірте, що лампа увімкнена, а цей комп\'ютер у тій самій мережі Wi‑Fi. Адреса лампи — http://brainring.local/arena або її IP (показано в застосунку: Налаштування → Пристрій → Пульт на комп\'ютері).'),
    el('button', { class: 'primary', onclick: () => location.reload() }, 'Спробувати ще раз'))));
}
function nativeDenied() {
  document.body.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
    el('h1', {}, 'Пульт недоступний'), el('p', { class: 'muted' }, 'Лампа не прийняла цей телефон як оператора. Підключіться до лампи через Bluetooth на головному екрані застосунку й відкрийте пульт ще раз.'),
    el('button', { class: 'primary', onclick: () => Native.call('close') }, 'Закрити'))));
}

// ------------------------------------------------------------------ pairing
async function pairing() {
  const box = document.getElementById('pairing');
  box.classList.remove('hidden');
  const name = el('input', { value: localStorage.getItem('br.name') || defaultName(), maxlength: 30 });
  const status = el('div', { class: 'muted' });
  const go = el('button', { class: 'primary big', onclick: async () => {
    localStorage.setItem('br.name', name.value);
    go.disabled = true;
    const r = await BR.json('POST', 'pair', { name: name.value }).catch(() => ({ status: 0, err: 'network' }));
    if (r.status !== 200) { status.textContent = r.status === 429 ? 'Забагато запитів очікують підтвердження. Зачекайте кілька хвилин.' : explain(r); go.disabled = false; return; }
    box.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
      el('div', { class: 'eyebrow' }, 'Крок 2 з 2'),
      el('h1', {}, 'Підтвердіть доступ через Android'),
      el('p', { class: 'muted' }, 'На телефоні, підключеному до лампи, застосунок BrainRing покаже запит. Дозвольте його, якщо код збігається:'),
      el('div', { class: 'code' }, String(r.code)),
      el('p', { class: 'muted' }, 'Також підійде будь-який уже довірений комп\'ютер (вкладка «Пристрої»). Телефона немає під рукою — утримуйте кнопку BOOT на лампі 3 секунди. Запит діє 10 хвилин.'),
      el('p', { id: 'pairWait', class: 'row' }, el('span', { class: 'spinner' }), el('span', {}, 'Очікуємо підтвердження…')))));
    for (;;) {
      await sleep(1500);
      const s = await BR.json('GET', `pair?id=${r.id}&key=${r.key}`).catch(() => ({ state: 'pending' }));
      if (s.state === 'approved') { location.reload(); return; }
      if (s.state === 'denied' || s.state === 'unknown') {
        document.getElementById('pairWait').replaceChildren(el('span', {}, s.state === 'denied' ? 'Запит відхилено.' : 'Запит прострочено.'), el('button', { onclick: () => location.reload() }, 'Почати знову'));
        return;
      }
    }
  } }, 'Запросити доступ');
  box.replaceChildren(el('div', { class: 'center' }, el('div', { class: 'panel' },
    el('div', { class: 'row' }, el('span', { class: 'brand' }, el('i'), 'BRAINRING')),
    el('h1', {}, 'Пульт ведучого'),
    el('p', { class: 'muted' }, 'Цей комп\'ютер ще не має доступу до керування грою. Доступ один раз підтверджує телефон із застосунком BrainRing — далі комп\'ютер входить сам.'),
    el('label', {}, 'Як назвати цей комп\'ютер', name), el('p'), go, status,
    el('p', { class: 'muted' }, 'Екран для глядачів відкривається без входу: ', el('a', { href: '/arena/public' }, 'публічний екран'), '.'))));
}
function defaultName() { const p = navigator.platform || ''; return /Win/.test(p) ? 'Windows ПК' : /Mac/.test(p) ? 'Mac' : /Linux/.test(p) ? 'Linux ПК' : 'Комп\'ютер'; }

// ------------------------------------------------------------------ polling
async function poll(now) {
  clearTimeout(App.pollTimer);
  try {
    const r = await BR.json('GET', `state?rev=${App.rev}`);
    if (r.status === 401) { if (Native.on) nativeDenied(); else location.reload(); return; }
    if (r.status === 200) { App.state = r; App.rev = r.rev; App.fetchedAt = performance.now(); render(); }
    App.lastOk = Date.now();
    setConn(true);
  } catch (e) { setConn(Date.now() - App.lastOk < 2500); }
  // Bluetooth is slower than Wi-Fi: poll less often there (unchanged state costs a 204).
  const slow = Native.on && Native.call('transport') === 'ble';
  App.pollTimer = setTimeout(poll, document.hidden ? 2000 : slow ? 700 : 400);
}
function setConn(ok) {
  const c = document.getElementById('conn');
  const via = Native.on ? (Native.call('transport') === 'ble' ? ' · Bluetooth' : ' · Wi‑Fi') : '';
  c.replaceChildren(el('i', { class: 'dot ' + (ok ? 'ok' : 'bad') }), el('span', { class: 'label' }, ok ? 'Лампа на зв\'язку' + via : 'Немає зв\'язку'));
  c.title = ok ? 'лампа на зв\'язку' : 'немає зв\'язку з лампою: дії не надсилаються, стан може бути застарілим';
}
async function act(op, args, okText) {
  const r = await BR.cmd(op, args);
  if (!r.ok) toast(explain(r), 3500, 'bad'); else if (okText) toast(okText);
  App.rev = -1; poll(true);
  return r;
}
function showTab(t) {
  if (!document.getElementById('tab-' + t)) t = 'game';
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
  if (e.ctrlKey || e.metaKey || e.altKey || App.tab !== 'game' || document.querySelector('.modal')) return;
  const t = e.target; if (t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable)) return;
  const k = e.key.toLowerCase();
  const fn = (k === ' ' || k === 'enter') ? App.keys.primary : (k === '1' || k === '+') ? App.keys.ok : (k === '0' || k === '-') ? App.keys.bad : k === 'p' || k === 'з' ? App.keys.pause : null;
  if (!fn) return;
  e.preventDefault(); if (!e.repeat) fn();
}

// ------------------------------------------------------------------ render
function render() {
  const s = App.state; if (!s) return;
  const mode = document.getElementById('mode');
  mode.textContent = s.mode === 'arena' ? (s.arena.rehearsal ? 'Репетиція' : 'Сценарій') : s.mode === 'lamp' ? 'Світильник' : 'Класична гра';
  mode.className = 'pill ' + (s.mode === 'arena' ? (s.arena.rehearsal ? 'warn' : 'accent') : '');
  renderBanners(s);
  if (App.tab === 'game') renderGame(s); else setDock(null);
  if (App.tab === 'settings') renderSettings(s);
}
function renderBanners(s) {
  const b = document.getElementById('banners'); b.replaceChildren();
  for (const p of s.pair || []) b.append(el('div', { class: 'banner info' },
    el('span', { class: 'grow' }, `«${p.name}» просить доступ до пульта, код ${p.code}. Дозвольте, лише якщо цей код показано на вашому комп'ютері.`),
    el('button', { class: 'ok', onclick: () => act('pair.approve', { id: p.id }, 'Доступ надано') }, 'Дозволити'),
    el('button', { class: 'bad', onclick: () => act('pair.deny', { id: p.id }) }, 'Відхилити')));
  if (s.persist && !s.persist.ok) b.append(el('div', { class: 'banner bad' }, 'Лампа не змогла зберегти стан гри у пам\'ять. Гра триває, але після вимкнення живлення останні дії можуть бути втрачені. Видаліть зайві сценарії або історію, щоб звільнити місце.'));
  if (s.arena && s.arena.technical) b.append(el('div', { class: 'banner warn' },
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
  const floor = opts.floor, btn = buttonsByTeam(s), wireless = (s.hardware || {}).input !== 1;
  return el('div', { class: 'teams' }, s.teams.map((t, i) => {
    const st = wireless ? buttonState(btn[i]) : null;
    return el('div', { class: 'team' + (i === floor ? ' floor' : '') + (t.active ? '' : ' off'), style: { '--c': t.color } },
      el('div', {}, el('div', { class: 'name' }, el('span', {}, t.name)),
        st ? el('div', { class: 'btn-state ' + st.cls }, st.text) : null,
        t.cards && Object.keys(t.cards).length ? el('div', { class: 'cards' }, Object.entries(t.cards).map(([id, c]) => `${abilityTitle(s, id)}: ${c.have}${c.used ? ` (вик. ${c.used})` : ''}`).join(' · ')) : null),
      el('div', { class: 'score' }, String(t.score)),
      opts.adjust ? el('div', { class: 'adj' },
        el('button', { class: 'small', title: `Відняти бали: ${t.name}`, 'aria-label': `Відняти бали: ${t.name}`, onclick: () => opts.adjust(i, -opts.step()) }, '−'),
        el('button', { class: 'small', title: `Додати бали: ${t.name}`, 'aria-label': `Додати бали: ${t.name}`, onclick: () => opts.adjust(i, opts.step()) }, '+')) : null);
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
function tickTimers() {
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
function stepValue(def) { const e = document.getElementById('adjStep'); return Number(e ? e.value : def) || 1; }

// The dock keeps the actions of the current moment in one place at the bottom.
function setDock(content) {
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
  const keep = root.querySelector('.journal'); const scroll = keep ? keep.scrollTop : 0;
  const view = s.mode === 'lamp' ? renderLampMode(s) : s.mode === 'arena' ? renderArena(s) : renderClassic(s);
  root.replaceChildren(view);
  const j = root.querySelector('.journal'); if (j) j.scrollTop = scroll;
}
function renderLampMode(s) {
  setDock(null);
  const card = (eyebrow, title, text, button) => el('div', { class: 'panel' }, el('div', { class: 'eyebrow' }, eyebrow), el('h2', {}, title), el('p', { class: 'muted' }, text), button);
  return el('div', {},
    el('div', { class: 'stagehead' }, el('div', { class: 'grow' }, el('div', { class: 'title' }, 'Лампа працює як світильник'),
      el('div', { class: 'sub' }, 'Оберіть, як грати. Натискання будь-якої кнопки команди теж починає класичну гру.'))),
    el('div', { class: 'grid2' },
      card('Без підготовки', 'Класична гра', 'Кнопки, сигнал, «вірно/невірно» і рахунок. Правила — у «Налаштуваннях». Можна вести лише кнопкою ведучого.',
        el('button', { class: 'primary big', onclick: () => act('lamp', { mode: false }) }, 'Класична гра')),
      card('Зі сценарієм', 'Сценарій BrainRing', 'Табло, каскади, письмові та числові питання, аукціони, карти. Сценарій можна створити в редакторі або імпортувати.',
        el('button', { class: 'big', onclick: () => showTab('library') }, 'Почати сценарій'))),
    readinessPanel(s, null));
}

// ---------------------------------------------------------------- classic game
function renderClassic(s) {
  const c = s.classic, team = c.team;
  const primary = { reading: ['classic.open', 'Відкрити питання (сигнал)'], open: ['classic.close', 'Закрити: ніхто не відповів'], resolved: ['classic.next', 'Наступне питання'], results: ['classic.new', 'Нова гра'] }[c.phase];
  const finish = async () => { if (await ask('Показати підсумки?', 'Гру буде завершено, рахунок залишиться на екрані.', 'Підсумки')) act('classic.finish'); };
  if (c.phase === 'answer') {
    App.keys.ok = () => act('classic.correct', { team }); App.keys.bad = () => act('classic.wrong', { team });
    App.keys.primary = App.keys.ok;
    const t = s.teams[team] || {};
    setDock([el('div', { class: 'who grow', style: { '--c': t.color } }, el('i'), `Відповідає: ${t.name || '?'}`),
      el('button', { class: 'ok big', onclick: App.keys.ok }, key('Вірно', '1')),
      el('button', { class: 'bad big', onclick: App.keys.bad }, key('Невірно', '0'))]);
  } else if (primary) {
    App.keys.primary = () => act(primary[0]);
    setDock([el('button', { class: 'primary big grow', onclick: App.keys.primary }, key(primary[1], 'Пробіл')),
      c.phase !== 'results' ? el('button', { onclick: () => act('classic.skip') }, 'Пропустити питання') : null]);
  } else setDock(null);
  return el('div', {},
    el('div', { class: 'stagehead' },
      el('div', { class: 'grow' }, el('div', { class: 'eyebrow' }, 'Класична гра'), el('div', { class: 'title' }, `Питання ${c.question}`),
        el('div', { class: 'sub' }, el('span', { class: 'pill accent' }, CLASSIC_UA[c.phase] || c.phase))),
      clockView(c.timer)),
    el('div', { class: 'layout' },
      el('div', {},
        el('div', { class: 'panel qcard' }, el('div', { class: 'qtext' }, team >= 0 && s.teams[team] ? `Відповідає: ${s.teams[team].name}` :
          { reading: 'Прочитайте питання й дайте сигнал — після нього команди можуть тиснути кнопки.', open: 'Чекаємо натискання кнопки…', resolved: 'Питання завершено. Перейдіть до наступного.', results: 'Гру завершено.' }[c.phase] || '')),
        el('div', { class: 'panel row' },
          el('button', { disabled: !c.undo, onclick: () => act('classic.undo', null, 'Останнє нарахування скасовано') }, 'Скасувати останнє нарахування'),
          el('span', { class: 'grow' }),
          el('button', { class: 'warn', onclick: finish }, 'Підсумки')),
        el('p', { class: 'muted' }, 'Класична гра працює і без телефона чи комп\'ютера: кнопка ведучого — коротке натискання «далі / вірно», утримання 1 с — «невірно». ', el('span', { class: 'keys' }, 'Клавіші: Пробіл — головна дія, 1 — вірно, 0 — невірно.'))),
      el('div', { class: 'side' }, el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Команди'), stepInput(1)),
        teamCards(s, { floor: team, adjust: (t, d) => act('classic.adjust', { team: t, delta: d }), step: () => stepValue(1) })))));
}

// ---------------------------------------------------------------- arena game
function renderArena(s) {
  const a = s.arena, h = a.header || { blocks: [], abilities: [] };
  const block = h.blocks[a.block] || {};
  const finished = a.state === 'finished';
  const q = a.q;
  App.keys.pause = finished ? null : () => act(a.paused ? 'session.resume' : 'session.pause');
  const chips = [el('span', { class: 'pill ' + (a.paused ? 'warn' : 'accent') }, finished ? 'Гру завершено' : a.paused ? 'Пауза' : PHASE_UA[a.phase] || a.phase)];
  if (q >= 0) chips.push(el('span', { class: 'pill' }, QTYPE_UA[a.type] || a.type), el('span', { class: 'pill' }, `ціна ${a.price}`));
  if (a.circles > 1 && q >= 0) chips.push(el('span', { class: 'pill' }, `коло ${a.circle + 1}/${a.circles}`));
  if (a.consult) chips.push(el('span', { class: 'pill warn' }, `Допомога: ${s.teams[a.consult.team].name}`));
  if (a.rehearsal) chips.push(el('span', { class: 'pill warn', title: 'Репетиція не потрапляє в історію' }, 'репетиція'));
  const head = el('div', { class: 'stagehead' },
    el('div', { class: 'grow' }, el('div', { class: 'eyebrow' }, a.title || a.scenario),
      el('h2', { class: 'title' }, block.title || ('Блок ' + (a.block + 1))), el('div', { class: 'sub' }, chips)),
    a.consult || a.timer ? clockView(a.consult ? { left: a.consult.left, total: a.consult.left, running: true } : a.timer) : null,
    finished ? null : el('button', { onclick: App.keys.pause, title: 'Клавіша P' }, a.paused ? 'Продовжити' : 'Пауза'));
  dock(s);
  const main = el('div', {});
  if (q >= 0) main.append(questionPanel(s));
  else if (finished) main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'eyebrow' }, 'Фінал'), el('div', { class: 'qtext' }, 'Гру завершено. Підсумки показано на публічному екрані й збережено в історії.'), resultsTable(s)));
  else if (block.kind === 'board') main.append(boardPanel(s, block));
  else if (block.kind === 'info') main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'eyebrow' }, 'Інформаційний блок'), el('h2', {}, block.title || ''), el('div', { class: 'qtext' }, block.text || '')));
  else main.append(el('div', { class: 'panel qcard' }, el('div', { class: 'qtext muted' }, 'Натисніть «Далі», щоб перейти до наступного питання.')));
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
  } else {
    const label = a.paused ? 'Продовжити' : { idle: 'Далі', ready: { buzzer: 'Сигнал: відкрити прийом', cascade: 'Сигнал: відкрити прийом', written: 'Почати час на запис', numeric: 'Почати час на запис', auction: 'Почати ставки', info: 'Показано, далі', manual: 'Перейти до оцінювання' }[a.type] || 'Далі', resolved: 'Далі', writing: 'Зупинити час' }[a.phase];
    if (label) { App.keys.primary = () => act(a.paused ? 'session.resume' : 'next'); items.push(el('button', { class: 'primary big', onclick: App.keys.primary }, key(label, 'Пробіл'))); }
    if (a.phase === 'open') items.push(el('button', { class: 'big', onclick: () => act('capture.close') }, 'Ніхто не відповів'));
    items.push(el('span', { class: 'grow' }));
  }
  if (q >= 0 && a.type === 'cascade' && a.clues && a.clue + 1 < a.clues && ['ready', 'open', 'answer'].includes(a.phase)) items.push(el('button', { onclick: () => act('clue.next') }, 'Наступна підказка'));
  if (q >= 0 && a.phase !== 'resolved' && a.phase !== 'idle') items.push(el('button', { onclick: () => act('timer.add', { seconds: 10 }), title: 'Додати 10 секунд до поточного таймера' }, '+10 с'));
  setDock(items);
}
function gameControls(s, block) {
  const a = s.arena, q = a.q, h = a.header || { blocks: [] };
  const row = el('div', { class: 'panel row' });
  if (q >= 0) {
    row.append(el('button', { class: a.textShown ? 'on' : '', onclick: () => act('reveal', { text: !a.textShown }), title: 'Показати або сховати текст питання на публічному екрані' }, a.textShown ? 'Текст показано' : 'Показати текст'),
      el('button', { class: a.answerShown ? 'on' : '', onclick: () => act('reveal', { answer: !a.answerShown }), title: 'Показати або сховати відповідь на публічному екрані' }, a.answerShown ? 'Відповідь показано' : 'Показати відповідь'));
    if (a.phase !== 'resolved') row.append(el('button', { class: 'warn', onclick: () => act('question.close', { q }) }, 'Закрити питання'));
    if (a.phase === 'ready') row.append(el('button', { class: 'ghost', onclick: () => act('unselect') }, 'Повернутись до вибору'));
  }
  row.append(el('span', { class: 'grow' }));
  if (block.kind === 'board') row.append(el('label', { class: 'inline' }, 'Обирає', el('select', { onchange: e => act('chooser', { team: Number(e.target.value) }) },
    el('option', { value: -1 }, 'ведучий'), s.teams.map((t, i) => el('option', { value: i, selected: a.chooser === i }, t.name)))));
  row.append(el('label', { class: 'inline' }, 'Блок', el('select', { onchange: e => act('block', { block: Number(e.target.value) }) },
    h.blocks.map((b, i) => el('option', { value: i, selected: i === a.block }, `${i + 1}. ${b.title || b.kind}`)))));
  return row;
}
function publicPanel(s) {
  const a = s.arena, finished = a.state === 'finished';
  const views = ['auto', 'scores', 'board', 'blank', 'logo'];
  const cur = views.includes(a.view) ? a.view : 'auto';
  return el('div', { class: 'panel' }, el('h2', {}, 'Публічний екран'),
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
function boardPanel(s, block) {
  const a = s.arena;
  const cols = block.columns || [], rows = block.rows || [];
  const grid = el('div', { class: 'board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, 1fr)` } });
  for (const c of cols) grid.append(el('div', { class: 'col' }, c));
  const byCell = {};
  a.questions.forEach((q, i) => { if (q[1] === a.block) byCell[q[2] + ',' + q[3]] = i; });
  let left = 0;
  for (let r = 0; r < rows.length; r++) for (let c = 0; c < cols.length; c++) {
    const i = byCell[c + ',' + r];
    if (i === undefined) { grid.append(el('div')); continue; }
    const st = Number(a.status[i]) & 3; if (!st) left++;
    grid.append(el('button', { class: `cell s${st}`, title: `${cols[c] || ''} · ${a.questions[i][4]} · ${a.questions[i][0]}${st === 1 ? ' (зіграно)' : st === 2 ? ' (анульовано)' : ''}`, onclick: async () => {
      if (st && !await ask('Зіграти питання повторно?', 'Бали попередньої гри цього питання залишаються в журналі.', 'Зіграти повторно')) return;
      act('select', { q: i, replay: st > 0 });
    } }, String(a.questions[i][4])));
  }
  const chooser = a.chooser >= 0 && s.teams[a.chooser] ? `Обирає: ${s.teams[a.chooser].name}` : 'Питання обирає ведучий';
  return el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Табло'), el('span', { class: 'muted' }, `${chooser} · залишилось ${left}`)), grid);
}
function questionPanel(s) {
  const a = s.arena, q = a.q;
  const panel = el('div', { class: 'panel qcard' });
  const data = App.questionCache[`${a.session}:${q}`];
  panel.append(el('div', { class: 'qmeta' }, el('span', { class: 'eyebrow' }, `Питання ${a.qid} (№${q + 1})`)));
  if (!data) {
    BR.json('GET', `question?q=${q}`).then(r => { if (r.data) { App.questionCache[`${a.session}:${q}`] = r.data; render(); } }).catch(() => {});
    panel.append(el('p', { class: 'row muted' }, el('span', { class: 'spinner' }), 'Завантаження питання…'));
  } else {
    if (data.title || data.category) panel.append(el('h3', {}, [data.category, data.title].filter(Boolean).join(' · ')));
    if (data.text) panel.append(el('div', { class: 'qtext' }, data.text));
    if (data.clues) panel.append(el('ol', { class: 'clues' }, data.clues.map((c, i) => el('li', { class: i === a.clue ? 'cur' : '', style: { opacity: i <= a.clue ? 1 : .45 } }, `${c.text || ''}${c.price !== undefined ? ` · ${c.price}` : ''}`))));
    if (data.answer) panel.append(el('div', { class: 'answer' }, 'Відповідь: ', el('b', {}, data.answer)));
    if (data.target !== undefined) panel.append(el('div', { class: 'answer' }, 'Правильне число: ', el('b', {}, String(data.target))));
    if (data.notes) panel.append(el('div', { class: 'notes' }, 'Для ведучого: ' + data.notes));
    if (data.props) panel.append(el('div', { class: 'notes' }, 'Реквізит: ' + data.props));
    if (data.media && data.media.length) {
      const m = el('div', { class: 'media row' });
      data.media.forEach(md => Media.url(md).then(u => m.append(u ? (md.type === 'image' ? el('img', { src: u, alt: md.alt || '' }) : md.type === 'video' ? el('video', { src: u, controls: true }) : md.type === 'audio' ? el('audio', { src: u, controls: true }) : el('span', {}, md.src)) : el('span', { class: 'pill warn' }, `Файлу ${md.src || md.sha256.slice(0, 8)} немає на цьому пристрої`))));
      panel.append(m);
    }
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
  const a = s.arena, q = a.q, numeric = a.type === 'numeric';
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, numeric ? 'Число' : 'Оцінка')));
  s.teams.forEach((t, i) => {
    if (!t.active) return;
    const e = a.entries.find(x => x.team === i) || {};
    let cell;
    if (numeric) {
      const inp = el('input', { type: 'number', step: 'any', value: e.value !== undefined ? e.value : '', style: { width: '140px' }, 'aria-label': `Число команди ${t.name}` });
      cell = el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => act('value', { q, team: i, value: inp.value === '' ? null : Number(inp.value) }) }, 'Зберегти'));
    } else {
      const pts = el('input', { type: 'number', value: e.mark === 'points' ? e.points : '', placeholder: 'бали', style: { width: '90px' } });
      cell = el('div', { class: 'row' },
        el('button', { class: 'small ' + (e.mark === 'correct' ? 'ok' : ''), onclick: () => act('mark', { q, team: i, mark: 'correct' }) }, 'Вірно'),
        el('button', { class: 'small ' + (e.mark === 'wrong' ? 'bad' : ''), onclick: () => act('mark', { q, team: i, mark: 'wrong' }) }, 'Невірно'),
        pts, el('button', { class: 'small', onclick: () => act('mark', { q, team: i, mark: 'points', points: Number(pts.value || 0) }) }, 'Бали'),
        el('button', { class: 'small ghost', title: 'Прибрати оцінку', onclick: () => act('mark', { q, team: i, mark: 'none' }) }, '×'));
    }
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, cell)));
  });
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, numeric ? 'Числа команд — бали за місцями нарахує лампа' : 'Оцінки команд'), table,
    el('p'), el('button', { class: 'primary', onclick: () => act('entries.commit', { q }, 'Результати зафіксовано') }, 'Зафіксувати результати'));
}
function bidsPanel(s) {
  const a = s.arena, q = a.q;
  const table = el('table', {}, el('tr', {}, el('th', {}, 'Команда'), el('th', {}, 'Ставка')));
  s.teams.forEach((t, i) => {
    if (!t.active) return;
    const e = a.entries.find(x => x.team === i) || {};
    const inp = el('input', { type: 'number', min: 0, max: 9999, value: e.bid !== undefined ? e.bid : '', style: { width: '110px' }, 'aria-label': `Ставка команди ${t.name}` });
    table.append(el('tr', {}, el('td', {}, t.name), el('td', {}, el('div', { class: 'row' }, inp, el('button', { class: 'small', onclick: () => act('bid', { q, team: i, value: inp.value === '' ? null : Number(inp.value) }) }, 'Зберегти')))));
  });
  const choose = el('select', {}, el('option', { value: -1 }, 'найвища ставка'), s.teams.map((t, i) => el('option', { value: i }, t.name)));
  return el('div', { style: { marginTop: '16px' } }, el('h3', {}, 'Ставки — глядачі не бачать їх до закриття'), table, el('p'),
    el('div', { class: 'row' }, el('button', { class: 'primary', onclick: async () => {
      const r = await act('bids.close', { q, team: Number(choose.value) });
      if (r.err === 'tie') toast('Однакові ставки: оберіть команду в списку «При нічиї грає» й закрийте ще раз', 5000);
    } }, 'Закрити ставки'), el('label', { class: 'inline' }, 'При нічиї грає', choose)));
}
function abilitiesPanel(s) {
  const a = s.arena;
  const team = el('select', { 'aria-label': 'Команда для карти' }, s.teams.map((t, i) => el('option', { value: i }, t.name)));
  const list = el('div', { class: 'grid2' });
  for (const ab of a.abilities) {
    list.append(el('div', { class: 'list item', style: { display: 'block' } }, el('b', {}, abilityTitle(s, ab.id)),
      el('div', { class: 'muted', style: { fontSize: '.86em', margin: '2px 0 8px' } }, `${EFFECT_UA[ab.effect] || ab.effect}${ab.value ? ' ' + ab.value : ''}${ab.cost ? ` · ціна ${ab.cost}` : ''}${ab.limit ? ` · ліміт ${ab.limit}` : ''}`),
      el('div', { class: 'row' },
        el('button', { class: 'small primary', onclick: () => act('ability.use', { team: Number(team.value), ability: ab.id }) }, 'Застосувати'),
        ab.cost ? el('button', { class: 'small', onclick: () => act('ability.buy', { team: Number(team.value), ability: ab.id }) }, 'Купити') : null,
        el('button', { class: 'small', onclick: () => act('ability.grant', { team: Number(team.value), ability: ab.id, count: 1 }) }, 'Видати'))));
  }
  return el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Карти та допомоги'), el('label', { class: 'inline' }, 'Команда', team)), list);
}
function journalPanel(s) {
  const a = s.arena;
  const rows = a.journal.slice().reverse().map(e => el('tr', { class: e.undone ? 'undone' : '' },
    el('td', {}, KIND_UA[e.kind] || e.kind), el('td', {}, e.team >= 0 && s.teams[e.team] ? s.teams[e.team].name : ''),
    el('td', {}, e.delta ? (e.delta > 0 ? '+' : '') + e.delta : ''), el('td', { class: 'muted' }, e.q >= 0 && a.questions[e.q] ? a.questions[e.q][0] : ''),
    el('td', { style: { textAlign: 'right' } }, !e.undone && ['award', 'penalty', 'falseStart', 'adjust', 'purchase', 'ability', 'grant'].includes(e.kind) ? el('button', { class: 'small ghost', onclick: () => act('undo', { seq: e.seq }, 'Скасовано') }, 'Скасувати') : '')));
  const d = el('details', { class: 'panel', open: App.journalOpen !== false }, el('summary', {}, 'Журнал нарахувань', el('span', { class: 'pill' }, String(a.journal.length))),
    a.journal.length ? el('div', { class: 'journal' }, el('table', {}, rows)) : el('p', { class: 'muted' }, 'Тут з\'являтимуться нарахування, штрафи й корекції. Будь-яке з них можна скасувати — історія не переписується, додається компенсуючий запис.'));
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
async function renderLibrary() {
  const root = document.getElementById('tab-library');
  let lib;
  try { lib = await BR.json('GET', 'scenarios'); } catch (e) { root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати список сценаріїв. Перевірте зв\'язок із лампою.')); return; }
  App.library = lib;
  const s = App.state || { teams: [] };
  const list = el('div', { class: 'list' });
  for (const sc of lib.scenarios || []) {
    const m = sc.meta || {};
    list.append(el('div', { class: 'item' },
      el('div', { class: 'grow' }, el('b', {}, m.title || sc.id), el('div', { class: 'muted', style: { fontSize: '.86em' } }, `${m.questions} питань · ${Math.max(1, Math.round((m.size || 0) / 1024))} КБ · версія ${m.rev}`)),
      el('button', { class: 'primary', onclick: () => startScenario(sc.id, false) }, 'Почати гру'),
      el('button', { onclick: () => startScenario(sc.id, true), title: 'Пробний прогін: не потрапляє в історію' }, 'Репетиція'),
      el('button', { class: 'ghost', onclick: () => { window.Editor && Editor.openRemote(sc.id, m.rev); } }, 'Редагувати'),
      el('button', { class: 'ghost', onclick: async () => saveText(sc.id + '.jsonl', await BR.download(`scenario?id=${sc.id}`), 'application/x-ndjson') }, 'Завантажити'),
      el('button', { class: 'ghost', title: 'Видалити з лампи', onclick: async () => { if (await ask(`Видалити «${m.title || sc.id}»?`, 'Сценарій буде видалено з лампи. Історія вже зіграних ігор залишиться.', 'Видалити', { danger: true })) { await BR.json('DELETE', `scenario?id=${sc.id}`); renderLibrary(); } } }, 'Видалити')));
  }
  if (!(lib.scenarios || []).length) list.append(el('div', { class: 'empty' }, 'На лампі ще немає сценаріїв. Створіть новий, імпортуйте файл або завантажте приклад нижче.'));
  const file = el('input', { type: 'file', accept: '.json,.jsonl,application/json,text/plain', style: { maxWidth: '260px' } });
  file.addEventListener('change', async () => {
    const f = file.files[0]; if (!f) return;
    try {
      const pkg = BRPack.parse(await f.text());
      const v = BRPack.validate(pkg);
      if (v.errors.length) { notify('Файл не пройшов перевірку', v.errors.slice(0, 20).join('\n')); return; }
      if (window.Editor) Editor.load(pkg, null, f.name);
      showTab('editor');
      if (v.warnings.length) toast(`Попереджень: ${v.warnings.length}. Перегляньте їх у редакторі.`);
    } catch (e) { notify('Не вдалося прочитати файл', e.message); }
  });
  const teamsBox = el('div', { class: 'grid2' }, s.teams.map((t, i) => el('div', { class: 'row' },
    el('input', { type: 'color', value: t.color, 'data-team': i, 'data-k': 'color', 'aria-label': 'Колір команди' }), el('input', { class: 'grow', value: t.name, 'data-team': i, 'data-k': 'name', maxlength: 40, 'aria-label': 'Назва команди' }))));
  const example = (name, title) => el('button', { class: 'ghost', onclick: async () => {
    try { const r = await fetch(`/arena/examples/${name}`); const pkg = BRPack.parse(await r.text()); Editor.load(pkg, null, name); showTab('editor'); } catch (e) { notify('Приклад недоступний', e.message); }
  } }, title);
  root.replaceChildren(
    el('div', { class: 'layout' },
      el('div', {},
        el('div', { class: 'panel' }, el('div', { class: 'row' }, el('h2', { class: 'grow' }, 'Сценарії на лампі'),
          el('button', { onclick: () => { window.Editor && Editor.load(BRPack.newPackage('new-game', 'Нова гра'), null, null); showTab('editor'); } }, 'Створити новий')), list,
          el('p', { class: 'muted', style: { fontSize: '.86em' } }, `Вільно у сховищі лампи: ${Math.round(((lib.storage || {}).free || 0) / 1024)} КБ. Фото, відео й аудіо зберігаються на пристроях ведучих, не на лампі.`)),
        el('div', { class: 'panel' }, el('h2', {}, 'Імпорт і приклади'),
          el('div', { class: 'row' }, el('label', {}, 'Файл сценарію (JSON або JSONL)', file)),
          el('p', { class: 'muted', style: { fontSize: '.9em' } }, 'Сценарій можна підготувати з будь-якою нейромережею: дайте їй специфікацію формату й опишіть гру — отриманий файл імпортуйте сюди. Перед збереженням файл перевіряється.'),
          el('div', { class: 'row' },
            Native.on ? null : el('a', { href: '/arena/spec.md', download: 'BrainRing_Arena_format.md' }, 'Специфікація формату'),
            Native.on ? el('button', { class: 'ghost', onclick: async () => saveText('BrainRing_Arena_format.md', await (await fetch('/arena/spec.md')).text(), 'text/markdown') }, 'Специфікація формату') : null,
            Native.on ? null : el('a', { href: '/arena/scenario.schema.json', download: 'brainring-arena.schema.json' }, 'JSON Schema'),
            example('quick-quiz.json', 'Приклад: швидкий квіз'), example('arena-template.json', 'Приклад: велика гра')))),
      el('div', { class: 'side' },
        el('div', { class: 'panel' }, el('h2', {}, 'Команди нової гри'),
          el('label', { class: 'inline' }, el('input', { type: 'checkbox', id: 'usePackageTeams', checked: true }), 'Взяти команди зі сценарію, якщо вони там є'),
          el('p', { class: 'muted', style: { fontSize: '.86em' } }, 'Інакше гратимуть команди нижче. Кількість команд змінюється в «Налаштуваннях».'), teamsBox),
        readinessPanel(s, null))));
}
async function startScenario(id, rehearsal) {
  const s = App.state;
  if (s && s.mode === 'arena' && s.arena.state === 'running' && !await ask('Закрити поточну гру?', 'Зараз іде інший сценарій. Його незавершений стан буде закрито (завершені ігри є в історії).', 'Закрити й почати', { danger: true })) return;
  if (s && s.mode === 'arena') await act('session.close');
  const teams = (s ? s.teams : []).map((t, i) => {
    const n = document.querySelector(`[data-team="${i}"][data-k=name]`), c = document.querySelector(`[data-team="${i}"][data-k=color]`);
    return { name: n ? n.value : t.name, color: c ? c.value : t.color };
  });
  const usePackage = document.getElementById('usePackageTeams');
  const args = { scenario: id, rehearsal, epoch: Math.floor(Date.now() / 1000) };
  if (!(usePackage && usePackage.checked)) args.teams = teams;
  const r = await act('session.start', args, rehearsal ? 'Репетицію розпочато' : 'Гру розпочато');
  if (r.ok) showTab('game');
}

// ------------------------------------------------------------------ history
async function renderHistory() {
  const root = document.getElementById('tab-history');
  let h;
  try { h = await BR.json('GET', 'history'); } catch (e) { root.replaceChildren(el('div', { class: 'empty' }, 'Не вдалося отримати історію. Перевірте зв\'язок із лампою.')); return; }
  const games = (h.games || []).slice().sort((a, b) => (b.summary.epoch || 0) - (a.summary.epoch || 0));
  const list = el('div', { class: 'list' });
  for (const g of games) {
    const s = g.summary || {};
    const ranking = (s.teams || []).slice().sort((x, y) => y.score - x.score);
    list.append(el('div', { class: 'item' },
      el('div', { class: 'grow' }, el('b', {}, s.title || s.scenario), el('div', { class: 'muted', style: { fontSize: '.86em' } }, `${s.epoch ? new Date(s.epoch * 1000).toLocaleString('uk-UA') : ''} · зіграно ${s.played}/${s.questions}${s.cancelled ? `, анульовано ${s.cancelled}` : ''}`),
        el('div', { style: { marginTop: '4px' } }, ranking.map((t, i) => el('span', { class: 'pill' + (i === 0 ? ' accent' : ''), style: { marginRight: '6px' } }, `${i + 1}. ${t.name} — ${t.score}`)))),
      el('button', { class: 'ghost', onclick: async () => saveText(`brainring-${g.file.replace('.json', '')}.jsonl`, await BR.download(`history?file=${g.file}`), 'application/x-ndjson') }, 'JSON'),
      el('button', { class: 'ghost', onclick: async () => saveText(`brainring-${g.file.replace('.json', '')}.csv`, historyCsv(await BR.download(`history?file=${g.file}`)), 'text/csv') }, 'CSV (Excel)'),
      el('button', { class: 'ghost', onclick: async () => { if (await ask('Видалити запис історії?', 'Запис буде видалено з лампи. Збережіть JSON або CSV, якщо він ще знадобиться.', 'Видалити', { danger: true })) { await BR.json('DELETE', `history?file=${g.file}`); renderHistory(); } } }, 'Видалити')));
  }
  if (!games.length) list.append(el('div', { class: 'empty' }, 'Ще немає завершених ігор. Гра потрапляє сюди після «Завершити гру»; репетиції не зберігаються.'));
  root.replaceChildren(el('div', { class: 'panel' }, el('h2', {}, 'Історія ігор'),
    el('p', { class: 'muted', style: { fontSize: '.9em' } }, 'Лампа зберігає 10 останніх ігор: підсумки та повний журнал нарахувань із причинами. CSV відкривається в Excel чи Google Таблицях.'), list));
}
function historyCsv(text) {
  const lines = text.split('\n').filter(Boolean).map(l => JSON.parse(l));
  const sum = lines[0];
  const out = [['Команда', 'Бали'].join(';')];
  for (const t of sum.teams) out.push([t.name, t.score].join(';'));
  out.push('', ['seq', 'дія', 'команда', 'бали', 'питання', 'скасовано'].join(';'));
  for (const e of lines.slice(1)) out.push([e.seq, KIND_UA[e.kind] || e.kind, e.team >= 0 && sum.teams[e.team] ? sum.teams[e.team].name : '', e.delta, e.q, e.undone ? 'так' : ''].join(';'));
  return '﻿' + out.join('\n');
}

// ------------------------------------------------------------------ devices
async function renderDevices() {
  const root = document.getElementById('tab-devices');
  let d;
  try { d = await BR.json('GET', 'devices'); } catch (e) { root.replaceChildren(el('div', { class: 'empty' }, 'Немає зв\'язку з лампою.')); return; }
  const list = el('div', { class: 'list' }, (d.devices || []).map(x => el('div', { class: 'item' },
    el('div', { class: 'grow' }, el('b', {}, x.name), ' ', el('span', { class: 'muted' }, x.kind === 'android' ? '· телефон Android' : '· браузер'), ' ', x.self ? el('span', { class: 'pill ok' }, 'цей пристрій') : null),
    el('button', { class: 'ghost', onclick: async () => { if (await ask(`Відкликати доступ «${x.name}»?`, 'Пристрій більше не зможе керувати грою. Повернути доступ можна новим запитом із підтвердженням.', 'Відкликати', { danger: true })) { await act('device.revoke', { id: x.id }); renderDevices(); } } }, 'Відкликати'))));
  root.replaceChildren(el('div', { class: 'panel' }, el('h2', {}, 'Довірені пристрої'),
    el('p', { class: 'muted' }, 'Усі довірені пристрої рівноправні: кожен може вести гру й змінювати налаштування, а лампа приймає лише дії, допустимі в поточний момент. Новий комп\'ютер отримує доступ після підтвердження на Android, на іншому довіреному пристрої або утриманням BOOT на лампі 3 с.'),
    list, el('p'), el('div', { class: 'row' },
      Native.on ? null : el('button', { onclick: async () => { await BR.json('POST', 'logout', {}); location.reload(); } }, 'Вийти на цьому комп\'ютері'),
      el('button', { class: 'bad', onclick: async () => { if (await ask('Відкликати всі пристрої?', 'Усі комп\'ютери й браузери, включно з цим, втратять доступ. Гра на лампі не зупиняється.', 'Відкликати всі', { danger: true })) { await act('device.revokeAll'); location.reload(); } } }, 'Відкликати всі'))));
}

// ------------------------------------------------------------------ settings
function renderSettings(s) {
  const root = document.getElementById('tab-settings');
  if (root.contains(document.activeElement) && document.activeElement.tagName !== 'BUTTON') return; // do not disturb typing
  const c = s.classic.settings;
  const f = {};
  const num = (k, label, min, max, hint) => el('label', { title: hint || '' }, label, f[k] = el('input', { type: 'number', min, max, value: c[k] }));
  const editable = s.mode !== 'arena';
  root.replaceChildren(el('div', { class: 'layout' }, el('div', {},
    el('div', { class: 'panel' }, el('h2', {}, 'Команди'),
      el('div', { class: 'grid2' }, s.teams.map((t, i) => {
        const name = el('input', { value: t.name, maxlength: 40, class: 'grow', 'aria-label': 'Назва команди' }), color = el('input', { type: 'color', value: t.color, 'aria-label': 'Колір команди' });
        return el('div', { class: 'row' }, color, name, el('button', { class: 'small', onclick: async () => { await act('team.rename', { team: i, name: name.value }); await act('team.color', { team: i, color: color.value }, 'Збережено'); } }, 'Зберегти'),
          s.mode === 'arena' ? el('label', { class: 'inline' }, el('input', { type: 'checkbox', checked: t.active, onchange: e => act('team.active', { team: i, on: e.target.checked }) }), 'грає') : null);
      })),
      el('p'), editable ? el('div', { class: 'row' }, el('label', { class: 'inline' }, 'Кількість команд', f.count = el('input', { type: 'number', min: 1, max: 32, value: s.teams.length, style: { width: '80px' } })),
        el('button', { onclick: () => act('team.count', { count: Number(f.count.value) }, 'Кількість команд змінено') }, 'Застосувати')) : el('p', { class: 'muted' }, 'Під час сценарію можна додавати команди й вимикати їх; видалити — після гри.'),
      s.mode === 'arena' ? el('button', { onclick: () => act('team.add', { name: `Команда ${s.teams.length + 1}` }) }, 'Додати команду') : null),
    el('div', { class: 'panel' }, el('h2', {}, 'Правила класичної гри'), editable ? el('p', { class: 'muted' }, 'Діють для гри без сценарію. У сценарії правила задає сам сценарій.') : el('p', { class: 'muted' }, 'Зараз іде сценарій — він задає власні правила. Ці налаштування можна змінити після гри.'),
      el('div', { class: 'grid2' }, num('waitSeconds', 'Час на натискання, с (0 — без ліміту)', 0, 255), num('answerSeconds', 'Час на відповідь, с', 0, 3600), num('attempts', 'Спроб на питання (0 — без ліміту)', 0, 20),
        num('points', 'Бали за вірну відповідь', 0, 99), num('wrongPenalty', 'Штраф за невірну', 0, 99), num('falseStartPenalty', 'Штраф за фальстарт', 0, 99), num('maxQuestions', 'Питань у грі (0 — без ліміту)', 0, 999), num('targetScore', 'Гра до балів (0 — без межі)', 0, 999),
        el('label', {}, 'Натискання до сигналу (фальстарт)', f.falseStart = el('select', {}, ['ignore', 'block', 'penalty', 'block+penalty'].map(v => el('option', { value: v, selected: c.falseStart === v }, { ignore: 'не враховувати', block: 'блокувати команду на це питання', penalty: 'штраф', 'block+penalty': 'блок і штраф' }[v])))),
        el('label', { class: 'inline' }, f.autoAdvance = el('input', { type: 'checkbox', checked: c.autoAdvance }), 'Автоматично переходити до наступного питання'),
        el('label', { class: 'inline' }, f.queue = el('input', { type: 'checkbox', checked: c.queue }), 'Черга відповідей (після помилки — наступна команда, що натиснула)'),
        el('label', { class: 'inline' }, f.wrongEndsQuestion = el('input', { type: 'checkbox', checked: c.wrongEndsQuestion }), 'Невірна відповідь завершує питання')),
      el('p'), el('button', { class: 'primary', disabled: !editable, onclick: () => {
        const v = {}; for (const k of ['waitSeconds', 'answerSeconds', 'attempts', 'points', 'wrongPenalty', 'falseStartPenalty', 'maxQuestions', 'targetScore']) v[k] = Number(f[k].value);
        v.falseStart = f.falseStart.value; v.autoAdvance = f.autoAdvance.checked; v.queue = f.queue.checked; v.wrongEndsQuestion = f.wrongEndsQuestion.checked;
        act('classic.settings', v, 'Правила збережено');
      } }, 'Зберегти правила'))),
    el('div', { class: 'side' },
      el('div', { class: 'panel' }, el('h2', {}, 'Лампа'), el('div', { class: 'row' },
        el('button', { disabled: s.mode === 'arena', onclick: () => act('lamp', { mode: !s.lamp.mode }) }, s.lamp.mode ? 'Вийти з режиму світильника' : 'Режим світильника'),
        el('button', { onclick: () => act('lamp', { on: !s.lamp.on }) }, s.lamp.on ? 'Вимкнути світло' : 'Увімкнути світло'),
        s.lamp.mode ? el('button', { onclick: () => act('lamp', { next: true }) }, 'Наступний ефект') : null),
        el('label', { style: { marginTop: '12px' } }, 'Яскравість', el('input', { type: 'range', min: 1, max: 100, value: s.lamp.brightness, onchange: e => act('lamp', { brightness: Number(e.target.value) }) })),
        el('p', { class: 'muted', style: { fontSize: '.85em' } }, 'Ефекти світла, звуки, індикатори команд, кнопки й Wi‑Fi налаштовуються в застосунку Android.')),
      el('div', { class: 'panel' }, el('h2', {}, 'Публічний екран і монітори'), screensHelp()),
      readinessPanel(s, null),
      el('div', { class: 'panel muted', style: { fontSize: '.86em' } }, `Прошивка ${s.fw} · API ${s.api} · вільно у сховищі ${Math.round(s.persist.free / 1024)} КБ` + (s.hardware ? ` · вільна пам'ять ${Math.round(s.hardware.heap / 1024)} КБ` : '')))));
}

// ------------------------------------------------------------------ public screen & monitors
async function openPublicScreen() {
  if (Native.on) {
    const r = Native.call('openPublic');
    if (r) toast(r, 6000);
    return;
  }
  // Multi-screen placement needs the Window Management API, available only on
  // secure origins (HTTPS or localhost). Over plain http://lamp: manual fallback.
  if ('getScreenDetails' in window && window.isSecureContext) {
    try {
      const details = await window.getScreenDetails();
      const target = details.screens.find(x => x !== details.currentScreen) || details.currentScreen;
      const w = window.open('/arena/public?auto=1', 'brainring-public', `left=${target.availLeft},top=${target.availTop},width=${target.availWidth},height=${target.availHeight}`);
      if (w) { toast(`Публічний екран відкрито на «${target.label || 'другому моніторі'}». Натисніть у ньому «На весь екран».`, 5000); return; }
    } catch (e) { /* permission denied: fall back */ }
  }
  const w = window.open('/arena/public', 'brainring-public', 'width=1280,height=720');
  if (!w) { notify('Браузер заблокував вікно', 'Дозвольте спливаючі вікна для адреси лампи (значок у рядку адреси) і натисніть «Публічний екран» ще раз. Або відкрийте http://brainring.local/arena/public вручну.'); return; }
  toast('Перетягніть вікно на проектор і натисніть у ньому «На весь екран» (або F11).', 6000);
}
function screensHelp() {
  if (Native.on) return el('div', {},
    el('p', {}, 'Публічний екран показує лише те, що можна бачити гравцям: без відповідей до показу, без ставок до закриття, без нотаток ведучого.'),
    el('p', { class: 'muted' }, 'З телефона його можна вивести на телевізор чи проектор, підключений кабелем (USB‑C → HDMI) або як бездротовий екран Android. На комп\'ютері відкрийте адресу лампи /arena/public.'),
    el('button', { onclick: openPublicScreen }, 'Вивести на другий екран'));
  const secure = window.isSecureContext, api = 'getScreenDetails' in window;
  return el('div', {},
    el('p', {}, 'Публічний екран показує лише те, що можна бачити гравцям: без відповідей до показу, без ставок до закриття, без нотаток ведучого.'),
    el('p', { class: 'muted' }, secure && api ? 'Браузер підтримує автоматичне розміщення на другому моніторі: натисніть «Публічний екран» і дозвольте доступ до екранів.' :
      'Лампа працює через HTTP у локальній мережі, а автоматичне розміщення вікон на моніторах браузери дозволяють лише для HTTPS. Тому: натисніть «Публічний екран», перетягніть вікно на проектор і натисніть «На весь екран».'),
    el('button', { onclick: openPublicScreen }, 'Відкрити публічний екран'));
}

document.addEventListener('DOMContentLoaded', boot);
