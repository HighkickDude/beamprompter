"""Exercise a fresh install with a synthetic front camera on a disposable Android emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

import imageio_ffmpeg


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30).strip()


def tap(label):
    for _ in range(10):
        dump = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        if "</hierarchy>" in dump:
            root = ET.fromstring(dump[:dump.index("</hierarchy>") + len("</hierarchy>")])
            # The first immersive activity on a new Android device gets a system tutorial.
            tutorial = any(n.get("text") == "Viewing full screen" for n in root.iter("node"))
            target = "GOT IT" if tutorial else label
            for node in root.iter("node"):
                if target in (node.get("text"), node.get("content-desc")) and node.get("enabled") == "true":
                    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                    print("Tap", target, flush=True)
                    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                    if tutorial:
                        break
                    return
        time.sleep(1)
    raise RuntimeError(f"Missing control {label}: {dump}")


def record():
    adb("install", "-g", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "am", "start", "-W", "-n", "com.beamprompter/.MainActivity")
    tap("Prompt")
    tap("Record yourself")
    time.sleep(4)  # allow the virtual front camera to warm up
    tap("Record")
    time.sleep(10)  # countdown plus time to collect multiple seconds of video
    tap("Stop")
    for _ in range(30):
        paths = adb("shell", "ls /sdcard/Movies/BeamPrompter/*.mp4 2>/dev/null || true")
        if paths:
            break
        time.sleep(1)
    assert paths, "No gallery video was published"
    adb("pull", paths.splitlines()[0], "take.mp4")
    result = subprocess.run([
        imageio_ffmpeg.get_ffmpeg_exe(), "-hide_banner", "-xerror", "-i", "take.mp4",
        "-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-"
    ], capture_output=True, text=True)
    print(result.stderr)
    result.check_returncode()
    assert "Audio: aac" in result.stderr
    match = re.search(r"Duration: 00:00:([0-9.]+)", result.stderr)
    assert match and float(match[1]) >= 3, "Recording ended too soon"


if __name__ == "__main__":
    try:
        record()
    except Exception:
        print(adb("logcat", "-d", "-t", "120", "CameraX:D", "Recorder:D", "AndroidRuntime:E", "*:S"))
        raise
