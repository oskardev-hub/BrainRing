"""No network, releases, production key, real BrainRing APK or credentials are used."""
import base64
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile


spec = importlib.util.spec_from_file_location("ci_apk_signing", Path(__file__).resolve().parents[1] / "ci_apk_signing.py")
s = importlib.util.module_from_spec(spec)
spec.loader.exec_module(s)
REV = "1234567890" * 4
TEST_PACKAGE = "org.example.br_autosign_fixture"
CODE = 611
VER = "0.7.11"
TAG = "build-610-121ed6ad"
N = f"BrainRing_Android_{VER}_{CODE}_UNSIGNED_{REV[:10]}.apk"


class Policy(unittest.TestCase):
    def test_new_version_only(self):
        self.assertEqual(s.candidate(610, 611, TAG), 611)

    def test_already_published_and_same_version_are_ineligible(self):
        self.assertIsNone(s.candidate(609, 610, TAG))
        self.assertIsNone(s.candidate(611, 611, TAG))
        self.assertIsNone(s.candidate(609, 610, "build-600-1234abcd"))

    def test_reject_malformed_latest_and_rollback(self):
        for args in [(610, 611, "latest"), (611, 610, TAG), (610, 611, "build-611-abcdef12\ncode=612")]:
            with self.subTest(args=args), self.assertRaises(s.Refuse):
                s.candidate(*args)

    def test_version_from_actual_tracked_manifest_through_cli(self):
        with tempfile.TemporaryDirectory() as tmp:
            cwd = Path(tmp); (cwd / "source" / "test" / "android").mkdir(parents=True)
            (cwd / "source/CURRENT").write_text("source/test\n")
            def git(*args):
                return subprocess.check_output(["git", "-c", "user.email=test@localhost", "-c", "user.name=Fixture", *args],
                                               cwd=cwd, stderr=subprocess.DEVNULL).decode().strip()
            git("init", "-q")
            def commit(code):
                (cwd / "source/test/android/AndroidManifest.xml").write_text(
                    f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{s.PACKAGE}" android:versionCode="{code}" />')
                git("add", "source"); git("commit", "-qm", "synthetic manifest")
                return git("rev-parse", "HEAD")
            old, new = commit(610), commit(611)
            r = subprocess.run(["python3", s.__file__, "plan", old, new, TAG], cwd=cwd, capture_output=True, text=True)
            self.assertEqual((r.returncode, r.stdout), (0, "code=611\n"))
            r = subprocess.run(["python3", s.__file__, "plan", "0"*40, new, TAG], cwd=cwd, capture_output=True)
            self.assertNotEqual(r.returncode, 0); self.assertFalse(r.stdout)

    def test_cli_cannot_be_selected_for_pull_request_or_other_repo(self):
        for name, repo, ref, sha in [
                ("pull_request", "oskardev-hub/BrainRing", "refs/heads/main", REV),
                ("push", "fork/not-brainring", "refs/heads/main", REV),
                ("push", "oskardev-hub/BrainRing", "refs/heads/topic", REV),
                ("workflow_dispatch", "oskardev-hub/BrainRing", "refs/heads/main", REV),
                ("push", "oskardev-hub/BrainRing", "refs/heads/main", "b"*40)]:
            with self.subTest(name=name, repo=repo, ref=ref, sha=sha), patch.dict(os.environ, {
                "GITHUB_EVENT_NAME": name, "GITHUB_REPOSITORY": repo, "GITHUB_REF": ref, "GITHUB_SHA":sha}, clear=True):
                with self.assertRaisesRegex(s.Refuse, "protected main"):
                    s.main(["sign", "none", "none", str(CODE), REV])

    def test_workflow_scopes_secret_and_output(self):
        text = (Path(__file__).resolve().parents[3] / ".github/workflows/ci.yml").read_text()
        gate = text.split("\n  android-signing-gate:\n", 1)[1]
        policy, signer = gate.split("\n  android-signed-candidate:\n", 1)
        self.assertIn("needs: [checks, browser, android, firmware, bundle]", policy)
        self.assertIn("github.event_name == 'push'", policy)
        self.assertIn("github.ref == 'refs/heads/main'", policy)
        self.assertIn('!github.event.forced', policy)
        self.assertIn("&& github.sha || github.ref", text)
        self.assertNotIn("secrets.", policy)
        self.assertIn("environment: brainring-signing", signer)
        self.assertIn("name: part-android", signer)
        self.assertTrue(all(len(re.search("@([0-9a-f]+)", x)[1]) == 40
                            for x in signer.splitlines() if "uses: " in x))
        self.assertNotIn("contents: write", gate)
        self.assertNotRegex(signer, r"(?m)^\s+(?:gh |repository:|run-id:|workflow_dispatch:|uses:.*@main)")
        signstep = signer.split("- name: Sign the verified unsigned APK\n")[1].split("- uses: ")[0]
        self.assertEqual(signer.count("secrets."), signstep.count("secrets."))
        self.assertEqual(signer.count("secrets."), 4)
        self.assertIn("path: signed/", signer)

    def test_disallows_extra_or_unsafe_apk_members(self):
        for bad in ["../manifest", "/manifest", "META-INF/INJECTED.SF", "assets\\evil"]:
            with self.subTest(bad=bad), tempfile.TemporaryDirectory() as t:
                apk = Path(t) / "f.apk"
                with zipfile.ZipFile(apk, "w") as z:
                    z.writestr("AndroidManifest.xml", "test"); z.writestr(bad,"test")
                with self.assertRaises(s.Refuse):
                    s.payload(apk, require_unsigned=True)


class AndroidTools(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.root = Path(cls.tmp.name)
        cls.bt = s.tools_dir()  # Must be installed; do not silently skip Android evidence.
        jar = os.environ.get("BR_COMPILE_API")
        if not jar:
            sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
            jars = sorted((Path(sdk) / "platforms").glob("android-*/android.jar")) if sdk else []
            if not jars: raise RuntimeError("Set BR_COMPILE_API or install the Android SDK.")
            jar = str(jars[-1])
        manifest = cls.root / "AndroidManifest.xml"
        manifest.write_text(
            f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{TEST_PACKAGE}" '
            f'android:versionCode="{CODE}" android:versionName="{VER}"><uses-sdk android:minSdkVersion="23" '
            'android:targetSdkVersion="33"/><application android:hasCode="false" android:label="Synthetic fixture"/></manifest>')
        def cmd(*args):
            return subprocess.run([str(x) for x in args], check=True, capture_output=True, timeout=90).stdout
        unaligned = cls.root / "unaligned.apk"
        cmd(cls.bt / "aapt2", "link", "--manifest", manifest, "-I", jar, "-o", unaligned)
        cls.incoming = cls.root / "incoming"; cls.incoming.mkdir()
        cls.apk = cls.incoming / N
        cmd(cls.bt / "zipalign", "-f", "4", unaligned, cls.apk)
        # An ephemeral fixture for a dummy package only. Never used to replace or sign BrainRing.
        keystore = cls.root / "synthetic-only.p12"
        pw = "discard-this-fixture"
        cmd("keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", keystore, "-storepass", pw,
            "-keypass", pw, "-alias", "fixture", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
            "-dname", "CN=Disposable CI test (not BrainRing)")
        der = cmd("keytool", "-exportcert", "-keystore", keystore, "-storepass", pw, "-alias", "fixture")
        cls.cert = hashlib.sha256(der).hexdigest()
        cls.signing = {"BR_SIGNING_KEYSTORE_B64": base64.b64encode(keystore.read_bytes()).decode(),
                       "BR_SIGNING_ALIAS":"fixture", "BR_SIGNING_STOREPASS":pw}
        if cls.cert == s.OFFICIAL_CERT:
            raise AssertionError("Disposable key must not have the real release identity.")

    def setUp(self):
        self.case = tempfile.TemporaryDirectory(dir=self.root); self.addCleanup(self.case.cleanup)
        self.out = Path(self.case.name) / "signed"
        self.args = dict(package=TEST_PACKAGE, expected_cert=self.cert, bt=self.bt, signing=dict(self.signing))

    def sign(self, incoming=None, code=CODE, revision=REV):
        s.sign_candidate(self.incoming if incoming is None else incoming, self.out, code, revision, **self.args)

    def test_fixture_signed_and_verified_end_to_end(self):
        self.sign()
        signed = self.out / f"BrainRing-{CODE}.apk"
        data = json.loads((self.out/"signing-provenance.json").read_text())
        self.assertEqual((data["versionCode"], data["sourceCommit"], data["applicationId"]), (CODE, REV, TEST_PACKAGE))
        self.assertEqual(data["signerSha256"], self.cert)
        self.assertEqual(data["signedApkSha256"], s.digest(signed))
        self.assertEqual(data["unsignedApkSha256"], s.digest(self.apk))
        self.assertEqual(s.payload(signed), s.payload(self.apk, require_unsigned=True))
        self.assertEqual(s.signer_digest(self.bt, signed), self.cert)
        subprocess.run(["sha256sum", "--strict", "-c", "SHA256SUMS.txt"], cwd=self.out, check=True, capture_output=True)
        self.assertEqual(sorted(p.name for p in self.out.iterdir()),
                         sorted((signed.name, "SHA256SUMS.txt", "signing-provenance.json")))

    def test_wrong_release_certificate_never_signs(self):
        self.args["expected_cert"] = s.OFFICIAL_CERT
        original = s.tool
        def guard(args, **kw):
            self.assertFalse("sign" in args, "Public key mismatch must be rejected before signing")
            return original(args, **kw)
        with patch.object(s, "tool", guard), self.assertRaisesRegex(s.Refuse, "trusted release certificate"):
            self.sign()
        self.assertFalse(self.out.exists())

    def test_different_package_refused_before_key_use(self):
        self.args.update(package=s.PACKAGE, expected_cert=s.OFFICIAL_CERT, signing={})
        with self.assertRaisesRegex(s.Refuse, "Wrong APK package"):
            self.sign()
        self.assertFalse(self.out.exists())

    def test_missing_credentials_and_invalid_values_fail_closed(self):
        for key in ("BR_SIGNING_KEYSTORE_B64", "BR_SIGNING_ALIAS", "BR_SIGNING_STOREPASS"):
            with self.subTest(key=key):
                self.args["signing"] = {k:v for k,v in self.signing.items() if k != key}
                with self.assertRaisesRegex(s.Refuse, "Missing protected GitHub Secret"):
                    self.sign()
                self.assertFalse(self.out.exists())
        self.args["signing"] = {**self.signing, "BR_SIGNING_KEYSTORE_B64":"not_base64!"}
        with self.assertRaisesRegex(s.Refuse, "Invalid keystore encoding"):
            self.sign()
        self.assertFalse(self.out.exists())

    def test_wrong_revision_version_and_downgrade(self):
        for code, rev in [(609, REV), (612, REV), (611, "a"*40)]:
            with self.subTest(code=code, rev=rev), self.assertRaises(s.Refuse):
                self.sign(code=code, revision=rev)
            self.assertFalse(self.out.exists())

    def test_two_inputs_or_symlink_are_rejected(self):
        directory = Path(self.case.name) / "input"; directory.mkdir()
        (directory / N).symlink_to(self.apk)
        with self.assertRaisesRegex(s.Refuse, "regular file"): self.sign(incoming=directory)
        (directory / "other_UNSIGNED_name.apk").touch()
        with self.assertRaisesRegex(s.Refuse, "exactly one"): self.sign(incoming=directory)
        self.assertFalse(self.out.exists())

    def test_already_signed_input_rejected(self):
        self.sign()
        new = Path(self.case.name) / "feedback"; new.mkdir()
        shutil.copyfile(self.out / f"BrainRing-{CODE}.apk", new / N)
        self.out = Path(self.case.name) / "second"
        with self.assertRaisesRegex(s.Refuse, "signature|signing block|signed input"):
            self.sign(incoming=new)
        self.assertFalse(self.out.exists())


if __name__ == "__main__":
    unittest.main()
