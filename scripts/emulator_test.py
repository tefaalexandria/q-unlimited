#!/usr/bin/env python3
"""Drive Q unlimited on an emulator: chat, model comparison, and About.

Compose exposes its text to uiautomator, but the node that carries the text
sometimes has no bounds of its own, so every tap climbs to the nearest
ancestor that does. Steps: accept the privacy notice, send one message, open
the comparison screen and ask every chosen model at once, collapse one card,
then open About. Each step leaves a screenshot in the run artifacts.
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
WAIT_SECONDS = int(os.environ.get("WAIT_SECONDS", "180"))
COMPARE_WAIT = int(os.environ.get("COMPARE_WAIT", "220"))

os.makedirs(OUT, exist_ok=True)


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True, text=True)


def shot(name):
    path = os.path.join(OUT, name)
    with open(path, "wb") as fh:
        fh.write(subprocess.run(["adb", "exec-out", "screencap", "-p"],
                                capture_output=True).stdout)
    print("screenshot", path, flush=True)


def dump():
    """Parsed UI tree plus a child -> parent map."""
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("shell", "cat", "/sdcard/ui.xml").stdout
        start = xml.find("<")
        if start < 0:
            time.sleep(1)
            continue
        try:
            root = ET.fromstring(xml[start:])
        except Exception:
            time.sleep(1)
            continue
        parents = {}
        for parent in root.iter():
            for child in parent:
                parents[id(child)] = parent
        return root, parents
    return None, {}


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


def center(node, parents):
    n = node
    while n is not None:
        b = re.findall(r"\d+", n.get("bounds", ""))
        if len(b) == 4:
            x1, y1, x2, y2 = map(int, b)
            if x2 > x1 and y2 > y1:
                return (x1 + x2) // 2, (y1 + y2) // 2
        n = parents.get(id(n))
    return None


def screen_size():
    out = adb("shell", "wm", "size").stdout
    m = re.search(r"(\d+)x(\d+)", out)
    return (int(m.group(1)), int(m.group(2))) if m else (720, 1600)


def tap_xy(fx, fy):
    w, h = screen_size()
    adb("shell", "input", "tap", str(int(w * fx)), str(int(h * fy)))
    time.sleep(1)


def tap_text(text, tries=12):
    for _ in range(tries):
        root, parents = dump()
        node = find(root, text=text)
        if node is not None:
            pt = center(node, parents)
            if pt:
                adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
                time.sleep(1)
                return True
        time.sleep(1)
    return False


def app_focused():
    out = adb("shell", "dumpsys", "window", "displays").stdout
    for line in out.splitlines():
        if "mCurrentFocus" in line:
            return PKG in line
    return False


def ensure_app():
    if not app_focused():
        adb("shell", "am", "start", "-n", f"{PKG}/{ACT}")
        time.sleep(5)
        return False
    return True


def open_drawer():
    ensure_app()
    root, parents = dump()
    node = find(root, desc="المحادثات")
    if node is not None:
        pt = center(node, parents)
        if pt:
            adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
            time.sleep(2)
            if find(dump()[0], text="محادثة جديدة") is not None:
                return True
    for i in range(4):
        tap_xy(0.08, 0.09 + 0.02 * i)
        time.sleep(1)
        if find(dump()[0], text="محادثة جديدة") is not None:
            return True
    return False


def accept_privacy():
    if tap_text("موافق", tries=6):
        time.sleep(3)
        if find(dump()[0], text="موافق") is None:
            return True
    # Fallback: the button sits just above the bottom of the card.
    tap_xy(0.5, 0.705)
    time.sleep(3)
    return find(dump()[0], text="موافق") is None


def chat_step():
    """One ordinary message, to prove the chosen model still answers."""
    if not ensure_app():
        return 1
    root, parents = dump()
    field = None
    for node in root.iter("node"):
        if node.get("class", "").endswith("EditText"):
            field = node
            break
    pt = center(field, parents) if field is not None else None
    if pt:
        adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
    else:
        tap_xy(0.5, 0.93)
    time.sleep(1)
    # Ask for formatting on purpose: the reply must show real bold/italic, not the ** markers.
    adb("shell", "input", "text", "say%s**bold**%sand%s_italic_%splease")
    time.sleep(1)
    adb("shell", "input", "keyevent", "4")  # hide the keyboard
    time.sleep(2)

    sent = False
    for desc in ("إرسال",):
        root, parents = dump()
        node = find(root, desc=desc)
        if node is not None:
            pt = center(node, parents)
            if pt:
                adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
                sent = True
                break
    if not sent:
        tap_xy(0.115, 0.93)
        print("WARN: send tapped by position", flush=True)
    time.sleep(3)
    shot("03_sent.png")

    started = time.time()
    last = []
    while time.time() - started < WAIT_SECONDS:
        ensure_app()
        root, _ = dump()
        found = texts(root)
        last = found
        if "إعادة توليد" in found and not any(t and t.startswith("بيفكر") for t in found):
            print("PASS chat: reply on screen", flush=True)
            shot("05_reply.png")
            return 0
        if any("حصل خطأ" in (t or "") for t in found):
            print("FAIL chat: the app showed an error", flush=True)
            shot("05_error.png")
            return 1
        time.sleep(5)
    print("TIMEOUT chat after %ss; screen=%r" % (WAIT_SECONDS, last[-10:]), flush=True)
    shot("05_timeout.png")
    return 1


def compare_step():
    """Ask one question of every chosen model and keep the screenshots."""
    if not open_drawer():
        print("FAIL compare: the drawer did not open", flush=True)
        shot("10_no_drawer.png")
        return 1
    shot("10_drawer.png")
    if not tap_text("مقارنة النماذج", tries=8):
        print("FAIL compare: no comparison row in the drawer", flush=True)
        shot("11_no_compare_row.png")
        return 1
    time.sleep(2)
    shot("11_compare_empty.png")

    # Pick the two models that failed for him: DeepSeek V4.1 Flash and the GGUF build.
    if tap_text("تعديل", tries=6):
        time.sleep(2)
        shot("11b_picker.png")
        for label in ("Gemma 4 E4B", "Qwen4 35B A3B", "DeepSeek V4.1 Flash", "Qwen4 35B A3B — نسخة GGUF"):
            if tap_text(label, tries=4):
                print("picker toggled: " + label, flush=True)
        shot("11c_picked.png")
        if not tap_text("تم", tries=6):
            print("FAIL compare: could not confirm the model picker", flush=True)
        time.sleep(2)
        shot("11d_chips.png")

    if not tap_text("اكتب جملة قصيرة عن البحر", tries=8):
        print("FAIL compare: no suggestion chip", flush=True)
        shot("12_no_chip.png")
        return 1
    if not tap_text("قارن", tries=8):
        print("FAIL compare: no compare button", flush=True)
        shot("12_no_button.png")
        return 1
    print("compare started", flush=True)
    time.sleep(4)
    shot("13_compare_running.png")

    started = time.time()
    done = 0
    while time.time() - started < COMPARE_WAIT:
        root, _ = dump()
        found = texts(root)
        done = sum(1 for t in found if t == "خلص")
        failed = sum(1 for t in found if t == "مش رد")
        if done + failed >= 2:
            print("compare: %d finished, %d failed" % (done, failed), flush=True)
            break
        time.sleep(5)
    time.sleep(2)
    shot("14_compare_answers.png")
    if done == 0:
        print("FAIL compare: no model answered", flush=True)
        return 1

    # The status line sits in the card header, so tapping it collapses the card.
    root, parents = dump()
    status = find(root, text="خلص")
    if status is not None:
        pt = center(status, parents)
        if pt:
            adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
            time.sleep(2)
            shot("15_compare_collapsed.png")
            root, parents = dump()
            status = find(root, text="خلص")
            if status is not None:
                pt = center(status, parents)
                if pt:
                    adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
                    time.sleep(2)
                    shot("16_compare_reopened.png")
    else:
        print("WARN compare: no finished card to collapse", flush=True)
    return 0


def about_step():
    tap_text("رجوع", tries=3)
    time.sleep(1)
    if not open_drawer():
        print("WARN about: drawer did not open", flush=True)
        return 1
    if not tap_text("عن التطبيق", tries=8):
        print("WARN about: row not found", flush=True)
        return 1
    time.sleep(2)
    shot("20_about.png")
    if tap_text("ابحث عن تحديث", tries=6):
        time.sleep(8)
        shot("21_about_check.png")
    return 0


def main():
    adb("install", "-r", os.environ["APK"])
    adb("shell", "pm", "clear", PKG)
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-n", f"{PKG}/{ACT}")
    time.sleep(8)
    shot("01_privacy.png")
    for label in ("Allow", "While using the app", "OK"):
        root, parents = dump()
        node = find(root, text=label)
        if node is not None:
            pt = center(node, parents)
            if pt:
                adb("shell", "input", "tap", str(pt[0]), str(pt[1]))
                time.sleep(2)
                break

    if not accept_privacy():
        print("FAIL: could not accept the privacy notice", flush=True)
        shot("02_no_accept.png")
        return 1
    time.sleep(2)
    shot("02_chat.png")

    chat_result = chat_step()
    compare_result = compare_step()
    about_step()
    adb("logcat", "-d", "-s", "AndroidRuntime:E")
    return 0 if chat_result == 0 and compare_result == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
