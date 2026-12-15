#!/usr/bin/env python3
"""Drive the app on an emulator and print screenshots into the CI log.

Usage: ui_tour.py APP.apk TOUR.json
Each tour step is one of:
  {"shot": "name"}                      screenshot, printed as BRSHOT lines
  {"tap": "visible text or content-desc"} tap the first matching element
  {"tapxy": [x, y]}                     tap raw pixels
  {"back": true} / {"wait": ms} / {"launch": true} / {"shell": "adb shell args"}
  {"intent": {"key": "value"}}          relaunch with --es extras ($SIM = simulated lamp)
  {"text": "typed text"}                 type into the focused field
A missing element is reported and the tour continues, so one broken step does
not hide the other screens. Screens are downscaled to 540 px wide PNG and
printed base64 in 6000-char lines: BRSHOT <name> <index>/<count> <data>.
"""
import base64, io, json, re, subprocess, sys, time
import xml.etree.ElementTree as ET
from PIL import Image

PKG = None

def adb(*args, capture=True, check=False):
    r = subprocess.run(['adb', *args], capture_output=capture, timeout=120)
    if check and r.returncode:
        raise SystemExit(f'adb {args} failed: {r.stderr.decode(errors="replace")}')
    return r.stdout if capture else b''

def package(apk):
    out = subprocess.run(['bash', '-c', f'"$ANDROID_SDK_ROOT"/build-tools/35.0.0/aapt2 dump badging "{apk}"'],
                         capture_output=True, text=True).stdout
    m = re.search(r"package: name='([^']+)'", out)
    return m[1]

def sim_code():
    import urllib.request
    try:
        return json.load(urllib.request.urlopen('http://127.0.0.1/sim/board', timeout=5))['code']
    except Exception as e:
        print('no lamp simulator:', e, flush=True)
        return -1

def launch(extras=None):
    adb('shell', 'am', 'force-stop', PKG)
    args = ['shell', 'am', 'start', '-W', '-n', f'{PKG}/com.quizbuzzer.kolyademo.MainActivity']
    for key, value in (extras or {}).items():
        if value == '$SIM':
            value = f'10.0.2.2:{sim_code()}'
        args += ['--es', key, value]
    print(adb(*args).decode(errors='replace').strip(), flush=True)
    time.sleep(4)

def dump():
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    xml = adb('shell', 'cat', '/sdcard/ui.xml').decode('utf-8', errors='replace')
    xml = xml[xml.find('<?xml'):] if '<?xml' in xml else xml
    try:
        return ET.fromstring(xml)
    except ET.ParseError:
        return None

def find(label):
    root = dump()
    if root is None:
        return None
    best = None
    for node in root.iter('node'):
        text = node.get('text', ''); desc = node.get('content-desc', '')
        if label in (text, desc) or (best is None and (label in text or label in desc)):
            m = re.findall(r'\d+', node.get('bounds', ''))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                hit = ((x1 + x2) // 2, (y1 + y2) // 2)
                if label in (text, desc):
                    return hit
                best = hit
    return best

def shot(name):
    adb('shell', 'screencap', '-p', '/sdcard/shot.png')
    png = adb('shell', 'cat', '/sdcard/shot.png')
    img = Image.open(io.BytesIO(png)).convert('RGB')
    w, h = img.size
    img = img.resize((540, int(h * 540 / w)), Image.LANCZOS)
    buf = io.BytesIO(); img.save(buf, 'PNG', optimize=True)
    data = base64.b64encode(buf.getvalue()).decode()
    parts = [data[i:i + 6000] for i in range(0, len(data), 6000)]
    for i, part in enumerate(parts):
        print(f'BRSHOT {name} {i + 1}/{len(parts)} {part}', flush=True)

def dismiss_anr():
    root = dump()
    if root is None:
        return
    for node in root.iter('node'):
        if node.get('text') == 'Wait' and any("isn't responding" in (n.get('text') or '') for n in root.iter('node')):
            m = list(map(int, re.findall(r'\d+', node.get('bounds', ''))))
            adb('shell', 'input', 'tap', str((m[0] + m[2]) // 2), str((m[1] + m[3]) // 2))
            print('dismissed ANR dialog', flush=True)
            time.sleep(2)
            return

def visible_texts():
    root = dump()
    if root is None:
        return []
    return [n.get('text') or n.get('content-desc') for n in root.iter('node') if n.get('text') or n.get('content-desc')]

def main():
    global PKG
    apk, tour = sys.argv[1], json.load(open(sys.argv[2]))
    PKG = package(apk)
    print('package', PKG, flush=True)
    adb('install', '-r', '-g', apk, check=True)
    for perm in ('android.permission.BLUETOOTH_SCAN', 'android.permission.BLUETOOTH_CONNECT',
                 'android.permission.POST_NOTIFICATIONS', 'android.permission.ACCESS_FINE_LOCATION'):
        adb('shell', 'pm', 'grant', PKG, perm)
    adb('logcat', '-c')
    # Slow software-rendered emulators raise launcher/System UI ANR dialogs; hide them.
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
    adb('shell', 'pm', 'disable-user', '--user', '0', 'com.google.android.apps.nexuslauncher')
    time.sleep(20)
    for step in tour:
        print('STEP', json.dumps(step, ensure_ascii=False), flush=True)
        dismiss_anr()
        if 'launch' in step: launch()
        elif 'intent' in step: launch(step['intent'])
        elif 'text' in step: adb('shell', 'input', 'text', step['text'].replace(' ', '%s')); time.sleep(1)
        elif 'wait' in step: time.sleep(step['wait'] / 1000)
        elif 'back' in step: adb('shell', 'input', 'keyevent', '4'); time.sleep(1.2)
        elif 'shell' in step: print(adb('shell', *step['shell'].split()).decode(errors='replace'))
        elif 'tapxy' in step: adb('shell', 'input', 'tap', *map(str, step['tapxy'])); time.sleep(1.5)
        elif 'tap' in step:
            hit = find(step['tap'])
            if hit is None:
                print('MISSING', step['tap'], '| visible:', visible_texts()[:40], flush=True)
            else:
                adb('shell', 'input', 'tap', str(hit[0]), str(hit[1])); time.sleep(1.5)
        elif 'shot' in step: shot(step['shot'])
    log = adb('logcat', '-d', '-v', 'brief', 'AndroidRuntime:E', 'BrainRing:*', '*:S').decode(errors='replace')
    print('LOGCAT-BEGIN\n' + log[-20000:] + '\nLOGCAT-END', flush=True)
    if 'FATAL EXCEPTION' in log:
        raise SystemExit('App crashed during the tour')

if __name__ == '__main__':
    main()
