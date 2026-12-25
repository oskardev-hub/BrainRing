// Put into the lamp's index.html by tools/arena_web_build.py instead of the four big
// <script> tags: the pult, the editor and the AI kit travel as one LZMA file, about a
// tenth smaller than gzip. Android and the tests of single files use the plain files.
(() => {
  // Plain LZMA (.lzma) with a known size, after the public LZMA specification.
  const unpack = b => {
    const word = i => (b[i] | b[i + 1] << 8 | b[i + 2] << 16) + b[i + 3] * 16777216;
    const lc = b[0] % 9, lp = (b[0] / 9 | 0) % 5, pb = b[0] / 45 | 0, out = new Uint8Array(word(5));
    const P = new Uint16Array(1847 + (768 << lc + lp)).fill(1024);
    let i = 18, range = 4294967295, code = ((b[14] << 16 | b[15] << 8 | b[16]) * 256) + b[17], n = 0, state = 0, r0 = 0, r1 = 0, r2 = 0, r3 = 0;
    const shift = () => { if (range < 16777216) { range *= 256; code = code * 256 + b[i++]; } };
    const bit = k => {
      const bound = (range >>> 11) * P[k]; let v = 0;
      if (code < bound) { range = bound; P[k] += 2048 - P[k] >> 5; } else { range -= bound; code -= bound; P[k] -= P[k] >> 5; v = 1; }
      shift(); return v;
    };
    const tree = (at, bits) => { let m = 1; for (let j = 0; j < bits; j++) m = m * 2 + bit(at + m); return m - (1 << bits); };
    const back = (at, bits) => { let m = 1, s = 0; for (let j = 0; j < bits; j++) { const v = bit(at + m); m = m * 2 + v; s += v * 2 ** j; } return s; };
    const size = (at, ps) => !bit(at) ? tree(at + 2 + ps * 8, 3) : !bit(at + 1) ? 8 + tree(at + 130 + ps * 8, 3) : 16 + tree(at + 258, 8);
    while (n < out.length) {
      const ps = n & (1 << pb) - 1; let len;
      if (!bit(state * 16 + ps)) {
        const at = 1847 + 768 * (((n & (1 << lp) - 1) << lc) + ((n ? out[n - 1] : 0) >> 8 - lc)); let m = 1;
        if (state > 6) { let old = out[n - r0 - 1]; do { const v = old >> 7 & 1, w = bit(at + (1 + v << 8) + m); old <<= 1; m = m * 2 + w; if (v !== w) break; } while (m < 256); }
        while (m < 256) m = m * 2 + bit(at + m);
        out[n++] = m; state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6; continue;
      }
      if (bit(192 + state)) {
        if (!bit(204 + state)) {
          if (!bit(240 + state * 16 + ps)) { state = state < 7 ? 9 : 11; out[n] = out[n - r0 - 1]; n++; continue; }
        } else {
          let d; if (!bit(216 + state)) d = r1; else { if (!bit(228 + state)) d = r2; else { d = r3; r3 = r2; } r2 = r1; }
          r1 = r0; r0 = d;
        }
        len = size(1333, ps); state = state < 7 ? 8 : 11;
      } else {
        r3 = r2; r2 = r1; r1 = r0; len = size(819, ps); state = state < 7 ? 7 : 10;
        const slot = tree(432 + Math.min(len, 3) * 64, 6), bits = (slot >> 1) - 1; r0 = slot;
        if (slot > 3) {
          r0 = (2 + slot % 2) * 2 ** bits;
          if (slot < 14) r0 += back(688 + r0 - slot, bits);
          else { let d = 0; for (let j = 4; j < bits; j++) { range = Math.floor(range / 2); const v = code >= range; if (v) code -= range; d = d * 2 + v; shift(); } r0 += d * 16 + back(803, 4); }
        }
      }
      if (r0 >= n) throw Error('lzma');
      for (len += 2; len-- && n < out.length; n++) out[n] = out[n - r0 - 1];
    }
    return out;
  };
  const files = window.BRFiles = {}; // name -> bytes, see AiGame.kit
  const load = async tries => {
    try {
      const r = await fetch('/arena/scenarios/pult.lz'); if (!r.ok) throw Error(r.status);
      const all = unpack(new Uint8Array(await r.arrayBuffer())); let at = all.indexOf(10) + 1;
      for (const [name, length] of JSON.parse(new TextDecoder().decode(all.subarray(0, at)))) files[name] = all.subarray(at, at += length);
    } catch (e) {
      if (tries) return setTimeout(load, 1500, tries - 1);
      document.body.textContent = 'Пульт не завантажився. Перевірте зв’язок із лампою й оновіть сторінку.'; return;
    }
    for (const name in files) if (name.endsWith('.js')) {
      const s = document.createElement('script'); s.textContent = new TextDecoder().decode(files[name]) + '\n//# sourceURL=/arena/scenarios/' + name; document.body.append(s);
    }
  };
  load(8);
})();
