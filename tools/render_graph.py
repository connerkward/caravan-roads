#!/usr/bin/env python3
"""Render a Caravan Roads graph export (world/data/countryroads/graph.json) as a PNG map: villages and road centrelines.
  python3 render_graph.py <graph.json> <out.png> [--size 1600x900]      (needs Pillow)
North is up (Minecraft z grows southward). Painted roads are bright, planned ones dim.
"""
import argparse
import json

from PIL import Image, ImageDraw, ImageFont

ap = argparse.ArgumentParser()
ap.add_argument("graph"); ap.add_argument("out"); ap.add_argument("--size", default="1600x900")
a = ap.parse_args()
W, H = (int(v) for v in a.size.split("x"))
g = json.load(open(a.graph))
nodes = {n["id"]: n for n in g["nodes"]}
pts = [n["pos"] for n in g["nodes"]] + [p for e in g["edges"] for p in (e.get("polyline") or [])]
x0, x1 = min(p[0] for p in pts), max(p[0] for p in pts)
z0, z1 = min(p[2] for p in pts), max(p[2] for p in pts)
M, TOP = 50, 70
s = min((W - 2 * M) / max(1, x1 - x0), (H - M - TOP) / max(1, z1 - z0))
ox, oz = (W - (x1 - x0) * s) / 2, TOP + (H - M - TOP - (z1 - z0) * s) / 2
xy = lambda p: (ox + (p[0] - x0) * s, oz + (p[2] - z0) * s)

im = Image.new("RGB", (W, H), "#1d2126")
d = ImageDraw.Draw(im)
try:
    font = ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial.ttf", 15)
    title = ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial Bold.ttf", 22)
except OSError:
    font = title = ImageFont.load_default()
for painted in (False, True):
    for e in g["edges"]:
        if (e.get("status") == "PAINTED") != painted:
            continue
        pl = e.get("polyline") or [nodes[e["a"]]["pos"], nodes[e["b"]]["pos"]]
        d.line([xy(p) for p in pl], fill="#e8b04a" if painted else "#7d6f55", width=4 if painted else 2, joint="curve")
for n in g["nodes"]:
    x, y = xy(n["pos"])
    d.ellipse([x - 6, y - 6, x + 6, y + 6], fill="#f2efe6", outline="#1d2126", width=2)
    d.text((x + 9, y - 18), n.get("name", ""), fill="#d9d4c7", font=font)
n_p = sum(e.get("status") == "PAINTED" for e in g["edges"])
d.text((M, 24), f"Caravan Roads graph export: {len(g['nodes'])} villages, {len(g['edges'])} roads "
                f"({n_p} painted, {len(g['edges']) - n_p} planned)", fill="#f2efe6", font=title)
d.text((W - M - 260, H - 34), f"x {x0}..{x1}   z {z0}..{z1}   north up", fill="#6c7078", font=font)
im.save(a.out)
print(a.out)
