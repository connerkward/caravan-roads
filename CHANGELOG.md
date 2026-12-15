# Changelog

## 2.11.3 - 2026-12-15 - Country Roads' village oracle honours canal-towns' start veto (MM-D511 Q207)

- `oracleHonorsStartVeto` (default **on**). `VillageOracle.tryGenerate` predicts villages via `findValidGenerationPoint`, so canal-towns'
  `Structure.generate` veto (keep-area buffer, major-structure spacing, ocean-adjacent, noFloatOnWater) never ran for road planning and
  roads ended at village spots that were cancelled. `VillageOracleVetoMixin` now runs each predicted start through canal-towns'
  public `StartVeto.check` (soft link, `crsupport/CanalVeto`; no canal-towns = no veto), inside `FastHeights.with`, and a vetoed
  start counts as a failed generation (the set's next entry is tried, as with INVALID_START). Razed villages are not vetoed: a razed
  ruin still counts as a village for roads. Needs canal-towns 0.2.64+.

## 2.11.2 - 2026-12-15 - one sea rule for roads over water (MM-D511 Q211)

- `seaRules` (default **on**; `seaMaxBridgeSpan` 64, `seaJoinGap` 12, `seaOpenWidth` 48). A road over water is a bridge along its whole
  length in kept and new chunks (fill, causeway and boardwalk points over water become bridge points, deck lifted 3 above the water);
  a crossing longer than 64 blocks (dry gaps up to 12 count as water) refuses the road; real water wider than 48 in every
  direction is open sea for the router in kept chunks; painter never lays a ground column on water. `crsupport/SeaRule` (+ tests),
  `PlannerSeaRuleMixin`, `TerrainSamplerKeepMixin`, `RoadPainterHeightGuardMixin`.

## 2.11.1 — 2026-12-15 — keep-ground load order, farmstead fixes

- Load the keep-ground table in `ServerAboutToStart` (before spawn generation) and clear it on stop; farmsteads only on real fields, cached village search, cheap `inVillage`; keep mixins `require=1` and log; new keys in the default config.

## 2.11.0 — 2026-12-15 — farmsteads on lone wheat fields (MM-D507 Q193)

- `farmsteads` (default **on**, `farmsteadLoneOnly` on, `farmsteadVillageSearch` 64 chunks, `farmsteadMaxRange` 3): every wheat
  field Country Roads plans (`FieldPlanner.plan`, observed by `FieldPlannerFarmsteadMixin`) that lies in no village's piece boxes
  gets one small farmhouse beside it, next to its road, and one farmer villager bound to a composter (the house's own, else one
  placed at the door). The house is a small bed house of the CLOSEST village's own template set (start pool, then pool names,
  then structure id, then vanilla plains; `farmstead/FarmStyle`), placed through its pool element. Site rules as civ-layer growth
  (MM-D508): no water within 2 blocks, ground range <= 3, sloped fill/cut round the pad, no vertical walls. Door faces the road
  (or the field), short dirt path to the road. Deterministic per field (`FarmsteadRules`), once per field (`FarmsteadData`
  saved data). `farmstead/Farmstead` runs one field per 40 ticks on the server thread, only in loaded chunks.

## 2.9.1 — 2026-12-14 — roads stay out of Lost Cities, no viaducts over flat ground

- `lostCitiesKeepOut` (default **on**, no-op without Lost Cities): no road column is painted in a chunk Lost Cities
  generates as a city chunk (`ILostCities.getLostInfo(level).getChunkInfo(cx, cz).isCity()`, reached by reflection, so
  there is no hard dependency). The road ends at the city edge. `RoadNetworkLostCitiesMixin`, `crsupport/CityGuard`,
  `crsupport/LostCitiesBridge`. Lean-server check (seed 3587580010743481322, Lost Cities `zone`): 194 dirt_path columns on
  12 city chunks with 2.9.0, 3 with 2.9.1.
- `roadHeightGuard` (default **on**; `roadHeightGuardAbove` 16, `roadHeightGuardBelow` 16, `roadHeightGuardMinRun` 24):
  before a chunk is painted, ordinary road-core columns (kind 0, not a village door connector) planned more than 16 above
  or below the chunk's real surface (`Canvas.surface`), in a connected patch of 24+ columns, are not painted. Country
  Roads plans heights from the generator's noise estimate; where the final terrain differs (Tectonic + Lost Cities zone
  chunks, chunks converted from an older world) `RoadPainter.road0` turned the column into a bridge with a pier column
  to a road 50 blocks over flat ground (the "viaduct to nowhere" at 1479 77 -905). Planned bridges, walkways, tunnels and
  short gaps (ravines) are untouched. `RoadPainterHeightGuardMixin`, `crsupport/HeightGuard`.

