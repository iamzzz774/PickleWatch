#!/bin/sh
set -eu
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
SDK_ROOT=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}
OUT=${1:-$ROOT_DIR/evidence/ble-batch-1.6.23-2.7.14}
mkdir -p "$OUT"
"$ROOT_DIR/scripts/verify_watch_release.sh" "$ROOT_DIR/dist/picklewatch-watch-x3.apk" "$OUT/watch"
python3 - "$ROOT_DIR" "$SDK_ROOT/build-tools/35.0.0" "$OUT" <<'PY'
from pathlib import Path
import hashlib,json,re,subprocess,sys,zipfile
root,bt,out=map(Path,sys.argv[1:])
expected_cert='57dc4e8b6ff25c947eedab301d77c4be3b5bbd03602d2ef4aec79d8df46e96ad'
artifacts=[]
for filename,package,version,code,source_list in [
    ('picklewatch-watch-x3.apk','com.iamzz.picklewatch','1.6.23','76','build/apk-x3/sources.list'),
    ('picklewatch-phone-v2.7.14.apk','com.iamzz.picklewatch.phone','2.7.14','59','build/phone-apk/sources.list')]:
    apk=root/'dist'/filename
    def run(*args): return subprocess.check_output([str(x) for x in args],text=True,stderr=subprocess.STDOUT)
    signature=run(bt/'apksigner','verify','--verbose','--print-certs',apk)
    badging=run(bt/'aapt2','dump','badging',apk)
    manifest=run(bt/'aapt2','dump','xmltree',apk,'--file','AndroidManifest.xml')
    aligned=run(bt/'zipalign','-c','-p','4',apk)
    assert f"name='{package}'" in badging
    assert f"versionName='{version}'" in badging and f"versionCode='{code}'" in badging
    assert 'application-debuggable' not in badging
    assert re.search(r'android:debuggable.*(?:\(type 0x12\)0x0\b|=false\b)',manifest)
    cert=re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',signature).group(1)
    assert cert==expected_cert, (filename,'unexpected signer')
    for scheme in ['v1 scheme (JAR signing)','v2 scheme (APK Signature Scheme v2)','v3 scheme (APK Signature Scheme v3)']:
        assert f'Verified using {scheme}: true' in signature
    with zipfile.ZipFile(apk) as z:
        assert z.testzip() is None
        assert len(z.namelist())==len(set(z.namelist()))
        dex=b''.join(z.read(n) for n in z.namelist() if re.fullmatch(r'classes\d*\.dex',n))
        assert b'BleBatchProtocol' in dex and b'BleSessionEpoch' in dex and b'BleTransferPolicy' in dex
        assert b'BlePeerTrust' in dex
        assert b'BleAckGate' in dex if package=='com.iamzz.picklewatch' else b'BleStoredTransfer' in dex
        for forbidden in [b'BleBatchTransferTest',b'BleTransferPolicyTest',b'RoundPreviewData',b'TestRunner',b'batch-test-',b'ble_peer_binding',b'pinned_peer_address',b'createBond',b'removeBond']:
            assert forbidden not in dex,(filename,forbidden)
    assert '/tests/' not in (root/source_list).read_text()
    prefix=out/filename
    Path(str(prefix)+'.signature.txt').write_text(signature)
    Path(str(prefix)+'.badging.txt').write_text(badging)
    Path(str(prefix)+'.manifest.txt').write_text(manifest)
    artifacts.append(dict(path=str(apk),package=package,versionName=version,versionCode=int(code),
        bytes=apk.stat().st_size,sha256=hashlib.sha256(apk.read_bytes()).hexdigest(),
        signerSha256=cert,signature='v1/v2/v3 verified',debuggable=False,zipIntegrity=True,zipalign4=True))
report=dict(artifacts=artifacts,verificationScope='Host tests and APK metadata/signature/ZIP/DEX; no devices or real BLE transfer exercised')
(out/'verified-artifacts.json').write_text(json.dumps(report,indent=2)+'\n')
(out/'APK-SHA256.txt').write_text(''.join(f"{x['sha256']}  {x['path']}\n" for x in artifacts))
print(json.dumps(report,indent=2))
PY
