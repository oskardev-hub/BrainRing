// Original Bible Arena game (Misha's game.html folder, its game.json) -> BrainRing
// game package. The same mapping as tools/original_to_package.py; the test
// tools/lamp-sim/original_import_test.cjs checks both give the same JSON.
// Works in browsers (window.BROriginal) and Node (require).
(function (root) {
  'use strict';
  const CARDS = {
    1: { id: 'shield', effect: 'block', target: 'others', questions: 1 },   // Щит віри
    2: { id: 'guard', effect: 'block', target: 'chosen', questions: 2 },    // Свята варта
    3: { id: 'double', effect: 'multiplier', value: 2 },                    // Подвійне благословення
    4: { id: 'second', effect: 'extraAttempt' }                             // Другий шанс
  };
  const NOT_AUCTION = ['buzzer', 'cascade', 'written', 'numeric', 'manual'];
  const NUMBER = /^\s*-?\d+(?:[.,]\d+)?\s*$/;
  const WRITTEN = /числ|цифр|машин.*час|машин.*врем|порядок подій/i;
  // Rules profiles as decided in docs/development/RULES-DECISIONS.md.
  const PROFILES = ['original', 'tournament', 'classic'];
  const CLUE_PRICE = /^\s*(\d{1,4})\s*[:.)]\s*([\s\S]*)$/;
  const MENTOR_LABEL = /^[^\p{L}\p{N}_]*(?:пастор|наставник)[^:]*:\s*/iu;
  const ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: '\u00a0' };
  const isObj = v => v !== null && typeof v === 'object' && !Array.isArray(v);
  const cut = (s, n) => [...s].slice(0, n).join('');
  const get = (o, k) => (isObj(o) ? o[k] : undefined);

  function text(value) {
    if (value === undefined || value === null) return '';
    if (value === true) return 'True';
    if (value === false) return 'False';
    let s = String(value);
    // Misha's game.html writes some texts as HTML; screens show plain text.
    if (s.includes('<') || s.includes('&')) {
      s = s.replace(/<br\s*\/?>|<\/p\s*>|<\/div\s*>/gi, '\n');
      s = s.replace(/<li[^>]*>/gi, '\n• ');
      s = s.replace(/<[^>]*>/g, '');
      s = s.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e) => e[0] === '#'
        ? String.fromCodePoint(parseInt(e[1] === 'x' || e[1] === 'X' ? e.slice(2) : e.slice(1), e[1] === 'x' || e[1] === 'X' ? 16 : 10))
        : (ENTITIES[e.toLowerCase()] !== undefined ? ENTITIES[e.toLowerCase()] : m));
      s = s.replace(/[ \t]+\n/g, '\n').replace(/\n{3,}/g, '\n\n');
    }
    return s.trim();
  }
  function profileOf(game, chosen) {
    let profile = chosen || (isObj(game.rules) ? game.rules.profile : undefined);
    if (game.bibleArena === true && !profile) profile = 'tournament';
    return PROFILES.includes(profile) ? profile : 'original';
  }
  function price(value, fallback) {
    if (typeof value === 'boolean') return value ? 1 : 0;
    if (typeof value === 'number' && isFinite(value)) return Math.trunc(value);
    if (typeof value === 'string' && /^\s*[+-]?\d+\s*$/.test(value)) return parseInt(value, 10);
    return fallback;
  }

  // Reject an oversized collection instead of importing a plausible-looking
  // game whose last questions, players or prizes have silently disappeared.
  function bounded(items, max, label) {
    if (items.length > max) throw Error(label + ': ' + items.length + ' (дозволено до ' + max + '). Розділіть список і спробуйте ще раз.');
    return items;
  }

  // True for the original format (not a BrainRing package).
  function isOriginal(game) {
    return isObj(game) && game.format === undefined && Array.isArray(game.cats);
  }

  // hashOf(src) -> sha256 hex of the media file next to game.json, or null.
  function convert(game, packageId, hashOf, chosenProfile) {
    packageId = packageId || 'bible-arena';
    const profile = profileOf(game, chosenProfile);
    const media = (kind, src, show) => {
      if (!src) return null;
      const ref = { type: kind, src: String(src) };
      if (show) ref.show = show;
      const sha = hashOf ? hashOf(String(src)) : null;
      if (sha) ref.sha256 = sha;
      return ref;
    };
    const out = { format: 'brainring.arena', version: 1, id: packageId, title: text(game.title) || 'Bible Arena', language: 'uk' };
    if (text(game.subtitle)) out.subtitle = text(game.subtitle);
    for (const [key, kind] of [['logo', 'image'], ['intro', 'video']]) {
      const ref = media(kind, game[key]);
      if (ref) out[key] = ref;
    }
    out.rules = { captureSeconds: 30, answerSeconds: 5, attempts: 1, queue: true, correct: 'price', wrong: 'none', falseStart: 'block', chooser: 'lastCorrect' };
    const teams = [];
    for (const t of game.teams || []) {
      const team = { name: cut(text(get(t, 'name')), 40) || 'Команда' };
      if (/^#[0-9a-fA-F]{6}$/.test(text(get(t, 'color')))) team.color = t.color;
      for (const [key, src, kind] of [['photo', 'img', 'image'], ['video', 'video', 'video']]) {
        const ref = media(kind, get(t, src));
        if (ref) team[key] = ref;
      }
      const lead = (get(t, 'members') || []).find(m => isObj(m) && m.captain);
      const captain = lead ? text(lead.name) : '';
      if (captain) team.captain = cut(captain, 96);
      const members = [];
      for (const m of bounded(get(t, 'members') || [], 16, 'Учасники команди «' + team.name + '»')) {
        const person = { name: cut(text(isObj(m) ? m.name : m), 96) };
        const ref = media('image', isObj(m) ? m.img : null);
        if (ref) person.photo = ref;
        if (person.name || person.photo) members.push(person);
      }
      if (members.length) team.members = members;
      if (text(get(t, 'pastor')) || get(t, 'pastorImg')) {
        const mentor = { name: cut(text(t.pastor).replace(MENTOR_LABEL, ''), 96) };  // «👨‍🏫 Пастор-наставник: Ім'я»
        const ref = media('image', t.pastorImg);
        if (ref) mentor.photo = ref;
        team.mentor = mentor;
      }
      teams.push(team);
    }
    if (teams.length) out.teams = bounded(teams, 32, 'Команди');
    const abilities = [{ id: 'mentor', title: 'Допомога наставника', effect: 'consult', value: 30, grant: 1, limit: 1, types: NOT_AUCTION.slice(), description: '30 секунд порадитися з наставником, один раз за гру.' }];
    for (const card of game.cards || []) {
      const n = get(card, 'n');
      if (!Object.prototype.hasOwnProperty.call(CARDS, n) || typeof n !== 'number') continue;
      const ability = Object.assign({}, CARDS[n]);
      Object.assign(ability, { title: text(card.title) || ability.id, cost: 300, limit: 1, types: NOT_AUCTION.slice() });
      if (text(card.desc)) ability.description = text(card.desc);
      if (text(card.icon)) ability.icon = text(card.icon);
      abilities.push(ability);
    }
    out.abilities = abilities;
    const prizes = [];
    bounded(game.prizes || [], 32, 'Призи').forEach((p, i) => {
      const src = isObj(p) ? p.img : p;
      const prize = { place: i + 1 };
      if (isObj(p) && text(p.title)) prize.title = text(p.title);
      const ref = media('image', src);
      if (ref) prize.image = ref;
      prizes.push(prize);
    });
    out.final = { title: 'Переможці', prizes };

    const cats = (game.cats || []).filter(isObj);
    const regular = cats.filter(c => !c.auction), auctions = cats.filter(c => c.auction);
    const blocks = [], used = new Set();
    const qid = prefix => {
      let n = used.size;
      while (used.has(prefix + n)) n++;
      used.add(prefix + n);
      return prefix + n;
    };
    const question = (cat, q, col, row, rows) => {
      const item = { id: qid('q'), col, row };
      const value = price(get(q, 'pts'), rows[row]);
      if (value !== rows[row]) item.price = value;
      const clues = get(q, 'clues');
      // Original: everything on the buttons unless the editor marked the category written.
      const written = cat.written !== undefined && cat.written !== null ? !!cat.written
        : profile !== 'original' && WRITTEN.test(text(cat.name));
      if (Array.isArray(clues) && clues.length >= 2) {
        item.type = 'cascade';
        item.clues = bounded(clues, 8, 'Підказки «' + text(cat.name) + '», питання ' + (row + 1)).map(c => {
          const clue = { text: text(isObj(c) ? c.text : c) };
          const m = CLUE_PRICE.exec(clue.text);
          if (isObj(c) && Number.isInteger(c.price)) clue.price = c.price;
          else if (m) { clue.price = parseInt(m[1], 10); clue.text = m[2].trim(); }  // «400: підказка»
          return clue;
        });
      } else if (written && NUMBER.test(text(get(q, 'a')))) {
        item.type = 'numeric';
        item.target = parseFloat(text(q.a).replace(',', '.'));
      } else if (written) item.type = 'written';
      else item.type = 'buzzer';
      if (text(get(q, 'q'))) item.text = text(q.q);
      if (text(get(q, 'a'))) item.answer = text(q.a);
      if (cat.mystery) item.label = '?';
      if (cat.hidePts) item.hidePrice = true;
      const ref = media('image', get(q, 'img'), 'question');
      if (ref) item.media = [ref];
      return item;
    };
    const board = (bid, title, list, requires) => {
      let rows = [];
      for (const cat of list) (cat.qs || []).forEach((q, i) => { if (i >= rows.length) rows.push(price(get(q, 'pts'), 100 * (i + 1))); });
      bounded(rows, 16, 'Рядки: ' + title);
      if (!rows.length) rows = [100];
      const block = { id: bid, title, kind: 'board', columns: list.map(c => cut(text(c.name), 60) || '?'), rows, questions: [] };
      if (requires) block.requires = requires;
      list.forEach((cat, col) => (cat.qs || []).forEach((q, row) => block.questions.push(question(cat, q, col, row, rows))));
      return block;
    };
    blocks.push({ id: 'intro', title: 'Знайомство з командами', kind: 'info', text: out.subtitle || out.title });
    let played = 0;
    for (let page = 0; page < regular.length; page += 5) {
      blocks.push(board(`page${page / 5 + 1}`, `Поле ${page / 5 + 1}`, regular.slice(page, page + 5), played));
      played += blocks[blocks.length - 1].questions.length;
    }
    auctions.forEach((cat, i) => {
      const qs = [];
      for (const q of cat.qs || []) {
        // Original: each team bids 0..score or passes, each bid judged on its own.
        const rules = profile === 'original' ? { stake: 'points', win: 'bid', judge: 'each', step: 1 } : { stake: 'points', win: 'bid', step: 50 };
        const item = { id: qid('a'), type: 'auction', price: 0, auction: { ...rules, blind: true } };
        if (text(get(q, 'q'))) item.text = text(q.q);
        if (text(get(q, 'a'))) item.answer = text(q.a);
        const ref = media('image', get(q, 'img'), 'question');
        if (ref) item.media = [ref];
        qs.push(item);
      }
      blocks.push({ id: i ? `auction${i + 1}` : 'auction', title: text(cat.name) || 'Аукціон', kind: 'sequence', requires: played, hidden: true, questions: qs });
      played += qs.length;
    });
    out.blocks = bounded(blocks, 24, 'Раунди разом зі вступом');
    return out;
  }

  // Every media path the original game refers to (to find files in a folder or zip).
  function mediaPaths(game) {
    const out = new Set();
    const add = v => { if (v && typeof v === 'string') out.add(v); };
    add(game.logo); add(game.intro);
    for (const t of game.teams || []) if (isObj(t)) {
      add(t.img); add(t.video); add(t.pastorImg);
      for (const m of t.members || []) if (isObj(m)) add(m.img);
    }
    for (const p of game.prizes || []) add(isObj(p) ? p.img : p);
    for (const c of game.cats || []) if (isObj(c)) for (const q of c.qs || []) if (isObj(q)) add(q.img);
    return [...out];
  }

  // Resolve the same folder on the host and on an independent projector.
  // Photos outside that folder, unrelated files and conflicting case variants
  // must not become a team's picture just because the basename matches.
  function archiveMedia(game, entries, main) {
    const base = main.name.slice(0, main.name.lastIndexOf('/') + 1);
    const files = new Map();
    const key = path => {
      const parts = path.replace(/\\/g, '/').split('/');
      if (!parts[0] || parts.includes('..') || parts[0].includes(':')) return '';
      return parts.filter(p => p && p !== '.').join('/').normalize('NFC').toLowerCase();
    };
    for (const e of entries) if (!e.dir && e.name.startsWith(base)) {
      const path = key(e.name.slice(base.length));
      if (path) files.set(path, files.has(path) ? null : e);
    }
    return mediaPaths(game).filter(p => !/^(https?:|data:)/i.test(p)).map(src => {
      const entry = files.get(key(src));
      const error = entry ? '' : entry === null ? 'Кілька копій «' + src + '» у ZIP.' :
        'У папці з game.json немає «' + src + '». Виберіть повний архів гри.';
      return { src, entry, error, absent: entry === undefined && !!key(src) };
    });
  }
  const api = { convert, isOriginal, mediaPaths, archiveMedia };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.BROriginal = api;
})(typeof self !== 'undefined' ? self : this);