## 2.9.0 — 2026-12-14 — spawn gate (flag off, MM-223)

- `spawnGateNoWait` (default **off**, live: `/countryroads spawngate <true|false>`, `/countryroads spawngate radius <blocks>`;
  `spawnGateRadius` default 256): for chunks within the radius of spawn, Country Roads' `RoadNetwork.plansReady` answers
  "not ready" on chunk workers until the same call has finished once in the background (`caravanroads-spawngate` thread),
  instead of computing the region's plans (and the oracle scan up to ~7 km) synchronously; and `RoadGate.camp` /
  `RoadGate.masks` do at once what Country Roads' 2 s wait cap does (wayside camp optional, roads deferred to its
  retrofit), because `prepareLevels` waits on spawn tickets, which that cap never sees. Planning is unchanged.
  Fresh a fresh world: Done 31.3 s with the flag on vs 786.4 s off. `RoadNetworkSpawnGateMixin`, `RoadGateSpawnMixin`,
  `RoadGateAccess`, `crsupport/SpawnGate`, `crsupport/SpawnArea`. Evidence: docs/experiments/2026-12-14-mm133-worldgen-profile.md (MM-223 section).

## 2.8.0 — 2026-12-09 — gate follow-ups (flags still off)

- Gate floor: canal-towns 0.2.26 plans each gate's passage floor at generation (stored in the wall piece, used when placing, returned by `TownRoads.gates()` as `floorY`); the connector now meets the gate floor (1 block step instead of a gap and a 2-block step).
- River-facing gates: the town's own bridge pieces no longer block the dock search, and the search reaches 128 blocks (was 56) for a town.
- Gate choice: a gate facing away from the partner sorts 400 later, a gate another road already left by 150 later; `PlannerGateMixin` stops `Planner.sameWay` splicing a second road onto a trunk while the gated town has a free gate.
- The city piece's box is replaced by the box of its walk columns in the footprint's `pieces` as well as `others`.
- Graph: with `roadsEndAtGates`, a gated town's node `gate()` / `gateFacing()` are the real gate (centre column, floor y) the first captured edge leaves by.

## 2.7.0 — 2026-12-09 — canal-towns gates and streets as roads (flags off)

### Added
- `roadsEndAtGates` (default **off**): a canal-towns town with wall gates is docked only at a gate. `VillageOracleTownMixin`
  replaces the cached `VillageOracle.footprint` of the town with a copy whose `doorCols` hold each gate passage (so Country
  Roads paints road there, inside the wall piece box), and `DockingKeepOutMixin` hands `Docking.connect` the gate centres
  as the only dock columns.
- `villageStreetsAreRoad` (default **off**): the town's streets, market, canal bridges and bank paths are added to the
  footprint's `StreetBands`, so a road docks on a street and follows it (Country Roads never paints road on a band column)
  instead of painting a parallel path; the dock search may enter those columns although they lie in the town's piece box.
- Needs canal-towns 0.2.25+ (`io.github.connerkward.canaltowns.TownRoads`, read by reflection). Tests: `TownRoadsRuleTest`.

## 2.6.0 — 2026-12-09 — drawbridge controller on, Sable ships

### Changed
- `drawbridgeController` defaults to true (Conner, Q73 A). The next-world config already sets it; a config file
  without the key now inherits ON.

### Added
- Sable sub-level ships (Create Atmospherics / Aeronautics) open drawbridges: a sub-level whose world box meets the
  approach box and that moves (> 0.5 blocks/s) or has an entity inside its box counts as a vessel; any sub-level in the
  swing box holds the bridge open and refuses a lever close. Soft dependency (`SableShips`, reflection), no Sable = no change.
  Rules `DrawbridgeRules.boxesIntersect` / `shipIsVessel`, tests in `DrawbridgeRulesTest`.

## 2.5.3 — 2026-12-06 — bridge-keeper levers

### Added
- Drawbridge records may list `levers` (one per bridgehead). A lever ON holds the bridge open until a lever turns it
  OFF; boats still open it either way, and a lever-held bridge does not close after a boat. The levers are kept in
  step: pulling one throws the others. A pull that cannot be obeyed (someone on the deck when opening, something in
  the swing space when closing) is refused: the levers go back and the player who pulled is told why in chat.
  Rules `DrawbridgeRules.leverPulled` / `wantOpen`, tests in `DrawbridgeRulesTest`. Flag `drawbridgeController`
  still default false.
