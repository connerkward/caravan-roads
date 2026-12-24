package dev.connerward.caravanroads.atlas.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.connerward.caravanroads.atlas.OverlayGraph;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Vector4d;
import org.slf4j.Logger;
import pepjebs.mapatlases.client.screen.AtlasOverviewScreen;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Draws the trade graph over the Map Atlases overview screen (class loaded only when map_atlases is). Reads the map widget's view
 * (centre, zoom, map size, rectangle) by reflection, projects block coordinates with {@link OverlayGraph#project}, and draws
 * polylines coloured by route type, node icons by kind with their names, a legend and a Roads button, inside the widget's scissor. The map's pixels and
 * decorations are never touched.
 */
public final class AtlasHooks {
    private static final Logger LOG = LogUtils.getLogger();
    static final int[] ROUTE_COLOUR = {0xFFE8A33D, 0xFFE8A33D, 0xFF3DA5FF, 0xFF22D3C5, 0xFFFFFFFF};
    static final String[] ROUTE_KEY = {"road", "planned", "sea"};
    static final int[] KIND_COLOUR = {0xFFF4F0E6, 0xFF2F6FE0, 0xFFA0642D};
    static final String[] KIND_KEY = {"town", "port", "stop"};

    private static Field fWidget, fWx, fWy, fWw, fWh, fZoom, fCx, fCz, fBlocks, fScale;
    private static boolean failed;

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    /** The widget's view of the world, read each frame. */
    private record View(double left, double top, double w, double h, double zoom, double cx, double cz, int blocks, float scale) {
        double[] at(double wx, double wz) { return OverlayGraph.project(wx, wz, cx, cz, zoom, blocks, left, top, w, h); }
    }

    private static View view(AtlasOverviewScreen s) {
        if (failed) return null;
        try {
            if (fWidget == null) {
                fWidget = field(AtlasOverviewScreen.class, "mapWidget");
                fScale = field(AtlasOverviewScreen.class, "globalScale");
                Class<?> w = fWidget.getType();
                fWx = field(w, "x"); fWy = field(w, "y"); fWw = field(w, "width"); fWh = field(w, "height");
                fZoom = field(w, "zoomLevel"); fCx = field(w, "currentXCenter"); fCz = field(w, "currentZCenter"); fBlocks = field(w, "mapBlocksSize");
            }
            Object w = fWidget.get(s);
            if (w == null) return null;
            return new View(fWx.getInt(w), fWy.getInt(w), fWw.getInt(w), fWh.getInt(w), fZoom.getFloat(w), fCx.getDouble(w), fCz.getDouble(w),
                    fBlocks.getInt(w), fScale.getFloat(s));
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            LOG.error("[caravanroads/atlas] Map Atlases widget layout not as expected; road overlay disabled", e);
            return null;
        }
    }

    /** Roads on/off button in screen GUI pixels (normal text size), on the dark side of the book next to the Atlas's own side buttons: it covers no map. */
    private static Rect button(AtlasOverviewScreen s, View v, Font font) {
        Vector4d p = s.bookToScreenCoords(v.left + v.w + BUTTON_DX, v.top + v.h * BUTTON_AT);
        int w = Math.max(font.width(Component.translatable("tradewind_caravan_roads.atlas.on")), font.width(Component.translatable("tradewind_caravan_roads.atlas.off"))) + 10;
        return new Rect(p.x, p.y, w, 14);
    }

    private static final double BUTTON_DX = 40, BUTTON_AT = 0.55;

    private record Rect(double x, double y, double w, double h) {
        boolean has(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    @SubscribeEvent
    public void onKey(ScreenEvent.KeyPressed.Pre e) {
        if (e.getScreen() instanceof AtlasOverviewScreen s && !s.isEditingText() && AtlasClient.TOGGLE.matches(e.getKeyCode(), e.getScanCode())) {
            AtlasClient.enabled = !AtlasClient.enabled;
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onClick(ScreenEvent.MouseButtonPressed.Pre e) {
        if (!(e.getScreen() instanceof AtlasOverviewScreen s) || e.getButton() != 0 || s.isEditingText()) return;
        View v = view(s);
        if (v == null) return;
        if (button(s, v, Minecraft.getInstance().font).has(e.getMouseX(), e.getMouseY())) {
            AtlasClient.enabled = !AtlasClient.enabled;
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onRender(ScreenEvent.Render.Post e) {
        if (!(e.getScreen() instanceof AtlasOverviewScreen s)) return;
        View v = view(s);
        if (v == null) return;
        GuiGraphics g = e.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        Vector4d mouse = s.screenToBookCoords(e.getMouseX(), e.getMouseY());
        boolean overworld = s.getSelectedSlice().dimension().equals(Level.OVERWORLD);
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(s.width / 2.0F, s.height / 2.0F, 0.0F);
        pose.scale(v.scale(), v.scale(), 1.0F);
        pose.translate(-s.width / 2.0F, -s.height / 2.0F, 60.0F);
        Vector4d a = s.bookToScreenCoords(v.left(), v.top()), b = s.bookToScreenCoords(v.left() + v.w(), v.top() + v.h());
        g.enableScissor((int) a.x, (int) a.y, (int) b.x, (int) b.y);
        OverlayGraph.Node hover = null;
        if (AtlasClient.enabled && overworld) hover = drawGraph(g, v, AtlasClient.graph, mouse.x, mouse.y);
        g.disableScissor();
        pose.popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);   // above everything the Atlas screen drew
        drawButton(g, font, button(s, v, font), e.getMouseX(), e.getMouseY());
        if (AtlasClient.enabled && overworld) drawLegend(g, font, s, v, AtlasClient.graph);
        g.pose().popPose();
        if (hover != null) {
            g.renderTooltip(font, List.of(Component.literal(hover.name()).getVisualOrderText(),
                    Component.translatable("tradewind_caravan_roads.atlas.kind." + KIND_KEY[hover.kind()]).withStyle(net.minecraft.ChatFormatting.GRAY).getVisualOrderText()),
                    e.getMouseX(), e.getMouseY());
        }
    }

    private static void drawButton(GuiGraphics g, Font font, Rect r, int mx, int my) {
        boolean on = AtlasClient.enabled, hot = r.has(mx, my);
        int x = (int) r.x(), y = (int) r.y(), w = (int) r.w(), h = (int) r.h();
        g.fill(x, y, x + w, y + h, on ? (hot ? 0xFF4C7A35 : 0xFF3A5A2A) : (hot ? 0xFF555555 : 0xFF333333));
        g.renderOutline(x, y, w, h, on ? 0xFFE8A33D : 0xFF999999);
        g.drawCenteredString(font, Component.translatable(on ? "tradewind_caravan_roads.atlas.on" : "tradewind_caravan_roads.atlas.off"), x + w / 2, y + 3, on ? 0xFFFFFFFF : 0xFFBBBBBB);
    }

    /** Key to the lines and markers, on a parchment card left of the book (screen GUI pixels, full-size text, dark ink). Lists only what the graph holds. */
    private static void drawLegend(GuiGraphics g, Font font, AtlasOverviewScreen s, View v, OverlayGraph graph) {
        if (graph.nodes().isEmpty()) {
            g.drawCenteredString(font, Component.translatable("tradewind_caravan_roads.atlas.empty"), s.width / 2, s.height / 2, 0xFFE0E0E0);
            return;
        }
        boolean[] hasRoute = new boolean[ROUTE_KEY.length], hasKind = new boolean[KIND_KEY.length];
        for (OverlayGraph.Edge e : graph.edges()) {
            if (e.type() == OverlayGraph.ROAD_BUILT) hasRoute[0] = true;
            else if (e.type() == OverlayGraph.ROAD_PLANNED) hasRoute[1] = true;
            else hasRoute[2] = true;
        }
        for (OverlayGraph.Node n : graph.nodes()) hasKind[Math.min(n.kind(), KIND_KEY.length - 1)] = true;
        java.util.List<Object[]> rows = new java.util.ArrayList<>();   // {kind of sample, index, text}
        for (int i = 0; i < ROUTE_KEY.length; i++) if (hasRoute[i]) rows.add(new Object[] {0, i, Component.translatable("tradewind_caravan_roads.atlas.legend." + ROUTE_KEY[i])});
        for (int i = 0; i < KIND_KEY.length; i++) if (hasKind[i]) rows.add(new Object[] {1, i, Component.translatable("tradewind_caravan_roads.atlas.kind." + KIND_KEY[i])});
        int tw = 0;
        for (Object[] r : rows) tw = Math.max(tw, font.width((Component) r[2]));
        int rowH = 14, w = 30 + tw + 6, h = rows.size() * rowH + 8;
        Vector4d edge = s.bookToScreenCoords(v.left() - 20, v.top());
        int x = (int) Math.max(3, edge.x - w - 4), y = (int) edge.y;
        g.fill(x, y, x + w, y + h, 0xFFE9D8AE);
        g.renderOutline(x, y, w, h, 0xFF5A3D1E);
        int cy = y + 4;
        for (Object[] r : rows) {
            int mid = cy + rowH / 2;
            if ((int) r[0] == 0) {
                int i = (int) r[1];
                if (i == 0) { line(g, x + 5, mid, x + 25, mid, 5f, 0xFF000000, 0, 0); line(g, x + 5, mid, x + 25, mid, 3f, ROUTE_COLOUR[0], 0, 0); }
                else if (i == 1) line(g, x + 5, mid, x + 25, mid, 3f, 0xFFB5651D, 5, 3);
                else { line(g, x + 5, mid, x + 25, mid, 5f, 0xFF001030, 0, 0); line(g, x + 5, mid, x + 25, mid, 3f, ROUTE_COLOUR[2], 0, 0); }
            } else {
                icon(g, (int) r[1], x + 15, mid, 1.2f);
            }
            g.drawString(font, (Component) r[2], x + 30, cy + 3, 0xFF2B1B0A, false);
            cy += rowH;
        }
    }

    /** Draws routes then places; returns the place under the mouse (book coordinates), if any. */
    private static OverlayGraph.Node drawGraph(GuiGraphics g, View v, OverlayGraph graph, double mx, double my) {
        double minX = v.left() - 8, maxX = v.left() + v.w() + 8, minY = v.top() - 8, maxY = v.top() + v.h() + 8;
        // line weight, casing and planned roads follow the zoom: thin and quiet when the whole network is in view, full weight zoomed in
        float f = (float) Math.max(0.3, Math.min(1.0, v.w() / (v.zoom() * v.blocks()) * 6.4));
        // under-layers first so built roads sit above planned ones
        for (int pass : new int[] {OverlayGraph.ROAD_PLANNED, OverlayGraph.SEA, OverlayGraph.SEA_ICED, OverlayGraph.CANAL, OverlayGraph.ROAD_BUILT}) {
            for (OverlayGraph.Edge e : graph.edges()) {
                if (e.type() != pass) continue;
                int[] pts = e.pts();
                double[] prev = null;
                for (int i = 0; i + 1 < pts.length; i += 2) {
                    double[] cur = v.at(pts[i], pts[i + 1]);
                    if (prev != null && !(Math.max(prev[0], cur[0]) < minX || Math.min(prev[0], cur[0]) > maxX
                            || Math.max(prev[1], cur[1]) < minY || Math.min(prev[1], cur[1]) > maxY)) {
                        segment(g, prev, cur, e.type(), f);
                    }
                    prev = cur;
                }
            }
        }
        OverlayGraph.Node hover = null;
        double best = 36;
        // icons shrink as the view zooms out so a whole network stays legible (full size at about 1000 blocks across the widget)
        float s = (float) Math.max(0.5, Math.min(1.0, v.w() / (v.zoom() * v.blocks()) * 6.4));
        Font font = Minecraft.getInstance().font;
        java.util.List<double[]> taken = new java.util.ArrayList<>();   // x, y, w, h of icons and labels already placed
        List<OverlayGraph.Node> shown = new java.util.ArrayList<>();
        for (OverlayGraph.Node n : graph.nodes()) {
            double[] c = v.at(n.x(), n.z());
            if (c[0] < minX || c[0] > maxX || c[1] < minY || c[1] > maxY) continue;
            double[] box = {c[0] - 4 * s, c[1] - 4 * s, 8 * s, 8 * s};
            boolean hidden = false;
            for (double[] r : taken) if (box[0] < r[0] + r[2] && box[0] + box[2] > r[0] && box[1] < r[1] + r[3] && box[1] + box[3] > r[1]) { hidden = true; break; }
            if (hidden) continue;
            icon(g, n.kind(), (float) c[0], (float) c[1], s);
            taken.add(box);
            shown.add(n);
            double d = (c[0] - mx) * (c[0] - mx) + (c[1] - my) * (c[1] - my);
            if (d < best) { best = d; hover = n; }
        }
        // names: next to the icon, skipped where they would cover another icon or label (hover shows any name)
        float k = 0.5f;
        for (OverlayGraph.Node n : shown) {
            double[] c = v.at(n.x(), n.z());
            double w = font.width(n.name()) * k + 2, h = 9 * k + 1, lx = c[0] + 5 * s, ly = c[1] - h / 2;
            if (lx + w > v.left() + v.w() || ly < v.top() || ly + h > v.top() + v.h()) continue;
            boolean free = true;
            for (double[] r : taken) if (lx < r[0] + r[2] && lx + w > r[0] && ly < r[1] + r[3] && ly + h > r[1]) { free = false; break; }
            if (!free) continue;
            taken.add(new double[] {lx, ly, w, h});
            PoseStack p = g.pose();
            p.pushPose();
            p.translate(lx, ly, 0);
            p.scale(k, k, 1);
            g.fill(0, 0, (int) Math.ceil(w / k), (int) Math.ceil(h / k), 0xB0101010);
            g.drawString(font, n.name(), 1, 1, 0xFFF4F0E6, false);
            p.popPose();
        }
        return hover;
    }

    /** One polyline segment in the colour and style of its route type, on a dark under-stroke so it reads on any biome colour. */
    private static void segment(GuiGraphics g, double[] a, double[] b, int type, float f) {
        float x1 = (float) a[0], y1 = (float) a[1], x2 = (float) b[0], y2 = (float) b[1];
        boolean near = f >= 0.6f;   // casing and planned roads only when zoomed in enough to read them
        switch (type) {
            case OverlayGraph.ROAD_BUILT -> {
                if (near) line(g, x1, y1, x2, y2, 3.0f * f, 0x99000000, 0, 0);
                line(g, x1, y1, x2, y2, 1.6f * f, ROUTE_COLOUR[0], 0, 0);
            }
            case OverlayGraph.ROAD_PLANNED -> { if (near) line(g, x1, y1, x2, y2, 0.9f * f, 0x99E8A33D, 3 * f, 2.5f * f); }
            case OverlayGraph.SEA -> {
                if (near) line(g, x1, y1, x2, y2, 2.6f * f, 0x99001030, 0, 0);
                line(g, x1, y1, x2, y2, 1.3f * f, ROUTE_COLOUR[2], 0, 0);
            }
            case OverlayGraph.CANAL -> line(g, x1, y1, x2, y2, 1.4f * f, ROUTE_COLOUR[3], 1.2f * f, 1.5f * f);
            default -> line(g, x1, y1, x2, y2, 1.3f * f, ROUTE_COLOUR[4], 2 * f, 1.5f * f);
        }
    }

    /** A line of {@code th} GUI px; dashed when {@code dash > 0}. A rotated, scaled 1x1 fill (no vertex code). */
    static void line(GuiGraphics g, float x1, float y1, float x2, float y2, float th, int argb, float dash, float gap) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) return;
        PoseStack p = g.pose();
        p.pushPose();
        p.translate(x1, y1, 0);
        p.mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        p.translate(0, -th / 2, 0);
        if (dash <= 0) {
            p.scale(len, th, 1);
            g.fill(0, 0, 1, 1, argb);
        } else {
            for (float d = 0; d < len; d += dash + gap) {
                p.pushPose();
                p.translate(d, 0, 0);
                p.scale(Math.min(dash, len - d), th, 1);
                g.fill(0, 0, 1, 1, argb);
                p.popPose();
            }
        }
        p.popPose();
    }

    /** Place icon, centred: town = square, port = diamond, stop = small triangle-ish square; light outline for contrast. */
    static void icon(GuiGraphics g, int kind, float cx, float cy, float s) {
        PoseStack p = g.pose();
        p.pushPose();
        p.translate(cx, cy, 0);
        switch (kind) {
            case OverlayGraph.PORT -> {
                p.mulPose(Axis.ZP.rotationDegrees(45));
                p.scale(s, s, 1);
                g.fill(-3, -3, 3, 3, 0xFF101010);
                g.fill(-2, -2, 2, 2, KIND_COLOUR[1]);
            }
            case OverlayGraph.STOP -> {
                p.scale(s, s, 1);
                g.fill(-2, -2, 3, 3, 0xFF101010);
                g.fill(-1, -1, 2, 2, KIND_COLOUR[2]);
            }
            default -> {
                p.scale(s, s, 1);
                g.fill(-3, -3, 4, 4, 0xFF101010);
                g.fill(-2, -2, 3, 3, KIND_COLOUR[0]);
            }
        }
        p.popPose();
    }
}
