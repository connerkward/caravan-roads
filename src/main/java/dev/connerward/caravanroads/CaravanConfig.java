package dev.connerward.caravanroads;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runtime (NOT worldgen-frozen) config for the Caravan Fork graph layer. Changeable live; defaults
 * make the fork behave exactly as stock Country Roads for painting while recording the graph.
 */
public final class CaravanConfig {

    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Send the whole road graph to clients that have Caravan Roads, to draw on the Map Atlases screen (a client without Map Atlases ignores it). */
    public boolean atlasOverlay = true;
    public boolean captureGraph = true;      // graph.capture — record nodes/edges as CR plans them
    // graph.exportJson — write world/data/countryroads/graph.json. OFF by default: nothing reads it
    // (debug/tooling only). When on, the write is async + throttled (see GraphJsonExport).
    public boolean exportJson = false;
    public boolean backfill = true;          // graph.backfill — capture-only re-plan for RoadColumns-without-graph
    public int injectionReach = 2000;        // graph.injectionReach — auto-connect spur reach
    public int waterAnchorScan = 48;         // bounded scan for a PORT node's adjacent water body

    // --- TRAVERSAL CHECK (is a PAINTED road actually walkable end to end) --------------------------------
    // Walks every painted road block by block (gaps > 2, steps > 1 without stairs/slab, no 2-block headroom, ends
    // short of a node). Consumers read GraphEdge.traversable(); an unchecked edge is not traversable.
    public boolean verifyTraversal = true;
    public boolean traversalLoadChunks = true;      // load already-generated chunks from disk, a few per sweep (never generates)
    public int traversalSweepTicks = 20;            // sweep period
    /** Mend a painted road the walker found broken (a deck over a gap of water, a regraded step, trees cleared over the road) and walk it again; built blocks are never replaced. */
    public boolean repairRoads = true;
    public int traversalRepairPasses = 40;          // repair passes per edge before it stays broken (each pass mends the first failure)
    public int traversalChunkLoads = 4;             // max chunk loads per sweep
    public int traversalEndTolerance = 64;          // blocks an edge end may sit from its node (or gate)
    public long traversalRecheckTicks = 72000;      // re-walk OK / BROKEN edges this often (0 = only on chunk load); 1 h default

    // FEATURE FLAG — physical spur painting for endpoint injection. OFF in the add-on (v1).
    // Routing an injected endpoint into the graph (demandSpur -> a PLANNED EdgeRecord) works in
    // the add-on via the planWithRetries @Invoker. PHYSICAL painting of the spur reuses Country
    // Roads' own Surveyor's Stake state machine (HousePaths.injectSpur / surveyNow / advanceInjection),
    // which is a ~100-line flow woven into HousePaths.tick() and its private PathData state — the
    // fork added it as new methods on HousePaths, which the add-on cannot do without reproducing
    // that whole machine via fragile invoker mixins. Left for a future release. When false, injected
    // endpoints still route + persist as PLANNED edges; they just aren't laid as blocks in the world.
    public boolean spurPainting = false;

    // Extra structures Country Roads should route + paint roads TOWARD, as structure ids
    // (e.g. "minecraft:pillager_outpost", "mymod:trading_post"). Country Roads already routes to
    // anything in the #minecraft:village structure tag plus a built-in modded-village list; these
    // ids are ADDED to that set without touching #minecraft:village (so villager spawns / raids /
    // other village-tag behaviour are unaffected). The structure must use RandomSpreadStructurePlacement
    // (villages, outposts, most scattered structures do) to be locatable by Country Roads' oracle.
    // Takes effect on world (re)load — Country Roads builds its road network once per level.
    public List<String> roadDestinations = new ArrayList<>();

