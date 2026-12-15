package dev.connerward.caravanroads.graph;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import dev.connerward.caravanroads.api.EdgeStatus;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * {@code /countryroads graph status|export|backfill} — ops-only (permission level 2) visibility
 * and control over the Phase-1 capture graph. Registers under the same "countryroads" root
 * {@code DevCommands} uses (Brigadier merges same-name literal nodes, so this just adds a
 * "graph" child); does not touch painting/routing.
 */
public final class GraphCommands {

    private GraphCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("countryroads").requires(s -> s.hasPermission(2))
                .then(Commands.literal("graph")
                        .then(Commands.literal("status").executes(GraphCommands::status))
                        .then(Commands.literal("export").executes(GraphCommands::export))
                        .then(Commands.literal("backfill").executes(GraphCommands::backfill))));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        CaravanGraphState g = CaravanGraphState.get(level);
        int nodes = g.nodes().size();
        int edges = g.edges().size();
        int painted = 0, road = 0, water = 0, waterAdj = 0, ctov = 0, vanilla = 0, fromPorts = 0;
        for (EdgeRecord e : g.edges()) {
            if (e.status == EdgeStatus.PAINTED) painted++;
            if (e.kind == dev.connerward.caravanroads.api.EdgeKind.WATER) water++; else road++;
        }
        for (NodeRecord n : g.nodes()) {
            if (n.waterAdjacent) waterAdj++;
            if (n.tags.contains("source:ports")) fromPorts++;
            for (String t : n.tags) {
                if (t.startsWith("structure:ctov:")) ctov++;
                else if (t.startsWith("structure:minecraft:")) vanilla++;
            }
        }
        final String msg = "Caravan graph: " + nodes + " node(s) [" + vanilla + " vanilla, " + ctov + " CTOV, " + waterAdj
                + " water-adjacent, " + fromPorts + " registered by ports], " + edges + " edge(s) [" + road + " ROAD, " + water
                + " WATER; " + painted + " painted, " + (edges - painted) + " planned/failed]";
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        return nodes + edges;
    }

    private static int export(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        CaravanGraphState g = CaravanGraphState.get(level);
        GraphJsonExport.export(level, g);
        ctx.getSource().sendSuccess(() -> Component.literal("Caravan graph export queued -> world/data/countryroads/graph.json"), false);
        return 1;
    }

    private static int backfill(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        boolean started = GraphBackfill.start(level);
        ctx.getSource().sendSuccess(() -> Component.literal(started
                ? "Caravan graph backfill started in the background (see server log for region/candidate/failure counts)"
                : "Caravan graph backfill not started (disabled, no road network here, or a run is in progress)"), false);
        return started ? 1 : 0;
    }
}
