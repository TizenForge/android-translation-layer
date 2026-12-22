#!/usr/bin/env python3
"""Changes each setting of Projectivy Launcher in the desktop build: run.py <Projectivy APK> <out dir> [page]...

Each page runs in a desktop build of its own, at most LANES (default 6) at a time. DESKTOP=<folder> is the desktop build.
For each row the run opens it with the remote keys, changes it, reads the preferences and restores it. Then it starts the app
again with all the changes of the page and compares the state of each row and each preference.
rows.tsv has the expected result of each row. EXPECT=1 writes it again. A page is the path of rows, for example "Appearance>Cards".
The out folder has the log and a picture of each row in <page>/.
"""

import concurrent.futures
import os
import pathlib
import re
import shutil
import subprocess
import sys
import traceback
import xml.etree.ElementTree as ET

from desktop import BACK, CENTER, DOWN, ENTER, LEFT, RIGHT, UP, Desktop, checked, focused, item, subtree, texts

HERE = pathlib.Path(__file__).resolve().parent
A, DELETE = 29, 67
PREFERENCES = "com.spocky.projengmenu_preferences"
PAGES = [
    "General", "Appearance", "Appearance>Categories / Channels", "Appearance>Cards", "Appearance>Cards>Focused card",
    "Appearance>Cards>Program cards", "Appearance>Wallpaper", "Appearance>Wallpaper>Picture adjustment",
    "Appearance>Wallpaper>Video wallpaper", "Appearance>Status Bar", "Appearance>Status Bar>Clock", "Appearance>Status Bar>Icons",
    "Appearance>Left headers", "Appearance>Launcher Idle Mode", "Appearance>Font", "Input", "Input>Enable inputs", "Power",
    "Parental Control", "Remote Control", "Accessibility service", "Display Profiles>Display profiles list>Default Profile",
    "Display Profiles>Display profiles association",
]
# Some rows work only with these values.
PRESETS = {
    "Appearance>Cards>Focused card": {
        "appearance_cards_focused_effect": ("int", "2"), "appearance_cards_focused_color_override_mode": ("int", "2")},
    "Power": {"power_internal_idle_detection": ("boolean", "true")},
    "Parental Control": {"parental_control_partial": ("boolean", "true")},
    # The app makes a new id for the default profile at each start until the user closes a profile page.
    "Display Profiles>Display profiles association": {
        "display_profiles_list": ("set", "", '{"profileName":"Default Profile","id":"00000000-0000-4000-8000-000000000001"}')},
}
# A change of these rows ends the walk of the page, or it needs a license. docs/projectivy.md has their results.
KEEP = {"Change application language", "Change default launcher", "Show Accessibility settings", "Delete profile", "Full Screen preview",
        "Set a new parental code", "Manage notifications permission", "Font (Google Fonts)", "Back"}
# The app writes these without a change of a setting.
CACHES = re.compile("action_customizers_list|appearance_wallpaper_last_cached|appearance_wallpaper_source_cachekey")


def label_of(text):
    return re.sub(r"[￼\s]+$", "", text)


def label(views):
    row = item(views)
    return label_of(row[0]) if row else ""


def title(views):
    found = []
    for view in views:
        match = re.search("text=(.*)$", view.flags)
        if view.id in ("#guidance_title", "#guidance_breadcrumb") and " hidden" not in view.flags and match:
            found.append(match[1])
    return " / ".join(found[-2:])


def has_list(views):
    return any(view.id == "#guidedactions_sub_list" and " hidden" not in view.flags for view in views)


def is_color(views):
    return "Luminance" in texts(views)


def same_place(a, b):
    return focused(a) == focused(b) and item(a) == item(b)


