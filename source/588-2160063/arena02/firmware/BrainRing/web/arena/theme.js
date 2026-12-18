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
  const picker = document.getElementById('theme') || document.createElement('select');
  const note = document.getElementById('theme-note');
  const root = document.documentElement;
  // The lamp and the offline simulator both allow local blob images. Keep
  // one trusted mark for this document's lifetime, including bfcache restores.
  const buzzer = new Blob([`<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'>
    <linearGradient id='d' x1='0' y1='0' x2='0' y2='1'><stop stop-color='#ffe3a6'/><stop offset='1' stop-color='#eca744'/></linearGradient>
    <path d='M28.977 12.279A13.5 13.5 0 1 1 19.721 3.023' fill='none' stroke='#f5c976' stroke-width='3' stroke-linecap='round'/>
    <circle cx='16' cy='16' r='7.5' fill='url(#d)'/>
  </svg>`], { type: 'image/svg+xml' });
  root.style.setProperty('--br-buzzer', 'url("' + URL.createObjectURL(buzzer) + '")');
  const still = document.getElementById('still') || document.createElement('input');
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
    if (!document.hidden) saved ? load() : refresh();
  });
  window.addEventListener('pageshow', (e) => {
    if (e.persisted && saved) load();
  });
  setInterval(() => {
    if (!document.hidden && picker.value === 'auto') refresh();
  }, 60000);
})();
