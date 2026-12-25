// Три раунди з різними правилами. Кожен раунд описаний даними, логіка нижче.
const ROUNDS = [
  { kind: 'steps', name: 'Що сховано?', image: 'media/lito.svg', of: 12, price: 300, drop: 20, question: 'Що на картинці?', answer: 'Соняшник' },
  { kind: 'steps', name: 'Чотири підказки', price: 400, drop: 100, question: 'Про яке місто мова?', answer: 'Львів',
    clues: ['Назва пов\'язана з твариною', 'Тут є вулиця Вірменська', 'Його ратуша стоїть на площі Ринок', 'Засноване за короля Данила, назване на честь його сина'] },
  { kind: 'top', name: 'Топ відповідей', question: 'Що беруть із собою на пікнік?', list: [['Їжу', 40], ['Воду', 25], ['Покривало', 15], ['М\'яч', 12], ['Музику', 8]] }
];
Scena.theme('auto'); // узимку сніг, восени листя: та сама сцена, що й у залі BrainRing
let S = { r: -1, step: 'intro', open: 0, out: [], player: 0, shown: [], miss: 0 };
const go = change => { Object.assign(S, change); BR.save(S); draw(); };
const alive = () => BR.teams.filter(t => t.active && !S.out.includes(t.id)).map(t => t.id);
const price = () => Math.max(ROUNDS[S.r].price - ROUNDS[S.r].drop * (S.open - 1), ROUNDS[S.r].drop);
const listen = () => { if (!alive().length) return finish(); go({ step: 'open', player: 0 }); BR.buttons.open({ teams: alive() }); }; // без ліміту часу
const finish = () => { BR.buttons.close(); Scena.hide(); go({ step: 'done' }); };

BR.ready(saved => { if (saved) S = saved; if (['open', 'reply'].includes(S.step)) S.step = 'ready'; draw(); });
BR.on('score', () => draw());
BR.on('press', ({ team }) => { Scena.press(BR.team(team)); go({ step: 'reply', player: team }); });

BR.on('action', ({ id }) => {
  const r = ROUNDS[S.r];
  if (id === 'next') {
    if (S.r + 1 >= ROUNDS.length) { go({ step: 'final' }); Scena.sound('win'); return Scena.confetti(); }
    go({ r: S.r + 1, step: 'name', open: 1, out: [], player: 0, shown: [], miss: 0 });
  } else if (id === 'begin') { go({ step: 'ready' }); Scena.countdown(3); }
  else if (id === 'listen') listen();
  else if (id === 'more' && S.open < (r.of || r.clues.length)) go({ open: S.open + 1 }); // кнопки команд лишаються відкритими
  else if (id === 'yes' && S.step === 'reply') { Scena.sound('ok'); BR.right(S.player, price(), r.name); finish(); }
  else if (id === 'no' && S.step === 'reply') { Scena.sound('bad'); BR.wrong(S.player); S.out.push(S.player); listen(); }
  else if (id === 'play' && S.step === 'reply') { BR.buttons.close(); Scena.hide(); go({ step: 'top' }); }
  else if (/^a\d$/.test(id) && S.step === 'top') {
    const i = Number(id[1]); if (S.shown.includes(i)) return;
    Scena.sound('ok'); BR.score(S.player, r.list[i][1], r.list[i][0]);
    go({ shown: [...S.shown, i], step: S.shown.length + 1 === r.list.length ? 'done' : 'top' });
  } else if (id === 'miss' && S.step === 'top') { Scena.sound('bad'); go({ miss: S.miss + 1, step: S.miss + 1 >= 3 ? 'done' : 'top' }); }
  else if (id === 'giveup') finish();
  else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, r = ROUNDS[S.r], who = (teams.find(t => t.id === S.player) || {}).name || '', done = S.step === 'done';
  const main = (id, label) => ({ id, label, style: 'main' }), notes = {};
  for (const id of S.out) notes[id] = 'Уже відповідали';
  if (S.player) notes[S.player] = done || S.step === 'final' ? '' : S.step === 'top' ? 'Грають, промахів ' + S.miss + ' з 3' : 'Відповідають';
  Scena.teams(teams, { hot: done || S.step === 'final' ? 0 : S.player, off: done || S.step === 'final' ? [] : S.out, notes });
  if (S.step === 'intro') { Scena.show({ title: 'Велика гра', text: 'Три раунди, три різні правила' }); return BR.host({ title: 'Усе готово', actions: [main('next', 'Перший раунд')] }); }
  if (S.step === 'final') { Scena.show({ kicker: 'Підсумок', title: 'Дякуємо за гру!', podium: teams }); return BR.host({ title: 'Фінал', actions: [main('end', 'Завершити гру')] }); }
  if (S.step === 'name') { Scena.show({ kicker: 'Раунд ' + (S.r + 1), title: r.name }); return BR.host({ title: r.name, text: 'Поясніть правила раунду.', actions: [main('begin', 'Почати')] }); }
  const next = [main('next', S.r + 1 < ROUNDS.length ? 'Наступний раунд' : 'До фіналу')];
  if (r.kind === 'top') {
    Scena.show({ kicker: r.name, title: r.question, size: 5, list: r.list.map(([text, note], i) => ({ text, note, open: done || S.shown.includes(i) })) });
    return BR.host({ title: r.question, text: { ready: 'Прочитайте питання. Хто натисне першим, той грає.', open: 'Чекаємо натискання.', reply: who + ' грають раунд.', top: `${who}. Відкривайте названі відповіді. Промахів ${S.miss} з 3.`, done: 'Раунд завершено.' }[S.step],
      actions: { ready: [main('listen', 'Відкрити кнопки')], open: [{ id: 'giveup', label: 'Ніхто не натиснув' }], reply: [main('play', 'Почати відповіді')],
        top: [...r.list.map(([text, n], i) => ({ id: 'a' + i, label: `${text} ${n}`, style: 'ok', disabled: S.shown.includes(i) })), { id: 'miss', label: 'Немає такої', style: 'bad' }], done: next }[S.step] });
  }
  const total = r.of || r.clues.length, open = done ? total : S.open;
  Scena.show({ kicker: `${r.name} ${done ? '' : 'Зараз ' + price()}`, title: r.question, answer: done ? r.answer : undefined, ...(r.image ? { image: r.image, reveal: { open, of: total } } : { size: 5, list: r.clues.map((text, i) => ({ text, note: '', open: i < open })) }) });
  const more = { id: 'more', label: 'Відкрити ще', disabled: S.open >= total };
  BR.host({ title: `${r.name}: ${price()} балів`, answer: r.answer, text: { ready: 'Прочитайте питання й відкрийте кнопки.', open: 'Відкривайте далі, доки хтось не натисне.', reply: who + ' відповідають.', done: 'Відповідь на екрані.' }[S.step],
    actions: { ready: [main('listen', 'Відкрити кнопки')], open: [{ ...more, style: 'main' }, { id: 'giveup', label: 'Показати відповідь' }], reply: [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }], done: next }[S.step] });
}
