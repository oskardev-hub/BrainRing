#!/usr/bin/env node
// The web importer of an original Bible Arena game (web/arena/original.js) gives
// exactly the package of the reference converter tools/original_to_package.py,
// for the committed example and for variants that hit every mapping branch.
//   node tools/lamp-sim/original_import_test.cjs [REPO_ROOT]
'use strict';
const assert = require('assert'), fs = require('fs'), os = require('os'), path = require('path'), cp = require('child_process');
const here = __dirname, fw = path.join(here, '../..');
const repo = process.argv[2] || path.resolve(fw, '../../../../..');
const original = require(path.join(fw, 'web/arena/original.js'));
const pack = require(path.join(fw, 'web/arena/pack.js'));
const examples = path.join(repo, 'docs/arena/examples');
const source = JSON.parse(fs.readFileSync(path.join(examples, 'bible-arena.original.json'), 'utf8'));
const want = JSON.parse(fs.readFileSync(path.join(examples, 'bible-arena.json'), 'utf8'));
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'br-orig-'));
function python(game) {
  const i = path.join(tmp, 'in.json'), o = path.join(tmp, 'out.json');
  fs.writeFileSync(i, JSON.stringify(game));
  cp.execFileSync('python3', ['-I', path.join(fw, 'tools/original_to_package.py'), i, o], { stdio: ['ignore','ignore','pipe'] });
  return JSON.parse(fs.readFileSync(o, 'utf8'));
}
assert.ok(original.isOriginal(source));
assert.deepStrictEqual(original.convert(source), want, 'web import differs from docs/arena/examples/bible-arena.json');
assert.deepStrictEqual(pack.validate(want).errors, []);
const variants = [];
const v1 = JSON.parse(JSON.stringify(source));
v1.subtitle = '  Фінал сезону '; v1.logo = 'img/logo.png'; v1.intro = 'v/intro.mp4';
v1.teams = [{ name: 'Дуже довга назва команди, яка точно перевищує сорок символів', color: '#12ab34', img: 't1.jpg', video: 't1.mp4',
  members: ['Іван', { name: 'Марія', img: 'm.jpg', captain: true }, { name: '' }], pastor: '👨‍🏫 Пастор-наставник: Отець Петро', pastorImg: 'p.jpg' }, { name: '', color: 'red' }];
v1.prizes = ['p1.jpg', { title: 'Кубок', img: 'p2.jpg' }, { title: 'Грамота' }];
v1.cards = [{ n: 2, title: 'Варта', desc: 'опис', icon: '🛡' }, { n: 7, title: 'нема' }, { n: 3 }];
v1.cats[0].qs[0].pts = '250'; v1.cats[0].qs[1].pts = 'abc'; v1.cats[0].qs[2].img = 'q.png'; v1.cats[0].mystery = true; v1.cats[1].hidePts = true;
v1.cats[2].written = false; v1.cats[3].written = true; v1.cats[3].qs[0].a = '12,5'; v1.cats[3].qs[1].a = 'текст';
v1.cats[1].qs[0].q = 'Хто <b>сказав</b>:<br>«Я є&nbsp;дорога» &amp; <ul><li>раз</li></ul>'; v1.rules = { profile: 'tournament' };
variants.push(v1);
const v2 = JSON.parse(JSON.stringify(source));
v2.cats = v2.cats.slice(0, 3).concat([{ name: 'Аукціон 2', auction: true, qs: [{ q: 'x', a: 'y', img: 'a.png' }] }], v2.cats.slice(3));
variants.push(v2);
variants.push({ title: '', cats: [] });
// Misha's real texts: HTML markup, captains, labelled mentors, priced clues, rules profiles.
const v3 = JSON.parse(JSON.stringify(source));
v3.cats[0].qs[0].q = "Порядок:<br><span style='color:#ef476f'>A</span> — подія&nbsp;1 &amp; 2<br/>B";
v3.cats[0].qs[1].a = '<ul><li>Один</li><li>Два</li></ul>';
v3.teams[0].members = [{ name: 'Оля', captain: true }, { name: 'Петро', captain: false }];
v3.teams[0].pastor = '👨‍🏫 Пастор-наставник: Отець Іван';
v3.cats[4].qs[0].clues = [{ text: 'без ціни' }, { text: 'з ціною', price: 250 }, '100) остання'];
variants.push(v3);
const v4 = JSON.parse(JSON.stringify(v3)); v4.rules = { profile: 'tournament', v: 1 }; variants.push(v4);
const v5 = JSON.parse(JSON.stringify(source)); v5.bibleArena = true; v5.cats.forEach(c => { delete c.written; }); variants.push(v5);
for (const [i, v] of variants.entries()) {
  assert.deepStrictEqual(original.convert(v), python(v), `variant ${i + 1} differs from the Python converter`);
  assert.deepStrictEqual(pack.validate(original.convert(v)).errors, [], `variant ${i + 1} is not a valid package`);
}
// An oversized original must not turn into a successful partial game.
// Both importers must retain valid boundary values and refuse one extra.
const repeated = (v,n) => Array.from({ length:n }, () => v);
const makeBoard = (n) => ({name:'Тема',qs:repeated({q:'Запитання',pts:10},n)});
const boundaries = [
  ['teams',32,n=>({teams:repeated({name:'Команда'},n),cats:[makeBoard(1)]})],
  ['members',16,n=>({teams:[{name:'Команда',members:repeated({name:'Учасник'},n)}],cats:[makeBoard(1)]})],
  ['prizes',32,n=>({prizes:repeated({title:'Приз'},n),cats:[makeBoard(1)]})],
  ['board rows',16,n=>({cats:[makeBoard(n)]})],
  ['clues',8,n=>({cats:[{name:'Хто я?',qs:[{clues:repeated('Підказка',n)}]}]})],
  ['rounds with intro',24,n=>({cats:repeated({...makeBoard(1),auction:true},n-1)})],
];
const bad = [];
for (const [key,limit,make] of boundaries) {
  const atLimit = make(limit), tooMany = make(limit+1);
  const pkg=original.convert(atLimit);
  assert.deepEqual(pkg,python(atLimit),key);
  assert.deepEqual(pack.validate(pkg).errors,[],key);
  for (const [tool,run] of [['web',original.convert],['CLI',python]]) {
    try { run(tooMany); bad.push(tool+': '+key); }
    catch(e) {
      const reason=tool==='web'?e.message:String(e.stderr);
      assert.ok(reason.includes('дозволено до '+limit+')'),key+': '+reason);
    }
  }
}
assert.deepEqual(bad,[],'converter discarded content without warning');
console.log('PASS original import: six limits, exact boundary preserved, one extra rejected by both converters');
const hashed = original.convert(source, 'x', src => src === source.cats[0].qs[0].img ? 'a'.repeat(64) : null);
assert.strictEqual(hashed.id, 'x');
assert.ok(original.mediaPaths(v1).includes('p.jpg') && original.mediaPaths(v1).includes('q.png'));
fs.rmSync(tmp, { recursive: true, force: true });
console.log(`PASS web import of the original game matches the Python converter (${variants.length + 1} games)`);