    // --- TIERED PRIORITY (network size control) ---------------------------------------------------
    // Country Roads has no native priority: it connects every village (and every destination you add)
    // by proximity, which can make a dense network. These knobs THIN the built network by rolling a
    // deterministic per-edge dice (seeded off the edge, so the same roads persist across reloads) and
    // dropping edges that don't pass. An edge's keep-chance = the MINIMUM of its two endpoints'
    // chances, so a village↔ruin road is as rare as ruins. Dropped edges simply aren't routed/painted
    // (Country Roads treats it as "no route"); nothing else changes.
    //
    // villageConnectChance: keep-chance for villages and anything NOT listed in roadTiers below.
    //   1.0 = stock (every village connected); lower = "not every village" (e.g. 0.6 keeps ~60%).
    // roadTiers: structure id -> keep-chance, 0.0..1.0. These ids are ALSO added as road destinations
    //   (you don't need to repeat them in roadDestinations). Lower chance = rarer roads to that tier.
    //   Example tiering (villages > lived-in > ruins > dungeons, + Abridged bridges as waypoints):
    //     "villageConnectChance": 0.65,
    //     "roadTiers": {
    //       "abridged:bridge": 0.90,              // route toward bridges so roads tend to cross there
    //       "somemod:hamlet": 0.50,               // lived-in, with villagers
    //       "minecraft:ruined_portal": 0.25,      // ruins
    //       "minecraft:pillager_outpost": 0.12    // dungeon / hostile
    //     }
    // Default (empty tiers, villageConnectChance = 1.0) = EXACT stock behaviour.
    // NOTE: thinning is independent per edge, so at low chances some villages can end up unconnected.
    public double villageConnectChance = 1.0;
    public Map<String, Double> roadTiers = new HashMap<>();

    // Jigsaw pool-element ids (prefix match on the element's location, e.g. "mymod:village/street")
    // that Country Roads should treat as STREET pieces of a destination. Country Roads only recognises
    // elements under ".../streets/" or with a "*street*" processor list; a modded town with flat element
    // names (modded: "village/street_long", "navy_outpost/fort_gate") otherwise falls back to
    // the door-walk heuristic and its road can end at a wall corner. Listed pieces become the road's
    // target band, so the road docks on a street or lane. An entry starting with "!" marks matching elements
    // as NOT streets and wins over any match (e.g. "!mymod:navy_outpost/lane_end_" keeps the lane-end
    // buildings out of "mymod:navy_outpost/lane"). List walkable floor pieces only: a building listed
    // here is something the road may dock on and run across. Empty (default) = stock behaviour.
    public List<String> streetElements = new ArrayList<>();

