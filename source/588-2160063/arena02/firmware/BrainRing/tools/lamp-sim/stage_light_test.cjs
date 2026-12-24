'use strict';
// light.js against the integer formulas of backends/wled/FX.cpp (mode_scan,
// blink, mode_rainbow_cycle, mode_breath) and the lamp's flash timing.
const assert = require('node:assert/strict');
const path = require('node:path');
globalThis.matchMedia = () => ({ matches: false, addEventListener() {} });
const L = require(path.resolve(__dirname, '../../web/arena/light.js'));
const base = { sig: 1, at: 0, scene: 0, fx: 0, on: true, sp: 140, in: 128, pal: 0, br: 100, dir: 0, c: [0x8273ff, 0, 0xffffff] };
const N = 96, main = [130, 115, 255], sum = v => v[0] + v[1] + v[2];

for (const sp of [0, 140, 255]) for (const t of [1, 777, 12345, 987654321, 4294967295]) {
  // mode_scan
  const cycle = 750 + (255 - sp) * 150, size = 1 + (128 * N >> 9);
  const prog = Math.floor(t % cycle * 65535 / cycle), led = Math.abs((prog * (N * 2 - size * 2) >>> 16) - (N - size));
  const row = L.pixels({ ...base, fx: 10, sp }, t, N);
  const lit = row.map((v, i) => sum(v) > 250 ? i : -1).filter(i => i >= 0);
  assert.ok(Math.abs(lit[0] - led) <= 1 && Math.abs(lit.length - size) <= 1, `scan ${sp}/${t}: ${lit[0]} != ${led}`);
  // blink
  const off = (255 - sp) * 20, on = 25 + (off * 128 >> 8);
  assert.deepEqual(L.pixels({ ...base, fx: 1, sp }, t, N)[5], t % (off + 50) <= on ? main : [0, 0, 0]);
  // mode_rainbow_cycle at its integer steps
  const counter = Number(BigInt(t) * BigInt((sp >> 2) + 2) & 0xffffn) >> 8;
  const wheel = p => { p = 255 - (p & 255); return p < 85 ? [255 - p * 3, 0, p * 3] : p < 170 ? [0, (p - 85) * 3, 255 - (p - 85) * 3] : [(p - 170) * 3, 255 - (p - 170) * 3, 0]; };
  L.pixels({ ...base, fx: 9, sp }, t, N).forEach((v, i) => {
    const want = wheel(Math.floor(i * (16 << Math.floor(128 / 29)) / N) + counter);
    v.forEach((x, k) => assert.ok(Math.abs(x - want[k]) <= 6, `rainbow ${sp}/${t}/${i}: ${v} != ${want}`));
  });
}
// mode_breath: never darker than 30/255 and never above the scene colour.
for (let t = 0; t < 8000; t += 37) { const v = L.pixels({ ...base, fx: 2 }, t, 1)[0]; assert.ok(v[2] >= 29.9 && v[2] <= 255.01); }
// The verdict flash ends by the lamp's clock, without another reply.
const verdict = { ...base, at: 1000, since: 100, left: 800, scene: 3, c: [0x00ff3e, 0, 0], next: { ...base, c: [0x112233, 0, 0] } };
assert.deepEqual(L.pixels(verdict, 1799, 1)[0], [0, 255, 62]); assert.deepEqual(L.pixels(verdict, 1800, 1)[0], [17, 34, 51]);
// False start: three red pulses, then the team colour (FalseStartCue.h).
const early = { ...base, at: 0, since: 0, left: 1500, scene: 8, c: [0x00ff00, 0, 0] };
assert.deepEqual([0, 119, 120, 240, 719, 720].map(t => L.pixels(early, t, 1)[0].join()), ['255,18,24', '255,18,24', '0,0,0', '255,18,24', '0,0,0', '0,255,0']);
// Lamp off, brightness, reversed strip.
assert.equal(sum(L.pixels({ ...base, on: false }, 0, 1)[0]), 0);
assert.deepEqual(L.pixels({ ...base, br: 50 }, 0, 1)[0], main.map(v => v / 2));
assert.deepEqual(L.pixels({ ...base, fx: 9, dir: 2 }, 50, N), L.pixels({ ...base, fx: 9 }, 50, N).reverse());
// Softened for the screen: an even row is unchanged, a dot keeps its place and light.
const even = L.soften(Array(96).fill(main), 6); assert.ok(even.every(v => v.every((x, k) => Math.abs(x - main[k]) < 1e-6)));
const dot = L.soften(Array.from({ length: 96 }, (_, i) => i === 40 ? [255, 0, 0] : [0, 0, 0]), 6).map(v => v[0]);
assert.ok(dot.indexOf(Math.max(...dot)) === 40 && Math.abs(dot.reduce((a, b) => a + b) - 255) < 1e-6);
// Which looks need real colours from the lamp.
assert.ok(L.native(base) && L.native({ ...base, fx: 69, pal: 2 }) && !L.native({ ...base, fx: 69 }) && !L.native({ ...base, fx: 66 }) && !L.native({ ...base, fx: 9, pal: 11 }));
assert.equal(L.parse('nonsense'), null); assert.deepEqual(L.parse('0102ff00ff00'), [[1, 2, 255], [0, 255, 0]]);
L.update({ ...base, sig: 77, at: 5000, fx: 66 }, undefined, 1000); assert.equal(L.lamp(1500), 5500); assert.equal(L.query(), '&light=77');
L.update({ fx: 'x' }, undefined, 1); assert.equal(L.light, null); assert.equal(L.query(), '');
console.log('PASS stage light: lamp formulas and phase for scan, blink, rainbow and breathe, flash hand-over, false start, fallback to real colours');
