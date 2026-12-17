package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Mutable storage record for one graph edge, plus the arc-length primitives (cumulative length table,
 * {@code pointAt}/{@code segmentAt}/{@code subpath}) the API's {@code PathView} is built on.
 * {@code lengthBlocks} is the measured polyline arc length; {@code signDistance} is what the sign
 * says — kept separate, never reconciled.
 */
public final class EdgeRecord {

    public String id;
    public String nodeA;
    public String nodeB;
    public EdgeKind kind = EdgeKind.ROAD;
    public EdgeStatus status = EdgeStatus.PLANNED;
    public List<BlockPos> polyline = new ArrayList<>();
    public double lengthBlocks;
    public int signDistance = -1;       // -1 = none captured
    public boolean sharedCorridor;

    /** Water-route rating; set only on {@code kind=WATER} edges (ports → caravan-roads seam). -1 = unset. */
    public int maxVesselClass = -1;     // 1 boat · 2 Small Ships · 3 Sable hull
    public int bottleneckWidth = -1;
    public int bottleneckDepth = -1;

    /** Block-level walk result (see {@link dev.connerward.caravanroads.api.Traversal}); UNCHECKED until walked. */
    public dev.connerward.caravanroads.api.Traversal.State travState = dev.connerward.caravanroads.api.Traversal.State.UNCHECKED;
    public dev.connerward.caravanroads.api.Traversal.Reason travReason = dev.connerward.caravanroads.api.Traversal.Reason.NONE;
    public BlockPos travBad;
    public String travDetail = "";
    public long travChecked;

    public dev.connerward.caravanroads.api.Traversal traversal() {
        return new dev.connerward.caravanroads.api.Traversal(travState, travReason, travBad, travDetail, travChecked);
    }

    public void setTraversal(dev.connerward.caravanroads.api.Traversal t) {
        travState = t.state(); travReason = t.reason(); travBad = t.firstBad(); travDetail = t.detail(); travChecked = t.checkedAt();
    }

    /** Captured gallows-sign block positions on this edge, each tied to the destination node it names. */
    public final java.util.List<SignRef> signs = new java.util.ArrayList<>();

    /** One captured sign: its block position and the id of the destination node its FRONT line names. */
    public static final class SignRef {
        public net.minecraft.core.BlockPos pos;
        public String destNodeId;
        public SignRef() {}
        public SignRef(net.minecraft.core.BlockPos p, String d) { pos = p; destNodeId = d; }
    }

    private transient double[] cum;     // cumulative arc length; rebuilt on demand

    public EdgeRecord() {}

    /** Add a captured sign, deduped by block position. Returns true if it was newly added. */
    public boolean addSign(net.minecraft.core.BlockPos pos, String destNodeId) {
        for (SignRef s : signs) {
            if (s.pos != null && s.pos.equals(pos)) {
                s.destNodeId = destNodeId; // refresh destination if re-captured at the same pos
                return false;
            }
        }
        signs.add(new SignRef(pos, destNodeId));
        return true;
    }

    /** Deterministic id from the unordered node-id pair. */
    public static String edgeId(String a, String b) {
        return dev.connerward.caravanroads.api.GraphIds.roadEdge(a, b);
    }

    public OptionalInt signDistanceOpt() {
        return signDistance >= 0 ? OptionalInt.of(signDistance) : OptionalInt.empty();
    }

    private double[] cum() {
        double[] c = cum;
        if (c != null && c.length == polyline.size()) return c;
        c = new double[polyline.size()];
        for (int i = 1; i < polyline.size(); i++) {
            c[i] = c[i - 1] + Math.sqrt(polyline.get(i - 1).distSqr(polyline.get(i)));
        }
        cum = c;
        return c;
    }

    /** Recompute lengthBlocks from the polyline. */
    public void recomputeLength() {
        double[] c = cum();
        lengthBlocks = c.length == 0 ? 0 : c[c.length - 1];
    }

    public Optional<BlockPos> pointAt(double d) {
        if (polyline.isEmpty()) return Optional.empty();
        double[] c = cum();
        double total = c[c.length - 1];
        double dist = Math.max(0, Math.min(total, d));
        for (int i = 1; i < c.length; i++) {
            if (c[i] >= dist) {
                double seg = c[i] - c[i - 1];
                double t = seg <= 0 ? 0 : (dist - c[i - 1]) / seg;
                BlockPos a = polyline.get(i - 1), b = polyline.get(i);
                return Optional.of(BlockPos.containing(
                        a.getX() + (b.getX() - a.getX()) * t,
                        a.getY() + (b.getY() - a.getY()) * t,
                        a.getZ() + (b.getZ() - a.getZ()) * t));
            }
        }
        return Optional.of(polyline.get(polyline.size() - 1));
    }

