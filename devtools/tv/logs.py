#!/usr/bin/env -S python3 -I
"""Copies the logs of all Android apps from the TV and prints what happened, with the local time of each event.

logs.py <out dir> [--app <text>] [--since HH:MM] [--keep]
--keep reads the files that are already in <out dir>. The script changes nothing in the app data.
"""
import argparse
import datetime
import itertools
import pathlib
import re
import subprocess
import tarfile

APP_ROOTS = ("/opt/usr/apps", "/opt/usr/home/owner/apps_rw")
TIME = re.compile(r"^\s*(\d+\.\d+) (.*)")
FAULT = re.compile(
    r"Fatal signal|FATAL EXCEPTION|Abort message|SIGSEGV|SIGABRT|SIGBUS|JNI DETECTED ERROR|uncaught exception|"
    r"OutOfMemoryError|UnsatisfiedLinkError|NoSuchMethodError|NoSuchFieldError|NoClassDefFoundError|AbstractMethodError|"
    r"MediaCodec\.CodecException|ExoPlaybackException|panicked at| ERROR |the odex files are for"
)
SLOW = re.compile(r"main thread busy for|main thread: busy for|slow frame")
EVENT = re.compile(
    r"input: (key \d|a text key)|aul: request|aul: operation|app: (start|stop)|app_main: |atltv_main returned|DestroyJavaVM returned|"
    r"wayland: (pause|resume)|lifecycle: |media: (started|player opened|player closed)|first app frame|frames: first frame"
)


def pull(out):
    name = "/tmp/atl-logs.tar"
    paths = "/tmp/atl-logs.paths"
    ids = "/tmp/atl-logs.ids"
    # Tizen writes its crash reports to one of these folders.
    crash = "find /opt/usr/share/crash /opt/share/crash -type f -size -4096 2>/dev/null"
    # A wrapper has its APK as shared/res/app/<package ID>.apk. Tizen 4 and newer install packages under
    # /opt/usr/apps with the data under /home/owner/apps_rw; Tizen 3 keeps both under apps_rw.
    script = f'''
: > {paths}
: > {ids}
for root in {' '.join(APP_ROOTS)}; do
  [ -d "$root" ] || continue
  for d in "$root"/*; do
    p=${{d##*/}}
    [ -f "$d/shared/res/app/$p.apk" ] || continue
    grep -qxF "$p" {ids} && continue
    echo "$p" >> {ids}
    if [ "$root" = /opt/usr/home/owner/apps_rw ]; then data="$d/data"; else data="/home/owner/apps_rw/$p/data"; fi
    [ -d "$data" ] && find "$data" -name '*.log*' -size +0 >> {paths}
  done
done
if [ -s {ids} ]; then {crash} | grep -F -f {ids} >> {paths}; fi
tar cf {name} -T {paths} 2>/dev/null
ls -l {name}
'''
    try:
        subprocess.run(["tizenforge", "exec", script], check=True)
        subprocess.run(["tizenforge", "pull", name, str(out / "logs.tar")], check=True)
    finally:
        subprocess.run(["tizenforge", "exec", f"rm -f {name} {paths} {ids}"], check=False)
    with tarfile.open(out / "logs.tar") as tar:
        tar.extractall(out, filter="data")


def read(path):
    """The lines of a log as (epoch, text). Lines without a time, such as a Java stack, get the time of the line before."""
    lines = []
    last = None
    for line in path.read_bytes().replace(b"\0", b"").decode(errors="replace").splitlines():
        if match := TIME.match(line):
            last = float(match[1])
            line = match[2]
        lines.append((last, line))
    if last is None:
        return []
    # All logs use the monotonic clock, and the last write sets the file time.
    offset = path.stat().st_mtime - last
    return [(time + offset, line) for time, line in lines if time is not None]


def local(time):
    return f"{datetime.datetime.fromtimestamp(time):%m-%d %H:%M:%S.%f}"[:-3]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=pathlib.Path)
    parser.add_argument("--app", default="")
    parser.add_argument("--since", type=datetime.time.fromisoformat)
    parser.add_argument("--keep", action="store_true")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    if not args.keep:
        pull(args.out)

    events = []
    for path in sorted(args.out.rglob("*.log*")):
        parts = path.parts
        app = parts[parts.index("apps_rw") + 1] if "apps_rw" in parts[:-1] else path.parent.name
        if args.app not in app:
            continue
        for time, line in read(path):
            kind = "FAULT" if FAULT.search(line) else "slow" if SLOW.search(line) else "" if EVENT.search(line) else None
            if kind is not None:
                events.append((time, app, kind, line.strip(), path))
    for path in sorted(args.out.rglob("crash/**/*")):
        if path.is_file():
            events.append((path.stat().st_mtime, "crash report", "FAULT", path.name, path))
    if args.since:
        today = datetime.datetime.now()
        start = datetime.datetime.combine(today, args.since)
        if start > today:
            start -= datetime.timedelta(days=1)
        events = [event for event in events if event[0] >= start.timestamp()]
    events.sort(key=lambda event: event[0])

    # A fault in a loop gives the same line for each frame, so equal lines in a row become one line with a count.
    for (app, kind, line), group in itertools.groupby(events, key=lambda event: event[1:4]):
        times = [event[0] for event in group]
        repeat = f" ({len(times)} times until {local(times[-1])[6:]})" if len(times) > 1 else ""
        print(local(times[0]), f"{app:<14} {kind:<5} {line[:220]}{repeat}")
    print()
    for app in sorted({event[1] for event in events}):
        faults = [event for event in events if event[1] == app and event[2] == "FAULT"]
        slow = sum(event[1] == app and event[2] == "slow" for event in events)
        print(f"{app}: {len(faults)} faults, {slow} slow frames or busy main threads")
        for path in sorted({event[4] for event in faults}):
            print(f"  {path}")


if __name__ == "__main__":
    main()