- Chat refusals name who is in the way by display name ("Tester", "Cow"), not registry id; the log keeps ids.

## 2.5.2 — 2026-12-06 — drawbridge controller fixes from the in-game check

### Fixed
- Fish, squid, axolotls, bats and small flyers (butterflies, bees, parrots: `FlyingAnimal`) no longer hold a
  drawbridge open or shut, or a road gate open. A Naturalist butterfly hovering in the swing space delayed a close.
- A drawbridge whose leaves are out of step (one up, one down; a signal reached one gearshift only) is now seen as
  `SPLIT` and the odd leaf is pulsed back. Records may list `closedProbes` / `openProbes`, one per leaf.
- A pulse whose redstone block sat in an unloaded chunk when the pulse ended is retried instead of dropped, and a
  leftover redstone block at a pulse position (restart inside a pulse) is removed before the next pulse.
- Rules in `bridges/DrawbridgeRules`, tests in `DrawbridgeRulesTest`. Evidence:
  `docs/experiments/2026-12-05-bridge-designs.md` ("In-game check with a real client").

## 2.5.0 — 2026-12-06 — drawbridge controller (off by default)

### Added
- `bridges/Drawbridges`: a server ticker that opens a Create drawbridge for a boat with someone aboard in its approach
  box, shuts fence gates on the road ramps first (never on someone standing in one), and closes it after the boat has
  gone and nothing is in the swing space. Bridges are listed in `<world>/data/caravanroads_drawbridges.json`.
  Commands `/countryroads drawbridge status|reload` (and `precip`, a test hook).
- Config `drawbridgeController` (default **false**). With it off, nothing runs.

## 2.4.0 — 2026-12-05 — port keep-out

### Added
- **`portKeepOutRadius`** (default 16; 0 = off) and **`portKeepOutElements`** (default: modded dock head,
  piers, jetties, moles, quay runs, navy quays). No road column is painted within the radius (horizontal) of a
  waterside piece of any village Country Roads plans around, or of a box registered through the new
  **`api.KeepOutApi`** (ports-mod registers its planned and placed ports). `DockingKeepOutMixin` makes a road dock on a
  street band column outside the keep-out, so it joins the town's land-side streets; if a town has none, the road
  stops at the keep-out edge. Log: `CR-KEEPOUT`. Evidence: `docs/experiments/2026-12-05-port-keepout.md`.

## 2.2.0 — 2026-12-05 — wayside structures

Version bump; also ships the "Unreleased" entries below.

### Added
- **`waysideStructures`** (default empty = stock). Country Roads' wayside-camp spot (`plan/Camps`: one spot about 20
  blocks beside a planned road of 500+ blocks, about one per 1,250 blocks of road, placed during `structure_starts`
  from the road plan) is the one placement that knows where roads will be. `CampsWaysideMixin` tries the listed
  structures first in `Camps.variant`: the first whose own biome tag holds the spot's biome is placed instead of a
  camp, with Country Roads' own road-clearance check. Needs a structure set whose path starts with `abandoned_camp`
  (Vanilla Backport) so the spot is active; the log says so at world load. Pack use: Treasures of the Dead's skull
  merchant house beside roads (DECISIONS 2026-12-05 20:57 D1).

## Unreleased — roads join destination streets and lanes

### Changed
- **`spareDestinationPieces` spares streets.** Before this change, road was cleared within 2 blocks of every piece of a
  destination, street pieces included, so roads stopped 3–31 blocks short of a town's streets.
  - **Building pieces:** road is now cleared only on the box itself. Margin 0 is Country Roads' own village margin, and
    it is what its connector search assumes.
  - **Street pieces:** road is kept within 1 block of the street band. This keeps kerbs, steps and props clear.
  - Pure `PieceGuard`, unit-tested.
  - Evidence (`docs/experiments/2026-12-05-road-joins-lanes.md`): joins went from 4 of 13 to 11 of 11, with 0 road
    columns in buildings and 0 piled fill.

### Added
- **`streetElements` exclusions.** An entry starting with `!` marks matching pool elements as not streets, and it wins
  over a match (`StreetRule`, unit-tested). Example: `"mymod:navy_outpost/lane"` together with
  `"!mymod:navy_outpost/lane_end_"`.

## Unreleased — roads stop at destination pieces

