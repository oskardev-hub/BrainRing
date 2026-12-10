/* Calendar palette for the client. Local civil time is independent of the lamp and internet. */
(() => {
  const palettes = [
    [0x14243b, 0x0c192c, 0x182b41, 0x345470, 0x7799bc, 0xc3dfff], // winter
    [0x142e2c, 0x0c1b1c, 0x1b3834, 0x356059, 0x79a89b, 0xb6ead6], // spring
    [0x30301d, 0x171a13, 0x343521, 0x555b35, 0xa4ab72, 0xeff3b2], // summer
    [0x34232c, 0x21151c, 0x3b2830, 0x613e42, 0xb28788, 0xffd1bd], // autumn
  ];
  const dayMs = 86400000, halfWindow = 14;
  const boundaries = [[11, 0], [2, 1], [5, 2], [8, 3]]; // month (zero-based), incoming palette
  function colors(date) {
    const year = date.getFullYear();
    const day = Date.UTC(year, date.getMonth(), date.getDate()) / dayMs +
      (date.getHours() * 60 + date.getMinutes()) / 1440;
    let from = 0, to = 0, mix = 0;
    for (const shift of [-1, 0, 1]) {
      for (const [month, next] of boundaries) {
        const delta = day - Date.UTC(year + shift, month, 1) / dayMs;
        if (Math.abs(delta) > halfWindow) continue;
        from = (next + 3) % 4;
        to = next;
        const t = (delta + halfWindow) / (2 * halfWindow);
        mix = t * t * (3 - 2 * t);
      }
    }
    if (from === to) {
      const month = date.getMonth();
      from = to = month < 2 || month === 11 ? 0 : month < 5 ? 1 : month < 8 ? 2 : 3;
    }
    return palettes[from].map((color, i) => {
      const target = palettes[to][i];
      const values = [16, 8, 0].map(shift => {
        const a = (color >> shift) & 255, b = (target >> shift) & 255;
        return Math.round(a + (b - a) * mix).toString(16).padStart(2, '0');
      });
      return '#' + values.join('');
    });
  }
  const names = ['top', 'bg', 'surface', 'raised', 'line', 'accent'];
  let rendered = '';
  function apply() {
    const next = colors(new Date());
    if (rendered === next.join()) return;
    rendered = next.join();
    names.forEach((name, i) => document.documentElement.style.setProperty('--season-' + name, next[i]));
  }
  apply();
  setInterval(() => { if (!document.hidden) apply(); }, 60 * 60 * 1000);
  document.addEventListener('visibilitychange', apply);
  addEventListener('pageshow', apply);
})();
