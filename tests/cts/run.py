#!/usr/bin/env python3
"""Runs the modules of the Android 12 CTS: run.py emulator|desktop <module> [class]...

<module>/emulator.txt has the result of each test in the emulator with Android 12. "emulator" records it again.
"desktop" runs the tests with ATL on x86 and compares the results. <module>/exceptions.txt has the tests that stay different, with the reason. The desktop build does not run a class that it lists as <class>#*.
Each class runs in one process. After a crash or a timeout, a new process runs the rest of the class.
On the desktop build, the classes in PARTS run in several processes, and a class or part with a difference runs a second time without other processes.
CTS_APKS=<dir> has the APKs (default: the Nix package), CTS_OUT=<dir> gets the logs, CTS_JOBS sets the number of parallel runs of the desktop build.
"""
import concurrent.futures
import fcntl
import fnmatch
import os
import re
import shutil
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.realpath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
DESKTOP_RUN = os.path.join(os.path.dirname(HERE), "desktop", "run.sh")
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
CODES = {0: "pass", -1: "fail", -2: "fail", -3: "ignored", -4: "assumption"}
LONGEST = int(os.environ.get("CTS_SECONDS", "240"))
# The tests of these classes wait for a long time. They start first, each class in this number of parts.
PARTS = {
    "android.widget.cts.ToastTest": 6,
    "android.view.cts.TooltipTest": 4,
    "android.widget.cts.TextViewTest": 4,
    "android.text.method.cts.MultiTapKeyListenerTest": 4,
    "android.widget.cts.AbsListViewTest": 3,
}


def parse(text):
    results, block, last, running, finished = {}, {}, None, None, False
    for line in text.replace("\r", "").split("\n"):
        code = re.search(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)$", line)
        if code:
            if "test" in block:
                key = block.get("class", "?") + "#" + block["test"]
                status = int(code.group(1))
                if status == 1:
                    running = key
                else:
                    results[key] = (CODES.get(status, str(status)), reason(block.get("stack", "")))
                    running = None
            block, last = {}, None
            continue
        field = re.search(r"INSTRUMENTATION_STATUS: ([A-Za-z_]+)=(.*)$", line)
        if field:
            last = field.group(1)
            block[last] = field.group(2)
        elif re.search(r"INSTRUMENTATION_CODE: -1$", line):
            finished = True
        elif last:
            block[last] += "\n" + line
    return results, running, finished


def reason(stack):
    return " ".join(stack.strip().split("\n", 1)[0].split())[:200]


def run_class(start, name, part=""):
    """Runs the class until each test has a result. start(name, part, excluded) gives the output of one process. part is empty or a list "<class>#<test>,..."."""
    results, excluded = {}, []
    while True:
        text, timeout = start(name, part, excluded)
        new, running, finished = parse(text)
        results.update(new)
        if finished:
            return results
        if running is None or running in results:
            results[name + "#*"] = ("timeout" if timeout else "crash", "the process ended outside a test")
            return results
        results[running] = ("timeout" if timeout else "crash", "")
        excluded = sorted({re.sub(r"\[.*", "", key) for key in results})


def arguments(name, part, excluded):
    pairs = {"class": part or name}
    if excluded:
        pairs["notClass"] = ",".join(excluded)
    return pairs


def emulator_start(module):
    adb = [nix("%s#emulator" % REPO) + "/bin/atltv-emu", "adb"]

    def start(name, part, excluded):
        extra = [word for pair in arguments(name, part, excluded).items() for word in ("-e", pair[0], "'" + pair[1] + "'")]
        command = adb + ["shell", "am", "instrument", "-r", "-w", *extra, "--no-isolated-storage", "--no-hidden-api-checks", "android.%s.cts/%s" % (module, RUNNER)]
        timeout = False
        try:
            out = subprocess.run(command, stdin=subprocess.DEVNULL, capture_output=True, timeout=LONGEST).stdout
        except subprocess.TimeoutExpired as e:
            out, timeout = e.stdout or b"", True
            subprocess.run(adb + ["shell", "am", "force-stop", "android.%s.cts" % module], stdin=subprocess.DEVNULL)
        return out.decode(errors="replace"), timeout

    return start


