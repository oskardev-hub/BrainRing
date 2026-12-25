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
    toast(`Гру «${def.title}» додано`, 3500); this.making = false;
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
      const before = App.state?.arena?.session;
      await startScenario(this.ID, rehearsal, r.rev);
      if (!this.owns(App.state) || App.state.arena.session === before) return;
      this.memory(m => { m.run = { session: App.state.arena.session, sha: game.sha, active: {}, state: null }; });
      this.stop(); this.busy = null; await this.attach(App.state);
      for (const t of def.teams) if (t.score && t.id <= App.state.teams.length) this.score(t.id, t.score, 'Стартовий рахунок');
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
      this.session = session; this.def = def; this.active = saved.active || {}; this.shared = ''; this.tapped = App.state.taps?.[0] || 0; this.own = {}; this.round = null; this.last = null; this.missing = 0; this.chain = Promise.resolve();
      const put = change => this.memory(m => { if (m.run?.session === session) change(m.run); });
      this.run = HtmlGame.start({ def, teams: this.teams(App.state), state: saved.state, storage: saved.storage, look: this.look(),
        save: () => put(run => { run.state = this.run.state; run.storage = this.run.storage; }), finished: () => { this.all(); render(); },
        driver: { open: o => this.open(o), close: () => this.close(), verdict: (t, ok) => this.verdict(t, ok), score: (t, d, why) => this.score(t, d, why),
          active: (t, on) => { this.active[t] = on; put(run => { run.active = this.active; }); } } });
      this.run.drawn = () => this.share(); this.share();
      this.stage = el('div', { class: 'ai-stage' });
      this.node = this.layout();
      this.run.mount(this.window && !this.window.closed ? this.hallPlace() : this.stage); this.rest(1000);
    } catch (e) { this.missing = session; toast(e.message, 5000, 'bad'); }
    finally { this.loading = 0; if (App.tab === 'game') render(); }
  },
  // The phone's remote shows this panel through the lamp and sends back a choice.
  share() {
    clearTimeout(this.sharing);
    this.sharing = setTimeout(async () => {
      const run = this.run, session = this.session; if (!run) return;
      const theme = document.getElementById('theme'), sheet = { ...run.sheet(), session, season: theme.value, seasons: [...theme.options].map(o => ({ id: o.value, label: o.text })) }, sign = JSON.stringify(sheet);
      if (sign === this.shared) return;
      const v = Date.now(), pack = () => new TextEncoder().encode(JSON.stringify({ v, ...sheet }));
      let body = pack(); if (body.length > 8000) { sheet.text = sheet.text.slice(0, 150); body = pack(); }
      if (body.length > 8000) { sheet.board = []; sheet.fields = []; sheet.text = 'Завелике поле для телефона. Керуйте на ноутбуці.'; body = pack(); }
      this.sheetAt = v; this.shared = sign;
      const r = await BR.request('PUT', 'panel', body).catch(() => 0);
      if (!r || !r.ok) { this.shared = ''; clearTimeout(this.sharing); if (this.run === run) this.sharing = setTimeout(() => this.share(), 700); }
    }, 60);
  },
  async chosen() {
    const run = this.run, c = await BR.patient(() => BR.json('GET', 'panel?choice')).catch(() => 0);
    if (run !== this.run) return;
    this.shared = ''; this.share(); // the phone waits for this answer even if nothing changes
    if (c.v !== this.sheetAt) return; // chosen on a panel that has changed since
    if (c.season) { const main = document.getElementById('theme'); main.value = c.season; main.dispatchEvent(new Event('change')); } else run.choose(c.id, c.values);
  },
  // «Літня» on the pult turns the running game to summer at once.
  watch() {
    new MutationObserver(() => {
      const next = this.look(), sign = JSON.stringify(next);
      if (this.run && sign !== this.looked) this.run.look(next);
      this.looked = sign;
      this.share(); if (this.season) this.season.value = document.getElementById('theme').value;
    }).observe(document.documentElement, { attributes: true, attributeFilter: ['data-season', 'data-still'] });
  },
  // The same choice as in the settings, at hand while the game is on.
  seasons() {
    const main = document.getElementById('theme'), copy = main.cloneNode(true);
    copy.removeAttribute('id'); copy.value = main.value;
    copy.onchange = () => { main.value = copy.value; main.dispatchEvent(new Event('change')); };
    return copy;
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
      if (run === this.run) { console.warn(e); toast('Лампа не відповіла, гра ні до чого. Перевірте Wi-Fi і рахунок та повторіть дію.', 8000, 'bad'); }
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
      try { r = await BR.cmd(op, Object.assign(command, scopeOf(s)), 20000); App.epoch++; await confirmState(); } finally { App.busy = false; }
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
  close(idle) {
    this.round = null; const ticket = this.ticket = {};
    this.queue(async () => { await this.shown(); if (ticket === this.ticket && (idle ? ['ready', 'open'] : ['idle', 'ready']).includes(App.state.arena.phase) === false) { await this.arm(-1); if (!this.run?.over) await this.choose(Math.max(0, this.last?.q ?? 0)); } });
  },
  // «Correct» and «wrong» are lamp events: its light, speaker and the stage light react.
  verdict(team, ok) {
    this.round = null; this.rest();
    this.queue(async () => { if (await this.send('judge', s => s.arena.phase === 'answer' && s.arena.player === team - 1 ? { q: s.arena.q, team: team - 1, ok } : null)) this.judged = performance.now(); });
  },
  // The game may forget to close the buttons. The lamp must still be ready to
  // see a false start before the next question.
  rest(ms = 2600) {
    const ticket = this.ticket = {}, run = this.run;
    setTimeout(() => { if (ticket === this.ticket && run && run === this.run && !run.over) this.close(true); }, ms);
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
    // Every contact since the last look: a team's button at any moment, the host's button.
    const [count = 0, ...last] = s.taps || [], fresh = count > this.tapped ? last.slice(this.tapped - count) : [];
    this.tapped = count;
    if (s.panel === 0 && this.shared) { this.shared = ''; this.share(); } // the lamp restarted
    for (const code of fresh) if (code === 34) this.chosen(); else if (code >= 32) run.hostButton(code === 33); else run.input('tap', { team: code + 1 });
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
      this.round = null; this.rest(); run.input('closed', { reason: round.order.length >= round.teams.length ? 'all' : 'time', order: round.order });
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
      const style = d.createElement('style'); style.textContent = 'html,body{margin:0;height:100%;background:#000;overflow:hidden}#hall,iframe{display:block;width:100%;height:100%;border:0}button{position:fixed;right:20px;top:20px;font:600 18px system-ui;padding:14px 20px;border:0;border-radius:14px;background:#f5c976;color:#101312}:fullscreen~button,.fs button{display:none}@media(display-mode:fullscreen){button{display:none}}';
      place = d.createElement('div'); place.id = 'hall';
      const full = d.createElement('button'); full.textContent = 'На весь екран'; full.onclick = () => place.requestFullscreen().catch(() => {});
      const look = () => d.body.classList.toggle('fs', fillsScreen(this.window)); // F11 is not requestFullscreen
      this.window.addEventListener('resize', look);
      d.head.append(style); d.body.append(place, full); look();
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
          el('label', {}, 'Сезон гри й пульта', this.season = this.seasons()),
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
    App.keys.primary = () => { if (!a.paused) this.run.primary(); };
  },
  list() {
    const games = this.memory().games;
    return games.length ? el('div', { id: 'ai-games' },
      el('div', { class: 'list' }, games.map(g => el('div', { class: 'item game-row', style: { '--h': [...g.title].reduce((n, c) => n * 31 + c.codePointAt(0) & 1023, 7) % 360 } },
        el('i', { 'aria-hidden': 'true' }, [...g.title][0]), el('b', { class: 'grow' }, g.title), el('div', { class: 'row' },
        el('button', { class: 'primary small', onclick: () => fileAction(() => this.launch(g, false)) }, 'Грати'),
        el('button', { class: 'small', onclick: () => fileAction(() => this.launch(g, true)) }, 'Репетиція'),
        el('button', { class: 'ghost small', onclick: async () => {
          if (!await ask(`Прибрати «${g.title}»?`, 'Гра зникне зі списку в цьому браузері. ZIP на комп’ютері залишиться.', 'Прибрати', { danger: true })) return;
          this.memory(m => { m.games = m.games.filter(x => x.id !== g.id); }); if (App.tab === 'library') renderLibrary(); else render();
        } }, 'Прибрати'))))),
      el('p', { class: 'muted small-text' }, 'Бережіть ZIP гри: з нього вона відкриється й на іншому комп’ютері.')) : null;
  },

  // ---- «Гра від ШІ»: the kit goes to the chat, the finished ZIP comes back.
  // A few words become a full brief: with a loose request the assistant never
  // opens the archive and draws an ordinary web game. Nothing leaves the browser.
  IDEAS: [
    ['Рівні й бос', 'Пригода на 4 рівні, у кінці бос'],
    ['Своя гра', 'Своя гра про кіно, музику, їжу й дивні факти'],
    ['Колесо фортуни', 'Колесо фортуни, де можна вкрасти бали'],
    ['Аукціон', 'Аукціон питань зі ставками й картками'],
    ['Музика', 'Вгадай пісню, мем і фільм'],
    ['Здивуй мене', 'Здивуй мене, вигадай усе сам']],
  WISHES: [
    [/рівн|уровн|левел|level|раунд/, 'Рівні: кожен рівень це раунд зі своїм правилом, назвою та екраном. Складність і ціна ростуть, між рівнями заставка з рахунком.'],
    [/бос|ворог|враг|монстр/, 'Бос: намалюй його великим для раунду kind: \'bos\'. Правильна відповідь б’є боса, помилка коштує команді балів, останній удар дає бонус.'],
    [/пригод|приключ|подорож|путеш|квест|карт[аиуіоы](?!н)/, 'Мапа: увімкни SHOW.path, щоб фігурки команд рухались за правильні відповіді, а раунди зроби зупинками подорожі.'],
    [/своя гра|своя игра|вікторин|викторин/, 'Поле запитань: 5 тем по 5 питань, ціна росте. Сховай кота в мішку, у кінці фінал зі ставками.'],
    [/колес|рулет|фортун/, 'Колесо: велике, з рухом і звуком. Сектори: бали, крадіжка, подвоєння, втрата всього, сюрприз.'],
    [/аукц|ставк|торг/, 'Торги: приховані ставки або підвищення по колу. Хто виграв лот, той відповідає; помилка коштує ставки.'],
    [/картк|карточ/, 'Картки: магазин із щитом, подвоєнням, крадіжкою та забороною для суперника.'],
    [/музик|музы|пісн|песн|мелод|кліп|клип/, 'Музика: бери файли, які я прикріпив. Якщо їх немає, зроби раунд про пісні за текстом, емодзі й фактами та покажи, куди додати мої файли.'],
    [/фото|картин|відео|видео|мем|фільм|фильм|кіно|кино/, 'Картинки: раунд, де зображення відкривається частинами й дешевшає. Бери мої файли або намалюй свої SVG.'],
    [/enter|ентер|энтер|клавіш|клавиш|натис|нажим|нажат|кнопк/, 'Керування: зроби реакцію на натискання точно як я описав, через BR.keys, події key і tap (LAMPA.md, «Повне керування натисканнями»). Решту кнопок залиш як є.'],
    [/діт|дет[ісея]|дитяч|школ/, 'Гравці діти: прості короткі питання, яскраві фігурки, заохочення замість штрафів.'],
    [/новор|новог|різдв|рожд/, 'Свято: новорічний сюжет, питання, музика й фінал із салютом.']],
  prompt() {
    const idea = this.idea?.trim() || this.IDEAS[5][1], wishes = this.WISHES.filter(([is]) => is.test(idea.toLowerCase())).map(w => w[1]);
    if (!wishes.length) wishes.push('Сюжет, жанр і раунди вигадай сам за цією ідеєю: щонайменше 4 раунди з різними правилами, один із несподіваним поворотом.');
    return `Зроби повну гру для BrainRing за інструкцією з прикріпленого архіву BrainRing-dlia-SHI.zip.

МОЯ ІДЕЯ: ${idea}

ПЕРШ НІЖ ПОЧАТИ
Розпакуй архів і відкрий SKILL.md. Це твій скіл: дев'ять кроків, виконуй їх по черзі й не пропускай. Далі прочитай AGENTS.md, DYZAIN.md, MOZHLYVOSTI.md, LAMPA.md і теку gra/. Там готове шоу: перепиши його зміст, малюнки й тему під мою ідею. Не пиши код, доки не прочитав.

ЩО ЦЕ ЗА ГРА
Шоу для команд у залі. Люди бачать спільний екран, тиснуть справжні кнопки й відповідають уголос, ведучий керує з пульта. Це не аркада, не гра для одного й не сайт. Команди: ${homeTeams(App.state).map(t => t.name).join(', ')}.${/команд/i.test(idea) ? ' Якщо в моїй ідеї інша кількість команд або назви, роби як в ідеї.' : ''}${homeTeams(App.state).every(t => /^Команда \d+$/.test(t.name)) ? ' Замість «Команда 1» придумай назви під тему, порядок і кольори збережи.' : ''}

ЯК РОЗГОРНУТИ ІДЕЮ
${wishes.map(w => '- ' + w).join('\n')}
- Кожен раунд має свою подачу: де поле, де відлік, де підказки, де дуель двох команд. Правила раунду ведучий пояснює одним реченням із екрана.
- Мінімум 25 готових питань із відповідями, від легких до складних, без повторів і сумнівних фактів.
- Початок: заставка й представлення команд. Кінець: напружений фінал, місця по одному, нагородження.
- Є шанс наздогнати: бонуси, крадіжка або ризик. Передбач нічию, мовчання й помилку всіх.

ДИЗАЙН
- Власний стиль під тему: кольори, шрифти, намальовані сцени й персонажі, а не стандартні картки. У SKILL.md є каталог: 67 готових світів, 96 ефектів (листя, сніг, монети), картки й рухи. Бери те, що пасує, або роби своє.
- Рух у кожній події: поява питання, натискання, правильна й хибна відповідь, зміна рахунку, перехід між раундами.
- Музика й звуки. Текст видно з останнього ряду.
- Логіка кнопок теж уже є й однакова в усіх іграх: фальстарт, перше натискання, час вийшов. Не прибирай і не переробляй її.
- Пори року вже вбудовані й працюють самі. Нічого для них не роби: ні коду, ні малюнків, ні пояснень.
- Жодних порожніх місць, заготовок і напису «додайте своє».

ДЛЯ ВЕДУЧОГО
Одне натискання, одна дія. Клітинки, картки й персонажі на екрані натискаються й одразу відкриваються, те саме поле є на пульті (BR.host board). Жодних випадних списків для вибору питання. Завжди видно відповідь і що робити далі. Використай можливості лампи на максимум. Після перезапуску гра продовжується з того самого місця. Основу кнопок, керування й рядка команд сам не змінюй. Якщо змінив, прямо скажи людині, що саме.

ЩО ПОВЕРНУТИ
Працюй у теці gra/, збери гру командою python3 zibraty.py gra і доробляй, доки вона пише ПОМИЛКА чи ЯКІСТЬ. Потім перевір себе: усі раунди є, рахунок правильний, команда після помилки не блокує гру, фінал показує переможця. Не створюй і не публікуй сайт, не давай посилання. Поверни мені один ZIP-файл для скачування і коротко поясни правила. Нічого не перепитуй: чого я не сказав, виріши сам.`;
  },
  // The lamp's address is plain http: there the browser has no navigator.clipboard.
  async copy() {
    const text = this.prompt();
    try { await navigator.clipboard.writeText(text); return true; } catch (e) { /* older way below */ }
    const area = el('textarea', { value: text, class: 'visually-hidden', readonly: true });
    document.body.append(area); area.select();
    try { return document.execCommand('copy'); } catch (e) { return false; } finally { area.remove(); }
  },
  async kit() {
    const copied = await this.copy(), note = 'Набір не завантажився. Повторіть.';
    // The season scenes are the hall's own file: the lamp has no room for a second copy.
    // The same goes for the runtime inside proba.html.
    const got = await Promise.all(['ai-kit.zip', 'scenery.js', 'zip.js', 'htmlgame.js'].map(n => window.BRFiles?.[n] ? new Response(BRFiles[n]) : fetch('/arena/scenarios/' + n)));
    if (got.some(r => !r.ok)) throw Error(note);
    const [kit, scenes] = got, libs = (await got[2].text() + ';\n' + await got[3].text()).replaceAll('<!--', '<\\!--'), list = [];
    for (const f of await BRZip.read(await kit.blob())) {
      let data = await f.blob();
      if (f.name === 'proba.html') data = (await data.text()).replace('<script id="libs"></script>', () => '<script>' + libs + '<\/script>');
      if (f.name === '00-START.md') data = await data.text() + '\n---\n' + this.prompt() + '\n';
      list.push({ name: f.name, data });
    }
    list.push({ name: 'gra/sezon.js', data: await scenes.blob() });
    await saveText('BrainRing-dlia-SHI.zip', await BRZip.write(list), 'application/zip');
    this.step = 2; render();
    toast(copied ? 'Файл скачано, завдання скопійовано' : 'Файл скачано. Скопіюйте завдання у кроці 2', 4500);
  },
  show(open) { this.making = open; showTab('game'); scrollTo(0, 0); document.getElementById(open ? 'idea' : 'home-start')?.focus(); },
  maker() {
    const text = el('textarea', { class: 'request', rows: 5, readonly: true, 'aria-label': 'Великий промпт для ШІ', value: this.prompt() }), size = el('small', { role: 'status' });
    const idea = el('textarea', { id: 'idea', rows: 5, maxlength: 4000, value: this.idea || '', 'data-draft': 'ai.idea', placeholder: 'Наприклад: гра про подорожі, 3 рівні, смішні завдання' });
    const grow = () => { this.idea = idea.value; text.value = this.prompt(); size.textContent = plural(text.value.length, 'знак', 'знаки', 'знаків'); };
    idea.addEventListener('input', grow); grow();
    const step = (n, title, ...body) => el('li', { class: this.step === n ? 'now' : '' }, el('b', {}, title), ...body);
    return el('section', { class: 'maker', 'aria-label': 'Гра від ШІ' },
      el('div', { class: 'maker-idea' },
        el('button', { class: 'ghost', onclick: () => this.show(false) }, '← Назад'),
        el('h1', {}, 'Кілька слів. Ціла гра.'),
        el('div', { class: 'brief' },
          el('div', {}, el('label', { for: 'idea' }, 'Яку гру хочете?'), idea,
            el('div', { class: 'ideas', role: 'group', 'aria-label': 'Готові ідеї' }, this.IDEAS.map(([name, about]) => el('button', { class: 'small', onclick: () => { idea.value = about; grow(); } }, name)))),
          rememberedDetails('ai.prompt', '', ['Повне завдання для ШІ, ', size], text))),
      el('ol', { class: 'steps' },
        step(1, 'Скачайте файл', el('p', {}, 'Завдання для ШІ скопіюється само.'),
          el('button', { class: 'primary', 'data-focus': 'ai.kit', onclick: () => fileAction(() => this.kit()) }, 'Скачати файл для ШІ')),
        step(2, 'Киньте його в ChatGPT', el('p', {}, 'Прикріпіть скачаний файл, вставте завдання (Ctrl+V) і надішліть. Можна додати свої фото й музику.'),
          el('div', { class: 'row' }, el('a', { class: 'button', href: 'https://chatgpt.com/', target: '_blank', rel: 'noopener noreferrer' }, 'Відкрити ChatGPT ↗'),
            el('button', { class: 'ghost', 'data-focus': 'ai.copy', onclick: async () => { if (await this.copy()) toast('Завдання скопійовано'); else { text.parentNode.open = true; text.focus(); text.select(); } } }, 'Скопіювати завдання'))),
        step(3, 'Відкрийте готову гру', el('p', {}, 'ChatGPT віддасть один файл ZIP. Перетягніть його сюди або виберіть.'), gameFileButton('Відкрити файл гри'))),
      this.help());
  },
  help() {
    return rememberedDetails('ai.help', 'maker-help', 'Щось не виходить?', [el('ul', {},
        el('li', {}, 'ШІ зробив сайт або дав посилання: напишіть «Прочитай AGENTS.md з архіву й поверни ZIP».'),
        el('li', {}, 'Гра показала помилку: натисніть «Скопіювати для ШІ» і вставте в той самий чат.'),
        el('li', {}, 'Хочете щось змінити: напишіть це в той самий чат, він поверне новий ZIP.'))]);
  }
};
setInterval(() => AiGame.tick(), 200);
AiGame.watch();
