'use strict';
// Package round trips and transport/media boundaries, without a browser mock
// of game rules. Game behavior is covered by scenario_e2e against Service.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const crypto = require('node:crypto');
const web = path.resolve(__dirname, '../../web/arena');
const pack = require(path.join(web, 'pack.js'));

async function main() {
  const pkg = pack.newPackage('roundtrip', 'Питання');
  pkg.blocks[0].questions.push({ id: 'q1', type: 'buzzer', text: 'Їжак — питання', price: 100 });
  const parsed = JSON.parse(JSON.stringify(pkg));
  Object.defineProperty(parsed, '__proto__', { value: { unknown: 'preserved' }, enumerable: true });
  parsed.rules = JSON.parse('{"constructor":"extension","__proto__":{"future":1}}');
  assert.deepEqual(pack.validate(parsed).errors, []);
  assert.deepEqual(pack.fromJsonl(pack.toJsonl(parsed)), parsed);
  const info = pack.newPackage('info', 'Інформація'); info.blocks = [{ id: 'b1', kind: 'info', text: 'Перерва' }];
  assert.deepEqual(pack.parse(pack.toJsonl(info)), info);
  for (const n of [-1, '1', 301, null]) assert.throws(() => pack.fromJsonl(JSON.stringify({ blocks: [{ n }] }) + '\n{}\n'));
  assert.throws(() => pack.fromJsonl('{"blocks":[{"n":2}]}\n{}\n'));
  assert.throws(() => pack.fromJsonl('{"blocks":[{"n":0}]}\n{}\n'));
  parsed.abilities = [{ id: 'a', types: 7 }]; assert.ok(pack.validate(parsed).errors.some(e => e.includes('types')));
  parsed.abilities = []; parsed.teams = [{ name: 'Я'.repeat(40) }]; assert.deepEqual(pack.validate(parsed).errors, []);
  parsed.teams[0].name = '😀'.repeat(25); assert.ok(pack.validate(parsed).errors.some(e => e.includes('96')));

  const ruleGame = pack.newPackage('rules', 'Турнір'), block = ruleGame.blocks[0];
  block.questions = Array.from({ length: 49 }, (_, i) => ({ id: 'q' + i, price: 100, text: 'Питання', rules: { answerSeconds: i } }));
  assert.ok(pack.validate(ruleGame).errors.some(e => e.includes('48')), 'a 49th effective ruleset must block upload');
  const last = block.questions.pop();
  assert.deepEqual(pack.validate(ruleGame).errors, [], '48 distinct rulesets fit');
  ruleGame.rules.wrong = 'none';
  block.rules = { answerSeconds: 7 };
  // Different types, extension keys and field order do not create native rules.
  for (let i = 0; i < 80; i++) block.questions.push({ id: 'extra'+i, text: 'Питання', price: 100,
    type: i % 2 ? 'buzzer' : 'written', rules: i % 2 ? { queue: false, wrong: 0, ['extra'+i]: true } : { wrong: 'none', queue: false } });
  const equivalent = pack.validate(ruleGame);
  assert.deepEqual(equivalent.errors, []);
  assert.ok(!equivalent.warnings.some(w => /до 48/.test(w)), 'overrides equal to inherited values are not another set');
  block.questions.push(last);
  assert.ok(pack.validate(ruleGame).errors.some(e => e.includes('48')));

  const sandbox = { window: { crypto: crypto.webcrypto }, crypto: crypto.webcrypto, Uint8Array, Uint32Array, DataView, ArrayBuffer, Blob, TextEncoder, TextDecoder, AbortController, Response, setTimeout, clearTimeout, console };
  vm.createContext(sandbox); vm.runInContext(fs.readFileSync(path.join(web, 'api.js'), 'utf8'), sandbox);
  const { hashBlob, sha256js, IncrementalSha256, BR } = vm.runInContext('({hashBlob,sha256js,IncrementalSha256,BR})', sandbox);
  const open = {phase: 'open'};
  assert.equal(BR.pollDelay(open, true, 10, false, false), 65);
  assert.equal(BR.pollDelay(open, true, 10, true, false), 90);
  assert.equal(BR.pollDelay(open, true, 80, true, false), 160);
  assert.equal(BR.pollDelay(open, true, 10, true, true), 1500);
  assert.equal(BR.pollDelay(open, false, 10, false, false), 400);
  assert.equal(BR.pollDelay(open, true, 170, true, false), 350);
  for (const game of [null, {phase:'answer'}, {...open,paused:true}, {...open,consult:{}}, {...open,rules:{buzzer:false}}])
    assert.equal(BR.pollDelay(game, true, 10, false, false), 400);
  for (const length of [0, 1, 55, 56, 63, 64, 65, 127, 128, 65539]) {
    const data = Buffer.alloc(length); for (let i = 0; i < length; i++) data[i] = i % 251;
    const expected = crypto.createHash('sha256').update(data).digest('hex');
    assert.equal(sha256js(data), expected);
    const h = new IncrementalSha256(); for (let i = 0; i < length; i += 17) h.update(data.subarray(i, i + 17));
    assert.equal(h.digest(), expected);
  }
  const large = Buffer.alloc(5 * 1024 * 1024 + 63, 0x9a);
  assert.equal(await hashBlob(new Blob([large])), crypto.createHash('sha256').update(large).digest('hex'));

  let calls = [];
  BR.json = async (method, route, body) => { calls.push({ method, route, body }); return method === 'PUT' ? { ok: true, rev: 4 } : { ok: true }; };
  const unicode = 'Ж'.repeat(9000);
  assert.equal((await BR.upload('roundtrip', unicode, 1234)).ok, true);
  const parts = calls.filter(c => c.method === 'PUT'); assert.equal(parts.length, 3);
  const tokens = parts.map(c => new URLSearchParams(c.route.split('?')[1]).get('upload'));
  assert.equal(new Set(tokens).size, 1); assert.match(tokens[0], /^[a-f0-9]{24}$/);
  assert.ok(parts.every(c => c.body.byteLength <= 8000));
  assert.ok(parts.every(c => new URLSearchParams(c.route.split('?')[1]).get('base') === '1234'), 'every chunk carries the same compare-and-swap revision');
  assert.equal(Buffer.concat(parts.map(c => Buffer.from(c.body))).toString(), unicode);
  assert.equal(calls.some(c => c.route.includes('cancel=1')), false);
  calls = [];
  BR.json = async (method, route) => { calls.push({ method, route }); if (method === 'PUT') throw Error('lost reply'); return { ok: true }; };
  await assert.rejects(BR.upload('roundtrip', unicode, 0), /lost reply/);
  assert.equal(calls.length, 2); assert.equal(calls[1].method, 'POST'); assert.ok(calls[1].route.includes('cancel=1'));
  calls = [];
  BR.json = async (...args) => { calls.push(args); throw Error('network'); };
  assert.equal((await BR.cmd('score.adjust', { team: 0, delta: 100 })).err, 'unconfirmed');
  assert.equal(calls.length, 1, 'an unknown score outcome must not be automatically replayed');
  let offset = 0;
  BR.request = async () => { const n = offset++ ? 3 : 2; return new Response(new Uint8Array(n), { headers: { 'X-Total': '4' } }); };
  await assert.rejects(BR.download('history?file=1', 16), /пошкоджений/);
  const pulls = [];
  BR.request = async (_, route) => {
    pulls.push(route);
    return pulls.length === 1 ? new Response('{', { headers: { 'X-Total': '2' } }) :
      new Response(JSON.stringify({ err: route.includes('session=') ? 'stale' : 'conflict' }), { status: 409 });
  };
  await assert.rejects(BR.scenario('roundtrip', { rev: 1234 }), /змінили|змінилася/);
  assert.deepEqual(pulls, ['scenario?id=roundtrip&base=1234&offset=0', 'scenario?id=roundtrip&base=1234&offset=1']);
  await assert.rejects(BR.scenario('roundtrip', { boot: 123, session: 456 }), /Стан змінився/);
  assert.equal(pulls.at(-1), 'scenario?id=roundtrip&session=456&boot=123&offset=0');
  console.log('PASS scenario package integrity, Unicode limits, streaming media hashes, isolated uploads/cancel and unknown-outcome no replay');
}
main().catch(error => { console.error(error); process.exitCode = 1; });
