// Minimal ZIP for BrainRing game files (.brainring = game.json + media/).
// Writes stored (uncompressed) entries: media are already compressed and the
// game text is small. Reads stored and deflated entries from any ZIP tool,
// lazily, so a large video is never loaded unless it is used.
'use strict';
(function (root) {
  const CRC = new Int32Array(256);
  for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; CRC[n] = c; }
  async function crc32(blob) {
    let c = -1;
    for (let at = 0; at < blob.size; at += 1 << 20) {
      const bytes = new Uint8Array(await blob.slice(at, at + (1 << 20)).arrayBuffer());
      for (let i = 0; i < bytes.length; i++) c = CRC[(c ^ bytes[i]) & 255] ^ (c >>> 8);
    }
    return (c ^ -1) >>> 0;
  }
  const utf8 = new TextEncoder();
  async function write(files) {
    const parts = [], central = [];
    let offset = 0;
    const now = new Date(), time = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1);
    const date = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate();
    for (const f of files) {
      const name = utf8.encode(f.name), data = f.data instanceof Blob ? f.data : new Blob([f.data]);
      if (data.size >= 0xffffffff || offset >= 0xffffffff) throw Error('Файл гри завеликий (понад 4 ГБ).');
      const crc = await crc32(data);
      const local = new DataView(new ArrayBuffer(30));
      local.setUint32(0, 0x04034b50, true); local.setUint16(4, 20, true); local.setUint16(6, 0x0800, true); local.setUint16(8, 0, true);
      local.setUint16(10, time, true); local.setUint16(12, date, true); local.setUint32(14, crc, true);
      local.setUint32(18, data.size, true); local.setUint32(22, data.size, true); local.setUint16(26, name.length, true); local.setUint16(28, 0, true);
      parts.push(local.buffer, name, data);
      const c = new DataView(new ArrayBuffer(46));
      c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint16(8, 0x0800, true); c.setUint16(10, 0, true);
      c.setUint16(12, time, true); c.setUint16(14, date, true); c.setUint32(16, crc, true); c.setUint32(20, data.size, true); c.setUint32(24, data.size, true);
      c.setUint16(28, name.length, true); c.setUint32(42, offset, true);
      central.push(c.buffer, name);
      offset += 30 + name.length + data.size;
    }
    const size = central.reduce((n, p) => n + (p.byteLength !== undefined ? p.byteLength : p.length), 0);
    const end = new DataView(new ArrayBuffer(22));
    end.setUint32(0, 0x06054b50, true); end.setUint16(8, files.length, true); end.setUint16(10, files.length, true);
    end.setUint32(12, size, true); end.setUint32(16, offset, true);
    return new Blob([...parts, ...central, end.buffer], { type: 'application/zip' });
  }
  async function inflate(blob, size, error) {
    let decoder;
    try { decoder = new DecompressionStream('deflate-raw'); }
    catch (e) { throw Error('Цей браузер не відкриває стиснуті ZIP. Збережіть файл без стиснення або оновіть браузер.'); }
    let remaining = size;
    const bounded = new TransformStream({ transform(part, out) {
      remaining -= part.byteLength;
      if (remaining < 0) throw error;
      out.enqueue(part);
    } });
    try {
      return await new Response(blob.stream().pipeThrough(decoder).pipeThrough(bounded)).blob();
    } catch (e) { throw error; }
  }
  async function read(file) {
    const tailSize = Math.min(file.size, 65557);
    const tail = new DataView(await file.slice(file.size - tailSize).arrayBuffer());
    let eocd = -1;
    for (let i = tail.byteLength - 22; i >= 0; i--) if (tail.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
    if (eocd < 0) throw Error('Файл пошкоджений або це не файл гри.');
    let count = tail.getUint16(eocd + 10, true), dirSize = tail.getUint32(eocd + 12, true), dirOffset = tail.getUint32(eocd + 16, true);
    if (dirOffset === 0xffffffff || dirSize === 0xffffffff || count === 0xffff) {
      const locator = eocd - 20;
      if (locator < 0 || tail.getUint32(locator, true) !== 0x07064b50) throw Error('Файл гри завеликий для цього браузера.');
      const at = Number(tail.getBigUint64(locator + 8, true));
      const z = new DataView(await file.slice(at, at + 56).arrayBuffer());
      if (z.byteLength < 56 || z.getUint32(0, true) !== 0x06064b50) throw Error('Файл пошкоджений.');
      count = Number(z.getBigUint64(32, true)); dirSize = Number(z.getBigUint64(40, true)); dirOffset = Number(z.getBigUint64(48, true));
    }
    if (dirOffset + dirSize > file.size - tailSize + eocd || count > 20000 || dirSize > 16 * 1024 * 1024) throw Error('Файл пошкоджений.');
    const dir = new DataView(await file.slice(dirOffset, dirOffset + dirSize).arrayBuffer());
    const decoder = new TextDecoder('utf-8');
    const entries = [];
    for (let p = 0, i = 0; i < count; i++) {
      if (p + 46 > dirSize || dir.getUint32(p, true) !== 0x02014b50) throw Error('Файл пошкоджений.');
      const method = dir.getUint16(p + 10, true), crc = dir.getUint32(p + 16, true);
      let packed = dir.getUint32(p + 20, true), size = dir.getUint32(p + 24, true), local = dir.getUint32(p + 42, true);
      const nameLength = dir.getUint16(p + 28, true), extraLength = dir.getUint16(p + 30, true), commentLength = dir.getUint16(p + 32, true);
      if (p + 46 + nameLength + extraLength + commentLength > dirSize) throw Error('Файл пошкоджений.');
      const nameBytes = new Uint8Array(dir.buffer, p + 46, nameLength);
      const name = decoder.decode(nameBytes).replace(/\\/g, '/');
      for (let x = p + 46 + nameLength, end = x + extraLength; x + 4 <= end;) {
        const id = dir.getUint16(x, true), len = dir.getUint16(x + 2, true);
        if (x + 4 + len > end) throw Error('Файл пошкоджений.');
        if (id === 1) {
          let y = x + 4;
          const read64 = () => {
            if (y + 8 > x + 4 + len) throw Error('Файл пошкоджений.');
            const value = Number(dir.getBigUint64(y, true)); y += 8; return value;
          };
          if (size === 0xffffffff) size = read64();
          if (packed === 0xffffffff) packed = read64();
          if (local === 0xffffffff) local = read64();
        }
        x += 4 + len;
      }
      p += 46 + nameLength + extraLength + commentLength;
      if (name.split('/').includes('..') || name.startsWith('/') || name.startsWith('__MACOSX/')) continue;
      const entry = { name, size, dir: name.endsWith('/'), async blob() {
        const damaged = Error('Пошкоджено файл «' + name + '». Відкрийте іншу копію гри.');
        if (size > 512 * 1024 * 1024) throw Error('Файл «' + name + '» більший за 512 МБ.');
        if (method !== 0 && method !== 8) throw Error('Непідтримуване стиснення у файлі ' + name);
        const end = local + 30 + nameLength;
        if (end > dirOffset) throw damaged;
        const head = new DataView(await file.slice(local, end).arrayBuffer());
        if (head.getUint32(0, true) !== 0x04034b50 || head.getUint16(8, true) !== method ||
            head.getUint16(26, true) !== nameLength || nameBytes.some((b, i) => b !== head.getUint8(30 + i))) throw damaged;
        const start = end + head.getUint16(28, true);
        if (start + packed > dirOffset) throw damaged;
        const raw = file.slice(start, start + packed);
        const data = method === 0 ? raw : await inflate(raw, size, damaged);
        // The central directory is authoritative even when a streaming ZIP
        // writer did not know the sizes/CRC when it emitted the local header.
        if (data.size !== size || await crc32(data) !== crc) throw damaged;
        return data;
      } };
      entries.push(entry);
    }
    return entries;
  }
  // A wrapper directory is normal. Never silently choose between two games.
  function gameEntry(entries) {
    const depth = e => e.name.split('/').length;
    let found = entries.filter(e => !e.dir && /(^|\/)game\.jsonl?$/i.test(e.name)).sort((a, b) => depth(a) - depth(b));
    if (!found.length) found = entries.filter(e => !e.dir && /^[^/]+\.jsonl?$/i.test(e.name));
    if (found[1] && depth(found[0]) === depth(found[1])) throw Error('У ZIP кілька ігор. Виберіть архів однієї гри.');
    if (found[0]?.size > 1024 * 1024) throw Error('Файл питань більший за 1 МБ — це не схоже на гру BrainRing.');
    return found[0];
  }
  const api = { read, write, crc32, gameEntry };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.BRZip = api;
})(typeof self !== 'undefined' ? self : this);