    // SPAWN ROADS (graph/SpawnRoads): roads near spawn are built when the world is created. Country Roads plans the
    // regions within this many blocks of world spawn, and every road with a point inside the radius has its chunks
    // generated in the background through non-blocking chunk tickets (spawnRoadTickets at a time; a ticket is dropped
    // after spawnRoadTimeoutTicks). Done once per world. 0 (default) = off, stock behaviour.
    public int spawnRoadRadius = 0;
    public int spawnRoadTickets = 6;
    public int spawnRoadTimeoutTicks = 1200;
    // DEFAULT ON since 3.12.0 (MM-D637, Conner: "start generating immediately, so if someone downloads this mod they dont wait there for 40
    // minutes"). Chunk generation never waits for the road scan: on a fresh world the first region's oracle scan took 40+ minutes and held every
    // chunk. The radius default covers the whole world, so no chunk waits; roads are painted in afterwards by Country Roads' retrofit. (MM-223;)
    // Near spawn, chunk generation does not wait for Country Roads to compute road plans:
    // Country Roads' plansReady, called on chunk workers for chunks within spawnGateRadius blocks of spawn, answers "not
    // ready" until the same call has finished once in the background, and its camp/road gates there do at once what its 2 s
    // wait cap does (roads painted in by its retrofit; a wayside camp there may be skipped). Planning is unchanged.
    // Fresh a fresh world: the server thread otherwise waits ~1,000 s at boot (docs/experiments/2026-12-14-mm133-worldgen-profile.md).
    // Live: /countryroads spawngate <true|false>, /countryroads spawngate radius <blocks>. crsupport/SpawnGate.
    public boolean spawnGateNoWait = true;
    public int spawnGateRadius = 30_000_000;
    // FEATURE FLAG (default ON; DECISIONS 2026-12-05 19:05, "Collingwood road: R1"). roadDestinations are lifted out of
    // Country Roads' obstacle oracle (a destination is the goal, not an obstacle), so the coarse route ignores the
    // destination's own buildings; at modded-town Fort Collingwood it ran through five of them. When true, the coarse route also
    // avoids the BUILDING pieces of the edge's two ends (every non-street, non-terminator piece; streets, squares and
    // streetElements such as the fort gate stay passable; the dock exit cells are never avoided). On since MM-531 (the pack
    // already ran with it on); see docs/experiments/2026-12-05-modded-coast-and-entries.md. Takes effect on world (re)load.
    public boolean destinationBuildingsAreObstacles = true;
    // FEATURE FLAG (default ON, but it only acts on roadDestinations/roadTiers, so the default config stays stock).
    // Country Roads paints a road after a chunk's structures are placed and takes the highest solid block as ground, so a
    // connector over a destination's own pieces piled dirt path / packed mud on them (modded-town fort gates: 35 columns at 3
    // outposts, docs/experiments/2026-12-05-road-fill-on-structures.md). When true, no road, verge, bank or fill is painted
    // on a configured destination's BUILDING pieces, and inside its STREET pieces only within 1 block
    // of the street band, so the road joins the street or lane it docks on without crossing kerbs and props
    // (docs/experiments/2026-12-05-road-joins-lanes.md). Routing is unchanged. Takes effect for chunks generated after a restart.
    public boolean spareDestinationPieces = true;
    // FEATURE FLAG (default ON; Conner 2026-12-16). Roads never destroy a structure, whatever roadDestinations says: no road, verge, bank,
    // headroom clear or tree clear on any non-street piece box (+1 block) of any structure start near the chunk, at every height. Street
    // pieces (jigsaw streets pools, canal-towns walk columns, port town streets) stay paintable so a road joins a village's streets.
    // Country Roads paints after structures and takes any solid block as ground, so a road through a village erased 7-16% of a port
    // town's building blocks (docs/experiments/2026-12-16-porttown-fix.md). Takes effect for chunks generated after a restart.
    public boolean spareAllStructures = true;
    // PROTOTYPE (default OFF until approved; docs/experiments/2026-12-16-road-town-integration.md). A road that Country Roads plans through a
    // village becomes a street of that village: the pieces whose box the road corridor (half width + villagesIntegrateMargin) crosses are not
    // placed (decided at STRUCTURE_STARTS from the road plan, which is known then), streets stay and the road joins them, and the road mask no
    // longer clears columns on the skipped houses. spareAllStructures stays the fallback when a plan is not ready or too many pieces would go.
    public boolean villagesIntegrateRoads = false;
    public double villagesIntegrateMargin = 2.0;       // blocks between the road edge and the nearest kept house
    public double villagesIntegrateMaxLoss = 0.25;     // dropped pieces cover more than this share of the village's house area: change nothing
    public int villagesIntegrateMaxShift = 10;         // a house in the corridor is moved off the road by up to this many blocks before it is dropped
    // Jigsaw villages only. Not tradewind_cliff_villages: a rugged village's pieces are chunk slices of one planned blob (houses, terraces and
    // stairs cut across chunk borders), so dropping a slice leaves half houses and a slice cannot move; c-cliff 2026-12-16 lost most of the
    // waterfall village's houses that way. Cliff villages dock the road on their own StreetEnds gate (3.7.0) and keep the spare-all guard.
    public List<String> villagesIntegrateIds = new ArrayList<>(dev.connerward.caravanroads.crsupport.IntegrateIds.DEFAULT);
    // ROAD BUILDINGS (MM-D558, Conner 2026-12-16: no lone barns "in the middle of nowhere without being anchored to a road";
    // farmstead/RoadBuilding). A structure listed here (exact id of a jigsaw structure; its start pool's element is placed) never generates on
    // its own: keep its structure set empty (rustic-placement datapack). Instead every planned road offers a spot per roadAnchorEvery blocks
    // (not near the villages at its ends); once its chunks are loaded, the first listed structure whose own biomes hold the spot is placed
    // beside the road: long side along it, clear of every road edge by roadAnchorGap, within roadAnchorReach of the centre line, ground range
    // at most roadAnchorMaxSlope, no water, fields, built blocks, structures or villages under it, a short path to the road. Once per spot.
    // Log lines "[caravan] road building". Empty = off.
    public List<String> roadAnchorStructures = new ArrayList<>();
    public double roadAnchorEvery = 400.0;
    public double roadAnchorReach = 24.0;
    public double roadAnchorGap = 3.0;
    public int roadAnchorMaxSlope = 6;          // the pad is cut/filled to its middle and tapered 1:1, so 6 = at most 3 up or down
    // Port keep-out (Conner, 2026-12-05: "make sure roads don't generate in a reasonable radius of ports and modded-town
    // docks/pier"). No road column is painted within this many blocks (horizontal, Chebyshev) of a waterside piece's
    // box: any pool element matching portKeepOutElements (same matching as streetElements, "!" excludes) in ANY village
    // Country Roads plans around, plus every box another mod registers through api.KeepOutApi (ports-mod: planned and
    // placed ports). A road to such a town docks on a street band column outside the keep-out; if every band column is
    // inside, the road stops at the keep-out edge. 0 = off. docs/experiments/2026-12-05-port-keepout.md.
    // Takes effect for chunks generated after a restart.
    // OFF (Conner, 2026-12-06: "the whole 16 blocks away thing is worse. remove that"). Kept gated, not deleted.
    // FEATURE FLAG — drawbridge operator (bridges.Drawbridges): opens the Create drawbridges listed in
    // <world>/data/caravanroads_drawbridges.json for boats and Small Ships, closes them after, works the road gates.
    // ON (Conner, 2026-12-09, Q73 A: "On, plus Atmospherics ships"): also opens for Sable sub-level ships (Create Atmospherics).
    public boolean drawbridgeController = true;

