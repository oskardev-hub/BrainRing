// Готове перевірене шоу: раунди, кнопки, рахунок, помилки, нічия, фінал. Зміст береться з vmist.js.
// Щоб зробити іншу гру, зазвичай досить vmist.js, media/ і своєї теми. Новий вид раунду додавай сюди.
const R = typeof ROUNDS === 'undefined' ? [{ kind: 'pole', questions: QUESTIONS }] : ROUNDS;
const KINDS = { // назва й правило, якщо у vmist.js їх немає
  pole: ['Поле запитань', 'Обирайте клітинку. Хто перший натисне, той відповідає.'],
  koleso: ['Колесо фортуни', 'Колесо вирішує, що на кону. Крадіжка забирає бали в лідера.'],
  shvydko: ['Хто швидше', 'Слухайте питання й тисніть першими.'],
  pidkazky: ['Підказки', 'Що менше підказок, то більше балів.'],
  kartynka: ['Що сховано?', 'Картинка відкривається частинами й дешевшає.'],
  top: ['Топ відповідей', 'Хто перший натисне, той називає відповіді. Три промахи, і раунд закінчено.'],
  duel: ['Дуель', 'Кнопки працюють лише у двох команд.'],
  bos: ['Бос', 'Кожна правильна відповідь б’є боса. Останній удар дає бонус.'],
  stavky: ['Ва-банк', 'Спершу ставка, потім питання. Правильно: ставка ваша, помилка: мінус.']
};
let S = { step: 'intro', r: 0, q: -1, done: [], out: [], chooser: 0, player: 0, clue: 1, hp: 0, pair: [], fought: {}, turns: {}, bets: {}, ok: [], right: {}, shown: 0, full: false, named: [], miss: 0, sector: -1, turn: 0 }; // усе, що відновлюється
let late = false; // час на відповідь вийшов
let wheel, wheelFor = -1; // колесо поточного раунду

const go = change => { Object.assign(S, change); BR.save(S); draw(); };
const round = () => R[S.r], quest = () => round().questions[S.q], is = (...k) => k.includes(round().kind);
const active = () => BR.teams.filter(t => t.active).map(t => t.id), info = id => ({ ...SHOW.teams?.[id], ...SHOW.press?.[id] });
const alive = () => (S.pair.length ? S.pair : active()).filter(id => !S.out.includes(id));
const sectors = () => round().wheel || [100, 200, 'Крадіжка', 300, 'Подвоєння', 500]; // число: ціна
const spun = () => is('koleso') && S.q >= 0 ? sectors()[S.sector] : 0;
const total = () => is('kartynka') ? quest().of || 12 : is('pidkazky') ? quest().clues.length : 1;
const price = (q = quest(), clue = S.clue) => { const s = spun(), base = q.price ?? round().price ?? 200, p = s > 0 ? s : s === 'Подвоєння' ? base * 2 : base, n = q === quest() ? total() : 1; return n > 1 ? Math.max(10, Math.round(p * (n - clue + 1) / n / 10) * 10) : p; };
const label = () => [round().name || KINDS[round().kind][0], quest().topic].filter(Boolean).join('. ');

