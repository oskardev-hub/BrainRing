// Гра-основа: команда обирає питання, лампа ловить першого, ведучий судить.
const esc = s => String(s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const scene = document.getElementById('scene'), footer = document.getElementById('teams');
const PRESS = 20, ANSWER = 10;

// Усе, що треба відновити після перезапуску, лежить у S.
let S = { step: 'intro', done: [], q: -1, out: [], chooser: 1, player: 0 };
let late = false; // час на відповідь вийшов

const go = change => { Object.assign(S, change); BR.save(S); draw(); };
const alive = () => BR.teams.filter(t => t.active && !S.out.includes(t.id)).map(t => t.id);

function openButtons() {
  if (!alive().length) return resolve();
  go({ step: 'open', player: 0 });
  BR.buttons.open({ seconds: PRESS, teams: alive() });
}
function resolve(winner) { // показати відповідь, winner обирає наступне питання
  BR.timer.stop(); BR.buttons.close();
  go({ step: 'answer', done: [...S.done, S.q], player: winner || 0, chooser: winner || S.chooser });
}

BR.ready(saved => {
  if (saved) S = saved;
  // Кнопки й відлік після перезапуску закриті: повертаємось до питання.
  if (S.step === 'open' || S.step === 'reply') S.step = 'question';
  draw();
});
BR.on('press', ({ team }) => { late = false; go({ step: 'reply', player: team }); BR.timer.start(ANSWER); });
BR.on('closed', () => { if (S.step === 'open') resolve(); });
BR.on('time', () => { late = true; draw(); });
BR.on('falseStart', ({ team }) => {
  if (S.step === 'question' && !S.out.includes(team)) go({ out: [...S.out, team] });
});
BR.on('score', () => draw());
BR.on('pause', () => document.body.classList.add('paused'));
BR.on('resume', () => document.body.classList.remove('paused'));

BR.on('action', ({ id }) => {
  const q = QUESTIONS[S.q];
  if (id === 'start') go({ step: 'board' });
  else if (id.startsWith('q') && S.step === 'board') go({ step: 'question', q: Number(id.slice(1)), out: [], player: 0 });
  else if (id === 'open') openButtons();
  else if (id === 'nobody') resolve();
  else if (id === 'yes' && S.step === 'reply') { BR.score(S.player, q.price, q.topic + ' за ' + q.price); resolve(S.player); }
  else if (id === 'no' && S.step === 'reply') { BR.timer.stop(); S.out.push(S.player); openButtons(); }
  else if (id === 'back') go(S.done.length === QUESTIONS.length ? { step: 'final', q: -1 } : { step: 'board', q: -1, out: [] });
  else if (id === 'end') BR.finish();
});

function draw() {
  const teams = BR.teams, q = QUESTIONS[S.q], name = id => (teams.find(t => t.id === id) || {}).name || '';
  footer.innerHTML = teams.map(t => {
    const picks = S.step === 'board' && S.chooser === t.id, replies = S.step === 'reply' && S.player === t.id, off = !t.active || S.q >= 0 && S.step !== 'answer' && S.out.includes(t.id);
    return `<div style="--c:${t.color}" class="${picks || replies ? 'hot' : off ? 'off' : ''}"><span>${esc(t.name)}</span><em>${t.score}</em><small>${replies ? 'Відповідає' : picks ? 'Обирає' : off ? 'Пропускає' : ''}</small></div>`;
  }).join('');

  if (S.step === 'intro') {
    scene.innerHTML = '<h1>Поле запитань</h1>';
    BR.host({ title: 'Усе готово', text: 'Представте команди й починайте.', actions: [{ id: 'start', label: 'Почати гру', style: 'main' }] });
  } else if (S.step === 'board') {
    const topics = [...new Set(QUESTIONS.map(x => x.topic))], prices = [...new Set(QUESTIONS.map(x => x.price))];
    const cell = (t, p) => QUESTIONS.findIndex(x => x.topic === t && x.price === p);
    scene.innerHTML = `<div class="board" style="grid-template-columns:repeat(${topics.length},1fr)">` + topics.map(t => `<b>${esc(t)}</b>`).join('') +
      prices.map(p => topics.map(t => `<span class="${S.done.includes(cell(t, p)) ? 'done' : ''}">${p}</span>`).join('')).join('') + '</div>';
    BR.host({ title: 'Обирає: ' + name(S.chooser), actions: QUESTIONS.map((x, i) => ({ id: 'q' + i, label: x.topic + ' ' + x.price, disabled: S.done.includes(i) })) });
  } else if (S.step === 'final') {
    const top = Math.max(...teams.map(t => t.score)), best = teams.filter(t => t.score === top).map(t => esc(t.name));
    scene.innerHTML = `<div class="center"><p>${best.length > 1 ? 'Нічия' : 'Перемога'}</p><h1 class="gold">${best.join(' та ')}</h1></div>`;
    BR.host({ title: 'Фінал', text: 'Рахунок ще можна виправити.', actions: [{ id: 'end', label: 'Завершити гру', style: 'main' }] });
  } else {
    const wait = S.step === 'open' ? PRESS : S.step === 'reply' && !late ? ANSWER : 0;
    scene.innerHTML = `<div class="center"><p>${esc(q.topic)} за ${q.price}</p><h1 class="${q.text.length > 70 ? 'long' : ''}">${esc(q.text)}</h1>` +
      (q.image ? `<img src="${esc(q.image)}" alt="">` : '') + (S.step === 'answer' ? `<h1 class="gold">${esc(q.answer)}</h1>` : wait ? `<div class="bar"><i style="animation-duration:${wait}s"></i></div>` : '') + '</div>';
    BR.host({ title: q.topic + ' за ' + q.price, answer: q.answer,
      text: { question: 'Прочитайте питання й відкрийте кнопки.', open: 'Чекаємо натискання.', reply: name(S.player) + ' відповідає.' + (late ? ' Час вийшов.' : ''), answer: S.player ? name(S.player) + ': правильно!' : 'Ніхто не відповів правильно.' }[S.step],
      actions: { question: [{ id: 'open', label: 'Відкрити кнопки', style: 'main' }], open: [{ id: 'nobody', label: 'Ніхто не відповів' }],
        reply: [{ id: 'yes', label: 'Правильно', style: 'ok' }, { id: 'no', label: 'Неправильно', style: 'bad' }],
        answer: [{ id: 'back', label: S.done.length === QUESTIONS.length ? 'До фіналу' : 'Назад на поле', style: 'main' }] }[S.step] });
  }
}
