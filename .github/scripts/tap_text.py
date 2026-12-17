"""Taps the first on-screen element whose text or description contains the given words. Usage: tap_text.py "Text"."""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

want = sys.argv[1].lower()
subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True, text=True).stdout
for node in ET.fromstring(xml).iter("node"):
    label = (node.get("text") or "") + " " + (node.get("content-desc") or "")
    if want in label.lower():
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
        print("tapped", label.strip())
        sys.exit(0)
print("not found:", want)