    // MM-D511 Q207 (default ON). Country Roads predicts villages with VillageOracle.tryGenerate, which never runs
    // Structure.generate, so canal-towns' structure-start veto (keep-area buffer, major-structure spacing, ocean-adjacent
    // rule, noFloatOnWater) did not apply and roads ended at village spots that were then cancelled. ON: the oracle asks
    // canal-towns' public StartVeto.check and treats a vetoed start as no village there. Razed villages are NOT vetoed (a
    // razed ruin still counts as a village for roads). No effect without canal-towns. Takes effect for villages scanned after a restart.
    public boolean oracleHonorsStartVeto = true;

    // MM-D616 (default ON). 46 of the 86 villages the gen11 road plan expected in generated chunks do not exist: Country Roads' oracle asks
    // Structure.findValidGenerationPoint on predicted terrain, real generation calls Structure.generate on real terrain through every mixin
    // on it (tradewind-lib's start veto, Streams Reflowing's drop, razed overlay), and canal towns / windmill hills override generate so
    // oracleHonorsStartVeto never applied to them. ON: before the oracle accepts a start it runs the same Structure.generate real generation
    // runs, on real heights (no FastHeights), and a start that comes back INVALID is no village there, so a road is planned only to a village
    // that will generate. Costs one full start layout per candidate on the scan thread. Takes effect for villages scanned after a restart.
    public boolean oracleRunsRealGenerate = true;

    // MM-D616 / MM-399 (default ON). Country Roads plans against a village's PREDICTED layout (findValidGenerationPoint on its estimated terrain) but the
    // village that generates is Structure.generate on the real terrain; where the two differ the road docks on a street that is not there (gen11: 10 of 45
    // arriving roads end 5-12 blocks short of the real street). ON: the footprint of a village (street bands, dock search, spared boxes) is built from
    // the real Structure.generate start, so the road docks where the street will be. Costs one extra real start layout per village footprint, on the planner thread.
    public boolean footprintFromRealGenerate = true;

