"""Add neverForLocation to the freshly compiled manifest on old aapt hosts."""
import struct
import sys
import zipfile
from pathlib import Path


def chunks(data):
    result = []
    offset = 8
    while offset < len(data):
        kind, header, size = struct.unpack_from('<HHI', data, offset)
        assert size >= header and offset + size <= len(data)
        result.append(bytearray(data[offset:offset + size]))
        offset += size
    return result


def strings(pool):
    count, styles, flags, start, style_start = struct.unpack_from('<IIIII', pool, 8)
    result = []
    for index in range(count):
        pos = start + struct.unpack_from('<I', pool, 28 + index * 4)[0]
        if flags & 0x100:
            first = pool[pos]; pos += 1 + (1 if first & 128 else 0)
            size = pool[pos]; pos += 1
            if size & 128:
                size = ((size & 127) << 8) | pool[pos]; pos += 1
            result.append(bytes(pool[pos:pos + size]).decode('utf-8'))
        else:
            size = struct.unpack_from('<H', pool, pos)[0]; pos += 2
            if size & 0x8000:
                size = ((size & 0x7fff) << 16) | struct.unpack_from('<H', pool, pos)[0]; pos += 2
            result.append(bytes(pool[pos:pos + size * 2]).decode('utf-16le'))
    return result


def append_string(pool, value):
    count, styles, flags, start, style_start = struct.unpack_from('<IIIII', pool, 8)
    raw_end = style_start or len(pool)
    text = value.encode('utf-8' if flags & 0x100 else 'utf-16le')
    encoded = bytes([len(value), len(text)]) + text + b'\0' if flags & 0x100 else struct.pack('<H', len(value)) + text + b'\0\0'
    raw = bytes(pool[start:raw_end]) + encoded
    raw += b'\0' * (-len(raw) % 4)
    offsets = bytes(pool[28:28 + count * 4]) + struct.pack('<I', raw_end - start)
    style_offsets = bytes(pool[28 + count * 4:start])
    result = bytearray(pool[:28]) + offsets + style_offsets + raw + pool[raw_end:]
    struct.pack_into('<I', result, 4, len(result))
    struct.pack_into('<IIIII', result, 8, count + 1, styles, flags, start + 4, start + 4 + len(raw) if style_start else 0)
    return result, count


def patch_manifest(data):
    parts = chunks(data)
    pool_index = next(i for i, part in enumerate(parts) if struct.unpack_from('<H', part)[0] == 1)
    values = strings(parts[pool_index])
    name = 'usesPermissionFlags'
    if name in values:
        name_index = values.index(name)
    else:
        parts[pool_index], name_index = append_string(parts[pool_index], name)
        values.append(name)
    map_index = next(i for i, part in enumerate(parts) if struct.unpack_from('<H', part)[0] == 0x0180)
    mapping = parts[map_index]
    mapping.extend(b'\0' * max(0, 8 + (name_index + 1) * 4 - len(mapping)))
    struct.pack_into('<I', mapping, 4, len(mapping))
    # Framework ID verified in the previously compiled Android 35 manifest.
    struct.pack_into('<I', mapping, 8 + name_index * 4, 0x01010644)
    patched = 0
    for part in parts:
        if struct.unpack_from('<H', part)[0] != 0x0102:
            continue
        tag = struct.unpack_from('<I', part, 20)[0]
        if values[tag] != 'uses-permission':
            continue
        start, stride, count = struct.unpack_from('<HHH', part, 24)
        attributes = [16 + start + i * stride for i in range(count)]
        selected = any(values[struct.unpack_from('<I', part, at + 4)[0]] == 'name'
                       and part[at + 15] == 3
                       and values[struct.unpack_from('<I', part, at + 16)[0]] == 'android.permission.BLUETOOTH_SCAN'
                       for at in attributes)
        if not selected:
            continue
        existing = next((at for at in attributes if struct.unpack_from('<I', part, at + 4)[0] == name_index), None)
        if existing is not None:
            struct.pack_into('<I', part, existing + 16, 0x10000)
        else:
            assert stride == 20
            namespace = values.index('http://schemas.android.com/apk/res/android')
            attribute = struct.pack('<IIIHBBI', namespace, name_index, 0xffffffff, 8, 0, 0x11, 0x10000)
            end = 16 + start + count * stride
            part[end:end] = attribute
            struct.pack_into('<I', part, 4, len(part))
            struct.pack_into('<H', part, 28, count + 1)
        patched += 1
    assert patched == 1
    output = bytearray(data[:8]) + b''.join(parts)
    struct.pack_into('<I', output, 4, len(output))
    return bytes(output)


if __name__ == '__main__':
    apk = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parent / 'build/unsigned.apk'
    temporary = apk.with_suffix('.patched.apk')
    with zipfile.ZipFile(apk) as source, zipfile.ZipFile(temporary, 'w') as target:
        manifest = patch_manifest(source.read('AndroidManifest.xml'))
        for entry in source.infolist():
            target.writestr(entry, manifest if entry.filename == 'AndroidManifest.xml' else source.read(entry))
    temporary.replace(apk)