def bed_start(module, out_dir):
    apk = os.path.join(apks(), "Cts%sTestCases.apk" % module.capitalize())

    def start(name, part, excluded):
        label = name + ("." + part.split("#")[1].split(",")[0] if part else "")
        out = os.path.join(out_dir, label)
        # A class runs again without its finished tests after a crash, and the logs of the earlier runs show the crashes.
        logs = os.path.join(out_dir, label + ".crashes")
        if excluded:
            os.makedirs(logs, exist_ok=True)
            os.replace(os.path.join(out, "desktop.log"), os.path.join(logs, "%d.log" % len(os.listdir(logs))))
        else:
            shutil.rmtree(logs, ignore_errors=True)
        shutil.rmtree(out, ignore_errors=True)
        os.makedirs(out)
        pairs = ";".join("=".join(pair) for pair in arguments(name, part, excluded).items())
        # DexMaker finds its cache directory itself only below /data/data. The CTS listener resets the properties that Java code sets.
        options = "-Ddexmaker.dexcache=%s/data" % out
        environment = dict(os.environ, INSTRUMENT=RUNNER, INSTRUMENT_ARGS=pairs, ART_OPTIONS=options)
        begin = time.time()
        with open(os.path.join(out, "desktop.log"), "wb") as log:
            subprocess.run([DESKTOP_RUN, apk, out, str(LONGEST)], stdin=subprocess.DEVNULL, stdout=log, stderr=log, env=environment)
        shutil.rmtree(os.path.join(out, "frames"), ignore_errors=True)
        with open(os.path.join(out, "desktop.log"), errors="replace") as log:
            return log.read(), time.time() - begin >= LONGEST

    return start


def nix(installable):
    return subprocess.run(["nix", "build", "--no-link", "--print-out-paths", installable], check=True, capture_output=True, text=True).stdout.split("\n")[0]


def apks():
    return os.environ.get("CTS_APKS") or nix("%s#cts" % REPO)


def read(path):
    """Reads lines "<status> <class>#<test>" with an optional " | <reason>"."""
    table = {}
    if os.path.exists(path):
        with open(path) as f:
            for line in f:
                if line.strip() and not line.startswith("#"):
                    entry, _, note = line.rstrip("\n").partition(" | ")
                    status, key = entry.split(" ", 1)
                    table[key] = (status, note)
    return table


def write(path, table):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        for key in sorted(table):
            status, note = table[key]
            f.write("%s %s%s\n" % (status, key, " | " + note if note else ""))


def classes(table):
    return sorted({key.split("#")[0] for key in table})


def emulator(module, names):
    path = os.path.join(HERE, module, "emulator.txt")
    # tests/junit/record.sh stops the emulator under this lock.
    lock = open(os.path.join(os.environ.get("XDG_RUNTIME_DIR", "/tmp"), "atltv-emu.lock"), "w")
    fcntl.flock(lock, fcntl.LOCK_EX)
    start = emulator_start(module)
    if not names:
        listed, _, _ = parse(subprocess_list(module))
        names = classes(listed)
    table = read(path)
    for name in names:
        table = {key: value for key, value in table.items() if key.split("#")[0] != name}
        table.update(run_class(start, name))
        write(path, table)
        print(name, flush=True)


def subprocess_list(module):
    adb = [nix("%s#emulator" % REPO) + "/bin/atltv-emu", "adb"]
    command = adb + ["shell", "am", "instrument", "-r", "-w", "-e", "log", "true", "android.%s.cts/%s" % (module, RUNNER)]
    return subprocess.run(command, stdin=subprocess.DEVNULL, capture_output=True, check=True).stdout.decode(errors="replace")


def split(expected, name):
    """The parts of a class for run_class. An empty part is the complete class."""
    tests = sorted({re.sub(r"\[.*", "", key) for key in expected if key.split("#")[0] == name})
    number = PARTS.get(name, 1)
    return [",".join(tests[i::number]) for i in range(number)] if number > 1 and len(tests) >= number else [""]


