# Graph contract — one graph for roads and water (NeoForge 1.21.1)

The seam between `caravan-roads` (owner of the graph) and `ports-mod` (publisher of water links).
Written before the 1.21.1 port of either mod (Playtest Task 4, 2026-12-04). Both mods must honour it.
Replaces the 1.20.1 seam 1 in `docs/INTEGRATION-CONTRACTS.md` where the two disagree.

Scope: topology only. No trade, contracts, convoys or sailing logic.

## Ownership

- **caravan-roads owns the graph.** One `SavedData` per overworld, nothing else writes it directly.
- **Country Roads** (official `countryroads-1.0.0-beta.10-1.21.1-neoforge.jar`, All Rights Reserved) is
  observed through mixins on its own classes. caravan-roads ships no Country Roads code.
- **ports-mod** owns `PortSavedData` (its placement queue and maritime solve). It writes into the graph only
  through the public API below, and only when `caravanroads` is loaded. caravan-roads never reads
  `PortSavedData`.

## Persistence (SavedData names, overworld `data/` folder)

| File | Owner | Content |
|---|---|---|
| `countryroads_caravan_graph.dat` | caravan-roads | nodes, edges, edge stops (`CaravanGraphState`, schema 1) |
| `countryroads_caravan_addons.dat` | caravan-roads | per-add-on key/value stores |
| `tradewind_harbors_graph.dat` | ports-mod | port nodes, water routes, pending placements, evaluated villages |

Names are unchanged from 1.20.1 so the shape stays recognisable. 1.21.1 worlds start fresh; no 1.20.1 save is
migrated.

## Nodes

| Field | Meaning |
|---|---|
| `id` | **Village nodes: `cr:<startChunkLong>`**, `startChunkLong = ChunkPos.toLong()` of the village's structure-start chunk. |
| `type` | `VILLAGE` for villages. Injected endpoints keep their own types (`INN`, `STABLE`, `PORT`, `WAYMARK`, …). |
| `villageKey` | the same `startChunkLong` |
| `pos` | village position; Country Roads' value wins when it captures the village |
| `tags` | `structure:<structure id>` (e.g. `structure:ctov:large/village_beach`); `source:ports` when ports created the node |
| `waterAdjacent`, `waterAnchor` | set by ports when a port is **placed** at that village; `waterAnchor` = centre of the placed berth |

**Why the id works for both mods.** Country Roads' `VillageOracle.Village.key()` returns
`chunk.toLong()`, where `chunk` is the `RandomSpreadStructurePlacement.getPotentialStructureChunk` result —
the structure-start chunk (checked in the 1.21.1 jar bytecode). Ports detects a village from the chunk that
holds its `StructureStart` and computes the same long. The same village gets the same id from either mod,
so there is no nearest-node search and no merge step.

**Graph anchors** are every structure in `#minecraft:village`. That covers vanilla villages and CTOV
(`neoforge-ctov-1.21.1-3.6.4.jar` adds `#ctov:village` to `#minecraft:village`; structure ids are
`ctov:{small,medium,large}/village_<biome>`). Tidal Towns is not in this build and is no longer a reachability
target.

**Merge rule** (`CaravanGraphState.upsertNode`): the first writer creates the node; later writers fill in
fields that are still empty (`name`, `gate`, `gateFacing`, `villageKey`), add tags, and never clear
`waterAdjacent`/`waterAnchor`. Country Roads' `pos` overwrites. This allows either mod to register a village
first.

## Edges

| Field | ROAD | WATER |
|---|---|---|
| `id` | `a\|b` (sorted node ids) | **`water:a\|b`** (sorted). The prefix is required so a road and a sea lane between the same two villages are separate edges. |
| `kind` | `ROAD` | `WATER` |
| `status` | `PLANNED` → `PAINTED` (Country Roads paints) | `PAINTED` at creation (the water already exists) |
| `polyline` | Country Roads' realised centreline | ports' solved sailing line (16-block A* grid), first/last point = the two ports' `waterAnchor`s; every block of it is open water |
| `maxVesselClass` | — | 1 boat · 2 Small Ships · 3 Sable hull (see `ports-mod/docs/TIER3_SABLE.md`); lowest class over every block of the polyline, measured on generated chunks |
| `bottleneckWidth/Depth` | — | narrowest width at that class's depth bar / shallowest depth on the polyline, blocks |

Country Roads creates ROAD edges, and caravan-roads records them. Only ports creates WATER edges.
caravan-roads never routes, carves or paints water.

## API (package `dev.connerward.caravanroads.api`, all additive)

