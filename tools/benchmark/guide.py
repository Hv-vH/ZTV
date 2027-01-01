#!/usr/bin/env python3
"""Compare the last release and current schedule math, locally or on one selected Android TV."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import uuid

ROOT = Path(__file__).resolve().parents[2]
BASE = "d4c2315c999efd50c0096a796d2e2783f2a47d5e"
PREVIOUS = "app/src/main/java/com/example/cztvtv/ProgramGuide.java"
CURRENT = "core/src/main/java/tv/ztv/core/ProgramGuide.java"
ENTRY = "tv.ztv.core.GuideBenchmark"


def run(*args):
    subprocess.run(list(map(str, args)), cwd=ROOT, check=True)


def execute(directory, serial):
    old = subprocess.check_output(["git", "show", f"{BASE}:{PREVIOUS}"], cwd=ROOT, text=True)
    # The only changes to the old implementation are package and class names.
    old = old.replace("com.example.cztvtv", "tv.ztv.core").replace("ProgramGuide", "PreviousGuide")
    before = directory / "PreviousGuide.java"
    before.write_text(old, encoding="utf-8")
    classes = directory / "classes"
    classes.mkdir()
    java = Path(os.environ["JAVA_HOME"]) / "bin" if os.getenv("JAVA_HOME") else None
    run(java / "javac" if java else "javac", "--release", "8", "-d", classes, before,
        CURRENT, Path(__file__).with_name("GuideBenchmark.java"))
    if not serial:
        run(java / "java" if java else "java", "-cp", classes, ENTRY)
        return

    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]).resolve()
    dex = directory / "guide.jar"
    run(sdk / "build-tools/35.0.0/d8", "--min-api", 23, "--lib",
        sdk / "platforms/android-36/android.jar", "--output", dex, *sorted(classes.rglob("*.class")))
    adb = [shutil.which("adb") or sdk / "platform-tools/adb", "-s", serial]
    remote = "/data/local/tmp/velune-guide-" + uuid.uuid4().hex + ".jar"
    try:
        run(*adb, "push", dex, remote)
        run(*adb, "shell", "chmod", "444", remote)
        run(*adb, "shell", f"CLASSPATH={remote}", "app_process", "/system/bin", ENTRY)
    finally:
        run(*adb, "shell", "rm", "-f", remote)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="Run on the named ADB device instead of the host JVM")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="velune-guide-") as tmp:
        execute(Path(tmp), args.serial)


if __name__ == "__main__":
    main()
