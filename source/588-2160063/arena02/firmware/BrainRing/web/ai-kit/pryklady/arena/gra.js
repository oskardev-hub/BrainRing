// Представлення команд, кубики за перший хід, магазин карток, три види питань,
// фінал по одному місцю й нагородження.
const TEAMS = { // додай photo, video, members: [{ name, photo }]
  1: { captain: 'Оля', motto: 'Світимо першими' }, 2: { captain: 'Марко', motto: 'Тихо, але влучно' }, 3: { captain: 'Іра', motto: 'Гаряче!' }, 4: { captain: 'Денис', motto: 'Не здаємось' }
};
const CARDS = [
  { id: 'x2', title: 'Подвоєння', effect: 'multiplier', value: 2, cost: 100, limit: 1 },
  { id: 'shield', title: 'Щит', effect: 'shield', cost: 50, limit: 2 },
  { id: 'again', title: 'Друга спроба', effect: 'extraAttempt', cost: 50, limit: 1, grant: 1 },
  { id: 'block', title: 'Тиша суперникові', effect: 'block', target: 'chosen', questions: 2, cost: 150, limit: 1 },
  { id: 'mentor', title: 'Порада наставника', effect: 'consult', value: 30, grant: 1 }
];
const QUESTIONS = [
  { kind: 'buttons', text: 'Який птах не літає, але чудово плаває?', answer: 'Пінгвін', price: 200, wrong: 100 },
  { kind: 'number', text: 'Скільки днів у високосному році?', target: 366, awards: [300, 200, 100], seconds: 30 },
  { kind: 'written', text: 'Напишіть столицю Італії', answer: 'Рим', price: 100, seconds: 30 },
  { kind: 'buttons', text: 'Скільки планет у Сонячній системі?', answer: '8', price: 300, wrong: 150 }
];
const PRIZES = [{ name: 'Кубок гри', caption: '1 місце', mark: '1' }, { name: 'Солодкий подарунок', caption: '2 місце', mark: '2' }, { name: 'Наліпки', caption: '3 місце', mark: '3' }];
Scena.theme('auto');
let S = { step: 'intro', i: 0, q: 0, out: [], player: 0, dice: {}, cards: {}, chips: [], shown: 0 }, note = '', cards = Pravyla.cards(CARDS, S.cards);
const go = change => { note = ''; Object.assign(S, change); BR.save(S); draw(); };
const say = text => { note = text; BR.save(S); draw(); };
const can = () => BR.teams.filter(t => t.active && !S.out.includes(t.id) && !cards.blocked(t.id)).map(t => t.id);
const open = () => can().length ? (go({ step: 'open', player: 0 }), BR.buttons.open({ seconds: 20, teams: can() })) : finish();
const finish = () => { BR.timer.stop(); BR.buttons.close(); Scena.hide(); cards.next(); go({ step: 'done', player: 0 }); };

BR.ready(saved => { if (saved) S = saved; cards = Pravyla.cards(CARDS, S.cards); if (['open', 'reply', 'write'].includes(S.step)) S.step = 'ask'; draw(); });
BR.on('score', () => draw());
BR.on('press', ({ team }) => { Scena.press(BR.team(team), { text: TEAMS[team]?.motto, photo: TEAMS[team]?.photo }); go({ step: 'reply', player: team }); BR.timer.start(15); });
BR.on('closed', () => { if (S.step === 'open') finish(); });
BR.on('time', () => { if (S.step === 'write') go({ step: 'check' }); else { Scena.sound('bad'); say('Час вийшов.'); } });

