"""type.py "text" [seed]: taps the text on the keyboard shown by the emulator, with some noise.

Lower-case letters, apostrophe, space, comma and period only. Coordinates are those of the
Pixel_4a AVD (1080x2340), AZERTY, number row and emoji key shown (the defaults).
"""
import os
import random
import subprocess
import sys

ROWS = {1680: "azertyuiop", 1827: "qsdfghjklm"}
POS = {k: (59 + i * 107, y) for y, keys in ROWS.items() for i, k in enumerate(keys)}
POS.update({k: (219 + i * 107, 1975) for i, k in enumerate("wxcvbn'")})
POS.update({" ": (593, 2122), ",": (281, 2122), ".": (860, 2122)})

random.seed(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
taps = []
for ch in sys.argv[1]:
    x, y = POS[ch]
    taps.append(f"input tap {x + random.randint(-18, 18)} {y + random.randint(-18, 18)}")
sdk = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Android/Sdk"))
subprocess.run([f"{sdk}/platform-tools/adb", "shell", " ; ".join(taps)], check=True)
