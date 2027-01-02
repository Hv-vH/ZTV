"""Offline regression tests for the TV benchmark and release checks."""
import contextlib
import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import release
import tv_smoke


class TvChecks(unittest.TestCase):
    def test_measurements_distinguish_missing_samples_from_recovery_and_use_the_active_player(self):
        log = ("VeluneHost: stage=CONNECTING\nVeluneHost: stage=PLAYING\n"
               "VeluneHost: firstFrameMs=1744\nVeluneWarm: firstFrameMs=8500")
        self.assertEqual(1744, tv_smoke.playback_summary(log))
        with self.assertRaisesRegex(RuntimeError, "Missing playback"):
            tv_smoke.playback_summary("VeluneMenu: keyToDrawMs=13")
        for extra in ("stage=CONNECTING", "stage=BUFFERING", "stage=RECOVERING", "firstFrameMs=8500"):
            with self.assertRaisesRegex(RuntimeError, "reloaded or stopped"):
                tv_smoke.playback_summary(log + "\nVeluneHost: " + extra)

    def test_measures_first_open_separately_and_handles_multiple_stats(self):
        log = """
        D VeluneMenu: open bindUs=3050
        D VeluneMenu: keyToDrawMs=20
        D VeluneMenu: travelMs=30 reveal90Ms=186
        D OtherMenu: open bindUs=99999
        D VeluneMenu: open bindUs=400
        D VeluneMenu: keyToDrawMs=10
        D VeluneMenu: travelMs=18 reveal90Ms=158
        D VeluneMenu: open bindUs=380
        D VeluneMenu: keyToDrawMs=11
        """
        stats = """Total frames rendered: 125
        Janky frames: 1 (0.80%)
        99th percentile: 44ms
        Total frames rendered: 700
        Janky frames: 0 (0%)
        99th percentile: 7ms"""
        memory = "TOTAL PSS: 137201    TOTAL RSS: 330000\n Views: 13   WebViews: 1"
        data = tv_smoke.measurements(log, memory, "", stats)
        self.assertEqual(3, data["opens"])
        self.assertEqual(3, data["draws"])
        self.assertEqual(3050, data["firstBindUs"])
        self.assertEqual(400, data["medianBindUs"])
        self.assertEqual(11, data["medianKeyToDrawMs"])
        self.assertEqual(2, data["reveals"])
        self.assertEqual(24, data["medianFirstTravelMs"])
        self.assertEqual(172, data["medianReveal90Ms"])
        self.assertEqual({"pssKiB": 137201, "views": 13, "webViews": 1}, data["before"])
        self.assertIsNone(data["after"]["views"])
        self.assertEqual((700, 0, 7), (data["frames"], data["janky"], data["p99Ms"]))

    def test_missing_metrics_are_not_counted_as_zero_latency(self):
        report = tv_smoke.measurements("", "WebViews: 1", "", "")
        self.assertIsNone(report["medianBindUs"])
        self.assertIsNone(report["medianKeyToDrawMs"])
        self.assertIsNone(report["medianFirstTravelMs"])
        self.assertIsNone(report["medianReveal90Ms"])
        self.assertIsNone(report["janky"])
        self.assertIsNone(report["before"]["views"])

    def test_input_is_restricted_to_the_debug_activity_and_menu_key(self):
        tv = tv_smoke.Television("test-device")
        self.assertEqual(["-s", "test-device"], tv.adb[-2:])
        with patch.object(tv, "shell") as command:
            for args in ((), (4,), (82, "82"), (82, 26)):
                with self.assertRaises(ValueError):
                    tv.keys(*args)
            command.assert_not_called()
            tv.keys(82, 82)
            line = command.call_args.args[0]
            self.assertIn(tv_smoke.COMPONENT, line)
            self.assertTrue(line.endswith("&& input keyevent 82 82"))

    def test_refuses_to_take_over_an_existing_dev_session(self):
        tv = tv_smoke.Television("test-device")
        with patch.object(tv, "shell", return_value="111") as command:
            with patch.object(tv, "foreground", return_value="other.app/.Video"):
                with self.assertRaisesRegex(RuntimeError, "only stops"):
                    tv.benchmark(2, 1)
            command.assert_called_once_with("pidof " + tv_smoke.PACKAGE + " || true")

    def test_does_not_drive_another_app_if_tv_switches_foreground(self):
        tv = tv_smoke.Television("test-device")
        with patch.object(tv, "shell", return_value="mCurrentFocus=Window{abcd u0 other.app/.Video}") as command:
            with self.assertRaisesRegex(RuntimeError, "lost focus"):
                tv.wait_for_player("1")
            self.assertEqual(1, command.call_count)
            self.assertNotIn("input keyevent", command.call_args.args[0])


