#!/usr/bin/env python3
"""BrainRing release runner. Build without keys; sign and publish on a trusted host."""
import argparse
import contextlib
import fcntl
import hashlib
import importlib.util
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import stat
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

PKG = "com.quizbuzzer.kolyademo.brainring"
CERT = "85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df"
CATALOG = "BrainRing_Android_brainring_latest.json"
CATALOG_STORAGE = "index-inline-v1"
ROOT = Path(__file__).resolve().parents[2]
BUILD_PREFIX = []
IGNORE = {".git", ".pio", "node_modules", "build", "build_output", "dist", "__pycache__", "testclasses", "classes"}
ALLOWED_BUILD_ENV = {
    "PATH", "LANG", "LC_ALL", "TZ", "HTTPS_PROXY", "HTTP_PROXY", "NO_PROXY",
    "https_proxy", "http_proxy", "no_proxy", "SSL_CERT_FILE", "SSL_CERT_DIR",
    "PLATFORMIO_CORE_DIR", "PLATFORMIO_PACKAGES_DIR", "PLATFORMIO_PLATFORMS_DIR",
    "GOCACHE", "GOMODCACHE", "GOPROXY", "GOSUMDB", "JAVA_HOME", "SYSTEMROOT", "NPM_CONFIG_CACHE",
    "NODE_EXTRA_CA_CERTS", "REQUESTS_CA_BUNDLE", "CURL_CA_BUNDLE",
}

def require(ok, msg):
    if not ok:
        raise ValueError(msg)

def sha(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()

def enc(data):
    return (json.dumps(data, ensure_ascii=False, indent=2, sort_keys=True) + "\n").encode()

def atom(path, data):
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=".brainring-")
    try:
        with os.fdopen(fd, "wb") as f:
            f.write(data); f.flush(); os.fsync(f.fileno())
        os.replace(tmp, path)
        dfd = os.open(path.parent, os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.fsync(dfd)
        finally:
            os.close(dfd)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)

def normal(path):
    return Path(path).expanduser().resolve()

