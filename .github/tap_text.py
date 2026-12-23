#!/usr/bin/env python3
"""Tap the first UI node whose text contains the argument.

Used by smoke.sh to drive the line/quality selectors on the emulator
without hard-coded coordinates (chip/menu positions move with the
quality labels). Exit 1 when no such node is on screen.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def dump():
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"],
                   check=False, capture_output=True)
    subprocess.run(["adb", "pull", "/sdcard/ui.xml", "/tmp/ui.xml"],
                   check=False, capture_output=True)
    try:
        return ET.parse("/tmp/ui.xml").getroot()
    except Exception:
        return None


def main():
    needle = sys.argv[1]
    exact = len(sys.argv) > 2 and sys.argv[2] == "exact"
    # Optional try count: the player control bar auto-hides 4s
    # after waking, and one uiautomator dump+pull can take 1-3s
    # on the emulator, so callers racing that window pass 1 and
    # retry the whole wake+tap sequence themselves instead of
    # burning the window inside this loop (v0.9.96 manual line
    # switch / quality keep-line WARN root cause: wake, sleep 2,
    # slow dump, tap landed after the bar had hidden again).
    tries = int(sys.argv[3]) if len(sys.argv) > 3 else 3
    for _ in range(tries):
        root = dump()
        if root is not None:
            for node in root.iter("node"):
                text = node.get("text", "")
                if (text == needle if exact else needle in text):
                    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",
                                 node.get("bounds", ""))
                    if m:
                        x = (int(m.group(1)) + int(m.group(3))) // 2
                        y = (int(m.group(2)) + int(m.group(4))) // 2
                        print(f"tap '{text}' at {x},{y}")
                        subprocess.run(["adb", "shell", "input", "tap",
                                        str(x), str(y)], check=False)
                        return 0
        time.sleep(1)
    # Keep the last hierarchy for diagnosis: which window was
    # dumped (popup vs activity) decides the next fix, and the
    # WARN line alone never could.
    try:
        import os, shutil
        os.makedirs("evidence", exist_ok=True)
        safe = re.sub(r"[^0-9A-Za-z]+", "_", needle).strip("_") or "node"
        shutil.copy("/tmp/ui.xml", f"evidence/tap-fail-{safe}.xml")
    except Exception:
        pass
    # TAP_QUIET=1: expected-miss probe (auto-hidden controls);
    # the caller retries after waking and warns on real failure.
    import os
    if os.environ.get("TAP_QUIET") != "1":
        print(f"WARN tap_text not found: {needle}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
