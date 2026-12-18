#!/usr/bin/env python3
"""Drive Qwen4Chat on an emulator and check that a reply is really stored.

Steps: accept the privacy notice, type a short message, press send, then poll
the app's SQLite database until an assistant message appears (or time out).
Every step leaves a screenshot behind for the run artifacts.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.tefaalexandria.qunlimited"
ACT = "com.tefaalexandria.qwenchat.MainActivity"
OUT = os.environ.get("OUT_DIR", "artifacts")
WAIT_SECONDS = int(os.environ.get("WAIT_SECONDS", "240"))

os.makedirs(OUT, exist_ok=True)


def sh(*args, **kw):
    return subprocess.run(args, capture_output=True, text=True, **kw)


def adb(*args):
    return sh("adb", *args)


def shot(name):
    path = os.path.join(OUT, name)
    with open(path, "wb") as fh:
        fh.write(subprocess.run(["adb", "exec-out", "screencap", "-p"],
                                capture_output=True).stdout)
    print("screenshot", path, flush=True)


def dump():
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("shell", "cat", "/sdcard/ui.xml").stdout
        start = xml.find("<")
        if start >= 0:
            try:
                return ET.fromstring(xml[start:])
            except Exception:
                pass
        time.sleep(1)
    return None


def find(root, text=None, desc=None):
    if root is None:
        return None
    for node in root.iter("node"):
        if text is not None and node.get("text") == text:
            return node
        if desc is not None and node.get("content-desc") == desc:
            return node
    return None


def center(node):
    b = re.findall(r"\d+", node.get("bounds", ""))
    if len(b) != 4:
        return None
    x1, y1, x2, y2 = map(int, b)
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap(node):
    pt = center(node)
    if not pt:
        return False
    adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
    return True


def screen_size():
    out = adb("shell", "wm", "size").stdout
    m = re.search(r"(\d+)x(\d+)", out)
    return (int(m.group(1)), int(m.group(2))) if m else (320, 640)


def tap_text(text, tries=20, fallback_y=None):
    for _ in range(tries):
        node = find(dump(), text=text)
        if node and tap(node):
            return True
        time.sleep(1)
    if fallback_y is not None:
        w, h = screen_size()
        adb("shell", "input", "tap", str(w // 2), str(int(h * fallback_y)))
        return True
    return False


def edit_field(root):
    if root is None:
        return None
    for node in root.iter("node"):
        if node.get("class", "").endswith("EditText"):
            return node
    return None


def messages():
    """Rows of (role, text) from the app database, newest last."""
    adb("shell", "run-as", PKG, "cp", "databases/qwenchat.db", "/sdcard/q.db")
    adb("shell", "run-as", PKG, "cp", "databases/qwenchat.db-wal", "/sdcard/q.db-wal")
    raw = subprocess.run(["adb", "exec-out", "cat", "/sdcard/q.db"],
                         capture_output=True).stdout
    wal = subprocess.run(["adb", "exec-out", "cat", "/sdcard/q.db-wal"],
                         capture_output=True).stdout
    if not raw:
        return []
    import sqlite3
    import tempfile
    with tempfile.TemporaryDirectory() as tmp:
        db = os.path.join(tmp, "q.db")
        with open(db, "wb") as fh:
            fh.write(raw)
        if wal:
            with open(db + "-wal", "wb") as fh:
                fh.write(wal)
        try:
            con = sqlite3.connect(db)
            rows = con.execute("SELECT role, text FROM messages ORDER BY id").fetchall()
            con.close()
            return rows
        except Exception as exc:
            print("db read failed:", exc, flush=True)
            return []


def main():
    adb("install", "-r", os.environ["APK"])
    adb("shell", "pm", "clear", PKG)
    # Skip the system notification prompt so it cannot cover our own screen.
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-n", f"{PKG}/{ACT}")
    time.sleep(6)
    shot("01_privacy.png")
    # If any system dialog slipped through, dismiss it.
    for label in ("Allow", "While using the app", "OK"):
        node = find(dump(), text=label)
        if node:
            tap(node)
            time.sleep(2)
            break

    if not tap_text("موافق", fallback_y=0.84):
        print("FAIL: could not find the privacy accept button", flush=True)
        shot("02_no_accept.png")
        root = dump()
        if root is not None:
            with open(os.path.join(OUT, "02_dump.xml"), "w", encoding="utf-8") as fh:
                fh.write(ET.tostring(root, encoding="unicode"))
        return 1
    time.sleep(3)
    shot("02_chat.png")
    if find(dump(), text="سياسة الخصوصية"):
        w, h = screen_size()
        adb("shell", "input", "tap", str(w // 2), str(int(h * 0.84)))
        time.sleep(3)
        shot("02b_chat_retry.png")

    root = dump()
    field = edit_field(root)
    if not field:
        # Compose does not always expose the text field as an EditText; tap
        # the input pill by position instead (it sits just above the nav bar).
        w, h = screen_size()
        adb("shell", "input", "tap", str(w // 2), str(int(h * 0.93)))
    else:
        tap(field)
    time.sleep(1)
    adb("shell", "input", "text", "hello")
    time.sleep(1)
    # Hide the keyboard first so the input row drops back to the bottom.
    adb("shell", "input", "keyevent", "4")
    time.sleep(1)
    root = dump()
    send = find(root, desc="إرسال")
    if send and tap(send):
        print("send tapped by description", flush=True)
    else:
        w, h = screen_size()
        adb("shell", "input", "tap", str(int(w * 0.11)), str(int(h * 0.92)))
        print("WARN: send button tapped by position", flush=True)
    time.sleep(2)
    shot("03_sent.png")

    started = time.time()
    seen = []
    while time.time() - started < WAIT_SECONDS:
        rows = messages()
        seen = rows
        assistant = [r for r in rows if r[0] == "assistant" and r[1].strip()]
        errors = [r for r in rows if r[0] == "error"]
        if assistant:
            print("PASS: reply stored:", assistant[-1][1][:200], flush=True)
            shot("05_reply.png")
            adb("logcat", "-d", "-s", "AndroidRuntime:E")
            return 0
        if errors:
            print("FAIL: app reported an error:", errors[-1][1][:300], flush=True)
            shot("05_error.png")
            adb("logcat", "-d", "-s", "AndroidRuntime:E")
            return 1
        time.sleep(5)
    print("TIMEOUT after %ss; rows=%r" % (WAIT_SECONDS, seen[-3:]), flush=True)
    shot("05_timeout.png")
    adb("logcat", "-d", "-s", "AndroidRuntime:E")
    return 1


if __name__ == "__main__":
    sys.exit(main())
