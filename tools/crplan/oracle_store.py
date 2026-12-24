#!/usr/bin/env python3
# Conner Ward via Opus 5.5 2026
"""Read caravan-roads' saved site oracles (<world>/data/caravanroads/oracle-<dim>.bin, crsupport/OracleStore) and compare two.

  oracle_store.py dump FILE            fingerprint and per-table counts
  oracle_store.py diff OLD NEW         answers present in both files must be identical; prints counts and every difference
                                       (exit 1 on any difference). Answers only one file has are counted, not errors: a run
                                       searches only the regions it needed.

Format (big-endian, gzip): int MAGIC, int VERSION, int n, n x (UTF key, UTF value), int tables, per table: UTF kind,
int sets, per set: UTF name, int n, n x (long chunk, value). village value: bool present [UTF id, long chunk, int x,y,z];
structure value: int sites, per site: UTF id, bool route, int boxes, boxes x 6 ints. Then int END.
"""
import gzip
import struct
import sys

MAGIC, END = 0x43524F53, 0x454E4421


class R:
    def __init__(self, b):
        self.b, self.i = b, 0

    def take(self, fmt):
        v = struct.unpack_from(fmt, self.b, self.i)
        self.i += struct.calcsize(fmt)
        return v[0] if len(v) == 1 else v

    def utf(self):
        n = self.take(">H")
        s = self.b[self.i:self.i + n].decode("utf-8", "replace")  # Java modified UTF-8; ids are ASCII
        self.i += n
        return s


def village(r):
    if not r.take(">?"):
        return None
    sid = r.utf()
    chunk = r.take(">q")
    return (sid, chunk, r.take(">iii"))


def sites(r):
    out = []
    for _ in range(r.take(">i")):
        sid = r.utf()
        route = r.take(">?")
        boxes = tuple(r.take(">6i") for _ in range(r.take(">i")))
        out.append((sid, route, boxes))
    return tuple(out) or None


def read(path):
    r = R(gzip.open(path).read())
    assert r.take(">i") == MAGIC, "not an oracle store"
    version = r.take(">i")
    fp = {}
    for _ in range(r.take(">i")):
        k = r.utf()
        fp[k] = r.utf()
    tables = {}
    for _ in range(r.take(">i")):
        kind = r.utf()
        val = village if kind == "village" else sites
        t = {}
        for _ in range(r.take(">i")):
            name = r.utf()
            for _ in range(r.take(">i")):
                key = r.take(">q")
                t[(name, key)] = val(r)
        tables[kind] = t
    assert r.take(">i") == END, "truncated"
    return version, fp, tables


def main():
    if len(sys.argv) >= 3 and sys.argv[1] == "dump":
        v, fp, tables = read(sys.argv[2])
        print("version", v)
        for k, x in fp.items():
            print(" ", k, x)
        for kind, t in tables.items():
            print(kind, len(t), "answers,", sum(1 for x in t.values() if x), "found")
        return 0
    if len(sys.argv) == 4 and sys.argv[1] == "diff":
        _, _, a = read(sys.argv[2])
        _, _, b = read(sys.argv[3])
        bad = 0
        for kind in sorted(set(a) | set(b)):
            ta, tb = a.get(kind, {}), b.get(kind, {})
            common = set(ta) & set(tb)
            diff = [k for k in sorted(common) if ta[k] != tb[k]]
            found = sum(1 for k in common if ta[k])
            print(f"{kind}: {len(common)} answers in both ({found} found), {len(diff)} differ; only old {len(set(ta) - set(tb))}, only new {len(set(tb) - set(ta))}")
            for k in diff[:50]:
                print("  DIFF", k, "old", ta[k], "new", tb[k])
            bad += len(diff)
        return 1 if bad else 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main())
