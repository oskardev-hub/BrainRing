// Runs an AI-made HTML game on this pult. The lamp keeps an ordinary session
// («carrier») whose only questions are button rounds of different length. It
// decides who pressed first, owns the scores, the journal and the history.
// The page itself lives in this browser: other hall screens show the title.
'use strict';
const AiGame = {
  ID: 'hra-vid-shi', KEY: 'brainring-ai', run: null, session: 0, sha: null, def: null, busy: null, missing: 0, chain: Promise.resolve(), round: null, active: {}, own: {}, last: null, window: null,
  // 0 has no clock. Other lengths are closed by the pult on time: the lamp
  // keeps at most 48 different rule sets. In «all» rounds a verdict passes the
  // turn to the next team, elsewhere it ends the question.
  ROUNDS: [...[0, ...Array.from({ length: 30 }, (_, i) => i + 1), 40, 45, 50, 60, 75, 90, 120, 180].map(n => [n, false]), ...[0, 5, 10, 15, 20, 30, 60].map(n => [n, true])],
  owns(s) { return s?.mode === 'arena' && s.arena.scenario === this.ID && s.arena.state === 'running' && !s.arena.packageMissing; },
  memory(change) {
    let m = { games: [] };
    try { m = Object.assign(m, JSON.parse(localStorage.getItem(this.KEY) || '{}')); } catch (e) { /* private mode */ }
    if (!Array.isArray(m.games)) m.games = [];
    if (change) { change(m); try { localStorage.setItem(this.KEY, JSON.stringify(m)); } catch (e) { toast('Браузер не зберігає дані. Після оновлення сторінки гра почнеться спочатку.', 5000, 'bad'); } }
    return m;
  },
  carrier(def) {
    return { format: 'brainring.arena', version: 1, id: this.ID, title: def.title, language: 'uk',
      rules: { captureSeconds: 0, answerSeconds: 0, attempts: 1, queue: true, falseStart: 'block', wrong: 'none', correct: 0, reveal: 'manual' },
      teams: def.teams.map(t => ({ name: t.name, color: t.color })),
      blocks: [{ id: 'g', title: def.title, kind: 'sequence', questions: this.ROUNDS.map(([n, all]) => ({ id: (all ? 'a' : 's') + n, type: 'buzzer', price: 1, rules: { captureSeconds: n, wrongEndsQuestion: !all } })) }] };
  },
  async add(file) {
    const def = await HtmlGame.read(file);
    const sha = await Media.put(new File([file], 'game.zip', { type: 'application/zip' }), false);
    this.memory(m => { m.games = [{ id: def.id, title: def.title, sha }, ...m.games.filter(g => g.id !== def.id)].slice(0, 30); });
    toast(`Гру «${def.title}» додано`, 3500);
    if (App.tab === 'library') renderLibrary(); else showTab('game');
    return true;
  },
  async launch(game, rehearsal) {
    if (this.busy) return;
    this.busy = true;
    try {
      const blob = await Media.get(game.sha);
      if (!blob) throw Error('Файлу цієї гри вже немає в браузері. Відкрийте ZIP ще раз.');
      const def = await HtmlGame.read(blob), s = App.state;
      if (s?.mode === 'arena' && s.arena.state === 'running' && s.arena.scenario === this.ID && !await ask('Замінити поточну гру?', 'Незавершену гру буде закрито.', 'Закрити й почати', { danger: true })) return;
      if (s?.mode === 'arena' && s.arena.scenario === this.ID) { const r = await act('session.close'); if (!r.ok) return; }
      const pkg = this.carrier(def), bad = BRPack.validate(pkg).errors;
      if (bad.length) throw Error(bad[0]);
      const lib = await BR.scenarios();
      if (lib.status !== 200 || !Array.isArray(lib.scenarios)) throw Error(explain(lib));
      const r = await BR.upload(this.ID, BRPack.toJsonl(pkg), lib.scenarios.find(g => g.id === this.ID)?.meta.rev || 0);
      if (!r.ok) throw Error('Лампа не прийняла гру: ' + explain(r));
      const before = App.state?.arena?.session, own = App.usePackageTeams;
      App.usePackageTeams = true;
      try { await startScenario(this.ID, rehearsal, r.rev); } finally { App.usePackageTeams = own; }
      if (!this.owns(App.state) || App.state.arena.session === before) return;
      this.memory(m => { m.run = { session: App.state.arena.session, sha: game.sha, active: {}, state: null }; });
      this.stop(); this.busy = null; await this.attach(App.state);
      for (const t of def.teams) if (t.score) this.score(t.id, t.score, 'Стартовий рахунок');
      render();
    } finally { this.busy = null; }
  },
  async attach(s) {
    const session = s.arena.session;
    if (this.run && this.session === session || this.busy || this.loading === session || this.missing === session) return; // busy: launch() has not stored the new session yet
    this.stop(); this.loading = session;
    try {
      const saved = this.memory().run, blob = saved?.session === session && await Media.get(saved.sha);
      if (!blob) { this.missing = session; return; }
      const def = await HtmlGame.read(blob);
      if (App.state?.arena?.session !== session) return;
      this.session = session; this.def = def; this.active = saved.active || {}; this.own = {}; this.round = null; this.last = null; this.missing = 0; this.chain = Promise.resolve();
      const put = change => this.memory(m => { if (m.run?.session === session) change(m.run); });
      this.run = HtmlGame.start({ def, teams: this.teams(App.state), state: saved.state, storage: saved.storage, look: this.look(),
        save: () => put(run => { run.state = this.run.state; run.storage = this.run.storage; }), finished: () => { this.all(); render(); },
        driver: { open: o => this.open(o), close: () => this.close(), verdict: (t, ok) => this.verdict(t, ok), score: (t, d, why) => this.score(t, d, why),
          active: (t, on) => { this.active[t] = on; put(run => { run.active = this.active; }); } } });
      this.stage = el('div', { class: 'ai-stage' });
      this.node = this.layout();
      this.run.mount(this.window && !this.window.closed ? this.hallPlace() : this.stage);
    } catch (e) { this.missing = session; toast(e.message, 5000, 'bad'); }
    finally { this.loading = 0; if (App.tab === 'game') render(); }
  },
  // The season the host chose for the pult and the hall, or none for «Класична».
  look() {
    const root = document.documentElement, season = root.dataset.season || '';
    return { season, newYear: season === 'snow' && HtmlGame.season().newYear, still: root.hasAttribute('data-still') };
  },
  stop() { this.run?.stop(); this.run = this.node = null; this.session = 0; this.round = null; },
  teams(s) { return s.teams.map((t, i) => ({ id: i + 1, name: t.name, color: t.color, score: t.score, active: this.active[i + 1] !== false })); },

  // One command at a time, each from a fresh lamp state. A press between two
  // commands changes the revision: the lamp refused, so it is safe to repeat.
  queue(job) {
    const run = this.run;
    return this.chain = this.chain.then(() => run && run === this.run ? job() : null).catch(e => {
      if (run === this.run) { run.fail('Лампа не виконала дію: ' + (e.message || e)); toast('Лампа не виконала дію гри. Перевірте рахунок і повторіть.', 6000, 'bad'); }
    });
  },
  async send(op, args, paused) {
    const session = this.session;
    for (let tries = 0; tries < 400; tries++) {
      const s = App.state;
      if (this.session !== session || !this.owns(s) || s.arena.session !== session) throw Error('гру закрито');
      if (App.busy || App.rev < 0 || Date.now() - App.lastOk >= 3500 || s.arena.paused && !paused) { if (s.arena.paused) tries--; await sleep(60); continue; }
      const command = args(s); if (!command) return false;
      App.busy = true;
      let r;
      try { r = await BR.cmd(op, Object.assign(command, scopeOf(s))); App.epoch++; await confirmState(); } finally { App.busy = false; }
      if (r.ok) return true;
      if (r.status === 401) { pairing(); throw Error('потрібен вхід'); }
      if (!['stale', 'busy', 'paused'].includes(r.err)) throw Error(explain(r));
      await sleep(60);
    }
    throw Error('лампа не відповідає');
  },
  // Back to «ready»: the last team goes dark and early presses are seen.
  async arm(index) {
    const phase = () => App.state.arena.phase;
    if (phase() === 'ready' && App.state.arena.q === index && !App.state.teams.some(t => t.active !== false && t.eligible === false)) return;
    if (!['idle', 'resolved'].includes(phase())) await this.send('question.close', s => ['idle', 'resolved'].includes(s.arena.phase) ? null : { q: s.arena.q });
  },
  async choose(index) { if (App.state.arena.phase !== 'ready') await this.send('select', s => s.arena.phase === 'ready' ? null : { q: index, replay: true }); },
  async mask(teams) {
    const want = i => teams.includes(i + 1);
    for (const on of [true, false]) for (let i = 0; i < App.state.teams.length; i++)
      if (want(i) === on && (App.state.teams[i].active !== false) !== on) await this.send('team.active', () => ({ team: i, on }));
  },
  open(o) {
    this.round = null;
    const find = n => this.ROUNDS.findIndex(([s, all]) => s === n && all === !!o.all), exact = find(o.seconds) >= 0, index = find(exact ? o.seconds : 0), ticket = this.ticket = {};
    this.queue(async () => {
      await this.shown();
      if (ticket !== this.ticket) return;
      const s = App.state;
      if (s.teams.some((t, i) => (t.active !== false) !== o.teams.includes(i + 1)) && ['open', 'answer'].includes(s.arena.phase)) await this.arm(-1);
      await this.mask(o.teams); await this.arm(index); await this.choose(index);
      if (ticket !== this.ticket) return;
      this.last = null;
      await this.send('next', s => s.arena.phase === 'ready' ? {} : null);
      if (ticket !== this.ticket) return this.arm(-1);
      this.round = { all: o.all, teams: o.teams, order: [], judged: 0, left: exact ? 0 : o.seconds };
      this.sync(App.state);
    });
  },
  close() {
    this.round = null; const ticket = this.ticket = {};
    this.queue(async () => { await this.shown(); if (ticket === this.ticket && !['idle', 'ready'].includes(App.state.arena.phase)) { await this.arm(-1); if (!this.run?.over) await this.choose(this.last?.q ?? 0); } });
  },
  // «Correct» and «wrong» are lamp events: its light, speaker and the stage light react.
  verdict(team, ok) {
    this.round = null;
    this.queue(async () => { if (await this.send('judge', s => s.arena.phase === 'answer' && s.arena.player === team - 1 ? { q: s.arena.q, team: team - 1, ok } : null)) this.judged = performance.now(); });
  },
  // Preparing the next question would put that light out at once.
  async shown() { const left = (this.judged || -1200) + 1200 - performance.now(); if (left > 0) await sleep(left); },
  score(team, delta, reason) {
    this.queue(async () => {
      this.own[team] = (this.own[team] || 0) + delta;
      try { await this.send('score.adjust', () => ({ team: team - 1, delta, q: -1, reason: reason || '' }), true); }
      catch (e) { this.own[team] -= delta; throw e; }
    });
  },
  all() { this.queue(() => this.mask(App.state.teams.map((t, i) => i + 1))); },
  // Every fresh lamp state passes here once, before the pult is redrawn.
  sync(s) {
    if (!this.owns(s)) { if (this.run) this.stop(); return; }
    if (!this.run || this.session !== s.arena.session) { this.attach(s); return; }
    const a = s.arena, before = this.last, round = this.round, run = this.run;
    this.last = { phase: a.phase, q: a.q, play: a.play, eligible: s.teams.map(t => t.eligible !== false), scores: s.teams.map(t => t.score) };
    run.pause(!!a.paused);
    if (JSON.stringify(run.list()) !== JSON.stringify(this.teams(s))) run.teams(this.teams(s), (id, delta) => {
      const mine = this.own[id] === delta; if (mine) this.own[id] = 0; return mine ? 'game' : 'host';
    });
    if (before?.phase === 'ready' && a.phase === 'ready' && before.play === a.play)
      s.teams.forEach((t, i) => { if (before.eligible[i] && t.eligible === false && t.active !== false) run.input('falseStart', { team: i + 1 }); });
    if (!round) return;
    if (a.phase === 'answer' && a.player >= 0 && !round.order.includes(a.player + 1)) {
      const team = a.player + 1; round.order.push(team);
      if (!round.all) this.round = null;
      run.input('press', { team, place: round.order.length });
      // «Wrong» for zero points hands the turn to the next one in the queue.
      if (round.all) this.queue(() => this.round === round && this.send('judge', s => s.arena.phase === 'answer' && s.arena.player === team - 1 ? { q: s.arena.q, team: team - 1, ok: false } : null));
    } else if (a.phase === 'resolved') {
      this.round = null; run.input('closed', { reason: round.order.length >= round.teams.length ? 'all' : 'time', order: round.order });
    }
  },
  tick() {
    const round = this.round;
    if (this.window?.closed) { this.window = null; if (this.run) { this.run.mount(this.stage); render(); } }
    const now = performance.now(), gone = (now - (this.ticked || now)) / 1000; this.ticked = now;
    if (!round?.left || App.state?.arena?.paused || (round.left -= gone) > 0) return;
    round.left = 0;
    this.queue(() => this.round === round && this.send('capture.close', s => s.arena.phase === 'open' ? {} : null));
  },

  // The game keeps one page. Opening the hall window moves it there.
  hallPlace() {
    const d = this.window.document; let place = d.getElementById('hall');
    if (!place) {
      d.title = 'Екран залу · BrainRing'; d.body.replaceChildren();
      const style = d.createElement('style'); style.textContent = 'html,body{margin:0;height:100%;background:#000;overflow:hidden}#hall,iframe{display:block;width:100%;height:100%;border:0}button{position:fixed;right:20px;top:20px;font:600 18px system-ui;padding:14px 20px;border:0;border-radius:14px;background:#f5c976;color:#101312}:fullscreen~button{display:none}';
      place = d.createElement('div'); place.id = 'hall';
      const full = d.createElement('button'); full.textContent = 'На весь екран'; full.onclick = () => place.requestFullscreen().catch(() => {});
      d.head.append(style); d.body.append(place, full);
    }
    return place;
  },
  openHall() {
    if (this.window && !this.window.closed) { this.window.focus(); return; }
    const w = window.open('', 'brainring-ai-hall', 'width=1280,height=720');
    if (!w) { notify('Браузер заблокував вікно', 'Дозвольте спливаючі вікна для адреси лампи й натисніть «Екран залу» ще раз.'); return; }
    this.window = w;
    if (this.run) this.run.mount(this.hallPlace());
    render();
  },
  layout() {
    const who = el('select', { 'aria-label': 'Команда' }), many = el('input', { type: 'number', value: 100, 'aria-label': 'Скільки балів' });
    this.who = who; this.scores = el('div', { class: 'ai-scores' });
    this.pauseButton = el('button', { class: 'grow', onclick: () => App.state.arena.paused ? resumeGame(App.state) : act('session.pause') }, 'Пауза');
    this.away = el('p', { class: 'muted' }, 'Гра йде у вікні залу. Закрийте його, щоб повернути екран сюди.');
    this.end = el('button', { class: 'grow', onclick: () => finishGame(App.state) }, 'Завершити гру');
    return el('div', { class: 'layout live ai-game' },
      el('div', { class: 'live-main' }, this.stage, this.away, this.run.errorBox, this.run.panel),
      el('div', { class: 'side live-side' },
        el('div', { class: 'panel' }, el('h2', {}, 'Рахунок'), this.scores,
          el('div', { class: 'row' }, who, many, el('button', { onclick: () => {
            const delta = Math.trunc(Number(many.value)), team = Number(who.value);
            if (delta && team >= 0) act('score.adjust', { team, delta, q: -1, reason: 'Виправлення ведучого' });
          } }, 'Додати'))),
        el('div', { class: 'panel' }, el('h2', {}, 'Керування'), el('div', { class: 'row' }, this.pauseButton, el('button', { class: 'grow', onclick: () => this.openHall() }, 'Вікно залу')),
          el('div', { class: 'row' }, this.end), el('p', { class: 'muted small-text' }, 'Ці дії працюють окремо від файлу гри. Не закривайте пульт до кінця гри.'))));
  },
  // Keeps the same nodes: replacing them would reload the running page.
  render(s, root) {
    if (!this.run || this.session !== s.arena.session) {
      this.attach(s);
      const lost = this.missing === s.arena.session;
      root.replaceChildren(el('div', { class: 'panel' }, el('h2', {}, lost ? 'Гру веде інший пульт' : 'Відкриваємо гру…'),
        lost ? el('p', {}, 'Сторінка цієї гри відкрита в іншому браузері. Продовжуйте там. Якщо того пульта вже немає, завершіть гру: рахунок збережено на лампі.') : null,
        lost ? resultsTable(s) : null, lost ? el('button', { onclick: () => finishGame(s) }, 'Завершити гру') : null));
      setDock(null); return;
    }
    if (root.firstChild !== this.node || root.children.length !== 1) root.replaceChildren(this.node);
    setDock(null);
    const a = s.arena, away = !!this.window && !this.window.closed;
    this.stage.hidden = away; this.away.hidden = !away;
    this.pauseButton.textContent = a.paused ? 'Продовжити' : 'Пауза'; this.pauseButton.disabled = a.paused && !!clockPersistence(s);
    this.end.className = this.run.over ? 'grow primary' : 'grow';
    this.scores.replaceChildren(...s.teams.map(t => el('div', { style: { '--c': t.color }, class: a.phase === 'answer' && s.teams[a.player] === t ? 'on' : '' }, el('span', {}, t.name), el('b', {}, t.score))));
    if (this.who.children.length !== s.teams.length) this.who.replaceChildren(...s.teams.map((t, i) => el('option', { value: i }, t.name)));
    App.keys.pause = () => this.pauseButton.click();
    App.keys.primary = () => { const main = this.run.panel.querySelectorAll('.ai-actions .primary:not(:disabled)'); if (main.length === 1 && !a.paused) main[0].click(); };
  },
  list() {
    const games = this.memory().games;
    return games.length ? el('div', { class: 'panel', id: 'ai-games' }, el('h2', {}, 'Ігри від ШІ'), el('p', { class: 'muted small-text' }, 'Зберігаються в цьому браузері. Для іншого комп’ютера відкрийте там той самий ZIP.'),
      el('div', { class: 'list' }, games.map(g => el('div', { class: 'item game-row' }, el('b', { class: 'grow' }, g.title), el('div', { class: 'row' },
        el('button', { class: 'primary small', onclick: () => fileAction(() => this.launch(g, false)) }, 'Грати'),
        el('button', { class: 'small', onclick: () => fileAction(() => this.launch(g, true)) }, 'Репетиція'),
        el('button', { class: 'ghost small', onclick: async () => {
          if (!await ask(`Прибрати «${g.title}»?`, 'Гра зникне зі списку в цьому браузері. ZIP на комп’ютері залишиться.', 'Прибрати', { danger: true })) return;
          this.memory(m => { m.games = m.games.filter(x => x.id !== g.id); }); if (App.tab === 'library') renderLibrary(); else render();
        } }, 'Прибрати')))))) : null;
  },
  kitPanel() {
    return el('div', { class: 'panel' }, el('h2', {}, 'Гра від ШІ'),
      el('p', { class: 'muted small-text' }, 'Скачайте набір і киньте його в ChatGPT. Опишіть будь-яку гру своїми словами. Він поверне один ZIP: відкрийте його тут.'),
      el('div', { class: 'row' }, el('button', { class: 'small primary', onclick: () => fileAction(async () => {
        // The season scenes are the hall's own file: the lamp has no room for a second copy.
        // The same goes for the runtime inside proba.html.
        const got = await Promise.all(['ai-kit.zip', 'scenery.js', 'zip.js', 'htmlgame.js'].map(n => fetch('/arena/scenarios/' + n)));
        if (got.some(r => !r.ok)) throw Error('Набір не завантажився. Повторіть.');
        const [kit, scenes] = got, libs = (await got[2].text() + ';\n' + await got[3].text()).replaceAll('<!--', '<\\!--'), list = [{ name: 'gra/sezon.js', data: await scenes.blob() }];
        for (const f of await BRZip.read(await kit.blob())) {
          const data = await f.blob();
          list.push({ name: f.name, data: f.name === 'proba.html' ? (await data.text()).replace('<script id="libs"></script>', () => '<script>' + libs + '<\/script>') : data });
        }
        await saveText('BrainRing-dlia-SHI.zip', await BRZip.write(list), 'application/zip');
      }) }, 'Скачати набір для ШІ'), gameFileButton('Відкрити гру', 'small')));
  }
};
setInterval(() => AiGame.tick(), 200);
