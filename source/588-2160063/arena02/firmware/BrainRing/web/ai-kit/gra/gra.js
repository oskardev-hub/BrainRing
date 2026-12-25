// Хід гри: команда обирає питання, лампа ловить першого, ведучий судить.
let S = { step: 'intro', done: [], q: -1, out: [], chooser: 1, player: 0, full: false }; // усе, що відновлюється
let late = false; // час на відповідь вийшов

const go = change => { Object.assign(S, change); BR.save(S); draw(); };
const alive = () => BR.teams.filter(t => t.active && !S.out.includes(t.id)).map(t => t.id);

function openButtons() {
  if (!alive().length) return resolve();
  go({ step: 'open', player: 0, full: false }); Scena.sound('open');
  BR.buttons.open({ seconds: SHOW.pressSeconds, teams: alive() });
}
function resolve(winner) { // показати відповідь
  BR.timer.stop(); BR.buttons.close(); Scena.hide();
  go({ step: 'answer', done: [...S.done, S.q], player: winner || 0, full: false });
}
function board() { // нове поле: хто обирає, вирішує жереб або остання правильна відповідь
  const ids = BR.teams.filter(t => t.active).map(t => t.id), lot = SHOW.chooser !== 'winner' || !S.player;
  go({ step: 'board', q: -1, out: [], player: 0, chooser: lot ? ids[Math.floor(Math.random() * ids.length)] : S.player });
  if (lot) Scena.lot(ids);
}
// Питання обрано: підсвітка гасне, далі світиться лише команда, що натиснула кнопку.
function pick(i) { if (S.step === 'board' && QUESTIONS[i] && !S.done.includes(i)) { Scena.music(''); go({ step: 'question', q: i, out: [], player: 0 }); } }

Scena.theme(SHOW.theme);
Scena.photos(Object.fromEntries(Object.entries(SHOW.press).filter(([, m]) => m.photo).map(([id, m]) => [id, m.photo])));
Scena.onpick = id => pick(Number(id));
Scena.onteam = id => { if (S.step === 'board' && BR.team(id)?.active) go({ chooser: id }); }; // ведучий сам вказує, хто обирає

BR.ready(saved => {
  if (saved) S = saved;
  // Кнопки й відлік після перезапуску закриті: повертаємось до питання.
  if (S.step === 'open' || S.step === 'reply') S.step = 'question';
  draw();
});
BR.on('press', ({ team }) => {
  late = false; Scena.press(BR.team(team), SHOW.press[team]);
  go({ step: 'reply', player: team }); BR.timer.start(SHOW.answerSeconds);
});
BR.on('closed', () => { if (S.step === 'open') resolve(); });
BR.on('time', () => { late = true; Scena.sound('bad'); draw(); });
BR.on('falseStart', ({ team }) => {
  if (S.step === 'question' && !S.out.includes(team)) { Scena.sound('bad'); go({ out: [...S.out, team] }); }
});
BR.on('score', () => draw());