### Fixed
- **Country Roads no longer piles dirt on a road destination's own buildings** (`spareDestinationPieces`, default
  `true`; acts only when `roadDestinations`/`roadTiers` list something). Country Roads paints after a chunk's structures
  are placed and takes the highest solid block in a column as ground, so a connector that crossed a destination's piece
  laid dirt path and packed mud on walls and floors (modded fort gates, listed as a street in the pack's
  `streetElements`: 35 columns at 3 outposts). `RoadNetworkPieceGuardMixin` clears every road-mask column on or within
  2 blocks of a destination piece (Country Roads' own structure rule, pure `crsupport/PieceGuard`, unit-tested). Routing
  is unchanged; the road stops at the structure's edge. Evidence: `docs/experiments/2026-12-05-road-fill-on-structures.md`.

## Unreleased — spawn roads

### Added
- **Roads near spawn are built at world creation** (`graph/SpawnRoads`, config `spawnRoadRadius`, default `0` = off).
  Country Roads plans the 512-block regions within the radius on its own planner pool (the calls its player prefetch
  makes), then every road with a point inside the radius has its chunks (plus its end nodes' chunks) generated through
  non-blocking FULL region tickets, `spawnRoadTickets` (6) at a time, each dropped once the chunk is a LevelChunk or
  after `spawnRoadTimeoutTicks`. The server thread never waits. Done once per world (`data/caravanroads_spawn_roads`).
  Ordering is the pure `SpawnRoadQueue` (unit-tested).
- Each edge flip to PAINTED is logged (`caravanroads/paint`).

## 2.1.1 — 2026-12-05 — destination buildings as obstacles (flag, off)

### Added
- **`destinationBuildingsAreObstacles`** (default `false`). Road destinations are lifted out of Country Roads'
  obstacle oracle, so the coarse route ignored a destination's own buildings (Fort Collingwood: road through 5
  buildings). When true, `PlannerDestinationObstaclesMixin` adds the building pieces (Country Roads' footprint
  `others`: non-street, non-terminator) of an edge's two destination ends to `Planner.avoidCells`; streets, squares and
  `streetElements` stay passable, dock-exit cells are never added. Fresh-world test: Collingwood 52 → 0 columns, no
  gate unreachable (`docs/experiments/2026-12-05-modded-coast-and-entries.md`).

## 2.1.0 — 2026-12-05 — Country Roads chunk waits

### Fixed
- **Country Roads no longer freezes the server thread on chunks that are still generating.**
  `RoadColumns.at` / `mark` use `Level.getChunk(x, z, FULL, false)`, which waits for a chunk that has a
  ticket but is not FULL yet. `RoadSpeed` calls `at` for every player every 4 ticks, so a player in a
  generating chunk stalled the server (181 of 601 jstack samples in the 2026-12-05 stall test).
  `RoadColumnsNoLoadMixin` + `noload/CrNoLoad`: reads use `getChunkNow` and answer "no road data" until the
  chunk is FULL (callers re-ask); writes to a generating chunk are queued and applied in order once it is
  FULL. Counters are logged every 5 minutes; `/countryroads noload status|mark|isroad` for checks.
  Worldgen painting is unchanged (it never goes through these methods).

## Unreleased — server-thread performance

### Fixed
- **Edges flip to PAINTED when their chunks are generated.** Previously only chunks reloaded from disk flipped
  an edge: Country Roads' `ChunkDataHooks.saved` early-returns (its own mixin already wrote the columns), so the
  `TAIL` injector never ran, and nothing observed generation. Now `ChunkEvent.Load` (a generated chunk's
  LevelChunk already carries the columns) feeds the paint index, and `saved` is injected at `HEAD`.
- Paint bookkeeping extracted into the pure `PaintIndex` (unit-tested).

### Changed
- **Graph backfill runs on a background thread** (`GraphBackfill.start`, thread `Caravan-backfill`).
  It used to route every missing primary edge on the server thread, at server start and for
  `/countryroads graph backfill`; on a world with a few dozen region files that blocked past the 60 s
  watchdog and the server killed itself on restart. The command now returns at once and the counts
  land in the server log.
- **`CaravanCore.restampSign` never forces a chunk load** — returns `false` when the sign's chunk
  isn't loaded. New `CaravanCore.isSignChunkLoaded(level, pos)` lets callers tell "not loaded" from
  "no sign".
- **PAINTED detection is indexed.** `CaravanGraphState` keeps chunk → unpainted-edge ids and, per edge,
  the chunks not yet confirmed painted (built on load, maintained by `upsertEdge`). A chunk save now
  touches only the edges crossing that chunk instead of walking every edge's polyline. Off-thread
  chunk events are marshalled to the server thread.
- **`graph.json` export is off by default** (`exportJson=false`; nothing reads it). When enabled it
  snapshots on the server thread and serializes + writes on one daemon IO thread (coalesced, compact
  JSON, temp-file + move), throttled to one per 600 ticks.
- **`RoadGraphView.nodes()/edges()` are cached** until the graph structurally changes (version
  counter); returned lists are now unmodifiable. `edgesOf` uses a cached adjacency map.

### Added
- `RoadGraphView.edge(String id)` — default method (binary-compatible); O(1) in the built-in impl.

## 1.0.0 — 2026-12-03

First release. Server-side graph add-on for Country Roads (1.20.1 / Forge 47.x).

### Changed
- **Gate stables moved out of Caravan Roads** (separation of concerns: a roads/graph mod shouldn't
  own building content). Caravan Roads now only **exposes the settlement entrance** — `GraphNode.gate()`
  and `gateFacing()` (computed at edge capture, persisted) — and a content mod (hoofwear inns-&-stables)
  consumes it to place its own stable there. Removed the bundled stable NBT, `gen_gate_stable.py`, the
  `GateStables` placer, and the `gateStable*` config.

### Added
- **Custom gate stable + farrier compat** — the default gate stable is now Caravan Roads' own
  `tradewind_caravan_roads:gate_stable`: a row of 3 stalls with fence-gate fronts **facing the road** and a
  3-tall rideable interior (ride straight in). Placement orients the front toward the road (rotation
  pivots on the template centre). When **`hoofwear_farrier`** is installed, one road-facing fence is
  swapped for a **Farrier Station** (its job-site block) — inline in the fence, so a villager outside
  claims it as a Farrier without entering the paddock. Soft-compat (runtime block lookup, no dep).
  Structure generated by `tools/gen_gate_stable.py`. Robust road-facing fence detection (half-space,
  not exact box edge) so it works with inset paddock fences too.
- **Gate stables** (`gateStables` config) — place a stable structure at the point where a road enters
  a village (offset beside the road), once per road-connected village (idempotent via a persisted
  `hasStable` flag). Configurable structure template (`gateStableStructure`, default vanilla
  `plains_stable_1`) and per-village chance. Scheduled on edge capture, placed on the server tick once
  the gate chunk is loaded. Off by default. (Grow-over-time village-expansion integration: roadmap.)
- **Tiered priority / network thinning** (`villageConnectChance` + `roadTiers` config) — Country Roads
  has no native priority; this keeps the network from getting too big by dropping roads with a
  deterministic per-edge roll (seeded, stable across reloads). Each structure gets a keep-chance; an
  edge's chance is the minimum of its endpoints', so villages > settlements > ruins > dungeons falls
  out of the numbers. `roadTiers` keys are auto-registered as destinations. Default (1.0 / empty) =
  stock. Applied in both the live plan gate (`RoadNetworkThinningMixin` on `RoadNetwork.plan`) and
  `GraphBackfill`, so backfill doesn't repopulate dropped edges. Trade-off: independent per-edge, so
  low chances can leave some places unconnected.
- **Custom road destinations** (`roadDestinations` config) — list structure ids (e.g.
  `minecraft:pillager_outpost`, `mymod:trading_post`) and Country Roads plans + physically paints
  roads toward them, like it does for villages. Feeds Country Roads' own (stock-empty) `extraIds`
  oracle hook via a `@ModifyArg` mixin, so it needs **no** `#minecraft:village` tag edit (villager
  spawns / raids unaffected). Opt-in; empty list = stock behaviour.
- **Road-graph capture** via three observer mixins into Country Roads' own classes
  (`RoadNetwork.planWithRetries`, `Planner.decorate`, `ChunkDataHooks` save/load). Records every
  village (node) and road (edge) with its real terrain-following polyline, length, sign distance,
  shared-corridor flag, and `PLANNED`/`PAINTED` status. Never alters road generation or painting.
- **Persistence** — graph stored as world save data and exported to
  `world/data/countryroads/graph.json`.
- **Backfill** — recovers primary edges from regions generated before the add-on was installed
  (reconstructs Country Roads' `demandEdge` via a `planWithRetries` invoker).
- **Public add-on API** (`dev.connerward.caravanroads.api`) — `RoadAddon` registration,
  graph-change callbacks, `RoadGraphView`/`PathView`/`EndpointApi` queries, endpoint registration +
  auto-connect routing, service tiers, gaps, persistent per-addon store.
- **Commands** — `/countryroads graph status`, `/countryroads graph export`.

### Known limitations
- Endpoint **spur painting** is feature-flagged off (`spurPainting = false`). Injected endpoints
  route + persist as `PLANNED` edges; physical block-laying (Country Roads' Surveyor's Stake state
  machine) is deferred to a future release.
- Overworld only (where Country Roads plans roads).
