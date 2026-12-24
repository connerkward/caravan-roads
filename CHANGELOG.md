# Changelog

## 3.12.4 - 2026-12-21 - no road fallback for a village the real check dropped (MM-497); no self-loop edge in the graph (MM-434)

- MM-497: Country Roads' `pickFallback` threw NullPointerException in `root()` for an edge naming a village the oracle no longer holds. The real-generation check
  replaces or drops a village in the oracle memo after an edge to it was chosen and cached (gen12: "real generation refuses windmill_hill at chunk [103, 10]", then
  12 "Fallback for road ... failed" for edges naming that windmill_hill). `RoadNetworkFallbackGuardMixin` answers "no fallback" for such an edge (a road to a
  village real generation does not build has nothing to fall back from) and logs `CR-FALLBACK skipped`.
- MM-434: node ids are `cr:<start chunk>`, so two villages of different structure sets at one chunk (windmill_hill and ctov village_plains_fortified at [103, 10]) got one
  node id and Country Roads planned a road between them: a self-loop edge. `CaravanHooks.onPlanReady`, `CaravanGraphState.upsertEdge` and `demandSpur` now refuse it, and
  `CaravanGraphState.load` drops one saved by 3.12.2 or earlier (log `CR-GRAPH dropped`). Country Roads still plans that zero-length road itself; only the graph refuses it.

## 3.12.1 - 2026-12-19 - road plans can no longer hang or overflow chunk generation (gen12 stall)

- Country Roads' `planRaw` walks `trunkDeps` recursively before it registers the edge's future. A non-primary edge depends on every edge of the region list, and that list
  and `isPrimary` are cached apart while the village oracle changes (the real check drops villages), so two such edges could depend on each other: one thread recursed
  until StackOverflowError (4903 times in gen12), two threads registered half the cycle each and waited on each other with nothing queued. Every `plansNear` join then
  waited for ever and Chunky stopped at 6475 chunks for 8 hours.
- `trunkDeps` now returns only primary edges, and a primary edge only strictly shorter ones (a DAG whatever the caches hold; no change where they agree).
- A `planRaw` that throws after registering its future un-registers it and completes it with "no road"; `plansNear` and `CrAccess.demandEdge` wait at most
  `-Dcaravanroads.planWaitMs` (10 min) per plan, then the plan is "no road here" instead of a hung worker.

## 3.12.0 - 2026-12-18 - chunk generation never waits for the road scan (MM-D637)

- `spawnGateNoWait` defaults to true and `spawnGateRadius` to 30,000,000 blocks (the whole world): `plansReady` answers "not ready" at once for any chunk whose
  region plans are not computed yet, the plans are computed in the background (`caravanroads-spawngate`), and the chunk generates with its camp skipped and its
  roads deferred; Country Roads' retrofit paints them in when the plans are done. Before, a fresh world held its first chunks until the oracle scan reached them
  (40 min in the gen11-clone runs). An existing `countryroads-caravan.json` keeps its own values.

## 3.11.4 - 2026-12-18 - one real layout per village: the verdict check keeps it, the footprint reads it, a restart generates nothing (MM-399)

- 3.11.3 ran `Structure.generate` a second time per village for the footprint. Now the real-generation check keeps the valid start it already built
  (vanilla `StructureStart` NBT) in a fourth `OracleStore` table, `layout`, saved with the verdicts and the same fingerprint. `VillageOracle.footprint` reads
  that saved start (`StructureStart.loadStaticStart`) and builds the footprint from its pieces; only a village the check never saw (or an unreadable entry)
  generates once, and keeps the result. The first save after this change discards a 3.11.3-or-earlier store (new table in the fingerprint).

## 3.11.3 - 2026-12-18 - a village's footprint is the real start's, so the road docks where the street is (MM-D616, MM-399)

- Country Roads docks a road on a street-band column of the village's PREDICTED layout (`findValidGenerationPoint` under FastHeights). The village
  that generates is `Structure.generate` on real terrain. gen11: the planned road of ctov small plains (96,-184) ends at 1578,-2991, 8 blocks
  short of the real `roads/terminator` at 1570; another stops 12 short of `t_2`; 10 of 45 arriving roads end 5 to 12 blocks short of the real street.
  `VillageOracleVetoMixin` now runs the real `Structure.generate` before a footprint is built (outside FastHeights, same call as the oracle check) and
  `VillageOracleTownMixin` builds the footprint (street bands, dock search, spared boxes) from those pieces. Log: `CR-FOOTPRINT chunk ...: real start N pieces,
  predicted M pieces, K real boxes also in the prediction`. New config `footprintFromRealGenerate` (default on); a village whose real start is invalid keeps its prediction.

