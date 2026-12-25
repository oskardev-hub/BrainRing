// BrainRing game editor. Edits the package object in place, so any field the
// editor does not show (future versions, AI tools, "ext") is kept as is.
// People see rounds, questions, teams and cards; ids are made automatically.
'use strict';
const TYPE_INFO = {
  buzzer: ['Хто перший', 'Тиснуть кнопки, відповідає найшвидший'],
  cascade: ['Підказки', 'Підказки відкриваються по одній, ціна падає'],
  written: ['Письмово', 'Усі пишуть відповідь, ведучий оцінює'],
  numeric: ['Число', 'Перемагає найближче число'],
  auction: ['Аукціон', 'Команди роблять ставки'],
  manual: ['Ведучий оцінює', 'Без кнопок, бали ставить ведучий'],
  info: ['Заставка', 'Текст або картинка без балів']
};
const ROUND_KIND = { sequence: 'Питання по черзі', board: 'Поле з темами й цінами', info: 'Заставка' };
const CARD_EFFECTS = [['block', 'Блокує суперників'], ['multiplier', 'Множить бали'], ['extraAttempt', 'Друга спроба'], ['shield', 'Без штрафу'], ['extraTime', 'Додатковий час'], ['consult', 'Допомога наставника'], ['bonus', 'Бонус балів'], ['manual', 'Ведучий вирішує сам']];
// Friendly rule controls: [key, label, kind, options]
const RULE_FIELDS = [
  ['captureSeconds', 'Час на натискання, с', 'int', null, '0 — без обмеження'],
  ['answerSeconds', 'Час на відповідь, с', 'int'],
  ['falseStart', 'Натиснули до сигналу', 'enum', [['ignore', 'Нічого не стається'], ['block', 'Команда пропускає питання'], ['penalty', 'Штраф'], ['block+penalty', 'Пропуск і штраф']]],
  ['falseStartPenalty', 'Штраф за фальстарт, балів', 'int'],
  ['wrong', 'За неправильну відповідь', 'enumint', [['none', 'Нічого'], ['price', 'Мінус ціна питання']], 'або число балів'],
  ['attempts', 'Спроб на команду за коло', 'int', null, '0 — без обмеження'],
  ['numericTie', 'Якщо числа однаково близькі', 'enum', [['all', 'Бали всім, хто розділив місце'], ['none', 'Нікому за це місце']]],
  ['chooser', 'Хто обирає питання на полі', 'enum', [['host', 'Ведучий'], ['lastCorrect', 'Хто правильно відповів'], ['rotate', 'Команди по черзі']]],
  ['writeSeconds', 'Час на письмову відповідь, с', 'int'],
  ['buzzer', 'Кнопки', 'bool', [[true, 'Приймають відповіді'], [false, 'Вимкнені']]],
  ['reveal', 'Коли зал бачить текст', 'enum', [['onSelect', 'Одразу'], ['onOpen', 'Коли відкриті кнопки'], ['manual', 'Коли покаже ведучий']]]
];
// Clues set aside while a cascade question is switched to another type.
const parkedClues = new WeakMap();
const Editor = {
  pkg: null, sel: { kind: 'pkg' }, baseRev: null, remoteId: null, file: null, dirty: false, check: { errors: [], warnings: [] }, timer: null,
  revision: 0, saving: false, draftFailed: false, draftChecked: false, mediaBusy: false,
  // An unsaved game survives a reload: bring it back once, so the «Редактор»
  // tab is visible right away instead of only after «Створити нову».
  restoreDraft() {
    if (this.pkg || this.draftChecked) return;
    this.draftChecked = true;
    let draft = null; try { draft = localStorage.getItem('br.scenarios.draft'); } catch (e) { this.draftFailed = true; }
    if (draft) { try {
      const d = JSON.parse(draft);
      if (!this.editableShape(d.pkg)) throw Error('draft');
      this.pkg = d.pkg; this.baseRev = d.baseRev; this.remoteId = d.remoteId; this.dirty = true;
    } catch (e) { this.draftFailed = true; toast('Не вдалося відкрити збережену чернетку.', 5000, 'bad'); } }
  },
  show() {
    this.restoreDraft();
    if (!this.pkg) this.pkg = BRPack.newPackage(this.freshId(), 'Нова гра');
    this.render();
  },
  editableShape(p) { try { this.checkFormShape(p); return Array.isArray(p.blocks); } catch (e) { return false; } },
  // A short unique id for a new game (the lamp library is keyed by it).
  freshId() {
    const taken = new Set(((typeof App !== 'undefined' && App.library && App.library.scenarios) || []).map(g => g.id));
    let id; do { id = 'gra-' + Math.random().toString(36).slice(2, 8); } while (taken.has(id));
    return id;
  },
  // force: open a package with errors so they can be fixed here.
  async load(pkg, baseRev, file, remoteId, force) {
    if (this.mediaBusy) { toast('Дочекайтеся, поки редактор додасть файли.'); return false; }
    if (!this.editableShape(pkg)) { await notify('Файл не відкривається в редакторі', 'Структура гри пошкоджена: немає списку раундів.'); return false; }
    const v = BRPack.validate(pkg);
    if (v.errors.length && !force) { await notify('У грі є помилки', v.errors.slice(0, 12).join('\n')); return false; }
    if (this.dirty && this.pkg && this.pkg !== pkg && !await ask('Відкрити іншу гру?', 'У редакторі є незбережені зміни. Вони будуть втрачені.', 'Відкрити', { danger: true })) return false;
    clearTimeout(this.timer); this.revision++;
    this.pkg = pkg; this.baseRev = baseRev; this.file = file; this.remoteId = remoteId || null; this.sel = { kind: 'pkg' }; this.dirty = !!file;
    this.persistDraft(); this.revalidate(); this.render(); return true;
  },
  async openRemote(id, rev) {
    const ticket = this.opening = {}, tab = App.tab;
    try {
      const text = await BR.scenario(id, { rev });
      if (this.opening !== ticket || App.tab !== tab || App.pairing) return;
      if (await this.load(BRPack.parse(text), rev, null, id, true)) showTab('editor');
    } catch (e) { if (this.opening === ticket && App.tab === tab && !App.pairing) notify('Не вдалося відкрити гру', e.message); }
  },
  changed(tree) {
    this.dirty = true; this.revision++;
    this.refreshAdvanced?.();
    clearTimeout(this.timer);
    this.timer = setTimeout(() => { this.revalidate(); this.persistDraft(); this.renderStatus(); if (tree !== false) this.renderTree(); }, 300);
  },
  persistDraft() {
    try {
      if (this.dirty) localStorage.setItem('br.scenarios.draft', JSON.stringify({ pkg: this.pkg, baseRev: this.baseRev, remoteId: this.remoteId }));
      else localStorage.removeItem('br.scenarios.draft');
      this.draftFailed = false;
    } catch (e) { this.draftFailed = true; }
  },
  revalidate() { this.check = BRPack.validate(this.pkg); },
  go(sel) {
    this.sel = sel; this.renderTree(); this.renderForm();
    const f = document.getElementById('edForm'); if (!f) return;
    f.focus({ preventScroll: true });
    const top = f.getBoundingClientRect().top;
    if (top < document.querySelector('header.top').offsetHeight || top > innerHeight * .5) f.scrollIntoView({ block: 'start' });
  },
  // ---------------------------------------------------------------- layout
  render() {
    const root = document.getElementById('tab-editor');
    this.clearPreviews();
    this.revalidate();
    const title = el('input', { class: 'ed-title', value: this.pkg.title || '', placeholder: 'Назва гри', 'aria-label': 'Назва гри', maxlength: 120 });
    title.addEventListener('input', () => {
      this.pkg.title = title.value;
      const name = root.querySelector('#edForm [aria-label="Назва гри"]');
      if (name) name.value = title.value;
      this.changed(false);
    });
    root.replaceChildren(
      el('div', { class: 'panel ed-head' }, title, el('span', { id: 'edStatus', role: 'status' }),
        el('button', { class: 'primary', id: 'edSave', onclick: () => this.save() }, 'Зберегти на лампу'),
        el('button', { id: 'edExport', onclick: () => this.exportFile(), title: 'Файл .brainring із медіа для іншого пристрою' }, 'Зберегти файл гри'),
        el('button', { class: 'ghost', onclick: () => this.closeEditor() }, 'Закрити')),
      el('div', { id: 'edChecks' }),
      el('div', { class: 'editor' }, el('nav', { class: 'panel tree', id: 'edTree', 'aria-label': 'Частини гри' }),
        el('div', { class: 'panel ed-form', id: 'edForm', tabindex: '-1', role: 'region', 'aria-label': 'Редагування гри' })));
    this.renderStatus(); this.renderTree(); this.renderForm();
  },
  async closeEditor() {
    if (this.dirty && !await ask('Закрити без збереження?', 'Зміни залишаться чернеткою на цьому комп\'ютері, але не потраплять на лампу.', 'Закрити')) return;
    showTab('game');
  },
  async exportFile() {
    this.revalidate();
    if (this.check.errors.length && !await ask('У грі є помилки', 'Файл збережеться, але лампа не прийме гру, доки помилки не виправлено.', 'Зберегти файл')) return;
    return fileAction(() => saveGameFile(this.pkg));
  },
  renderStatus() {
    const s = document.getElementById('edStatus'); if (!s) return;
    const { errors, warnings } = this.check;
    s.className = 'pill ' + (errors.length ? 'bad' : this.dirty ? 'warn' : 'ok');
    s.textContent = errors.length ? `${plural(errors.length, 'помилка', 'помилки', 'помилок')}` : this.dirty ? 'Є незбережені зміни' : 'Збережено';
    if (this.mediaBusy) { s.className = 'pill warn'; s.textContent = 'Додаємо файли…'; }
    document.getElementById('edExport').disabled = this.mediaBusy;
    const save = document.getElementById('edSave'); if (save) { save.disabled = this.saving || this.mediaBusy; save.textContent = this.saving ? 'Зберігаємо…' : 'Зберегти на лампу'; }
    const c = document.getElementById('edChecks');
    c.replaceChildren(errors.length ? el('details', { class: 'panel banner bad' }, el('summary', {}, `Що виправити (${errors.length})`), el('ul', { class: 'errors' }, errors.slice(0, 30).map(e => this.problemItem(e)))) : '',
      warnings.length && !errors.length ? el('details', { class: 'panel' }, el('summary', { class: 'muted' }, `Варто перевірити (${warnings.length})`), el('ul', { class: 'warnings' }, warnings.slice(0, 30).map(e => this.problemItem(e)))) : '',
      this.draftFailed ? el('p', { class: 'banner warn' }, 'Браузер не зберіг чернетку. Збережіть файл гри перед закриттям сторінки.') : '');
  },
  // A problem names its round and question: one click opens that place.
  problemItem(text) {
    const m = /^Раунд (\d+)[^:]*?(?:, питання (\d+))?:/.exec(text);
    const b = m ? Number(m[1]) - 1 : -1, q = m && m[2] ? Number(m[2]) - 1 : -1;
    const blocks = this.pkg?.blocks || [];
    if (!blocks[b]) return el('li', {}, text);
    const target = q >= 0 && blocks[b].questions?.[q] ? { kind: 'q', b, q } : { kind: 'block', b };
    return el('li', {}, el('button', { class: 'link-button', type: 'button', onclick: () => this.go(target) }, text));
  },
  renderTree() {
    const t = document.getElementById('edTree'); if (!t) return;
    const p = this.pkg, sel = this.sel;
    // Board cells are selected on the board, not in a second tree of questions.
    const same = s => JSON.stringify(s) === JSON.stringify(sel) ||
      (s.kind === 'block' && sel.kind === 'q' && s.b === sel.b && p.blocks[s.b].kind === 'board');
    const node = (label, s, cls, count) => el('button', { class: (cls || '') + (same(s) ? ' sel' : ''), 'aria-current': same(s) ? 'true' : null, onclick: () => this.go(s) }, label, count !== undefined ? el('span', { class: 'count' }, String(count)) : null);
    t.replaceChildren(node('Гра й команди', { kind: 'pkg' }), node('Правила', { kind: 'rules' }), node('Карти', { kind: 'abilities' }, '', (p.abilities || []).length), node('Фінал і призи', { kind: 'final' }),
      el('div', { class: 'tree-head' }, 'Раунди'));
    (p.blocks || []).forEach((b, bi) => {
      const n = (b.questions || []).length, kind = b.kind || 'sequence';
      t.append(node(el('span', {}, el('span', { class: 'num' }, `${bi + 1}`), b.title || `Раунд ${bi + 1}`), { kind: 'block', b: bi }, 'round', kind === 'info' ? undefined : n));
      if (kind === 'sequence' && (sel.b === bi)) (b.questions || []).forEach((q, qi) => t.append(node(el('span', {}, el('span', { class: 'num' }, `${qi + 1}.`), this.preview(q)), { kind: 'q', b: bi, q: qi }, 'q')));
    });
    t.append(el('button', { class: 'q add', onclick: () => this.addBlock() }, '+ Раунд'));
    this.showCurrentSection();
  },
  showCurrentSection() {
    if (innerWidth > 860) return;
    const nav = document.getElementById('edTree'), active = nav?.querySelector('.sel');
    if (!active) return;
    const track = nav.getBoundingClientRect(), box = active.getBoundingClientRect();
    // Do not use scrollIntoView: updating a label while typing must not move the page.
    if (box.left < track.left || box.right > track.right) nav.scrollLeft += box.left - track.left - 8;
  },
  preview(q) {
    const text = q.title || (q.text || '').replace(/\s+/g, ' ').trim().slice(0, 48) || q.clues?.[0]?.text;
    if (text) return text;
    const media = q.media?.find(m => !m.show || m.show === 'question');
    if (media) return media.alt || ({ image: 'Зображення', audio: 'Аудіо', video: 'Відео', text: 'Текст' }[media.type] || 'Медіа');
    if (q.type === 'numeric' && Number.isFinite(q.target)) return 'Числове питання';
    return 'Без тексту';
  },
  renderForm() {
    const f = document.getElementById('edForm'); if (!f) return;
    this.clearPreviews(f); this.refreshAdvanced = null;
    const s = this.sel, b = s.b !== undefined ? this.pkg.blocks[s.b] : null;
    if (s.kind === 'pkg') f.replaceChildren(this.pkgForm());
    else if (s.kind === 'rules') f.replaceChildren(el('h2', {}, 'Правила гри'), el('p', { class: 'muted' }, 'Діють для всієї гри. Окремий раунд чи питання може мати свої — у їхніх налаштуваннях.'), this.rulesForm(this.pkg, true));
    else if (s.kind === 'abilities') f.replaceChildren(this.abilitiesForm());
    else if (s.kind === 'final') f.replaceChildren(this.finalForm());
    else if (s.kind === 'block' && b) f.replaceChildren(this.blockForm(s.b));
    else if (s.kind === 'q' && b && b.questions && b.questions[s.q]) f.replaceChildren(this.questionForm(s.b, s.q));
    else { this.sel = { kind: 'pkg' }; f.replaceChildren(this.pkgForm()); }
  },
  // ---------------------------------------------------------------- field helpers
  text(obj, key, label, opts) {
    opts = opts || {};
    const input = opts.area ? el('textarea', { rows: opts.rows || 3 }) : el('input', { type: opts.type || 'text', inputmode: opts.type === 'number' ? 'numeric' : null });
    if (opts.placeholder) input.placeholder = opts.placeholder;
    input.setAttribute('aria-label', label);
    input.value = obj[key] !== undefined && obj[key] !== null ? obj[key] : '';
    input.addEventListener('input', () => {
      let v = input.value;
      if (opts.type === 'number') v = v.trim() === '' ? undefined : Number(v.replace(',', '.'));
      if (v === '' || v === undefined || (typeof v === 'number' && !isFinite(v))) delete obj[key]; else obj[key] = v;
      if (opts.after) opts.after();
      this.changed(opts.tree);
    });
    return el('label', { class: opts.cls || null }, label, input, opts.hint ? el('small', { class: 'muted' }, opts.hint) : null);
  },
  choice(obj, key, label, options, def, after, allow) {
    const cur = obj[key] === undefined ? def : obj[key];
    const s = el('select', { 'aria-label': label }, options.map(([v, t], i) => el('option', { value: String(i), selected: cur === v }, t)));
    s.addEventListener('change', () => {
      const value = options[s.selectedIndex][0];
      if (allow && !allow(value)) { s.selectedIndex = options.findIndex(([v]) => v === cur); return; }
      if (value === def && def !== undefined) delete obj[key]; else obj[key] = value;
      this.changed(); if (after) after();
    });
    return el('label', {}, label, s);
  },
  toggle(obj, key, label) {
    const c = el('input', { type: 'checkbox', checked: !!obj[key] });
    c.addEventListener('change', () => { if (c.checked) obj[key] = true; else delete obj[key]; this.changed(); });
    return el('label', { class: 'inline check-line' }, c, label);
  },
  // Rules as plain controls. inherit=false (game level) shows the lamp defaults as "звичайно".
  rulesForm(owner, top) {
    const rules = owner.rules || {};
    const box = el('div', { class: 'grid2' });
    const set = (k, v) => { owner.rules = owner.rules || {}; if (v === undefined) delete owner.rules[k]; else owner.rules[k] = v; if (!Object.keys(owner.rules).length) delete owner.rules; this.changed(false); };
    for (const [k, label, kind, options, hint] of RULE_FIELDS) {
      const empty = top ? 'Як зазвичай' : 'Як у грі';
      let input;
      if (kind === 'int') {
        input = el('input', { type: 'number', min: 0, value: rules[k] !== undefined ? rules[k] : '', placeholder: empty });
        input.addEventListener('change', () => set(k, input.value === '' ? undefined : Math.max(0, Math.round(Number(input.value)) || 0)));
      } else if (kind === 'enumint') {
        const amounts = [...new Set([50, 100, 200, 300].concat(Number.isInteger(rules[k]) ? [rules[k]] : []))].sort((x, y) => x - y);
        const opts = options.concat(amounts.map(n => [n, `Мінус ${n} балів`]));
        input = el('select', {}, el('option', { value: '' }, empty), opts.map(([v, t], i) => el('option', { value: String(i), selected: rules[k] === v }, t)));
        input.addEventListener('change', () => set(k, input.value === '' ? undefined : opts[Number(input.value)][0]));
      } else {
        input = el('select', {}, el('option', { value: '' }, empty), options.map(([v, t], i) => el('option', { value: String(i), selected: rules[k] === v }, t)));
        input.addEventListener('change', () => set(k, input.value === '' ? undefined : options[Number(input.value)][0]));
      }
      box.append(el('label', {}, label, input, hint ? el('small', { class: 'muted' }, hint) : null));
    }
    return box;
  },
  advanced(read, apply, extra) {
    const area = el('textarea', { rows: 10, spellcheck: 'false', class: 'mono', 'aria-label': 'Параметри JSON' });
    const current = () => JSON.stringify(read(), null, 2);
    let base = current(); area.value = base;
    // Follow the normal form until the host starts a separate raw edit.
    // Then keep both versions rather than overwriting either implicitly.
    this.refreshAdvanced = () => { if (area.value === base) { base = current(); area.value = base; } };
    return el('details', { class: 'advanced' }, el('summary', {}, 'Для досвідчених'), extra || null, area,
      el('small', { class: 'muted' }, 'Зміни в JSON потраплять у форму після «Застосувати».'),
      el('button', { class: 'small', onclick: async () => { try {
        const raw = area.value, shown = current();
        if (raw === base || raw === shown) { base = shown; area.value = base; return; }
        const value = JSON.parse(raw);
        this.checkFormShape(value);
        if (shown !== base && !await ask('Замінити також зміни у формі?',
          'Після початку редагування JSON змінилися й поля форми. Застосування замінить їх версією з JSON. Скасування залишить обидва варіанти.',
          'Застосувати JSON', {danger:true})) return;
        if (!area.isConnected || current() !== shown || area.value !== raw) return;
        apply(value); this.changed(); this.renderForm();
        const title = document.querySelector('.ed-title'); if (title) title.value = this.pkg.title || '';
      } catch (e) { notify('Помилка в тексті JSON', e.message); } } }, 'Застосувати'));
  },
  replaceFields(obj, value) {
    for (const k of Object.keys(obj)) delete obj[k];
    for (const [k, v] of Object.entries(value)) Object.defineProperty(obj, k, { value: v, writable: true, configurable: true, enumerable: true });
  },
  checkFormShape(value) {
    if (!value || typeof value !== 'object' || Array.isArray(value)) throw Error('Потрібен JSON-об’єкт, не список або порожнє значення.');
    // A block card's "questions" is a count, a round's is a list.
    for (const key of ['blocks', 'questions', 'abilities', 'teams', 'media', 'clues', 'members']) if (value[key] !== undefined && !(key === 'questions' && typeof value[key] === 'number')) {
      if (!Array.isArray(value[key])) throw Error(key + ': потрібен список');
      value[key].forEach(v => { if (key !== 'teams' || typeof v !== 'string') this.checkFormShape(v); });
    }
    for (const key of ['columns', 'rows', 'awards', 'types']) if (value[key] !== undefined && !Array.isArray(value[key])) throw Error(key + ': потрібен список');
    for (const key of ['rules', 'auction', 'final']) if (value[key] !== undefined && (!value[key] || typeof value[key] !== 'object' || Array.isArray(value[key]))) throw Error(key + ': потрібен об’єкт');
  },
  clearPreviews(root = document.getElementById('edForm')) {
    if (!root) return;
    for (const node of root.querySelectorAll('video[src^="blob:"],img[src^="blob:"]')) {
      const src = node.src;
      node.pause?.(); node.removeAttribute('src'); node.load?.();
      URL.revokeObjectURL(src);
    }
  },
  async localPreview(m, node, missing) {
    const url = await Media.url(m).catch(() => null);
    if (!node.isConnected || node.closest('.hidden')) {
      if (url) URL.revokeObjectURL(url);
    } else if (url) node.src = url;
    else missing();
  },
  async addFiles(work) {
    if (this.mediaBusy) return toast('Попередні файли ще додаються. Зачекайте й повторіть.');
    this.mediaBusy = true; this.renderStatus();
    try { await work(); }
    catch (e) { notify('Не вдалося додати медіа', 'Виберіть файл ще раз або спробуйте інший формат.'); }
    finally { this.mediaBusy = false; this.renderStatus(); }
  },
  // One picture (logo, team photo, prize): shows it, lets the host replace it.
  picture(obj, key, label) {
    const box = el('div', { class: 'pic-field' });
    const draw = () => {
      const m = obj[key];
      this.clearPreviews(box);
      const thumb = el('div', { class: 'thumb' }, '🖼');
      const info = el('div', { class: 'muted small-text' }, m ? Media.filename(m.src) || 'файл' : 'Не вибрано');
      if (m) {
        const missing = () => { this.clearPreviews(thumb); thumb.replaceChildren('🖼'); info.classList.add('bad'); info.textContent = 'Фото недоступне на цьому пристрої'; };
        const img = el('img', { alt: '', onerror: missing });
        thumb.replaceChildren(img); this.localPreview(m, img, missing);
      }
      box.replaceChildren(thumb, el('div', { class: 'grow' }, el('b', {}, label), info),
        this.mediaPicker(async f => {
          // accept= only filters the picker, it does not validate a replacement.
          const img = new Image(), url = URL.createObjectURL(f);
          try {
            if (!f.type.startsWith('image/') || f.size > 512 * 1024 * 1024) throw Error();
            img.src = url;
            await img.decode();
          } catch {
            notify('Не вдалося відкрити зображення', 'Виберіть справне фото або логотип, наприклад у форматі PNG чи JPEG.');
            return;
          } finally { URL.revokeObjectURL(url); }
          const ref = await this.storeMedia(f);
          if (ref) { obj[key] = ref; this.changed(false); draw(); }
        }, 'image/*', m ? 'Замінити' : 'Вибрати'),
        m ? el('button', { class: 'small ghost', onclick: () => { delete obj[key]; this.changed(false); draw(); } }, 'Прибрати') : '');
    };
    draw();
    return box;
  },
  // The team's video for the hall: always visible on the team card. Shows the
  // file name, length and a silent preview; replace and remove in place.
  teamVideo(team, i) {
    const box = el('div', { class: 'video-field' });
    const draw = (busy) => {
      this.clearPreviews(box);
      const m = team.video && typeof team.video === 'object' && team.video.type === 'video' ? team.video : null;
      const pick = label => this.mediaPicker(async f => {
        draw('Зберігаємо відео на цьому комп’ютері…');
        try {
          const ref = await this.storeVideo(f);
          if (ref && this.pkg.teams?.includes(team)) { team.video = ref; this.changed(false); }
        } finally {
          if (box.isConnected) draw();
          else if (this.sel.kind === 'pkg' && App.tab === 'editor') this.renderForm();
        }
      }, 'video/*,.mp4,.webm,.mov,.m4v', label);
      if (busy) { box.replaceChildren(el('span', { class: 'spinner' }), el('div', { class: 'grow muted small-text' }, busy)); return; }
      if (!m) { box.replaceChildren(el('div', { class: 'grow muted small-text' }, 'Відео-представлення команди для екрана залу (необов’язково)'), pick('🎬 Завантажити відео')); return; }
      const name = Media.filename(m.src) || 'відео';
      const preview = el('video', { class: 'thumb', muted: '', preload: 'metadata', playsinline: '', 'aria-hidden': 'true' });
      preview.muted = true;
      const player = el('button', { class: 'preview-btn', type: 'button', disabled: true, 'aria-label': `Перегляд відео команди ${i + 1} без звуку`,
        'aria-pressed': 'false', title: 'Перегляд без звуку' }, preview);
      const info = el('div', { class: 'muted small-text' }, name);
      const unavailable = text => { player.disabled = true; info.textContent = name + ' · ' + text; info.classList.add('bad'); };
      const broken = () => unavailable('не відтворюється в цьому браузері');
      preview.addEventListener('loadedmetadata', () => {
        if (!preview.videoWidth) return broken();
        player.disabled = false;
        if (isFinite(preview.duration)) info.textContent = `${name} · ${clockText(preview.duration)}`;
      });
      preview.addEventListener('error', broken);
      for (const event of ['play','pause','ended']) preview.addEventListener(event, () => player.setAttribute('aria-pressed', String(!preview.paused)));
      player.addEventListener('click', () => {
        if (!preview.paused) return preview.pause();
        for (const other of document.querySelectorAll('.preview-btn video')) if (other !== preview) other.pause();
        preview.play().catch(e => { if (e.name !== 'AbortError') broken(); });
      });
      this.localPreview(m, preview, () => unavailable('файлу немає на цьому комп’ютері'));
      box.replaceChildren(player, el('div', { class: 'grow' }, el('b', {}, 'Відео команди'), info), pick('Замінити'),
        el('button', { class: 'small ghost', onclick: () => { delete team.video; this.changed(false); draw(); } }, 'Видалити'));
    };
    draw();
    return box;
  },
  // A video is accepted only if this browser can play it: the hall screen runs in the same browser.
  async storeVideo(file) {
    const ext = (file.name.split('.').pop() || '').toLowerCase();
    const type = file.type || { mp4: 'video/mp4', m4v: 'video/mp4', webm: 'video/webm', mov: 'video/quicktime', mkv: 'video/x-matroska' }[ext] || '';
    if (!/^video\//.test(type)) { notify('Це не відео', 'Виберіть відеофайл MP4, WebM або MOV.'); return null; }
    if (file.type !== type) file = new File([file], file.name, { type });
    if (type === 'video/mp4' && file.size <= 512 * 1024 * 1024) file = await repairMp4(file);
    if (!await playableVideo(file)) { notify('Відео не відтворюється', `Браузер не прочитав відеокадр «${file.name}». Перевірте, чи файл завантажено повністю. Розширення MP4 не гарантує сумісності. Збережіть відео у форматі MP4 (H.264 і AAC) або WebM і виберіть його знову.`); return null; }
    return this.storeMedia(file);
  },
  mediaPicker(onFile, accept, label) {
    const input = el('input', { type: 'file', accept, class: 'hidden-file' });
    input.addEventListener('change', () => { const f = input.files[0]; input.value = ''; if (f) this.addFiles(() => onFile(f)); });
    return el('label', { class: 'button small' }, label, input);
  },
  // Keeps the file on this device (by SHA-256); big photos are made lighter
  // first so the hall screen and the lamp relay stay fast.
  async storeMedia(file) {
    if (!/^(image|audio|video)\//.test(file.type) || !file.size || file.size > 512 * 1024 * 1024) { notify('Файл не підходить', 'Підходять картинки, звук і відео до 512 МБ.'); return null; }
    try {
      if (file.type.startsWith('image/') && file.type !== 'image/gif' && file.type !== 'image/svg+xml') file = await shrinkImage(file);
      const hash = await Media.put(file);
      if (BR.channel) BR.channel.postMessage({ media: Date.now() });
      const type = file.type.startsWith('image') ? 'image' : file.type.startsWith('audio') ? 'audio' : 'video';
      return { type, src: 'media/' + file.name, sha256: hash };
    } catch (e) { notify('Не вдалося зберегти файл', 'Перевірте вільне місце на диску. Файл не додано.'); return null; }
  },
  // ---------------------------------------------------------------- forms
  pkgForm() {
    const p = this.pkg;
    return el('div', {}, el('h2', {}, 'Гра'),
      el('div', { class: 'grid2' }, this.text(p, 'title', 'Назва гри', { tree: false, after: () => { document.querySelector('.ed-title').value = p.title || ''; } }), this.text(p, 'subtitle', 'Підзаголовок на заставці', { placeholder: 'напр. Фінал сезону' })),
      this.text(p, 'description', 'Опис для ведучого', { area: true, rows: 2 }),
      this.picture(p, 'logo', 'Логотип на заставці'),
      this.teamsForm(),
      this.advanced(() => Object.fromEntries(Object.entries(p).filter(([k]) => k !== 'blocks')), v => { const blocks = p.blocks; this.replaceFields(p, v); p.blocks = blocks; },
        this.text(p, 'id', 'Службова назва на лампі', { hint: 'Латиниця, до 15 символів. Інша назва — інша гра на лампі.' })));
  },
  teamsForm() {
    const p = this.pkg, teams = p.teams || [];
    const list = el('div', { class: 'team-edit-list' });
    teams.forEach((team, i) => {
      if (typeof team === 'string') teams[i] = team = { name: team };
      const color = el('input', { type: 'color', value: team.color || TEAM_PALETTE[i % TEAM_PALETTE.length], 'aria-label': `Колір команди ${i + 1}` });
      color.addEventListener('input', () => { team.color = color.value; this.changed(false); });
      const more = el('details', { class: 'team-more' }, el('summary', {}, 'Представлення: фото, склад, наставник'),
        this.picture(team, 'photo', 'Фото команди'),
        el('div', { class: 'grid2' }, this.text(team, 'captain', 'Капітан'), this.mentorField(team)),
        this.membersField(team));
      list.append(el('div', { class: 'team-edit', style: { '--c': team.color || TEAM_PALETTE[i % TEAM_PALETTE.length] } },
        el('div', { class: 'row' }, color, el('div', { class: 'grow' }, this.text(team, 'name', `Команда ${i + 1}`, { tree: false })),
          el('button', { class: 'small ghost', 'aria-label': `Видалити команду ${i + 1}`, onclick: () => { teams.splice(i, 1); if (!teams.length) delete p.teams; this.changed(false); this.renderForm(); } }, '×')),
        this.teamVideo(team, i), more));
    });
    return el('div', { class: 'section' }, el('h3', {}, 'Команди'),
      el('p', { class: 'muted' }, teams.length ? 'Ці команди гратимуть, коли ви запустите гру (їх можна змінити й перед стартом).' : 'Команд у грі немає — гратимуть ті, що вказані на головному екрані перед стартом.'),
      list, el('button', { class: 'small', disabled: teams.length >= 32, onclick: () => { (p.teams ||= []).push({ name: `Команда ${teams.length + 1}`, color: TEAM_PALETTE[teams.length % TEAM_PALETTE.length] }); this.changed(false); this.renderForm(); } }, '+ Команда'));
  },
  mentorField(team) {
    const input = el('input', { value: (team.mentor && team.mentor.name) || '', 'aria-label': 'Наставник' });
    input.addEventListener('input', () => {
      const name = input.value.trim();
      if (name) { team.mentor = team.mentor || {}; team.mentor.name = name; } else if (team.mentor) { delete team.mentor.name; if (!team.mentor.photo) delete team.mentor; }
      this.changed(false);
    });
    return el('label', {}, 'Наставник', input);
  },
  membersField(team) {
    // Plain names can be pasted in bulk. Keep imported photos and extension
    // data attached to individual records, never to a textarea line number.
    if (team.members?.some(m => Object.keys(m).some(k => k !== 'name'))) {
      const list = el('div', { class: 'cards-list' });
      const draw = () => {
        const members = team.members || [];
        list.replaceChildren(el('b', {}, 'Учасники'));
        members.forEach((m, i) => {
          const input = this.text(m, 'name', 'Учасник ' + (i + 1), { tree: false });
          if (m.photo) input.append(el('small', { class: 'muted' }, 'Фото: ' + (Media.filename(m.photo.src) || 'додано')));
          const remove = el('button', { class: 'small ghost', 'aria-label': 'Видалити учасника ' + (i + 1), onclick: async () => {
            if (!await ask('Видалити учасника?', (m.name || 'Учасник ' + (i + 1)) + ' і пов’язані дані зникнуть зі складу команди.', 'Видалити', { danger:true })) return;
            if (!list.isConnected || team.members?.[i] !== m) return;
            members.splice(i, 1);
            if (!members.length) delete team.members;
            this.changed(false); draw();
          } }, '×');
          list.append(el('div', { class: 'row' }, el('div', { class: 'grow' }, input), remove));
        });
        list.append(el('button', { class: 'small', disabled: members.length >= 16, onclick: () => {
          (team.members ||= []).push({ name: 'Учасник ' + (members.length + 1) });
          this.changed(false); draw();
          [...list.querySelectorAll('input')].pop()?.select();
        } }, '+ Учасник'));
      };
      draw(); return list;
    }
    const area = el('textarea', { rows: 3, placeholder: 'Кожен учасник з нового рядка' });
    area.value = (team.members || []).map(m => m.name || '').join('\n');
    area.addEventListener('input', () => {
      const names = area.value.split('\n').map(x => x.trim()).filter(Boolean);
      const old = team.members || [];
      team.members = names.map((name, i) => Object.assign({}, old[i] || {}, { name }));
      if (!team.members.length) delete team.members;
      this.changed(false);
    });
    return el('label', {}, 'Учасники', area);
  },
  abilitiesForm() {
    const p = this.pkg, abilities = p.abilities || [];
    const list = el('div', { class: 'cards-list' });
    abilities.forEach((a, i) => {
      const eff = a.effect || 'manual';
      const fields = [this.text(a, 'title', 'Назва карти'), this.choice(a, 'effect', 'Що робить', CARD_EFFECTS, undefined, () => { if (a.effect !== 'block') { delete a.target; delete a.questions; } this.renderForm(); })];
      fields.push(this.choice(a, 'public', 'Видно на екрані', [[true, 'Так'], [false, 'Ні']], true));
      if (eff === 'block') fields.push(this.choice(a, 'target', 'Кого блокує', [['others', 'Усіх суперників'], ['chosen', 'Одну обрану команду']], 'others'), this.text(a, 'questions', 'На скільки питань', { type: 'number', placeholder: '1' }));
      if (['multiplier', 'extraTime', 'consult', 'bonus'].includes(eff)) fields.push(this.text(a, 'value', { multiplier: 'У скільки разів', extraTime: 'Скільки секунд', consult: 'Скільки секунд', bonus: 'Скільки балів' }[eff], { type: 'number' }));
      fields.push(this.text(a, 'cost', 'Ціна в балах', { type: 'number', placeholder: 'безкоштовно' }), this.text(a, 'grant', 'Кожна команда має на старті', { type: 'number', placeholder: '0' }), this.text(a, 'limit', 'Найбільше на команду', { type: 'number', placeholder: 'без обмеження' }));
      list.append(el('div', { class: 'card-item editor-card' }, el('div', { class: 'grid2 grow' }, fields), this.text(a, 'description', 'Опис для ведучого', { area: true, rows: 2, cls: 'wide' }),
        el('button', { class: 'small ghost', onclick: () => { abilities.splice(i, 1); if (!abilities.length) delete p.abilities; this.changed(); this.renderForm(); } }, 'Видалити карту')));
    });
    return el('div', {}, el('h2', {}, 'Карти'), el('p', { class: 'muted' }, 'Карти команди купують за бали або отримують на старті. Лампа сама рахує їхню дію.'), list,
      el('button', { class: 'small', disabled: abilities.length >= 12, onclick: () => { (p.abilities ||= []).push({ id: this.uniqueAbility(), title: 'Нова карта', effect: 'block' }); this.changed(); this.renderForm(); } }, '+ Карта'));
  },
  uniqueAbility() { const used = new Set(this.pkg.abilities.map(a => a.id)); let i = 1; while (used.has('card' + i)) i++; return 'card' + i; },
  finalForm() {
    const p = this.pkg, f = p.final || {}, prizes = f.prizes || [];
    const commit = () => {
      if (prizes.length) f.prizes = prizes; else delete f.prizes;
      if (Object.keys(f).length) p.final = f; else delete p.final;
    };
    const list = el('div', { class: 'cards-list' });
    // One place may win several things (a Bible and a hoodie), so the host picks the place.
    const add = place => {
      const next = prizes.findIndex(p => p.place > place);
      prizes.splice(next < 0 ? prizes.length : next, 0, { place, title: '' });
      commit(); this.changed(); this.renderForm();
    };
    const top = Math.min(32, Math.max(4, ...prizes.map(p => p.place || 0)) + 1);
    const move = (prize, place) => {
      prize.place = place; prizes.sort((a, b) => a.place - b.place);
      commit(); this.changed(); this.renderForm();
    };
    prizes.forEach((prize, i) => list.append(el('div', { class: 'card-item' },
      el('select', { class: 'place-badge', 'aria-label': 'За яке місце', onchange: e => move(prize, Number(e.target.value)) },
        Array.from({ length: top }, (_, k) => el('option', { value: k + 1, selected: prize.place === k + 1 }, `${k + 1} місце`))),
      el('div', { class: 'grow' }, this.text(prize, 'title', 'Приз', { after: commit })), this.picture(prize, 'image', 'Фото призу'),
      el('button', { class: 'small ghost', 'aria-label': 'Видалити приз ' + prize.place, onclick: async () => {
        if (!await ask('Видалити приз?', (prize.title ? '«' + prize.title + '»' : 'Приз') + ' за ' + prize.place + ' місце зникне. Інші призи залишаться на своїх місцях.', 'Видалити', { danger: true })) return;
        if (this.pkg !== p || p.final !== f || prizes[i] !== prize) return;
        prizes.splice(i, 1); commit(); this.changed(); this.renderForm();
      } }, '×'))));
    return el('div', {}, el('h2', {}, 'Фінал і призи'), el('p', { class: 'muted' }, 'Наприкінці гри ведучий відкриває місця по одному, від останнього до першого, і показує призи. За кожне місце можна дати кілька призів.'),
      this.text(f, 'title', 'Заголовок фіналу', { placeholder: 'Переможці', after: commit }), list,
      el('div', { class: 'row prize-add', role: 'group', 'aria-label': 'Додати приз' }, el('b', {}, 'Додати приз:'),
        [1, 2, 3].map(n => el('button', { class: 'small', disabled: prizes.length >= 32, onclick: () => add(n) }, `+ за ${n} місце`)),
        el('button', { class: 'small ghost', disabled: prizes.length >= 32, onclick: () => {
          let place = 4; while (prizes.some(p => p.place === place)) place++;
          add(place);
        } }, '+ за інше')));
  },
  blockForm(bi) {
    const b = this.pkg.blocks[bi], kind = b.kind || 'sequence';
    const box = el('div', {}, el('div', { class: 'row' }, el('h2', { class: 'grow' }, b.title || `Раунд ${bi + 1}`),
      el('button', { class: 'small ghost', disabled: bi === 0, onclick: () => this.moveBlock(bi, -1), 'aria-label': 'Раунд вище' }, '↑'),
      el('button', { class: 'small ghost', disabled: bi === this.pkg.blocks.length - 1, onclick: () => this.moveBlock(bi, 1), 'aria-label': 'Раунд нижче' }, '↓')),
      el('div', { class: 'grid2' }, this.text(b, 'title', 'Назва раунду'), this.choice(b, 'kind', 'Вигляд', Object.entries(ROUND_KIND), 'sequence', () => {
        if (b.kind === 'board') this.placeOnBoard(b);
        else if (b.kind === 'info') delete b.questions;
        else if (kind === 'board') {
          // A sequence has no row prices. Materialise the inherited points
          // without losing the row link if the author immediately goes back.
          for (const q of b.questions || []) if (q.price === undefined) {
            q.price = b.rows[q.row];
            this.inheritedPrices.set(q, q.price);
          }
        }
        this.renderTree(); this.renderForm();
      }, next => this.canChangeRound(b, next))));
    if (kind === 'info') box.append(this.text(b, 'text', 'Текст на екрані', { area: true }));
    if (kind === 'board') box.append(this.boardEditor(bi));
    if (kind === 'sequence') box.append(this.sequenceList(bi));
    box.append(el('details', { class: 'advanced' }, el('summary', {}, 'Налаштування раунду'),
      el('div', { class: 'grid2' }, this.text(b, 'requires', 'Відкривається після зіграних питань', { type: 'number', placeholder: 'одразу' }), this.toggle(b, 'hidden', 'Назву видно лише після відкриття')),
      el('h3', {}, 'Свої правила раунду'), this.rulesForm(b, false),
      this.advanced(() => Object.fromEntries(Object.entries(b).filter(([k]) => k !== 'questions')), v => { const qs = b.questions; this.replaceFields(b, v); if (qs) b.questions = qs; })),
      el('button', { class: 'warn small', onclick: async () => { if (await ask('Видалити раунд?', `Раунд «${b.title || bi + 1}» буде видалено разом з питаннями (${(b.questions || []).length}).`, 'Видалити', { danger: true })) { this.pkg.blocks.splice(bi, 1); if (!this.pkg.blocks.length) this.pkg.blocks.push({ id: 'b1', title: 'Раунд 1', kind: 'sequence', questions: [] }); this.changed(); this.go({ kind: 'pkg' }); } } }, 'Видалити раунд'));
    return box;
  },
  sequenceList(bi) {
    const b = this.pkg.blocks[bi], qs = b.questions || [];
    return el('div', { class: 'section' }, el('h3', {}, `Питання (${qs.length})`),
      el('div', { class: 'q-list' }, qs.map((q, qi) => el('button', { class: 'q-row', onclick: () => this.go({ kind: 'q', b: bi, q: qi }) },
        el('span', { class: 'num' }, String(qi + 1)), el('span', { class: 'grow' }, this.preview(q)), el('span', { class: 'pill' }, TYPE_INFO[q.type || 'buzzer'][0]), el('span', { class: 'muted' }, q.price !== undefined ? String(q.price) : '')))),
      el('button', { class: 'primary small', onclick: () => this.addQuestion(bi) }, '+ Питання'));
  },
  boardEditor(bi) {
    const b = this.pkg.blocks[bi]; b.questions = b.questions || [];
    const cols = b.columns || [], rows = b.rows || [];
    const grid = el('div', { class: 'board ed-board', style: { gridTemplateColumns: `repeat(${cols.length || 1}, minmax(100px, 1fr)) 66px` } });
    cols.forEach((c, ci) => {
      const input = el('input', { class: 'col-input', value: c, 'aria-label': `Тема ${ci + 1}` });
      input.addEventListener('input', () => { b.columns[ci] = input.value; this.changed(false); });
      grid.append(el('div', { class: 'col' }, input, cols.length > 1 ? el('button', { class: 'tiny ghost', 'aria-label': 'Прибрати тему ' + (ci + 1), title: 'Прибрати тему', onclick: () => this.removeColumn(bi, ci) }, '×') : null));
    });
    grid.append(el('button', { class: 'ghost add-col', 'aria-label': 'Додати тему', title: 'Додати тему', disabled: cols.length >= 12, onclick: () => { b.columns.push(`Тема ${cols.length + 1}`); this.changed(); this.renderForm(); } }, '+'));
    const at = {}; b.questions.forEach((q, qi) => { at[q.col + ',' + q.row] = qi; });
    rows.forEach((price, ri) => {
      cols.forEach((c, ci) => {
        const qi = at[ci + ',' + ri], q = qi !== undefined ? b.questions[qi] : null;
        const summary = q ? this.preview(q) : 'Додати питання';
        grid.append(el('button', { class: 'cell ed-cell' + (q && (q.text || q.title || q.clues || q.media?.length || q.target !== undefined) ? ' filled' : q ? '' : ' empty'), title: summary, 'aria-label': [c, q?.price ?? price, summary].join(' · '), onclick: () => {
          if (q) return this.go({ kind: 'q', b: bi, q: qi });
          b.questions.push({ id: this.uniqueId('q'), col: ci, row: ri, type: 'buzzer' }); this.changed(); this.go({ kind: 'q', b: bi, q: b.questions.length - 1 });
        } }, el('b', {}, q && q.label ? q.label : String(q && q.price !== undefined ? q.price : price)), el('small', {}, q ? this.preview(q) : '+')));
      });
      const priceInput = el('input', { type: 'number', value: price, class: 'row-input', 'aria-label': `Ціна рядка ${ri + 1}` });
      priceInput.addEventListener('change', () => { b.rows[ri] = Math.round(Number(priceInput.value)) || 0; this.changed(); this.renderForm(); });
      grid.append(el('div', { class: 'row-tools' }, priceInput, rows.length > 1 ? el('button', { class: 'tiny ghost', 'aria-label': 'Прибрати рядок ' + (ri + 1), title: 'Прибрати рядок', onclick: () => this.removeRow(bi, ri) }, '×') : null));
    });
    return el('div', { class: 'section' }, el('h3', {}, 'Поле'), el('p', { class: 'muted' }, 'Назви тем і ціни можна правити прямо тут. Натисніть клітинку, щоб написати питання.'), grid,
      el('button', { class: 'small', disabled: rows.length >= 16, onclick: () => { b.rows.push((rows[rows.length - 1] || 0) + (rows.length > 1 ? rows[1] - rows[0] : 100)); this.changed(); this.renderForm(); } }, '+ Рядок цін'));
  },
  removeColumn(bi, ci) { return this.removeAxis(bi, 'col', ci); },
  removeRow(bi, ri) { return this.removeAxis(bi, 'row', ri); },
  async removeAxis(bi, axis, index) {
    const b = this.pkg.blocks[bi], column = axis === 'col', list = column ? b.columns : b.rows;
    if (list.length <= 1 || index < 0 || index >= list.length) return;
    // A cell may contain only a picture, a numeric target (including zero),
    // or host-only notes. Count actual records, never just visible text.
    const count = b.questions.filter(q => q[axis] === index).length, revision = this.revision;
    if (count && !await ask(column ? 'Прибрати тему?' : 'Прибрати рядок?',
      'Буде видалено ' + plural(count, 'питання', 'питання', 'питань') + ' разом із медіа та налаштуваннями.',
      'Прибрати', { danger: true })) return;
    if (this.pkg.blocks[bi] !== b || this.revision !== revision) return;
    list.splice(index, 1);
    b.questions = b.questions.filter(q => q[axis] !== index);
    for (const q of b.questions) if (q[axis] > index) q[axis]--;
    this.changed(); this.renderForm();
  },
  canChangeRound(b, next) {
    const questions = b.questions || [];
    if (next === 'info' && questions.length) {
      notify('У раунді є питання', 'Заставка не може містити питань. Створіть для неї окремий раунд.');
      return false;
    }
    if (next === 'board' && (questions.length > 12 * 16 || questions.some(q => q.type === 'info'))) {
      notify('Не вдалося створити поле', questions.length > 12 * 16
        ? 'На полі є місце для 192 питань. Розділіть цей раунд на кілька менших.'
        : 'На полі не може бути заставок. Перенесіть їх в окремий раунд.');
      return false;
    }
    return true;
  },
  inheritedPrices: new WeakMap(),
  placeOnBoard(b) {
    const questions = b.questions || [];
    if (!b.columns?.length) b.columns = ['Тема 1', 'Тема 2', 'Тема 3'];
    if (!b.rows?.length) b.rows = [100, 200, 300];
    // Grow the grid before placing questions. Keep existing cells first,
    // then allocate free positions without overwriting any custom prices.
    while (b.rows.length < 16 && b.rows.length * b.columns.length < questions.length)
      b.rows.push(Math.min(9999, b.rows[b.rows.length - 1] + 100));
    while (b.columns.length < 12 && b.rows.length * b.columns.length < questions.length)
      b.columns.push('Тема ' + (b.columns.length + 1));
    const used = new Set(), unplaced = [];
    for (const q of questions) {
      const key = q.col + ',' + q.row;
      if (Number.isInteger(q.col) && Number.isInteger(q.row) && q.col >= 0 && q.row >= 0 &&
          q.col < b.columns.length && q.row < b.rows.length && !used.has(key)) used.add(key);
      else unplaced.push(q);
    }
    for (const q of unplaced) {
      [q.col, q.row] = this.freeCell(b, used);
      used.add(q.col + ',' + q.row);
    }
    for (const q of questions) {
      // A sequence award without a price is zero. A board cell without
      // one inherits its row price. Do not change scoring on conversion.
      if (q.price === undefined) q.price = 0;
      if (this.inheritedPrices.has(q) && this.inheritedPrices.get(q) === q.price && q.price === b.rows[q.row]) delete q.price;
      this.inheritedPrices.delete(q);
    }
  },
  boardPosition(bi, qi, axis, label) {
    const b = this.pkg.blocks[bi], q = b.questions[qi], prev = q[axis];
    const values = (axis === 'col' ? b.columns : b.rows) || [];
    const select = el('select', { 'aria-label': label }, values.map((v, i) =>
      el('option', { value: String(i), selected: i === prev }, String(v))));
    select.addEventListener('change', async () => {
      const next = select.selectedIndex, fixed = axis === 'col' ? 'row' : 'col';
      if (next < 0 || next === prev) return;
      const other = b.questions.find(item => item[fixed] === q[fixed] && item[axis] === next);
      if (other && !await ask('Поміняти питання місцями?', 'У цій клітинці вже є питання. Обидва залишаться на табло. Ціна без власного значення залежить від рядка.', 'Поміняти місцями')) {
        select.selectedIndex = prev;
        return;
      }
      if (!select.isConnected || this.pkg?.blocks[bi] !== b || b.questions[qi] !== q || q[axis] !== prev) return;
      if (other) other[axis] = prev;
      q[axis] = next;
      this.changed(); this.renderForm();
      document.querySelector('#edForm [aria-label="' + label + '"]')?.focus({ preventScroll: true });
    });
    return el('label', {}, label, select);
  },
  questionForm(bi, qi) {
    const b = this.pkg.blocks[bi], q = b.questions[qi], type = q.type || 'buzzer', board = b.kind === 'board';
    const where = board ? el('div', { class: 'grid2' }, this.boardPosition(bi, qi, 'col', 'Категорія табло'), this.boardPosition(bi, qi, 'row', 'Рядок (ціна)')) : `Питання ${qi + 1} з ${b.questions.length}`;
    const nav = el('div', { class: 'row q-nav' },
      el('button', { class: 'small ghost', onclick: () => this.go({ kind: 'block', b: bi }) }, '← ' + (b.title || `Раунд ${bi + 1}`)), el('span', { class: 'grow muted' }, where),
      board ? null : el('button', { class: 'small ghost', disabled: qi === 0, onclick: () => this.go({ kind: 'q', b: bi, q: qi - 1 }) }, 'Попереднє'),
      board ? null : el('button', { class: 'small ghost', onclick: () => qi + 1 < b.questions.length ? this.go({ kind: 'q', b: bi, q: qi + 1 }) : this.addQuestion(bi) }, qi + 1 < b.questions.length ? 'Наступне' : '+ Ще питання'));
    const types = el('div', { class: 'type-pick', role: 'radiogroup', 'aria-label': 'Вид питання' }, Object.entries(TYPE_INFO).filter(([t]) => !(board && t === 'info')).map(([t, [name, hint]]) =>
      el('button', { class: t === type ? 'on' : '', role: 'radio', tabindex: t === type ? 0 : -1, 'aria-checked': String(t === type), onclick: () => {
        if (t === type) return;
        // Clues belong to a cascade only. Park them while another type is
        // picked so a stray ladder never reaches the lamp or the pult.
        if (type === 'cascade' && q.clues) { parkedClues.set(q, q.clues); delete q.clues; }
        if (t === 'cascade' && !q.clues && parkedClues.has(q)) q.clues = parkedClues.get(q);
        if (t === 'buzzer') delete q.type; else q.type = t;
        this.changed(); this.renderForm();
        document.querySelector('#edForm .type-pick .on')?.focus({ preventScroll: true });
      } }, el('b', {}, name), el('small', {}, hint))));
    types.addEventListener('keydown', e => {
      const delta = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
      if (!delta) return;
      e.preventDefault();
      const n = types.children.length;
      types.children[([...types.children].indexOf(e.target) + n + delta) % n].click();
    });
    const box = el('div', {}, nav, el('h3', {}, 'Вид питання'), types,
      type === 'cascade' ? null : this.text(q, 'text', type === 'info' ? 'Текст на екрані' : 'Питання', { area: true, rows: 4, after: () => this.renderTreeSoon() }),
      type === 'info' ? null : this.text(q, 'answer', 'Правильна відповідь', { area: true, rows: 2, hint: 'Зал побачить її, лише коли ви натиснете «Показати відповідь».' }),
      ['info', 'auction'].includes(type) || board ? (board ? this.text(q, 'price', 'Ціна', { type: 'number', placeholder: String((b.rows || [])[q.row]) }) : null) : this.text(q, 'price', type === 'manual' ? 'Бали за «Вірно»' : 'Скільки балів', { type: 'number', placeholder: '0' }));
    if (type === 'cascade') {
      q.clues = q.clues || [{ text: '', price: 300 }, { text: '', price: 200 }, { text: '', price: 100 }];
      const list = el('div', { class: 'clue-list' });
      q.clues.forEach((c, i) => list.append(el('div', { class: 'row' }, el('span', { class: 'num' }, `${i + 1}.`), el('div', { class: 'grow' }, this.text(c, 'text', 'Підказка', { after: () => this.renderTreeSoon() })), this.text(c, 'price', 'Бали', { type: 'number' }),
        el('button', { class: 'small ghost', 'aria-label': 'Прибрати підказку ' + (i + 1), disabled: q.clues.length <= 2, onclick: () => { q.clues.splice(i, 1); this.changed(); this.renderForm(); } }, '×'))));
      box.append(el('h3', {}, 'Підказки — від найважчої'), list, el('button', { class: 'small', disabled: q.clues.length >= 8, onclick: () => { q.clues.push({ text: '' }); this.changed(); this.renderForm(); } }, '+ Підказка'));
    }
    if (type === 'numeric') {
      const aw = el('input', { value: (q.awards || []).join(', '), placeholder: 'напр. 300, 200, 100' });
      aw.addEventListener('input', () => {
        // Keep an invalid place visible and block save. Filtering it out
        // would award third place points to the second team.
        if (!aw.value.trim()) delete q.awards;
        else q.awards = aw.value.trim().split(/[,;]/).flatMap(group =>
          group.trim().split(/\s+/).map(v => /^[+-]?\d+$/.test(v) && Number.isSafeInteger(Number(v)) ? Number(v) : v));
        const bad = q.awards?.length > 4 || q.awards?.some(v => !Number.isInteger(v) || Math.abs(v) > 9999);
        aw.setAttribute('aria-invalid', String(!!bad));
        this.changed(false);
      });
      box.append(el('div', { class: 'grid2' }, this.text(q, 'target', 'Правильне число', { type: 'number' }), el('label', {}, 'Бали за 1-ше, 2-ге… місце', aw, el('small', { class: 'muted' }, 'До 4 цілих чисел. Порожньо — за перше місце дають ціну питання'))));
    }
    if (type === 'auction') {
      // Merely viewing an imported lot must not write defaults to the file.
      const auction = q.auction || {};
      const commit = () => {
        if (Object.values(auction).some(v => v !== undefined)) q.auction = auction;
        else delete q.auction;
      };
      box.append(el('div', { class: 'grid2' },
        this.choice(auction, 'judge', 'Хто відповідає', [['best', 'Лише лідер торгів'], ['each', 'Кожна команда зі ставкою']], 'best', commit),
        this.choice(auction, 'win', 'За правильну відповідь', [['bid', 'Свою ставку'], ['price', 'Ціну питання'], ['price+bid', 'Ціну й ставку']], 'bid', commit),
        this.choice(auction, 'blind', 'Коли показати питання залу', [
          [undefined, b.hidden ? 'Як у прихованому раунді' : 'Як у відкритому раунді'],
          [true, 'Тільки після закриття ставок'], [false, 'За правилами показу питання']
        ], undefined, commit),
        this.text(auction, 'step', 'Крок ставки', { after: commit, type: 'number', placeholder: '1' }),
        this.text(auction, 'min', 'Найменша ставка', { after: commit, type: 'number' }), this.text(auction, 'max', 'Найбільша ставка', { after: commit, type: 'number', placeholder: 'усі бали' })));
    }
    box.append(this.mediaForm(q),
      this.text(q, 'notes', 'Нотатка для ведучого', { area: true, rows: 2, hint: 'Бачите лише ви, на екран залу не потрапляє.' }),
      el('details', { class: 'advanced' }, el('summary', {}, 'Ще налаштування'),
        el('div', { class: 'grid2' }, this.text(q, 'title', 'Заголовок над питанням'), board ? this.text(q, 'label', 'Підпис клітинки замість ціни', { placeholder: 'напр. ?' }) : null, board ? this.toggle(q, 'hidePrice', 'Не показувати ціну залу') : null),
        el('h3', {}, 'Свої правила питання'), this.rulesForm(q, false), this.advanced(() => q, v => this.replaceFields(q, v))),
      el('div', { class: 'row' },
        board ? null : el('button', { class: 'small ghost', disabled: qi === 0, onclick: () => this.moveQuestion(bi, qi, -1) }, 'Вище'),
        board ? null : el('button', { class: 'small ghost', disabled: qi === b.questions.length - 1, onclick: () => this.moveQuestion(bi, qi, 1) }, 'Нижче'),
        board ? null : el('button', { class: 'small ghost', onclick: () => this.duplicate(bi, qi) }, 'Копія'), el('span', { class: 'grow' }),
        el('button', { class: 'small warn', onclick: async () => {
          const revision = this.revision;
          if (!await ask(board ? 'Очистити клітинку?' : 'Видалити питання?', this.preview(q) + ' · Буде видалено також медіа та налаштування питання.', 'Видалити', { danger: true })) return;
          if (this.revision !== revision || this.pkg.blocks[bi] !== b || b.questions[qi] !== q) return;
          b.questions.splice(qi, 1); this.changed();
          this.go(board || !b.questions.length ? { kind: 'block', b: bi } : { kind: 'q', b: bi, q: Math.min(qi, b.questions.length - 1) });
        } }, board ? 'Очистити клітинку' : 'Видалити питання')));
    return box;
  },
  renderTreeSoon() { clearTimeout(this.treeTimer); this.treeTimer = setTimeout(() => this.renderTree(), 400); },
  mediaForm(q) {
    const list = el('div', { class: 'media-list' });
    (q.media || []).forEach((m, i) => {
      const thumb = el('div', { class: 'thumb' }, { image: '🖼', audio: '🔊', video: '🎬', text: '📄' }[m.type] || '📎');
      Media.resolve(m).catch(() => null).then(blob => {
        if (!thumb.isConnected || thumb.closest('.hidden')) return;
        if (!blob) { thumb.after(el('span', { class: 'pill warn' }, 'Файл недоступний на цьому пристрої')); return; }
        if (m.type === 'image') thumb.replaceChildren(el('img', { src: URL.createObjectURL(blob), alt: '' }));
      });
      list.append(el('div', { class: 'media-item' }, thumb, el('span', { class: 'grow' }, (m.src || '').split('/').pop() || 'файл'),
        this.choice(m, 'show', 'Показати', [['question', 'з питанням'], ['answer', 'з відповіддю'], ['host', 'лише ведучому']], 'question'),
        el('button', { class: 'small ghost', 'aria-label': 'Прибрати файл', onclick: () => { q.media.splice(i, 1); if (!q.media.length) delete q.media; this.changed(); this.renderForm(); } }, '×')));
    });
    const add = files => this.addFiles(async () => {
      for (const f of files) {
        if ((q.media || []).length >= 16) { notify('Забагато файлів', 'До одного питання — до 16 файлів.'); break; }
        const pkg = this.pkg, ref = await this.storeMedia(f);
        if (!ref || this.pkg !== pkg) break;
        (q.media ||= []).push(ref);
        this.changed();
      }
      if (App.tab === 'editor' && this.pkg.blocks[this.sel.b]?.questions?.[this.sel.q] === q) this.renderForm();
    });
    const input = el('input', { type: 'file', accept: 'image/*,audio/*,video/*', multiple: true, class: 'hidden-file' });
    input.addEventListener('change', () => { const files = [...input.files]; input.value = ''; add(files); });
    const drop = el('label', { class: 'drop' }, el('b', {}, 'Картинка, звук або відео'), el('span', {}, 'Перетягніть файл сюди або натисніть, щоб вибрати'), input);
    drop.addEventListener('dragover', e => { e.preventDefault(); drop.classList.add('over'); });
    drop.addEventListener('dragleave', () => drop.classList.remove('over'));
    drop.addEventListener('drop', e => { e.preventDefault(); drop.classList.remove('over'); add([...e.dataTransfer.files]); });
    return el('div', { class: 'section' }, el('h3', {}, 'Медіа'), list, drop,
      el('p', { class: 'muted small-text' }, 'Файли зберігаються на цьому комп\'ютері й потрапляють у «Файл гри». Лампа зберігає лише текст гри.'));
  },
  // ---------------------------------------------------------------- structure ops
  uniqueId(prefix) { const used = new Set(); for (const b of this.pkg.blocks) for (const q of b.questions || []) used.add(q.id); let i = 1; while (used.has(prefix + i)) i++; return prefix + i; },
  addBlock() {
    const used = new Set(this.pkg.blocks.map(b => b.id)); let i = this.pkg.blocks.length + 1; while (used.has('b' + i)) i++;
    if (this.pkg.blocks.length >= 24) { notify('Забагато раундів', 'У грі може бути до 24 раундів.'); return; }
    this.pkg.blocks.push({ id: 'b' + i, title: `Раунд ${this.pkg.blocks.length + 1}`, kind: 'sequence', questions: [] });
    this.changed(); this.go({ kind: 'block', b: this.pkg.blocks.length - 1 });
  },
  addQuestion(bi) {
    const b = this.pkg.blocks[bi]; b.questions = b.questions || [];
    const prev = b.questions[b.questions.length - 1];
    const q = { id: this.uniqueId('q') };
    if (prev && prev.type) q.type = prev.type;
    if (b.kind === 'board') { const free = this.freeCell(b); if (!free) { notify('Поле заповнене', 'Додайте тему або рядок цін.'); return; } q.col = free[0]; q.row = free[1]; } else q.price = prev && prev.price !== undefined ? prev.price : 1;
    b.questions.push(q); this.changed(); this.go({ kind: 'q', b: bi, q: b.questions.length - 1 });
    setTimeout(() => { const t = document.querySelector('#edForm textarea'); if (t) t.focus(); }, 0);
  },
  freeCell(b, used) {
    used = used || new Set((b.questions || []).map(q => q.col + ',' + q.row));
    for (let r = 0; r < (b.rows || []).length; r++) for (let c = 0; c < (b.columns || []).length; c++) if (!used.has(c + ',' + r)) return [c, r];
    return null;
  },
  duplicate(bi, qi) {
    const b = this.pkg.blocks[bi], copy = JSON.parse(JSON.stringify(b.questions[qi]));
    copy.id = this.uniqueId('q');
    b.questions.splice(qi + 1, 0, copy); this.changed(); this.go({ kind: 'q', b: bi, q: qi + 1 });
  },
  moveBlock(bi, d) { const a = this.pkg.blocks; [a[bi], a[bi + d]] = [a[bi + d], a[bi]]; this.changed(); this.go({ kind: 'block', b: bi + d }); },
  moveQuestion(bi, qi, d) { const a = this.pkg.blocks[bi].questions; [a[qi], a[qi + d]] = [a[qi + d], a[qi]]; this.changed(); this.go({ kind: 'q', b: bi, q: qi + d }); },
  // ---------------------------------------------------------------- save
  async save() {
    if (this.saving || this.mediaBusy) return;
    if (this.pkg.id === 'knopky') { notify('Зарезервований ID', 'Експортуйте гру і змініть ID копії перед імпортом.'); return; }
    this.revalidate(); this.renderStatus();
    if (this.check.errors.length) { notify('Спершу виправте помилки', this.check.errors.slice(0, 12).join('\n')); return; }
    const pkg = this.pkg, id = pkg.id, revision = this.revision, text = BRPack.toJsonl(pkg);
    this.saving = true; this.renderStatus();
    try {
      // Save an immutable snapshot. Edits made while the lamp is answering
      // remain dirty and use the returned revision for the next save.
      const lib = await BR.scenarios();
      if (lib.status !== 200 || !Array.isArray(lib.scenarios)) throw Error(explain(lib));
      const existing = lib.scenarios.find(s => s.id === id);
      let base = this.remoteId === id ? this.baseRev : 0;
      if (existing && this.remoteId !== id && !await ask('Замінити гру на лампі?', `На лампі вже є «${(existing.meta || {}).title || id}» з тією самою службовою назвою. Замінити її цією?`, 'Замінити', { danger: true })) return;
      if (this.pkg !== pkg || this.revision !== revision) { toast('Гру змінено. Натисніть «Зберегти» ще раз.'); return; }
      if (existing && (base === null || base === 0)) base = existing.meta.rev;
      let r = await BR.upload(id, text, base);
      if (r.err === 'conflict' && Number.isInteger(r.rev) && await ask('Гру змінили на іншому пристрої', r.rev === 0 ? 'Гру видалено з лампи. Зберегти її знову з цього редактора?' : 'На лампі вже новіша версія. Замінити її вашою?', r.rev === 0 ? 'Зберегти знову' : 'Замінити', { danger: true })) {
        if (this.pkg !== pkg || this.revision !== revision) { toast('Гру змінено. Збережіть ще раз.'); return; }
        r = await BR.upload(id, text, r.rev);
      }
      if (r.ok) {
        if (this.pkg === pkg && this.pkg.id === id) { this.baseRev = r.rev; this.remoteId = id; this.dirty = this.revision !== revision; this.persistDraft(); this.renderStatus(); }
        toast(`Збережено на лампу: ${plural(r.questions, 'питання', 'питання', 'питань')}`);
        if (typeof preferGame === 'function') preferGame(id, r.rev);
        if (typeof loadLibrary === 'function') loadLibrary(true).catch(() => {});
      } else await notify('Лампа не прийняла гру', `${explain(r)}${r.line ? ` (рядок ${r.line})` : ''}`);
    } catch (e) { await notify('Не вдалося зберегти', `${e.message}. Чернетка залишається в редакторі.`); }
    finally { this.saving = false; this.renderStatus(); }
  }
};
// Photos from phones are 3-10 MB: keep the long side at 1600 px and JPEG
// under ~250 KB so the hall screen and the lamp's small relay stay quick.
async function shrinkImage(file) {
  if (file.size <= 250 * 1024 || typeof createImageBitmap !== 'function') return file;
  try {
    const bmp = await createImageBitmap(file);
    const scale = Math.min(1, 1600 / Math.max(bmp.width, bmp.height));
    const canvas = document.createElement('canvas'); canvas.width = Math.round(bmp.width * scale); canvas.height = Math.round(bmp.height * scale);
    canvas.getContext('2d').drawImage(bmp, 0, 0, canvas.width, canvas.height); bmp.close && bmp.close();
    let blob = null;
    for (const quality of [0.85, 0.75, 0.62, 0.5]) { blob = await new Promise(ok => canvas.toBlob(ok, 'image/jpeg', quality)); if (blob && blob.size <= 250 * 1024) break; }
    if (!blob || blob.size >= file.size) return file;
    return new File([blob], file.name.replace(/\.[^.]+$/, '') + '.jpg', { type: 'image/jpeg' });
  } catch (e) { return file; }
}
window.Editor = Editor;
window.addEventListener('resize', () => Editor.showCurrentSection());
window.addEventListener('pagehide', () => { if (Editor.dirty) Editor.persistDraft(); });
window.addEventListener('beforeunload', e => { if (Editor.dirty || Editor.mediaBusy) { Editor.persistDraft(); e.preventDefault(); e.returnValue = ''; } });

// Length of a video as m:ss for the editor.
function clockText(sec) { sec = Math.max(0, Math.round(sec)); return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`; }
// A container may have valid metadata but only an audio stream. Require a
// decodable first frame before replacing the team's existing clip.
// Some exports leave a placeholder mdat length. Preserve sample offsets,
// the original file and all bytes except the size. Require a trailing moov.
async function repairMp4(file) {
  const head = new DataView(await file.slice(0, 4096).arrayBuffer());
  if (head.byteLength < 24 || head.getUint32(4) !== 0x66747970) return file;
  const at = head.getUint32(0);
  if (at < 16 || at + 16 > head.byteLength || head.getUint32(at) !== 16 ||
      head.getUint32(at + 4) !== 0x6d646174 || head.getUint32(at + 8) || head.getUint32(at + 12)) return file;
  const start = Math.max(at + 16, file.size - 4194304);
  const tail = new DataView(await file.slice(start).arrayBuffer());
  for (let i = tail.byteLength - 16; i >= 0; --i) {
    if (tail.getUint32(i + 4) !== 0x6d6f6f76 || tail.getUint32(i) !== tail.byteLength - i ||
        tail.getUint32(i + 12) !== 0x6d766864) continue;
    const size = new DataView(new ArrayBuffer(4));
    size.setUint32(0, start + i - at);
    return new File([file.slice(0, at), size, file.slice(at + 4)], file.name, { type: file.type });
  }
  return file;
}
function playableVideo(file) {
  return new Promise(done => {
    const v = document.createElement('video'), u = URL.createObjectURL(file);
    let settled = false;
    const finish = ok => {
      if (settled) return;
      settled = true;
      clearTimeout(timer); v.removeAttribute('src'); v.load(); URL.revokeObjectURL(u); done(ok);
    };
    const timer = setTimeout(() => finish(false), 10000);
    v.preload = 'auto'; v.muted = true; v.playsInline = true;
    v.addEventListener('loadeddata', () => finish(v.videoWidth > 0 && v.videoHeight > 0), { once: true });
    v.addEventListener('error', () => finish(false), { once: true });
    v.src = u;
  });
}
