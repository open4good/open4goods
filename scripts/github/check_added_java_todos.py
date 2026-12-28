#!/usr/bin/env python3
"""Refuses a TODO or FIXME added to a .java file (AGENTS.md section 5, GOU-5093).

Reads the lines added between two commits only: a marker already on the base commit is not reported, even when
its line number or its file name changes. Prints file:line for each marker found, and exits with 1.
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys

MARKER = re.compile(r"\b(TODO|FIXME)\b")
HUNK = re.compile(r"@@ -\d+(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")


def added_lines(diff: str):
    """Yields (path, line number, text) for each line that a `git diff --unified=0` adds."""
    path, number, removed_left, added_left = "", 0, 0, 0
    # Not splitlines(): it also cuts on form feeds, which would break the line numbers.
    for line in diff.split("\n"):
        # The hunk header gives the number of lines: an added text such as "++ b/x" is not read as a file header.
        if added_left and line.startswith("+"):
            yield path, number, line[1:]
            number += 1
            added_left -= 1
        elif removed_left and line.startswith("-"):
            removed_left -= 1
        elif line.startswith("+++ b/"):
            path = line[len("+++ b/"):].rstrip("\t")
        elif match := HUNK.match(line):
            removed_left = int(match[1] or 1)
            number = int(match[2])
            added_left = int(match[3] or 1)


def added_markers(base: str, head: str) -> list[tuple[str, int, str]]:
    diff = subprocess.run(
        ["git", "-c", "core.quotePath=false", "diff", "--unified=0", "--find-renames", "--no-color", "--no-ext-diff",
         "--src-prefix=a/", "--dst-prefix=b/", base, head, "--", "*.java"],
        check=True, capture_output=True).stdout.decode("utf-8", errors="replace")
    return [(path, number, text.strip()) for path, number, text in added_lines(diff) if MARKER.search(text)]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="base commit of the change")
    parser.add_argument("head", nargs="?", default="HEAD", help="head commit of the change (default: HEAD)")
    args = parser.parse_args()
    markers = added_markers(args.base, args.head)
    for path, number, text in markers:
        print(f"{path}:{number}: {text}")
        print(f"::error file={path},line={number}::TODO or FIXME added: do the work now, or open an issue (AGENTS.md 5)")
    if not markers:
        print("No TODO or FIXME added in the .java files")
    return 1 if markers else 0


if __name__ == "__main__":
    sys.exit(main())
