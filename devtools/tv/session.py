#!/usr/bin/env python3
"""Writes the files of a TV run, and drives the same session in the Android TV emulator.

session.py session <session.json> <out session.json> [site.json]
  replaces ${name} with the value of the site or of $ATLTV_<name>, and turns the steps into the key events of the host.
  It removes "apk", because the session of the wrapper gives the paths of the APK and its libraries.
session.py profile <session.json> <out session.json>
  adds the profile options of ART to a session and prints the name of the profile file.
session.py junit <module> <seconds> <out session.json>
  writes the session of a JUnit module.
session.py field <session.json> <key> <default>
  prints a field of a session.
session.py prepare <session.json>
  prints the shell commands that apply "reset" and "app_files" in the data folder.
session.py emu <session.json> <apk, or - to keep the installed app> <out dir>
  drives the steps in the emulator and saves a screen for each step with a capture name.
session.py compare <session.json> <tv run dir> <emu dir> <out dir>
  puts the captures of the TV and of the emulator side by side and prints the difference of each pair.

A step is [key, wait ms], [key, wait ms, capture name] or [key, wait ms, capture name or null, hold ms]. The key is a
name of KEYS, "tv:<key>" or "emu:<key>" for one device only, null for no key, {"text": "..."} or {"secret": "name"}.
$ATLTV_<name> gives the secret, or the site names the SOPS file and the key of each secret.
"""
import functools
import json
import os
import re
import subprocess
import sys
import time

KEYS = {
    "back": 4,
    "up": 19,
    "down": 20,
    "left": 21,
    "right": 22,
    "enter": 23,
    "return": 66,
    "menu": 82,
    "search": 84,
    "playpause": 85,
    "rewind": 89,
    "forward": 90,
}
HOLD_MS = 80
# A capture comes this long before the next step.
CAPTURE_LEAD_MS = 300
REPO = os.path.realpath(os.path.join(os.path.dirname(__file__), "../.."))
SHIFT = 59
UNSHIFTED = {",": 55, ".": 56, " ": 62, "`": 68, "-": 69, "=": 70, "[": 71, "]": 72, "\\": 73, ";": 74, "'": 75, "/": 76, "@": 77}
SHIFTED = {"<": 55, ">": 56, "~": 68, "_": 69, "+": 70, "{": 71, "}": 72, "|": 73, ":": 74, '"': 75, "?": 76}


def key_of(char):
    if "a" <= char <= "z":
        return 29 + ord(char) - ord("a"), False
    if "A" <= char <= "Z":
        return 29 + ord(char) - ord("A"), True
    if "0" <= char <= "9":
        return 7 + ord(char) - ord("0"), False
    if char in ")!@#$%^&*(":
        return 7 + ")!@#$%^&*(".index(char), True
    if char in UNSHIFTED:
        return UNSHIFTED[char], False
    if char in SHIFTED:
        return SHIFTED[char], True
    sys.exit("session.py: a text step has a character without a key")


def presses(ms, text):
    for char in text:
        code, shift = key_of(char)
        if shift:
            yield ms, SHIFT, True
        yield ms + 20, code, True
        yield ms + 40, code, False
        if shift:
            yield ms + 50, SHIFT, False
        ms += 80


def load_site(args):
    if not args:
        return {}
    with open(args[0]) as f:
        return json.load(f)


def secret(site, name):
    if "ATLTV_" + name in os.environ:
        return os.environ["ATLTV_" + name]
    secrets = site.get("secrets", {})
    if name not in secrets.get("names", {}):
        sys.exit(f"session.py: set the secret {name} in $ATLTV_{name} or in the site")
    command = ["nix", "shell", "nixpkgs#sops", "-c", "sops", "-d", "--extract", json.dumps([secrets["names"][name]]), secrets["file"]]
    return subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True).stdout


def fill(text, site):
    def value(match):
        name = match[1]
        found = os.environ.get("ATLTV_" + name, site.get("values", {}).get(name))
        if found is None:
            sys.exit(f"session.py: set {name} in the values of the site or in $ATLTV_{name}")
        return str(found)

    return re.sub(r"\$\{(\w+)\}", value, text)


