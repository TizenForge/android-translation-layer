#!/usr/bin/env python3
"""Compares the members that the real apps use and ATL lacks with the known list: gaps.py <gaps.txt> <output of "gap.py members">

gaps.txt has one line "<class> <member>" or "<class> *" for each known gap. A "#" line gives the reason of the lines below it.
"""
import sys


def known(path):
    with open(path) as f:
        return {line.strip() for line in f if line.strip() and not line.startswith("#")}


def found(path):
    with open(path) as f:
        for line in f:
            words = line.split()
            if words[0].isdigit():
                yield " ".join(words[-2:])


def main():
    allowed, gaps = known(sys.argv[1]), set(found(sys.argv[2]))
    classes = {gap.split(" ")[0] for gap in gaps}
    new = sorted(gap for gap in gaps if gap not in allowed and gap.split(" ")[0] + " *" not in allowed)
    closed = sorted(line for line in allowed if line not in gaps and not (line.endswith(" *") and line[:-2] in classes))
    for gap in new:
        print("NEW " + gap)
    for line in closed:
        print("CLOSED %s, delete the line" % line)
    print("app-api: %d missing members, %d new, %d closed" % (len(gaps), len(new), len(closed)))
    return 1 if new or closed else 0


if __name__ == "__main__":
    sys.exit(main())