class Walk:
    def __init__(self, apk, out, start, path, moves=None):
        """Opens a page. "moves" are the keys to the settings card, for a home screen that does not show the card titles."""
        self.app = Desktop(apk, out, HERE / "apps.tsv", start)
        self.shots = 0
        self.moves = []
        try:
            self.open(path, moves)
        except BaseException:
            self.app.close()
            raise

    def open(self, path, moves):
        if not self.app.wait(r"AtlTizenApps: \d+ Tizen apps", 40):
            raise RuntimeError("the app list did not load")
        views = self.app.settle(15)
        for code in moves or []:
            views = self.app.key(code)
        if moves:
            views = self.app.key(CENTER)
        if not moves or path[0] not in texts(views):
            if moves:
                self.app.key(BACK)
                self.top()
                self.app.key(DOWN)
            self.find_settings()
            self.app.key(CENTER)
        for name in path:
            self.go(name)
            self.app.key(CENTER)

    def prefs(self):
        return {k: v for k, v in self.app.preferences(PREFERENCES).items() if not CACHES.match(k)}

    def changes(self, before):
        now = self.prefs()
        return {k: now.get(k) for k in before.keys() | now.keys() if before.get(k) != now.get(k)}

    def card(self, views):
        """Gives the title of the focused card, which is in the card view around the focused view."""
        index = focused(views)
        while index is not None and index >= 0:
            found = [view for view in enumerate(subtree(views, index)) if "hover_card" in view[1].id]
            if found:
                return texts(subtree(views, index + found[0][0]))
            parent = index - 1
            while parent >= 0 and views[parent].depth >= views[index].depth:
                parent -= 1
            index = parent
        return []

    def find_settings(self):
        app = self.app
        views = app.settle(15)
        for _ in range(5):
            if self.card(views):
                break
            views = app.settle(15)
        for _ in range(10):
            steps = 0
            for _ in range(9):
                if "Projectivy settings" in " ".join(self.card(views) + item(views)):
                    return
                after = app.key(RIGHT)
                if same_place(after, views) and self.card(after) == self.card(views):
                    break
                views, steps = after, steps + 1
                self.moves.append(RIGHT)
            del self.moves[len(self.moves) - steps:]
            for _ in range(steps):
                views = app.key(LEFT)
            views = app.key(DOWN)
            self.moves.append(DOWN)
        raise RuntimeError("no settings card")

    def top(self):
        views = self.app.settle()
        while not same_place(after := self.app.key(UP), views):
            views = after
        return views

    def go(self, name):
        views = self.top()
        while label(views) != label_of(name):
            after = self.app.key(DOWN)
            if same_place(after, views):
                raise RuntimeError(f"no row {name!r}")
            views = after

    def shot(self):
        self.shots += 1
        self.app.shot(f"{self.shots:03d}")

    def choose_color(self, up):
        """Takes a cell of the color dialog and presses OK."""
        app = self.app
        app.key(UP)
        for code in ([UP, UP] if up else [RIGHT] * 8):
            views = app.key(code)
        views = app.key(CENTER)
        for _ in range(8):
            if item(views) in (["Cancel"], ["OK"]):
                break
            views = app.key(DOWN)
        if item(views) == ["Cancel"]:
            app.key(RIGHT)
        return app.key(CENTER)

    def type(self, code):
        """Changes the text of the row. The key Enter can start the edit of the next row."""
        views = self.app.key(code)
        while (index := focused(views)) is not None and views[index].cls.endswith("EditText"):
            views = self.app.key(ENTER)

    def try_row(self, views):
        """Gives (kind, changed preferences, state after the change)."""
        app, row, page = self.app, item(views), title(views)
        before, was_checked = self.prefs(), checked(views)
        after = app.key(CENTER)
        if is_color(after):
            after = self.choose_color(True)
            changed, state = self.changes(before), (item(after), checked(after))
            self.shot()
            if is_color(app.key(CENTER)):
                self.choose_color(False)
            return "color", changed, state
        if has_list(after):
            if item(after) == row[1:] and item(app.key(DOWN)) == row[1:]:
                app.key(UP)
            after = app.key(CENTER)
            changed, state = self.changes(before), (item(after), checked(after))
            self.shot()
            if has_list(after):
                after = app.key(BACK)
            if item(after) != row and has_list(app.key(CENTER)):
                self.top()
                choice = app.settle()
                while item(choice) != row[1:] and not same_place(below := app.key(DOWN), choice):
                    choice = below
                if has_list(app.key(CENTER)):
                    app.key(BACK)
            return "list", changed, state
        index = focused(after)
        if index is not None and after[index].cls.endswith("EditText"):
            self.type(A)
            self.go(row[0])
            after = app.settle()
            changed, state = self.changes(before), (item(after), checked(after))
            self.shot()
            app.key(CENTER)
            self.type(DELETE)
            self.go(row[0])
            return "text", changed, state
        if any(re.fullmatch(r"\d\d", text) for text in item(after)[:1]):
            app.key(UP)
            app.key(CENTER)
            after = app.key(CENTER)
            changed = self.changes(before)
            self.shot()
            return "time", changed, None
        if title(after) != page or item(after)[:1] != row[:1]:
            self.shot()
            return "page", {}, None
        if checked(after) != was_checked:
            changed, state = self.changes(before), (item(after), checked(after))
            self.shot()
            app.key(CENTER)
            return "switch", changed, state
        index = focused(after)
        if index is not None and any(re.search("Slider|SeekBar", view.cls) for view in subtree(after, index)):
            code = RIGHT
            after = app.key(code)
            if not self.changes(before):
                code = LEFT
                after = app.key(code)
            changed, state = self.changes(before), (item(after), checked(after))
            self.shot()
            app.key(LEFT if code == RIGHT else RIGHT)
            return "slider", changed, state
        return "none", self.changes(before), None

    def rows(self):
        """Gives the view tree at each row of the page, from the top."""
        views, page, seen = self.top(), None, set()
        page = title(views)
        while True:
            name = label(views)
            if name in seen:
                return
            seen.add(name)
            yield name, views
            after = self.app.settle()
            for _ in range(4):
                if title(after) == page and label(after) == name:
                    break
                after = self.app.key(BACK)
            if title(after) != page:
                raise RuntimeError(f"{name!r} does not return to its page")
            views = self.app.key(DOWN)