    public OptionalInt segmentAt(double d) {
        if (polyline.size() < 2) return OptionalInt.empty();
        double[] c = cum();
        double dist = Math.max(0, Math.min(c[c.length - 1], d));
        for (int i = 1; i < c.length; i++) if (c[i] >= dist) return OptionalInt.of(i - 1);
        return OptionalInt.of(c.length - 2);
    }

    public List<BlockPos> subpath(double from, double to) {
        List<BlockPos> out = new ArrayList<>();
        if (polyline.isEmpty()) return out;
        double[] c = cum();
        double lo = Math.max(0, Math.min(from, to));
        double hi = Math.min(c[c.length - 1], Math.max(from, to));
        pointAt(lo).ifPresent(out::add);
        for (int i = 0; i < c.length; i++) if (c[i] > lo && c[i] < hi) out.add(polyline.get(i));
        pointAt(hi).ifPresent(out::add);
        return out;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putString("a", nodeA);
        t.putString("b", nodeB);
        t.putString("kind", kind.name());
        t.putString("status", status.name());
        t.putDouble("len", lengthBlocks);
        t.putInt("sign", signDistance);
        t.putBoolean("shared", sharedCorridor);
        if (maxVesselClass >= 0) {
            t.putInt("vclass", maxVesselClass);
            t.putInt("vwidth", bottleneckWidth);
            t.putInt("vdepth", bottleneckDepth);
        }
        if (travState != dev.connerward.caravanroads.api.Traversal.State.UNCHECKED) {
            t.putString("tstate", travState.name());
            t.putString("treason", travReason.name());
            if (travBad != null) t.putLong("tbad", travBad.asLong());
            t.putString("tdetail", travDetail);
            t.putLong("tchk", travChecked);
        }
        long[] pl = new long[polyline.size()];
        for (int i = 0; i < pl.length; i++) pl[i] = polyline.get(i).asLong();
        t.putLongArray("poly", pl);
        ListTag sg = new ListTag();
        for (SignRef s : signs) {
            if (s.pos == null) continue;
            CompoundTag c = new CompoundTag();
            c.putLong("pos", s.pos.asLong());
            if (s.destNodeId != null) c.putString("dest", s.destNodeId);
            sg.add(c);
        }
        t.put("signs", sg);
        return t;
    }

    public static EdgeRecord load(CompoundTag t) {
        EdgeRecord e = new EdgeRecord();
        e.id = t.getString("id");
        e.nodeA = t.getString("a");
        e.nodeB = t.getString("b");
        e.kind = EdgeKind.valueOf(t.getString("kind"));
        e.status = EdgeStatus.valueOf(t.getString("status"));
        e.lengthBlocks = t.getDouble("len");
        e.signDistance = t.contains("sign") ? t.getInt("sign") : -1;
        e.sharedCorridor = t.getBoolean("shared");
        if (t.contains("vclass")) {
            e.maxVesselClass = t.getInt("vclass");
            e.bottleneckWidth = t.getInt("vwidth");
            e.bottleneckDepth = t.getInt("vdepth");
        }
        if (t.contains("tstate")) {
            try {
                e.travState = dev.connerward.caravanroads.api.Traversal.State.valueOf(t.getString("tstate"));
                e.travReason = dev.connerward.caravanroads.api.Traversal.Reason.valueOf(t.getString("treason"));
            } catch (IllegalArgumentException ex) {
                e.travState = dev.connerward.caravanroads.api.Traversal.State.UNCHECKED;
                e.travReason = dev.connerward.caravanroads.api.Traversal.Reason.NONE;
            }
            if (t.contains("tbad")) e.travBad = BlockPos.of(t.getLong("tbad"));
            e.travDetail = t.getString("tdetail");
            e.travChecked = t.getLong("tchk");
        }
        for (long l : t.getLongArray("poly")) e.polyline.add(BlockPos.of(l));
        for (Tag tag : t.getList("signs", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            BlockPos pos = BlockPos.of(c.getLong("pos"));
            String dest = c.contains("dest") ? c.getString("dest") : null;
            e.signs.add(new SignRef(pos, dest));
        }
        return e;
    }
}