def schedule(session):
    """Gives (ms, key, capture ms, capture name, hold ms) for each step, and the end of the steps."""
    ms = session.get("start_ms", 0)
    plan = []
    for key, wait, *rest in session.get("steps", []):
        name = rest[0] if rest else None
        hold = rest[1] if len(rest) > 1 else HOLD_MS
        plan.append((ms, key, ms + wait - CAPTURE_LEAD_MS, name, hold))
        ms += wait
    return plan, ms


def device_key(key, device):
    if isinstance(key, str) and ":" in key:
        only, key = key.split(":")
        return key if only == device else None
    return key


def write_session(source, target, *args):
    site = load_site(args)
    with open(source) as f:
        session = json.load(f)
    plan, end = schedule(session)
    keys, captures = [], []
    for ms, key, capture, name, hold in plan:
        key = device_key(key, "tv")
        if isinstance(key, dict):
            text = secret(site, key["secret"]) if "secret" in key else fill(key["text"], site)
            keys += [list(press) for press in presses(ms, text)]
        elif key:
            keys += [[ms, KEYS[key], True], [ms + hold, KEYS[key], False]]
        if name:
            captures.append(capture)
    session["keys"] = sorted(keys, key=lambda key: key[0])
    session["options"] = [fill(option, site) for option in session.get("options", [])]
    if captures:
        captures.insert(0, session.get("start_ms", 0) - CAPTURE_LEAD_MS)
        session["options"].append("-Datltv.capture=" + ",".join(map(str, captures)))
    if session.pop("steps_from", None) == "playback":
        # The start of the video varies, so the keys and the captures count from it.
        session["keys_from"] = "playback"
        session["options"].append("-Datltv.capture_from=playback")
    session.setdefault("seconds", end // 1000 + 3 + (45 if "keys_from" in session else 0))
    for field in ("steps", "start_ms", "package", "emu_playback_ms"):
        session.pop(field, None)
    if os.environ.get("MUTE") == "1":
        session["options"].append("-Datltv.mute=true")
    session.pop("apk", None)
    with open(target, "w") as f:
        json.dump(session, f, indent=1)


def write_profile(source, target):
    with open(source) as f:
        session = json.load(f)
    name = session.get("apk", "app.apk").removesuffix(".apk")
    options = [o for o in session.get("options", []) if not o.startswith("-Xusejit")]
    session["options"] = options + [
        "-Xusejit:true",
        "-Xjitsaveprofilinginfo",
        "-Xps-min-save-period-ms:5000",
        "-Xps-save-resolved-classes-delay-ms:5000",
        "-Xps-min-methods-to-save:1",
        "-Xps-min-classes-to-save:1",
    ]
    session["seconds"] = max(session.get("seconds", 0), 60)
    session["profile"] = name + ".prof"
    session["framework_profile"] = "framework.prof"
    session["reset"] = session.get("reset", []) + [session["profile"], session["framework_profile"]]
    with open(target, "w") as f:
        json.dump(session, f, indent=2)
    print(session["profile"])


def write_junit(module, seconds, target):
    session = {
        "apk": f"junit-{module}.apk",
        "seconds": int(seconds),
        "reset": ["files", "databases", "shared_prefs", "cache"],
        "class_path": ["test_runner.jar"],
        "options": [
            "-Xusejit:true",
            "-Xnoimage-dex2oat",
            "-Xmx256m",
            "-Xuse-stderr-logger",
            "-Datltv.instrument=android.test.InstrumentationTestRunner",
        ],
    }
    with open(target, "w") as f:
        json.dump(session, f)


def print_field(source, key, default):
    with open(source) as f:
        print(json.load(f).get(key, default))


def print_prepare(source):
    with open(source) as f:
        session = json.load(f)
    reset, files = session.get("reset", []), session.get("app_files", [])
    if not all(p and not p.startswith("/") and ".." not in p.split("/") for p in reset + files):
        sys.exit("session.py: the paths of reset and app_files must be relative")
    steps = ["true"] + ["rm -rf app-data/" + p for p in reset]
    steps += ["mkdir -p app-data/$(dirname " + f + ") && cp $(basename " + f + ") app-data/" + f for f in files]
    print(" && ".join(steps))


@functools.cache
def emulator():
    command = ["nix", "build", "--no-link", "--print-out-paths", REPO + "#emulator"]
    return subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True).stdout.strip() + "/bin/atltv-emu"


