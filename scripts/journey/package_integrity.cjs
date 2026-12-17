'use strict';
// node scripts/journey/package_integrity.cjs FW_DIR
// A damaged answer/points file must not silently become a different valid quiz.
const assert = require('node:assert/strict');
const path = require('node:path');
const zip = require(path.resolve(process.argv[2], 'web/arena/zip.js'));
const readText = async bytes => {
  const [entry] = await zip.read(new Blob([bytes]));
  return (await entry.blob()).text();
};

async function main() {
  const game = '{"price":100,"answer":"Вода"}';
  const stored = Buffer.from(await (await zip.write([{ name: 'game.json', data: game }])).arrayBuffer());
  assert.equal(await readText(stored), game);
  const dir = stored.readUInt32LE(stored.length - 6);
  // Streaming writers leave local CRC/sizes empty and append a descriptor.
  const descriptor = Buffer.concat([Buffer.from('504b0708', 'hex'), stored.subarray(14, 26)]);
  const streamed = Buffer.concat([stored.subarray(0, dir), descriptor, stored.subarray(dir)]);
  streamed.fill(0, 14, 26);
  streamed[6] |= 8; streamed[dir + descriptor.length + 8] |= 8;
  streamed.writeUInt32LE(dir + descriptor.length, streamed.length - 6);
  assert.equal(await readText(streamed), game);

  const changed = Buffer.from(stored);
  changed[changed.indexOf('100')] = '9'.charCodeAt(0);
  await assert.rejects(readText(changed), /пошкоджено.*game\.json/i, 'valid JSON with a changed price is still corrupt');

  const mismatched = Buffer.from(stored);
  mismatched[30] = 120; // directory says game.json, local header says xame.json
  await assert.rejects(readText(mismatched), /пошкоджено.*game\.json/i);
  const incomplete = Buffer.from(stored);
  incomplete.writeUInt16LE(65535, dir + 28);
  await assert.rejects(readText(incomplete), /пошкоджен/i, 'bad directory must show a readable file error');

  // Independent ZIP_DEFLATED fixture from Python zipfile, not the app writer.
  const deflated = Buffer.from('UEsDBBQAAAAIAHEIkV00v8/+JQAAACAAAAAOAAAAbWVkaWEvaGludC50eHQBIADf/9Cd0LDRgtC40YHQvdGW0YLRjCDQutC90L7Qv9C60YMuUEsBAhQDFAAAAAgAcQiRXTS/z/4lAAAAIAAAAA4AAAAAAAAAAAAAAIABAAAAAG1lZGlhL2hpbnQudHh0UEsFBgAAAAABAAEAPAAAAFEAAAAAAA==', 'base64');
  const hint = 'Натисніть кнопку.';
  assert.equal(await readText(deflated), hint);
  const damaged = Buffer.from(deflated);
  damaged[damaged.indexOf(hint) + Buffer.byteLength(hint) - 1] = 33;
  await assert.rejects(readText(damaged), /пошкоджено.*hint\.txt/i, 'decompression succeeds but the content changed');
  for (const source of [stored, deflated]) {
    const wrongSize = Buffer.from(source);
    const directory = wrongSize.readUInt32LE(wrongSize.length - 6);
    wrongSize.writeUInt32LE(4, directory + 24);
    await assert.rejects(readText(wrongSize), /пошкоджено/i, 'declared output length differs from intact bytes');
  }
  console.log('PASS stored and deflated game files: stream descriptor, bad price, damaged media, wrong name/length');
}
main().catch(error => { console.error(error); process.exitCode = 1; });
