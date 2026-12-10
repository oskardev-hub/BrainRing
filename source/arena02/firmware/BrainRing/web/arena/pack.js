// Bible Arena scenario package library ("brainring.arena", version 1).
// The same rules as tools/arena_pack.py and firmware src/arena/ArenaPackage.h.
// Works in browsers (window.BRPack) and Node (require).
(function (root) {
  'use strict';
  const FORMAT = 'brainring.arena', VERSION = 1;
  const ID = /^[A-Za-z0-9_.-]{1,15}$/;
  const TYPES = ['buzzer', 'cascade', 'written', 'numeric', 'auction', 'manual', 'info'];
  const EFFECTS = ['manual', 'multiplier', 'shield', 'extraAttempt', 'extraTime', 'consult', 'bonus'];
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

  function checkRules(obj, where, errors, warnings) {
    if (obj === undefined || obj === null) return;
    if (!isObj(obj)) { errors.push(`${where}: rules must be an object`); return; }
    for (const [k, v] of Object.entries(obj)) {
      const spec = Object.prototype.hasOwnProperty.call(RULES, k) ? RULES[k] : null;
      if (!spec) { warnings.push(`${where}: unknown rule '${k}' is ignored`); continue; }
      let ok = true;
      if (spec[0] === 'bool') ok = typeof v === 'boolean';
      else if (spec[0] === 'int') ok = isInt(v) && v >= spec[1] && v <= spec[2];
      else if (spec[0] === 'enum') ok = spec[1].includes(v);
      else ok = spec[1].includes(v) || (isInt(v) && v >= spec[2] && v <= spec[3]);
      if (!ok) errors.push(`${where}: rules.${k}=${JSON.stringify(v)} is not allowed`);
    }
  }

  // Returns {errors, warnings}; no errors means the controller accepts the package.
  function validate(pkg) {
    const errors = [], warnings = [];
    if (!isObj(pkg)) return { errors: ['package must be a JSON object'], warnings };
    if (pkg.format !== FORMAT) errors.push('format must be "brainring.arena"');
    if (pkg.version !== VERSION) errors.push(`version must be ${VERSION}`);
    if (typeof pkg.id !== 'string' || !ID.test(pkg.id)) errors.push('id: 1..15 characters of A-Z a-z 0-9 _ . -');
    if (pkg.title !== undefined && typeof pkg.title !== 'string') errors.push('title must be text');
    checkRules(pkg.rules, 'package', errors, warnings);
    const teams = pkg.teams === undefined ? [] : pkg.teams;
    if (!Array.isArray(teams) || teams.length > 32) errors.push('teams: list of at most 32');
    else teams.forEach((t, i) => {
      const name = isObj(t) ? (t.name === undefined ? 'x' : t.name) : null;
      if (typeof name !== 'string' || !name.length || [...name].length > 40 || utf8(name) > 96) errors.push(`teams[${i}]: name 1..40 characters, up to 96 UTF-8 bytes`);
      if (isObj(t) && t.color !== undefined && !(typeof t.color === 'string' && /^#[0-9a-fA-F]{6}$/.test(t.color))) errors.push(`teams[${i}].color must look like #rrggbb`);
    });
    let abilities = pkg.abilities === undefined ? [] : pkg.abilities;
    const abIds = new Set();
    if (!Array.isArray(abilities) || abilities.length > LIMITS.abilities) { errors.push('abilities: list of at most 12'); abilities = []; }
    abilities.forEach((a, i) => {
      const w = `abilities[${i}]`;
      if (!isObj(a)) { errors.push(`${w}: object expected`); return; }
      if (typeof a.id !== 'string' || !ID.test(a.id)) errors.push(`${w}.id invalid`);
      else if (abIds.has(a.id)) errors.push(`${w}.id duplicate '${a.id}'`);
      else abIds.add(a.id);
      const eff = a.effect === undefined ? 'manual' : a.effect;
      if (!EFFECTS.includes(eff)) errors.push(`${w}.effect must be one of ${EFFECTS.join(', ')}`);
      const val = a.value === undefined ? 0 : a.value;
      if (!isInt(val) || val < -9999 || val > 9999) errors.push(`${w}.value must be an integer`);
      else if (eff === 'multiplier' && (val < 2 || val > 10)) errors.push(`${w}: multiplier value 2..10`);
      for (const [k, lo, hi] of [['cost', 0, 9999], ['limit', 0, 99], ['grant', 0, 99]]) {
        const v = a[k] === undefined ? 0 : a[k];
        if (!isInt(v) || v < lo || v > hi) errors.push(`${w}.${k} ${lo}..${hi}`);
      }
      if (a.types !== undefined && !Array.isArray(a.types)) errors.push(`${w}.types must be a list`);
      else for (const t of a.types || []) if (!TYPES.includes(t)) errors.push(`${w}.types: unknown type '${t}'`);
      if (a.public !== undefined && typeof a.public !== 'boolean') errors.push(`${w}.public must be true/false`);
      if (!a.title) warnings.push(`${w}: no title, the id will be shown`);
    });
    const blocks = pkg.blocks;
    if (!Array.isArray(blocks) || !blocks.length) { errors.push('blocks: at least one block'); return { errors, warnings }; }
    if (blocks.length > LIMITS.blocks) errors.push('too many blocks (max 24)');
    const ids = new Set(), bids = new Set(), rulesets = new Set();
    let total = 0, aux = 0;
    blocks.forEach((b, bi) => {
      const w = `blocks[${bi}]`;
      if (!isObj(b)) { errors.push(`${w}: object expected`); return; }
      if (typeof b.id !== 'string' || !ID.test(b.id)) errors.push(`${w}.id invalid`);
      else if (bids.has(b.id)) errors.push(`${w}.id duplicate`);
      else bids.add(b.id);
      const kind = b.kind === undefined ? 'sequence' : b.kind;
      if (!['sequence', 'board', 'info'].includes(kind)) errors.push(`${w}.kind must be sequence|board|info`);
      checkRules(b.rules, w, errors, warnings);
      const qs = b.questions === undefined ? [] : b.questions;
      if (!Array.isArray(qs)) { errors.push(`${w}.questions must be a list`); return; }
      if (kind === 'info' && qs.length) errors.push(`${w}: info block cannot hold questions`);
      let cols = null, rows = null;
      if (kind === 'board') {
        cols = b.columns; rows = b.rows;
        if (!Array.isArray(cols) || cols.length < 1 || cols.length > 12 || !cols.every(c => typeof c === 'string')) { errors.push(`${w}.columns: 1..12 category titles`); cols = []; }
        if (!Array.isArray(rows) || rows.length < 1 || rows.length > 16 || !rows.every(p => isInt(p) && p >= -9999 && p <= 9999)) { errors.push(`${w}.rows: 1..16 prices`); rows = []; }
      }
      const cells = new Set();
      total += qs.length;
      qs.forEach((q, qi) => {
        const qw = `${w}.questions[${qi}]`;
        if (!isObj(q)) { errors.push(`${qw}: object expected`); return; }
        if (typeof q.id !== 'string' || !ID.test(q.id)) errors.push(`${qw}.id invalid`);
        else if (ids.has(q.id)) errors.push(`${qw}.id duplicate '${q.id}'`);
        else ids.add(q.id);
        const t = q.type === undefined ? 'buzzer' : q.type;
        if (!TYPES.includes(t)) { errors.push(`${qw}.type must be one of ${TYPES.join(', ')}`); return; }
        if (kind === 'board') {
          if (t === 'info') errors.push(`${qw}: info questions cannot be on a board`);
          const c = q.col, r = q.row;
          if (!(isInt(c) && c >= 0 && c < cols.length) || !(isInt(r) && r >= 0 && r < rows.length)) errors.push(`${qw}: col/row outside the board`);
          else if (cells.has(c + ',' + r)) errors.push(`${qw}: board cell (${c},${r}) already used`);
          else cells.add(c + ',' + r);
        }
        if (q.price !== undefined && !(isInt(q.price) && q.price >= -9999 && q.price <= 9999)) errors.push(`${qw}.price -9999..9999`);
        if (kind !== 'board' && q.price === undefined && !['info', 'manual', 'auction'].includes(t)) warnings.push(`${qw}: no price, 0 points`);
        checkRules(q.rules, qw, errors, warnings);
        rulesets.add(JSON.stringify([b.rules || null, q.rules || null, t]));
        for (const f of ['text', 'answer', 'notes', 'title', 'props']) if (q[f] !== undefined && typeof q[f] !== 'string') errors.push(`${qw}.${f} must be text`);
        if (q.media !== undefined && (!Array.isArray(q.media) || q.media.length > 16)) errors.push(`${qw}.media: list of at most 16`);
        (Array.isArray(q.media) ? q.media.slice(0, 16) : []).forEach((m, mi) => {
          if (!isObj(m) || !MEDIA.includes(m.type)) { errors.push(`${qw}.media[${mi}].type must be one of ${MEDIA.join(', ')}`); return; }
          if ((m.src !== undefined && typeof m.src !== 'string') || (!m.src && !m.sha256)) errors.push(`${qw}.media[${mi}]: src or sha256 required`);
          if (m.sha256 !== undefined && !/^[0-9a-f]{64}$/.test(String(m.sha256))) errors.push(`${qw}.media[${mi}].sha256 must be 64 lowercase hex digits`);
          if (!['question', 'answer', 'host'].includes(m.show === undefined ? 'question' : m.show)) errors.push(`${qw}.media[${mi}].show must be question|answer|host`);
          if (String(m.src || '').startsWith('http://')) warnings.push(`${qw}.media[${mi}]: http link needs the internet during the game`);
        });
        if (t === 'cascade') {
          aux++;
          const clues = q.clues;
          if (!Array.isArray(clues) || clues.length < 2 || clues.length > 8) errors.push(`${qw}: cascade needs 2..8 clues`);
          else clues.forEach((c, ci) => {
            if (!isObj(c) || (c.text !== undefined && typeof c.text !== 'string')) errors.push(`${qw}.clues[${ci}] must be an object with text`);
            else if (c.price !== undefined && !(isInt(c.price) && c.price >= -9999 && c.price <= 9999)) errors.push(`${qw}.clues[${ci}].price -9999..9999`);
          });
        } else if (t === 'numeric') {
          aux++;
          if (typeof q.target !== 'number' || !isFinite(q.target)) errors.push(`${qw}: numeric question needs a number in 'target'`);
          const aw = q.awards === undefined ? [] : q.awards;
          if (!Array.isArray(aw) || aw.length > 4 || !aw.every(x => isInt(x) && x >= -9999 && x <= 9999)) errors.push(`${qw}.awards: up to 4 integer prizes by place`);
        } else if (t === 'auction') {
          aux++;
          let au = q.auction === undefined ? {} : q.auction;
          if (!isObj(au)) { errors.push(`${qw}.auction must be an object`); au = {}; }
          if (!['points', 'count'].includes(au.stake === undefined ? 'points' : au.stake)) errors.push(`${qw}.auction.stake must be points|count`);
          if (!['bid', 'price', 'price+bid'].includes(au.win === undefined ? 'bid' : au.win)) errors.push(`${qw}.auction.win must be bid|price|price+bid`);
          for (const k of ['min', 'max', 'lose']) { const v = au[k] === undefined ? 0 : au[k]; if (!isInt(v) || v < 0 || v > 9999) errors.push(`${qw}.auction.${k} 0..9999`); }
          if (isInt(au.max) && au.max && isInt(au.min) && au.min > au.max) errors.push(`${qw}.auction.min > max`);
        }
      });
    });
    if (total > LIMITS.questions) errors.push(`too many questions: ${total} (max 300)`);
    if (aux > LIMITS.aux) errors.push(`too many cascade/numeric/auction questions: ${aux} (max 96)`);
    if (rulesets.size > LIMITS.rulesets) warnings.push('many distinct rule combinations; the controller keeps up to 48');
    if (!errors.length) {
      const text = toJsonl(pkg), lines = text.split('\n');
      if (utf8(lines[0]) > LIMITS.header) errors.push('package header too large (max 12 KB without questions)');
      lines.slice(1).forEach((l, i) => { if (utf8(l) > LIMITS.line) errors.push(`question #${i + 1} is larger than 8 KB`); });
      if (utf8(text) > LIMITS.packageBytes) errors.push('package larger than 96 KB (keep media in files, not inside the package)');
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
    throw new Error('not a Bible Arena package');
  }
  function newPackage(id, title) {
    return { format: FORMAT, version: VERSION, id, title, language: 'uk', rules: { captureSeconds: 20, answerSeconds: 30, falseStart: 'block' }, abilities: [], blocks: [{ id: 'b1', title: 'Блок 1', kind: 'sequence', questions: [] }] };
  }
  function slug(s) {
    const map = { а: 'a', б: 'b', в: 'v', г: 'h', ґ: 'g', д: 'd', е: 'e', є: 'ie', ж: 'zh', з: 'z', и: 'y', і: 'i', ї: 'i', й: 'i', к: 'k', л: 'l', м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'kh', ц: 'ts', ч: 'ch', ш: 'sh', щ: 'sch', ь: '', ю: 'iu', я: 'ia', ы: 'y', э: 'e', ё: 'e', ъ: '' };
    const out = String(s).toLowerCase().split('').map(c => map[c] !== undefined ? map[c] : c).join('').replace(/[^a-z0-9_.-]+/g, '-').replace(/^-+|-+$/g, '');
    return (out || 'game').slice(0, 15);
  }
  const api = { FORMAT, VERSION, TYPES, EFFECTS, LIMITS, RULES, validate, toJsonl, fromJsonl, parse, newPackage, slug, ID };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.BRPack = api;
})(typeof self !== 'undefined' ? self : this);
