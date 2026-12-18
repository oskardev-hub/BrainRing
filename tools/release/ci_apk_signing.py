"""Same-run Android signing only. Never publishes. No user-selectable production key, APK or cert."""
import base64
import binascii
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


PACKAGE = "com.quizbuzzer.kolyademo.brainring"
# Public SHA-256 of the deployed signer, also pinned in attach-signed-apk.yml.
OFFICIAL_CERT = "85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df"
FLOOR = 610  # existing public release; never sign code 610 or earlier again
SHA = r"[0-9a-f]{40}"
TAG = r"build-([1-9][0-9]{2,4})-[0-9a-f]{8}"
A = "{http://schemas.android.com/apk/res/android}"
MAX_APK = 128 * 1024 * 1024
SIG = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:RSA|DSA|EC|SF))\Z", re.I)


class Refuse(Exception):
    pass


def need(ok, message):
    if not ok:
        raise Refuse(message)


def read_git(rev, name):
    return subprocess.run(["git", "show", rev + ":" + name], check=True, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL, timeout=20).stdout


def version_at(rev):
    need(re.fullmatch(SHA, rev) and rev != "0" * 40, "Invalid or unknown push revision.")
    tree = read_git(rev, "source/CURRENT").decode().strip()
    need(re.fullmatch(r"source/[A-Za-z0-9_./-]+", tree) and ".." not in PurePosixPath(tree).parts,
         "Invalid maintained source path.")
    manifest = ET.fromstring(read_git(rev, tree + "/android/AndroidManifest.xml"))
    need(manifest.get("package") == PACKAGE, "Manifest package is not BrainRing.")
    return parse_code(manifest.get(A + "versionCode") or "")


def parse_code(text):
    need(re.fullmatch(r"[1-9][0-9]{2,4}", str(text)), "Invalid Android versionCode.")
    return int(text)


def candidate(before, after, latest_tag):
    official = re.fullmatch(TAG, latest_tag)
    need(official, "Latest must resolve to one official BrainRing release tag.")
    need(after >= before, "Version rollback on main: signing refused.")
    return after if after > max(before, int(official[1]), FLOOR) else None


def tools_dir():
    # Fixed/known Android SDK tools; do not run binaries from an uploaded package.
    if os.environ.get("BR_BUILD_TOOLS"):
        bt = Path(os.environ["BR_BUILD_TOOLS"])
    else:
        sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
        need(sdk, "Android SDK build-tools unavailable.")
        choices = [p for p in (Path(sdk) / "build-tools").iterdir()
                   if re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", p.name)
                   and all(os.access(p / s, os.X_OK) for s in ("apksigner", "aapt2", "zipalign"))]
        need(choices, "Android SDK build-tools unavailable.")
        bt = max(choices, key=lambda x: tuple(map(int, x.name.split("."))))
    need(all(os.access(bt / s, os.X_OK) for s in ("apksigner", "aapt2", "zipalign")),
         "Android SDK build-tools incomplete.")
    return bt.resolve()


def tool(args, *, password_environment=None, check=True):
    # Never pass signing secrets, Actions tokens, GITHUB_ENV, or JAVA_TOOL_OPTIONS to
    # subprocesses except passwords explicitly requested by keytool / apksigner.
    env = {k: os.environ[k] for k in ("PATH", "HOME", "JAVA_HOME", "SystemRoot", "TMPDIR")
           if k in os.environ}
    env.update({"LANG": "C.UTF-8", "LC_ALL": "C.UTF-8"})
    env.update(password_environment or {})
    r = subprocess.run([str(v) for v in args], env=env, stdin=subprocess.DEVNULL,
                       stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=90)
    if check:
        need(r.returncode == 0, Path(args[0]).name + " failed; no candidate emitted.")
    return r


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def payload(path, *, require_unsigned=False):
    need(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= MAX_APK,
         "APK must be one regular file within size limits.")
    with zipfile.ZipFile(path) as z, path.open("rb") as raw:
        items = z.infolist()
        need(0 < len(items) <= 20000 and sum(i.file_size for i in items) <= 3 * MAX_APK,
             "Unexpected APK inventory.")
        if require_unsigned and z.start_dir >= 16:
            raw.seek(z.start_dir - 16)
            need(raw.read(16) != b"APK Sig Block 42", "Android signing block already present.")
        names, hashes = set(), {}
        for ent in items:
            n = ent.filename
            need(n not in names and not n.startswith("/") and "\\" not in n
                 and ".." not in PurePosixPath(n).parts and (ent.flag_bits & 1) == 0,
                 "Unsafe or ambiguous APK member.")
            names.add(n)
            if SIG.fullmatch(n):
                need(not require_unsigned, "APK already has signature metadata.")
                continue
            with z.open(ent) as f:
                hashes[n] = hashlib.file_digest(f, "sha256").hexdigest()
        need("AndroidManifest.xml" in hashes, "APK missing manifest.")
        return hashes


