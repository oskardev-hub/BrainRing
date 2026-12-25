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
  querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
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
    fillsScreen: () => false, BR: { channel: null, pollDelay: () => 350 }, Date: {now: () => 100000 + now}, URL, console, innerWidth: 1000, innerHeight: 800,
    window: { screen: { width: 1000, height: 800 } }, location: { hash: '', replace() {} },
    history: { replaceState() {} }, matchMedia: () => ({ matches: false, addEventListener() {} }),
    addEventListener() {}, setInterval() {}, setTimeout() { return 1; }, clearTimeout() {},
    toast() {}, notify() {}, Relay: { can: () => false, serve() {}, get: async () => null, label: () => '' } };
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
    '  globalThis.__test = { poll, updateTimer, TV, checkNetwork, timer: () => timerEl };\n})();');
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
  const clip = () => ({ paused: false, pause() { this.paused = true; }, removeAttribute() {}, load() {} });
  const intro = clip(), team = clip();
  screen.querySelectorAll = q => q === '.pic video' ? [intro] : [];
  Object.assign(api.TV, { node: team, wrap: {}, state: 'playing' });
  env.advance(4100); api.checkNetwork();
  assert.ok(team.paused && intro.paused, 'connection loss stops team and intro clips');
  assert.equal(api.TV.wrap, null, 'delayed media lookup cannot restart playback');
  snapshot = { status: 204 }; await api.poll();
  assert.ok(env.document.getElementById('net').classList.contains('on'), 'a stale 204 cannot clear disconnect');
  snapshot = original; await api.poll();
  assert.ok(env.document.getElementById('net').classList.contains('on'), 'a regressed revision from this boot is not fresh');
  snapshot = { ...original, rev: 7 }; await api.poll();
  assert.equal(calls.at(-1), 'public');
  assert.ok(!env.document.getElementById('net').classList.contains('on'));
  // Simulate a lagged full reply crossing the loss threshold. An old answer
  // must never cover a current question while the hall is reconnecting.
  let release;
  env.sandbox.BR.json = () => new Promise(resolve => { release = resolve; });
  const delayed = api.poll();
  env.advance(4100); api.checkNetwork();
  release({ ...original, rev: 8, question: { index: 0, answer: 'EXPIRED' } });
  await delayed;
  assert.ok(env.document.getElementById('net').classList.contains('on'));
  assert.doesNotMatch(screen.textContent, /EXPIRED/);
  env.sandbox.BR.json = async (_, route) => { calls.push(route); return snapshot; };
  snapshot = { ...original, rev: 9, view: 'intro', scenario: { blocks: [{ kind: 'info', title: 'Перерва', text: 'Зустрічаємося о 16:00' }] } };
  await api.poll();
  assert.equal(calls.at(-1), 'public');
  assert.match(screen.textContent, /Зустрічаємося о 16:00/, 'info block must not be shadowed by the intro video case');
  snapshot = { ...original, rev: 10, question: { index: 0, answer: 'VISIBLE' } };
  await api.poll(); assert.match(screen.textContent, /VISIBLE/);
  env.advance(4100); api.checkNetwork();
  assert.doesNotMatch(screen.textContent, /VISIBLE/, 'remove the last answer when freshness expires');
  console.log('PASS public: stale video cleanup, full recovery, consultation timer, pause, buzzer label, invalid team refs, retry and scene cleanup');
}
async function independentBootTest() {
  const env = environment();
  env.sandbox.AbortController = AbortController;
  // ScenarioRuntime::scenarioBegin and OperatorWeb::operatorBegin each
  // generate their own boot id, even when both APIs run on the same lamp.
  let state = { status: 200, boot: 13, rev: 1, mode: 'classic', view: 'logo', teams: [] };
  let classic = { v: 2, boot: 71, live: true, scenariosActive: false, phase: 'answering',
    q: 3, tm: 3, scores: false, screen: 'game', teams: [{ i: 3, name: 'Світанок', color: '#123456', score: 600 }] };
  env.sandbox.BR.json = async () => state;
  env.sandbox.fetch = async url => {
    assert.equal(url, '/arena/api/v2/public');
    return { ok: true, json: async () => classic };
  };
  const src = fs.readFileSync(path.join(root, 'public.js'), 'utf8').replace(
    /  poll\(\);\s*\}\)\(\);\s*$/,
    '  globalThis.__test = { poll };\n})();');
  const api = load('public.js', src, env);
  const screen = env.document.getElementById('screen');
  await api.poll();
  assert.match(screen.textContent, /Світанок/, 'two independent boot ids must not blank the Classic hall');
  assert.doesNotMatch(screen.textContent, /600/, 'only the Classic API can authorize scores');
  state = { status: 200, same: true, rev: 1, boot: 13 };
  classic = { ...classic, boot: 73 };
  await api.poll();
  assert.doesNotMatch(screen.textContent, /Світанок/, 'a v2 restart invalidates the pair');
  state = { status: 200, boot: 15, rev: 1, mode: 'classic', view: 'logo', teams: [] };
  await api.poll();
  assert.match(screen.textContent, /Світанок/, 'full snapshots after restart');
  classic = { ...classic, scenariosActive: true };
  await api.poll();
  assert.doesNotMatch(screen.textContent, /Світанок/, 'must not merge a racing switch to Scenario');
  assert.ok(env.document.getElementById('net').classList.contains('on'));
  console.log('PASS Classic: independent boot ids, no scores, concurrent mode switch');
}
async function consoleTest() {
  const env = environment(), trace = [];
  let resolvePermission;
  env.sandbox.window = { isSecureContext: true,
    open(url) { trace.push('open'); return { location: { pathname: url }, closed: false, focus() { trace.push('focus'); }, moveTo() { trace.push('move'); }, resizeTo() { trace.push('resize'); } }; },
    getScreenDetails() { trace.push('permission'); return new Promise(r => { resolvePermission = r; }); } };
  env.sandbox.AiGame = { owns: () => false }; // aigame.js is a separate page script
  const src = fs.readFileSync(path.join(root, 'console.js'), 'utf8') +
    '\n;globalThis.__test = { openPublicScreen, tickTimers, App };';
  const api = load('console.js', src, env);
  const pending = api.openPublicScreen();
  assert.deepEqual(trace, ['open', 'permission'], 'open must happen synchronously before permission');
  const current = { availLeft: 0, availTop: 0, availWidth: 1000, availHeight: 800 };
  const second = { availLeft: 1000, availTop: 0, availWidth: 1920, availHeight: 1080 };
  resolvePermission({ screens: [current, second], currentScreen: current }); await pending;
  assert.deepEqual(trace, ['open', 'permission', 'move', 'resize']);
  await api.openPublicScreen();
  assert.equal(trace.join(), 'open,permission,move,resize,focus', 'refocus does not reload a running clip');
  const timer = new Element('span'); timer.textContent = '10';
  timer.dataset = { running: '1', left: '10000', total: '10000', at: '1000' };
  env.document.querySelectorAll = () => [timer]; env.advance(5000);
  api.App.lastOk = env.sandbox.Date.now() - 4000; api.tickTimers();
  assert.equal(timer.textContent, '10', 'offline host must freeze its clock');
  console.log('PASS operator: popup activation order and disconnected countdown');
}
(async () => { await publicTest(); await independentBootTest(); await consoleTest(); })().catch(e => { console.error(e); process.exitCode = 1; });