    // MM-D622 (default ON; Conner 2026-12-18: windmill hills and epic villages are "like canal villages which roads don't mess with"). A jigsaw town
    // whose structure id starts with one of structuredTownIds is a structured town: its street pieces count as buildings (no road is painted on
    // them, the dock search cannot cross them) and only its terminator pieces, the street ends, stay street, so a road ends at the town edge
    // instead of running through it. See crsupport/StructuredTowns. Takes effect for villages scanned after a restart.
    public boolean structuredTownsEndAtEdge = true;
    public List<String> structuredTownIds = new ArrayList<>(dev.connerward.caravanroads.crsupport.StructuredTowns.DEFAULT);

    // Region pre-warm (default ON). Country Roads plans a whole region (an ~11x11 km village scan) inside a map-bin lock, so
    // every chunk worker that needs it waits for minutes. When a chunk within prewarmEdgeChunks of a region border is asked
    // about, the neighbouring regions on that side are computed ahead on prewarmThreads daemon thread(s). Takes effect live.
    public boolean prewarmRegions = true;
    public int prewarmEdgeChunks = 12;
    public int prewarmThreads = 1;

    // Diagnostic (default OFF). Counts Country Roads' terrain-column work and logs one "[crplan-stats]" line every 30 s, and one
    // "CR-EDGEHASH" line per planned edge (a hash of its route) so two runs can be compared edge by edge. crsupport/PlanStats.
    public boolean plannerStats = false;

    // Planner terrain columns (default ON; pure performance, same values as Country Roads' own). Country Roads prices one
    // terrain column at ~2 ms (all 49 density levels of its 2x2 corner columns) and a whole 16x16 chunk fill at ~22 ms, and
    // fills a chunk on its 2nd miss although most chunks need 2-10 columns. With this on: a non-lattice miss computes its whole
    // 4x4-block noise cell in one pass (same corners, 16 columns), levels far below the neighbouring ground are not evaluated
    // (re-done in full if the ground turns out lower), and a chunk is filled whole only after fastColumnsFillAfterCells cells
    // of it are in use. fastColumnsVerify = number of cells to cross-check against Country Roads' own result, logged.
    // crsupport/FastColumns, docs/experiments/2026-12-18-cr-planner-terrain-cost.md.
    public boolean fastColumns = true;
    public int fastColumnsFillAfterCells = 4;
    public int fastColumnsVerify = 0;

    // Saved site oracles (default ON; MM-383). Country Roads re-runs every village site search (its destinations) and every surface
    // structure site search (its obstacles), all site rules included, over an ~11 km box per region on every boot, before the spawn
    // area can generate. With this on, both answer sets are kept in <world>/data/caravanroads/oracle-<dim>.bin and a restart starts
    // from them. The file is discarded (logged, then recomputed) when the world seed, the oracles' structure sets, the mods (ids,
    // versions, jar files), the datapacks, or any config file whose name starts with one of villageOracleStoreConfigs changes.
    // Saved every villageOracleStoreSaveSeconds and at server stop. crsupport/OracleStore, docs/experiments/2026-12-18-cr-plan-persist.md.
    public boolean villageOracleStore = true;
    public int villageOracleStoreSaveSeconds = 120;
    public java.util.List<String> villageOracleStoreConfigs = new java.util.ArrayList<>(java.util.List.of(
            "countryroads", "tradewind", "canal", "cliff", "ports", "harbor", "ctov", "towns", "lithostitched", "tectonic",
            "vanilla_structures", "village", "structure", "civlayer-canals", "openloader", "paxi", "globalpacks"));

    // FEATURE FLAG — planner skip for Sable's sub-level storage (DECISIONS 2026-12-08 14:10 E). Sable keeps every physics
    // body (ships, ragdolls) as blocks in a "plot" grid far out in the overworld (origin ~20,480,000 / 20,480,000). A
    // ragdoll can seat a player there; Country Roads' scan (and the modded town sites it evaluates) then plans
    // roads and towns around that position nonstop, ~20 million blocks out (the 2026-12-07 playtest freeze). ON: players
    // inside Sable's plot grid (Sable's own SubLevelContainer.inBounds, else |x| or |z| >= farPlayerLimit) are left out of
    // Country Roads' per-tick player list, and a 512-block region centred in the plot gets no road edges (chunk generation
    // there passes the road gate without planning). OFF: stock behaviour. docs/experiments/2026-12-08-a fresh world-launch.md.
    public boolean sablePlotSkip = true;
    public int farPlayerLimit = 20_000_000;   // fallback bound when Sable is absent or its API changed

