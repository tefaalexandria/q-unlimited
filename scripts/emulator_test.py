#!/usr/bin/env python3
"""Drive Q unlimited on an emulator: chat, model comparison, and About.

Steps: accept the privacy notice, send one message and wait for the reply,
then open the comparison screen, ask one question of every chosen model at
once, collapse one card, and finally open About. Every step leaves a
screenshot behind for the run artifacts.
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
COMPARE_WAIT = int(os.environ.get("COMPARE_WAIT", "240"))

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


def texts(root):
    if root is None:
        return []
    return [n.get("text") for n in root.iter("node") if n.get("text")]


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


def open_drawer(tries=4):
    """Open the navigation drawer, whatever the icon is exposed as."""
    node = find(dump(), desc="المحادثات")
    if node and tap(node):
        time.sleep(2)
        if find(dump(), text="محادثة جديدة"):
            return True
    w, h = screen_size()
    for i in range(tries):
        adb("shell", "input", "tap", str(int(w * 0.08)),
            str(int(h * (0.09 + 0.02 * i))))
        time.sleep(2)
        if find(dump(), text="محادثة جديدة"):
            return True
    return False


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


def chat_step():
    """One ordinary message, to prove the chosen model still answers."""
    root = dump()
    field = edit_field(root)
    if not field:
        w, h = screen_size()
        adb("shell", "input", "tap", str(w // 2), str(int(h * 0.93)))
    else:
        tap(field)
    time.sleep(1)
    adb("shell", "input", "text", "hello")
    time.sleep(1)
    adb("shell", "input", "keyevent", "4")
    time.sleep(1)
    send = find(dump(), desc="إرسال")
    if send and tap(send):
        print("send tapped by description", flush=True)
    else:
        w, h = screen_size()
        adb("shell", "input", "tap", str(int(w * 0.11)), str(int(h * 0.92)))
        print("WARN: send button tapped by position", flush=True)
    time.sleep(2)
    shot("03_sent.png")

    # The reply is finished when the regenerate action appears under the last
    # message and the waiting line is gone.
    started = time.time()
    last = []
    while time.time() - started < WAIT_SECONDS:
        found = texts(dump())
        last = found
        if "إعادة توليد" in found and not any(t and t.startswith("بيفكر") for t in found):
            print("PASS chat: reply on screen", flush=True)
            shot("05_reply.png")
            return 0
        if any("حصل خطأ" in (t or "") or "مش قادر" in (t or "") for t in found):
            print("FAIL chat: the app showed an error", flush=True)
            shot("05_error.png")
            return 1
        time.sleep(5)
    print("TIMEOUT chat after %ss; last screen=%r" % (WAIT_SECONDS, last[-8:]), flush=True)
    shot("05_timeout.png")
    return 1


def compare_step():
    """Ask one question of every chosen model and keep the screenshots."""
    open_drawer()
    shot("10_drawer.png")
    if not tap_text("مقارنة النماذج", tries=10):
        print("FAIL compare: no comparison row in the drawer", flush=True)
        shot("11_no_compare_row.png")
        return 1
    time.sleep(2)
    shot("11_compare_empty.png")

    if not tap_text("اكتب جملة قصيرة عن البحر", tries=10):
        print("FAIL compare: no suggestion chip", flush=True)
        shot("12_no_chip.png")
        return 1
    time.sleep(1)
    if not tap_text("قارن", tries=10):
        print("FAIL compare: no compare button", flush=True)
        shot("12_no_button.png")
        return 1
    print("compare started", flush=True)
    time.sleep(4)
    shot("13_compare_running.png")

    started = time.time()
    done = 0
    while time.time() - started < COMPARE_WAIT:
        found = texts(dump())
        done = sum(1 for t in found if t == "خلص")
        failed = sum(1 for t in found if t == "مش رد")
        if done + failed >= 2:
            print("compare: %d finished, %d failed" % (done, failed), flush=True)
            break
        time.sleep(5)
    time.sleep(3)
    shot("14_compare_answers.png")
    if done == 0:
        print("FAIL compare: no model answered", flush=True)
        return 1

    # Collapse the first card, then open it again.
    header = None
    for name in ("Qwen4 35B A3B", "Qwen4 35B A3B — نسخة GGUF", "Gemma 4 E4B"):
        header = find(dump(), text=name)
        if header:
            break
    if header:
        tap(header)
        time.sleep(2)
        shot("15_compare_collapsed.png")
        tap(find(dump(), text=name) or header)
        time.sleep(2)
        shot("16_compare_reopened.png")
    else:
        print("WARN compare: no card header found to collapse", flush=True)
    return 0


def about_step():
    open_drawer()
    if not tap_text("عن التطبيق", tries=10):
        print("WARN about: row not found", flush=True)
        return 1
    time.sleep(2)
    shot("20_about.png")
    if tap_text("ابحث عن تحديث", tries=8):
        time.sleep(6)
        shot("21_about_check.png")
    return 0


def main():
    adb("install", "-r", os.environ["APK"])
    adb("shell", "pm", "clear", PKG)
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-n", f"{PKG}/{ACT}")
    time.sleep(6)
    shot("01_privacy.png")
    for label in ("Allow", "While using the app", "OK"):
        node = find(dump(), text=label)
        if node:
            tap(node)
            time.sleep(2)
            break

    if not tap_text("موافق", fallback_y=0.84):
        print("FAIL: could not find the privacy accept button", flush=True)
        shot("02_no_accept.png")
        return 1
    time.sleep(3)
    shot("02_chat.png")

    chat_result = chat_step()
    compare_result = compare_step()
    about_step()
    adb("logcat", "-d", "-s", "AndroidRuntime:E")
    return 0 if chat_result == 0 and compare_result == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
