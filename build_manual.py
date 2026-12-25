#!/usr/bin/env python3
"""Manual APK build (Gradle daemon socket unavailable in this env).
Same package/version/signing key as Gradle release. keystore/ never committed."""
import glob, os, pathlib, shutil, subprocess, sys, zipfile
ROOT = pathlib.Path(__file__).parent
HOME = pathlib.Path.home()
SDK = HOME/"workspace/tools/android-sdk"
BT = SDK/"build-tools/35.0.0"
ANDROID_JAR = SDK/"platforms/android-35/android.jar"
JDK = HOME/"workspace/tools/jdk-17.0.21.1+2/bin"
KOTLINC = HOME/"workspace/tools/kotlinc/bin/kotlinc"
BUILD = ROOT/"build/manual"
OUT = HOME/"workspace/MultiSidebar-v3.3.0.apk"
def run(*args, **kw):
    print("+", args[0], "..."); subprocess.run(args, check=True, **kw)
def find_jar(name):
    hits = sorted(glob.glob(str(HOME/f"workspace/tools/gradle-home/caches/**/transformed/{name}"), recursive=True))
    if not hits: sys.exit(f"missing cached jar {name}")
    return hits[0]
shutil.rmtree(BUILD, ignore_errors=True)
(BUILD/"res").mkdir(parents=True); (BUILD/"classes").mkdir(); (BUILD/"gen").mkdir()
# resources
res_files = [str(p) for p in (ROOT/"app/src/main/res").rglob("*") if p.is_file()]
run(str(BT/"aapt2"), "compile", "-o", str(BUILD/"res"), *res_files)
flats = sorted(glob.glob(str(BUILD/"res/*.flat")))
manifest = (ROOT/"app/src/main/AndroidManifest.xml").read_text().replace(
    "<manifest ", '<manifest package="com.arybishal.multisidebar" ', 1)
(BUILD/"AndroidManifest.xml").write_text(manifest)
run(str(BT/"aapt2"), "link", "-o", str(BUILD/"unsigned.apk"),
    "-I", str(ANDROID_JAR), "--manifest", str(BUILD/"AndroidManifest.xml"),
    "--java", str(BUILD/"gen"), "--version-code", "22", "--version-name", "3.3.0",
    "--min-sdk-version", "28", "--target-sdk-version", "35", *flats)
# java sources first (UrlPolicy, R)
java_src = [str(p) for p in (ROOT/"app/src/main/java").rglob("*.java")] + \
           [str(p) for p in (BUILD/"gen").rglob("*.java")]
run(str(JDK/"javac"), "-cp", str(ANDROID_JAR), "-d", str(BUILD/"classes"), *java_src)
deps = [find_jar(n) for n in ["core-1.15.0-runtime.jar","core-ktx-1.15.0-runtime.jar",
    "lifecycle-runtime-release-runtime.jar","lifecycle-process-2.8.7-runtime.jar",
    "versionedparcelable-1.1.1-runtime.jar","interpolator-1.0.0-runtime.jar",
    "annotation-experimental-1.4.1-runtime.jar"]]
stdlib = str(HOME/"workspace/tools/kotlinc/lib/kotlin-stdlib.jar")
kt_src = [str(p) for p in (ROOT/"app/src/main/java").rglob("*.kt")]
cp = ":".join([str(ANDROID_JAR), str(BUILD/"classes")] + deps + [stdlib])
env = dict(os.environ, JAVA_HOME=str(JDK.parent), PATH=str(JDK)+":"+os.environ["PATH"])
run(str(KOTLINC), "-cp", cp, "-d", str(BUILD/"classes"), "-jvm-target", "17",
    "-no-stdlib", *kt_src, env=env)
# dex
with zipfile.ZipFile(BUILD/"classes.jar", "w") as z:
    for f in (BUILD/"classes").rglob("*.class"):
        z.write(f, str(f.relative_to(BUILD/"classes")))
run(str(BT/"d8"), "--release", "--min-api", "28", "--lib", str(ANDROID_JAR),
    "--output", str(BUILD), str(BUILD/"classes.jar"), *deps, stdlib, env=env)
# package: resources.arsc stored, dex stored
with zipfile.ZipFile(BUILD/"unsigned.apk") as zin, \
     zipfile.ZipFile(BUILD/"packaged.apk", "w") as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        comp = zipfile.ZIP_STORED if item.filename == "resources.arsc" else zipfile.ZIP_DEFLATED
        zout.writestr(item.filename, data, compress_type=comp)
    for dex in sorted(BUILD.glob("classes*.dex")):
        zout.write(dex, dex.name, compress_type=zipfile.ZIP_STORED)
run(str(BT/"zipalign"), "-f", "4", str(BUILD/"packaged.apk"), str(BUILD/"aligned.apk"))
# sign with release keystore (passwords read, never printed)
props = {}
for line in (ROOT/"keystore/keystore.properties").read_text().splitlines():
    if "=" in line:
        k, v = line.split("=", 1); props[k.strip()] = v.strip()
run(str(BT/"apksigner"), "sign", "--ks", str(ROOT/"keystore"/props["storeFile"]),
    "--ks-pass", "pass:" + props["storePassword"],
    "--ks-key-alias", props["keyAlias"],
    "--key-pass", "pass:" + props["keyPassword"],
    "--out", str(OUT), str(BUILD/"aligned.apk"), env=env)
run(str(BT/"apksigner"), "verify", "--print-certs", str(OUT), env=env)
print("APK:", OUT, OUT.stat().st_size, "bytes")
