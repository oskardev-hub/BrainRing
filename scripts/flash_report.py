#!/usr/bin/env python3
"""Where the lamp's flash goes: the biggest functions/data in firmware.elf, grouped.

    python3 scripts/flash_report.py path/to/firmware.elf [nm]
Prints groups (FX effects, NimBLE, mbedTLS, BrainRing modules, ...) and the top symbols.
Only counts what is stored in flash (code, read-only data, initialised data).
"""
import re, subprocess, sys
from collections import Counter

elf = sys.argv[1]
nm = sys.argv[2] if len(sys.argv) > 2 else 'xtensa-esp32s3-elf-nm'
out = subprocess.run([nm, '--size-sort', '-C', '-S', '--radix=d', elf], capture_output=True, text=True, check=True).stdout
rows = []
for line in out.splitlines():
    p = line.split(None, 3)
    if len(p) == 4 and p[2] in 'tTrRdDwWvV':
        rows.append((int(p[1]), p[2], p[3]))
GROUPS = [
    ('WLED effects (FX)', r'^(mode_|WS2812FX::|Segment::|ParticleSystem|PS|_data_FX_MODE|_data_|.*particle)'),
    ('WLED other', r'(^BusManager|^Bus|^colors|^palette|^gradient|^ColorFromPalette|^strip|NeoPixel|Neo[A-Z]|^getPaletteCount|^ws2812)'),
    ('NimBLE / BLE', r'(NimBLE|ble_|^r_ble|^r_l|btdm|^bt_|^esp_bt|^btc_|^bta_|^l2c|^gatt|^hci|^vhci|^lld|^llc|^llm|^ke_|^co_|^rwip|^rwble)'),
    ('mbedTLS / HTTPS', r'(mbedtls|^esp_tls|^ssl_|x509|^ecp_|^bignum|^mpi_|^aes|^sha|^gcm|^ccm|^chacha|^poly|^rsa)'),
    ('Wi-Fi / lwIP', r'(^wifi|^ieee80211|^ppTask|^pp_|^lmac|^hal_|^wpa|^wpa2|^wps|^esp_wifi|^lwip|^tcp_|^udp_|^ip4|^ip6|^netif|^dhcp|^dns|^etharp|^mdns|^pbuf|^sys_arch|^net80211|^ic_|^rc_|^phy_|^ram_|^rom_)'),
    ('Web server (Async)', r'(AsyncWebServer|AsyncWebServerRequest|AsyncResponse|AsyncTCP|AsyncClient|AsyncServer|WebRequest|^AsyncWeb)'),
    ('BrainRing web pages', r'(ArenaAssets|OperatorPages|ArenaPublicPage|PAGE_|_gz$)'),
    ('BrainRing scenario engine', r'(^Scenario::|LegacyOriginal)'),
    ('BrainRing tournament (old)', r'(ArenaTournament|^Arena::)'),
    ('BrainRing operator API', r'(^OperatorApi::|^OperatorWeb|BrowserAccess|Classic)'),
    ('BrainRing runtime', r'(^BrainRingRuntime::|^ControllerCore|^Ble[A-Z]|^Radio|^Button|^Lamp|^ArtNet|^Desktop|^Audio|^Esp32Platform|^Lighting::|^Effect|^Session|^Command|^Checkpoint|^Managed|^WebAssetPack|^Firmware|^Ota)'),
    ('ArduinoJson', r'(ArduinoJson|^ARDUINOJSON)'),
    ('C/C++ runtime, newlib, libstdc++', r'(^std::|^__|^_[A-Z]|^_vfprintf|^_svfprintf|printf|scanf|strto|^__cxa|^__gnu|^operator |^d_|^_dtoa|^__mprec|^__ssprint|^_malloc|^_free|^_realloc|^__s)'),
    ('ESP-IDF / FreeRTOS / drivers', r'(^esp_|^xTask|^vTask|^prv|^xQueue|^xPort|^vPort|^spi_|^gpio|^uart|^rmt|^nvs|^Preferences|^esp32|^heap_|^multi_heap|^tlsf|^cache_|^spi_flash|^rtc_|^periph|^intr|^ledc|^i2s|^adc|^efuse|^usb|^tinyusb|^tud_|^HWCDC|^USB|^Serial|^HardwareSerial|^littlefs|^lfs_|^LittleFS|^fs::|^vfs|^esp_vfs|^nvs_|^Update|^log|^ESP_LOG)'),
]
groups, total, other = Counter(), 0, []
for size, kind, name in rows:
    total += size
    for label, pattern in GROUPS:
        if re.search(pattern, name):
            groups[label] += size; break
    else:
        groups['other'] += size; other.append((size, name))
print(f'FLASHMAP total symbols {total} bytes ({len(rows)} symbols)')
for label, size in groups.most_common():
    print(f'FLASHMAP group {size:>9}  {label}')
for size, kind, name in sorted(rows, reverse=True)[:150]:
    print(f'FLASHMAP top {size:>8} {kind} {name[:150]}')
for size, name in sorted(other, reverse=True)[:60]:
    print(f'FLASHMAP other {size:>8} {name[:150]}')
