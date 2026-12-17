# Caravan Roads

**A server-side add-on for Country Roads (by Profet, on CurseForge) that turns its
village road network into a persisted, queryable graph with a public add-on API.**

Mod id `caravanroads` · version **2.11.1** · Minecraft **1.21.1** · NeoForge **21.1.x** (built against 21.1.268) ·
requires **Country Roads** (official `1.0.0-beta.10` NeoForge build)

---

## What it does

Country Roads procedurally connects villages with real, terrain-following roads. Caravan Roads
**watches it do that** and records the result as a graph you — or another mod — can query:

- **Nodes** — every village Country Roads routes to (id, position, name, structure tag).
- **Edges** — every road, with its **real centreline polyline**, length, sign distance, a
  shared-corridor flag, and a status (`PLANNED` → `PAINTED`).
- **Persistence** — the graph is world save data and can optionally be exported to
  `world/data/countryroads/graph.json` for external tools (`exportJson`, off by default).
- **A public add-on API** (`dev.connerward.caravanroads.api`) — other mods register a `RoadAddon`,
  receive graph-change callbacks, query routes/service-tiers/gaps, and inject their own endpoints.

With default config it is mostly an **observer**: Country Roads generates and paints roads exactly as before,
with a graph on the side. The one default-on feature that adds content is `farmsteads` (a farmhouse and a farmer beside each
lone wheat field); set `"farmsteads": false` to turn it off. The opt-in config keys below (`roadDestinations`, `roadTiers`,
`villageConnectChance`, `streetElements`) do change where Country Roads routes. One runtime change is
always on: Country Roads' road-column lookups no longer wait on the server thread for chunks that are
still generating (`RoadColumnsNoLoadMixin`, 2.1.0, merged at `0d99ee3d`; see CHANGELOG).

## Why it's an add-on, not a fork

