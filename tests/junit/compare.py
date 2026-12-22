#!/usr/bin/env python3
"""Reads the output of "am instrument -r -w" or of the x86 desktop build and compares the test results.

compare.py parse <output>                 prints "<class>#<test> <code>" for each test
compare.py compare <emulator> <desktop> [--no-exceptions]   prints each test that differs and a summary line
--no-exceptions ignores exceptions.txt, which is for the desktop build.
exceptions.txt beside <emulator> has the tests that stay different: "<class>#<test or pattern> | <reason>"
expected-<api>.txt beside <emulator> has the results of another API level. Each test with another result there gets a VERSION line.
host-calls.txt beside <emulator> has a regular expression and then the lines of the desktop build that it must find, in their order.
"""
import fnmatch
import os
import re
import sys

NAMES = {0: "ok", -1: "error", -2: "failure"}
STATUS = re.compile(r"INSTRUMENTATION_STATUS: ([A-Za-z_]+)=(.*)$")


def parse(path):
    tests = {}
    block = {}
    last = None
    code = None
    with open(path, errors="replace") as f:
        for raw in f:
            line = raw.rstrip("\r\n")
            m = re.search(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)$", line)
            if m:
                status = int(m.group(1))
                if status != 1 and "test" in block:
                    key = block.get("class", "?") + "#" + block["test"]
                    stack = block.get("stack", "").strip().splitlines()
                    tests[key] = (status, stack[0] if stack else "")
                block, last = {}, None
                continue
            m = STATUS.search(line)
            if m:
                last = m.group(1)
                block[last] = m.group(2)
                continue
            m = re.match(r"INSTRUMENTATION_CODE: (-?\d+)$", line)
            if m:
                code = int(m.group(1))
            if last == "stack" and (line.startswith("\t") or line.startswith("    at ")):
                block["stack"] += "\n" + line
    return tests, code


def name(status):
    return "missing" if status is None else NAMES.get(status, str(status))


def exceptions(expected_path):
    path = os.path.join(os.path.dirname(expected_path), "exceptions.txt")
    if not os.path.exists(path):
        return []
    with open(path) as f:
        return [line.split(" | ")[0].strip() for line in f if line.strip()]


def host_calls(expected_path, actual_path):
    path = os.path.join(os.path.dirname(expected_path), "host-calls.txt")
    if not os.path.exists(path):
        return 0
    with open(path) as f:
        pattern, *want = f.read().splitlines()
    with open(actual_path, errors="replace") as f:
        got = [match.group(0) for match in map(re.compile(pattern).search, f) if match]
    if got == want:
        return 0
    print("DIFF host calls: want %s, desktop %s" % (want, got))
    return 1


def compare(expected_path, actual_path, options):
    expected, _ = parse(expected_path)
    actual, finished = parse(actual_path)
    excused = [] if "--no-exceptions" in options else exceptions(expected_path)
    differ = skipped = 0
    for key in sorted(set(expected) | set(actual)):
        want = expected.get(key, (None, ""))
        got = actual.get(key, (None, ""))
        if want[0] != got[0]:
            if any(fnmatch.fnmatchcase(key, pattern) for pattern in excused):
                skipped += 1
                continue
            differ += 1
            note = got[1] or want[1]
            print("DIFF %s: emulator %s, desktop %s%s" % (key, name(want[0]), name(got[0]), " (" + note + ")" if note else ""))
    versions = 0
    folder = os.path.dirname(expected_path) or "."
    for other in sorted(f for f in os.listdir(folder) if re.fullmatch(r"expected-\d+\.txt", f)):
        api = other[len("expected-"):-len(".txt")]
        newer, _ = parse(os.path.join(folder, other))
        for key in sorted(set(expected) | set(newer)):
            old, new = expected.get(key, (None,))[0], newer.get(key, (None,))[0]
            if old != new:
                versions += 1
                print("VERSION %s: API 31 %s, API %s %s, desktop %s" % (key, name(old), api, name(new), name(actual.get(key, (None,))[0])))
    if finished is None:
        print("DIFF the desktop run has no INSTRUMENTATION_CODE line")
        differ += 1
    differ += host_calls(expected_path, actual_path)
    note = ", %d exceptions" % skipped if skipped else ""
    if versions:
        note += ", %d differ in another API level" % versions
    print("junit: %d tests, %d differ%s" % (len(set(expected) | set(actual)), differ, note))
    return 1 if differ else 0


if len(sys.argv) == 3 and sys.argv[1] == "parse":
    for key, (status, _) in sorted(parse(sys.argv[2])[0].items()):
        print(key, status)
elif len(sys.argv) >= 4 and sys.argv[1] == "compare" and set(sys.argv[4:]) <= {"--no-exceptions"}:
    sys.exit(compare(sys.argv[2], sys.argv[3], sys.argv[4:]))
else:
    sys.exit(__doc__)
