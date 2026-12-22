#!/usr/bin/env python3
"""Compares two APKs byte for byte and, when they differ, says which entries differ.

Exit status: 0 identical, 1 different, 2 a file could not be read. The verdict is the comparison of the whole files;
the entry list only explains it and never turns a difference into a pass.
"""
import hashlib
import io
import struct
import sys
import zipfile

FIELDS = ("CRC", "file_size", "compress_size", "compress_type", "date_time", "extra", "external_attr", "flag_bits")


def stored_bytes(data, info):
    """The entry as it lies in the file: local header (with its alignment padding) and the still compressed data."""
    start = info.header_offset
    name_length, extra_length = struct.unpack("<HH", data[start + 26:start + 30])
    return data[start:start + 30 + name_length + extra_length + info.compress_size]


def differences(first, second):
    """Lines that describe how the two zip files, given as bytes, differ entry by entry."""
    with zipfile.ZipFile(io.BytesIO(first)) as a, zipfile.ZipFile(io.BytesIO(second)) as b:
        entries_a, entries_b = a.infolist(), b.infolist()
    names_a, names_b = [i.filename for i in entries_a], [i.filename for i in entries_b]
    by_a, by_b = {i.filename: i for i in entries_a}, {i.filename: i for i in entries_b}
    lines = [f"only in the first: {n}" for n in names_a if n not in by_b]
    lines += [f"only in the second: {n}" for n in names_b if n not in by_a]
    for name in names_a:
        if name not in by_b:
            continue
        x, y = by_a[name], by_b[name]
        changed = [f"{f} {getattr(x, f)!r} != {getattr(y, f)!r}" for f in FIELDS if getattr(x, f) != getattr(y, f)]
        if not changed and stored_bytes(first, x) != stored_bytes(second, y):
            changed = ["local header or compressed data"]
        if changed:
            lines.append(f"differs: {name}: {', '.join(changed)}")
    if [n for n in names_a if n in by_b] != [n for n in names_b if n in by_a]:
        lines.append("the entries are in a different order")
    if not lines:
        lines.append("every entry is the same; the difference is outside the entries (central directory, padding or signing block)")
    return lines


def main(argv):
    if len(argv) != 2:
        print("usage: compare_apks.py first.apk second.apk", file=sys.stderr)
        return 2
    try:
        contents = []
        for path in argv:
            with open(path, "rb") as f:
                contents.append(f.read())
        for path, data in zip(argv, contents):
            print(f"sha256 {hashlib.sha256(data).hexdigest()}  {len(data)} bytes  {path}")
        if contents[0] == contents[1]:
            print("IDENTICAL")
            return 0
        print("DIFFERENT")
        for line in differences(*contents):
            print(line)
        return 1
    except (OSError, zipfile.BadZipFile) as error:
        print(f"cannot compare: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
