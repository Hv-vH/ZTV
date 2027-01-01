#!/usr/bin/env python3
"""Exercise the installed Velune debug build on one explicit TV. Does not install or unlock it."""

import argparse
import json
import os
from pathlib import Path
import re
import shutil
from statistics import median
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "com.example.cztvtv.dev"
COMPONENT = PACKAGE + "/com.example.cztvtv.MainActivity"
MENU = 82


def memory(data):
    def last(pattern):
        values = re.findall(pattern, data)
        return int(values[-1]) if values else None

    return {"pssKiB": last(r"TOTAL PSS:\s*(\d+)"),
            "views": last(r"\bViews:\s*(\d+)"),
            "webViews": last(r"\bWebViews:\s*(\d+)")}


def measurements(log, before, after, gfx):
    def numbers(pattern, data):
        return [int(x) for x in re.findall(pattern, data)]

    def last(pattern, data):
        values = numbers(pattern, data)
        return values[-1] if values else None

    bind = numbers(r"VeluneMenu:\s+open bindUs=(\d+)", log)
    draw = numbers(r"VeluneMenu:\s+keyToDrawMs=(\d+)", log)
    return {
        "firstBindUs": bind[0] if bind else None,
        "opens": len(bind), "draws": len(draw),
        "medianBindUs": median(bind) if bind else None,
        "medianKeyToDrawMs": median(draw) if draw else None,
        "before": memory(before), "after": memory(after),
        "frames": last(r"Total frames rendered:\s*(\d+)", gfx),
        "janky": last(r"Janky frames:\s*(\d+)", gfx),
        "p99Ms": last(r"99th percentile:\s*(\d+)ms", gfx),
    }


