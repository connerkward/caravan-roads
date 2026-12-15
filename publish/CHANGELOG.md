# Changelog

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
