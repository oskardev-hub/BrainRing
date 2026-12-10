'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const script = fs.readFileSync(path.join(__dirname, '../../web/arena/season.js'), 'utf8');
process.env.TZ = 'Europe/Kyiv';

function pageAt(date) {
  const colors = {}, updates = [];
  let now = date, hidden = false, refresh;
  const listeners = new Map();
  const env = {
    Date: class extends Date { constructor(...args) { super(...(args.length ? args : [now])); } },
    document: {
      get hidden() { return hidden; },
      documentElement: {style: {setProperty(name, value) {colors[name] = value; updates.push(name);}}},
      addEventListener(name, callback) {listeners.set(name, callback);}
    },
    addEventListener(name, callback) {listeners.set(name, callback);},
    setInterval(callback, ms) {assert.equal(ms, 3600000); refresh = callback;}
  };
  vm.runInNewContext(script, env);
  return {
    colors, updates,
    setTime(date) {now = date; refresh();},
    setVisible(visible) {hidden = !visible; listeners.get('visibilitychange')();}
  };
}

test('all four local boundaries interpolate their neutral colors', () => {
  for (const month of [2, 5, 8, 11]) {
    const page = pageAt(new Date(2028, month, -13));
    const bg = () => page.colors['--season-bg'];
    const start = bg(), seen = new Set([start]);
    let previous = start;
    for (let hour = 1; hour <= 28 * 24; hour++) {
      page.setTime(new Date(2028, month, -13, hour));
      const next = bg();
      for (const offset of [1,3,5]) {
        assert.ok(Math.abs(parseInt(next.slice(offset,offset+2),16) -
                           parseInt(previous.slice(offset,offset+2),16)) <= 1);
      }
      seen.add(next);
      previous = next;
    }
    assert.notEqual(previous, start);
    assert.ok(seen.size > 10);
  }
});

test('year rollover, no background writes, correct first paint', () => {
  const page = pageAt(new Date(2027, 11, 31, 23, 59));
  assert.equal(page.colors['--season-bg'], '#0c192c');
  assert.equal(page.updates.length, 6);
  page.setTime(new Date(2028, 0, 1));
  assert.equal(page.updates.length, 6);
  page.setVisible(false);
  page.setTime(new Date(2028, 3, 15));
  assert.equal(page.colors['--season-bg'], '#0c192c');
  page.setVisible(true);
  assert.equal(page.colors['--season-bg'], '#0c1b1c');
});