## 3.11.2 - 2026-12-18 - a road that drops into water is bridged, not graded down the lake bed (MM-D616, MM-400)

- A painted road whose next column is a floor 2-4 blocks lower with water over it failed the walk as a STEP, and the STEP repair regraded toward the lake
  bed, so the road ended underwater (gen11: Solford-Galwick, Hwahae-Sol Green, Byeolhaven-Saeri, Gomfell-Solgard, Hanton-Han Fold). `RoadRepair.step` now
  recognises a drop onto a submerged floor and lays the deck (same builder as a GAP) from the last dry floor to the next dry floor on the polyline;
  a floor under water does not end the run. Drops on dry land are still regraded. Tests: `aRoadThatDropsIntoALakeIsBridgedToTheFarShoreNotGradedDownTheBed`,
  `aDropOnDryLandIsStillRegraded`.

## 3.11.1 - 2026-12-18 - the oracle's real-generation check is cheap: kept road nodes only, after the edges are chosen, on the scan pool, saved (MM-D616)

- 3.10.x ran `Structure.generate` for every candidate village the oracle accepted, on the scan thread: a 4 GB gen11 clone had 13 villages accepted after
  20 minutes and its chunk loads timed out. Now `RoadNetworkRealCheckMixin` hooks `computeRegion`: after the region's edges are chosen, the villages that
  are endpoints of those edges are checked (`Structure.generate`, real heights) on Country Roads' own scan pool (`VillageOracleScanAccess`); a refused
  village is replaced by what real generation keeps at its chunk (the set's entries in Country Roads' order: the next valid start, or nothing), the
  edges are chosen again without it (up to 8 rounds). Candidates that no edge keeps are never checked.
- **Saved.** The verdicts are a third table (`real`) of the oracle store, with the same fingerprint (mods, configs, datapacks); a restart seeds the
  corrected answers and the verdicts and checks nothing.
- Log, per region: `CR-ORACLE region rx,rz: N kept villages checked against real generation (M saved verdicts reused), R replaced or dropped, T ms; total ...`.
- The per-entry refusals in `tryGenerate` and the `accepts` line are gone.

## 3.11.0 - 2026-12-18 - windmill hills and epic villages are structured towns: roads end at their edge (MM-D622, supersedes the 3.10.0 integrate entry)

- Conner (MM-D622): "windmill hills and epic villages add to list like canal villages which roads don't mess with". `villagesIntegrateIds` is back to
  `minecraft:village_`, `ctov:`, `towns_and_towers:`: their houses are not moved for a road.
- **`structuredTownsEndAtEdge` (default on), `structuredTownIds`** (`tradewind_canal_villages:windmill_hill`, `tradewind_epic:`; `crsupport/StructuredTowns`).
  A structured jigsaw town gets what canal towns get from their gates: its street boxes become building boxes in the oracle footprint
  (`VillageOracleTownMixin`: the dock search cannot cross them, no road column is kept on them) and in the paint-time real-start boxes
  (`RealStarts`), and only its gate pieces (terminators, the street ends) stay street, so Country Roads docks on a terminator and the road stops at the
  town edge instead of snaking through the streets (gen11 windmill hill -39,-81: red road loops between the houses; 227 road columns on hill buildings).
  A town without a terminator keeps its footprint (log line). Test `VillageIntegrateIdsTest`.

## 3.10.3 - 2026-12-18 - the oracle's real-generation check runs only on starts the cheap test accepted; repair waits up to 1500 sweeps (MM-D616)

- 3.10.2 on a 4 GB gen11 clone: the oracle ran `Structure.generate` for every set entry of every candidate chunk, the scan thread burned 435% CPU for 15 minutes
  with ~100 refusals per two minutes, and the traversal's chunk loads timed out (252 of 302) behind it. The check now sits at the RETURN of
  `tryGenerate` and runs only when the old test says "village": entries the cheap test rejects cost nothing more than before.
- A deck repair that waits for chunks gives up after 1500 sweeps (about 25 minutes), not 200: with 40 walks queued the traversal's probe slots (16) are
  taken and a repair's own load can starve for minutes (Narastead -> Dalwick gave up after 200).