BR.on('action', ({ id, values }) => {
  const q = QUESTIONS[S.q], teams = BR.teams, card = CARDS.find(c => c.id === values.card);
  if (id === 'teams') go({ step: 'team', i: 0 });
  else if (id === 'nextTeam') go(S.i + 1 < teams.length ? { i: S.i + 1 } : { step: 'dice' });
  else if (id === 'roll') { // більша сума починає; при рівності кидають ще раз лише лідери
    const top = Math.max(0, ...Object.values(S.dice).map(d => d[0] + d[1])), again = Object.keys(S.dice).filter(k => S.dice[k][0] + S.dice[k][1] === top), dice = {};
    for (const t of teams) if (!again.length || again.includes(String(t.id))) dice[t.id] = [1, 2].map(() => 1 + Math.floor(Math.random() * 6));
    Scena.sound('open'); go({ dice });
  } else if (id === 'shop') go({ step: 'shop' });
  else if (id === 'buy') { const no = cards.buy(values.who, card.id, BR.team(values.who).score); if (!no) BR.score(values.who, -card.cost, card.title); say(no || 'Куплено: ' + card.title); }
  else if (id === 'use') { const no = cards.use(values.who, card.id, values.target); if (!no && card.effect === 'consult') BR.timer.start(card.value); say(no || `${BR.team(values.who).name}: «${card.title}» діє`); }
  else if (id === 'ask') go({ step: 'ask', out: [], chips: [] });
  else if (id === 'open') open();
  else if (id === 'plus') BR.timer.add(10);
  else if (id === 'yes' && S.step === 'reply') { Scena.sound('ok'); Scena.flash(true); BR.right(S.player, cards.award(S.player, q.price), q.text); finish(); }
  else if (id === 'no' && S.step === 'reply') {
    Scena.sound('bad'); Scena.flash(false); BR.timer.stop(); BR.wrong(S.player, -cards.award(S.player, -q.wrong), q.text);
    if (!cards.again(S.player)) S.out.push(S.player); open();
  } else if (id === 'nobody') finish();
  else if (id === 'write') { go({ step: 'write' }); BR.timer.start(q.seconds); }
  else if (id === 'stop') { BR.timer.stop(); go({ step: 'check' }); }
  else if (id === 'count' && S.step === 'check') {
    const mine = teams.filter(t => can().includes(t.id)), chips = [];
    const list = q.kind === 'number' ? Pravyla.closest(q.target, Object.fromEntries(mine.map(t => [t.id, values['t' + t.id]])), q.awards) : mine.map(t => ({ team: t.id, value: '', points: values['t' + t.id] ? q.price : 0 }));
    for (const x of list) { const points = cards.award(x.team, x.points), t = BR.team(x.team); if (points) BR.score(x.team, points, q.text); chips.push({ text: `${t.name} ${x.value}`, color: t.color, ok: points > 0 }); }
    Scena.sound('ok'); S.chips = chips; finish();
  } else if (id === 'next') go(S.q + 1 < QUESTIONS.length ? { step: 'shop', q: S.q + 1, out: [], chips: [] } : { step: 'final', shown: 0 });
  else if (id === 'place') { const shown = S.shown + 1; go({ shown }); Scena.sound(shown === teams.length ? 'win' : 'open'); if (shown === teams.length) Scena.confetti(); }
  else if (id === 'prizes') go({ step: 'prizes' });
  else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, q = QUESTIONS[S.q], main = (id, label) => ({ id, label, style: 'main' }), name = id => (teams.find(t => t.id === id) || {}).name || '', notes = {};
  for (const t of teams) notes[t.id] = S.player === t.id ? 'Відповідають' : cards.blocked(t.id) ? 'Мовчать' : cards.active(t.id).join(', ');
  const playing = !['final', 'prizes'].includes(S.step); // у фіналі рахунок ховаємо до останнього місця
  document.getElementById('teams').hidden = !playing;
  Scena.teams(teams, { hot: S.player, off: teams.filter(t => cards.blocked(t.id) || S.out.includes(t.id)).map(t => t.id), notes });
  const host = (title, text, actions, more) => BR.host({ title, text: note || text, actions, ...more });
  const timed = { open: 20, reply: 15, write: q.seconds }[S.step];
  if (S.step === 'intro') { Scena.show({ title: 'Арена з картками', people: teams.map(t => ({ name: t.name, color: t.color, photo: TEAMS[t.id]?.photo })) }); host('Усе готово', 'Команди вже на екрані.', [main('teams', 'Представити команди')]); }
  else if (S.step === 'team') {
    const t = teams[S.i], x = TEAMS[t.id] || {};
    Scena.show({ kicker: 'Знайомтеся', title: t.name, text: x.motto, image: x.photo, video: x.video, people: [{ name: x.captain || t.name, caption: 'Капітан', color: t.color }, ...(x.members || []).map(m => ({ ...m, color: t.color }))] });
    host(t.name, 'Представте команду.', [main('nextTeam', S.i + 1 < teams.length ? 'Наступна команда' : 'До кубиків')]);
  } else if (S.step === 'dice') {
    const sum = id => S.dice[id] ? S.dice[id][0] + S.dice[id][1] : 0, top = Math.max(...teams.map(t => sum(t.id))), best = teams.filter(t => top && sum(t.id) === top);
    Scena.show({ kicker: 'Хто починає?', title: !top ? 'Кидаємо кубики' : best.length > 1 ? 'Нічия!' : best[0].name, dice: best.length === 1 ? S.dice[best[0].id] : undefined, chips: teams.filter(t => sum(t.id)).map(t => ({ text: `${t.name}: ${sum(t.id)}`, color: t.color })) });
    host('Кубики', best.length > 1 ? 'Лідери кидають ще раз.' : top ? 'Починають ' + best[0].name + '.' : 'Кожна команда кидає два кубики.', best.length === 1 ? [main('shop', 'До магазину')] : [main('roll', 'Кинути')]);
  } else if (S.step === 'shop') {
    Scena.show({ kicker: 'Перед питанням ' + (S.q + 1), title: 'Магазин карток', size: 6, list: CARDS.filter(c => c.cost).map(c => ({ text: c.title, note: c.cost, open: true })) });
    const pick = (id, label, list) => ({ id, label, type: 'select', options: list });
    host('Картки', 'Картка діє на наступне питання.', [main('ask', 'Далі до питання'), { id: 'buy', label: 'Купити' }, { id: 'use', label: 'Використати' }], { fields: [
      pick('who', 'Команда', teams.map(t => ({ value: t.id, label: `${t.name}: ${CARDS.filter(c => cards.has(t.id, c.id)).map(c => c.title).join(', ') || 'без карток'}` }))),
      pick('card', 'Картка', CARDS.map(c => ({ value: c.id, label: c.title + (c.cost ? ', ' + c.cost : ', не продається') }))), pick('target', 'Проти кого', [{ value: 0, label: 'Ні' }, ...teams.map(t => ({ value: t.id, label: t.name }))])] });
  } else if (S.step === 'final') {
    Scena.show({ title: 'Фінал', podium: teams, shown: S.shown });
    host('Фінал', 'Відкривайте місця з останнього.', S.shown < teams.length ? [main('place', 'Відкрити місце')] : [main('prizes', 'Нагородження')]);
  } else if (S.step === 'prizes') { Scena.show({ kicker: 'Нагородження', title: name(Pravyla.places(teams)[0].team), people: PRIZES }); host('Нагородження', 'Вручіть призи.', [main('end', 'Завершити гру')]); }
  else {
    const done = S.step === 'done', number = q.kind === 'number', mine = teams.filter(t => can().includes(t.id));
    Scena.show({ kicker: { buttons: 'Хто перший?', number: 'Найближче число', written: 'Пишуть усі' }[q.kind], title: q.text, answer: done ? q.target ?? q.answer : undefined, chips: done && S.chips.length ? S.chips : undefined, timer: timed });
    host('Питання ' + (S.q + 1), { ask: 'Прочитайте питання.', open: 'Чекаємо натискання.', reply: name(S.player) + ' відповідають.', write: 'Команди пишуть.', check: number ? 'Введіть числа команд. Порожнє: не відповіли.' : 'Позначте, хто правий.', done: 'Відповідь на екрані.' }[S.step],
      { ask: [q.kind === 'buttons' ? main('open', 'Відкрити кнопки') : main('write', 'Почати час')], open: [{ id: 'nobody', label: 'Ніхто не відповів' }],
        reply: [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }, { id: 'plus', label: '+10 секунд' }], write: [main('stop', 'Усі здали'), { id: 'plus', label: '+10 секунд' }],
        check: [main('count', 'Порахувати')], done: [main('next', S.q + 1 < QUESTIONS.length ? 'Далі' : 'До фіналу')] }[S.step],
      { answer: q.target ?? q.answer, fields: S.step === 'check' ? mine.map(t => ({ id: 't' + t.id, label: t.name, type: number ? 'number' : 'checkbox' })) : [] });
  }
}
