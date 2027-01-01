#!/usr/bin/env python3
"""Stage signed Android TV packages locally. No network access and no secret inputs."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CERTIFICATE = "f4ee15af05362564265c6a1aa0f74b9f17edf1e96f3d428f82b8350012e74a16"
APP = "com.example.cztvtv"
BUILD_TOOLS = "35.0.0"
ASSETS = {"assets/player.js", "assets/fonts/ztv_han_medium.ttf", "assets/fonts/ztv_han_regular.ttf",
          "assets/fonts/plex_sans_regular.ttf", "assets/fonts/MODIFICATIONS.txt",
          "assets/fonts/source-han-license.txt", "assets/fonts/plex-license.txt"}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def output(*args):
    return subprocess.check_output(list(map(str, args)), text=True, cwd=ROOT)


def sdk_tools():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    folder = Path(sdk) if sdk else ROOT / ".toolchain/android-sdk"
    return folder / "build-tools" / BUILD_TOOLS


def java():
    home = os.environ.get("JAVA_HOME")
    if home:
        return Path(home) / "bin/java"
    local = sorted((ROOT / ".toolchain/jdk").glob("*/Contents/Home/bin/java"))
    return local[0] if local else "java"


def source_revision():
    status = output("git", "status", "--porcelain", "--untracked-files=normal", "--",
                    "app", "core", "gradle", "gradle.properties", "build.gradle.kts", "settings.gradle.kts")
    require(not status.strip(), "Commit the application and build inputs before staging a release")
    revision = output("git", "rev-parse", "--verify", "HEAD").strip()
    require(re.fullmatch("[0-9a-f]{40,64}", revision), "Unexpected source revision")
    return revision


def verify(apk, variant, version, code, revision):
    tools = sdk_tools()
    signature = output(java(), "-jar", tools / "lib/apksigner.jar",
                       "verify", "--verbose", "--print-certs", apk)
    certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", signature, re.M)
    require(certs == [CERTIFICATE], f"{variant} does not have the v0.4.1 release certificate")
    for scheme in ("v1", "v2"):
        require(re.search(rf"Verified using {scheme} scheme .*: true", signature), f"Missing {scheme} signature")
    info = output(tools / "aapt", "dump", "badging", apk)
    package = APP + (".preview" if variant == "preview" else "")
    label = "Velune 预览版" if variant == "preview" else "Velune"
    expected = f"package: name='{package}' versionCode='{code}' versionName='{version}'"
    require(info.startswith(expected + " "), f"Unexpected {variant} package or version")
    require(f"application-label:'{label}'" in info, f"Unexpected {variant} label")
    require("application-debuggable" not in info, f"Debuggable {variant}")
    require("leanback-launchable-activity:" in info and " banner='res/" in info, "Missing TV launcher")
    permissions = re.findall(r"^uses-permission[^:]*: name='([^']+)'", info, re.M)
    require(permissions == ["android.permission.INTERNET"], "Review the APK permission set")
    with zipfile.ZipFile(apk) as archive:
        metadata = "META-INF/version-control-info.textproto"
        require(metadata in archive.namelist(), "Missing Git revision in APK")
        embedded = re.findall(r'\brevision:\s*"([0-9a-f]+)"', archive.read(metadata).decode("utf-8"))
        require(embedded == [revision], f"Stale {variant} APK. Rebuild from the committed source with --rerun-tasks")
        require(ASSETS.issubset(archive.namelist()), "Missing player or font attribution")
        for asset in sorted(ASSETS):
            require(archive.read(asset) == (ROOT / "app/src/main" / asset).read_bytes(),
                    f"{asset} differs from source. Rebuild the packages with --rerun-tasks")
        require(not any(n.lower().endswith((".jks", ".keystore", "keystore.properties"))
                        for n in archive.namelist()), "Unexpected signing material in APK")
        require(archive.testzip() is None, "Corrupt APK")
    print(f"Verified {package} {version} ({code}) at {revision}")


def stage(destination, *, release_only=False):
    variants = {}
    for variant in (("release",) if release_only else ("release", "preview")):
        folder = ROOT / "app/build/outputs/apk" / variant
        meta = json.loads((folder / "output-metadata.json").read_text(encoding="utf-8"))
        require(meta["variantName"] == variant and len(meta["elements"]) == 1, "Unexpected APK metadata")
        entry = meta["elements"][0]
        require(entry["outputFile"] == f"app-{variant}.apk", "Signed packages required. See docs/RELEASE.md")
        apk = folder / entry["outputFile"]
        version, code = entry["versionName"], entry["versionCode"]
        if variant == "release":
            require(re.fullmatch(r"\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?", version),
                    "Unexpected release version")
            require(code > 8, "Version code must be greater than v0.4.1")
            base, expected_code = version, code
        else:
            require(version == base + "-preview" and code == expected_code, "Preview/release version mismatch")
        variants[f"Velune-{version}.apk"] = (apk, variant, version, code)

    revision = source_revision()
    target = destination / base
    if release_only and target.exists():
        require(not any(f.name not in {*variants, "SHA256SUMS"} for f in target.iterdir()),
                "Unexpected files in the release directory. Choose a clean output directory.")
    destination.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=destination) as tmp:
        folder = Path(tmp)
        checksums = []
        for name, (apk, variant, version, code) in variants.items():
            dest = folder / name
            shutil.copyfile(apk, dest)
            # Verify the actual bytes that will ship, even if another build is running.
            verify(dest.resolve(), variant, version, code, revision)
            checksums.append(hashlib.sha256(dest.read_bytes()).hexdigest() + "  " + name)
        (folder / "SHA256SUMS").write_text("\n".join(checksums) + "\n", encoding="utf-8")
        target.mkdir(exist_ok=True)
        for file in folder.iterdir():
            os.replace(file, target / file.name)
    print(target)
    print("\n".join(checksums))
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "build/releases")
    parser.add_argument("--release-only", action="store_true", help="Stage the release APK and its checksum only")
    args = parser.parse_args()
    stage(args.output, release_only=args.release_only)


if __name__ == "__main__":
    main()
