import { createInterface } from 'node:readline/promises';
import { actions, connectClassic } from './classic-link.mjs';

const address = process.argv[2];
if (!address) {
  console.error('Використання: node classic-console.mjs <IP контролера>');
  process.exit(2);
}

function show({ status, question, phase, team, remainingMs, lamp, legacy, hold }) {
  const phases = { 0: 'читання', 2: 'кнопки відкриті', 3: 'відповідь', 4: 'підсумок питання', 6: 'час сплив', 7: 'підсумок гри' };
  const mode = hold ? 'відновлення' : lamp ? 'світильник' : legacy ? 'сумісний режим ПК' : phases[phase] ?? phase;
  console.log(`${status} · питання ${question} · ${mode}${team ? ` · команда ${team}` : ''}${remainingMs ? ` · ${Math.ceil(remainingMs / 1000)} с` : ''}`);
}

try {
  const link = await connectClassic(address);
  const terminal = createInterface({ input: process.stdin, output: process.stdout });
  terminal.once('close', () => link.close());
  let view = link.initial;
  try {
    console.log(['status', ...actions, 'exit'].join(' · '));
    show(view);
    for (;;) {
      const action = (await terminal.question('> ')).trim().toLowerCase();
      if (action === 'exit') break;
      if (!actions.includes(action) && action !== 'status') continue;
      try {
        view = action === 'status' ? await link.status() : await link.perform(action, view);
        show(view);
      } catch (error) {
        console.error(error.message);
      }
    }
  } finally {
    terminal.close();
    link.close();
  }
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
