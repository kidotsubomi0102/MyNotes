"""Build MyNotes Offline with the Android SDK, the JDK and Python's standard library."""
from pathlib import Path
import os
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
os.chdir(ROOT)
java = Path(os.environ["JAVA_HOME"]) / "bin"
sdk = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ["ANDROID_HOME"])
tools = sdk / "build-tools" / os.environ.get("BUILD_TOOLS", "36.0.0")
android = sdk / "platforms" / "android-36" / "android.jar"
version = ET.parse("AndroidManifest.xml").getroot().attrib["{http://schemas.android.com/apk/res/android}versionName"]
out = ROOT / "build"
out.mkdir(exist_ok=True)
target = out / ("MyNotes-Offline-" + version + ".apk")

def run(*cmd):
    subprocess.run([str(x) for x in cmd], check=True)

with tempfile.TemporaryDirectory(dir=out) as temp:
    tmp = Path(temp)
    for folder in ("generated", "classes", "dex"):
        (tmp / folder).mkdir()
    res = Path("res")
    if not res.is_dir():
        # The browser-uploaded repository carries the original XML/PNG files in res.zip.
        res = tmp/"resources"
        with zipfile.ZipFile("res.zip") as bundle:
            for name in bundle.namelist():
                if name.endswith((".xml", ".png")):
                    bundle.extract(name, res)
    run(tools/"aapt2", "compile", "--dir", res, "-o", tmp/"res.zip")
    run(tools/"aapt2", "link", "-I", android, "--manifest", "AndroidManifest.xml",
        "--java", tmp/"generated", "-o", tmp/"base.apk", tmp/"res.zip")
    sources = sorted(Path("src").rglob("*.java")) or [Path("MainActivity.java"), Path("Archive.java")]
    files = sources + sorted((tmp/"generated").rglob("*.java"))
    run(java/"javac", "-encoding", "UTF-8", "-source", "8", "-target", "8",
        "-classpath", android, "-d", tmp/"classes", *files)
    run(java/"jar", "cf", tmp/"app.jar", "-C", tmp/"classes", ".")
    run(java/"java", "-cp", tools/"lib/d8.jar", "com.android.tools.r8.D8",
        "--min-api", "26", "--release", "--lib", android, "--output", tmp/"dex", tmp/"app.jar")
    with zipfile.ZipFile(tmp/"base.apk", "a", zipfile.ZIP_DEFLATED) as apk:
        apk.write(tmp/"dex/classes.dex", "classes.dex")
    run(tools/"zipalign", "-f", "4", tmp/"base.apk", tmp/"aligned.apk")
    store = os.environ.get("MYNOTES_KEYSTORE")
    if store:
        if not os.environ.get("MYNOTES_PASSWORD"):
            raise SystemExit("Set MYNOTES_PASSWORD to use a personal signing key.")
    else:
        store = out/"development.p12"
        os.environ["MYNOTES_PASSWORD"] = "android"
        if not store.exists():
            run(java/"keytool", "-genkeypair", "-keystore", store, "-storetype", "PKCS12",
                "-storepass:env", "MYNOTES_PASSWORD", "-alias", "mynotes", "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "10000", "-dname", "CN=Android Debug")
    signer = [java/"java", "-jar", tools/"lib/apksigner.jar"]
    run(*signer, "sign", "--ks", store, "--ks-key-alias", "mynotes",
        "--ks-pass", "env:MYNOTES_PASSWORD", "--out", target, tmp/"aligned.apk")
    run(*signer, "verify", "--verbose", target)
    print(target)
