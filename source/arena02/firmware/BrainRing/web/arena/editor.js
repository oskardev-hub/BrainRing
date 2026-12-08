// Bible Arena scenario editor. Edits the package object in place, so any
// field the editor does not know (future versions, AI tools, "ext") is kept.
'use strict';
const RULE_UA = {
  buzzer: 'Кнопки приймають відповіді', falseStart: 'Фальстарт', falseStartPenalty: 'Штраф за фальстарт', captureSeconds: 'Час на натискання, с',
  answerSeconds: 'Час на відповідь, с', writeSeconds: 'Час на запис, с', attempts: 'Спроб (0 — без ліміту)', circles: 'Кіл відповідей', queue: 'Черга натискань',
  wrong: 'За невірну: none | price | число', correct: 'За вірну: price | число', cascadeResetAttempts: 'Каскад: нова підказка повертає спроби',
  cascadeRestartTimer: 'Каскад: нова підказка перезапускає час', numericTie: 'Число: рівні відстані', chooser: 'Хто обирає питання на табло',
  reveal: 'Показ тексту на екрані', wrongEndsQuestion: 'Невірна відповідь завершує питання'
};
const Editor = {
  pkg: null, sel: { kind: 'pkg' }, baseRev: null, remoteId: null, file: null, dirty: false, check: { errors: [], warnings: [] }, timer: null,
  show() {
    if (!this.pkg) {
      const draft = localStorage.getItem('br.draft');
      if (draft) { try { const d = JSON.parse(draft); this.pkg = d.pkg; this.baseRev = d.baseRev; this.remoteId = d.remoteId; this.dirty = true; } catch (e) { /* ignore */ } }
    }
    if (!this.pkg) this.pkg = BRPack.newPackage('new-game', 'Нова гра');
    this.render();
  },
  async load(pkg, baseRev, file, remoteId) {
    if (this.dirty && this.pkg && !await ask('Замінити вміст редактора?', 'У редакторі є незбережені зміни. Вони буде втрачені.', 'Замінити', { danger: true })) return false;
    this.pkg = pkg; this.baseRev = baseRev; this.file = file; this.remoteId = remoteId || null; this.sel = { kind: 'pkg' }; this.dirty = !!file;
    this.revalidate(); this.render();
  },
  async openRemote(id, rev) {
    try {
      const text = await BR.download(`scenario?id=${encodeURIComponent(id)}`);
      this.load(BRPack.fromJsonl(text), rev, null, id);
      showTab('editor');
    } catch (e) { notify('Не вдалося завантажити', e.message); }
  },
  changed() {
    this.dirty = true;
    clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      this.revalidate();
      localStorage.setItem('br.draft', JSON.stringify({ pkg: this.pkg, baseRev: this.baseRev, remoteId: this.remoteId }));
      this.renderStatus(); this.renderTree();
    }, 300);
  },
  revalidate() { this.check = BRPack.validate(this.pkg); },
  // ---------------------------------------------------------------- layout
  render() {
    const root = document.getElementById('tab-editor');
    this.revalidate();
    root.replaceChildren(
      el('div', { class: 'panel row' },
        el('b', { class: 'grow' }, this.pkg.title || this.pkg.id, this.remoteId ? el('span', { class: 'muted' }, ` · на лампі, версія ${this.baseRev}`) : el('span', { class: 'muted' }, ' · чернетка')),
        el('span', { id: 'edStatus' }),
        el('button', { class: 'primary', onclick: () => this.save() }, 'Зберегти на лампу'),
        el('button', { onclick: () => saveText(`${this.pkg.id}.json`, JSON.stringify(this.pkg, null, 2)) }, 'Експорт JSON'),
        el('button', { onclick: () => saveText(`${this.pkg.id}.jsonl`, BRPack.toJsonl(this.pkg), 'application/x-ndjson') }, 'Експорт JSONL'),
        el('button', { onclick: async () => { if (await ask('Почати новий сценарій?', this.dirty ? 'Незбережені зміни в редакторі буде втрачено.' : '', 'Почати новий')) { this.dirty = false; this.load(BRPack.newPackage('new-game', 'Нова гра'), null, null); } } }, 'Новий')),
      el('div', { id: 'edChecks' }),
      el('div', { class: 'editor' }, el('div', { class: 'panel tree', id: 'edTree' }), el('div', { class: 'panel', id: 'edForm' })));
    this.renderStatus(); this.renderTree(); this.renderForm();
  },
  renderStatus() {
    const s = document.getElementById('edStatus'); if (!s) return;
    const { errors, warnings } = this.check;
    s.className = 'pill ' + (errors.length ? 'bad' : warnings.length ? 'warn' : 'ok');
    s.textContent = errors.length ? `помилок: ${errors.length}` : warnings.length ? `попереджень: ${warnings.length}` : 'перевірено';
    const c = document.getElementById('edChecks');
    c.replaceChildren(errors.length || warnings.length ? el('details', { class: 'panel' }, el('summary', {}, 'Результат перевірки'),
      errors.length ? el('div', { class: 'errors' }, errors.join('\n')) : null, warnings.length ? el('div', { class: 'warnings' }, warnings.join('\n')) : null) : '');
  },
  renderTree() {
    const t = document.getElementById('edTree'); if (!t) return;
    const p = this.pkg, sel = this.sel;
    const node = (label, s, cls) => el('button', { class: (cls || '') + (JSON.stringify(s) === JSON.stringify(sel) ? ' sel' : ''), onclick: () => { this.sel = s; this.renderTree(); this.renderForm(); } }, label);
    t.replaceChildren(node('Загальне і правила', { kind: 'pkg' }), node(`Карти й допомоги (${(p.abilities || []).length})`, { kind: 'abilities' }));
    (p.blocks || []).forEach((b, bi) => {
      t.append(node(`${bi + 1}. ${b.title || b.id} · ${{ board: 'табло', info: 'інфо', sequence: 'послідовно' }[b.kind || 'sequence']}`, { kind: 'block', b: bi }));
      (b.questions || []).forEach((q, qi) => t.append(node(`${b.kind === 'board' ? `[${(b.columns || [])[q.col] || q.col}/${(b.rows || [])[q.row] !== undefined ? b.rows[q.row] : q.row}] ` : ''}${q.title || (q.text || '').slice(0, 40) || q.id}`, { kind: 'q', b: bi, q: qi }, 'q')));
      if ((b.kind || 'sequence') !== 'info') t.append(el('button', { class: 'q small ghost', onclick: () => this.addQuestion(bi) }, '+ питання'));
    });
    t.append(el('p'), el('button', { onclick: () => this.addBlock() }, '+ блок'));
  },
  renderForm() {
    const f = document.getElementById('edForm'); if (!f) return;
    const s = this.sel;
    if (s.kind === 'pkg') f.replaceChildren(this.pkgForm());
    else if (s.kind === 'abilities') f.replaceChildren(this.abilitiesForm());
    else if (s.kind === 'block' && this.pkg.blocks[s.b]) f.replaceChildren(this.blockForm(s.b));
    else if (s.kind === 'q' && this.pkg.blocks[s.b] && this.pkg.blocks[s.b].questions[s.q]) f.replaceChildren(this.questionForm(s.b, s.q));
    else f.replaceChildren();
  },
  // ---------------------------------------------------------------- field helpers
  text(obj, key, label, opts) {
    opts = opts || {};
    const input = opts.area ? el('textarea', { rows: opts.rows || 3 }) : el('input', { type: opts.type || 'text' });
    input.value = obj[key] !== undefined ? obj[key] : '';
    input.addEventListener('input', () => {
      let v = input.value;
      if (opts.type === 'number') v = v === '' ? undefined : Number(v);
      if (v === '' || v === undefined) delete obj[key]; else obj[key] = v;
      if (opts.after) opts.after();
      this.changed();
    });
    return el('label', {}, label, input);
  },
  select(obj, key, label, options, def) {
    const s = el('select', {}, options.map(([v, t]) => el('option', { value: v, selected: (obj[key] === undefined ? def : obj[key]) === v }, t)));
    s.addEventListener('change', () => { if (s.value === def && key !== 'type' && key !== 'kind') delete obj[key]; else obj[key] = s.value; this.changed(); this.renderTree(); this.renderForm(); });
    return el('label', {}, label, s);
  },
  rulesForm(owner, label) {
    const rules = owner.rules || {};
    const box = el('div', { class: 'grid2' });
    for (const [k, spec] of Object.entries(BRPack.RULES)) {
      let input;
      if (spec[0] === 'bool') {
        input = el('select', {}, el('option', { value: '' }, 'успадкувати'), el('option', { value: 'true', selected: rules[k] === true }, 'так'), el('option', { value: 'false', selected: rules[k] === false }, 'ні'));
      } else if (spec[0] === 'enum') {
        input = el('select', {}, el('option', { value: '' }, 'успадкувати'), spec[1].map(v => el('option', { value: v, selected: rules[k] === v }, v)));
      } else input = el('input', { value: rules[k] !== undefined ? rules[k] : '', placeholder: 'успадкувати' });
      input.addEventListener('change', () => {
        const v = input.value;
        owner.rules = owner.rules || {};
        if (v === '') delete owner.rules[k];
        else if (spec[0] === 'bool') owner.rules[k] = v === 'true';
        else if (spec[0] === 'int') owner.rules[k] = Number(v);
        else if (spec[0] === 'enumint') owner.rules[k] = /^-?\d+$/.test(v) ? Number(v) : v;
        else owner.rules[k] = v;
        if (!Object.keys(owner.rules).length) delete owner.rules;
        this.changed();
      });
      box.append(el('label', {}, RULE_UA[k] || k, input));
    }
    return el('details', { open: !!owner.rules }, el('summary', {}, label), box);
  },
  rawJson(obj, apply) {
    const area = el('textarea', { rows: 12, spellcheck: 'false' });
    area.value = JSON.stringify(obj, null, 2);
    return el('details', {}, el('summary', {}, 'JSON (усі поля, зокрема невідомі редактору)'), area,
      el('button', { onclick: () => { try { apply(JSON.parse(area.value)); this.changed(); this.renderTree(); this.renderForm(); } catch (e) { notify('Помилка JSON', e.message); } } }, 'Застосувати JSON'));
  },
  // ---------------------------------------------------------------- forms
  pkgForm() {
    const p = this.pkg;
    return el('div', {}, el('h2', {}, 'Загальне'),
      el('div', { class: 'grid2' }, this.text(p, 'title', 'Назва гри'), this.text(p, 'id', 'Ідентифікатор (латиниця, до 15 символів)'), this.text(p, 'language', 'Мова'), this.text(p, 'author', 'Автор')),
      this.text(p, 'description', 'Опис', { area: true }),
      el('p', { class: 'muted' }, 'Правила нижче діють для всієї гри; блок або питання можуть їх перевизначити.'),
      this.rulesForm(p, 'Правила гри'),
      this.rawJson(Object.fromEntries(Object.entries(p).filter(([k]) => k !== 'blocks')), v => { const blocks = p.blocks; for (const k of Object.keys(p)) delete p[k]; Object.assign(p, v); p.blocks = blocks; }));
  },
  abilitiesForm() {
    const p = this.pkg; p.abilities = p.abilities || [];
    const list = el('div');
    p.abilities.forEach((a, i) => list.append(el('div', { class: 'panel' },
      el('div', { class: 'grid2' }, this.text(a, 'id', 'id'), this.text(a, 'title', 'Назва'),
        this.select(a, 'effect', 'Ефект', BRPack.EFFECTS.map(e => [e, { manual: 'ручний (лише облік)', multiplier: 'множник балів', shield: 'щит від штрафу', extraAttempt: 'додаткова спроба', extraTime: 'додатковий час', consult: 'допомога наставника (час)', bonus: 'бонус балів' }[e]]), 'manual'),
        this.text(a, 'value', 'Значення (множник, секунди, бали)', { type: 'number' }), this.text(a, 'cost', 'Ціна в балах', { type: 'number' }),
        this.text(a, 'limit', 'Ліміт на команду (0 — без)', { type: 'number' }), this.text(a, 'grant', 'Видається на старті', { type: 'number' }),
        this.select(a, 'public', 'Видно на екрані', [['true', 'так'], ['false', 'ні']], 'true')),
      el('button', { class: 'bad small', onclick: () => { p.abilities.splice(i, 1); this.changed(); this.renderForm(); } }, 'Видалити'))));
    // "public" select stores strings: normalize
    for (const a of p.abilities) if (typeof a.public === 'string') a.public = a.public === 'true';
    return el('div', {}, el('h2', {}, 'Карти, бонуси й допомоги'),
      el('p', { class: 'muted' }, 'Ефекти виконує лампа. «Ручний» ефект лише фіксується в журналі — його наслідки ведучий вносить сам.'), list,
      el('button', { onclick: () => { p.abilities.push({ id: 'card' + (p.abilities.length + 1), title: 'Нова карта', effect: 'manual' }); this.changed(); this.renderForm(); } }, '+ карта'));
  },
  blockForm(bi) {
    const b = this.pkg.blocks[bi];
    const kind = b.kind || 'sequence';
    const box = el('div', {}, el('h2', {}, `Блок ${bi + 1}`),
      el('div', { class: 'grid2' }, this.text(b, 'title', 'Назва'), this.text(b, 'id', 'id'),
        this.select(b, 'kind', 'Тип', [['sequence', 'Питання по черзі'], ['board', 'Табло (категорії × ціни)'], ['info', 'Інформаційний екран']], 'sequence')),
      this.text(b, 'text', 'Текст на екрані (для інформаційного блоку)', { area: true }));
    if (kind === 'board') {
      const cols = el('input', { value: (b.columns || []).join(' | ') }), rows = el('input', { value: (b.rows || []).join(', ') });
      cols.addEventListener('change', () => { b.columns = cols.value.split('|').map(x => x.trim()).filter(Boolean); this.changed(); });
      rows.addEventListener('change', () => { b.rows = rows.value.split(/[,;\s]+/).filter(Boolean).map(Number); this.changed(); });
      box.append(el('div', { class: 'grid2' }, el('label', {}, 'Категорії (через |)', cols), el('label', {}, 'Ціни рядків (через кому)', rows)),
        el('button', { onclick: () => this.fillBoard(bi) }, 'Створити порожні клітинки для всіх категорій і цін'));
    }
    box.append(this.rulesForm(b, 'Правила блоку'),
      el('div', { class: 'row' },
        el('button', { disabled: bi === 0, onclick: () => this.moveBlock(bi, -1) }, '↑'), el('button', { disabled: bi === this.pkg.blocks.length - 1, onclick: () => this.moveBlock(bi, 1) }, '↓'),
        el('button', { class: 'bad', onclick: async () => { if (await ask('Видалити блок?', 'Блок буде видалено разом з усіма питаннями.', 'Видалити', { danger: true })) { this.pkg.blocks.splice(bi, 1); this.sel = { kind: 'pkg' }; this.changed(); this.renderTree(); this.renderForm(); } } }, 'Видалити блок')),
      this.rawJson(Object.fromEntries(Object.entries(b).filter(([k]) => k !== 'questions')), v => { const qs = b.questions; for (const k of Object.keys(b)) delete b[k]; Object.assign(b, v); if (qs) b.questions = qs; }));
    return box;
  },
  questionForm(bi, qi) {
    const b = this.pkg.blocks[bi], q = b.questions[qi];
    const type = q.type || 'buzzer';
    const box = el('div', {}, el('h2', {}, `Питання ${qi + 1} · блок ${bi + 1}`),
      el('div', { class: 'grid2' }, this.text(q, 'id', 'id'), this.select(q, 'type', 'Тип', BRPack.TYPES.map(t => [t, QTYPE_UA[t]]), 'buzzer'),
        this.text(q, 'title', 'Заголовок (видно на екрані)'), this.text(q, 'category', 'Категорія'),
        b.kind === 'board' ? this.select(q, 'col', 'Категорія табло', (b.columns || []).map((c, i) => [i, c]), 0) : this.text(q, 'price', 'Ціна (бали)', { type: 'number' }),
        b.kind === 'board' ? this.select(q, 'row', 'Рядок (ціна)', (b.rows || []).map((r, i) => [i, String(r)]), 0) : null,
        b.kind === 'board' ? this.text(q, 'price', 'Ціна (порожньо — ціна рядка)', { type: 'number' }) : null),
      this.text(q, 'text', 'Текст питання', { area: true, rows: 4 }), this.text(q, 'answer', 'Відповідь (бачить лише ведучий до показу)', { area: true, rows: 2 }),
      this.text(q, 'notes', 'Нотатки ведучого (ніколи не показуються)', { area: true, rows: 2 }), this.text(q, 'props', 'Реквізит', {}));
    // board selects store strings: normalize to numbers
    if (typeof q.col === 'string') q.col = Number(q.col);
    if (typeof q.row === 'string') q.row = Number(q.row);
    if (type === 'cascade') {
      q.clues = q.clues || [{ text: '', price: 300 }, { text: '', price: 200 }, { text: '', price: 100 }];
      const list = el('div');
      q.clues.forEach((c, i) => list.append(el('div', { class: 'row' }, el('span', {}, `${i + 1}.`), el('div', { class: 'grow' }, this.text(c, 'text', 'Підказка')), this.text(c, 'price', 'Ціна', { type: 'number' }),
        el('button', { class: 'small bad', onclick: () => { q.clues.splice(i, 1); this.changed(); this.renderForm(); } }, '×'))));
      box.append(el('h3', {}, 'Підказки (від найдорожчої)'), list, el('button', { disabled: q.clues.length >= 8, onclick: () => { q.clues.push({ text: '', price: 0 }); this.changed(); this.renderForm(); } }, '+ підказка'));
    }
    if (type === 'numeric') {
      const aw = el('input', { value: (q.awards || []).join(', '), placeholder: 'напр. 300, 200, 100' });
      aw.addEventListener('change', () => { q.awards = aw.value.split(/[,;\s]+/).filter(Boolean).map(Number); if (!q.awards.length) delete q.awards; this.changed(); });
      box.append(el('div', { class: 'grid2' }, this.text(q, 'target', 'Правильне число', { type: 'number' }), el('label', {}, 'Бали за місця (1-ше, 2-ге, …)', aw)));
    }
    if (type === 'auction') {
      q.auction = q.auction || {};
      box.append(el('div', { class: 'grid2' },
        this.select(q.auction, 'stake', 'Ставка', [['points', 'балами'], ['count', 'кількістю відповідей']], 'points'),
        this.select(q.auction, 'win', 'Виграш', [['bid', 'ставка'], ['price', 'ціна питання'], ['price+bid', 'ціна + ставка']], 'bid'),
        this.text(q.auction, 'min', 'Мін. ставка', { type: 'number' }), this.text(q.auction, 'max', 'Макс. ставка', { type: 'number' }), this.text(q.auction, 'lose', 'Втрата при невдачі (count)', { type: 'number' })));
    }
    box.append(this.mediaForm(q), this.rulesForm(q, 'Правила саме цього питання'),
      el('div', { class: 'row' },
        el('button', { disabled: qi === 0, onclick: () => this.moveQuestion(bi, qi, -1) }, '↑'), el('button', { disabled: qi === b.questions.length - 1, onclick: () => this.moveQuestion(bi, qi, 1) }, '↓'),
        el('button', { onclick: () => this.duplicate(bi, qi) }, 'Дублювати'),
        el('button', { class: 'bad', onclick: () => { b.questions.splice(qi, 1); this.sel = { kind: 'block', b: bi }; this.changed(); this.renderTree(); this.renderForm(); } }, 'Видалити')),
      this.rawJson(q, v => { for (const k of Object.keys(q)) delete q[k]; Object.assign(q, v); }));
    return box;
  },
  mediaForm(q) {
    const list = el('div');
    (q.media || []).forEach((m, i) => {
      const row = el('div', { class: 'row' }, el('span', { class: 'pill' }, m.type), el('span', { class: 'grow' }, m.src || (m.sha256 || '').slice(0, 12)),
        this.select(m, 'show', 'Коли', [['question', 'з питанням'], ['answer', 'з відповіддю'], ['host', 'лише ведучому']], 'question'),
        el('button', { class: 'small bad', onclick: () => { q.media.splice(i, 1); if (!q.media.length) delete q.media; this.changed(); this.renderForm(); } }, '×'));
      Media.get(m.sha256).then(b => { if (!b && m.sha256) row.append(el('span', { class: 'pill warn' }, 'файлу немає на цьому ПК')); });
      list.append(row);
    });
    const file = el('input', { type: 'file', accept: 'image/*,audio/*,video/*' });
    file.addEventListener('change', async () => {
      const f = file.files[0]; if (!f) return;
      const hash = await Media.put(f);
      const type = f.type.startsWith('image') ? 'image' : f.type.startsWith('audio') ? 'audio' : 'video';
      q.media = q.media || []; q.media.push({ type, src: 'media/' + f.name, sha256: hash });
      this.changed(); this.renderForm();
    });
    return el('details', { open: !!(q.media && q.media.length) }, el('summary', {}, `Медіа (${(q.media || []).length})`),
      el('p', { class: 'muted' }, 'Файли зберігаються в браузері цього комп\'ютера (за SHA-256), не на лампі. На інших комп\'ютерах додайте ті самі файли — вони впізнаються за хешем.'), list, file);
  },
  // ---------------------------------------------------------------- structure ops
  uniqueId(prefix) { const used = new Set(); for (const b of this.pkg.blocks) for (const q of b.questions || []) used.add(q.id); let i = 1; while (used.has(prefix + i)) i++; return prefix + i; },
  addBlock() {
    const used = new Set(this.pkg.blocks.map(b => b.id)); let i = this.pkg.blocks.length + 1; while (used.has('b' + i)) i++;
    this.pkg.blocks.push({ id: 'b' + i, title: `Блок ${i}`, kind: 'sequence', questions: [] });
    this.sel = { kind: 'block', b: this.pkg.blocks.length - 1 }; this.changed(); this.renderTree(); this.renderForm();
  },
  addQuestion(bi) {
    const b = this.pkg.blocks[bi]; b.questions = b.questions || [];
    const q = { id: this.uniqueId('q'), type: 'buzzer', text: '', answer: '' };
    if (b.kind === 'board') { const free = this.freeCell(b); if (!free) { notify('Табло заповнене', 'Усі клітинки табло зайняті. Додайте категорію або рядок цін.'); return; } q.col = free[0]; q.row = free[1]; } else q.price = 1;
    b.questions.push(q); this.sel = { kind: 'q', b: bi, q: b.questions.length - 1 }; this.changed(); this.renderTree(); this.renderForm();
  },
  freeCell(b) {
    const used = new Set((b.questions || []).map(q => q.col + ',' + q.row));
    for (let c = 0; c < (b.columns || []).length; c++) for (let r = 0; r < (b.rows || []).length; r++) if (!used.has(c + ',' + r)) return [c, r];
    return null;
  },
  fillBoard(bi) {
    const b = this.pkg.blocks[bi]; b.questions = b.questions || [];
    let cell; while ((cell = this.freeCell(b))) b.questions.push({ id: this.uniqueId(`${b.id}c`), col: cell[0], row: cell[1], type: 'buzzer', text: '', answer: '' });
    this.changed(); this.renderTree();
  },
  duplicate(bi, qi) {
    const b = this.pkg.blocks[bi], copy = JSON.parse(JSON.stringify(b.questions[qi]));
    copy.id = this.uniqueId('q');
    if (b.kind === 'board') { const free = this.freeCell(b); if (!free) { notify('Табло заповнене', 'Немає вільної клітинки для копії.'); return; } copy.col = free[0]; copy.row = free[1]; }
    b.questions.splice(qi + 1, 0, copy); this.sel = { kind: 'q', b: bi, q: qi + 1 }; this.changed(); this.renderTree(); this.renderForm();
  },
  moveBlock(bi, d) { const a = this.pkg.blocks; [a[bi], a[bi + d]] = [a[bi + d], a[bi]]; this.sel = { kind: 'block', b: bi + d }; this.changed(); this.renderTree(); this.renderForm(); },
  moveQuestion(bi, qi, d) { const a = this.pkg.blocks[bi].questions; [a[qi], a[qi + d]] = [a[qi + d], a[qi]]; this.sel = { kind: 'q', b: bi, q: qi + d }; this.changed(); this.renderTree(); this.renderForm(); },
  // ---------------------------------------------------------------- save
  async save() {
    this.revalidate(); this.renderStatus();
    if (this.check.errors.length) { notify('Виправте помилки перед збереженням', this.check.errors.slice(0, 15).join('\n')); return; }
    const id = this.pkg.id;
    // Overwriting a different scenario with the same id needs confirmation.
    const lib = await BR.json('GET', 'scenarios');
    const existing = (lib.scenarios || []).find(s => s.id === id);
    let base = this.remoteId === id ? this.baseRev : null;
    if (existing && this.remoteId !== id && !await ask('Замінити сценарій на лампі?', `На лампі вже є сценарій «${(existing.meta || {}).title || id}» з таким самим ідентифікатором.`, 'Замінити', { danger: true })) return;
    if (existing && base === null) base = existing.meta.rev;
    const r = await BR.upload(id, BRPack.toJsonl(this.pkg), base);
    if (r.ok) {
      this.baseRev = r.rev; this.remoteId = id; this.dirty = false; localStorage.removeItem('br.draft');
      toast(`Збережено на лампу: ${r.questions} питань, версія ${r.rev}`); this.render();
    } else if (r.err === 'conflict') {
      if (await ask('Сценарій змінено на іншому пристрої', `На лампі вже версія ${r.rev}. Перезаписати її вашою? «Скасувати» залишить вашу копію в редакторі без змін.`, 'Перезаписати', { danger: true })) { this.baseRev = r.rev; this.save(); }
    } else notify('Лампа не прийняла сценарій', `${explain(r)}${r.line ? ` (рядок ${r.line})` : ''}`);
  }
};
window.Editor = Editor;
window.addEventListener('beforeunload', e => { if (Editor.dirty) { e.preventDefault(); e.returnValue = ''; } });