function board() { // хто обирає: жереб по черзі (ніхто не йде двічі поспіль) або остання правильна відповідь
  const ids = active(), lot = SHOW.chooser !== 'winner' || !S.player;
  go({ step: 'board', q: -1, out: [], player: 0, pair: [], chooser: lot ? Scena.turn(ids, S.turns) : S.player });
  if (lot) Scena.lot(ids);
}
function ask(q) {
  let pair = []; const gift = round().questions[q].bonus;
  if (is('duel')) { // виходять ті, хто грав найменше, а серед рівних той, у кого менше балів
    pair = BR.teams.filter(t => t.active).sort((a, b) => (S.fought[a.id] || 0) - (S.fought[b.id] || 0) || a.score - b.score).slice(0, 2).map(t => t.id);
    for (const id of pair) S.fought[id] = (S.fought[id] || 0) + 1;
  }
  if (gift) { BR.score(S.chooser, gift, 'Сюрприз'); Scena.sound(gift > 0 ? 'ok' : 'bad'); Scena.flash(gift > 0); return go({ step: 'answer', q, player: S.chooser, out: [], clue: 1, full: false, done: [...S.done, q] }); }
  if (is('koleso')) { // крутиться 3 секунди, далі подія time відкриє питання
    if (wheelFor !== S.r) { wheel = Scena.wheel(sectors()); wheelFor = S.r; }
    const i = Math.floor(Math.random() * sectors().length); Scena.sound('open'); BR.timer.start(3.2);
    return go({ step: 'spin', q, sector: i, turn: wheel.to(i, S.turn), out: [], player: 0, clue: 1, full: false });
  }
  go({ step: is('stavky') ? 'bets' : 'question', q, out: [], player: 0, clue: 1, pair, bets: {}, ok: [], full: false, named: [], miss: 0 });
}
// Питання обрано: підсвітка гасне, далі світиться лише команда, що натиснула кнопку.
const pick = i => { if (S.step === 'board' && round().questions[i] && !S.done.includes(i)) ask(i); };
const enter = r => go({ step: 'round', r, q: -1, done: [], out: [], player: 0, pair: [], hp: R[r].boss?.hp || Math.min(5, R[r].questions.length) });
function next() {
  if (is('bos') && S.hp <= 0 || S.done.length >= round().questions.length) return S.r + 1 < R.length ? go({ step: 'pause', player: 0, out: [], pair: [] }) : final();
  if (is('pole')) board(); else ask(S.q + 1);
}
function final() { go({ step: 'final', shown: 0, player: 0, out: [], pair: [] }); Scena.music(''); }
function openButtons() {
  if (!alive().length) return missed();
  go({ step: 'open', player: 0, full: false }); Scena.sound('open');
  BR.buttons.open(total() > 1 ? { teams: alive() } : { seconds: SHOW.pressSeconds || 20, teams: alive() }); // підказки відкривають без поспіху
}
const missed = () => total() > 1 && S.clue < total() ? go({ step: 'question', clue: S.clue + 1, out: [], player: 0 }) : resolve(); // усі помилилися
function resolve(winner) { // показати відповідь
  BR.timer.stop(); BR.buttons.close(); Scena.hide();
  go({ step: 'answer', done: [...S.done, S.q], player: winner || 0, full: false });
}
function correct() {
  const id = S.player, points = price(), hp = S.hp - 1; Scena.sound('ok'); Scena.flash(true);
  S.right[id] = (S.right[id] || 0) + 1; BR.right(id, points, label());
  if (spun() === 'Крадіжка') { const rich = BR.teams.filter(t => t.active && t.id !== id).sort((a, b) => b.score - a.score)[0]; if (rich) BR.score(rich.id, -points, 'Крадіжка'); }
  if (is('duel') && round().steal) BR.score(S.pair.find(x => x !== id), -points, 'Дуель');
  if (is('bos')) { S.hp = hp; if (!hp) { BR.score(id, round().bonus ?? 300, 'Останній удар'); Scena.confetti(); } }
  resolve(id);
}
function wrong() {
  Scena.sound('bad'); Scena.flash(false); BR.wrong(S.player, quest().penalty ?? round().penalty ?? 0, label()); BR.timer.stop();
  S.out.push(S.player); openButtons();
}
const most = t => Math.max(t.score, price()); // найбільша ставка
function count(values) {
  const ok = Object.keys(S.bets).map(Number).filter(id => values['k' + id]);
  for (const [id, bet] of Object.entries(S.bets)) if (bet) BR.score(Number(id), ok.includes(Number(id)) ? bet : -bet, 'Ставка');
  Scena.sound(ok.length ? 'ok' : 'bad'); go({ step: 'answer', ok, done: [...S.done, S.q] });
}

Scena.theme(SHOW.theme || 'auto');
Scena.photos(Object.fromEntries(BR.teams.concat([1, 2, 3, 4, 5, 6, 7, 8].map(id => ({ id }))).filter(t => info(t.id).photo).map(t => [t.id, info(t.id).photo])));
Scena.onpick = id => pick(Number(id));
Scena.onteam = id => { if (S.step !== 'board' || !BR.team(id)?.active || id === S.chooser) return; const t = S.turns; t[S.chooser]--; t[id] = (t[id] || 0) + 1; t.last = id; go({ chooser: id }); }; // ведучий сам вказує, хто обирає

BR.ready(saved => {
  if (saved) S = { ...S, ...saved };
  // Кнопки й відлік після перезапуску закриті: повертаємось до питання.
  if (['open', 'reply', 'spin'].includes(S.step)) S.step = 'question';
  draw();
});
BR.on('press', ({ team }) => {
  if (S.step !== 'open') return;
  late = false; Scena.press(BR.team(team), info(team));
  go({ step: 'reply', player: team }); BR.timer.start(SHOW.answerSeconds || 10);
});
BR.on('closed', () => { if (S.step === 'open') resolve(); });
BR.on('time', () => { if (S.step === 'spin') return go({ step: 'question' }); Scena.sound('bad'); if (S.step === 'think') go({ step: 'check' }); else { late = true; draw(); } });
BR.on('falseStart', ({ team }) => {
  if (['intro', 'teams', 'final', 'awards'].includes(S.step)) return false; // тут кнопки просто пробують
  if (S.step === 'question' && alive().includes(team)) { Scena.sound('bad'); go({ out: [...S.out, team] }); }
});
BR.on('score', () => draw()); BR.on('season', () => draw());

