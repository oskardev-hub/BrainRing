"""Run selected Android UI tests, or --all for every runnable test class.

BR_UI_BUILD_DIR isolates compilation/output for parallel targeted runs.
--sdks / BR_TEST_SDKS is an explicit runtime selection, recorded in the manifest.
Compile SDK and test runtime SDK are independent and are both reported.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

r = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--all', action='store_true', help='run every test class, including inherited tests')
parser.add_argument('--list', action='store_true', help='print the complete runnable class inventory')
parser.add_argument('--sdks', default=os.environ.get('BR_TEST_SDKS', ''), help='explicit comma-separated runtime SDKs')
args = parser.parse_args()
sources = {p.stem: p for p in (r / 'test-ui').glob('*.java')}
texts = {name: p.read_text() for name, p in sources.items()}
runnable = {name for name, text in texts.items() if re.search(r'@Test\b', text)}
while True:
    inherited = {name for name, text in texts.items()
                 if any(re.search(r'\bextends\s+' + re.escape(parent) + r'\b', text) for parent in runnable)}
    if inherited <= runnable:
        break
    runnable.update(inherited)
if args.list:
    print('\n'.join(sorted(runnable)))
    raise SystemExit(0)
defaults = 'AuditLayoutTest,ActivitySmokeTest,WirelessScreenTest,ArtNetScreenTest,WifiScreenTest,EffectEditorTest,BleFrameworkContractTest,SuiteTest,NavigationMotionTest,RedesignAcceptanceTest,ReworkSessionTest,ScreenRefinementTest,ScreenRefinementNarrowTest,InteractionPolishTest,WifiRework530Test,ApkUpdateLifecycleTest,AppUpdateCatalogTest,StartupReadinessTest,SessionActivityLifecycleTest,UpdateCoordinatorTest,FactoryResetReceiptLifecycleTest,AccessNotificationsIsolationTest,BrowserAccessScreenTest,ColorPadExactValueTest,HostGameFlowTest'
# Keep the end-to-end host journey and compact layout regressions in the ordinary API 35 run.
defaults += ',StageJourneyTest,RehearsalScreenTest,StrictDesignTest,FloatingPage521Test,HelpPreviewTest,UsbOwnerManualTest'
defaults += ',RestoredRoundJourneyTest,KnownKitEntryTest,HostEntryScreensTest,ClassicCarryoverTest'
defaults += ',VerdictKeyScopeTest,PageFlow627Test,ExpressiveStyleTest,ManagedUpdateUiTest'
defaults += ',RemotePageGameTest,DuringGameTest,HostAccessibilityTest,TimerEditorAccessibilityTest,TeamConcurrentEditTest'
selection = os.environ.get('BR_TESTS', defaults)
names = sorted(runnable) if args.all or selection == 'all' else selection.split(',')
if any(not re.fullmatch(r'[A-Za-z_][A-Za-z_0-9]*', n) or n not in runnable for n in names):
    raise ValueError('BR_TESTS must name runnable Java test classes, or all')
if args.sdks and not re.fullmatch(r'[0-9]+(?:,[0-9]+)*', args.sdks):
    raise ValueError('--sdks must contain comma-separated Android API levels')
deps = Path(os.environ.get('BR_TEST_DEPS', str(r / 'test-deps'))).resolve()
build = Path(os.environ.get('BR_UI_BUILD_DIR', str(r / 'build'))).resolve()
tc = build / 'testclasses'
tc.mkdir(parents=True, exist_ok=True)
for aar in deps.glob('*.aar'):
    with zipfile.ZipFile(aar) as z:
        if 'classes.jar' in z.namelist():
            (deps / (aar.stem + '.jar')).write_bytes(z.read('classes.jar'))
jars = sorted(deps.glob('*.jar'))
cp = os.pathsep.join(map(str, [build / 'classes', *jars]))
resource_apk = os.environ.get('BR_RESOURCE_APK', str(build / 'base.apk'))
compile_api = os.environ.get('BR_COMPILE_API', str(deps / 'android-all-15-robolectric-12650502.jar'))
props = tc / 'com/android/tools/test_config.properties'
props.parent.mkdir(parents=True, exist_ok=True)
props.write_text('android_resource_apk=' + resource_apk + '\nandroid_merged_manifest=' + str(r / 'AndroidManifest.xml') + '\nandroid_merged_resources=' + str(r / 'res') + '\nandroid_custom_package=com.quizbuzzer.kolyademo\n')
(tc / 'robolectric.properties').write_text('packageName=' + ET.parse(r / 'AndroidManifest.xml').getroot().attrib['package'] + '\n')
runtime = os.environ.get('BR_RUNTIME_DIR')
manifest = {'classes': names, 'classCount': len(names), 'fullInventory': sorted(runnable),
            'runtimeSdkFilter': args.sdks.split(',') if args.sdks else None,
            'compileApi': compile_api, 'resourceApk': resource_apk, 'runtimeDir': runtime,
            'dependencies': [p.name for p in jars]}
# Use the symbols paired with the compiled test APK, just as a production build
# does. IDs can move even when an existing drawable only gains an inline gradient.
package = Path('com/quizbuzzer/kolyademo')
source = r / 'src' / package
generated = Path(os.environ.get('BR_R_JAVA_DIR') or Path(resource_apk).resolve().parent / 'gen')
symbols = generated / package / 'R.java'
if not symbols.is_file() and os.environ.get('BR_R_JAVA_DIR'):
    parser.error('BR_R_JAVA_DIR must contain com/quizbuzzer/kolyademo/R.java from this APK')
fallback = not symbols.is_file()
if fallback:
    symbols = source / 'R.java'
    print('WARNING: using checked-in R.java, not visual evidence; set BR_R_JAVA_DIR to the AAPT2 output.', flush=True)
manifest['resourceSymbols'] = {'source': 'checked-in fallback' if fallback else 'AAPT2', 'path': str(symbols),
                               'sha256': hashlib.sha256(symbols.read_bytes()).hexdigest()}
java_sources = sorted(p for p in source.glob('*.java') if p.name != 'R.java')
manifest['javaSourcesSha256'] = {str(p.relative_to(r)): hashlib.sha256(p.read_bytes()).hexdigest()
                               for p in java_sources}
manifest['testSourcesSha256'] = {str(p.relative_to(r)): hashlib.sha256(p.read_bytes()).hexdigest()
                               for p in sorted(sources.values())}
for key, path in [('compileApiSha256', compile_api), ('resourceApkSha256', resource_apk)]:
    manifest[key] = hashlib.sha256(Path(path).read_bytes()).hexdigest()
manifest['nativeLab'] = os.environ.get('BR_VIRTUAL_LAB')
if manifest['nativeLab']:
    native_manifest = Path(manifest['nativeLab']) / 'native-ui-manifest.json'
    if native_manifest.is_file():
        manifest['nativeLabManifest'] = json.loads(native_manifest.read_text())
fixture = os.environ.get('BR_SIGNED_FIXTURE')
if fixture:
    manifest['signedFixture'] = {'path': fixture, 'sha256': hashlib.sha256(Path(fixture).read_bytes()).hexdigest()}
(build / 'ui-checks-manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
print('UI selection: %d classes; runtime SDK filter: %s; manifest: %s' % (len(names), args.sdks or 'all declared SDKs', build / 'ui-checks-manifest.json'), flush=True)
subprocess.run(['java', 'com.sun.tools.javac.Main', '-source', '8', '-target', '8', '-encoding', 'UTF-8', '-cp', compile_api, '-d', str(build / 'classes'), *map(str, java_sources), str(symbols)], check=True)
# Package tree allows javac to resolve shared helpers without including unrelated tests.
test_source = build / 'ui-test-sources'
test_package = test_source / 'com/quizbuzzer/kolyademo'
test_package.mkdir(parents=True, exist_ok=True)
for source in sources.values():
    (test_package / source.name).write_text(source.read_text())
subprocess.run(['java', 'com.sun.tools.javac.Main', '-encoding', 'UTF-8', '-cp', cp, '-sourcepath', str(test_source), '-d', str(tc), *[str(test_package / (name + '.java')) for name in names]], check=True)
cmd = ['java', '-Xmx1800m', '-Djava.awt.headless=true', '-Dpreview.dir=' + os.environ.get('BR_PREVIEW_DIR', str(build / 'previews')), '--add-opens=java.base/java.lang=ALL-UNNAMED', '--add-opens=java.base/java.util=ALL-UNNAMED', '-Drobolectric.dependency.repo.url=https://repo1.maven.org/maven2']
if runtime:
    cmd += ['-Drobolectric.offline=true', '-Drobolectric.dependency.dir=' + runtime]
if os.environ.get('BR_PLAIN_ANDROID_ALL'):
    cmd += ['-Drobolectric.usePreinstrumentedJars=false']
if args.sdks:
    cmd += ['-Drobolectric.enabledSdks=' + args.sdks]
cmd += ['-cp', str(tc) + os.pathsep + cp, 'org.junit.runner.JUnitCore', *['com.quizbuzzer.kolyademo.' + n for n in names]]
(build / 'ui-checks-command.json').write_text(json.dumps(cmd, indent=2) + '\n')
subprocess.run(cmd, cwd=r, check=True)
