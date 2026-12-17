'use strict';
// USB PIN page (android/assets/owner.html = BrainRing_USB.html for the PC):
//   node usb_owner_page.test.cjs OWNER_HTML [SCREENS_DIR]
// A fake Web Serial port answers like LampPin.h: BR-OWNER?, BR-PIN?, BR-PIN <new>,
// BR-REBOOT (NONE without a pending PIN, BUSY while buttons are open, OK).
const assert = require('node:assert/strict');
const fs = require('node:fs'), path = require('node:path');
const {chromium} = require('playwright');

const fakeSerial = () => {
  const lamp = {pin: '482913', pending: null, busy: false, rebooted: 0, log: []};
  window.__lamp = lamp;
  const answer = cmd => {
    lamp.log.push(cmd);
    if (cmd === 'BR-OWNER?') return 'BR-OWNER LAMP-1';
    if (cmd === 'BR-PIN?') return 'BR-PIN ' + lamp.pin;
    let m = /^BR-PIN ([0-9]{6})$/.exec(cmd);
    if (m) { if (m[1] === lamp.pin) return 'BR-PIN ERROR'; lamp.pending = m[1]; return 'BR-PIN REBOOT'; }
    if (cmd === 'BR-REBOOT') {
      if (!lamp.pending) return 'BR-REBOOT NONE';
      if (lamp.busy) return 'BR-REBOOT BUSY';
      lamp.pin = lamp.pending; lamp.pending = null; lamp.rebooted++;
      setTimeout(() => port.dispatch(), 50);
      return 'BR-REBOOT OK';
    }
    return '';
  };
  let queue = [], wake = null;
  const push = text => { queue.push(new TextEncoder().encode(text)); if (wake) { wake(); wake = null; } };
  let pending = '';
  const listeners = [];
  const port = {
    readable: null, writable: null,
    async open() {
      this.readable = new ReadableStream({async pull(c) { while (!queue.length) await new Promise(r => wake = r); c.enqueue(queue.shift()); }});
      this.writable = new WritableStream({write(chunk) {
        pending += new TextDecoder().decode(chunk);
        let i; while ((i = pending.indexOf('\n')) >= 0) { const line = pending.slice(0, i).trim(); pending = pending.slice(i + 1); if (line) { const r = answer(line); if (r) push('boot noise\r\n' + r + '\r\n'); } }
      }});
    },
    async setSignals() {}, async close() {},
    dispatch() { for (const f of listeners) f({target: port}); },
  };
  Object.defineProperty(navigator, 'serial', {value: {
    async requestPort() { return port; },
    addEventListener(type, f) { if (type === 'disconnect') listeners.push(f); },
  }});
};

