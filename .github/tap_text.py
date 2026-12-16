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
    for _ in range(3):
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
        time.sleep(2)
    print(f"WARN tap_text not found: {needle}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