Caravan Roads ships **none** of Country Roads' code. It depends on the real, unmodified Country
Roads jar and hooks into it with [Mixins](https://github.com/SpongePowered/Mixin) on Country Roads'
own classes (`caravanroads.mixins.json`):

| Mixin | Hooks | Does |
|---|---|---|
| `RoadNetworkCaptureMixin` | `planWithRetries` return (primary edges only) | captures nodes + edge polyline |
| `PlannerSignMixin` | `Planner.decorate` | captures the realised sign distance |
| `RoadPainterDecorMixin` + `RoadPainterSignMixin` | decor / hanging-sign painting | captures each sign's block position and edge |
| `ChunkDataHooksPaintMixin` | `ChunkDataHooks.saved` at `HEAD` | flips edges to `PAINTED` on save/load |
| `ChunkEvent.Load` subscriber (event, not a mixin) | chunk generated or loaded | flips edges to `PAINTED` once every chunk of the edge has road data (`3e635322`, merged `08661abe`) |
| `RoadNetworkDestinationsMixin` | `RoadNetwork` constructor | `roadDestinations` / `roadTiers` extra destinations |
| `RoadNetworkThinningMixin` + `RoadNetworkInvoker` | `RoadNetwork.plan` | `roadTiers` thinning; invoker for endpoint routing |
| `VillageOracleStreetMixin` | `VillageOracle.isStreet` | `streetElements` |
| `RoadColumnsNoLoadMixin` | `RoadColumns.at` / `mark` | no wait on generating chunks (2.1.0) |
| `VillageOracleTownMixin` + `StreetBandsAccess` | `VillageOracle.lambda$footprint$11` return, `lambda$footprint$14` return | `roadsEndAtGates` / `villageStreetsAreRoad`: canal-towns gate passages as door columns, town streets as street band |
| `RoadNetworkPieceGuardMixin` | `RoadNetwork.mask` return | `spareDestinationPieces`: clears road-mask columns on destination pieces |
| `CampsWaysideMixin` | `Camps.<init>` return, `Camps.variant` head | `waysideStructures`: listed structures take Country Roads' wayside spot beside a road when the spot's biome is in their biome tag |

NeoForge 1.21.1 runs on Mojang names, so the build needs no reobf or refmap: `./gw build` (JDK 21,
ModDevGradle) emits the ship jar plus `caravanroads-api.jar` (stable name, no version) for compile-only consumers. Put the
Country Roads jar in `libs/` first (it is All Rights Reserved and not redistributed here).

**Water edges.** Other mods can publish port-to-port `WATER` edges, water-adjacent villages and extra node tags into
the same graph (`EndpointApi.addNodeTags`).
The shared ids, SavedData names and API are in [`docs/GRAPH_CONTRACT.md`](docs/GRAPH_CONTRACT.md).

## Install

1. Install NeoForge 21.1.x for Minecraft 1.21.1.
2. Put **Country Roads** (official `1.0.0-beta.10` NeoForge build, CurseForge only: it is not on Modrinth and not redistributable) and **Caravan Roads** both in your server's `mods/` folder.
3. Start the server. Look for `Caravan Roads loaded — graph capture add-on for Country Roads`.

Server-side. Clients don't need it (safe to run client+server, but it does nothing client-side).

## Commands

```
/countryroads graph status     # node/edge counts and paint progress
/countryroads graph export     # write world/data/countryroads/graph.json now
/countryroads graph backfill   # recover edges in the background (thread Caravan-backfill); counts go to the log
/countryroads noload status | mark <x> <z> | isroad ...   # 2.1.0 no-wait counters and checks
/countryroads shipgate [true|false]                        # 2.3.0 ship-water gate (trial, off by default; -Dcaravanroads.shipWaterGate=true)
/countryroads shipgate trial <x0> <z0> <x1> <z1>           # plan every road in the box gate off and on, no chunks -> world/data/countryroads/shipgate-trial.json
/countryroads spawngate [true|false] | radius <blocks>    # 2.9.0 spawn gate (off by default): status, toggle, radius
```

Ship-water gate (2.3.0, trial, **off**): with it on, Country Roads' router may not step into a 16-block cell over
water 8 wide and 3 deep (a Small Ship lane), and a finished plan whose bridge stands over such water is re-planned
around it (up to 8 times) or dropped. On the fullstack-preview window it drops 6 of 15 roads and cuts off 6 villages:
`docs/experiments/2026-12-05-road-ship-water.md`.

## Config

`config/countryroads-caravan.json` (hot-reloadable):

| Key | Default | Meaning |
|---|---|---|
| `captureGraph` | `true` | record nodes/edges as Country Roads plans them |
| `exportJson` | `false` | write `graph.json` (async, throttled to 1 per 600 ticks; debug/tooling only) |
| `backfill` | `true` | recover edges from regions generated before this add-on was installed |
| `injectionReach` | `2000` | auto-connect reach for injected endpoints (blocks) |
| `waterAnchorScan` | `48` | bounded scan for a PORT node's adjacent water body |
| `spurPainting` | `false` | **v1: physical spur painting is disabled** (see limitations) |
| `roadDestinations` | `[]` | extra structures Country Roads routes + paints roads toward (see below) |
| `villageConnectChance`, `roadTiers` | `1.0`, `{}` | tiered network thinning (see below) |
| `streetElements` | `[]` | jigsaw element id prefixes Country Roads treats as street pieces, so a road ends at a street or gate (used for modded towns and forts) |
| `spareDestinationPieces` | `true` | no road, verge, bank or fill on or within 2 blocks of a `roadDestinations`/`roadTiers` structure's pieces; the road stops at its edge (acts only when destinations are listed) |
| `waysideStructures` | `[]` | structure ids placed on Country Roads' wayside spot (about 20 blocks beside a road of 500+ blocks, about one per 1,250 blocks of road) instead of a camp, when the spot's biome is in the structure's own biome tag. Needs a structure set whose path starts with `abandoned_camp` (e.g. Vanilla Backport) and Country Roads' `waysideCamps`. Remove the structure from its own set (datapack) for roadside-only placement |
| `portKeepOutRadius` / `portKeepOutElements` | `0` / `[]` | keep roads this many blocks away from waterside pieces (pool-element id prefixes you list); 0 = off |
| `destinationBuildingsAreObstacles` | `false` | the coarse route also avoids the building pieces of a destination's own ends |
| `drawbridgeController` | `true` | operates Create drawbridges listed in `<world>/data/caravanroads_drawbridges.json`; does nothing without that file |
| `sablePlotSkip` | `true` | ignore Sable's far-out physics plot grid when Country Roads plans; no-op without Sable |
| `lostCitiesKeepOut` | `true` | no road in a Lost Cities city chunk; no-op without Lost Cities |
| `lostCitiesRouteAround` | `true` | roads are planned round city chunks (1-chunk margin) instead of through them; a plan that cannot get round (still inside, or detour over 2x) is dropped and logged; a run left touching a city side is cleared at paint time; no-op without Lost Cities |
| `roadHeightGuard` (+ `Above`, `Below`, `MinRun`) | `true` (16, 16, 24) | skip road columns planned far above or below the real surface (viaduct guard) |
| `roadsEndAtGates`, `villageStreetsAreRoad` | `false` | needs the canal-towns mod; roads end at its town gates / follow its streets |
| `keepGroundSampling`, `keepWaterRefusePercent`, `keepNoPaintOnWater` | `true`, `25.0`, `true` | only act when `<world>/data/keepmask_ground.bin` exists (converted worlds); otherwise no-ops |
| `keepEdgeBufferChunks` | `8` | nothing placed within this many chunks (either side) of the kept/new chunk boundary; 0 = off; needs `keepmask_ground.bin`; a road reaching the band is cut there (clean end outside it), not dropped |
| `farmsteads` | `true` | **adds content**: a small farmhouse (built from the nearest village's own templates) and one farmer villager beside each lone wheat field Country Roads plans. Set `false` for an observer-only install |
| `farmsteadLoneOnly`, `farmsteadVillageSearch`, `farmsteadMaxRange` | `true`, `64`, `3` | farmstead tuning: only fields outside villages, chunks searched for the style village, largest ground height spread |
| `spawnRoadRadius` | `0` | build the roads within this many blocks of spawn at world creation, in the background (0 = off) |
| `spawnRoadTickets` | `6` | chunks generated at a time for spawn roads |
| `spawnRoadTimeoutTicks` | `1200` | give up on a spawn-road chunk ticket after this many ticks |
| `spawnGateNoWait` | `false` | 2.9.0, MM-223: chunks within `spawnGateRadius` of spawn do not wait for Country Roads to compute road plans (their roads are painted in afterwards by its retrofit, a wayside camp there may be skipped); fresh a fresh world boots in about 30 s instead of about 790 s. Live: `/countryroads spawngate true` |
| `spawnGateRadius` | `256` | radius in blocks (square) for `spawnGateNoWait`, around the climate spawn point and the world spawn |

### Tiered priority — keeping the network from getting too big

Country Roads connects *every* village (and every destination you add) by proximity, which can get
dense. Caravan Roads adds **priority tiers**: each structure gets a **keep-chance**, and every road
is kept or dropped by a deterministic per-edge roll (seeded off the edge, so the same roads persist
across reloads). An edge's chance is the **minimum** of its two endpoints' chances — so a
village↔ruin road is as rare as ruins.

```json
// config/countryroads-caravan.json
"villageConnectChance": 0.65,          // villages + anything unlisted; 1.0 = stock (every village)
"roadTiers": {                          // structure id -> keep-chance (also registers it as a destination)
  "somemod:hamlet": 0.50,               // lived-in / villager structures
  "minecraft:ruined_portal": 0.25,      // ruins
  "minecraft:pillager_outpost": 0.12    // dungeon / raid / hostile
}
```

Priority order falls out of the chances: villages highest, then settlements, ruins, dungeons. Keys
of `roadTiers` are added as destinations automatically (no need to also list them under
`roadDestinations`). Default (`villageConnectChance` 1.0, empty `roadTiers`) is exact stock behaviour.

**Trade-off:** thinning is independent per edge, so at low chances some places can end up unconnected
— that's the cost of a smaller network. (A future "keep-connected backbone" mode could avoid orphans.)

### Settlement gate / entrance (for content mods)

Caravan Roads publishes **where a road enters each settlement** so a *content* mod can build there —
it does not place buildings itself (a roads mod shouldn't own stables/inns). Each road-connected
`GraphNode` exposes:

```java
Optional<BlockPos> gate();                    // the road-entry point just outside the village
Optional<Direction> gateFacing();             // which way the road leaves the village
```

A consumer registers a `RoadAddon`, reacts to `onPathReady` / `onGraphChanged`, reads `graph.node(id)
.gate()`, and places its own structure there. A content mod (an inn, a stable) can use this to build at the road entrance of each village.

### Routing roads to your own structures

By default Country Roads connects anything in the `#minecraft:village` structure tag (plus a built-in
modded-village list). To make it build roads to **other** structures — a trading post, a tower, a
modded landmark — list their structure ids:

```json
// config/countryroads-caravan.json
"roadDestinations": ["minecraft:pillager_outpost", "mymod:trading_post"]
```

Country Roads then plans and **physically paints** real roads toward those structures, exactly like
it does for villages — **without** touching the `#minecraft:village` tag, so villager spawns, raids,
and other village-tag behaviour are unaffected. Takes effect on world (re)load. The structure must use
`RandomSpreadStructurePlacement` (villages, outposts, and most scattered structures do) so Country
Roads' locator can find it. This is opt-in: an empty list is exact stock behaviour.

## For mod developers

```java
RoadAddons.register(new RoadAddon() {
    public String id() { return "mymod"; }
    public void onGraphChanged(ServerLevel level, Set<String> nodes, Set<String> edges) { ... }
});

// Query the graph:
CaravanCore core = CaravanCore.get();
RoadGraphView graph = core.graph(level);
EndpointApi endpoints = core.endpoints(level);   // register/auto-connect endpoints
```

See `dev.connerward.caravanroads.api` for the full surface (`RoadGraphView`, `PathView`,
`EndpointApi`, `ServiceTier`, `RoadHit`, `Gap`, …).

## Known limitations (v1)

- **Endpoint spur painting is off.** Injected endpoints are *routed* and persisted as `PLANNED`
  graph edges (with a real terrain-aware polyline), but the physical road blocks are not laid yet —
  that reuses Country Roads' Surveyor's Stake state machine, which a future release will drive.
- **Overworld only** — Country Roads plans roads in the overworld, so that's what's captured.
- **Late-planned edges never flip.** An edge planned after all its chunks already exist is not
  backfilled from loaded/disk chunks, so it stays `PLANNED` (`docs/TODO.md`).
- **Routes are ROAD-only.** `route` / `reachable` do not search `WATER` edges.
- **Abridged bridge integration** was tried and thrown away (`1ba03de6`; `docs/TODO.md`).

## Building

```bash
# Country Roads is not on Maven — drop its jar into libs/ first:
cp countryroads-1.0.0-beta.10-1.21.1-neoforge.jar libs/
./gw build          # JDK 21 (gw sets JAVA_HOME; override with JAVA21_HOME)
# -> build/libs/caravanroads-neoforge-1.21.1-2.11.1.jar + caravanroads-api.jar
./gw test           # PaintIndexTest
```

## License

MIT (this add-on). Country Roads is by **Profet** and is a separate, required dependency — its code
and assets are not included here and remain its author's property.
