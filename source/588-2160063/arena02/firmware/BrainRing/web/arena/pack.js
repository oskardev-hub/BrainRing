// BrainRing game package library ("brainring.arena", version 1).
// Mirrors the rules of firmware src/arena/ScenarioPackage.h.
// Works in browsers (window.BRPack) and Node (require).
(function (root) {
  'use strict';
  const FORMAT = 'brainring.arena', VERSION = 1;
  const ID = /^[A-Za-z0-9_.-]{1,15}$/;
  const TYPES = ['buzzer', 'cascade', 'written', 'numeric', 'auction', 'manual', 'info'];
  const EFFECTS = ['manual', 'multiplier', 'shield', 'extraAttempt', 'extraTime', 'consult', 'bonus', 'block'];
  const MEDIA = ['image', 'audio', 'video', 'text'];
  const LIMITS = { blocks: 24, questions: 300, abilities: 12, header: 12288, line: 8192, rulesets: 48, aux: 96, packageBytes: 96 * 1024 };
  const RULES = {
    buzzer: ['bool'], falseStart: ['enum', ['ignore', 'block', 'penalty', 'block+penalty']],
    falseStartPenalty: ['int', 0, 9999], captureSeconds: ['int', 0, 255], answerSeconds: ['int', 0, 3600],
    writeSeconds: ['int', 0, 3600], attempts: ['int', 0, 20], circles: ['int', 1, 10], queue: ['bool'],
    wrong: ['enumint', ['none', 'price'], 0, 9999], correct: ['enumint', ['price'], 0, 9999],
    cascadeResetAttempts: ['bool'], cascadeRestartTimer: ['bool'], numericTie: ['enum', ['all', 'none']],
    chooser: ['enum', ['host', 'lastCorrect', 'rotate']], reveal: ['enum', ['onSelect', 'onOpen', 'manual']],
    wrongEndsQuestion: ['bool']
  };
  const isInt = v => Number.isInteger(v);
  const isObj = v => v !== null && typeof v === 'object' && !Array.isArray(v);
  const utf8 = s => (typeof TextEncoder !== 'undefined' ? new TextEncoder().encode(s).length : Buffer.byteLength(s));

  const RULE_NAMES = {
    buzzer: 'кнопки', falseStart: 'фальстарт', falseStartPenalty: 'штраф за фальстарт', captureSeconds: 'час на натискання',
    answerSeconds: 'час на відповідь', writeSeconds: 'час на запис', attempts: 'спроби', circles: 'кола', queue: 'черга',
    wrong: 'неправильна відповідь', correct: 'правильна відповідь', cascadeResetAttempts: 'спроби після підказки',
    cascadeRestartTimer: 'таймер після підказки', numericTie: 'однакова відстань', chooser: 'хто обирає питання',
    reveal: 'коли показувати питання', wrongEndsQuestion: 'неправильна відповідь завершує питання'
  };
  const TYPE_NAMES = { buzzer: 'на кнопки', cascade: 'з підказками', written: 'письмове', numeric: 'число', auction: 'аукціон', manual: 'ручне', info: 'заставка' };
  const bytesOk = (v, max) => typeof v === 'string' && utf8(v) <= max;
  const intIn = (v, lo, hi) => isInt(v) && v >= lo && v <= hi;
  const mediaWord = { image: 'картинка', audio: 'звук', video: 'відео', text: 'текст' };

  // Match ScenarioPackage.h Rules/applyRules/equalRules. Count actual settings,
  // not JSON key order, question kind or extensions the lamp ignores.
  const DEFAULT_RULESET = { buzzer: true, falseStart: 'ignore', falseStartPenalty: 0, captureSeconds: 0,
    answerSeconds: 0, writeSeconds: 60, attempts: 1, circles: 1, queue: false, wrong: 0, wrongPrice: false,
    correct: 0, correctPrice: true, cascadeResetAttempts: true, cascadeRestartTimer: true, numericTie: 'all',
    chooser: 'host', reveal: 'onSelect', wrongEndsQuestion: false };
  function effectiveRules(base, changes) {
    if (!isObj(changes)) return base;
    const rules = { ...base };
    for (const [key, value] of Object.entries(changes)) {
      if (!Object.prototype.hasOwnProperty.call(RULES, key)) continue;
      if (key === 'wrong' || key === 'correct') {
        // The native representation retains the inherited fixed amount when
        // a nearer override selects the question price instead.
        rules[key + 'Price'] = value === 'price';
        if (value !== 'price') rules[key] = value === 'none' ? 0 : value;
      } else rules[key] = value;
    }
    return rules;
  }

  function checkRules(obj, where, errors, warnings) {
    if (obj === undefined || obj === null) return;
    if (!isObj(obj)) { errors.push(`${where}: правила записані неправильно`); return; }
    for (const [k, v] of Object.entries(obj)) {
      const spec = Object.prototype.hasOwnProperty.call(RULES, k) ? RULES[k] : null;
      if (!spec) { warnings.push(`${where}: невідоме правило «${k}» пропущено`); continue; }
      let ok = true;
      if (spec[0] === 'bool') ok = typeof v === 'boolean';
      else if (spec[0] === 'int') ok = isInt(v) && v >= spec[1] && v <= spec[2];
      else if (spec[0] === 'enum') ok = spec[1].includes(v);
      else ok = spec[1].includes(v) || (isInt(v) && v >= spec[2] && v <= spec[3]);
      if (!ok) errors.push(`${where}: правило «${RULE_NAMES[k] || k}» (rules.${k}) має недопустиме значення ${JSON.stringify(v)}`);
    }
  }

  // One media reference. `question` media may carry show; package/team media may not.
  function checkMedia(m, where, errors, warnings, question) {
    if (!isObj(m) || !MEDIA.includes(m.type)) { errors.push(`${where}: невідомий тип медіа (потрібно image, audio, video або text)`); return; }
    const what = mediaWord[m.type];
    if ((m.src !== undefined && typeof m.src !== 'string') || (!m.src && !m.sha256)) errors.push(`${where}: ${what} без файлу`);
    if (m.alt !== undefined && typeof m.alt !== 'string') errors.push(`${where}: опис медіа має бути текстом`);
    if (m.sha256 !== undefined && !/^[0-9a-f]{64}$/.test(String(m.sha256))) errors.push(`${where}: пошкоджений відбиток файлу (sha256)`);
    if (question) {
      if (!['question', 'answer', 'host'].includes(m.show === undefined ? 'question' : m.show)) errors.push(`${where}: show має бути question, answer або host`);
    } else if (m.show !== undefined) errors.push(`${where}: тут медіа не має поля show`);
    if (String(m.src || '').startsWith('http://')) warnings.push(`${where}: посилання http працюватиме лише з інтернетом`);
  }
  function optMedia(o, key, where, errors, warnings) { if (o[key] !== undefined) checkMedia(o[key], where, errors, warnings, false); }
  function checkPerson(p, where, errors, warnings) {
    if (!isObj(p)) { errors.push(`${where}: потрібні ім'я та фото`); return; }
    if (p.name !== undefined && !bytesOk(p.name, 96)) errors.push(`${where}: ім'я до 96 байт`);
    optMedia(p, 'photo', `${where}, фото`, errors, warnings);
  }

  // Returns {errors, warnings}; no errors means the controller accepts the package.
  // Messages are Ukrainian and name the place the way the editor shows it.
  function validate(pkg) {
    const errors = [], warnings = [];
    if (!isObj(pkg)) return { errors: ['Файл гри має бути JSON-об\'єктом'], warnings };
    if (pkg.format !== FORMAT) errors.push('Це не файл гри BrainRing (format має бути "brainring.arena")');
    if (pkg.version !== VERSION) errors.push(`Непідтримувана версія файлу гри (потрібна ${VERSION})`);
    if (typeof pkg.id !== 'string' || !ID.test(pkg.id)) errors.push('Службова назва гри (id): 1–15 латинських літер, цифр або _ . -');
    for (const f of ['title', 'language', 'author', 'description', 'subtitle']) if (pkg[f] !== undefined && typeof pkg[f] !== 'string') errors.push(`Гра: поле ${f} має бути текстом`);
    optMedia(pkg, 'logo', 'Логотип', errors, warnings);
    optMedia(pkg, 'intro', 'Інтро-відео', errors, warnings);
    if (pkg.final !== undefined) {
      const f = pkg.final;
      if (!isObj(f)) errors.push('Фінал записаний неправильно');
      else {
        if (f.title !== undefined && !bytesOk(f.title, 240)) errors.push('Фінал: заголовок до 240 байт');
        if (f.prizes !== undefined) {
          if (!Array.isArray(f.prizes) || f.prizes.length > 32) errors.push('Фінал: не більше 32 призів');
          else f.prizes.forEach((p, i) => {
            const w = `Приз ${i + 1}`;
            if (!isObj(p) || !intIn(p.place, 1, 32)) { errors.push(`${w}: місце 1–32`); return; }
            if (p.title !== undefined && !bytesOk(p.title, 240)) errors.push(`${w}: назва до 240 байт`);
            optMedia(p, 'image', `${w}, картинка`, errors, warnings);
          });
        }
      }
    }
    checkRules(pkg.rules, 'Правила гри', errors, warnings);
    const teams = pkg.teams === undefined ? [] : pkg.teams;
    if (!Array.isArray(teams) || teams.length > 32) errors.push('Команди: не більше 32');
    else teams.forEach((t, i) => {
      const w = `Команда ${i + 1}`;
      if (!isObj(t)) { errors.push(`${w}: записана неправильно`); return; }
      const name = t.name === undefined ? 'x' : t.name;
      if (typeof name !== 'string' || !name.length || [...name].length > 40 || utf8(name) > 96) errors.push(`${w}: назва 1–40 символів (до 96 байт)`);
      if (t.color !== undefined && !(typeof t.color === 'string' && /^#[0-9a-fA-F]{6}$/.test(t.color))) errors.push(`${w}: колір має бути у вигляді #rrggbb`);
      optMedia(t, 'photo', `${w}, фото`, errors, warnings);
      optMedia(t, 'video', `${w}, відео`, errors, warnings);
      if (isObj(t.video) && t.video.type !== 'video') errors.push(`${w}: у полі «відео» має бути відеофайл`);
      if (t.captain !== undefined && !bytesOk(t.captain, 96)) errors.push(`${w}: капітан до 96 байт`);
      if (t.mentor !== undefined) checkPerson(t.mentor, `${w}, наставник`, errors, warnings);
      if (t.members !== undefined) {
        if (!Array.isArray(t.members) || t.members.length > 16) errors.push(`${w}: не більше 16 учасників`);
        else t.members.forEach((m, mi) => checkPerson(m, `${w}, учасник ${mi + 1}`, errors, warnings));
      }
    });
    let abilities = pkg.abilities === undefined ? [] : pkg.abilities;
    const abIds = new Set();
    if (!Array.isArray(abilities) || abilities.length > LIMITS.abilities) { errors.push('Картки: не більше 12'); abilities = []; }
    abilities.forEach((a, i) => {
      const w = `Картка ${i + 1}${isObj(a) && typeof a.title === 'string' && a.title ? ` «${a.title}»` : ''}`;
      if (!isObj(a)) { errors.push(`${w}: записана неправильно`); return; }
      if (typeof a.id !== 'string' || !ID.test(a.id)) errors.push(`${w}: службова назва (id) 1–15 латинських символів`);
      else if (abIds.has(a.id)) errors.push(`${w}: службова назва «${a.id}» повторюється`);
      else abIds.add(a.id);
      const eff = a.effect === undefined ? 'manual' : a.effect;
      if (!EFFECTS.includes(eff)) errors.push(`${w}: невідома дія картки (effect: ${EFFECTS.join(', ')})`);
      const val = a.value === undefined ? 0 : a.value;
      if (!isInt(val) || val < -9999 || val > 9999) errors.push(`${w}: значення має бути цілим числом`);
      else if (eff === 'multiplier' && (val < 2 || val > 10)) errors.push(`${w}: множник від 2 до 10`);
      else if ((eff === 'extraTime' || eff === 'consult') && val < 0) errors.push(`${w}: час не може бути від'ємним`);
      for (const [k, lo, hi, name] of [['cost', 0, 9999, 'ціна'], ['limit', 0, 99, 'ліміт'], ['grant', 0, 99, 'видається на старті']]) {
        const v = a[k] === undefined ? 0 : a[k];
        if (!isInt(v) || v < lo || v > hi) errors.push(`${w}: ${name} (${k}) від ${lo} до ${hi}`);
      }
      if (eff === 'block') {
        if (!['others', 'chosen'].includes(a.target === undefined ? 'others' : a.target)) errors.push(`${w}: блокування — target має бути others або chosen`);
        if (a.questions !== undefined && !intIn(a.questions, 1, 9)) errors.push(`${w}: блокування на 1–9 питань`);
      } else if (a.target !== undefined || a.questions !== undefined) errors.push(`${w}: target і questions бувають лише в картки-блокування`);
      if (a.types !== undefined && !Array.isArray(a.types)) errors.push(`${w}: types має бути списком`);
      else for (const t of a.types || []) if (!TYPES.includes(t)) errors.push(`${w}: types — невідомий тип питання «${t}»`);
      if (a.public !== undefined && typeof a.public !== 'boolean') errors.push(`${w}: public має бути true або false`);
      for (const f of ['title', 'icon', 'description']) if (a[f] !== undefined && typeof a[f] !== 'string') errors.push(`${w}: ${f} має бути текстом`);
      if (!a.title) warnings.push(`${w}: без назви, на екрані буде службова назва`);
    });
    const blocks = pkg.blocks;
    if (!Array.isArray(blocks) || !blocks.length) { errors.push('У грі немає жодного раунду'); return { errors, warnings }; }
    if (blocks.length > LIMITS.blocks) errors.push('Забагато раундів (не більше 24)');
    const ids = new Set(), bids = new Set(), rulesets = new Set();
    const gameRules = effectiveRules(DEFAULT_RULESET, pkg.rules);
    let total = 0, aux = 0;
    blocks.forEach((b, bi) => {
      const w = `Раунд ${bi + 1}${isObj(b) && typeof b.title === 'string' && b.title ? ` «${b.title}»` : ''}`;
      if (!isObj(b)) { errors.push(`${w}: записаний неправильно`); return; }
      if (typeof b.id !== 'string' || !ID.test(b.id)) errors.push(`${w}: службова назва (id) 1–15 латинських символів`);
      else if (bids.has(b.id)) errors.push(`${w}: службова назва «${b.id}» повторюється`);
      else bids.add(b.id);
      const kind = b.kind === undefined ? 'sequence' : b.kind;
      if (!['sequence', 'board', 'info'].includes(kind)) errors.push(`${w}: вид раунду має бути sequence, board або info`);
      for (const f of ['title', 'text']) if (b[f] !== undefined && typeof b[f] !== 'string') errors.push(`${w}: ${f} має бути текстом`);
      if (b.requires !== undefined && !intIn(b.requires, 0, LIMITS.questions)) errors.push(`${w}: «відкривається після» — від 0 до 300 питань`);
      if (b.hidden !== undefined && typeof b.hidden !== 'boolean') errors.push(`${w}: hidden має бути true або false`);
      checkRules(b.rules, w, errors, warnings);
      const blockRules = effectiveRules(gameRules, b.rules);
      const qs = b.questions === undefined ? [] : b.questions;
      if (!Array.isArray(qs)) { errors.push(`${w}: questions має бути списком`); return; }
      if (kind === 'info' && qs.length) errors.push(`${w}: заставка не може містити питань`);
      let cols = null, rows = null;
      if (kind === 'board') {
        cols = b.columns; rows = b.rows;
        if (!Array.isArray(cols) || cols.length < 1 || cols.length > 12 || !cols.every(c => typeof c === 'string')) { errors.push(`${w}: на полі має бути 1–12 тем`); cols = []; }
        if (!Array.isArray(rows) || rows.length < 1 || rows.length > 16 || !rows.every(p => isInt(p) && p >= -9999 && p <= 9999)) { errors.push(`${w}: на полі має бути 1–16 цін`); rows = []; }
      }
      const cells = new Set();
      total += qs.length;
      qs.forEach((q, qi) => {
        const qw = `${w}, питання ${qi + 1}`;
        if (!isObj(q)) { errors.push(`${qw}: записане неправильно`); return; }
        if (typeof q.id !== 'string' || !ID.test(q.id)) errors.push(`${qw}: службова назва (id) 1–15 латинських символів`);
        else if (ids.has(q.id)) errors.push(`${qw}: службова назва «${q.id}» повторюється`);
        else ids.add(q.id);
        const t = q.type === undefined ? 'buzzer' : q.type;
        if (!TYPES.includes(t)) { errors.push(`${qw}: невідомий тип питання «${t}»`); return; }
        if (kind === 'board') {
          if (t === 'info') errors.push(`${qw}: заставка не може стояти на полі`);
          const c = q.col, r = q.row;
          if (!(isInt(c) && c >= 0 && c < cols.length) || !(isInt(r) && r >= 0 && r < rows.length)) errors.push(`${qw}: клітинка поза полем`);
          else if (cells.has(c + ',' + r)) errors.push(`${qw}: клітинка «${cols[c]}», ${rows[r]} вже зайнята`);
          else cells.add(c + ',' + r);
        }
        if (q.price !== undefined && !intIn(q.price, -9999, 9999)) errors.push(`${qw}: ціна від -9999 до 9999`);
        if (kind !== 'board' && q.price === undefined && !['info', 'auction'].includes(t)) warnings.push(`${qw}: без ціни, 0 балів`);
        if (q.label !== undefined && !bytesOk(q.label, 8)) errors.push(`${qw}: підпис клітинки до 8 байт`);
        if (q.hidePrice !== undefined && typeof q.hidePrice !== 'boolean') errors.push(`${qw}: hidePrice має бути true або false`);
        checkRules(q.rules, qw, errors, warnings);
        rulesets.add(JSON.stringify(effectiveRules(blockRules, q.rules)));
        for (const f of ['text', 'answer', 'notes', 'title', 'props', 'category']) if (q[f] !== undefined && typeof q[f] !== 'string') errors.push(`${qw}: ${f} має бути текстом`);
        if (q.media !== undefined && (!Array.isArray(q.media) || q.media.length > 16)) errors.push(`${qw}: не більше 16 медіафайлів`);
        (Array.isArray(q.media) ? q.media.slice(0, 16) : []).forEach((m, mi) => checkMedia(m, `${qw}, медіа ${mi + 1}`, errors, warnings, true));
        if (t !== 'cascade' && !String(q.text || '').trim() && !String(q.title || '').trim() && !(Array.isArray(q.media) && q.media.length)) warnings.push(`${qw}: ${t === 'info' ? 'порожній екран' : 'питання без тексту'}`);
        if (t === 'cascade') {
          aux++;
          const clues = q.clues;
          if (!Array.isArray(clues) || clues.length < 2 || clues.length > 8) errors.push(`${qw}: потрібно 2–8 підказок`);
          else clues.forEach((c, ci) => {
            if (!isObj(c) || (c.text !== undefined && typeof c.text !== 'string')) errors.push(`${qw}, підказка ${ci + 1}: має бути текстом`);
            else if (c.price !== undefined && !intIn(c.price, -9999, 9999)) errors.push(`${qw}, підказка ${ci + 1}: ціна від -9999 до 9999`);
            else if (!String(c.text || '').trim()) warnings.push(`${qw}, підказка ${ci + 1}: порожня`);
          });
        } else if (t === 'numeric') {
          aux++;
          if (typeof q.target !== 'number' || !isFinite(q.target)) errors.push(`${qw}: вкажіть правильне число`);
          const aw = q.awards === undefined ? [] : q.awards;
          if (!Array.isArray(aw) || aw.length > 4 || !aw.every(x => intIn(x, -9999, 9999))) errors.push(`${qw}: до 4 нагород за місця (awards)`);
        } else if (t === 'auction') {
          aux++;
          let au = q.auction === undefined ? {} : q.auction;
          if (!isObj(au)) { errors.push(`${qw}: налаштування аукціону записані неправильно`); au = {}; }
          if (!['points', 'count'].includes(au.stake === undefined ? 'points' : au.stake)) errors.push(`${qw}: аукціон — stake має бути points або count`);
          if (!['bid', 'price', 'price+bid'].includes(au.win === undefined ? 'bid' : au.win)) errors.push(`${qw}: аукціон — win має бути bid, price або price+bid`);
          if (au.judge !== undefined && !['best', 'each'].includes(au.judge)) errors.push(qw + ': аукціон — оберіть найвищу ставку або кожну команду зі ставкою');
          if (au.blind !== undefined && typeof au.blind !== 'boolean') errors.push(`${qw}: приховування питання до закриття ставок має бути true або false`);
          for (const k of ['min', 'max', 'lose', 'step']) { const v = au[k] === undefined ? 0 : au[k]; if (!intIn(v, 0, 9999)) errors.push(`${qw}: аукціон — ${k} від 0 до 9999`); }
          if (isInt(au.max) && au.max && isInt(au.min) && au.min > au.max) errors.push(`${qw}: аукціон — мінімальна ставка більша за максимальну`);
        }
      });
    });
    if (total > LIMITS.questions) errors.push(`Забагато питань: ${total} (не більше 300)`);
    if (aux > LIMITS.aux) errors.push(`Забагато питань з підказками, числами й аукціонів: ${aux} (не більше 96)`);
    if (rulesets.size > LIMITS.rulesets) errors.push(`У грі ${rulesets.size} різних наборів правил для питань. Лампа підтримує до ${LIMITS.rulesets}. Використайте однакові правила для частини питань.`);
    if (!errors.length) {
      const text = toJsonl(pkg), lines = text.split('\n');
      if (utf8(lines[0]) > LIMITS.header) errors.push('Опис гри без питань більший за 12 КБ');
      lines.slice(1).forEach((l, i) => { if (utf8(l) > LIMITS.line) errors.push(`Питання №${i + 1} більше за 8 КБ`); });
      if (utf8(text) > LIMITS.packageBytes) errors.push('Гра більша за 96 КБ (медіа мають бути файлами, а не всередині гри)');
    }
    return { errors, warnings };
  }

  // Controller storage form: header line + one line per question. Lossless.
  function toJsonl(pkg) {
    const header = Object.fromEntries(Object.entries(pkg).filter(([k]) => k !== 'blocks'));
    header.blocks = [];
    const lines = [];
    for (const b of pkg.blocks) {
      const hb = Object.fromEntries(Object.entries(b).filter(([k]) => k !== 'questions'));
      const qs = b.questions || [];
      hb.n = qs.length;
      header.blocks.push(hb);
      for (const q of qs) lines.push(JSON.stringify(q));
    }
    return [JSON.stringify(header)].concat(lines).join('\n') + '\n';
  }
  function fromJsonl(text) {
    const lines = text.split('\n').filter(l => l.trim());
    if (!lines.length) throw new Error('empty package');
    const header = JSON.parse(lines[0]);
    if (!isObj(header) || !Array.isArray(header.blocks)) throw new Error('package header must contain a blocks list');
    let pos = 1;
    for (const b of header.blocks) {
      if (!isObj(b) || !isInt(b.n) || b.n < 0 || b.n > LIMITS.questions) throw new Error('block question count must be an integer from 0 to 300');
      const n = b.n; delete b.n;
      if (pos + n > lines.length) throw new Error('question count does not match the header');
      b.questions = lines.slice(pos, pos + n).map(l => JSON.parse(l));
      pos += n;
      if (!b.questions.length && b.kind === 'info') delete b.questions;
    }
    if (pos !== lines.length) throw new Error('question count does not match the header');
    return header;
  }
  // Accepts either form.
  function parse(text) {
    const t = text.replace(/^﻿/, '').trim();
    const firstLine = t.split('\n', 1)[0];
    try {
      const one = JSON.parse(t);
      // A JSONL header may be the entire file for an empty/info scenario.
      // Recognize its explicit counts rather than silently dropping them.
      if (isObj(one) && !(Array.isArray(one.blocks) && one.blocks.some(b => isObj(b) && Object.prototype.hasOwnProperty.call(b, 'n')))) return one;
    } catch (e) { /* JSON Lines */ }
    if (firstLine.trim().startsWith('{')) return fromJsonl(t);
    throw new Error('Це не файл гри BrainRing');
  }
  function newPackage(id, title) {
    return { format: FORMAT, version: VERSION, id, title, language: 'uk', rules: { captureSeconds: 20, answerSeconds: 30, falseStart: 'block' }, abilities: [], blocks: [{ id: 'b1', title: 'Раунд 1', kind: 'sequence', questions: [] }] };
  }
  function slug(s) {
    const map = { а: 'a', б: 'b', в: 'v', г: 'h', ґ: 'g', д: 'd', е: 'e', є: 'ie', ж: 'zh', з: 'z', и: 'y', і: 'i', ї: 'i', й: 'i', к: 'k', л: 'l', м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'kh', ц: 'ts', ч: 'ch', ш: 'sh', щ: 'sch', ь: '', ю: 'iu', я: 'ia', ы: 'y', э: 'e', ё: 'e', ъ: '' };
    const out = String(s).toLowerCase().split('').map(c => map[c] !== undefined ? map[c] : c).join('').replace(/[^a-z0-9_.-]+/g, '-').replace(/^-+|-+$/g, '');
    return (out || 'game').slice(0, 15);
  }
  const api = { FORMAT, VERSION, TYPES, TYPE_NAMES, RULE_NAMES, EFFECTS, LIMITS, RULES, validate, toJsonl, fromJsonl, parse, newPackage, slug, ID };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.BRPack = api;
})(typeof self !== 'undefined' ? self : this);
