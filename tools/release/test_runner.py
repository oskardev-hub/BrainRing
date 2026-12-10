from pathlib import Path
import json
import os
import sys
import threading
from urllib.error import HTTPError
from urllib.request import urlopen
from http.server import ThreadingHTTPServer
from unittest.mock import patch
import tempfile
import unittest
import zipfile
import run
from run import copy_sources, publish_android, enc, sha, CATALOG, PKG, CATALOG_STORAGE

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'server/brainring-ota'))
sys.path.insert(1,str(ROOT/'tools'))
from catalog_server import handler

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
        (rc/'policy.json').write_bytes(enc({'apk_mode':'signed-newer-version','android_catalog_storage':CATALOG_STORAGE}))
        o=b/'BrainRing_0.4.0_Android529.apk';o.write_bytes(b'synthetic-529')
        (b/CATALOG).write_bytes(enc({'schema':1,'package':PKG,'versionCode':529,'versionName':'0.4.0','path':'/bootstrap/'+o.name,'sha256':sha(o)}))
        ia={o.name:{'sha256':sha(o),'size':o.stat().st_size,'delivery':'manual-bootstrap'},
            CATALOG:{'sha256':sha(b/CATALOG),'size':(b/CATALOG).stat().st_size,'delivery':'manual-bootstrap'}}
        (b/'index.json').write_bytes(enc(ia))
        return b,o
    def test_android_publish_transaction_and_repeated_exact_input(self):
        b,o=self.fake_server()
        original_catalog=(b/CATALOG).read_bytes()
        apk=self.p/'verified-input.apk';apk.write_bytes(b'synthetic bytes; unit tests only, not signed')
        info={'versionCode':534,'versionName':'0.4.0'}
        publish_android(self.p,apk,info);publish_android(self.p,apk,info)
        i=json.loads((b/'index.json').read_bytes());live=json.loads(i[CATALOG]['content_utf8']);fn=live['path'].split('/')[-1]
        self.assertEqual(live['versionCode'],534)
        self.assertEqual(live['sha256'],sha(apk))
        self.assertEqual(i[CATALOG]['sha256'],__import__('hashlib').sha256(i[CATALOG]['content_utf8'].encode()).hexdigest())
        self.assertEqual((b/CATALOG).read_bytes(),original_catalog)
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

    def start_http(self):
        server=ThreadingHTTPServer(('127.0.0.1',0), handler(self.p/'repository',self.p/'unused.pem'))
        threading.Thread(target=server.serve_forever,daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        return 'http://127.0.0.1:'+str(server.server_port)

    def test_old_split_switch_reproduces_http_503(self):
        b,_=self.fake_server()
        url=self.start_http()+'/bootstrap/'+CATALOG
        with urlopen(url,timeout=4) as res:
            j=json.loads(res.read())
        (b/CATALOG).write_bytes(enc(dict(j,versionCode=534)))
        with self.assertRaises(HTTPError) as e:
            urlopen(url,timeout=4)
        self.assertEqual(e.exception.code,503)

    def test_http_old_generation_while_writer_paused_then_new_generation(self):
        b,old=self.fake_server()
        url=self.start_http()
        new=self.p/'verified.apk';new.write_bytes(b'new verified fixture')
        info={'versionCode':534,'versionName':'0.4.0'}
        stop=threading.Event();resume=threading.Event();errors=[]
        persist=run.atom
        def wait_before_switch(path,data):
            if path==b/'index.json':
                stop.set()
                if not resume.wait(8):
                    raise RuntimeError('test timed out')
            return persist(path,data)
        def writer():
            try:publish_android(self.p,new,info)
            except BaseException as e:errors.append(e)
        def fetch(path):
            with urlopen(url+path,timeout=4) as res:
                return res.read(),res.headers.get('X-BrainRing-Android-Catalog-Storage')
        with patch.object(run,'atom',wait_before_switch):
            t=threading.Thread(target=writer,daemon=True);t.start()
            try:
                self.assertTrue(stop.wait(8))
                for _ in range(6):
                    body,h=fetch('/bootstrap/'+CATALOG); j=json.loads(body)
                    self.assertEqual(h,CATALOG_STORAGE)
                    self.assertEqual(j['versionCode'],529)
                    self.assertEqual(fetch(j['path'])[0],old.read_bytes())
            finally:
                resume.set();t.join(10)
        self.assertFalse(errors)
        j=json.loads(fetch('/bootstrap/'+CATALOG)[0])
        self.assertEqual(j['versionCode'],534)
        self.assertEqual(fetch(j['path'])[0],new.read_bytes())
        self.assertEqual(fetch('/bootstrap/'+old.name)[0],old.read_bytes())

    @unittest.skipUnless(hasattr(os,'fork'),'requires POSIX')
    def test_hard_stop_leaves_a_complete_generation_and_resumes(self):
        b,_=self.fake_server()
        new=self.p/'verified.apk';new.write_bytes(b'new verified fixture')
        info={'versionCode':534,'versionName':'0.4.0'}
        oldi=(b/'index.json').read_bytes()
        pid=os.fork()
        if pid==0:
            real=run.atom
            def abort_at_commit(path,data):
                if path==b/'index.json':os._exit(23)
                real(path,data)
            run.atom=abort_at_commit
            publish_android(self.p,new,info)
            os._exit(1)
        _,code=os.waitpid(pid,0)
        self.assertEqual(os.waitstatus_to_exitcode(code),23)
        self.assertEqual((b/'index.json').read_bytes(),oldi)
        self.assertTrue((b/'BrainRing_0.4.0_Android534.apk').is_file())
        publish_android(self.p,new,info)
        publish_android(self.p,new,info)
        j=json.loads(json.loads((b/'index.json').read_bytes())[CATALOG]['content_utf8'])
        self.assertEqual(j['sha256'],sha(new))

    def test_needs_explicit_reader_migration(self):
        b,_=self.fake_server()
        (self.p/'release-control/policy.json').write_bytes(enc({'apk_mode':'signed-newer-version'}))
        new=self.p/'verified.apk';new.write_bytes(b'fixture')
        with self.assertRaisesRegex(ValueError,'Deploy and verify'):
            publish_android(self.p,new,{'versionCode':534,'versionName':'0.4.0'})
        self.assertEqual(len(list(b.glob('*.apk'))),1)

if __name__=='__main__': unittest.main()
