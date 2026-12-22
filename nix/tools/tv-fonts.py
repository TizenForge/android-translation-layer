"""Replaces all families of a language in fonts.xml with one family of TV fonts, and prints the files that fonts.xml
no longer names. The weight of a TV font is the number at the end of its name.

Usage: tv-fonts.py <fonts.xml> <device fonts JSON>
"""

import json
import re
import sys


def weight(name):
    number = re.search(r"-(\d+)$", name)
    return number[1] if number else 400


path, fonts = sys.argv[1:]
with open(path) as file:
    text = file.read()
before = set(re.findall(r"[\w-]+\.[ot]t[fc]", text))
with open(fonts) as file:
    for language, names in json.load(file).items():
        lines = "".join(
            f'\n        <font weight="{weight(name)}" style="normal" postScriptName="{name}">{name}.ttf</font>'
            for name in names
        )
        families = list(re.finditer(rf'\s*<family lang="{language}"( variant="\w+")?>.*?</family>', text, flags=re.S))
        if not families:
            sys.exit(f"{language}: no family")
        for family in reversed(families[1:]):
            text = text[: family.start()] + text[family.end() :]
        first = families[0]
        text = f'{text[: first.start()]}\n    <family lang="{language}">{lines}\n    </family>{text[first.end() :]}'
with open(path, "w") as file:
    file.write(text)
print("\n".join(sorted(before - set(re.findall(r"[\w-]+\.[ot]t[fc]", text)))))