def adb(*args, **kw):
    return subprocess.run([emulator(), "adb", *args], check=True, **kw)


def screencap(path):
    with open(path, "wb") as f:
        adb("exec-out", "screencap", "-p", stdout=f)


def emu(source, apk, out):
    with open(source) as f:
        session = json.load(f)
    os.makedirs(out, exist_ok=True)
    package = session["package"]
    if apk != "-":
        adb("install", "-r", "-g", apk, stdout=subprocess.DEVNULL)
    adb("shell", "am", "force-stop", package)
    for path in session.get("reset", []):
        adb("shell", "run-as", package, "rm", "-rf", path)
    adb("logcat", "-c")
    uris = [o.removeprefix("-Datltv.uri=") for o in session.get("options", []) if o.startswith("-Datltv.uri=")]
    if uris:
        adb("shell", "am", "start", "-a", "android.intent.action.VIEW", "-d", uris[-1], package, stdout=subprocess.DEVNULL)
    else:
        adb("shell", "monkey", "-p", package, "-c", "android.intent.category.LEANBACK_LAUNCHER", "1", stdout=subprocess.DEVNULL)
    start = time.monotonic()
    if session.get("steps_from") == "playback":
        start += session.get("emu_playback_ms", 6000) / 1000
    plan, _ = schedule(session)

    def until(ms):
        delay = start + ms / 1000 - time.monotonic()
        if delay > 0:
            time.sleep(delay)

    until(session.get("start_ms", 0) - CAPTURE_LEAD_MS)
    screencap(f"{out}/start.png")
    for ms, key, capture, name, hold in plan:
        until(ms)
        key = device_key(key, "emu")
        if isinstance(key, dict):
            sys.exit("session.py: emu does not type text")
        if key:
            # A held key: the first press, then the repeats of Android (400 ms delay, 50 ms interval).
            count = 1 + max(0, (hold - 400) // 50 + 1) if hold > 400 else 1
            if key == "enter" and hold >= 1000:
                adb("shell", "input", "keyevent", "--longpress", str(KEYS[key]))
            else:
                adb("shell", "input", "keyevent", *[str(KEYS[key])] * count)
        if name:
            until(capture)
            screencap(f"{out}/{name}.png")
    with open(f"{out}/logcat.txt", "wb") as f:
        adb("logcat", "-d", stdout=f)


def compare(source, tv, emu_dir, out):
    with open(source) as f:
        session = json.load(f)
    os.makedirs(out, exist_ok=True)
    plan, _ = schedule(session)
    pairs = [("start", session.get("start_ms", 0) - CAPTURE_LEAD_MS)] + [(name, capture) for _, _, capture, name, _ in plan if name]
    with open(f"{out}/scores.txt", "w") as f:
        for name, capture in pairs:
            a, b = f"{tv}/capture-{capture}.png", f"{emu_dir}/{name}.png"
            score = None
            if os.path.exists(a) and os.path.exists(b):
                result = subprocess.run(
                    ["magick", "compare", "-metric", "RMSE", "-resize", "960x540!", a, "-resize", "960x540!", b, "null:"],
                    capture_output=True,
                    text=True,
                    # magick compare exits with 1 when the images differ.
                    check=False,
                )
                score = float(result.stderr.split("(")[1].split(")")[0]) if "(" in result.stderr else None
                subprocess.run(["magick", a, "-resize", "960x540!", b, "-resize", "960x540!", "+append", f"{out}/{name}.png"], check=True)
            line = f"{name} {'missing' if score is None else f'{score:.3f}'}"
            print(line)
            f.write(line + "\n")


os.umask(0o077)
command, *arguments = sys.argv[1:]
commands = {
    "session": write_session,
    "profile": write_profile,
    "junit": write_junit,
    "field": print_field,
    "prepare": print_prepare,
    "emu": emu,
    "compare": compare,
}
commands[command](*arguments)