def identity(bt, apk, package, code):
    b = tool([bt / "aapt2", "dump", "badging", apk]).stdout.decode("utf-8")
    first = b.splitlines()[0] if b else ""
    match = re.match(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'", first)
    need(match and match[1] == package and match[2] == str(code), "Wrong APK package or versionCode.")
    return match[3]


def signer_digest(bt, apk):
    pem = tool([bt / "apksigner", "verify", "--print-certs-pem", apk]).stdout
    certs = re.findall(rb"-----BEGIN CERTIFICATE-----\s*([A-Za-z0-9+/=\s]+?)\s*-----END CERTIFICATE-----", pem)
    need(len(certs) == 1, "Expected exactly one APK signer certificate.")
    return hashlib.sha256(base64.b64decode(b"".join(certs[0].split()), validate=True)).hexdigest()


def sign_candidate(incoming, output, code, revision, *, package, expected_cert, bt, signing):
    """Internal arguments permit a disposable non-BrainRing fixture; CLI pins production policy."""
    need(re.fullmatch(SHA, revision) and revision != "0"*40, "Invalid candidate revision.")
    code = parse_code(code)
    need(code > FLOOR, "Already published version floor: no signature.")
    need(incoming.is_dir() and not incoming.is_symlink(), "Missing CI Android artifact.")
    apks = [p for p in incoming.glob("*_UNSIGNED_*.apk")]
    need(len(apks) == 1, "Expected exactly one unsigned CI APK.")
    apk = apks[0]
    need(re.fullmatch(r"BrainRing_Android_[0-9]+(?:\.[0-9]+){1,3}_" + str(code)
                      + r"_UNSIGNED_" + revision[:10] + r"\.apk", apk.name),
         "CI filename does not match this version and source revision.")
    unsigned_payload = payload(apk, require_unsigned=True)
    need(tool([bt / "apksigner", "verify", apk], check=False).returncode != 0, "Refusing a signed input.")
    tool([bt / "zipalign", "-c", "4", apk])
    version_name = identity(bt, apk, package, code)
    need(apk.name == f"BrainRing_Android_{version_name}_{code}_UNSIGNED_{revision[:10]}.apk",
         "APK manifest versionName differs from CI filename.")

    for name in ("BR_SIGNING_KEYSTORE_B64", "BR_SIGNING_ALIAS", "BR_SIGNING_STOREPASS"):
        need(signing.get(name), "Missing protected GitHub Secret: " + name + ". No fallback key.")
    pw = {"BR_SIGNING_STOREPASS": signing["BR_SIGNING_STOREPASS"],
          "BR_SIGNING_KEYPASS": signing.get("BR_SIGNING_KEYPASS") or signing["BR_SIGNING_STOREPASS"]}
    alias = signing["BR_SIGNING_ALIAS"]
    try:
        keybytes = base64.b64decode("".join(signing["BR_SIGNING_KEYSTORE_B64"].split()), validate=True)
    except (ValueError, UnicodeError, binascii.Error):
        raise Refuse("Invalid keystore encoding. No candidate emitted.") from None
    need(0 < len(keybytes) <= 64 * 1024, "Empty or unexpectedly large keystore.")
    need(not output.exists() and not output.is_symlink(), "Refusing to overwrite previous output.")
    keytool = shutil.which("keytool")
    need(keytool, "JDK keytool unavailable.")
    with tempfile.TemporaryDirectory(prefix="br-sign-", dir=os.environ.get("RUNNER_TEMP") or None) as secret_dir, \
         tempfile.TemporaryDirectory(prefix=".br-output-", dir=output.parent) as staging_dir:
        store = Path(secret_dir) / "release.p12-or-jks"
        with os.fdopen(os.open(store, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as f:
            f.write(keybytes)
        del keybytes
        der = tool([keytool, "-exportcert", "-keystore", store, "-alias", alias,
                    "-storepass:env", "BR_SIGNING_STOREPASS"], password_environment={
                        "BR_SIGNING_STOREPASS": pw["BR_SIGNING_STOREPASS"]}).stdout
        need(hashlib.sha256(der).hexdigest() == expected_cert,
             "Configured key does not match the trusted release certificate. Signing stopped.")
        stage = Path(staging_dir) / "ready"
        stage.mkdir(mode=0o700)
        signed = stage / f"BrainRing-{code}.apk"
        tool([bt / "apksigner", "sign", "--ks", store, "--ks-key-alias", alias, "--ks-pass",
              "env:BR_SIGNING_STOREPASS", "--key-pass", "env:BR_SIGNING_KEYPASS",
              "--v4-signing-enabled", "false", "--out", signed, apk], password_environment=pw)
        need(signer_digest(bt, signed) == expected_cert, "Wrong final signer.")
        need(identity(bt, signed, package, code) == version_name, "Signed manifest changed.")
        tool([bt / "zipalign", "-c", "4", signed])
        need(payload(signed) == unsigned_payload, "Signed payload differs from verified input.")
        meta = {"applicationId": package, "versionCode": code, "versionName": version_name,
                "sourceCommit": revision, "signerSha256": expected_cert, "unsignedApkSha256": digest(apk),
                "signedApkSha256": digest(signed), "apk": signed.name,
                "actionsRunId": os.environ.get("GITHUB_RUN_ID"),
                "actionsRunAttempt": os.environ.get("GITHUB_RUN_ATTEMPT")}
        report = stage / "signing-provenance.json"
        report.write_text(json.dumps(meta, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        (stage / "SHA256SUMS.txt").write_text(
            f"{meta['signedApkSha256']}  {signed.name}\n{digest(report)}  {report.name}\n", encoding="ascii")
        # Never whitelist a broad glob containing a keystore, an idsig, or the input APK.
        need({p.name for p in stage.iterdir()} == {signed.name, report.name, "SHA256SUMS.txt"}, "Unexpected output.")
        stage.rename(output)


def main(args):
    if len(args) == 4 and args[0] == "plan":
        before, after, tag = args[1:]
        new = candidate(version_at(before), version_at(after), tag)
        print("code=" + (str(new) if new else ""))
    elif len(args) == 5 and args[0] == "sign":
        incoming, dest, code, revision = args[1:]
        need(os.environ.get("GITHUB_EVENT_NAME") == "push"
             and os.environ.get("GITHUB_REPOSITORY") == "oskardev-hub/BrainRing"
             and os.environ.get("GITHUB_REF") == "refs/heads/main"
             and os.environ.get("GITHUB_SHA") == revision, "Only the matching protected main push may sign.")
        sign_candidate(Path(incoming), Path(dest), code, revision,
                       package=PACKAGE, expected_cert=OFFICIAL_CERT, bt=tools_dir(), signing=os.environ)
        print(f"Verified official candidate {code}. Nothing was published.")
    else:
        raise Refuse("Expected 'plan BEFORE SHA LATEST_TAG' or 'sign incoming out CODE SHA'.")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (Refuse, binascii.Error, FileNotFoundError, ValueError, ET.ParseError, zipfile.BadZipFile,
            subprocess.SubprocessError, OSError) as e:
        # External commands can include paths/aliases in stderr. Never print their raw diagnostics.
        message = str(e) if isinstance(e, Refuse) else type(e).__name__ + ": operation failed; no candidate emitted."
        print(message, file=sys.stderr)
        sys.exit(1)
