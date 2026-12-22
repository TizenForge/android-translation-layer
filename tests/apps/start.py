#!/usr/bin/env python3
"""Starts a real app in the desktop build: start.py <run.sh> <apk> <out dir> [seconds]

The app passes when it draws its first picture and then runs for SETTLE seconds without a crash.
The output is the result and, for a failure, the crash or the last lines of the log. DESKTOP=<folder> is the desktop build.
"""
import glob
import os
import re
import select
import signal
import subprocess
import sys
import time

SETTLE = 5
CRASH = re.compile(r"FATAL EXCEPTION|JNI DETECTED ERROR")
# A helper process of the app can end with a signal while the app goes on, so a signal alone is not a crash of the app.
SIGNAL = re.compile(r"FATAL EXCEPTION|JNI DETECTED ERROR|Abort message|Fatal signal ")


def kill(process):
    """Ends the session of the run, because timeout gives the desktop build its own process group."""
    for stat in glob.glob("/proc/[0-9]*/stat"):
        try:
            with open(stat) as f:
                session = int(f.read().rsplit(")", 1)[1].split()[3])
            if session == process.pid:
                os.kill(int(stat.split("/")[2]), signal.SIGKILL)
        except (FileNotFoundError, ProcessLookupError):
            pass
    process.wait()


def start(run, apk, out, seconds):
    process = subprocess.Popen(
        ["bash", run, apk, out, str(seconds)], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True
    )
    begin = time.monotonic()
    end = begin + seconds
    lines, rest, first, crash = [], b"", None, None
    while time.monotonic() < end:
        if not select.select([process.stdout], [], [], max(0, end - time.monotonic()))[0]:
            break
        data = os.read(process.stdout.fileno(), 65536)
        if not data:
            break
        *new, rest = (rest + data).split(b"\n")
        for raw in new:
            line = raw.decode(errors="replace")
            lines.append(line)
            if first is None and "atltv: first app frame" in line:
                first = time.monotonic() - begin
                end = min(end, time.monotonic() + SETTLE)
            if crash is None and CRASH.search(line):
                crash = len(lines) - 1
                # The stack follows the first line of a crash.
                end = min(end, time.monotonic() + 1)
    ended = process.poll() is not None or time.monotonic() < end
    kill(process)
    return lines, first, crash, ended


def tail(lines):
    """The last crash in the log, or the last lines when the log has none."""
    marks = [i for i, line in enumerate(lines) if SIGNAL.search(line)]
    return "\n".join(lines[marks[-1] :][:30] if marks else lines[-30:])


def main():
    run, apk, out = sys.argv[1:4]
    seconds = int(sys.argv[4]) if len(sys.argv) > 4 else 60
    name = os.path.basename(apk).split("-", 1)[-1].removesuffix(".apk")
    lines, first, crash, ended = start(run, apk, out, seconds)
    if crash is not None:
        print("%s: crash" % name)
        print("\n".join(lines[crash : crash + 30]))
    elif first is None:
        print("%s: %s without a picture" % (name, "the app ended" if ended else "%d s" % seconds))
        print(tail(lines))
    elif ended:
        print("%s: the app ended after its first picture" % name)
        print(tail(lines))
    else:
        print("%s: first picture after %.1f s, no crash" % (name, first))
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
