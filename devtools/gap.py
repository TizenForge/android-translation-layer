"""Lists what the framework or the libraries of ATL lack. Run it with python3 -I, because it reads untrusted APKs.

gap.py apk <apk> <framework jar>...                    framework classes and members that an APK uses and ATL does not have
gap.py members <api-versions.xml> <jar>[:<jar>...] <apk>...  members of API level 31 or older that the APKs use and the jars do not have
gap.py newer <framework.jar> <api-versions.xml>         enum values and super types newer than API level 31 (the check api-level)
gap.py glibc <TV library>[,...] <library>[,...]        glibc symbols that the libraries need and the TV libraries do not have
"""
import os
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from collections import defaultdict

NO_INDEX = 0xFFFFFFFF
INVOKE_STATIC = (0x71, 0x77)
UNITS = bytearray([1]) * 256
for ops, n in (
    ([0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1A, 0x1C, 0x1F, 0x20, 0x22, 0x23, 0x29, 0xFE, 0xFF], 2),
    ([*range(0x2D, 0x3E), *range(0x44, 0x6E), *range(0x90, 0xB0), *range(0xD0, 0xE3)], 2),
    ([0x03, 0x06, 0x09, 0x14, 0x17, 0x1B, 0x24, 0x25, 0x26, 0x2A, 0x2B, 0x2C, *range(0x6E, 0x73), *range(0x74, 0x79), 0xFC, 0xFD], 3),
    ([0xFA, 0xFB], 4),
    ([0x18], 5),
):
    for op in ops:
        UNITS[op] = n


def uleb(b, o):
    r = s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        s += 7
        if x < 0x80:
            return r, o


