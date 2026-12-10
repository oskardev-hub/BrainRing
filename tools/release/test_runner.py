from pathlib import Path
import json
import tempfile
import unittest
import zipfile
from run import copy_sources, publish_android, enc, sha, CATALOG, PKG

class ReleaseRunnerTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.p=Path(self.tmp.name)

    def test_source_zip_accepts_nested_project(self):
        a=self.p/'src.zip'
        with zipfile.ZipFile(a,'w') as z:
            z.writestr('export/sources/source/arena02/android/AndroidManifest.xml','<manifest/>')
            z.writestr('export/Not-source.apk','not a source')
        b=self.p/'source';copy_sources(a,b)
        self.assertEqual((b/'source/arena02/android/AndroidManifest.xml').read_text(),'<manifest/>')
        self.assertFalse((b/'Not-source.apk').exists())

    def test_source_zip_rejects_traversal_and_secrets(self):
        for i,path in enumerate(('../escape','src/keys/app.p12','src/../nested')):
            with self.subTest(path=path):
                a=self.p/f'in{i}.zip'
                with zipfile.ZipFile(a,'w') as z:
                    z.writestr('src/source/arena02/android/AndroidManifest.xml','<manifest/>')
                    z.writestr(path,'not an allowed source member')
                with self.assertRaises(ValueError):copy_sources(a,self.p/f'out{i}')
        self.assertFalse((self.p/'escape').exists())

    def fake_server(self):
        b=self.p/'bootstrap';b.mkdir()
        rc=self.p/'release-control';rc.mkdir()
        (rc/'policy.json').write_bytes(enc({'apk_mode':'signed-newer-version'}))
        o=b/'BrainRing_0.4.0_Android529.apk';o.write_bytes(b'synthetic-529')
        (b/CATALOG).write_bytes(enc({'schema':1,'package':PKG,'versionCode':529,'versionName':'0.4.0','path':'/bootstrap/'+o.name,'sha256':sha(o)}))
        ia={o.name:{'sha256':sha(o),'size':o.stat().st_size},
            CATALOG:{'sha256':sha(b/CATALOG),'size':(b/CATALOG).stat().st_size,'delivery':'manual-bootstrap'}}
        (b/'index.json').write_bytes(enc(ia))
        return b,o
    def test_android_publish_transaction_and_repeated_exact_input(self):
        b,o=self.fake_server()
        original_catalog=(b/CATALOG).read_bytes()
        apk=self.p/'verified-input.apk';apk.write_bytes(b'synthetic bytes; unit tests only, not signed')
        info={'versionCode':534,'versionName':'0.4.0'}
        publish_android(self.p,apk,info);publish_android(self.p,apk,info)
        live=json.loads((b/CATALOG).read_bytes());i=json.loads((b/'index.json').read_bytes());fn=live['path'].split('/')[-1]
        self.assertEqual(live['versionCode'],534)
        self.assertEqual(live['sha256'],sha(apk))
        self.assertEqual(i[CATALOG]['sha256'],sha(b/CATALOG))
        self.assertEqual(i[fn]['sha256'],sha(b/fn))
        self.assertTrue(o.exists())
        backups=list((self.p/'release-control').glob('android-*'))
        self.assertEqual(len(backups),1)
        self.assertEqual((backups[0]/CATALOG).read_bytes(),original_catalog)
        apk.write_bytes(b'changed')
        with self.assertRaisesRegex(ValueError,'different bytes'):publish_android(self.p,apk,info)
        with self.assertRaisesRegex(ValueError,'downgrade'):publish_android(self.p,apk,dict(info,versionCode=533))
        self.assertEqual((b/fn).read_bytes(),b'synthetic bytes; unit tests only, not signed')
    def test_bad_index_does_not_write(self):
        b,o=self.fake_server()
        (b/'index.json').write_text('{}')
        apk=self.p/'a.apk';apk.write_bytes(b'replacement')
        before=(b/CATALOG).read_bytes()
        with self.assertRaisesRegex(ValueError,'mismatch'):
            publish_android(self.p,apk,{'versionCode':534,'versionName':'0.4.0'})
        self.assertEqual((b/CATALOG).read_bytes(),before)
        self.assertEqual(len(list(b.glob('*.apk'))),1)

if __name__=='__main__': unittest.main()
