// UI preference only. Never send theme changes to the game controller.
(() => {
  const key = 'brainring.theme.v1',
    stillKey = 'brainring.still.v1';
  const labels = new Map([
    ['auto', 'Авто · за сезоном'],
    ['classic', 'Класична'],
    ['snow', 'Сніжна'],
    ['spring', 'Весняна'],
    ['summer', 'Літня'],
    ['autumn', 'Осіння'],
  ]);
  const picker = document.getElementById('theme');
  const note = document.getElementById('theme-note');
  const root = document.documentElement;
  const still = document.getElementById('still');
  const preview = document.getElementById('preview');
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  for (const [id, label] of labels) picker.add(new Option(label, id));
  let saved = true;
  function read(k) {
    try {
      return localStorage.getItem(k);
    } catch {
      saved = false;
    }
  }
  function write(k, value) {
    try {
      localStorage.setItem(k, value);
    } catch {
      saved = false;
    }
  }
  function apply(value, pause) {
    const mode = labels.has(value) ? value : 'auto';
    const season = ['snow', 'spring', 'summer', 'autumn'][Math.floor(((new Date().getMonth() + 1) % 12) / 3)];
    const theme = mode === 'auto' ? season : mode;
    picker.value = mode;
    still.checked = pause;
    root.toggleAttribute('data-still', pause || reduced.matches);
    if (theme === 'classic') delete root.dataset.season;
    else if (root.dataset.season !== theme) root.dataset.season = theme;
    document.querySelector('meta[name="theme-color"]').content = getComputedStyle(root)
      .getPropertyValue('--bg')
      .trim();
    if (preview) preview.textContent = labels.get(theme);
    if (note)
      note.textContent =
        (saved ? 'Для пульта й екрана залу в цьому браузері.' : 'Лише до закриття сторінки.') +
        (reduced.matches ? ' Рух вимкнено в системі.' : '');
  }
  function refresh() {
    apply(picker.value, still.checked);
  }
  function load() {
    apply(read(key), read(stillKey) === '1');
  }
  load();
  picker.addEventListener('change', () => {
    write(key, picker.value);
    refresh();
  });
  still.addEventListener('change', () => {
    write(stillKey, still.checked ? '1' : '0');
    refresh();
  });
  window.addEventListener('storage', (e) => {
    if (e.key === key || e.key === stillKey || e.key === null) load();
  });
  if (reduced.addEventListener) reduced.addEventListener('change', refresh);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) refresh();
  });
  window.addEventListener('pageshow', (e) => {
    if (e.persisted && saved) load();
  });
  setInterval(() => {
    if (!document.hidden && picker.value === 'auto') refresh();
  }, 60000);
})();
