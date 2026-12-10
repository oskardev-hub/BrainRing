"""Ordinary releases should not cause mismatched catalogue reads."""
from concurrent.futures import ThreadPoolExecutor, TimeoutError
from hashlib import sha256
from pathlib import Path
from tempfile import TemporaryDirectory
import fcntl
import json
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'server/brainring-ota'))
from catalog_server import read_verified_bootstrap

class BootstrapConsistencyTest(unittest.TestCase):
    def setUp(self):
        self.temp=TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path=Path(self.temp.name)
        self.name='BrainRing_Android_brainring_latest.json'
        self.write(b'old')

    def write(self,data):
        (self.path/self.name).write_bytes(data)
        self.write_index(data)

    def write_index(self,data):
        (self.path/'index.json').write_text(json.dumps({self.name:{
            'delivery':'manual-bootstrap','size':len(data),'sha256':sha256(data).hexdigest()}}))

    def test_update_is_read_as_one_generation(self):
        with ThreadPoolExecutor() as reader:
            with (self.path/'.bootstrap-publish.lock').open('a+b') as lock:
                fcntl.flock(lock,fcntl.LOCK_EX)
                (self.path/self.name).write_bytes(b'new')
                during=reader.submit(read_verified_bootstrap,self.path,self.name)
                with self.assertRaises(TimeoutError):
                    during.result(timeout=.09)
                self.write_index(b'new')
            self.assertEqual(during.result(timeout=2),b'new')

    def test_corruption_is_not_treated_as_current(self):
        (self.path/self.name).write_bytes(b'inconsistent')
        with self.assertRaises(ValueError):
            read_verified_bootstrap(self.path,self.name)

    def test_not_listed_is_not_served(self):
        self.assertIsNone(read_verified_bootstrap(self.path,'not-listed.json'))

if __name__=='__main__':
    unittest.main()