def invoke(args, cwd=None, env=None, capture=False):
    args = list(map(str, args))
    if not capture:
        print("+", Path(args[0]).name, "in", Path(cwd or ".").name, flush=True)
    args = BUILD_PREFIX + ["--chdir", str(cwd), "--"] + args if env is not None and BUILD_PREFIX else args
    return subprocess.run(args, cwd=cwd, env=env, check=True, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout

def gate():
    spec = importlib.util.spec_from_file_location("trusted_br_release_gate", ROOT / "tools/release_gate.py")
    obj = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(obj)
    return obj

def block_secret(path):
    p = PurePosixPath(path)
    return p.suffix.lower() in {".p12", ".pfx", ".jks", ".keystore", ".key"} or p.name == ".env"

def copy_sources(source, dest):
    target = "source/arena02/android/AndroidManifest.xml"
    dest.mkdir()
    if source.is_dir():
        require((source / target).is_file(), "Expected a BrainRing source tree")
        for base, dirs, files in os.walk(source, followlinks=False):
            dirs[:] = sorted(x for x in dirs if x not in IGNORE)
            b = Path(base)
            require(not any((b/n).is_symlink() for n in dirs), "Source symlinks are forbidden")
            for n in sorted(files):
                f = b/n; rel = f.relative_to(source)
                require(not f.is_symlink() and f.is_file() and not block_secret(rel.as_posix()), "Unsupported source member: " + rel.as_posix())
                t = dest/rel; t.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(f,t)
    else:
        with zipfile.ZipFile(source) as z:
            infos = z.infolist()
            require(len(infos) <= 20000 and sum(x.file_size for x in infos) <= 1000*1024*1024, "Source ZIP exceeds limits")
            manifests=[i.filename for i in infos if i.filename==target or i.filename.endswith("/"+target)]
            require(len(manifests)==1,"Expected exactly one BrainRing source root")
            prefix=manifests[0][:-len(target)]
            seen=set()
            for i in infos:
                name=i.filename; pp=PurePosixPath(name)
                require(not pp.is_absolute() and ".." not in pp.parts and "\\" not in name and not stat.S_ISLNK(i.external_attr>>16), "Unsafe ZIP entry")
                if i.is_dir() or not name.startswith(prefix):
                    continue
                rel=PurePosixPath(name[len(prefix):])
                if any(x in IGNORE for x in rel.parts):
                    continue
                require(rel.parts and rel not in seen and not block_secret(rel.as_posix()), "Duplicate or sensitive ZIP member")
                seen.add(rel)
                t=dest/rel; t.parent.mkdir(parents=True,exist_ok=True)
                with z.open(i) as src,t.open("xb") as out: shutil.copyfileobj(src,out)
                t.chmod(0o755 if (i.external_attr>>16)&0o111 else 0o644)
    require((dest/target).is_file(), "Incomplete source snapshot")

def identity(src):
    arena=src/"source/arena02"
    x=ET.parse(arena/"android/AndroidManifest.xml").getroot()
    ns="{http://schemas.android.com/apk/res/android}"
    name=x.get(ns+"versionName",""); code=int(x.get(ns+"versionCode","0"))
    h=(arena/"firmware/WirelessCommon/ReleaseVersion.h").read_text()
    m=re.findall(r"(?m)^#define BRAINRING_PAIRED_RELEASE_SEQUENCE ([1-9][0-9]*)\s*$",h)
    desktop=(arena/"desktop/local/build.sh").read_text()
    v=re.findall(r'VERSION="\$\{VERSION:-([0-9]+\.[0-9]+\.[0-9]+)\}"',desktop)
    require(x.get("package")==PKG and re.fullmatch(r"\d+\.\d+\.\d+",name) and code>0, "Wrong Android identity")
    require(len(m)==len(v)==1 and 1<=int(m[0])<=0xffffffff,"Missing firmware or desktop release version")
    info=(arena/"android/src/com/quizbuzzer/kolyademo/BuildInfo.java").read_text()
    require(f'"{name} ({code})"' in info, "BuildInfo and Manifest disagree")
    return {"package":PKG,"versionName":name,"versionCode":code,"firmware":int(m[0]),"desktop":v[0]}

def build_android(arena, out, bt, api, env):
    d=arena/"android"; fw=arena/"firmware/BrainRing"
    for n in ("assets","classes","dex","gen"): (out/n).mkdir(parents=True)
    invoke(["python3",fw/"tools/arena_web_build.py","--export",out/"assets"],d,env)
    shutil.copytree(d/"assets",out/"assets",dirs_exist_ok=True)
    invoke(["python3","export-operator-assets.py",out/"assets"],d,env)
    invoke([bt/"aapt2","compile","--dir","res","-o",out/"res.zip"],d,env)
    invoke([bt/"aapt2","link","--custom-package","com.quizbuzzer.kolyademo","--manifest","AndroidManifest.xml","-I",api,"-A",out/"assets","--java",out/"gen","-o",out/"base.apk",out/"res.zip"],d,env)
    java=sorted(p for p in (d/"src").rglob("*.java") if p.name!="R.java")
    generated=out/"gen/com/quizbuzzer/kolyademo/R.java"
    invoke(["java","com.sun.tools.javac.Main","-source","8","-target","8","-nowarn","-encoding","UTF-8","-classpath",api,"-d",out/"classes",*java,generated],d,env)
    invoke([bt/"d8","--min-api","23","--lib",api,"--output",out/"dex",*sorted((out/"classes").rglob("*.class"))],d,env)
    apk=out/"unsigned.apk"
    shutil.copyfile(out/"base.apk",apk)
    with zipfile.ZipFile(apk,"a",compression=zipfile.ZIP_DEFLATED) as z:
        for f in sorted((out/"dex").glob("classes*.dex")): z.write(f,f.name)
    invoke(["python3","patch_manifest.py",apk],d,env)
    invoke([bt/"zipalign","-f","4",apk,out/"aligned.apk"],d,env)
    invoke([bt/"zipalign","-c","4",out/"aligned.apk"],d,env)
    return out/"aligned.apk"

def payloads(info):
    seq=info["firmware"]; desk=info["desktop"]
    return {"lamp":f"BrainRing-Lamp-{seq}-APP.bin","button":f"BrainRing-Button4LED-{seq}-APP.bin",
            "selector":"OTA-selector-0xE000.bin","windows":f"BibleArenaLocal-Windows-{desk}.zip","mac":f"BibleArenaLocal-Mac-{desk}.zip"}

def build(args):
    source=normal(args.source); job=normal(args.job)
    require(source!=job and not job.is_relative_to(source),"Job must be outside sources")
    require(shutil.disk_usage(job.parent).free >= 4*1024**3,"Need at least 4 GiB free on build workspace")
    job.mkdir(mode=0o700)
    snap=job/"source"; copy_sources(source,snap)
    info=identity(snap)
    proof=gate()
    source_hash=proof.source_digest(snap).hex()
    buildroot=job/"work"; shutil.copytree(snap,buildroot)
    arena=buildroot/"source/arena02"; bt=normal(args.build_tools); api=normal(args.android_jar)
    home=job/"build-home"; home.mkdir()
    env={k:v for k,v in os.environ.items() if k in ALLOWED_BUILD_ENV}
    env.update(HOME=str(home), TMPDIR=str(job), GOTOOLCHAIN="local", PYTHONDONTWRITEBYTECODE="1")
    if BUILD_PREFIX:
        env.update(PLATFORMIO_CORE_DIR=str(job/"pio-cache"),GOCACHE=str(job/"go-cache"),
                   GOMODCACHE=str(job/"go-mod-cache"),NPM_CONFIG_CACHE=str(home/".npm"))
        env.pop("PLATFORMIO_PACKAGES_DIR",None);env.pop("PLATFORMIO_PLATFORMS_DIR",None)
    fw=arena/"firmware/BrainRing"; buttons=arena/"firmware/WirelessButtons"; desktop=arena/"desktop/local"
    firmware=payloads(info); candidate=job/"candidate"; candidate.mkdir()
    invoke(["npm","ci","--ignore-scripts","--no-audit","--no-fund","--fetch-retries=0","--fetch-timeout=30000"],fw,env)
    invoke(["python3",buildroot/"scripts/check-tournament.py","--jobs",str(args.jobs)],buildroot,env)
    invoke([args.pio,"run","-e","brainring_s3","-j",str(args.jobs)],fw,env)
    invoke([args.pio,"run","-e","button_4led_s3","-j",str(args.jobs)],buttons,env)
    core=Path(env.get("PLATFORMIO_CORE_DIR",home/".platformio"))
    selector=core/"packages/framework-arduinoespressif32/tools/partitions/boot_app0.bin"
    fmap={"lamp":fw/".pio/build/brainring_s3/firmware.bin","button":buttons/".pio/build/button_4led_s3/firmware.bin","selector":selector}
    for role in ("lamp","button"):
        report=invoke([args.pio_python,"-m","esptool","--chip","esp32s3","image_info",fmap[role]],arena,env,capture=True)
        require(re.search(r"(?mi)^Checksum:\s+[0-9a-f]+ \(valid\)$",report) and
                re.search(r"(?mi)^Validation Hash:\s+[0-9a-f]+ \(valid\)$",report), "Invalid image checksum or digest: "+role)
        proof.image(fmap[role],role.upper())
    require(selector.stat().st_size==8192,"Wrong USB selector length")
    invoke(["sh","build.sh"],desktop,dict(env,VERSION=info["desktop"],GOFLAGS="-buildvcs=false"))
    fmap.update(windows=desktop/"dist"/firmware["windows"],mac=desktop/"dist"/firmware["mac"])
    for k,v in fmap.items(): shutil.copyfile(v,candidate/firmware[k])
    apk=build_android(arena,job/"android-build",bt,api,env); shutil.copyfile(apk,candidate/"android-unsigned.apk")
    require(source_hash==proof.source_digest(snap).hex(),"Source snapshot changed during build")
    result={"schema":1,"source_sha256":source_hash,"versions":info,
            "assets":{p.name:sha(p) for p in sorted(candidate.iterdir())}}
    atom(job/"build.json",enc(result))
    print("Candidate ready; no signing keys used; nothing published.")

def signed_id(apk, bt, info):
    certs=invoke([bt/"apksigner","verify","--verbose","--print-certs",apk],capture=True)
    hashes=re.findall(r"certificate SHA-256 digest:\s*([0-9a-f]{64})",certs)
    require(set(hashes)=={CERT} and "Number of signers: 1" in certs,"Wrong release certificate")
    badging=invoke([bt/"aapt2","dump","badging",apk],capture=True)
    expected=f"package: name='{PKG}' versionCode='{info['versionCode']}' versionName='{info['versionName']}'"
    require(badging.splitlines()[0].startswith(expected),"Wrong APK package/version")
    invoke([bt/"zipalign","-c","4",apk],capture=True)

def manifest(job):
    m=json.loads((job/"build.json").read_bytes())
    require(m.get("schema")==1 and m["versions"]==identity(job/"source"),"Build identity mismatch")
    require(gate().source_digest(job/"source").hex()==m["source_sha256"],"Source changed since build")
    files=set(payloads(m["versions"]).values())|{"android-unsigned.apk"}
    require(set(m["assets"])==files,"Unexpected manifest files")
    for n,h in m["assets"].items():
        p=job/"candidate"/n
        require(p.is_file() and not p.is_symlink() and sha(p)==h,"Candidate changed: "+n)
    return m

def finalize(args):
    job=normal(args.job);bt=normal(args.build_tools);m=manifest(job)
    key=normal(args.keystore);password=normal(args.password_file) if args.password_file else None
    for p in ([key,password] if password else [key]):
        require(p.is_file() and not p.is_relative_to(job) and not p.stat().st_mode&0o077,"Signing inputs must be outside the job and owner-readable only")
    github=job/"for-github"
    require(not github.exists(),"Output already exists")
    work=Path(tempfile.mkdtemp(dir=job,prefix=".signing-result-"))
    try:
        invoke([bt/"apksigner","sign","--ks",key,"--ks-pass",f"file:{password}" if password else "stdin","--out",work/"BrainRing.apk",job/"candidate/android-unsigned.apk"])
        signed_id(work/"BrainRing.apk",bt,m["versions"])
        for n in payloads(m["versions"]).values():shutil.copyfile(job/"candidate"/n,work/n)
        sums="".join(f"{sha(p)}  {p.name}\n" for p in sorted(work.iterdir()) if p.suffix not in {".idsig"})
        (work/"SHA256SUMS.txt").write_text(sums)
        (work/"BrainRing.apk.idsig").unlink(missing_ok=True)
        os.rename(work,github)
    finally:
        if work.exists():shutil.rmtree(work)
    atom(job/"final.json",enc({"schema":1,"versions":m["versions"],"source_sha256":m["source_sha256"],
        "assets":{p.name:sha(p) for p in sorted(github.iterdir())}}))
    v=m["versions"]
    notes=(f"# BrainRing {v['versionName']}\n\n"
           f"Android: внутренняя сборка {v['versionCode']}. Прошивки: {v['firmware']}. "
           f"BibleArenaLocal: {v['desktop']}.\n\n"
           "- BrainRing.apk: подписанный Android APK.\n"
           "- APP BIN: прошивки для USB; не заменяют подписанный OTA-пакет.\n"
           "- Windows/macOS ZIP: необязательный помощник проектора.\n"
           "- SHA256SUMS.txt: контрольные суммы.\n\n"
           "Сборка и программные проверки выполнены. Проверка на реальных устройствах "
           "выполняется отдельно.\n")
    atom(job/"RELEASE.md",notes.encode())
    print("Ready:",github,"(signed APK, USB images, optional desktop ZIPs; not published)")

def finalize_manifest(job,bt):
    m=manifest(job)
    f=json.loads((job/"final.json").read_bytes())
    require(f.get("schema")==1 and f["versions"]==m["versions"] and f["source_sha256"]==m["source_sha256"],"Final manifest mismatch")
    expect=set(payloads(m["versions"]).values())|{"BrainRing.apk","SHA256SUMS.txt"}
    require(set(f["assets"])==expect,"Unexpected release files")
    for n,h in f["assets"].items():
        p=job/"for-github"/n
        require(p.is_file() and not p.is_symlink() and sha(p)==h,"Release bytes changed: "+n)
    for n in payloads(m["versions"]).values():require(f["assets"][n]==m["assets"][n],"Built asset changed")
    signed_id(job/"for-github/BrainRing.apk",bt,m["versions"])
    return m, f

def publish_android(ota, apk, info):
    b=ota/"bootstrap"; i=b/"index.json"; c=b/CATALOG
    policy=json.loads((ota/"release-control/policy.json").read_bytes())
    require(policy.get("apk_mode")=="signed-newer-version","OTA policy doesn't authorize Android publishing")
    data=apk.read_bytes(); h=sha(apk)
    name=f"BrainRing_{info['versionName']}_Android{info['versionCode']}.apk"; dest=b/name
    with contextlib.ExitStack() as stack:
        for n in (".apk-publish.lock",".bootstrap-publish.lock"):
            lock=stack.enter_context((b/n).open("a")); fcntl.flock(lock,fcntl.LOCK_EX)
        require(policy.get("android_catalog_storage")==CATALOG_STORAGE,
                "Deploy and verify the index-inline Android catalog reader before enabling publication")
        require(not c.is_symlink() and not i.is_symlink() and not dest.is_symlink(),"Refuse symlink in live catalogue")
        oldi=i.read_bytes(); idx=json.loads(oldi)
        previous=idx.get(CATALOG,{})
        text=previous.get("content_utf8")
        require(text is None or isinstance(text,str),"Invalid inline Android catalog")
        oldc=c.read_bytes() if text is None else text.encode("utf-8")
        require(previous.get("delivery")=="manual-bootstrap" and previous.get("size")==len(oldc)
                and previous.get("sha256")==hashlib.sha256(oldc).hexdigest(),"Catalogue/index mismatch")
        current=json.loads(oldc)
        require(current.get("schema")==1 and current.get("package")==PKG,"Refuse different Android package")
        current_name=f"BrainRing_{current['versionName']}_Android{current['versionCode']}.apk"
        require(re.fullmatch(r"BrainRing_[0-9]+\.[0-9]+\.[0-9]+_Android[1-9][0-9]*\.apk",current_name)
                and current.get("path")=="/bootstrap/"+current_name,"Invalid current Android asset path")
        current_apk=b/current_name
        current_row=idx.get(current_name,{})
        require(not current_apk.is_symlink() and current_apk.is_file()
                and current_row.get("delivery")=="manual-bootstrap"
                and current_row.get("size")==current_apk.stat().st_size
                and current_row.get("sha256")==current.get("sha256")==sha(current_apk),
                "Current Android asset/index mismatch")
        if current["versionCode"]==info["versionCode"]:
            require(current_name==name and current.get("sha256")==h,"Same version already published with different bytes")
            return
        require(current["versionCode"]<info["versionCode"],"Refuse Android downgrade")
        require((not dest.exists()) or sha(dest)==h,"New filename already contains different bytes")
        if name in idx: require(idx[name].get("sha256")==h,"Existing index asset differs")
        backup=Path(tempfile.mkdtemp(dir=ota/"release-control",prefix=f"android-{current['versionCode']}-"))
        atom(backup/CATALOG,oldc);atom(backup/"index.json",oldi)
        nxt={"schema":1,"package":PKG,"versionName":info["versionName"],"versionCode":info["versionCode"],"path":"/bootstrap/"+name,"sha256":h}
        raw=enc(nxt)
        idx[name]={"delivery":"manual-bootstrap","size":len(data),"sha256":h,"channel":"manual-app-release","hardware_tested":False}
        idx[CATALOG]={**previous,"size":len(raw),"sha256":hashlib.sha256(raw).hexdigest(),"content_utf8":raw.decode("utf-8")}
        # The immutable APK is durable before the single generation pointer changes.
        # Keep the old legacy file as-is for an explicit pre-migration rollback.
        if not dest.exists():atom(dest,data)
        atom(i,enc(idx))

def publish(args):
    job=normal(args.job); bt=normal(args.build_tools); ota=normal(args.ota_root)
    require(args.android or args.firmware,"Select at least one update channel")
    require(args.device_evidence and args.firmware_key and args.firmware_public_key or not args.firmware,"Firmware requires exact device evidence and separate OTA keys")
    m,f=finalize_manifest(job,bt); info=m["versions"]; release=info["firmware"]
    files=payloads(info); g=gate(); source=job/"source"; asset=job/"candidate"
    if args.firmware:
        private=normal(args.firmware_key); public=normal(args.firmware_public_key); evidence=normal(args.device_evidence)
        require(not private.is_relative_to(job),"OTA key must be outside the build job")
        deployed=ota/"approval-public.pem"
        require(deployed.is_file() and public.read_bytes()==deployed.read_bytes(),"Wrong live OTA signing authority")
        exact=g.inspect(source,asset/files["lamp"],asset/files["button"])
        g.attest(evidence,exact)
        env=job/"ota-manifest.bin"
        if not env.exists():g.approve(source,asset/files["lamp"],asset/files["button"],evidence,private,release,env)
        m2=g.verify(env.read_bytes(),public)
        require(m2["release"]==release,"Wrong signed sequence")
        brota=job/f"BrainRing_{release}.brota"
        if not brota.exists():g.bundle(env,public,asset/files["lamp"],asset/files["button"],brota)
        require(brota.read_bytes()==env.read_bytes()+(asset/files["lamp"]).read_bytes()+(asset/files["button"]).read_bytes(),"Existing OTA bundle differs")
        g.publish(ota/"repository",env,public,source,asset/files["lamp"],asset/files["button"],evidence)
        print("Firmware OTA published:",release)
    if args.android:
        publish_android(ota,job/"for-github/BrainRing.apk",info)
        print("Android catalogue serves version",info["versionCode"])

def isolated_build(args):
    """Build commands see only the job, system runtime and explicitly allowed SDKs."""
    job=normal(args.job)
    fixed=[Path(p) for p in ("/usr","/bin","/lib","/lib64","/opt","/etc") if Path(p).exists()]
    mounts=fixed+[normal(p) for p in args.toolchain]+[normal(args.build_tools),normal(args.android_jar).parent]
    for p in mounts:
        require(p.is_dir() and p not in (Path("/"),Path("/home"),Path("/workspace"),job,job.parent),"Unsafe toolchain mount")
    for x in (args.keystore,args.password_file,args.ota_root):
        if x:
            k=normal(x)
            require(not k.is_relative_to(job) and not any(k.is_relative_to(p) for p in mounts),"Key or live OTA path visible to build sandbox")
    cmd=["bwrap","--die-with-parent","--unshare-pid","--unshare-ipc","--unshare-uts",
         "--proc","/proc","--dev","/dev","--tmpfs","/tmp","--bind",str(job),str(job)]
    for p in dict.fromkeys(mounts): cmd.extend(["--ro-bind",str(p),str(p)])
    return cmd

def run_all(args):
    require(args.ota_root is not None or not args.android,"--android requires --ota-root")
    global BUILD_PREFIX
    BUILD_PREFIX=isolated_build(args)
    try:
        build(args)
    finally:
        BUILD_PREFIX=[]
    finalize(args)
    if args.android:
        publish(args)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    sub=p.add_subparsers(dest="cmd",required=True)
    b=sub.add_parser("build"); z=sub.add_parser("finalize"); u=sub.add_parser("publish"); r=sub.add_parser("run")
    for s in (b,z,u,r):
        s.add_argument("--job",required=True); s.add_argument("--build-tools",required=True)
    for s in (b,r):
        s.add_argument("--source",required=True);s.add_argument("--android-jar",required=True)
        s.add_argument("--pio",default="pio");s.add_argument("--pio-python",default="python3");s.add_argument("--jobs",type=int,choices=range(1,33),default=4)
    for s in (z,r):
        s.add_argument("--keystore",required=True)
        ps=s.add_mutually_exclusive_group(required=True);ps.add_argument("--password-file");ps.add_argument("--password-stdin",action="store_true")
    for s in (u,r): s.add_argument("--ota-root",required=s==u);s.add_argument("--android",action="store_true")
    r.add_argument("--toolchain",action="append",default=[],help="Read-only SDK/tool directory, never a secret directory")
    r.set_defaults(firmware=False,device_evidence=None,firmware_key=None,firmware_public_key=None)
    u.add_argument("--firmware",action="store_true");u.add_argument("--device-evidence");u.add_argument("--firmware-key");u.add_argument("--firmware-public-key")
    a=p.parse_args()
    try: {"build":build,"finalize":finalize,"publish":publish,"run":run_all}[a.cmd](a)
    except (ValueError, OSError, subprocess.CalledProcessError) as e:
        p.exit(1,f"Release stopped: {type(e).__name__}: {e}\n")
if __name__=="__main__":main()
