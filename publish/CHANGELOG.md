# Changelog

## 3.13.3
- The Atlas road overlay has a small "Roads: On / Off" button beside the Atlas's own side buttons instead of one on the map, and a clear legend card (road, planned road, sea route, village, port, stop) to the left of the book. Neither covers any part of the map. R still toggles the roads.

## 3.13.2
- The Atlas road overlay is easier to read: road lines get thinner and quieter as you zoom out, planned roads show only when zoomed in, villages are named next to their markers, and nothing sits under the Roads button. The legend moved to a strip under the map so it never covers roads.

## 3.13.0
- New: with Map Atlases on your client, the Atlas map (press M) now shows every village, port and road Caravan Roads knows: built roads as solid lines, planned roads dashed, sea routes in blue. Hover a place for its name. Press R or click the Roads button to hide it. Caravan Roads on your client is optional; the server works without it.
- Server config `atlasOverlay` (default on) turns the sending off.

## 3.12.19
- A road mended over water uses the wood of the land around it (acacia in savanna, jungle wood in jungle and so on) instead of always spruce.

## 3.12.17
- Roads now keep clear of the buildings of the village they lead to, and roads avoid Small Ships water instead of bridging it. Both were off before and are on now.

## 3.12.9
- Trees no longer grow over the road where a wagon has to pass: trunks and low leaves are cleared to a wagon's width and height. Log walls and fences are left alone.
- Roads near the world spawn are finished even when the server was too busy to load a chunk in time.
- Fixed a failure when a road's fallback route led to a village that is not on the map.

## 3.12.4
- No more roads leading to a village that never generated.
- Fixed crashes and stalls while roads are planned in new terrain.
- Roads that meet water are bridged to the far shore, and roads end at a town's street or gate.

## 3.12.3
- Roads to villages whose real layout was already generated are no longer dropped by a CancellationException.

## 2.11.1
- Loads the converted-world ground table before spawn generation, and clears it on stop.
- Farmsteads are only built on real wheat fields, with a cached village search.
- Mixin hooks into Country Roads are now required (the mod fails fast with a clear log line if Country Roads changes).
- New config keys are written to the default config file.

## 2.11.0
- Farmsteads (config `farmsteads`, default on): every lone wheat field Country Roads plans gets one small farmhouse, built from the nearest village's own building set, and a farmer villager. Set `farmsteads` to `false` to turn this off.

## 2.10.0
- Roads are refused when too much of their path lies over water in converted worlds (config `keepWaterRefusePercent`).

## 2.9.1
- Roads stay out of Lost Cities city chunks (`lostCitiesKeepOut`, no-op without Lost Cities).
- Road columns planned far above or below the real ground are not painted, which removes "viaducts to nowhere" (`roadHeightGuard`).

## 2.9.0
- Optional spawn gate (`spawnGateNoWait`, off by default): chunks near spawn do not wait for Country Roads to compute road plans, which cuts first boot time on large worlds.

## 2.8.0 and earlier
- Road graph capture, tiered road thinning, extra road destinations, wayside structures, street elements, spawn roads, the add-on API and `/countryroads graph` commands. See the repository CHANGELOG for the full history.
