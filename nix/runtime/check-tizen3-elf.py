"""Fails when a Tizen 3 ELF file binds now, has no $ORIGIN search path, or needs a syscall newer than Linux 4.1."""

import pathlib
import re
import subprocess
import sys

readelf = sys.argv[1]
roots = sys.argv[2:]
BIND_NOW = re.compile(r"\(BIND_NOW\)|\bFLAGS\b.*\bBIND_NOW\b|\bFLAGS_1\b.*\bNOW\b")
DYNAMIC_SYMBOL = re.compile(r"^\s*\d+:\s+\S+\s+\S+\s+\S+\s+(\S+)\s+\S+\s+UND\s+(\S+)")
NEW_SYSCALLS = {
    "copy_file_range": "4.5",
    "statx": "4.11",
    "pidfd_send_signal": "5.1",
    "pidfd_open": "5.3",
    "pidfd_getfd": "5.6",
    "close_range": "5.9",
    "process_madvise": "5.10",
}


def is_elf(path):
    if path.is_symlink() or not path.is_file():
        return False
    with path.open("rb") as file:
        return file.read(4) == b"\x7fELF"


def files(root):
    path = pathlib.Path(root)
    return [path] if path.is_file() else sorted(path.rglob("*"))


problems = []
for root in roots:
    for path in files(root):
        if not is_elf(path):
            continue
        dynamic = subprocess.run([readelf, "-d", str(path)], capture_output=True, text=True, check=True).stdout
        for line in dynamic.splitlines():
            if BIND_NOW.search(line):
                problems.append(f"{path}: binds now")
                break
        # ART loads the files of dex2oat itself, and they need no library.
        if path.suffix not in (".oat", ".odex") and not re.search(r"\(RUNPATH\).*\[\$ORIGIN", dynamic):
            problems.append(f"{path}: has no $ORIGIN run path")
        symbols = subprocess.run([readelf, "--dyn-syms", "-W", str(path)], capture_output=True, text=True, check=True).stdout
        for line in symbols.splitlines():
            match = DYNAMIC_SYMBOL.match(line)
            if not match or match[1] == "WEAK":
                continue
            name = match[2].split("@", 1)[0]
            if name in NEW_SYSCALLS:
                problems.append(f"{path}: needs {name}, which Linux 4.1 does not have")
if problems:
    sys.exit("the Tizen 3 files must use lazy binding, relative run paths and no new system calls:\n" + "\n".join(problems))