## 3.10.2 - 2026-12-18 - a half-built bridge no longer blocks its own repair; the oracle logs its accepted villages (MM-D616)

- **Deck repair leaves posts and rails alone.** The first in-game run of 3.10.1 on a gen11 clone got past the unloaded-chunk wait and then stopped at
  `not repairable (GAP): a built block over the deck at -998,72,958`: the gap is a Country Roads bridge with its stripped-log posts and fences
  standing and the planks missing between them. The 3-wide repair deck now writes the side columns only where they are open or water (never over a post or
  under a rail); the middle column, the one the walk needs, stays mandatory. Test `railsAndPostsOnTheSideOfTheDeckDoNotBlockTheRepair`.
- `CR-ORACLE accepts <id> at chunk [x, z]`: the oracle's final answer per set chunk, so `oracle_check.py` can compare accepted villages with the world.

## 3.10.1 - 2026-12-18 - refusal log cap 20000 (3.10.0 capped at 200, too few to compare with a whole region scan)

## 3.10.0 - 2026-12-18 - the village oracle runs real generation; epic villages and windmill hills get their road corridor cleared (MM-D616, MM-D618)

- **`oracleRunsRealGenerate` (default on).** gen11: 46 of the 86 villages the road plan expected in generated chunks do not exist, and 44 of 76 road
  ends lie at such a place (docs/experiments/2026-12-18-road-issues.md). Country Roads' `VillageOracle.tryGenerate` asked
  `Structure.findValidGenerationPoint` on predicted terrain; real generation calls `Structure.generate` on real terrain through every mixin on it, and
  canal towns and windmill hills override `generate`, so the start veto of 3.4 never applied to them. `VillageOracleVetoMixin` now runs the same
  `Structure.generate` (real heights, no FastHeights, one at a time) before the oracle accepts a start; an INVALID start returns null, which is what
  `ChunkGenerator.tryGenerateStructure` does (try the set's next entry). Log: `CR-ORACLE real generation refuses <id> at chunk [x, z]` (first 20000).
  Costs one start layout per candidate on the scan thread; the saved oracle store (3.9.0) is discarded by the version change and rebuilt.
- **`villagesIntegrateIds`** now also lists `tradewind_epic:` and `tradewind_canal_villages:windmill_hill` (`crsupport/IntegrateIds`, test
  `VillageIntegrateIdsTest`): 227 road columns lay on windmill-hill buildings in gen11 because their road corridor was never cleared at structure
  start. Mill pieces are not pool elements and stay where they are. Cliff villages, port towns and canal towns stay out.

## 3.9.2 - 2026-12-18 - a bridge repair that meets an unloaded chunk waits for it instead of giving up (MM-D616)

- **Broken bridges stayed broken.** `RoadRepair.gap` (a deck over water) needs every column of the run. The checker built its repair world with a
  load budget of 0, so a run that crossed a chunk that was not loaded at that instant ended as a final `not repairable (GAP): run reaches an
  unloaded column`, and the next try was an hour later (`traversalRecheckTicks`) with the same budget of 0. gen11 (2026-12-18): 5 such lines, and
  the GAP edges they belong to (Thalfell -> Ara Fold at -999,958; Narastead -> Dalwick at 2162,-595; Halwood -> Byeolholt; Handal Palisade -> Gomdal)
  still have no deck although every chunk of their run is generated. Now a repair that needs an unloaded column returns `Result.waiting`; the
  checker gives it the same load-from-disk budget the walk has (never generates), keeps the edge queued and retries each sweep, up to 200 sweeps
  (~3 minutes) before the old log line and an hour's rest. Same for the step repair's "previous column not loaded".

## 3.9.0 - 2026-12-18 - saved site oracles: a restart no longer re-runs Country Roads' village and structure site searches (MM-383)

- **`villageOracleStore` (default on).** Country Roads' `VillageOracle` (which villages exist: the road destinations) and `StructureOracle`
  (which other surface structures stand where: the obstacles) keep their answers only in memory, so every boot re-ran every candidate
  start's `findValidGenerationPoint` with all of the pack's site rules over ~11 km per region (gen11 restart: 13 min on the scan thread). Both
  memos are now saved to `<world>/data/caravanroads/oracle-<dim>.bin` (every `villageOracleStoreSaveSeconds`, 120, and at server stop; temp file,
  fsync, atomic rename) and seed the oracles when the road network is created. The file is discarded with a log line naming the part that
  changed when the world seed, the oracles' set lists, the mods (ids, versions, jar name/size/mtime), the datapacks (selected ids, world and
  global datapack folders, kubejs), or any config file whose name starts with one of `villageOracleStoreConfigs` changes; an unreadable file
  is logged and ignored. Test world: a recompute after a config change gives the same answers as the saved file (1,373 of 1,373 village
  answers, 3,059 of 3,059 structure answers) and the same routes (113 of 113 edge hashes). Edge plans are not saved (see the experiment).
  `docs/experiments/2026-12-18-cr-plan-persist.md`; `tools/crplan/oracle_store.py` dumps and diffs store files.
