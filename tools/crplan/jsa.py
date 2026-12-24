#!/usr/bin/env python3
"""Classify jstack dumps: for each Country Roads planner/scan/backfill thread, bucket its stack by the first matching marker."""
import sys, glob, re, collections
MARKS = [("noise-math", r"ImprovedNoise|DensityFunctions|NoiseChunk|BatchColumns|NormalNoise|PerlinNoise|BlendedNoise"),
         ("column-store", r"ColumnStore"), ("terrain-sampler", r"TerrainSampler"),
         ("router-A*", r"route\.Router"), ("planner", r"plan\.Planner"), ("docking", r"Docking"),
         ("village-oracle", r"VillageOracle"), ("structure-oracle", r"StructureOracle"),
         ("other-mods", r"tradewind|ports\.|canaltowns|cliffvillages"), ("waiting", r"parking|Object.wait|CompletableFuture|LockSupport")]
cnt = collections.Counter(); sub = collections.Counter(); tot = 0
for f in sorted(glob.glob(sys.argv[1] + "/*.txt")):
    for blk in re.split(r"\n\n", open(f).read()):
        m = re.match(r'"(CountryRoads-(planner|scan)[^"]*|Caravan-backfill|CountryRoads-sampler[^"]*)"', blk)
        if not m: continue
        role = m.group(1).split("-")[1] if m.group(1).startswith("Country") else "backfill"
        role = re.sub(r"\d+", "", role)
        if "RUNNABLE" not in blk: cnt[(role, "idle/blocked")] += 1; continue
        tot += 1
        for name, rx in MARKS:
            if re.search(rx, blk): cnt[(role, name)] += 1; break
        else: cnt[(role, "other")] += 1
        if "noise-math" and re.search(MARKS[0][1], blk):
            for fr in blk.splitlines():
                if "countryroads" in fr or "caravanroads" in fr:
                    sub[re.sub(r"\(.*", "", fr.strip())[3:]] += 1; break
for k, v in sorted(cnt.items(), key=lambda kv: (kv[0][0], -kv[1])): print(f"{k[0]:10s} {k[1]:16s} {v}")
print("\nnoise-math samples, first countryroads/caravanroads frame:")
for k, v in sub.most_common(8): print(f"  {v:4d} {k}")