class Dex:
    def __init__(self, b):
        self.b = b
        self.code = []
        u = lambda o: struct.unpack_from("<I", b, o)[0]
        ns, so = u(0x38), u(0x3C)
        self.strings = []
        for i in range(ns):
            off = u(so + 4 * i)
            _, off = uleb(b, off)
            end = b.index(0, off)
            self.strings.append(b[off:end].decode("utf-8", "replace"))
        nt, to = u(0x40), u(0x44)
        self.types = [self.strings[u(to + 4 * i)] for i in range(nt)]
        np_, po = u(0x48), u(0x4C)
        self.protos = []
        for i in range(np_):
            _, ret, poff = struct.unpack_from("<III", b, po + 12 * i)
            params = []
            if poff:
                n = u(poff)
                params = [self.types[struct.unpack_from("<H", b, poff + 4 + 2 * k)[0]] for k in range(n)]
            self.protos.append("(" + "".join(params) + ")" + self.types[ret])
        nf, fo = u(0x50), u(0x54)
        self.fields = []
        for i in range(nf):
            c, t, n = struct.unpack_from("<HHI", b, fo + 8 * i)
            self.fields.append((self.types[c], self.strings[n], self.types[t]))
        nm, mo = u(0x58), u(0x5C)
        self.methods = []
        for i in range(nm):
            c, p, n = struct.unpack_from("<HHI", b, mo + 8 * i)
            self.methods.append((self.types[c], self.strings[n], self.protos[p]))
        nc, co = u(0x60), u(0x64)
        self.classes = {}
        for i in range(nc):
            ci, flags, sup, ioff, _, _, cdoff, _ = struct.unpack_from("<8I", b, co + 32 * i)
            name = self.types[ci]
            ifaces = []
            if ioff:
                n = u(ioff)
                ifaces = [self.types[struct.unpack_from("<H", b, ioff + 4 + 2 * k)[0]] for k in range(n)]
            members = set()
            if cdoff:
                o = cdoff
                sf, o = uleb(b, o)
                inf, o = uleb(b, o)
                dm, o = uleb(b, o)
                vm, o = uleb(b, o)
                for count, table, is_method in ((sf, self.fields, False), (inf, self.fields, False), (dm, self.methods, True), (vm, self.methods, True)):
                    idx = 0
                    for _ in range(count):
                        d, o = uleb(b, o)
                        idx += d
                        _, o = uleb(b, o)
                        if is_method:
                            code, o = uleb(b, o)
                            if code:
                                self.code.append(code)
                        members.add(("m" if is_method else "f", table[idx][1], table[idx][2]))
            sup_name = None if sup == NO_INDEX else self.types[sup]
            self.classes[name] = (sup_name, ifaces, members, flags)

    def static_calls(self):
        b, out = self.b, set()
        for code in self.code:
            p = code + 16
            end = p + 2 * struct.unpack_from("<I", b, code + 12)[0]
            while p < end:
                unit = struct.unpack_from("<H", b, p)[0]
                op = unit & 0xFF
                if unit == 0x0100:
                    p += 2 * (4 + 2 * struct.unpack_from("<H", b, p + 2)[0])
                elif unit == 0x0200:
                    p += 2 * (2 + 4 * struct.unpack_from("<H", b, p + 2)[0])
                elif unit == 0x0300:
                    width, n = struct.unpack_from("<HI", b, p + 2)
                    p += 2 * (4 + (width * n + 1) // 2)
                else:
                    if op in INVOKE_STATIC:
                        out.add(self.methods[struct.unpack_from("<H", b, p + 2)[0]])
                    p += 2 * UNITS[op]
        return out


def dexes(path):
    with zipfile.ZipFile(path) as z:
        for n in sorted(z.namelist()):
            if n.startswith("classes") and n.endswith(".dex"):
                yield Dex(z.read(n))


MAX_LEVEL = 31
ACC_ENUM = 0x4000


def api(path):
    classes = {}
    for c in ET.parse(path).getroot().iter("class"):
        since = int(c.get("since", 1))
        info = {"since": since, "types": {}, "fields": {}}
        for e in c:
            level = int(e.get("since", since))
            if e.tag in ("extends", "implements") and "removed" not in e.attrib:
                info["types"]["L" + e.get("name") + ";"] = level
            elif e.tag == "field":
                info["fields"][e.get("name")] = level
        classes["L" + c.get("name") + ";"] = info
    return classes


def newer(jar, api_versions):
    levels = api(api_versions)
    problems = []
    for d in dexes(jar):
        for cls, (sup, ifaces, members, flags) in d.classes.items():
            info = levels.get(cls)
            if info is None or info["since"] > MAX_LEVEL:
                continue
            name = cls[1:-1].replace("/", ".")
            for t in ([sup] if sup else []) + ifaces:
                if info["types"].get(t, 0) > MAX_LEVEL:
                    problems.append(f"{name}: {t[1:-1].replace('/', '.')} is level {info['types'][t]}")
            if flags & ACC_ENUM:
                for kind, field, ftype in members:
                    if kind == "f" and ftype == cls and info["fields"].get(field, 0) > MAX_LEVEL:
                        problems.append(f"{name}.{field}: enum value of level {info['fields'][field]}")
    for p in sorted(problems):
        print(p)
    print(f"gap newer: {len(problems)} members newer than level {MAX_LEVEL}")
    return 1 if problems else 0



def sdk(path):
    classes = {}
    for c in ET.parse(path).getroot().iter("class"):
        since = int(c.get("since", 1))
        if since > MAX_LEVEL or int(c.get("removed", 99)) <= MAX_LEVEL:
            continue
        supers, members = [], {}
        for e in c:
            level = int(e.get("since", since))
            if level > MAX_LEVEL or int(e.get("removed", 99)) <= MAX_LEVEL:
                continue
            name = e.get("name")
            if e.tag in ("extends", "implements"):
                supers.append("L" + name + ";")
            else:
                members[name] = level
        classes["L" + c.get("name") + ";"] = (supers, members)
    return classes


def key(kind, name, sig):
    return name + sig.split(")")[0] + ")" + sig.split(")")[1] if kind == "m" else name


def members(api_versions, jars, *apks):
    levels = sdk(api_versions)
    platform = {}
    for jar in jars.split(":"):
        for d in dexes(jar):
            for name, (sup, ifaces, members, _) in d.classes.items():
                platform.setdefault(name, (([sup] if sup else []) + ifaces, members))
    missing = defaultdict(set)
    level_of = {}
    for apk in apks:
        app, refs = {}, set()
        for d in dexes(apk):
            for name, (sup, ifaces, members, _) in d.classes.items():
                app[name] = (([sup] if sup else []) + ifaces, members)
            refs |= {("m", *m) for m in d.methods} | {("f", *f) for f in d.fields}

        def walk(cls, first, seen):
            if cls in seen:
                return
            seen.add(cls)
            entry = app.get(cls) or first.get(cls)
            if entry:
                yield cls, entry
                for s in entry[0]:
                    yield from walk(s, first, seen)

        for kind, cls, name, sig in refs:
            if cls.startswith("["):
                continue
            k = key(kind, name, sig)
            level = next((e[1][k] for c, e in walk(cls, levels, set()) if c not in app and k in e[1]), None)
            if level is None or any((kind, name, sig) in e[1] for _, e in walk(cls, platform, set())):
                continue
            label = ("class " if cls not in app and cls not in platform else "      ") + cls[1:-1] + " " + k
            missing[label].add(os.path.basename(apk))
            level_of[label] = level
    for label in sorted(missing, key=lambda m: (-level_of[m], m[6:])):
        print(level_of[label], len(missing[label]), label)
    print(f"gap members: {len(missing)} members of level {MAX_LEVEL} or older are not in the platform")



def apk_gap(apk, *platform_jars):
    app, platform = {}, {}
    refs, static = set(), set()
    for d in dexes(apk):
        app.update(d.classes)
        static |= d.static_calls()
        refs.update(("m",) + m for m in d.methods)
        refs.update(("f",) + f for f in d.fields)
    for j in platform_jars:
        for d in dexes(j):
            for k, v in d.classes.items():
                platform.setdefault(k, v)

    def lookup(cls):
        return app.get(cls) or platform.get(cls)

    def find(cls, kind, name, sig, seen):
        if cls in seen:
            return "unknown"
        seen.add(cls)
        c = lookup(cls)
        if c is None:
            return cls
        sup, ifaces, members, _ = c
        if (kind, name, sig) in members:
            return None
        missing = None
        for nxt in ([sup] if sup else []) + ifaces:
            r = find(nxt, kind, name, sig, seen)
            if r is None:
                return None
            missing = missing or r
        return missing or ("member", cls)

    missing_classes = defaultdict(int)
    missing_members = defaultdict(list)
    for kind, cls, name, sig in refs:
        if cls.startswith("["):
            continue
        r = find(cls, kind, name, sig, set())
        if r is None:
            continue
        if isinstance(r, str):
            if r != "unknown" and r not in app:
                missing_classes[r] += 1
            continue
        owner = first_platform(cls, app, platform)
        if owner is None:
            continue
        prefix = "static " if kind == "m" and (cls, name, sig) in static else ""
        missing_members[owner].append(f"{prefix}{name}{sig if kind == 'm' else ':' + sig}")

    print(f"missing classes: {len(missing_classes)}")
    for c, n in sorted(missing_classes.items(), key=lambda x: (-x[1], x[0])):
        print(f"  {c} ({n} refs)")
    total = sum(len(v) for v in missing_members.values())
    print(f"missing members: {total}")
    for c in sorted(missing_members, key=lambda x: (-len(missing_members[x]), x)):
        print(f"  {c}: {', '.join(sorted(missing_members[c], key=member_key))}")


def member_key(item):
    return item.removeprefix("static ")


def first_platform(cls, app, platform):
    while cls in app:
        cls = app[cls][0]
        if cls is None:
            return None
    return cls if cls in platform else None


def glibc(tv_libs, own_libs):
    tvlibs, ours = tv_libs.split(","), own_libs.split(",")
    def dyn(path):
        return subprocess.run(["readelf", "-W", "--dyn-syms", path], capture_output=True, text=True).stdout.splitlines()
    tv = set()
    for p in tvlibs:
        for l in dyn(p):
            f = l.split()
            if len(f) >= 8 and f[6] != "UND":
                tv.add(f[7].split("@")[0])
    missing = defaultdict(set)
    for p in ours:
        for l in dyn(p):
            f = l.split()
            if len(f) >= 8 and f[6] == "UND" and "@GLIBC_" in f[7]:
                name, ver = f[7].split("@")[0], f[7].split("@")[-1].split(" ")[0]
                if name not in tv:
                    missing[(name, ver)].add(p.rsplit("/", 1)[1])
    for (n, v), users in sorted(missing.items()):
        print(f"{n:28} {v:12} {' '.join(sorted(users))}")


COMMANDS = {"apk": apk_gap, "members": members, "newer": newer, "glibc": glibc}

if __name__ == "__main__":
    if len(sys.argv) < 3 or sys.argv[1] not in COMMANDS:
        sys.exit(__doc__)
    sys.exit(COMMANDS[sys.argv[1]](*sys.argv[2:]))