(async () => {
  const [html, shots] = process.argv.slice(2).map(p => p && path.resolve(p));
  const browser = await chromium.launch(process.env.BR_CHROMIUM ? {executablePath: process.env.BR_CHROMIUM} : {});
  const errors = [];
  try {
    // Android bridge: loading the page is not permission to talk to USB.
    const phone=await browser.newPage({viewport:{width:320,height:640}});
    await phone.clock.install();
    phone.setDefaultTimeout(4000);
    phone.on('pageerror',e=>errors.push(String(e)));
    await phone.addInitScript(()=>{
      window.__sent=[];
      window.OwnerUSB={send(cmd){window.__sent.push(cmd);}};
    });
    await phone.goto('file://'+html);
    assert.deepEqual(await phone.evaluate(()=>window.__sent),[],'USB must be opened by a deliberate tap');
    await phone.locator('#connect').click();
    assert.deepEqual(await phone.evaluate(()=>window.__sent),['BR-OWNER?']);
    await phone.evaluate(()=>usbReply('DENIED'));
    assert(await phone.locator('#connect').isEnabled());
    await phone.locator('#connect').click();
    await phone.evaluate(()=>usbReply('READY'));
    assert.equal(await phone.locator('#code').innerText(),'••••••');
    await phone.locator('#show').click();
    assert.equal(await phone.evaluate(()=>window.__sent.at(-1)),'BR-PIN?');
    // An old reply must not reveal the PIN after switching away and back.
    await phone.evaluate(()=>{window.onblur();window.onfocus();usbReply('BR-PIN 482913');});
    assert.equal(await phone.locator('#code').innerText(),'••••••');
    await phone.locator('#show').click();await phone.evaluate(()=>usbReply('BR-PIN 482913'));
    assert.equal(await phone.locator('#code').innerText(),'482913');
    await phone.clock.fastForward(15001);
    assert.equal(await phone.locator('#code').innerText(),'••••••');
    await phone.locator('#show').click();await phone.evaluate(()=>usbReply('BR-PIN 482913'));
    await phone.evaluate(()=>window.onblur());
    assert.equal(await phone.locator('#code').innerText(),'••••••');
    await phone.evaluate(()=>window.onfocus());
    await phone.locator('#show').click();await phone.evaluate(()=>usbReply('BR-PIN REBOOT'));
    assert(await phone.locator('#done').isVisible());
    await phone.evaluate(()=>usbReply('BR-REBOOT NONE'));
    assert(await phone.locator('#controls').isVisible());
    await phone.locator('#edit').click();
    await phone.locator('#first').fill('705318');await phone.locator('#second').fill('705318');
    await phone.evaluate(()=>usbReply('DETACHED'));
    assert.equal(await phone.locator('#first').inputValue(),'');
    assert.equal(await phone.locator('#second').inputValue(),'');
    assert(await phone.locator('#start').isVisible());
    assert(await phone.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    assert(await phone.evaluate(()=>window.__sent.every(c=>c==='BR-OWNER?'||c==='BR-PIN?')));
    await phone.close();
    const page = await browser.newPage({viewport: {width: 412, height: 860}});
    page.setDefaultTimeout(6000);
    page.on('pageerror', e => errors.push(String(e)));
    await page.addInitScript(fakeSerial);
    await page.goto('file://' + html);
    const shot = async name => { if (shots) await page.screenshot({path: path.join(shots, name + '.png')}); };
    await page.locator('#connect').click();
    await page.locator('#controls:not([hidden])').waitFor();
    assert.match(await page.locator('#status').innerText(), /підключена/);
    await page.locator('#show').click();
    await page.locator('#code', {hasText: '482913'}).waitFor();
    await shot('usb-1-connected');
    // Apply before a new PIN exists: nothing to restart.
    await page.locator('#edit').click();
    await page.locator('#first').fill('123456'); await page.locator('#second').fill('123456');
    await page.locator('#save').click();
    assert.match(await page.locator('#error').innerText(), /6 цифр/);
    await page.locator('#first').fill('705318'); await page.locator('#second').fill('705319');
    await page.locator('#save').click();
    assert.match(await page.locator('#error').innerText(), /не збігаються/);
    await page.locator('#first').fill('705318');await page.locator('#first').press('Enter');
    assert(await page.locator('#second').evaluate(e=>document.activeElement===e));
    await page.locator('#second').fill('705318');await page.locator('#second').press('Enter');
    await page.locator('#done:not([hidden])').waitFor();
    assert.equal(await page.evaluate(() => window.__lamp.pending), '705318');
    await shot('usb-2-saved');
    // Buttons open on the lamp: the restart waits, the page says why.
    await page.evaluate(() => { window.__lamp.busy = true; });
    await page.locator('#reboot').click();
    await page.locator('#error', {hasText: 'Завершіть питання'}).waitFor();
    assert.equal(await page.evaluate(() => window.__lamp.rebooted), 0);
    await page.evaluate(() => { window.__lamp.busy = false; });
    await page.locator('#reboot').click();
    await page.locator('#status', {hasText: 'перезапускається'}).waitFor();
    assert(await page.locator('#reboot').isHidden());
    await page.waitForTimeout(200); // the lamp drops USB while it restarts
    assert(await page.locator('#done').isVisible(), 'the done screen stays after the USB link drops');
    assert.equal(await page.evaluate(() => window.__lamp.pin), '705318');
    await shot('usb-3-restarted');
    assert.deepEqual(errors, []);
    console.log('PASS usb owner page: show PIN, validation, save, busy restart refused, restart applies PIN');
  } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
