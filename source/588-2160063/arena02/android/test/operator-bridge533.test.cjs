// Contract checks for the actual bundled shim. No network, Android or firmware mocks.
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { runInNewContext } = require('node:vm');

(async () => {
  const calls = [], assets = [], listeners = [];
  const window = {
    fetch: async (...args) => { assets.push(args); return new Response('{}'); },
    BRArenaLocal: {
      request: (...args) => calls.push({ kind: 'legacy', args }),
      requestBytes: (...args) => calls.push({ kind: 'bytes', args }),
      cancelRequest: (...args) => calls.push({ kind: 'cancel', args }),
      openDocument: (...args) => calls.push({ kind: 'open', args }),
      saveDocument: (...args) => calls.push({ kind: 'save', args }),
      showPublic: () => calls.push({ kind: 'public' })
    }
  };
  runInNewContext(readFileSync(join(__dirname, '../assets/operator-android-local.js'), 'utf8'), {
    window, document: { addEventListener: (...args) => listeners.push(args) },
    Uint8Array, ArrayBuffer, Blob, TextEncoder, TextDecoder, Response, Headers, DOMException,
    atob, btoa, setTimeout, clearTimeout
  });

  // A chunk can end inside a Ukrainian/emoji code point. The native lane must
  // receive the bytes unchanged; only the complete download is decoded by the app.
  const utf8 = new TextEncoder().encode('Їжачки 🎯');
  const chunk = utf8.subarray(0, utf8.length - 2);
  const pending = window.fetch('/arena/scenarios/api/v1/scenario?id=cup&upload=0123456789abcdef01234567&offset=0', {
    method: 'PUT', body: chunk, headers: { 'Content-Type': 'application/octet-stream' }
  });
  const request = calls.at(-1); assert.equal(request.kind, 'bytes');
  assert.deepEqual(Buffer.from(request.args[5], 'base64'), Buffer.from(chunk));
  window.brAndroidReply(request.args[0], 200, Buffer.from(chunk).toString('base64'), { 'X-Total': '96000' });
  const reply = await pending;
  assert.equal(reply.headers.get('x-total'), '96000');
  assert.deepEqual(Buffer.from(await reply.arrayBuffer()), Buffer.from(chunk));
  const before = calls.length;
  await assert.rejects(window.fetch('/arena/scenarios/api/v1/scenario', { method: 'PUT', body: new Uint8Array(8193) }), /too large/);
  assert.equal(calls.length, before);

  const abort = new AbortController();
  const aborted = window.fetch('/arena/scenarios/api/v1/state', { signal: abort.signal });
  const old = calls.at(-1).args[0]; abort.abort();
  await assert.rejects(aborted, error => error.name === 'AbortError');
  assert.deepEqual(calls.at(-1), { kind: 'cancel', args: [old] });
  window.brAndroidReply(old, 200, Buffer.from('old').toString('base64'));
  const malformed = window.fetch('/arena/scenarios/api/v1/state');
  window.brAndroidReply(calls.at(-1).args[0], 200, '!not base64!');
  await assert.rejects(malformed);

  const exported = window.brAndroidFiles.save('cup.json', 'application/json', '{"title":"Їжачки 🎯"}');
  const save = calls.at(-1); assert.equal(save.kind, 'save');
  let settled = false; exported.then(() => { settled = true; });
  await Promise.resolve(); assert.equal(settled, false);
  window.brAndroidFileReply(save.args[0], 200, ''); await exported;
  const imported = window.brAndroidFiles.open();
  window.brAndroidFileReply(calls.at(-1).args[0], 200, Buffer.from(JSON.stringify({name:'cup.json',mime:'application/json',text:'Їжачки 🎯'})).toString('base64'));
  assert.equal((await imported).text, 'Їжачки 🎯');
  const cancelled = window.brAndroidFiles.open();
  window.brAndroidFileReply(calls.at(-1).args[0], 0, '');
  await assert.rejects(cancelled, error => error.name === 'AbortError');
  const invalidText = window.brAndroidFiles.open();
  window.brAndroidFileReply(calls.at(-1).args[0], 200, Buffer.from([0xff]).toString('base64'));
  await assert.rejects(invalidText);

  await window.fetch('/arena/scenarios/examples/cup.json'); assert.equal(assets.length, 1);
  await assert.rejects(window.fetch('https://example.com/secret'));
  assert.equal(listeners.length, 1);
  const handler = listeners[0][1];
  handler({ target: { closest: selector => { assert.equal(selector, 'button#screen'); return null; } },
    preventDefault: () => { throw new Error('Public media playback must remain clickable'); } });
  let prevented = false, stopped = false;
  handler({ target: { closest: () => ({}) }, preventDefault: () => { prevented = true; }, stopImmediatePropagation: () => { stopped = true; } });
  assert.ok(prevented && stopped); assert.equal(calls.at(-1).kind, 'public');
  console.log('PASS Android shim: exact byte chunks, bounds, cancellation, invalid replies, async files, assets and public media clicks');
})().catch(error => { console.error(error); process.exitCode = 1; });