## 3.8.1 - 2026-12-18 - traversal checker never stalls the tick (MM-389)

- **Traversal chunk loads are asynchronous and never generate.** The checker used to load a road chunk with a blocking
  `getChunk(FULL)` on the server thread. When a neighbour of that chunk was not fully generated, the load turned into
  worldgen and the tick waited for it (60 s and 103 s stalls on gen11, player kicked). Now the stored statuses of the chunk
  and its 8 neighbours are read off-thread, a chunk whose load would generate is skipped (edge stays unchecked until a
  player loads it), and the others are loaded through a short ticket while the walk waits a sweep. Verdicts unchanged
  for fully generated chunks. `/caravanroads broken` prints load counters. `docs/experiments/2026-12-18-cr-traversal-async.md`.

## 3.8.0 - 2026-12-18 - planner terrain columns: `fastColumns` (16% less planner CPU, same roads); `plannerStats`

- **`fastColumns` (default on).** Country Roads' planner spends ~93% of its time in terrain noise. A non-lattice column miss now computes its
  whole 4x4 noise cell in one pass, levels far under the neighbouring ground are skipped (redone in full when the ground is lower), and a
  chunk is filled whole only after 4 of its cells are in use (`fastColumnsFillAfterCells`). Values equal Country Roads' own: 91 of 91 edge
  routes hash-identical on a test lean world, 9,510 columns cross-checked (`fastColumnsVerify`), planner CPU 648.6 s -> 543.6 s for the
  same 95 edges. `docs/experiments/2026-12-18-cr-planner-terrain-cost.md`.
- **`plannerStats` (default off).** `[crplan-stats]` counter line every 30 s, `CR-EDGEHASH` per planned edge, per-chunk column histogram.
  `tools/crplan/` holds the jstack sampler and classifier.

## 3.7.2 - 2026-12-17 - road buildings (`roadAnchorStructures`): the barn only beside a road; shadowed-datapack warning (MM-D558)

- **Road buildings.** A structure listed in `roadAnchorStructures` (the pack lists only `create_rustic_structures:rustic_barn`) never
  generates on its own: its structure set stays empty (rustic-placement). Every planned road edge offers one spot per `roadAnchorEvery` (400)
  blocks of road, not within 64 blocks of the villages at its ends. On the server thread, once the spot's chunks are loaded and the road
  plans round it are complete, the first listed structure whose own biomes hold the spot (the barn: plains, sunflower plains, meadow) is
  placed beside the road: long side along it, clear of every road edge near it by `roadAnchorGap` (3), within `roadAnchorReach` (24) of the
  centre line, ground range at most `roadAnchorMaxSlope` (6), no water, wheat field, built block, structure or village under it; farmstead pad,
  taper and a short path to the road. Once per spot (`caravanroads_farmsteads` saved data). Log lines `[caravan] road building`.
  Geometry and spots: `RoadAnchor` (`RoadAnchorTest`).
- Tried first and dropped: a veto on the set's own starts at STRUCTURE_STARTS. The road plan is not ready there in this pack
  (`spawnGateNoWait` within 6000 blocks of spawn): a long-run test refused 14 of 14 barn starts after waiting 5 s each on the worldgen thread.
  Hanging barns off lone-field farmsteads was tried too: one field in 1280 x 1280 blocks of the lean test world, and it had no lot.
- **Shadowed world datapacks.** At server start every resource a world datapack (`file/...`) provides that a mod pack loaded later overrides is
  logged as `WORLD DATAPACK SHADOWED` with the fix (move the pack after `mod_data` in level.dat); a clean world logs how many mod files world
  packs override. Burn: spacing-ghosts-test loaded `mod_data` after `file/rustic-placement`, and the mod's barns came back. `DatapackShadowTest`.