class ReleaseChecks(unittest.TestCase):
    version = "1.0.0-beta.1"
    revision = "9a" * 20
    code = 9
    signature = ("Verified using v1 scheme (JAR signing): true\n"
                 "Verified using v2 scheme (APK Signature Scheme v2): true\n"
                 "Signer #1 certificate SHA-256 digest: " + release.CERTIFICATE + "\n")

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        root = patch.object(release, "ROOT", self.root)
        root.start()
        self.addCleanup(root.stop)
        for asset in release.ASSETS:
            source = self.root / "app/src/main" / asset
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(asset)
        for variant in ("release", "preview"):
            self.build(variant)
        self.out = self.root / "artifacts"
        self.badge = self.badging("release")
        self.apk = self.path("release") / "app-release.apk"

    def path(self, variant):
        return self.root / "app/build/outputs/apk" / variant

    def build(self, variant, code=None):
        target = self.path(variant)
        target.mkdir(parents=True, exist_ok=True)
        version = self.version + ("-preview" if variant == "preview" else "")
        filename = f"app-{variant}.apk"
        element = {"versionName": version, "versionCode": code or self.code, "outputFile": filename}
        (target / "output-metadata.json").write_text(json.dumps({"variantName": variant, "elements": [element]}))
        with ZipFile(target / filename, "w") as archive:
            archive.writestr("META-INF/version-control-info.textproto", f'revision: "{self.revision}"')
            for asset in sorted(release.ASSETS):
                archive.writestr(asset, asset)

    def badging(self, variant):
        preview = variant == "preview"
        package = release.APP + (".preview" if preview else "")
        label = "Velune 预览版" if preview else "Velune"
        name = self.version + ("-preview" if preview else "")
        return (f"package: name='{package}' versionCode='{self.code}' versionName='{name}' sdkVersion='23'\n"
                f"application-label:'{label}'\n"
                "uses-permission: name='android.permission.INTERNET'\n"
                "application: banner='res/drawable/tv_banner.xml'\n"
                "leanback-launchable-activity: name='example.MainActivity'\n")

    def verify(self, signature, badge):
        with patch.object(release, "output", side_effect=[signature, badge]):
            release.verify(self.apk, "release", self.version, self.code, self.revision)

    def test_uncommitted_source_inputs_cannot_be_staged(self):
        with patch.object(release, "output", return_value=" M app/src/main/assets/player.js\n"):
            with self.assertRaisesRegex(SystemExit, "Commit the application"):
                release.stage(self.out)
        self.assertFalse(self.out.exists())

    def test_previous_git_revision_is_rejected_even_with_a_valid_signature(self):
        with patch.object(release, "output", side_effect=[self.signature, self.badge]):
            with self.assertRaisesRegex(SystemExit, "Stale release APK"):
                release.verify(self.apk, "release", self.version, self.code, "ab" * 20)

    def test_rejects_unknown_signer_and_legacy_incompatible_builds(self):
        for signature in (self.signature.replace(release.CERTIFICATE, "deadbeef"),
                          self.signature.replace("true", "false", 1),
                          self.signature + "Signer #2 certificate SHA-256 digest: abc\n"):
            with self.assertRaises(SystemExit):
                self.verify(signature, self.badge)

    def test_rejects_debug_wrong_package_and_unexpected_permissions(self):
        for badge in (self.badge + "application-debuggable\n", self.badging("preview"),
                      self.badge + "uses-permission: name='android.permission.RECORD_AUDIO'\n",
                      self.badge.replace("leanback-launchable-activity", "launchable-activity")):
            with self.assertRaises(SystemExit):
                self.verify(self.signature, badge)

    def test_rejects_stale_assets_and_private_signing_files(self):
        player = self.root / "app/src/main/assets/player.js"
        player.write_text("newer")
        with self.assertRaisesRegex(SystemExit, "differs from source"):
            self.verify(self.signature, self.badge)
        player.write_text("assets/player.js")
        with ZipFile(self.apk, "a") as archive:
            archive.writestr("assets/test.jks", "invalid")
        with self.assertRaisesRegex(SystemExit, "signing material"):
            self.verify(self.signature, self.badge)

    def test_different_version_codes_do_not_create_a_partial_release(self):
        self.build("preview", self.code + 1)
        with self.assertRaisesRegex(SystemExit, "version mismatch"):
            release.stage(self.out)
        self.assertFalse(self.out.exists())

    def test_stages_two_verified_builds_with_reproducible_checksums(self):
        result = ["", self.revision, self.signature, self.badge, self.signature, self.badging("preview")]
        with patch.object(release, "output", side_effect=result), contextlib.redirect_stdout(io.StringIO()):
            folder = release.stage(self.out)
        lines = (folder / "SHA256SUMS").read_text().splitlines()
        self.assertEqual(2, len(lines))
        for line, suffix in zip(lines, ("", "-preview")):
            digest, name = line.split("  ")
            self.assertEqual(f"Velune-{self.version}{suffix}.apk", name)
            self.assertEqual(digest, hashlib.sha256((folder / name).read_bytes()).hexdigest())

    def test_release_only_needs_no_preview_and_checks_the_single_apk(self):
        self.version, self.code = "1.0.0", 10
        self.build("release")
        (self.path("preview") / "output-metadata.json").unlink()
        result = ["", self.revision, self.signature, self.badging("release")]
        with patch.object(release, "output", side_effect=result), contextlib.redirect_stdout(io.StringIO()):
            folder = release.stage(self.out, release_only=True)
        self.assertEqual({"Velune-1.0.0.apk", "SHA256SUMS"}, {p.name for p in folder.iterdir()})
        digest = hashlib.sha256(self.apk.read_bytes()).hexdigest()
        self.assertEqual(digest + "  Velune-1.0.0.apk\n", (folder / "SHA256SUMS").read_text())

    @patch.object(release, "source_revision", return_value=revision)
    def test_release_only_preserves_and_rejects_stale_preview_artifacts(self, _revision):
        stale = self.out / self.version / "old-preview.apk"
        stale.parent.mkdir(parents=True)
        stale.write_text("preview")
        with self.assertRaisesRegex(SystemExit, "clean output directory"):
            release.stage(self.out, release_only=True)
        self.assertEqual("preview", stale.read_text())

    @patch.object(release, "source_revision", return_value=revision)
    def test_broken_preview_leaves_an_existing_release_untouched(self, _revision):
        existing = self.out / self.version / f"Velune-{self.version}.apk"
        existing.parent.mkdir(parents=True)
        existing.write_text("previous version")
        with patch.object(release, "verify", side_effect=[None, SystemExit("bad preview")]):
            with self.assertRaisesRegex(SystemExit, "bad preview"):
                release.stage(self.out)
        self.assertEqual("previous version", existing.read_text())
        self.assertEqual([existing], list(existing.parent.iterdir()))


if __name__ == "__main__":
    unittest.main()