BR.on('action', ({ id }) => {
  const q = QUESTIONS[S.q];
  if (id === 'start') { Scena.music(SHOW.music); board(); }
  else if (/^\d+$/.test(id)) pick(Number(id)); // клітинка поля на пульті
  else if (/^t\d+$/.test(id)) Scena.onteam(Number(id.slice(1)));
  else if (id === 'open') openButtons();
  else if (id === 'nobody') resolve();
  else if (id === 'full') go({ full: !S.full });
  else if (id === 'replay') Scena.replay();
  else if (id === 'yes' && S.step === 'reply') { Scena.sound('ok'); Scena.flash(true); BR.right(S.player, q.price, q.topic + ' за ' + q.price); resolve(S.player); }
  else if (id === 'no' && S.step === 'reply') { Scena.sound('bad'); Scena.flash(false); BR.wrong(S.player); BR.timer.stop(); S.out.push(S.player); openButtons(); }
  else if (id === 'back') {
    if (S.done.length < QUESTIONS.length) { Scena.music(SHOW.music); board(); }
    else { go({ step: 'final', q: -1 }); Scena.sound('win'); Scena.confetti(); }
  } else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, q = QUESTIONS[S.q], name = id => (teams.find(t => t.id === id) || {}).name || '';
  const replies = S.step === 'reply', field = S.step === 'board', notes = {};
  if (field) notes[S.chooser] = 'Обирає питання';
  if (S.q >= 0 && S.step !== 'answer') for (const id of S.out) notes[id] = 'Пропускає';
  if (replies) notes[S.player] = late ? 'Час вийшов' : 'Відповідає';
  Scena.teams(teams, { hot: replies ? S.player : 0, pick: field ? S.chooser : 0, off: S.q >= 0 && S.step !== 'answer' ? S.out : [], notes });

  if (S.step === 'intro') {
    Scena.show({ title: SHOW.title, text: SHOW.subtitle, video: SHOW.introVideo, image: SHOW.introImage, full: true });
    BR.host({ title: 'Усе готово', text: 'Представте команди й починайте.', actions: [{ id: 'start', label: 'Почати гру', style: 'main' }] });
  } else if (field) {
    const topics = [...new Set(QUESTIONS.map(x => x.topic))];
    const cells = topics.map(t => ({ title: t, cells: QUESTIONS.map((x, i) => ({ id: i, label: x.price, done: S.done.includes(i), topic: x.topic })).filter(x => x.topic === t) }));
    Scena.show({ board: cells });
    BR.host({ title: 'Обирає: ' + name(S.chooser), text: 'Натисніть питання тут або на екрані гри.', board: cells,
      actions: teams.filter(t => t.active && t.id !== S.chooser).map(t => ({ id: 't' + t.id, label: 'Обирає ' + t.name })) });
  } else if (S.step === 'final') {
    const top = Math.max(...teams.map(t => t.score)), best = teams.filter(t => t.score === top);
    Scena.show({ kicker: best.length > 1 ? 'Нічия' : 'Перемога', title: best.map(t => t.name).join(' та '), podium: teams });
    BR.host({ title: 'Фінал', text: 'Рахунок ще можна виправити.', actions: [{ id: 'end', label: 'Завершити гру', style: 'main' }] });
  } else {
    const answer = S.step === 'answer', wait = S.step === 'open' ? SHOW.pressSeconds : replies && !late ? SHOW.answerSeconds : 0;
    const own = answer && (q.answerImage || q.answerVideo); // медіа відповіді замінює медіа питання
    const image = own ? q.answerImage : q.image, video = own ? q.answerVideo : answer ? '' : q.video;
    // Відео й звук питання грають до відкриття кнопок, а з keep до першого натискання.
    const plays = S.step === 'question' || S.step === 'open' && q.keep;
    Scena.show({ kicker: q.topic + ' за ' + q.price, title: q.text, image: image || '', video: plays || own ? video || '' : '', audio: plays ? q.audio : undefined, full: S.full,
      options: q.options, right: answer && q.options ? q.options.indexOf(q.answer) : -1, answer: answer && !q.options ? q.answer : undefined, timer: wait });
    const extra = [...(image || video ? [{ id: 'full', label: S.full ? 'Зменшити' : 'Медіа на весь екран' }] : []), ...((plays && (q.video || q.audio)) || own && q.answerVideo ? [{ id: 'replay', label: 'Відтворити ще раз' }] : [])];
    BR.host({ title: q.topic + ' за ' + q.price, answer: q.answer,
      text: { question: 'Прочитайте питання й відкрийте кнопки.', open: 'Чекаємо натискання.', reply: name(S.player) + ' відповідає.' + (late ? ' Час вийшов.' : ''), answer: S.player ? name(S.player) + ': правильно!' : 'Ніхто не відповів правильно.' }[S.step],
      actions: [...{ question: [{ id: 'open', label: 'Відкрити кнопки', style: 'main' }], open: [{ id: 'nobody', label: 'Ніхто не відповів' }],
        reply: [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }],
        answer: [{ id: 'back', label: S.done.length === QUESTIONS.length ? 'До фіналу' : 'Назад на поле', style: 'main' }] }[S.step], ...extra] });
  }
}
