// The frame around the hall screen repeats the stage lights. The lamp sends the
// effect it is running and its own clock; the usual effects are computed here
// with the lamp's formulas, so motion is smooth and in phase without extra
// requests. For any other effect the lamp adds a row of real colours to the
// polls the hall already makes. Left of the strip is left on the screen.
'use strict';
const StageLight = (() => {
  const WIDTH = 96, OWN = new Set([0, 1, 2, 8, 9, 10, 11, 12, 25]);
  const rgb = n => [n >> 16 & 255, n >> 8 & 255, n & 255];
  const mix = (a, b, k) => a.map((v, i) => v + (b[i] - v) * k);
  const wheel = p => {
    p = 255 - (p & 255);
    if (p < 85) return [255 - p * 3, 0, p * 3];
    if (p < 170) { p -= 85; return [0, p * 3, 255 - p * 3]; }
    p -= 170; return [p * 3, 255 - p * 3, 0];
  };
  // Palette 0 is the scene's own colours, 2 is its main colour only.
  // Rainbows have a colour wheel only without a palette.
  function native(d) {
    if (d.scene === 8) return true;
    if (d.fx === 69) return d.pal === 2;
    return OWN.has(d.fx) && (d.pal === 0 || d.pal === 2 && d.fx !== 8 && d.fx !== 9);
  }
  // The look valid at lamp time `t`: a verdict flash, then what follows it.
  function lookAt(light, t) {
    return light.next && t - light.at >= light.left ? light.next : light;
  }
  // Leaders of a finished game hold for 1.2 s and fade for 1.6 s.
  function leader(light, t) {
    const list = light.cycle;
    if (!list?.length) return null;
    if (list.length === 1) return rgb(list[0]);
    const age = Math.max(0, light.since + t - light.at), local = age % 2800;
    const step = Math.floor(age / 2800) % list.length, x = local < 1200 ? 0 : (local - 1200) / 1600;
    return mix(rgb(list[step]), rgb(list[(step + 1) % list.length]), x * x * (3 - 2 * x));
  }
  // Colours of the strip at lamp time `t` (WLED: strip.now), n points long.
  function pixels(light, t, n = WIDTH) {
    const d = lookAt(light, t), out = Array.from({ length: n }, () => [0, 0, 0]);
    if (d.on === false) return out;
    const color = d.c.map(rgb), main = (d === light && leader(light, t)) || color[0];
    // With the single-colour palette every palette lookup gives that colour.
    const second = d.pal === 0 ? color[1] : main, dark = color[1];
    const fill = value => out.fill(value);
    if (d.scene === 8) {
      const age = light.since + t - light.at;
      fill(age >= 720 ? main : age % 240 < 120 ? [255, 18, 24] : [0, 0, 0]);
    } else switch (d.fx) {
      case 1: { // blink
        const off = (255 - d.sp) * 20, lit = 25 + (off * d.in >> 8);
        fill(t % (off + 50) <= lit ? main : dark); break;
      }
      case 2: { // breathe
        let k = t * ((d.sp >> 3) + 10) % 65536, level = 0;
        k = Math.floor(k / 4) + Math.floor(k / 16);
        if (k < 16384) level = 32767 * Math.sin((k > 8192 ? 16384 - k : k) * Math.PI / 32768) / 103;
        fill(mix(dark, main, Math.min(255, 30 + level) / 255)); break;
      }
      case 8: { // colour loop
        const value = wheel(Math.floor(t * ((d.sp >> 2) + 2) % 65536 / 256));
        fill(d.in < 128 ? mix(value, [255, 255, 255], (128 - d.in) / 255) : value); break;
      }
      case 9: { // rainbow
        const start = t * ((d.sp >> 2) + 2) % 65536 / 256, span = 16 << Math.floor(d.in / 29);
        for (let i = 0; i < n; i++) out[i] = wheel(Math.floor(i * span / n + start)); break;
      }
      case 10: case 11: { // one or two dots running from end to end and back
        const cycle = 750 + (255 - d.sp) * 150, size = 1 + (d.in * n >> 9);
        const at = Math.abs(t % cycle / cycle * 2 * (n - size) - (n - size));
        fill(dark);
        // Whole pixels jump on a wide screen: light the edge ones partly.
        const dot = (from, value) => {
          for (let i = Math.max(0, Math.floor(from)); i < Math.min(n, from + size); i++)
            out[i] = mix(out[i], value, Math.max(0, Math.min(1, i + 1 - from, from + size - i)));
        };
        if (d.fx === 11) dot(n - size - at, d.pal === 0 && d.c[2] ? color[2] : main);
        dot(at, main); break;
      }
      case 12: { // fade
        const k = t * ((d.sp >> 3) + 10) % 65536;
        fill(mix(dark, main, (k < 32768 ? k : 65535 - k) / 32768)); break;
      }
      case 25: { // strobe series, then a rest in the second colour
        const flashes = Math.floor(d.in / 10) + 1, rest = 50 + 20 * (255 - d.sp);
        const at = t % (flashes * 100 + rest);
        fill(at < flashes * 100 && at % 100 < 25 ? main : second); break;
      }
      default: fill(main); // solid, and one-colour noise
    }
    const k = (d.br ?? 100) / 100;
    if (k !== 1) for (let i = 0; i < n; i++) out[i] = out[i].map(v => v * k);
    if (d.dir & 4) { const half = out.slice(); for (let i = 0; i < n; i++) out[i] = half[Math.min(n - 1, 2 * Math.min(i, n - 1 - i))]; }
    if (d.dir & 2) out.reverse();
    return out;
  }
  // A still frame for people who asked the system for less motion: no flashes.
  function still(light, t) {
    const d = lookAt(light, t);
    const off = d.on === false, list = d.fx === 8 || d.fx === 9 ? [255, 178, 36] : (d === light && leader(light, t)) || rgb(d.c[0]);
    return Array.from({ length: WIDTH }, () => off ? [0, 0, 0] : list);
  }
  const parse = text => /^([0-9a-f]{6})+$/.test(text || '') ? text.match(/.{6}/g).map(v => rgb(parseInt(v, 16))) : null;
  const valid = d => !!d && Array.isArray(d.c) && d.c.length === 3 && Number.isFinite(d.at) && Number.isInteger(d.fx);

  let light = null, offset = 0, before = null, after = null, sampledAt = 0, gap = 350;
  let canvas = null, pen = null, image = null, frame = 0, shown = false;
  function sample(text, now) {
    const row = parse(text); if (!row) return;
    if (after) gap = Math.min(700, Math.max(90, now - sampledAt));
    before = current(now) || row; after = row; sampledAt = now;
  }
  // Move from the previous sample to the newest one while the next is on its way.
  function current(now) {
    if (!after) return null;
    const k = Math.min(1, (now - sampledAt) / gap);
    return after.map((v, i) => mix(before[i] || v, v, k));
  }
  // `now` is the page time in the middle of the request which carried the look.
  function update(next, px, now) {
    if (next !== undefined) {
      const fresh = valid(next) ? next : null;
      if (!fresh || fresh.sig !== light?.sig) before = after = null;
      light = fresh;
      if (light) offset = light.at - now;
    }
    if (px) sample(px, now);
  }
  const calm = matchMedia('(prefers-reduced-motion: reduce)');
  function colors(now) {
    const t = Math.max(0, now + offset), d = lookAt(light, t);
    if (calm.matches || document.documentElement?.hasAttribute?.('data-still')) return still(light, t);
    return native(d) ? pixels(light, t) : current(now) || still(light, t);
  }
  // The hall sees light spilling over the edge, not the strip itself: two
  // running averages round off every hard edge. Edge colours continue outwards.
  function soften(row, reach) {
    for (let pass = 0; pass < 2; pass++) {
      const from = row, at = i => from[Math.max(0, Math.min(from.length - 1, i))], total = [0, 0, 0];
      for (let i = -reach; i <= reach; i++) at(i).forEach((v, k) => { total[k] += v; });
      row = from.map((_, i) => {
        const value = total.map(v => v / (2 * reach + 1)), next = at(i + reach + 1), old = at(i - reach);
        for (let k = 0; k < 3; k++) total[k] += next[k] - old[k];
        return value;
      });
    }
    return row;
  }
  function draw() {
    frame = 0;
    if (!shown || !light) return;
    const source = colors(performance.now()), data = image.data;
    const row = soften(Array.from({ length: WIDTH }, (_, i) => source[Math.floor(i * source.length / WIDTH)]), 6);
    for (let i = 0; i < WIDTH; i++) {
      const v = row[i];
      // An unlit pixel is a transparent one, not black paint over the scene.
      const top = Math.max(0, ...v), at = i * 4;
      for (let k = 0; k < 3; k++) data[at + k] = top ? v[k] * 255 / top : 0;
      data[at + 3] = top;
    }
    pen.putImageData(image, 0, 0);
    frame = requestAnimationFrame(draw);
  }
  // Returns whether the screen follows the lamp (otherwise public.css has the older glow).
  function show(on) {
    shown = !!(on && light);
    if (shown && !canvas) {
      canvas = document.createElement('canvas'); canvas.className = 'stage-light'; canvas.setAttribute('aria-hidden', 'true');
      canvas.width = WIDTH; canvas.height = 1; pen = canvas.getContext?.('2d');
      if (!pen) { canvas = null; shown = false; return false; }
      image = pen.createImageData(WIDTH, 1); document.body.append(canvas);
    }
    canvas?.classList.toggle('on', shown);
    if (shown && !frame) frame = requestAnimationFrame(draw);
    return shown;
  }
  // Query suffix of a revision poll: which look is known, and whether colours are needed.
  const query = () => !light ? '' : '&light=' + light.sig +
    (shown && !(native(light) && (!light.next || native(light.next))) ? '&px=1' : '');
  return { update, show, query, pixels, soften, native, parse, lamp: now => now + offset, get light() { return light; } };
})();
if (typeof module !== 'undefined') module.exports = StageLight;
