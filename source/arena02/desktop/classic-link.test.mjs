import assert from 'node:assert/strict';
import { createSocket } from 'node:dgram';
import { once } from 'node:events';
import test from 'node:test';
import { connectClassic } from './classic-link.mjs';

test('desktop sends the displayed attempt and retries the exact datagram', async t => {
  const server = createSocket('udp4');
  t.after(() => server.close());
  server.bind(0, '127.0.0.1');
  await once(server, 'listening');

  let first;
  let sends = 0;
  let observedRound = 258;
  let expectedStatus = 0;
  const verify = [];
  server.on('message', (packet, client) => {
    const checksum = p => p.reduce((sum, b) => sum ^ b, 0);
    assert.equal(packet.length, 64);
    assert.equal(checksum(packet), 0);
    assert.equal(packet.subarray(0, 8).toString(), 'BRTST002');

    const reply = Buffer.alloc(64);
    packet.copy(reply, 0, 0, 8);
    packet.copy(reply, 12, 12, 20);
    const op = packet[9];
    reply[8] = op === 0 ? 2 : 3;
    if (op !== 0) {
      assert.equal(packet[31], 1);
      reply[9] = 1;
      reply[11] = op;
      reply.writeUInt32LE(0xf1234567, 20);
      reply.writeUInt32LE(0xa7654321, 24);
      reply.writeUInt16LE(observedRound, 28);
      reply[30] = observedRound & 255;
      reply[31] = 3;
      reply[32] = 2;
      reply.writeUInt16LE(47, 41);
    }
    if (op === 15) {
      sends += 1;
      verify.push({
        generation: packet.readUInt32LE(20),
        question: packet.readUInt16LE(24),
        phase: packet[26],
        team: packet[27],
        action: packet[28],
        token: packet[29],
        boot: packet.readUInt32LE(32),
      });
      if (sends === 1) {
        first = Buffer.from(packet);
        return; // Simulate a lost receipt.
      }
      if (sends === 2) assert.deepEqual(packet, first);
      reply[10] = expectedStatus;
    }
    reply[63] = checksum(reply);
    server.send(reply, client.port, client.address);
  });

  const link = await connectClassic('127.0.0.1', server.address().port);
  t.after(() => link.close());
  assert.equal(link.initial.question, 258);
  assert.equal(link.initial.remainingMs, 4700);

  let result = await link.perform('correct', link.initial);
  assert.equal(result.status, 'accepted');
  assert.equal(sends, 2);
  assert.deepEqual(verify[1], {
    generation: 0xa7654321, question: 258, phase: 3, team: 2,
    action: 1, token: 2, boot: 0xf1234567,
  });

  expectedStatus = 1;
  observedRound = 259;
  result = await link.perform('wrong', link.initial);
  assert.equal(result.status, 'stale');
  assert.equal(result.question, 259);
  assert.equal(verify[2].question, 258);
  assert.equal(verify[2].action, 2);
  assert.equal(sends, 3);
});