    // FEATURE FLAG (default OFF until verified in a world; Conner 2026-12-09). canal-towns places its walls as custom pieces, so
    // Country Roads docks a road on a house door or wall corner. When true, a town with wall gates is docked only at a gate:
    // the road starts on the gate's wall cell and runs outward, and the gate passage is painted at street level.
    // Needs canal-towns 0.2.26+ (io.github.connerkward.canaltowns.TownRoads). Takes effect for villages scanned after a restart.
    public boolean roadsEndAtGates = false;
    // FEATURE FLAG (default OFF until verified). canal-towns streets, market, canal bridges and bank paths become Country Roads'
    // street band of the town: a road docks on a street and follows it instead of painting a parallel path beside it
    // (Country Roads never paints road on a band column). Same canal-towns requirement and restart rule.
    public boolean villageStreetsAreRoad = false;
    // FEATURE FLAG (default ON; Conner 2026-12-16: "its fun to place villages along a road but it shouldn't destroy structures"). A port town
    // (tradewind_harbor_villages:port_town, ports-mod 0.6.4+, io.github.connerkward.ports.TownRoads) puts its streets in Country Roads'
    // street band and its gate (the inland end of the main street) is the only dock, so a road ends at the spine instead of crossing the
    // waterfront row. Independent of roadsEndAtGates, which is canal-towns only. Takes effect for villages scanned after a restart.
    public boolean portTownGates = true;
    /** Villages that publish a StreetEnd (rugged villages, cliff-villages 1.2.0+): a road docks on the village's gate street instead of stopping at its box. Takes effect for villages scanned after a restart. */
    public boolean streetEndsDock = true;

    // FEATURE FLAG (default ON, no-op without Lost Cities). No road column is painted in a chunk Lost Cities generates as a
    // city chunk (ruined or intact): the road ends at the city edge. Soft dependency through Lost Cities' public API.
    public boolean lostCitiesKeepOut = true;
    // FEATURE FLAG (default ON, no-op without Lost Cities). The planner routes AROUND city chunks (plus a 1-chunk margin) instead of
    // through them; a plan that cannot (still inside a city, or a detour over 2x the straight line) is dropped with a log line, and a
    // paint-time run left touching a city side is cleared, so no dead-end stubs. Needs a re-plan: region plans are cached.
    public boolean lostCitiesRouteAround = true;
    // FEATURE FLAG (default ON). Ordinary road columns planned more than roadHeightGuardAbove blocks above, or
    // roadHeightGuardBelow blocks below, the chunk's real surface at paint time, in a connected patch of at least
    // roadHeightGuardMinRun columns, are not painted (planner height came from a
    // noise estimate that differs from the final terrain; otherwise Country Roads builds a pier column up to the road).
    // Planned bridges (kind 2), walkways, tunnels and village door connectors are never touched.
    public boolean roadHeightGuard = true;
    public int roadHeightGuardAbove = 16;
    public int roadHeightGuardBelow = 16;
    public int roadHeightGuardMinRun = 24;   // smallest connected patch (columns, per chunk) that is dropped; shorter ones are gaps the road bridges

    // MM-D507: chunks converted from the older world ("kept") are judged by the real ground in <world>/data/keepmask_ground.bin.
    public boolean keepGroundSampling = true;      // planner reads height/water from the table inside kept chunks
    public double keepWaterRefusePercent = 25.0;   // refuse a planned road when more than this % of its points in kept chunks are water (100 = off)
    public int keepEdgeBufferChunks = 8;           // nothing is placed within this many chunks of the kept/new chunk boundary, either side (0 = off)
    public boolean keepNoPaintOnWater = true;      // retrofit painter skips water columns in kept chunks unless the piece is a real bridge
    // MM-D511 Q211 SEA RULE (default ON, one rule for kept and new chunks; crsupport/SeaRule). A road over water is a bridge
    // along its whole length (no fill/causeway/boardwalk in water). A crossing longer than seaMaxBridgeSpan blocks (dry gaps
    // up to seaJoinGap blocks count as water) is open sea: the road is refused. Water whose narrowest chord is wider than
    // seaOpenWidth blocks is open sea for the router (kept chunks), so roads route round the shore. 0 turns a limit off.
    public boolean seaRules = true;
    public int seaMaxBridgeSpan = 64;
    public int seaJoinGap = 12;
    public int seaOpenWidth = 48;

