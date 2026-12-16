'use strict';
// Node-only regression for the real browser JS, without a lamp or browser.
// A minimal DOM exercises the rendering/clock/popup lifecycle.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const root = process.argv[2] || path.resolve(__dirname, '../../web/arena');
class Element {
  constructor(tag) {
    this.tagName = tag; this.children = []; this.parentNode = null;
    this.dataset = {}; this.attrs = {}; this.text = ''; this.className = '';
    this.style = { setProperty() {} };
    const flags = new Set();
    this.classList = { add: (...v) => v.forEach(x => flags.add(x)),
      remove: (...v) => v.forEach(x => flags.delete(x)), contains: v => flags.has(v),
      toggle: (v, force) => { const on = force === undefined ? !flags.has(v) : force; on ? flags.add(v) : flags.delete(v); return on; } };
  }
  append(...items) { for (const item of items) { this.children.push(item); if (item instanceof Element) item.parentNode = this; } }
  replaceChildren(...items) {
    if (this.failOnce) { this.failOnce = false; throw Error('simulated render failure'); }
    for (const child of this.children) if (child instanceof Element) child.parentNode = null;
    this.children = []; this.text = ''; this.append(...items);
  }
  get textContent() { return this.text + this.children.map(x => x instanceof Element ? x.textContent : String(x)).join(''); }
  set textContent(value) { this.text = String(value); this.children = []; }
  get lastChild() { return this.children.at(-1); }
  setAttribute(k, v) { this.attrs[k] = String(v); }
  addEventListener() {}
  querySelectorAll() { return []; }
}
function environment() {
  const nodes = new Map(), body = new Element('body');
  const document = { body, hidden: false, addEventListener() {},
    getElementById(id) { if (!nodes.has(id)) nodes.set(id, new Element(id)); return nodes.get(id); },
    createElement: tag => new Element(tag), createElementNS: (_, tag) => new Element(tag),
    querySelectorAll: () => [], querySelector: () => null };
  let now = 1000;
  const sandbox = { document, Native: { on: false }, Node: Element, performance: { now: () => now },
    BR: { channel: null, pollDelay: () => 350 }, Date, URL, console, innerWidth: 1000, innerHeight: 800,
    window: { screen: { width: 1000, height: 800 } }, location: { hash: '', replace() {} },
    history: { replaceState() {} }, matchMedia: () => ({ matches: false, addEventListener() {} }),
    addEventListener() {}, setInterval() {}, setTimeout() { return 1; }, clearTimeout() {},
    toast() {}, notify() {} };
  return { sandbox, document, advance: n => { now += n; } };
}
function load(file, source, env) {
  const context = vm.createContext(env.sandbox);
  vm.runInContext(source, context, { filename: file });
  return context.__test;
}
async function publicTest() {
  const env = environment(), calls = [];
  let snapshot;
  env.sandbox.BR.json = async (_, route) => { calls.push(route); return snapshot; };
  const src = fs.readFileSync(path.join(root, 'public.js'), 'utf8').replace(
    /  poll\(\);\s*\}\)\(\);\s*$/,
    '  globalThis.__test = { poll, updateTimer, timer: () => timerEl };\n})();');
  const api = load('public.js', src, env);
  assert.ok(api, 'public test hook');
  const screen = env.document.getElementById('screen');
  const original = {
    status: 200, rev: 1, boot: 1, session: 1, mode: 'arena', view: 'question',
    phase: 'open', title: 'Arena', block: 0, team: -1, buzzer: true,
    scenario: { blocks: [{ title: 'Round' }], abilities: [] },
    question: { index: 0, text: 'Question', media: [] },
    teams: [{ name: 'Team', color: '#123456', score: 0 }],
    timer: { total: 30000, left: 25000, running: true },
    consult: { team: 0, total: 10000, left: 9000, running: true }
  };
  snapshot = original; await api.poll();
  const first = api.timer(), firstScene = screen.children[1];
  assert.equal(first.textContent, '9');
  env.advance(1000);
  snapshot = { ...original, rev: 2, consult: { ...original.consult, left: 8000 } };
  await api.poll();
  assert.equal(api.timer(), first, 'consult clock must not recreate the DOM');
  assert.equal(screen.children[1], firstScene);
  assert.equal(first.textContent, '8', 'consult clock must not use the ordinary question timer');
  snapshot = { ...snapshot, rev: 3, consult: { ...snapshot.consult, running: false, left: 6000 } };
  await api.poll(); assert.equal(api.timer().textContent, '6');
  const paused = api.timer();
  snapshot = { ...snapshot, rev: 4, consult: { ...snapshot.consult, left: 5000 } };
  await api.poll(); assert.equal(api.timer(), paused); assert.equal(paused.textContent, '5');
  env.advance(2000); api.updateTimer(); assert.equal(paused.textContent, '5', 'paused timer stays paused');
  snapshot = { ...snapshot, rev: 5, buzzer: false };
  await api.poll(); assert.match(screen.textContent, /Хто відповідає/);
  snapshot = { ...snapshot, rev: 6, question: { ...original.question, values: [{ team: 999, value: 20 }] },
    bid: { team: 999, value: 50 }, used: [{ team: 999, ability: 'a' }], consult: { ...snapshot.consult, team: 999 } };
  await api.poll(); assert.match(screen.textContent, /Question/, 'missing team must not freeze screen');
  snapshot = { ...snapshot, rev: 7, view: 'scores' };
  screen.failOnce = true; await api.poll(); await api.poll();
  assert.equal(calls.at(-1), 'public', 'failed render must request a full snapshot');
  assert.match(screen.textContent, /Рахунок/); assert.equal(api.timer(), null, 'leaving the question clears clock references');
  console.log('PASS public: consultation timer, pause, buzzer label, invalid team refs, retry and scene cleanup');
}
async function consoleTest() {
  const env = environment(), trace = [];
  let resolvePermission;
  env.sandbox.window = { isSecureContext: true,
    open() { trace.push('open'); return { closed: false, moveTo() { trace.push('move'); }, resizeTo() { trace.push('resize'); } }; },
    getScreenDetails() { trace.push('permission'); return new Promise(r => { resolvePermission = r; }); } };
  const src = fs.readFileSync(path.join(root, 'console.js'), 'utf8') +
    '\n;globalThis.__test = { openPublicScreen, tickTimers, App };';
  const api = load('console.js', src, env);
  const pending = api.openPublicScreen();
  assert.deepEqual(trace, ['open', 'permission'], 'open must happen synchronously before permission');
  const current = { availLeft: 0, availTop: 0, availWidth: 1000, availHeight: 800 };
  const second = { availLeft: 1000, availTop: 0, availWidth: 1920, availHeight: 1080 };
  resolvePermission({ screens: [current, second], currentScreen: current }); await pending;
  assert.deepEqual(trace, ['open', 'permission', 'move', 'resize']);
  const timer = new Element('span'); timer.textContent = '10';
  timer.dataset = { running: '1', left: '10000', total: '10000', at: '1000' };
  env.document.querySelectorAll = () => [timer]; env.advance(5000);
  api.App.lastOk = Date.now() - 4000; api.tickTimers();
  assert.equal(timer.textContent, '10', 'offline host must freeze its clock');
  console.log('PASS operator: popup activation order and disconnected countdown');
}
(async () => { await publicTest(); await consoleTest(); })().catch(e => { console.error(e); process.exitCode = 1; });