BR.on('action', ({ id, values }) => {
  const at = (...steps) => steps.includes(S.step);
  if (id === 'start' && at('intro')) { Scena.music(SHOW.music || ''); go({ step: 'teams' }); }
  else if (id === 'rounds' && at('teams')) enter(0);
  else if (id === 'enter' && at('round')) next();
  else if (/^\d+$/.test(id)) pick(Number(id)); // клітинка поля на пульті
  else if (/^t\d+$/.test(id)) Scena.onteam(Number(id.slice(1)));
  else if (id === 'open' && at('question')) openButtons();
  else if (id === 'stopSpin' && at('spin')) { BR.timer.stop(); go({ step: 'question' }); }
  else if (id === 'nobody' && at('question', 'open')) resolve();
  else if (id === 'more' && at('question', 'open') && S.clue < total()) { const again = at('open') && S.out.length; go({ clue: S.clue + 1, out: [] }); if (again) openButtons(); }
  else if (id === 'full') go({ full: !S.full });
  else if (id === 'replay') Scena.replay();
  else if (id === 'name' && at('reply')) { BR.timer.stop(); BR.buttons.close(); Scena.hide(); go({ step: 'names' }); }
  else if (/^n\d+$/.test(id) && at('names') && !S.named.includes(+id.slice(1))) {
    const n = +id.slice(1), [word, points] = quest().list[n]; Scena.sound('ok'); BR.score(S.player, points, word); go({ named: [...S.named, n] });
    if (S.named.length === quest().list.length) resolve(S.player);
  } else if (id === 'miss' && at('names')) { Scena.sound('bad'); Scena.flash(false); go({ miss: S.miss + 1 }); if (S.miss > 2) resolve(S.player); }
  else if (id === 'yes' && at('reply')) correct();
  else if (id === 'no' && at('reply')) wrong();
  else if (id === 'bets' && at('bets')) { go({ step: 'think', bets: Object.fromEntries(BR.teams.filter(t => t.active).map(t => [t.id, Math.min(most(t), Math.max(0, Math.round(Number(values['b' + t.id]) || 0)))])) }); BR.timer.start(round().seconds || 30); }
  else if (id === 'stop' && at('think')) { BR.timer.stop(); go({ step: 'check' }); }
  else if (id === 'count' && at('check')) count(values);
  else if (id === 'back' && at('answer')) next();
  else if (id === 'nextRound' && at('pause')) enter(S.r + 1);
  else if (id === 'place' && at('final') && S.shown < BR.teams.length) { go({ shown: S.shown + 1 }); const last = S.shown === BR.teams.length; Scena.sound(last ? 'win' : 'open'); if (last) Scena.confetti(); }
  else if (id === 'awards' && at('final')) { go({ step: 'awards' }); Scena.confetti(); }
  else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, r = round(), q = r.questions[S.q], step = S.step, name = id => (teams.find(t => t.id === id) || {}).name || '';
  const main = (id, text) => [{ id, label: text, style: 'main' }], title = r.name || KINDS[r.kind][0], rule = r.rule || KINDS[r.kind][1];
  const replies = step === 'reply', field = step === 'board', live = ['question', 'open', 'reply'].includes(step), notes = {};
  if (field) notes[S.chooser] = 'Обирає питання';
  if (live) for (const id of S.pair) notes[id] = 'У дуелі';
  if (live) for (const id of S.out) notes[id] = 'Пропускає';
  if (replies) notes[S.player] = late ? 'Час вийшов' : 'Відповідає';
  if (step === 'names') notes[S.player] = `Промахів ${S.miss} з 3`;
  if (['think', 'check', 'answer'].includes(step)) for (const id in S.bets) notes[id] = 'Ставка ' + S.bets[id];
  document.getElementById('teams').hidden = ['final', 'awards'].includes(step); // напруга: рахунок відкриває п'єдестал
  Scena.teams(teams, { hot: replies || step === 'names' ? S.player : 0, pick: field ? S.chooser : 0, off: live ? teams.map(t => t.id).filter(id => !alive().includes(id) && id !== S.player) : [], notes });
  const back = q?.back || (['intro', 'teams', 'final', 'awards'].includes(step) ? '' : r.back) || SHOW.back, inside = !['intro', 'teams', 'final', 'awards'].includes(step), skin = { back, ...Object.fromEntries(['fx', 'kartky', 'rukh'].map(k => [k, q?.[k] ?? (inside ? r[k] : undefined) ?? SHOW[k]])) }, show = o => Scena.show({ ...skin, ...o });
  const boss = is('bos') && { ...r.boss, hp: S.hp, max: r.boss?.hp || Math.min(5, r.questions.length), hit: step === 'answer' && S.player ? S.done.length : 0 };

  if (step === 'intro') {
    show({ title: SHOW.title, text: SHOW.subtitle, video: SHOW.introVideo, image: SHOW.introImage, full: true });
    BR.host({ title: 'Усе готово', text: 'Натисніть, коли зал готовий.', actions: main('start', 'Почати гру') });
  } else if (step === 'teams') {
    show({ title: 'Сьогодні грають', people: teams.map(t => ({ name: t.name, color: t.color, caption: info(t.id).motto, mark: info(t.id).mark, photo: info(t.id).photo })) });
    BR.host({ title: 'Знайомство', text: 'Представте команди. Хай кожна натисне свою кнопку.', actions: main('rounds', 'До першого раунду') });
  } else if (step === 'round') {
    show({ kicker: `Раунд ${S.r + 1} з ${R.length}`, title, text: rule, image: boss ? '' : r.image, boss });
    BR.host({ title, text: rule, actions: main('enter', 'Почати раунд') });
  } else if (step === 'pause') {
    show({ kicker: 'Після раунду ' + (S.r + 1), title: SHOW.path ? SHOW.path.title || 'Шлях команд' : 'Рахунок', ...(SHOW.path ? { path: { ...SHOW.path, at: S.right, teams: teams.map(t => ({ ...t, mark: info(t.id).mark })) } } : { podium: teams }) });
    BR.host({ title: 'Раунд завершено', text: 'Далі: ' + (R[S.r + 1].name || KINDS[R[S.r + 1].kind][0]), actions: main('nextRound', 'Наступний раунд') });
  } else if (step === 'spin') {
    Scena.show({ kicker: title, title: 'Крутимо!', ...skin }, { left: wheel.el });
    BR.host({ title, text: 'Колесо крутиться, питання відкриється саме.', actions: main('stopSpin', 'Одразу до питання') });
  } else if (field) {
    const topics = [...new Set(r.questions.map(x => x.topic))];
    const cells = topics.map(t => ({ title: t, cells: r.questions.map((x, i) => ({ id: i, label: x.label ?? (x.bonus ? '?' : price(x)), done: S.done.includes(i), topic: x.topic })).filter(x => x.topic === t) }));
    show({ board: cells, cell: r.cell });
    BR.host({ title: 'Обирає: ' + name(S.chooser), text: 'Натисніть питання тут або на екрані гри.', board: cells,
      actions: teams.filter(t => t.active && t.id !== S.chooser).map(t => ({ id: 't' + t.id, label: 'Обирає ' + t.name })) });
  } else if (step === 'final') {
    const all = S.shown >= teams.length, top = Math.max(...teams.map(t => t.score)), best = teams.filter(t => t.score === top);
    show({ kicker: all ? best.length > 1 ? 'Нічия' : 'Перемога' : 'Фінал', title: all ? best.map(t => t.name).join(' та ') : 'Хто переможе?', podium: teams, shown: S.shown });
    BR.host({ title: 'Фінал', text: all ? 'Привітайте переможців.' : 'Відкривайте місця з останнього.', actions: all ? SHOW.prizes ? main('awards', 'Нагородження') : main('end', 'Завершити гру') : main('place', 'Відкрити місце') });
  } else if (step === 'awards') {
    const places = teams.map(t => ({ ...t, place: teams.filter(x => x.score > t.score).length + 1 })).filter(t => SHOW.prizes[t.place]).sort((a, b) => a.place - b.place);
    show({ title: 'Нагородження', people: places.map(t => ({ name: [].concat(SHOW.prizes[t.place]).join(' + '), caption: `${t.place} місце: ${t.name}`, color: t.color, mark: info(t.id).mark || t.place })) });
    BR.host({ title: 'Нагородження', text: 'Вручіть призи.', actions: main('end', 'Завершити гру') });
  } else {
    const answer = step === 'answer', bets = ['bets', 'think', 'check'].includes(step) || is('stavky'), wait = step === 'open' ? total() > 1 ? 0 : SHOW.pressSeconds || 20 : replies && !late ? SHOW.answerSeconds || 10 : step === 'think' ? r.seconds || 30 : 0;
    const own = answer && (q.answerImage || q.answerVideo), tiles = is('kartynka'), kicker = [title, q.topic, isNaN(spun()) ? spun() : '', bets ? 'ставки' : is('top') || q.bonus ? '' : price()].filter(Boolean).join(' · '); // медіа відповіді замінює медіа питання
    const image = own ? q.answerImage : q.image, video = own ? q.answerVideo : answer ? '' : q.video;
    // Відео й звук питання грають до відкриття кнопок, а з keep до першого натискання.
    const plays = step === 'question' || step === 'think' || step === 'open' && q.keep, all = answer ? total() : S.clue;
    if (step === 'bets') show({ kicker: title, title: q.topic || 'Останнє питання', text: 'Скільки балів ставите?' });
    else show({ kicker, title: q.text, image: image || '', video: plays || own ? video || '' : '', audio: plays ? q.audio : undefined, full: S.full, boss: boss && !image && !video ? boss : undefined,
      reveal: tiles && !own ? { open: all, of: total() } : undefined, list: is('top') ? q.list.map(([text, note], i) => ({ text, note, open: answer || S.named.includes(i) })) : is('pidkazky') ? q.clues.map((text, i) => ({ text, open: i < all })) : undefined,
      options: q.options, right: answer && q.options ? q.options.indexOf(q.answer) : -1, answer: answer && !q.options && !is('top') ? q.answer : undefined, timer: wait,
      chips: q.bonus ? [{ text: `${name(S.player)} ${q.bonus > 0 ? '+' : ''}${q.bonus}`, color: teams.find(t => t.id === S.player)?.color, ok: q.bonus > 0 }] : answer && bets ? teams.filter(t => t.id in S.bets).map(t => ({ text: `${t.name} ${S.ok.includes(t.id) ? '+' : '-'}${S.bets[t.id]}`, color: t.color, ok: S.ok.includes(t.id) })) : undefined });
    const more = total() > 1 ? [{ id: 'more', label: tiles ? 'Відкрити ще' : 'Ще підказка', style: step === 'open' ? 'main' : undefined, disabled: S.clue >= total() }] : [], last = is('bos') && S.hp <= 0 || S.done.length >= r.questions.length;
    const extra = [...((image || video) && !tiles ? [{ id: 'full', label: S.full ? 'Зменшити' : 'Медіа на весь екран' }] : []), ...((plays && (q.video || q.audio)) || own && q.answerVideo ? [{ id: 'replay', label: 'Відтворити ще раз' }] : [])];
    const players = teams.filter(t => t.active);
    BR.host({ title: kicker, answer: q.answer,
      text: { question: 'Прочитайте питання й відкрийте кнопки.', open: 'Чекаємо натискання.', reply: name(S.player) + ' відповідає.' + (late ? ' Час вийшов.' : ''), names: name(S.player) + ' називає. Відкривайте вгадані відповіді.', answer: q.bonus ? 'Сюрприз відкрито, бали нараховано.' : S.player ? name(S.player) + ' отримує бали.' : 'Відповідь на екрані.',
        bets: 'Впишіть ставки команд. Питання з’явиться після них.', think: 'Команди пишуть відповідь.', check: 'Позначте, хто відповів правильно.' }[step],
      fields: step === 'bets' ? players.map(t => ({ id: 'b' + t.id, label: `${t.name}, до ${most(t)}`, type: 'number', min: 0, max: most(t), step: 10, value: 0 })) : step === 'check' ? players.map(t => ({ id: 'k' + t.id, label: t.name + ' правильно', type: 'checkbox', value: false })) : [],
      actions: [...{ question: [...main('open', 'Відкрити кнопки'), ...more], open: [...more, { id: 'nobody', label: 'Ніхто не відповів' }],
        names: is('top') ? [...q.list.map(([text, n], i) => ({ id: 'n' + i, label: `${text} ${n}`, style: 'ok', disabled: S.named.includes(i) })), { id: 'miss', label: 'Немає такої', style: 'bad' }] : [],
        reply: is('top') ? main('name', 'Відкривати відповіді') : [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }],
        bets: main('bets', 'Ставки зроблено'), think: main('stop', 'Усі відповіли'), check: main('count', 'Порахувати'),
        answer: main('back', last ? S.r + 1 < R.length ? 'Завершити раунд' : 'До фіналу' : is('pole') ? 'Назад на поле' : 'Далі') }[step], ...(['bets', 'check'].includes(step) ? [] : extra)] });
  }
}
