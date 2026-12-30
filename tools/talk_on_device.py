"""Makes the recording for ConversationTest from single clips, and puts it on the device.

    python tools/talk_on_device.py <adb> <serial> <pause in seconds> 0:german.wav 1:farsi.wav ...

The number is who speaks: 0 the first language of the app, 1 the second. Clips are 16 kHz mono WAV, float32 or 16-bit.
"""

import array
import os
import struct
import subprocess
import sys
import tempfile

RATE = 16_000


def samples(path):
    data = open(path, "rb").read()
    at, kind = 12, None
    while at + 8 <= len(data):
        name, size = data[at : at + 4], struct.unpack("<I", data[at + 4 : at + 8])[0]
        body = data[at + 8 : at + 8 + size]
        if name == b"fmt ":
            kind, channels, rate = struct.unpack("<HHI", body[:8])
            if (channels, rate) != (1, RATE):
                sys.exit(f"{path}: not 16 kHz mono")
            bits = struct.unpack("<H", body[14:16])[0]
        elif name == b"data":
            if bits == 16:
                return array.array("h", body)
            return array.array("h", (int(max(-1.0, min(1.0, s)) * 32767) for s in array.array("f", body)))
        at += 8 + size + size % 2
    sys.exit(f"{path}: no sound in it")


def main():
    adb, serial, pause, *clips = sys.argv[1:]
    silence = array.array("h", [0]) * int(float(pause) * RATE)
    sound, speakers = array.array("h", silence), ""
    for clip in clips:
        who, path = clip.split(":", 1)
        sound += samples(path) + silence
        speakers += who
    with tempfile.TemporaryDirectory() as folder:
        for name, content in (("conversation.pcm", sound.tobytes()), ("conversation.txt", speakers.encode())):
            path = os.path.join(folder, name)
            open(path, "wb").write(content)
            subprocess.run([adb, "-s", serial, "push", path, f"/data/local/tmp/{name}"], check=True)
            subprocess.run([adb, "-s", serial, "shell", "chmod", "644", f"/data/local/tmp/{name}"], check=True)
    print(f"{len(sound) / RATE:.0f} s, speakers {speakers}")


main()
