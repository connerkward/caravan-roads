#!/usr/bin/env python3
"""MM-389 test helper: make painted-road chunks "FULL on disk with a neighbour that is not generated".

Reads <world>/data/countryroads/graph.json (export it first: /countryroads graph export), and for every PAINTED ROAD
edge removes from the region files the non-road chunks that touch the road's chunks (every --every'th road chunk),
so loading the road chunk to FULL needs worldgen for that neighbour. Test worlds only: edits region headers in place.
Prints the dropped chunks. Usage: mm389_drop_neighbours.py <world> [--every 1] [--dry-run]
"""
import json, os, struct, sys

def main():
    world = sys.argv[1]
    every = int(sys.argv[sys.argv.index('--every') + 1]) if '--every' in sys.argv else 1
    dry = '--dry-run' in sys.argv
    g = json.load(open(os.path.join(world, 'data/countryroads/graph.json')))
    edges = [e for e in g['edges'] if e['kind'] == 'ROAD' and e['status'] == 'PAINTED']
    road = set()
    per_edge = []
    for e in edges:
        cs = []
        for p in e['polyline']:
            c = (p[0] >> 4, p[2] >> 4)
            if not cs or cs[-1] != c: cs.append(c)
        per_edge.append(cs)
        road.update(cs)
    drop = set()
    for cs in per_edge:
        for i, (cx, cz) in enumerate(cs):
            if i % every: continue
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    n = (cx + dx, cz + dz)
                    if n not in road: drop.add(n)
    by_region = {}
    for cx, cz in drop: by_region.setdefault((cx >> 5, cz >> 5), []).append((cx, cz))
    dropped = 0
    for (rx, rz), cs in sorted(by_region.items()):
        path = os.path.join(world, 'region', f'r.{rx}.{rz}.mca')
        if not os.path.exists(path): continue
        with open(path, 'r+b') as f:
            for cx, cz in cs:
                i = 4 * ((cx & 31) + (cz & 31) * 32)
                f.seek(i)
                if struct.unpack('>I', f.read(4))[0] == 0: continue
                dropped += 1
                if not dry:
                    f.seek(i); f.write(b'\0\0\0\0')
    print(f'{len(edges)} painted edges, {len(road)} road chunks, {len(drop)} neighbour candidates, {dropped} present and '
          + ('would be dropped' if dry else 'dropped'))

if __name__ == '__main__':
    main()