class Television:
    def __init__(self, serial):
        sdk = Path(os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT") or ROOT / ".toolchain/android-sdk")
        self.adb = [shutil.which("adb") or str(sdk / "platform-tools/adb"), "-s", serial]

    def call(self, *args, timeout=20):
        return subprocess.check_output(self.adb + list(args), text=True, errors="replace",
                                       timeout=timeout).strip()

    def shell(self, command):
        return self.call("shell", command)

    def foreground(self):
        # Do not log the name, media or private extras of the previous application.
        info = self.shell("dumpsys window | grep 'mCurrentFocus=Window' || true")
        match = re.search(r"\bu\d+ ([\w.]+/[\w.$]+)", info)
        return match.group(1) if match else None

    def keys(self, *keycodes):
        if not keycodes or not all(isinstance(key, int) and key == MENU for key in keycodes):
            raise ValueError("Only the menu button is used in this benchmark")
        command = " ".join(map(str, keycodes))
        self.shell("dumpsys window | grep mCurrentFocus | grep -Fq '" + COMPONENT
                   + "' && input keyevent " + command)

    def wait_for_player(self, pid):
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            if self.foreground() != COMPONENT:
                raise RuntimeError("Velune lost focus. No more keys will be sent.")
            log = self.shell(f"logcat -d --pid={pid} -s VelunePlayer:D AndroidRuntime:E")
            stages = re.findall(r"VelunePlayer:\s+stage=(\w+)", log)
            if "FATAL EXCEPTION" in log or stages and stages[-1] in {"FAILED", "RESTRICTED", "BLOCKED"}:
                raise RuntimeError("No playable channel. Select a working channel in the debug app first.")
            if stages and stages[-1] == "PLAYING":
                return
            time.sleep(.35)
        raise RuntimeError("Timed out before playback. Is the debug build current?")

    def benchmark(self, pairs, bursts):
        previous = self.foreground()
        if not previous or previous.startswith(PACKAGE + "/"):
            raise RuntimeError("Start with another app in the foreground and the TV unlocked.")
        if self.shell("pidof " + PACKAGE + " || true"):
            raise RuntimeError("Exit the dev app first. This script only stops a process it launched.")
        pid = None
        try:
            start = self.shell("am start -W -n " + COMPONENT)
            pid = self.shell("pidof " + PACKAGE)
            if not pid.isdigit():
                raise RuntimeError("No unique process for the debug build.")
            with tempfile.TemporaryFile() as stream:
                collector = subprocess.Popen(self.adb + ["logcat", "--pid=" + pid, "-s",
                                             "VeluneMenu:D", "VelunePlayer:D", "AndroidRuntime:E"], stdout=stream)
                try:
                    self.wait_for_player(pid)
                    time.sleep(1)
                    before = self.shell("dumpsys meminfo " + PACKAGE)
                    self.shell("dumpsys gfxinfo " + PACKAGE + " reset")
                    for i in range(pairs):
                        self.keys(MENU)
                        time.sleep(.7 if i == 0 else .22)
                        self.keys(MENU)
                        time.sleep(.22)
                    after = self.shell("dumpsys meminfo " + PACKAGE)
                    gfx = self.shell("dumpsys gfxinfo " + PACKAGE)
                    for _ in range(bursts):
                        self.keys(*([MENU] * 20))
                        time.sleep(.15)
                    self.keys(MENU)
                    time.sleep(.5)
                    self.keys(MENU)
                    time.sleep(.3)
                    if self.foreground() != COMPONENT or self.shell("pidof " + PACKAGE) != pid:
                        raise RuntimeError("The original debug activity did not survive the menu stress test.")
                    after_stress = self.shell("dumpsys meminfo " + PACKAGE)
                finally:
                    collector.terminate()
                    collector.wait(timeout=5)
                stream.seek(0)
                logged = stream.read().decode("utf-8", errors="replace")
                if "FATAL EXCEPTION" in logged:
                    raise RuntimeError("Crash during menu test")
                first_frames = re.findall(r"VelunePlayer:\s+firstFrameMs=(\d+)", logged)
                stages = re.findall(r"VelunePlayer:\s+stage=(\w+)", logged)
                if len(first_frames) != 1 or not stages or stages[-1] != "PLAYING":
                    raise RuntimeError("Player reloaded or stopped during the menu test.")
                lines = logged.splitlines()
                # Keep rapid events out of the normal menu latency sample.
                opens = [i for i, line in enumerate(lines) if "open bindUs=" in line]
                if len(opens) != pairs + 10 * bursts + 1:
                    raise RuntimeError(f"Unexpected menu count ({len(opens)}). Check the debug log.")
                if not any("keyToDrawMs=" in line for line in lines[opens[-1]:]):
                    raise RuntimeError("Final menu did not draw")
                result = measurements("\n".join(lines[:opens[pairs]]), before, after, gfx)
                result["firstFrameMs"] = int(first_frames[0])
                result["afterStress"] = memory(after_stress)
                result["rapidPairs"] = bursts * 10
                launch = re.search(r"TotalTime:\s*(\d+)", start)
                result["activityLaunchMs"] = int(launch.group(1)) if launch else None
                if result["draws"] != pairs:
                    raise RuntimeError("A normal menu open did not draw in time")
        finally:
            if pid and pid.isdigit() and self.shell("pidof " + PACKAGE + " || true") == pid:
                self.shell("am force-stop " + PACKAGE)
            time.sleep(1)
        result["originalForegroundRestored"] = self.foreground() == previous
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Explicit serial from adb devices")
    parser.add_argument("--pairs", type=int, default=19, help="1 to 50 ordinary menu open/close cycles")
    parser.add_argument("--bursts", type=int, default=0, help="0 to 10 bursts of ten rapid cycles")
    args = parser.parse_args()
    if not 1 <= args.pairs <= 50 or not 0 <= args.bursts <= 10:
        parser.error("Use 1–50 pairs and 0–10 bursts")
    report = Television(args.serial).benchmark(args.pairs, args.bursts)
    print(json.dumps(report, indent=2))
    if not report["originalForegroundRestored"]:
        raise SystemExit("The previous activity changed. Left the current foreground untouched.")


if __name__ == "__main__":
    main()
