// Колесо дає ціну питання. Хто помилився, у того перша інша команда може
// вкрасти бали. Після кожного раунду найслабша команда вибуває.
const SECTORS = [100, 200, 300, 150, 250, 400];
const QUESTIONS = [
  ['Яка річка тече через Київ?', 'Дніпро'], ['Скільки гравців однієї футбольної команди на полі?', '11'], ['Який метал рідкий за кімнатної температури?', 'Ртуть'],
  ['Скільки клавіш у звичайного піаніно?', '88'], ['Столиця Японії?', 'Токіо'], ['Найдовша кістка людини?', 'Стегнова'],
  ['Скільки кольорів у веселці за звичним поділом?', '7'], ['Який океан найбільший?', 'Тихий'], ['Хто написав «Кобзар»?', 'Тарас Шевченко']
];
const ROUND = 3, PRESS = 20, STEAL = 10;
Scena.theme('neon');
const wheel = Scena.wheel(SECTORS);
let S = { step: 'intro', q: 0, turn: 0, price: 0, player: 0, victim: 0, lastOut: 0 };
const go = change => { Object.assign(S, change); BR.save(S); draw(); };
const active = () => BR.teams.filter(t => t.active);
BR.ready(saved => {
  if (saved) S = saved;
  if (S.step === 'spin') S.step = 'ask';
  if (['open', 'reply'].includes(S.step)) S.step = 'ask';
  if (['stealOpen', 'stealReply'].includes(S.step)) S.step = 'steal';
  wheel.set(S.turn); draw();
});
BR.on('score', () => draw());
BR.on('time', () => { if (S.step === 'spin') go({ step: 'ask' }); });
BR.on('press', ({ team }) => { Scena.press(BR.team(team), { text: S.step === 'stealOpen' ? 'крадуть бали' : 'натиснули першими' }); go(S.step === 'stealOpen' ? { step: 'stealReply', player: team } : { step: 'reply', player: team }); });
BR.on('closed', () => { if (['open', 'stealOpen'].includes(S.step)) reveal(); });
const reveal = () => { BR.buttons.close(); Scena.hide(); go({ step: 'answer' }); };

BR.on('action', ({ id, values }) => {
  if (id === 'spin') {
    const i = Math.floor(Math.random() * SECTORS.length);
    go({ step: 'spin', price: SECTORS[i], turn: wheel.to(i, S.turn), player: 0, victim: 0 }); BR.timer.start(3.2);
  } else if (id === 'open') { go({ step: 'open' }); BR.buttons.open({ seconds: PRESS }); }
  else if (id === 'yes' && S.step === 'reply') { BR.right(S.player, S.price, 'Питання ' + (S.q + 1)); reveal(); }
  else if (id === 'no' && S.step === 'reply') { BR.wrong(S.player); go({ step: 'steal', victim: S.player, player: 0 }); }
  else if (id === 'steal') { go({ step: 'stealOpen' }); BR.buttons.open({ seconds: STEAL, teams: active().filter(t => t.id !== S.victim).map(t => t.id) }); }
  else if (id === 'yes' && S.step === 'stealReply') { BR.right(S.player, S.price, 'Вкрадено'); BR.score(S.victim, -S.price, 'Втрачено'); reveal(); }
  else if (id === 'no' && S.step === 'stealReply') { BR.wrong(S.player); reveal(); }
  else if (id === 'nobody') reveal();
  else if (id === 'next') {
    const q = S.q + 1, roundEnd = q % ROUND === 0 && active().length > 2;
    go({ q, player: 0, victim: 0, step: roundEnd ? 'cut' : q >= QUESTIONS.length ? 'final' : 'wheel' });
  } else if (id === 'cut' && active().some(t => t.id === values.who)) {
    BR.active(values.who, false); go({ step: 'cutDone', lastOut: values.who });
  } else if (id === 'go') go({ step: S.q >= QUESTIONS.length ? 'final' : 'wheel' });
  else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, plain = id => (teams.find(t => t.id === id) || {}).name || '';
  const [text, answer] = QUESTIONS[S.q] || ['', ''];
  const notes = { [S.victim]: 'Можуть обікрасти', [S.player]: 'Відповідає' }; for (const t of teams) if (!t.active) notes[t.id] = 'Вибули';
  Scena.teams(teams, { hot: S.player, notes });
  const show = o => Scena.show(o, { left: wheel.el }), main = (id, label) => [{ id, label, style: 'main' }];
  const verdict = [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }];
  if (S.step === 'intro' || S.step === 'wheel') { show({ title: S.step === 'intro' ? 'Колесо і крадіжка' : 'Питання ' + (S.q + 1) }); BR.host({ title: 'Питання ' + (S.q + 1), actions: main('spin', 'Крутити колесо') }); }
  else if (S.step === 'spin') { show({ title: 'Крутимо!' }); BR.host({ title: 'Колесо крутиться', text: 'За три секунди відкриється питання.', actions: [{ id: 'wait', label: 'Зачекайте', disabled: true }] }); }
  else if (S.step === 'cut') {
    const low = Math.min(...active().map(t => t.score)), weak = active().filter(t => t.score === low);
    show({ kicker: 'Кінець раунду', title: 'Хто вибуває?' });
    BR.host({ title: 'Вибуває найслабша команда', text: weak.length > 1 ? 'Порівну балів. Проведіть жеребкування й оберіть.' : 'Найменше балів має ' + weak[0].name + '.', fields: [{ id: 'who', label: 'Вибуває', type: 'select', options: weak.map(t => ({ value: t.id, label: t.name })) }], actions: [{ id: 'cut', label: 'Оголосити', style: 'bad' }] });
  } else if (S.step === 'cutDone') { show({ kicker: 'Прощаємось', title: plain(S.lastOut) }); BR.host({ title: plain(S.lastOut) + ' вибуває', actions: main('go', 'Далі') }); }
  else if (S.step === 'final') {
    const top = Math.max(...active().map(t => t.score)), best = active().filter(t => t.score === top);
    Scena.show({ kicker: best.length > 1 ? 'Нічия' : 'Перемога', title: best.map(t => t.name).join(' та '), podium: active() }); BR.host({ title: 'Фінал', actions: main('end', 'Завершити гру') });
  } else {
    const wait = { open: PRESS, stealOpen: STEAL }[S.step];
    show({ kicker: (S.step.startsWith('steal') ? 'Крадіжка: ' : 'На кону ') + S.price, title: text, answer: S.step === 'answer' ? answer : undefined, timer: wait });
    BR.host({ title: 'Питання на ' + S.price, answer,
      text: { ask: 'Прочитайте питання.', open: 'Чекаємо натискання.', reply: plain(S.player) + ' відповідає.', steal: 'Помилка! Інші можуть вкрасти бали.', stealOpen: 'Хто краде?', stealReply: plain(S.player) + ' краде.', answer: 'Відповідь на екрані.' }[S.step],
      actions: { ask: main('open', 'Відкрити кнопки'), open: [{ id: 'nobody', label: 'Ніхто не відповів' }], reply: verdict, steal: [{ id: 'steal', label: 'Дозволити крадіжку', style: 'main' }, { id: 'nobody', label: 'Без крадіжки' }], stealOpen: [{ id: 'nobody', label: 'Ніхто не ризикнув' }], stealReply: verdict, answer: main('next', 'Далі') }[S.step] });
  }
}
