import { randomBytes } from 'node:crypto';
import { createSocket } from 'node:dgram';
import { once } from 'node:events';
import { isIPv4 } from 'node:net';

const magic = Buffer.from('BRTST002');
const version = 1;
const read = 14;
const command = 15;
const statuses = ['accepted', 'stale', 'unavailable', 'invalid', 'conflict', 'out-of-order'];
export const actions = Object.freeze(['open', 'correct', 'wrong', 'next', 'skip', 'finish', 'restart']);

function checksum(data) {
  return data.reduce((sum, byte) => sum ^ byte, 0);
}

function decode(data) {
  const status = statuses[data[10]];
  if (!status || !data.readUInt32LE(20)) throw new Error('Invalid controller reply');
  return {
    status,
    boot: data.readUInt32LE(20),
    generation: data.readUInt32LE(24),
    question: data.readUInt16LE(28),
    token: data[30],
    phase: data[31],
    team: data[32],
    lamp: Boolean(data[33] & 1),
    legacy: Boolean(data[33] & 2),
    hold: Boolean(data[33] & 4),
    remainingMs: data.readUInt16LE(41) * 100,
  };
}

class ReplyTimeout extends Error {
  constructor() {
    super('No reply from the BrainRing controller');
  }
}

export async function connectClassic(address, port = 48539) {
  if (!isIPv4(address)) throw new Error('Enter the IPv4 address of the controller');
  const socket = createSocket('udp4');
  socket.on('error', () => {});
  let timer;
  let closed = false;
  let cancelled;
  let sequence = 0;
  const sid = randomBytes(4).readUInt32LE() || 1;
  let ready = Promise.resolve();
  let pending = 0;

  function close() {
    if (closed) return;
    closed = true;
    clearInterval(timer);
    cancelled?.(new Error('Controller link closed'));
    socket.close();
  }

  function exchange(op, fill) {
    sequence = ((sequence + 1) >>> 0) || 1;
    const id = sequence;
    const packet = Buffer.alloc(64);
    magic.copy(packet);
    packet[8] = 1;
    packet[9] = op;
    packet.writeUInt32LE(id, 12);
    packet.writeUInt32LE(sid, 16);
    if (op >= read) packet[31] = version;
    fill?.(packet);
    packet[63] = checksum(packet);

    return new Promise((resolve, reject) => {
      let tries = 0;
      let done = false;
      function finish(error, data) {
        if (done) return;
        done = true;
        clearInterval(retryTimer);
        socket.off('message', receive);
        cancelled = undefined;
        if (error) reject(error);
        else resolve(data);
      }
      function receive(data) {
        if (data.length !== 64 || !data.subarray(0, 8).equals(magic) || checksum(data)) return;
        if (op === 0 && data[8] === 2 && data[10] === 2)
          return finish(new Error('Another PC is connected to this controller'));
        if (data.readUInt32LE(12) !== id || data.readUInt32LE(16) !== sid) return;
        if (op === 0 && data[8] === 2)
          return finish(data[10] === 0 ? null : new Error('Controller declined connection'), data);
        if (op >= read && data[8] === 3 && data[9] === version && data[11] === op)
          finish(null, data);
      }
      function send() {
        if (tries++ === 5) return finish(new ReplyTimeout());
        socket.send(packet, error => { if (error) finish(error); });
      }
      const retryTimer = setInterval(send, 200);
      cancelled = finish;
      socket.on('message', receive);
      send();
    });
  }

  function submit(job) {
    pending += 1;
    const result = ready.then(() => {
      if (closed) throw new Error('Controller link closed');
      return job();
    }).finally(() => { pending -= 1; });
    ready = result.catch(() => {});
    return result;
  }

  async function status() {
    try {
      return decode(await exchange(read));
    } catch (error) {
      if (!(error instanceof ReplyTimeout)) throw error;
      await exchange(0);
      return decode(await exchange(read));
    }
  }

  try {
    const connecting = once(socket, 'connect');
    socket.connect(port, address);
    await connecting;
    await exchange(0);
    const initial = decode(await exchange(read));
    timer = setInterval(() => {
      if (pending === 0) submit(() => exchange(read)).catch(() => {});
    }, 1000);
    return {
      initial,
      status: () => submit(status),
      perform(action, expected) {
        const value = actions.indexOf(action);
        if (value < 0) throw new Error('Unknown BrainRing action');
        return submit(async () => decode(await exchange(command, packet => {
          packet.writeUInt32LE(expected.generation, 20);
          packet.writeUInt16LE(expected.question, 24);
          packet[26] = expected.phase;
          packet[27] = expected.team;
          packet[28] = value;
          packet[29] = expected.token;
          packet.writeUInt32LE(expected.boot, 32);
        })));
      },
      close,
    };
  } catch (error) {
    close();
    throw error;
  }
}
