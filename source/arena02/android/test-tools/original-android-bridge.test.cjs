const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const test = require('node:test');

const script = fs.readFileSync(path.join(__dirname, '../assets/operator-android-local.js'), 'utf8');
function harness() {
  const requests = [];
  const window = {
    BRArenaLocal: {
      request(...args) { requests.push(['request', ...args]); },
      requestBytes(...args) { requests.push(['bytes', ...args]); },
      saveDocument(...args) { requests.push(['save', ...args]); },
      cancelRequest(id) { requests.push(['cancel', id]); },
    },
    fetch: () => { throw new Error('Only the native lamp transport may serve this route'); },
  };
  vm.runInNewContext(script, {
    window, document: { addEventListener() {} }, Headers, Response, atob, btoa, TextEncoder,
    TextDecoder, Blob, ArrayBuffer, Uint8Array, DOMException, setTimeout, clearTimeout,
  });
  return { window, requests };
}

test('reads hall state through the bridge and decodes the authoritative UTF-8 reply', async () => {
  const { window, requests } = harness();
  const pending = window.fetch('/arena/og/api/public');
  assert.deepEqual(requests, [['bytes', 1, 'GET', '/arena/og/api/public', '', 'application/octet-stream', '']]);
  window.brAndroidReply(1, 200, Buffer.from('{"phase":"Час"}').toString('base64'));
  assert.deepEqual(await (await pending).json(), { phase: 'Час' });
});

test('relays the bounded document to native transport, preserving Unicode and revision', async () => {
  const { window, requests } = harness();
  const body = '{"screen":"Питання", "sym":"🎲"}';
  const pending = window.fetch('/arena/og/api/doc?rev=42', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body });
  assert.deepEqual(requests, [['bytes', 1, 'POST', '/arena/og/api/doc?rev=42', '', 'application/json', Buffer.from(body).toString('base64')]]);
  window.brAndroidReply(1, 409, Buffer.from('{"res":"stale"}').toString('base64'));
  assert.equal((await pending).status, 409);
  await assert.rejects(window.fetch('/arena/og/api/doc?rev=43', { method: 'POST', body: 'Я'.repeat(6145) }), /too large/);
  await assert.rejects(window.fetch('https://example.com'), /Blocked request/);
  assert.equal(requests.length, 1);
});

test('production pairing uses the existing v2 form channel and Android JSON export uses SAF', async () => {
  const { window, requests } = harness();
  const pending = window.fetch('/arena/api/v2/pair', { method: 'POST', body: 'op=request' });
  assert.deepEqual(requests, [['request', 1, 'POST', '/arena/api/v2/pair', '', 'op=request']]);
  window.brAndroidReply(1, 200, Buffer.from('{}').toString('base64'));
  assert.equal((await pending).status, 200);
  const save = window.brAndroidFiles.save('game.json', 'application/json', '{}');
  assert.deepEqual(requests[1], ['save', 2, 'game.json', 'application/json', '{}']);
  window.brAndroidFileReply(2, 200, '');
  await save;
});
