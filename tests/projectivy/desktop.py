"""Drives an APK in the desktop build with remote keys and reads its view tree."""

import os
import pathlib
import re
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET
from typing import NamedTuple

REPO = pathlib.Path(__file__).resolve().parents[2]
ENTER = 66
UP, DOWN, LEFT, RIGHT, CENTER, BACK = 19, 20, 21, 22, 23, 4


class View(NamedTuple):
    depth: int
    cls: str
    id: str
    x: int
    y: int
    width: int
    height: int
    flags: str


class Desktop:
    def __init__(self, apk, out, apps, start=None, seconds=3000):
        self.out = pathlib.Path(out).resolve()
        if start is not None:
            shutil.rmtree(self.out, ignore_errors=True)
            shutil.copytree(start, self.out, symlinks=True, ignore=shutil.ignore_patterns("frames", "fifo", "*.ppm"))
        self.out.mkdir(parents=True, exist_ok=True)
        fifo = self.out / "fifo"
        fifo.unlink(missing_ok=True)
        os.mkfifo(fifo)
        self.log = self.out / "log.txt"
        self.log.write_bytes(b"")
        env = dict(os.environ, ATLTV_APPS=str(apps), ACTIONS=str(fifo))
        self.process = subprocess.Popen(
            [str(REPO / "tests/desktop/run.sh"), str(apk), str(self.out), str(seconds)],
            env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        self.actions = os.open(fifo, os.O_RDWR)

    def text(self):
        return self.log.read_bytes().decode("utf-8", "replace")

    def send(self, line):
        os.write(self.actions, (line + "\n").encode())

    def wait(self, pattern, limit=20, start=0):
        end = time.monotonic() + limit
        while time.monotonic() < end:
            match = re.search(pattern, self.text()[start:])
            if match:
                return match
            if self.process.poll() is not None:
                raise RuntimeError("the desktop build ended:\n" + self.text()[-1500:])
            time.sleep(0.05)
        return None

    def views(self):
        start = len(self.text())
        self.send("views 0 0")
        if not self.wait(r"desktop: \d+ ms views", 30, start):
            raise RuntimeError("the desktop build does not answer")
        size = -1
        while size != (size := len(self.text())):
            time.sleep(0.12)
        rows = re.findall(r"AtlViewTree: ( *)(\S+) (#\S+)? ?(-?\d+),(-?\d+) (\d+)x(\d+)(.*)", self.text()[start:])
        views = [View(len(r[0]), r[1], r[2], *map(int, r[3:7]), r[7]) for r in rows]
        # The keyboard stays in the tree with a focus of its own.
        for index in [i for i, view in enumerate(views) if view.id == "#root_ime"]:
            del views[index:index + len(subtree(views, index))]
        return views

    def settle(self, limit=6):
        """Waits until two reads of the view tree are equal."""
        last = None
        end = time.monotonic() + limit
        while time.monotonic() < end:
            views = self.views()
            if views == last:
                break
            last = views
            time.sleep(0.15)
        return last

    def key(self, code):
        self.send(f"key {code} 0")
        time.sleep(0.15)
        return self.settle()

    def shot(self, name):
        start = len(self.text())
        self.send("dump 0 0")
        match = self.wait(r"dump (\S+\.ppm)", 10, start)
        if match:
            time.sleep(0.05)
            shutil.move(match[1], self.out / f"{name}.ppm")

    def preferences(self, name):
        """Gives each preference as (type, value, members of a set)."""
        time.sleep(0.35)
        try:
            root = ET.parse(self.out / "data/shared_prefs" / f"{name}.xml").getroot()
        except (FileNotFoundError, ET.ParseError):
            return {}
        return {e.get("name"): (e.tag, e.get("value") or e.text or "", *sorted(c.text or "" for c in e)) for e in root}

    def close(self):
        self.process.terminate()
        # run.sh does not end the app that it started.
        subprocess.run(["pkill", "-f", f"{self.out}/data"], check=False)
        self.process.wait()
        os.close(self.actions)


def subtree(views, index):
    end = index + 1
    while end < len(views) and views[end].depth > views[index].depth:
        end += 1
    return views[index:end]


def texts(views):
    found, hidden = [], None
    for view in views:
        if hidden is not None and view.depth > hidden:
            continue
        hidden = view.depth if " hidden" in view.flags else None
        match = re.search(r" text=(.+)$", view.flags)
        if hidden is None and match:
            found.append(match[1])
    return found


def focused(views):
    found = [i for i, view in enumerate(views) if " FOCUSED" in view.flags]
    return found[-1] if found else None


def item(views):
    """Gives the texts of the focused row."""
    index = focused(views)
    return [] if index is None else texts(subtree(views, index))


def checked(views):
    index = focused(views)
    if index is None:
        return None
    return any(" checked" in view.flags.split(" text=")[0] for view in subtree(views, index))
