"""Run the host-only interceptor tests with a JDK, SDK 37 and the official API 102 AAR."""
from pathlib import Path
import argparse
import hashlib
import os
import subprocess
import tempfile
import zipfile

here = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument("--aar", type=Path, help="Path to api-102.0.0.aar (default: Gradle cache)")
parser.add_argument("--android", type=Path, help="Path to android.jar (default: ANDROID_HOME)")
args = parser.parse_args()
gradle = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
cache = gradle / "caches/modules-2/files-2.1/io.github.libxposed/api/102.0.0"
aar = args.aar or next(cache.glob("*/api-102.0.0.aar"), None)
if not aar or not aar.is_file():
    parser.error("Build :app:assembleRelease once, or use --aar.")
if hashlib.sha256(aar.read_bytes()).hexdigest() != "423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0":
    parser.error("Unexpected API 102 artifact.")
sdk = Path(os.environ.get("ANDROID_HOME", os.environ.get("ANDROID_SDK_ROOT", ".")))
android = args.android or next(sdk.glob("platforms/android-37*/android.jar"), None)
if not android or not android.is_file():
    parser.error("Pass --android with the path of Android 17 android.jar.")
sources = [str(f) for root in (here / "src", here.parent / "app/src/main/java")
           for f in root.rglob("*.java")]
with tempfile.TemporaryDirectory(dir=here) as folder:
    target = Path(folder)
    api = target / "api.jar"
    with zipfile.ZipFile(aar) as archive:
        api.write_bytes(archive.read("classes.jar"))
    cp = os.pathsep.join(map(str, (target, api, android)))
    subprocess.run(["javac", "-encoding", "UTF-8", "--release", "17", "-cp", cp,
                    "-d", str(target), *sources], check=True)
    subprocess.run(["java", "-ea", "-cp", cp, "com.android.server.wm.Smoke"], check=True)
