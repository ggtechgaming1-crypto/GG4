"""Restore fixed Android runtime dependencies without downloading a moving upstream binary."""
from pathlib import Path
import argparse, hashlib, io, zipfile
ROOT = Path(__file__).resolve().parents[1]
BASE_SHA = '54d1a782ffc83686710793ee5e99ca3f3031074efe66cbc45973f2bbd30ce2df'
CORE_SHA = 'daafac5118827744e5d30694b65a56c28cf082e475a174ae8689f34678ad7db0'
CORE = 'lib/arm64-v8a/libbachata_native_runtime.so'
def require(ok,message):
    if not ok: raise SystemExit(message)
def verify(z):
    require(z.testzip() is None, "Bad ZIP entry")
    require(hashlib.sha256(z.read(CORE)).hexdigest()==CORE_SHA, "Wrong Bionic engine")
    for item in ['lib/arm64-v8a/libadrenotools.so','lib/arm64-v8a/libbachata_pkg.so','assets/vortek/libvulkan_vortek.so']:
        require(item in z.namelist(), "Missing "+item)
    print("Verified CB183 runtime and APK entries")
def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--check-build',type=Path)
    ap.add_argument('--apk', type=Path)
    args=ap.parse_args()
    if args.check_build:
        with zipfile.ZipFile(args.check_build) as apk:verify(apk)
        return
    if args.apk:data=args.apk.read_bytes()
    else:
        with zipfile.ZipFile(ROOT/'downloads/GG4.zip') as archive:data=archive.read('GG4.apk')
    require(hashlib.sha256(data).hexdigest()==BASE_SHA, "Unexpected bootstrap APK")
    main=ROOT/'app/src/main'
    with zipfile.ZipFile(io.BytesIO(data)) as apk:
        verify(apk)
        for name in apk.namelist():
            if name.endswith('/'):continue
            if name.startswith('lib/arm64-v8a/'):
                # Gradle supplies the Compose library. Build the frontend JNI bridge from C++.
                if Path(name).name in ('libandroidx.graphics.path.so','libpgps4_native.so'):continue
                dest=main/'jniLibs/arm64-v8a'/Path(name).name
            elif name.startswith(('assets/drivers/','assets/patches/repository/','assets/vortek/')):
                dest=main/name
            else: continue
            require(dest.resolve().is_relative_to(main.resolve()),"Unexpected asset path")
            dest.parent.mkdir(exist_ok=True,parents=True)
            dest.write_bytes(apk.read(name))
if __name__=='__main__':main()
