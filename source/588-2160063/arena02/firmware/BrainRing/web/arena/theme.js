// Local presentation preference shared by the console and projector tabs.
(() => {
  const key = 'brainring.theme.v1';
  const labels = new Map([
    ['auto', 'Авто · за сезоном'], ['classic', 'Класична'], ['snow', 'Сніжна'],
    ['spring', 'Весняна'], ['summer', 'Літня'], ['autumn', 'Осіння']
  ]);
  const picker = document.getElementById('theme');
  const note = document.getElementById('theme-note');
  for (const [id, label] of labels) picker.add(new Option(label, id));
  let saved = true;
  function apply(value) {
    const mode = labels.has(value) ? value : 'auto';
    const season = ['snow', 'spring', 'summer', 'autumn'][Math.floor(((new Date().getMonth() + 1) % 12) / 3)];
    const theme = mode === 'auto' ? season : mode;
    picker.value = mode;
    const root = document.documentElement;
    if (theme === 'classic') delete root.dataset.season;
    else root.dataset.season = theme;
    document.querySelector('meta[name="theme-color"]').content = getComputedStyle(root).getPropertyValue('--bg').trim();
    if (note) note.textContent = (mode === 'auto' ? 'Зараз — ' + labels.get(theme).toLowerCase() + '. ' : '') +
      (saved ? 'Для пульта й екрана залу в цьому браузері.' : 'Лише до закриття сторінки.');
  }
  let initial;
  try { initial = localStorage.getItem(key); } catch { saved = false; }
  apply(initial);
  picker.addEventListener('change', () => {
    try { localStorage.setItem(key, picker.value); saved = true; } catch { saved = false; }
    apply(picker.value);
  });
  window.addEventListener('storage', e => {
    if (e.key === key || e.key === null) apply(e.newValue);
  });
  function refresh() { if (picker.value === 'auto') apply('auto'); }
  document.addEventListener('visibilitychange', refresh);
  window.addEventListener('pageshow', refresh);
  setInterval(refresh, 60000);
})();