    // FARMSTEADS (MM-D507 Q193; farmstead/Farmstead). Every lone wheat field Country Roads plans (outside any village's piece
    // boxes) gets one small farmhouse from the CLOSEST village's own building set beside the field next to its road, and one
    // farmer villager bound to a composter in or beside it. Once per field, deterministic. Site rules as civ-layer growth
    // (MM-D508): no water within 2 blocks, ground range at most farmsteadMaxRange, sloped fill/cut round the pad.
    public boolean farmsteads = true;
    public boolean farmsteadLoneOnly = true;     // false = also fields inside a village's piece boxes
    public int farmsteadVillageSearch = 64;      // chunks searched for the closest village (style source)
    public int farmsteadMaxRange = 3;            // largest ground height spread over the footprint

    public int portKeepOutRadius = 0;
    public List<String> portKeepOutElements = new ArrayList<>();   // pool-element id prefixes of waterside pieces; empty by default (portKeepOutRadius is 0 anyway)

    // WAYSIDE STRUCTURES (mixin/CampsWaysideMixin). Country Roads' wayside-camp hook (plan/Camps) puts one structure
    // about 20 blocks beside a planned road (edges of 500+ blocks, about one per 1,250 blocks of road), during
    // structure_starts, from the road plan, so it is the only placement that knows where roads will be. It is active when
    // some structure set's path starts with "abandoned_camp" (Vanilla Backport's minecraft:abandoned_camp) and picks the
    // first camp variant whose biomes() contains the spot's biome. Structure ids listed here are tried FIRST, by the same
    // rule: if the spot's biome is in the listed structure's own biome tag, that structure is placed instead of a camp.
    // The structure's own placement is untouched, so remove it from its structure set (datapack) if it should appear
    // only by roads. Empty (default) = stock behaviour. Takes effect on world (re)load.
    public List<String> waysideStructures = new ArrayList<>();

    // NOTE: gate/stable PLACEMENT is not owned by Caravan Roads. The road graph exposes each
    // settlement's entrance via GraphNode.gate()/gateFacing() (see the API); a content mod such as
    // hoofwear's inns-&-stables consumes that to place its own buildings at the gate. Caravan Roads
    // is a roads/graph mod — it publishes where the gate is, it doesn't build there.

    /** Every extra structure id to register as a destination = legacy roadDestinations + roadTiers keys. */
    public java.util.Set<String> allDestinationIds() {
        java.util.Set<String> ids = new java.util.HashSet<>(roadDestinations);
        if (roadTiers != null) ids.addAll(roadTiers.keySet());
        return ids;
    }

    /** Keep-chance for a destination by its structure id: an explicit roadTiers entry, else the
     *  village/default chance. Clamped to [0,1]. */
    public double keepChance(String structureId) {
        Double c = roadTiers == null ? null : roadTiers.get(structureId);
        double v = c != null ? c : villageConnectChance;
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static CaravanConfig INSTANCE;

    public static CaravanConfig get() {
        if (INSTANCE == null) INSTANCE = load();
        return INSTANCE;
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("countryroads-caravan.json");
    }

    private static CaravanConfig load() {
        try {
            Path f = file();
            if (Files.exists(f)) {
                CaravanConfig c = GSON.fromJson(Files.readString(f), CaravanConfig.class);
                if (c != null) return c;
            }
        } catch (Exception e) {
            LOG.warn("caravan config read failed ({}); using defaults", e.toString());
        }
        CaravanConfig c = new CaravanConfig();
        c.save();
        return c;
    }

    public void save() {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(this));
        } catch (Exception e) {
            LOG.warn("caravan config write failed: {}", e.toString());
        }
    }
}