def set_preferences(file, values):
    tree = ET.parse(file)
    root = tree.getroot()
    for element in [e for e in root if e.get("name") in values]:
        root.remove(element)
    for name, value in values.items():
        if value is None:
            continue
        element = ET.SubElement(root, value[0], name=name)
        if value[0] == "set":
            for member in value[2:]:
                ET.SubElement(element, "string").text = member
        elif value[0] == "string":
            element.text = value[1]
        else:
            element.set("value", value[1])
    tree.write(file, encoding="utf-8", xml_declaration=True)


def run_page(apk, out, start, page):
    path = page.split(">")
    folder = out / re.sub(r"\W+", "-", page)
    results, changed, states = [], {}, {}
    if page in PRESETS:
        own = out / (folder.name + "-start")
        shutil.rmtree(own, ignore_errors=True)
        shutil.copytree(start, own, symlinks=True, ignore=shutil.ignore_patterns("*.ppm", "frames", "fifo"))
        set_preferences(own / "data/shared_prefs" / f"{PREFERENCES}.xml", PRESETS[page])
        start = own
    walk = Walk(apk, folder, start, path)
    try:
        for name, views in walk.rows():
            if "→" in name:  # the examples of the date formats
                continue
            if name in KEEP:
                results.append([page, name, "keep", "", ""])
                continue
            before = walk.prefs()
            kind, keys, state = walk.try_row(views)
            left = walk.changes(before)
            # A restored value can stay in the file, where the app had no value before.
            lost = [k for k in left if k in before]
            results.append([page, name, kind, ",".join(sorted(keys)), "not restored: " + ",".join(sorted(lost)) if lost else ""])
            if keys:
                changed.update(keys)
                states[name] = (keys, state)
    finally:
        walk.app.close()
    if not changed:
        return results
    again = out / (folder.name + "-restart")
    shutil.rmtree(again, ignore_errors=True)
    shutil.copytree(folder, again, symlinks=True, ignore=shutil.ignore_patterns("*.ppm", "frames", "fifo"))
    set_preferences(again / "data/shared_prefs" / f"{PREFERENCES}.xml", changed)
    walk = Walk(apk, again, None, path, walk.moves)
    try:
        now = walk.prefs()
        for name, views in walk.rows():
            if name not in states:
                continue
            keys, state = states[name]
            result = next(r for r in results if r[1] == name)
            if any(now.get(k) != v for k, v in keys.items()):
                result[4] += " lost after the restart"
            elif state and (item(views), checked(views)) != state:
                result[4] += " other state after the restart"
                print(f"{page}>{name}: {state} then {(item(views), checked(views))}", file=sys.stderr)
    finally:
        walk.app.close()
    return results


def onboard(apk, out):
    app = Desktop(apk, out, HERE / "apps.tsv", seconds=120)
    try:
        app.wait(r"AtlTizenApps: \d+ Tizen apps", 40)
        app.settle(15)
        for _ in range(20):
            views = app.settle()
            if any(view.id == "#row_header" for view in views):
                return
            shown = texts(views)
            # An access page of ATL stays open after its switch is on.
            app.key(BACK if any(text.endswith(": On") for text in shown) else CENTER)
        raise RuntimeError("the introduction does not end")
    finally:
        app.close()


def main():
    apk, out, *pages = sys.argv[1:]
    apk, out = pathlib.Path(apk).resolve(), pathlib.Path(out).resolve()
    if "DESKTOP" not in os.environ:
        os.environ["DESKTOP"] = subprocess.check_output(
            ["nix", "build", "--no-link", "--print-out-paths", f"{HERE.parents[1]}#desktop"], text=True).strip()
    out.mkdir(parents=True, exist_ok=True)
    start = out / "start"
    if not (start / "done").exists():
        shutil.rmtree(start, ignore_errors=True)
        onboard(apk, start)
        (start / "done").touch()
    results, failed = [], False
    with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("LANES", "6"))) as pool:
        lanes = [(page, pool.submit(run_page, apk, out, start, page)) for page in pages or PAGES]
        for page, lane in lanes:
            try:
                results += lane.result()
            except Exception:
                failed = True
                print(f"{page}:\n{traceback.format_exc()}", file=sys.stderr)
    lines = ["\t".join(row).rstrip() for row in results]
    (out / "rows.tsv").write_text("".join(line + "\n" for line in lines))
    if os.environ.get("EXPECT") == "1" and not failed:
        (HERE / "rows.tsv").write_text("".join(line + "\n" for line in lines))
    names = {tuple(row[:2]): line for row, line in zip(results, lines)}
    wanted = [line for line in (HERE / "rows.tsv").read_text().splitlines() if not pages or line.split("\t")[0] in pages]
    differ = 0
    for line in wanted:
        got = names.pop(tuple(line.split("\t")[:2]), "(no row)")
        if got != line:
            differ += 1
            print(f"expected {line}\n     got {got}")
    for line in names.values():
        differ += 1
        print(f"new row  {line}")
    print(f"{len(results)} rows, {differ} differ")
    sys.exit(1 if failed or differ else 0)


if __name__ == "__main__":
    main()