```java
// ids — the single place both mods derive ids from
GraphIds.village(long startChunkLong)        // "cr:" + key
GraphIds.waterEdge(String nodeA, String nodeB) // "water:" + sorted pair

// EndpointApi
String  registerVillage(ServerLevel, long startChunkLong, BlockPos pos, String structureId, String source);
boolean markWaterAdjacent(ServerLevel, String nodeId, BlockPos waterAnchor);
boolean createWaterEdge(ServerLevel, String fromId, String toId, List<BlockPos> polyline,
                        int maxVesselClass, int bottleneckWidth, int bottleneckDepth);

// RoadGraphView (read side, unchanged signatures)
linkCount(id, EdgeKind.WATER), hasWaterLink(id), isWaterAdjacent(id), GraphEdge.maxVesselClass()
```

- `registerVillage` is idempotent and returns the node id. If the node already exists, it adds the tags and
  changes nothing else.
- `createWaterEdge` returns false when either node is absent. It replaces an existing edge with the same
  `water:` id; the most recent solve wins.
- `createEdge(…, WATER)` still throws `ReservedKindException`. WATER edges carry attributes, so they are
  created only through `createWaterEdge`.
- ROAD-only queries (`linkCount(id)`, `junctions()`, `serviceTier()`) still count ROAD edges only.
- `addNodeTags(ServerLevel, nodeId, Collection<String>)` (2026-12-05, harbour-bridge add-on) adds tags to an existing node and
  returns false when the node is absent. Labels from other mods go here as `label:<mod>:<name>`; the node's own name
  stays ours (Q6). harbour-bridge add-on also adds `mod:port:<id>`, `mod:kind:<kind>`, `mod:town`, `growth_pool:<pool>`.

### Destinations that are not villages (`countryroads-caravan.json`)

- `roadDestinations`: structure ids Country Roads treats as villages, so it routes to them. Since 2026-12-05 the same
  ids are also exempt from its obstacle oracle. Before, a modded-town town was both a destination and an obstacle, and its
  site search ran twice per cell.
- `streetElements` (2026-12-05): prefixes of jigsaw pool-element ids that count as street pieces. Country Roads aims a
  road at a village's street band, and by default only recognises `/streets/` paths. The harbour-bridge add-on playtest config sets
  `mymod:village/street` and `mymod:navy_outpost/fort_gate`, so a road ends at a modded-town street or at
  the fort gate, not at a wall corner.

## What ports publishes, and when

On the server tick, throttled to every 100 ticks, idempotent (`CaravanRoadsBridge`):

1. For each **placed-or-queued port node**: `registerVillage(key, villageCentre, structureId, "ports")`, then
   `markWaterAdjacent(id, waterAnchor)`. Only villages that passed every port check (route, tier, berth) are
   marked. A village that was evaluated and rejected never becomes water-adjacent.
2. For each **water route** `from → to` **between two placed ports** whose line has been **verified on real terrain**:
   `registerVillage` the target (a no-op for a placed port), then `createWaterEdge`. The `from` village is the port's
   village; the `to` village is the target's start-chunk key, recorded at solve time.

**Vessel routes are port-to-port (2026-12-05).** A WATER edge joins two `waterAdjacent` nodes and its polyline runs from
one port's `waterAnchor` to the other's. A route whose target village has no placed port (rejected, still queued, or never
evaluated) is kept in `tradewind_harbors_graph.dat` as part of the port's own reachability check, but is never published: there is no
quay or anchor to end on, and the 2026-12-04 traversal test showed such edges running over land to the village centre.
The alternative, truncating the edge at its last water cell and letting a ROAD edge cover the land leg, was not taken:
a graph edge must end at a node, a water cell is not one, and Country Roads draws roads between villages, not to shores.

**Real-terrain verification.** Before publishing, ports generates the chunks along the solved line and measures every
block of it: open sea-level water (block at sea-1 is water and does not block motion), depth = sea-1 minus the
`OCEAN_FLOOR` heightmap top, width = contiguous columns at the class's depth bar perpendicular to the line. `maxVesselClass`
is the lowest class over all blocks; `bottleneckWidth`/`bottleneckDepth` are the narrowest width at that class's depth bar
and the shallowest depth. Every block of a class-N edge therefore meets class N's width and depth bar. A block below
class 1 makes ports re-solve around it (up to 4 lines); if none passes, the route is rejected and not published. On
placement, a port's `waterAnchor` is moved to the centre of its placed berth (real water), so edges end in the berth.

A port whose site search fails later is removed from `PortSavedData` along with its routes. Edges already
published stay in the graph, and the next sync does not re-add them. Removing graph elements is not part of
v1.

## Not in this contract

Trade, contracts, convoys, ship AI, auto-sailing, civ-layer naming (it still keys off `isWaterAdjacent`).
