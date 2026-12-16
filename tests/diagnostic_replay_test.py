from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'tools'))
from diagnostic_replay import parse,analyze
lines=['100 BRD1 L 100 100 77 5 6 1 1 1','BRD1 B 88 10 77 5 6 1 1 1','BRD1 B 88 20 77 5 14 1 10 0','BRD1 A 42 800 2 1 2 85 6 0','BRD1 A 42 810 2 1 3 85 0 10','BRD1 A 42 900 3 1 2 85 6 0','corrupt BRD1 L 1']
a=analyze(list(parse(lines,'fixture')));assert len(a['radio'])==1 and a['radio'][0]['roles']==['B','L'];assert len(a['commands'])==2 and a['commands'][0]['observed_result'] and not a['commands'][1]['observed_result'];print('PASS replay separates sessions and correlates radio wire identity')

a=analyze(list(parse(['BRD1 A 44 800 7 100 15 100 21 0','BRD1 A 44 810 7 8 2 85 6 0'],'phone'))+list(parse(['BRD1 L 100 90 21 8 2 85 6 0','BRD1 L 100 100 21 8 3 85 0 1'],'lamp')));assert len(a['ble_correlations'])==1 and a['ble_correlations'][0]['roles']==['A','L'];print('PASS exact cross-device BLE session mapping')

# Equal sequence numbers without the exact boot + lamp epoch cannot pair.
for other in ('BRD1 L 101 90 21 8 2 85 6 0', 'BRD1 L 100 90 22 8 2 85 6 0',
              'BRD1 L 100 90 21 8 2 86 6 0'):
    records = list(parse(['BRD1 A 44 800 7 100 15 100 21 0',
                          'BRD1 A 44 810 7 8 2 85 6 0', other], 'test'))
    assert not analyze(records)['ble_correlations']
assert not list(parse(['BRD1 A 44 810 7 8 256 85 6 0', 'BRD1 A 44 810 7 8 2 85 6'], 'bad'))