def exception(exceptions, key):
    return exceptions.get(key) or next((value for pattern, value in exceptions.items() if fnmatch.fnmatchcase(key, pattern)), None)


def desktop(module, names):
    expected = read(os.path.join(HERE, module, "emulator.txt"))
    exceptions = read(os.path.join(HERE, module, "exceptions.txt"))
    out_dir = os.environ.get("CTS_OUT") or os.path.join(os.environ.get("ATLTV_DATA") or os.path.expanduser("~/.local/share/atltv"), "runs", "cts-" + module)
    skipped = [] if names else [name for name in classes(expected) if exceptions.get(name + "#*")]
    names = names or [name for name in classes(expected) if name not in skipped]
    count = {name: sum(1 for key in expected if key.split("#")[0] == name) for name in names}
    start = bed_start(module, out_dir)
    actual, seconds = {}, {}
    runs = [(name, part) for name in sorted(names, key=lambda name: (-PARTS.get(name, 1), -count[name])) for part in split(expected, name)]

    def timed(run):
        begin = time.time()
        results = run_class(start, *run)
        seconds[run] = time.time() - begin
        return results

    with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("CTS_JOBS", "6"))) as pool:
        finished = dict(zip(runs, pool.map(timed, runs)))
    for results in finished.values():
        actual.update(results)

    def different():
        for key in sorted(set(actual) | {key for key in expected if key.split("#")[0] in names}):
            want, got = expected.get(key, ("missing", "")), actual.get(key, ("missing", ""))
            if want[0] != got[0] and not (want[0] != "pass" and got[0] == "pass"):
                yield key, want, got

    # The load of the other processes breaks tests that wait for a time, so the classes and parts with a difference run again, one at a time.
    again = {key for key, _, _ in different() if not exception(exceptions, key)}

    def concerns(run):
        name, part = run
        return any(key.split("#")[0] == name and (not part or key.endswith("#*") or re.sub(r"\[.*", "", key) in part.split(",")) for key in again)

    alone = set()
    begin = time.time()
    repeated = [run for run in runs if concerns(run)]
    for key in again:
        if key.endswith("#*"):
            actual.pop(key, None)
    for name, part in repeated:
        second = run_class(start, name, part)
        alone |= {key for key, value in second.items() if value[0] == "pass" and actual.get(key, ("missing",))[0] != "pass"}
        actual.update({key: value for key, value in second.items() if actual.get(key, ("missing",))[0] != "pass"})
    write(os.path.join(out_dir, "desktop.txt"), actual)
    differ = excused = 0
    for key, want, got in different():
        if exception(exceptions, key):
            excused += 1
            continue
        differ += 1
        print("DIFF %s: emulator %s, desktop %s%s" % (key, want[0], got[0], " | " + got[1] if got[1] else ""))
    print("slowest processes: " + ", ".join("%s %.0f s" % (run[0].rsplit(".", 1)[-1], seconds[run]) for run in sorted(seconds, key=seconds.get)[:-6:-1]))
    print("second run: %d processes, %.0f s" % (len(repeated), time.time() - begin))
    if alone:
        print("passed only alone: " + ", ".join(sorted(alone)))
    lucky = sorted(key for key, (status, _) in actual.items() if status == "pass" and expected.get(key, ("missing",))[0] == "pass" and exception(exceptions, key))
    if lucky:
        print("passed although listed with a reason: " + ", ".join(lucky))
    # Timing decides the two lists above, so the summary counts each listed test as excused.
    excused += len(lucky)
    passed = sum(1 for key, (status, _) in actual.items() if status == "pass" and key not in lucky)
    print("cts %s: %d tests, %d pass, %d with a reason, %d differ, %d classes not run" % (module, len(actual), passed, excused, differ, len(skipped)))
    return 1 if differ else 0


if len(sys.argv) < 3 or sys.argv[1] not in ("emulator", "desktop"):
    sys.exit(__doc__)
if sys.argv[1] == "desktop" and "DESKTOP" not in os.environ:
    os.environ["DESKTOP"] = nix("%s#desktop" % REPO)
sys.exit({"emulator": emulator, "desktop": desktop}[sys.argv[1]](sys.argv[2], sys.argv[3:]))
