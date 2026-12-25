// Етапи: таємні ставки -> тема -> торг за кількість -> 30 секунд -> рішення.
// Ризикує лише команда, яка пообіцяла найбільше прикладів.
const LOTS = [{ topic: 'Міста України' }, { topic: 'Музичні інструменти' }, { topic: 'Країни Європи' }];
const STEP = 50, TIME = 30;
Scena.theme('teatr');
let S = { step: 'intro', lot: 0, stakes: {}, player: 0, count: 0, won: null };
let note = '';
const go = change => { note = ''; Object.assign(S, change); BR.save(S); draw(); };
const players = () => BR.teams.filter(t => t.active && t.score >= STEP); // без балів грати нічим

BR.ready(saved => { if (saved) S = saved; if (S.step === 'write') S.step = 'deal'; draw(); });
BR.on('score', () => draw());
BR.on('time', () => { if (S.step === 'write') go({ step: 'judge' }); });
const error = text => { note = text; draw(); };

BR.on('action', ({ id, values }) => {
  if (id === 'start' || id === 'next') go(id === 'next' && S.lot + 1 >= LOTS.length || !players().length ? { step: 'final' } : { step: 'stakes', lot: id === 'next' ? S.lot + 1 : 0, stakes: {}, player: 0, count: 0, won: null });
  else if (id === 'lock') {
    const stakes = {};
    for (const t of players()) {
      const v = values['s' + t.id];
      if (!Number.isInteger(v) || v < STEP || v > t.score || v % STEP) return error(`${t.name}: ставка від ${STEP} до ${t.score}, кратна ${STEP}.`);
      stakes[t.id] = v;
    }
    go({ step: 'topic', stakes });
  } else if (id === 'deal') {
    if (!S.stakes[values.who]) return error('Оберіть команду, яка зробила ставку.');
    if (!Number.isInteger(values.count) || values.count < 1) return error('Вкажіть, скільки прикладів обіцяє команда.');
    go({ step: 'deal', player: values.who, count: values.count });
  } else if (id === 'write') { go({ step: 'write' }); BR.timer.start(TIME); }
  else if (id === 'stop') { BR.timer.stop(); go({ step: 'judge' }); }
  else if ((id === 'yes' || id === 'no') && S.step === 'judge') {
    const won = id === 'yes';
    BR.score(S.player, won ? S.stakes[S.player] : -S.stakes[S.player], LOTS[S.lot].topic); Scena.sound(won ? 'ok' : 'bad'); go({ step: 'result', won });
  } else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, lot = LOTS[S.lot], who = teams.find(t => t.id === S.player), stake = S.stakes[S.player];
  const notes = {}; for (const t of teams) if (S.step === 'stakes') notes[t.id] = 'Пише ставку'; else if (S.stakes[t.id] && S.step === 'topic') notes[t.id] = 'Ставку прийнято';
  Scena.teams(teams, { hot: S.step === 'final' ? 0 : S.player, notes });
  const host = (title, text, actions, extra) => BR.host({ title, text: note || text, actions, ...extra });
  if (S.step === 'intro') { Scena.show({ title: 'Аукціон знань', text: 'Обіцяйте стільки, скільки назвете' }); host('Вітаємо', '', [{ id: 'start', label: 'Почати торги', style: 'main' }]); }
  else if (S.step === 'stakes') {
    Scena.show({ kicker: 'Лот ' + (S.lot + 1), title: 'Таємні ставки', text: 'Напишіть суму на картці' }); // суми в залі не показуємо
    host('Ставки на лот ' + (S.lot + 1), 'Введіть суми з карток команд. Зал їх не бачить.', [{ id: 'lock', label: 'Зафіксувати ставки', style: 'main' }],
      { fields: players().map(t => ({ id: 's' + t.id, label: `${t.name}, має ${t.score}`, type: 'number', min: STEP, max: t.score, step: STEP, value: STEP })) });
  } else if (S.step === 'topic') {
    Scena.show({ kicker: 'Тема', title: lot.topic, text: 'Хто назве більше?' });
    host('Торг: ' + lot.topic, 'Команди по черзі збільшують кількість. Запишіть, хто пообіцяв найбільше.', [{ id: 'deal', label: 'Продано', style: 'main' }],
      { fields: [{ id: 'who', label: 'Найбільше обіцяє', type: 'select', options: teams.filter(t => S.stakes[t.id]).map(t => ({ value: t.id, label: t.name })) }, { id: 'count', label: 'Скільки прикладів', type: 'number', min: 1, max: 100, value: 5 }] });
  } else if (S.step === 'final') {
    const top = Math.max(...teams.map(t => t.score)), best = teams.filter(t => t.score === top);
    Scena.show({ kicker: best.length > 1 ? 'Нічия' : 'Переможець торгів', title: best.map(t => t.name).join(' та '), answer: top }); host('Фінал', '', [{ id: 'end', label: 'Завершити гру', style: 'main' }]);
  } else {
    Scena.show({ kicker: `${lot.topic}, на кону ${stake}`, title: `${who.name}: ${S.count}`, timer: S.step === 'write' ? TIME : 0, answer: S.step === 'result' ? (S.won ? '+' : '-') + stake : undefined });
    host(`${who.name} обіцяє ${S.count}`, { deal: 'Роздайте аркуш і запустіть час.', write: 'Команда пише.', judge: `Порахуйте приклади. Потрібно щонайменше ${S.count}.`, result: S.won ? 'Обіцянку виконано.' : 'Не вистачило прикладів.' }[S.step],
      { deal: [{ id: 'write', label: `Почати ${TIME} секунд`, style: 'main' }], write: [{ id: 'stop', label: 'Закінчили раніше' }], judge: [{ id: 'yes', label: 'Виконали', style: 'ok' }, { id: 'no', label: 'Не виконали', style: 'bad' }],
        result: [{ id: 'next', label: S.lot + 1 < LOTS.length ? 'Наступний лот' : 'До фіналу', style: 'main' }] }[S.step]);
  }
}
