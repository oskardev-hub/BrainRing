"""Regression: download-site images are not automatically eligible for paired OTA."""
import importlib.util
from pathlib import Path
import unittest

tool = Path(__file__).resolve().parents[1] / 'source/arena02/tools/check-release-version.py'
spec = importlib.util.spec_from_file_location('check_release_version', tool)
v = importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)

def profile(label, override=None):
    return ('  -DWLED_RELEASE_NAME="BrainRing_Arena_0.4.0_' + label + '"\n'
            + ('' if override is None else f'  -DBRAINRING_RELEASE_SEQUENCE={override}\n'))

class IdentityPolicyTest(unittest.TestCase):
    def test_existing_manual_identity(self):
        self.assertEqual(v.validate_lamp_profile(profile('ACCESS_2160051', 2160051), 2160050, '0.4.0'), (2160051, 'ACCESS'))

    def test_manual_not_eligible_even_when_numbers_match(self):
        for label in ('ACCESS_2160052', 'ACCESS_USB_2160052'):
            with self.assertRaises(ValueError):
                v.validate_lamp_profile(profile(label), 2160052, '0.4.0', True)

    def test_paired_identity(self):
        self.assertEqual(v.validate_lamp_profile(profile('OTA2_LOCAL_2160052'), 2160052, '0.4.0', True), (2160052, 'OTA2_LOCAL'))

    def test_override_and_counter_mismatch(self):
        for text in (profile('OTA2_LOCAL_2160051', 2160051), profile('OTA2_LOCAL_2160052', 2160053),
                     profile('ACCESS_2160052', 2160052) + '-DBRAINRING_RELEASE_SEQUENCE=2160052\n'):
            with self.assertRaises(ValueError):
                v.validate_lamp_profile(text, 2160052, '0.4.0', True)

    def test_unknown_or_stale_identity(self):
        for text in (profile('DEBUG_2160052'), profile('ACCESS_2160049', 2160049), profile('OTA2_LOCAL_2160052suffix')):
            with self.assertRaises(ValueError):
                v.validate_lamp_profile(text, 2160052, '0.4.0')

if __name__ == '__main__':
    unittest.main()