## 3.7.1 - 2026-12-16 - prototype: villages integrate the road (`villagesIntegrateRoads`, default OFF)

- A road Country Roads plans through a village becomes a street of that village instead of being stopped at the houses. At STRUCTURE_STARTS (the road plan is read there, as Country Roads' wayside camp does; it waits for a plan that is not ready) every start of a configured village structure (`villagesIntegrateIds`: `minecraft:village_`, `ctov:`, `towns_and_towers:`) handles the non-street pieces whose box lies within road half width + `villagesIntegrateMargin` (2) of the planned centre line:
  - **moved first**: a building (jigsaw pool piece) slides off the road by the smallest whole-block shift up to `villagesIntegrateMaxShift` (10), across the road first, then along the axes, never onto a street or within 1 block of another building, and is re-seated at the same height over the ground at its new spot;
  - dropped only when it cannot move, plus pieces that were attached to a street only through a dropped piece. Street pieces stay and the road joins them.
  - If the dropped pieces would cover more than `villagesIntegrateMaxLoss` (0.25) of the village's building area, nothing changes and `spareAllStructures` stays the fallback.
- The mask half (`ChunkMaskIntegrateMixin`, `spareAll`) applies the same plan to the oracle footprint (dropped boxes removed, moved boxes shifted), so the road mask protects the houses where they now stand.
- Cliff villages are not in the list: their pieces are chunk slices of one planned village, so dropping a slice left half houses (the first prototype took 6 of 15 slices of the waterfall village at 2752,-936 and most of its houses with them). They dock the road on their own StreetEnds gate (3.7.0).
- Pure rules + tests: `RoadCorridor`, `PieceSkip`. Experiment: docs/experiments/2026-12-16-road-town-integration.md.

## 3.7.0 - 2026-12-16 - roads dock on village StreetEnds, and a broken road is mended where it broke (village placement pass, phase 2)

- **StreetEnds.** A village type publishes its road gate and street columns through its own `TownRoads` (reflection, same contract as canal-towns and ports-mod). cliff-villages 1.2.0 publishes one gate for the rugged waterfall village, on its downstream side; Country Roads docks a road on that street cell instead of stopping at the village box. New `streetEndsDock` (default on).
- **Walk and repair at FULL.** When the traversal walker finds a painted road broken, `RoadRepair` mends the first failure on the loaded blocks and the edge is walked again: a GAP over water gets a continuous 3-wide deck (height blended between the shores, piers over deep water, written in one pass so a chunk seam in the middle is covered), a STEP is cut or filled one block toward the previous column (repeated passes grade a ramp), HEADROOM clears trees and natural ground over the road. A built block is never replaced: that edge stays broken and out of the trade graph. New `repairRoads` (default on) and `traversalRepairPasses` (40).

## 3.6.0 - 2026-12-16 - roads route AROUND Lost Cities (MM-D489 follow-up)

- New config `lostCitiesRouteAround` (default **on**, no-op without Lost Cities). `RouterLostCityMixin` makes Country Roads' coarse router (one 16-block cell = one chunk) refuse every chunk within 1 chunk of a Lost Cities city chunk, so a road bends round the city instead of being planned through it and having the stretch inside deleted at paint time (which left two dead-end stubs, seen at 1898 71 656 on gen7). The cells within 2 chunks of a road's two ends are exempt so a town beside a city can still be left and reached. It runs inside the route search, before the region plan is cached.
- `PlannerLostCityMixin`: a finished plan that still runs through a city chunk, or that detours more than 2x the straight line to get round one, is dropped with a `CR-LOSTCITY-ROUTE` log line instead of being painted as stubs.
- Paint-time guard (`RoadNetworkLostCitiesMixin`): a run of road columns touching the side of a city chunk is cleared in the neighbouring chunk, so no dead end stays within 16 blocks of a city.
- Cost control: the router veto is on only for an edge with a city within 3 chunks of its straight line, and the city test is Lost Cities' cheap `BuildingInfo.isCityRaw` first, the full `isCity` (which runs structure avoidance and generates neighbouring structures) only for chunks the raw test calls a city. Asking the full test of every explored cell stalled world-wide road planning for 20+ minutes.
- Needs a re-plan: region plans are cached, so existing worlds keep old roads until their region data is regenerated.

## 3.5.0 - 2026-12-16 - roads never destroy a structure; port town streets and gate

- `spareAllStructures` (default on): no road, verge, bank, headroom clear or tree cut inside any non-street piece box (+1 block) of any village or other structure start near the chunk, at every height, whatever `roadDestinations` says. Mask half (`PieceGuard.spareAll` in `RoadNetworkPieceGuardMixin`) drops the road columns; paint half (`RoadPainterSparedMixin` + `GuardedCanvas`) write-protects the boxes against what the painter does beside a road column. Street pieces and a town's door / gate columns stay paintable. Cause: gen7 port towns lost 7-16% of their building blocks to roads painted after the structure (docs/experiments/2026-12-16-porttown-fix.md).
- `portTownGates` (default on): reads ports-mod 0.6.4+ `io.github.connerkward.ports.TownRoads`. A port town's street pieces leave the footprint's non-street boxes and become street band columns; the inland end of the main street is the one gate, so planned roads dock at the spine instead of crossing the waterfront row.
- `config/countryroads-caravan.json`: `tradewind_harbor_villages:port_town` added to `roadDestinations`.

## 3.3.0 - 2026-12-16 - traversal check: PAINTED no longer means walkable

- New `GraphEdge.traversal()` / `traversable()` (default methods, binary-compatible) and `api.Traversal` (state UNCHECKED / OK / BROKEN, reason GAP / STEP / HEADROOM / SHORT_END, first bad position, check time). `traversable()` is true for WATER edges and for PAINTED ROAD edges that walked OK; an unchecked edge is not traversable.
- `TraversalChecker` walks each painted ROAD edge column by column on the real blocks: a gap of more than 2 columns with no floor, a rise or drop over 1 block (stairs and slabs count half a block), no 2-block headroom (buildings, terrain), a polyline ending more than `traversalEndTolerance` (64) from its node. Resumable; loads already-generated chunks from disk a few per sweep (`traversalChunkLoads`), never generates. Results persist on the edge and fire the graph change feed. Re-walks on chunk load for unchecked/broken edges and every `traversalRecheckTicks` (1 h). Config: `verifyTraversal`, `traversalLoadChunks`, `traversalSweepTicks`.
- `/caravanroads broken` lists broken painted roads with reason and position; `/caravanroads verify [edgeId]` queues a fresh walk.

## 3.2.0 - 2026-12-15 - keep-edge buffer truncates roads instead of dropping them (MM-D533 Q238 A)

- A planned edge that reaches the `keepEdgeBufferChunks` band is now cut at the band instead of refused. The piece that still holds a village end stays (the longer one when both ends survive); kept chunks beyond the band are off limits too; the cut pulls back until the road footprint (half width + 3 blocks) is clear of every band chunk and the last point is plain ground, never inside a bridge, tunnel or causeway. Decor, fields, camp and fence runs follow the cut. Pieces under 24 blocks, and edges with both ends in the band, are still refused. Each cut and each refusal is logged (first 40, then every 100th). Painting backstop unchanged.

## 3.1.0 - 2026-12-15 - keepEdgeBufferChunks: no roads near the kept/new chunk boundary

- New config `keepEdgeBufferChunks` (default 8 chunks = 128 blocks, 0 = off). A chunk distance transform of the keep table gives a band on both sides of the boundary; a planned edge touching the band is refused at `Planner.plan` (its camp, fields, gates go with it), band chunks are cleared in `RoadNetwork.mask` and `Camps.addStart`, farmsteads skip band lots. Roads never enter kept land. Startup logs the buffer and band chunk count; refused edges are logged.

## 2.11.4 - 2026-12-15 - roads came back: the village oracle no longer vetoes towns real generation never vetoes

- Run 3 planned 0 edges ("asked Country Roads to plan 0 edges in 81 regions") because `VillageOracleVetoMixin` ran canal-towns'
  start veto on every predicted village, including canal towns and windmill hills. canal-towns' veto is a mixin on `Structure.generate`;
  those two structure classes override `generate`, so real generation never vetoes them and they exist in the world (the canal town
  at chunk -19,12 generated), while the oracle vetoed them (major spacing against bridge placements) and dropped every town from the
  road graph. The oracle now skips the veto for any structure class that overrides `generate` (`CanalVeto.realGenerationVetoes`).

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
