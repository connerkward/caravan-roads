package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.CanalVeto;
import io.github.profetgit.countryroads.world.FastHeights;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * MM-D511 Q207 ({@code CaravanConfig.oracleHonorsStartVeto}): Country Roads' village prediction ({@code tryGenerate}) calls the
 * structure's {@code findValidGenerationPoint}, never {@code Structure.generate}, so canal-towns' start veto
 * ({@code StartVeto.check}) did not run for road planning. Here the generated stub is run through the same check; a vetoed
 * start becomes "generation failed" ({@code Optional.empty()} out of {@code FastHeights.with}, which {@code tryGenerate} turns
 * into null = try the set's next entry), exactly what an INVALID_START does in real generation. Razed villages are not vetoed
 * (the razed overlay is not applied here), so a razed ruin still counts as a village for roads.
 *
 * <p>The check runs inside {@code FastHeights.with}, so {@code getBaseHeight} is Country Roads' predicted terrain, the same
 * source its footprints use; real generation uses the noise height (see {@code StartVeto}'s class comment for the cases where
 * the two can differ).
 */
@Mixin(value = VillageOracle.class, remap = false)
public abstract class VillageOracleVetoMixin implements dev.connerward.caravanroads.crsupport.RealCheck {
    @Shadow @org.spongepowered.asm.mixin.Final private ServerLevel level;
    @Shadow @org.spongepowered.asm.mixin.Final private ChunkGenerator generator;
    @Shadow @org.spongepowered.asm.mixin.Final private RandomState randomState;
    @Shadow @org.spongepowered.asm.mixin.Final private ChunkGeneratorStructureState state;

    private static final ThreadLocal<Object[]> CARAVANROADS$CALL = new ThreadLocal<>();

    @Shadow @org.spongepowered.asm.mixin.Final private java.util.List<net.minecraft.core.Holder<StructureSet>> sets;
    @Shadow protected abstract Optional<VillageOracle.Village> tryGenerate(StructureSet.StructureSelectionEntry entry, ChunkPos cp);

    private static final java.util.concurrent.atomic.AtomicInteger CARAVANROADS$REFUSED = new java.util.concurrent.atomic.AtomicInteger();

    @Shadow @org.spongepowered.asm.mixin.Final private java.util.concurrent.ConcurrentHashMap<Long, VillageOracle.Footprint> footprints;

    /**
     * MM-399: before the footprint of a village is built (a cached, once-per-village computation that runs inside FastHeights), run the real
     * Structure.generate for it here, outside FastHeights, and hand its pieces to the footprint build ({@link dev.connerward.caravanroads.crsupport.RealPieces}).
     */
    @Inject(method = "footprint", at = @At("HEAD"))
    private void caravanroads$realFootprint(VillageOracle.Village v, CallbackInfoReturnable<VillageOracle.Footprint> cir) {
        if (!CaravanConfig.get().footprintFromRealGenerate || footprints.containsKey(v.key())) return;
        var store = dev.connerward.caravanroads.crsupport.OracleStore.layouts((VillageOracle) (Object) this)[0];
        List<net.minecraft.world.level.levelgen.structure.StructurePiece> pieces = null;
        byte[] saved = store.get(v.key());
        if (saved != null) {   // the verdict check (or an earlier session) already generated this start: no second layout
            try {
                var tag = net.minecraft.nbt.NbtIo.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(saved)), net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                var st = net.minecraft.world.level.levelgen.structure.StructureStart.loadStaticStart(
                        net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext.fromLevel(level), tag, state.getLevelSeed());
                if (st != null && st.isValid()) pieces = st.getPieces();
            } catch (Exception | LinkageError e) {
                CaravanRoads.LOG.warn("CR-FOOTPRINT saved layout of {} unreadable ({}); generating it", v.chunk(), e.toString());
            }
        }
        if (pieces == null) {
            var holder = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE).getHolder(
                    net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE, v.structure()));
            if (holder.isEmpty()) return;
            var st = caravanroads$realStart(holder.get().value(), v.chunk());
            if (st == null || !st.isValid()) return;
            caravanroads$keepLayout(v.chunk(), st);
            pieces = st.getPieces();
        }
        dev.connerward.caravanroads.crsupport.RealPieces.put(v.chunk().toLong(), pieces);
    }

    /** Save the real start (vanilla NBT) with the verdicts: the footprint is built from it, and a restart reads it instead of generating. */
    @Unique
    private void caravanroads$keepLayout(ChunkPos cp, net.minecraft.world.level.levelgen.structure.StructureStart st) {
        try {
            var tag = st.createTag(net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext.fromLevel(level), cp);
            var bos = new java.io.ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.write(tag, new java.io.DataOutputStream(bos));
            dev.connerward.caravanroads.crsupport.OracleStore.layouts((VillageOracle) (Object) this)[0].put(cp.toLong(), bos.toByteArray());
        } catch (Exception e) {
            CaravanRoads.LOG.warn("CR-FOOTPRINT could not save the layout of {}: {}", cp, e.toString());
        }
    }

    @Inject(method = "tryGenerate", at = @At("HEAD"))
    private void caravanroads$begin(StructureSet.StructureSelectionEntry entry, ChunkPos cp, CallbackInfoReturnable<Optional<VillageOracle.Village>> cir) {
        CARAVANROADS$CALL.set(new Object[]{entry, cp});
    }

    @Inject(method = "tryGenerate", at = @At("RETURN"))
    private void caravanroads$end(StructureSet.StructureSelectionEntry entry, ChunkPos cp, CallbackInfoReturnable<Optional<VillageOracle.Village>> cir) {
        CARAVANROADS$CALL.remove();
    }

    /** Would real generation keep this start? The same Structure.generate ChunkGenerator.tryGenerateStructure calls, on real heights (no FastHeights). */
    @Unique
    private boolean caravanroads$realValid(StructureSet.StructureSelectionEntry entry, ChunkPos cp) {
        net.minecraft.world.level.levelgen.structure.StructureStart st = caravanroads$realStart(entry.structure().value(), cp);
        if (st != null && st.isValid()) caravanroads$keepLayout(cp, st);
        return st != null && st.isValid();
    }

    @Unique
    private net.minecraft.world.level.levelgen.structure.StructureStart caravanroads$realStart(Structure s, ChunkPos cp) {
        for (int attempt = 0; ; attempt++) {
            try {
                net.minecraft.world.level.levelgen.structure.StructureStart st;
                if (VillageOracle.concurrentPalettes) {
                    st = s.generate(level.registryAccess(), generator, generator.getBiomeSource(), randomState, level.getStructureManager(), state.getLevelSeed(), cp, 0, level, b -> s.biomes().contains(b));
                } else synchronized (VillageOracle.JIGSAW) {   // Country Roads' own jigsaw lock
                    st = s.generate(level.registryAccess(), generator, generator.getBiomeSource(), randomState, level.getStructureManager(), state.getLevelSeed(), cp, 0, level, b -> s.biomes().contains(b));
                }
                return st;
            } catch (java.util.ConcurrentModificationException e) {
                if (attempt >= 3) throw e;
                Thread.onSpinWait();
            }
        }
    }

    /** null = this entry does not give a village (try the next); empty = a non-village structure stands here; present = a village that real generation keeps. */
    @Unique
    private Optional<VillageOracle.Village> caravanroads$entry(StructureSet.StructureSelectionEntry entry, ChunkPos cp) {
        Optional<VillageOracle.Village> v = tryGenerate(entry, cp);
        if (v == null || v.isEmpty()) return v;
        if (caravanroads$realValid(entry, cp)) return v;
        if (CARAVANROADS$REFUSED.incrementAndGet() <= 20000)
            CaravanRoads.LOG.info("CR-ORACLE real generation refuses {} at chunk {}", entry.structure().unwrapKey().map(k -> k.location().toString()).orElse("?"), cp);
        return null;
    }

    @Override
    public Optional<VillageOracle.Village> caravanroads$verify(int setIndex, ChunkPos c) {
        StructureSet set = sets.get(setIndex).value();
        java.util.ArrayList<StructureSet.StructureSelectionEntry> options = new java.util.ArrayList<>(set.structures());
        if (options.size() == 1) {
            Optional<VillageOracle.Village> v = caravanroads$entry(options.get(0), c);
            return v == null ? Optional.empty() : v;
        }
        net.minecraft.world.level.levelgen.WorldgenRandom random = new net.minecraft.world.level.levelgen.WorldgenRandom(new net.minecraft.world.level.levelgen.LegacyRandomSource(0L));
        random.setLargeFeatureSeed(state.getLevelSeed(), c.x, c.z);
        int total = 0;
        for (StructureSet.StructureSelectionEntry o : options) total += o.weight();
        while (!options.isEmpty()) {
            int choice = random.nextInt(total), index = 0;
            java.util.Iterator<StructureSet.StructureSelectionEntry> it = options.iterator();
            while (it.hasNext()) { StructureSet.StructureSelectionEntry o = it.next(); if ((choice -= o.weight()) < 0) break; index++; }
            StructureSet.StructureSelectionEntry selected = options.get(index);
            Optional<VillageOracle.Village> v = caravanroads$entry(selected, c);
            if (v != null) return v;
            options.remove(index);
            total -= selected.weight();
        }
        return Optional.empty();
    }

    @Redirect(method = "tryGenerate", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/FastHeights;with(Ljava/util/function/Supplier;)Ljava/lang/Object;"))
    private Object caravanroads$veto(Supplier<?> gen) {
        Object r = FastHeights.with(gen);
        Object[] call = CARAVANROADS$CALL.get();
        if (call == null || !(r instanceof Optional<?> o) || o.isEmpty() || !CaravanConfig.get().oracleHonorsStartVeto || !CanalVeto.available()) return r;
        try {
            var entry = (StructureSet.StructureSelectionEntry) call[0];
            ChunkPos cp = (ChunkPos) call[1];
            Structure self = entry.structure().value();
            if (!CanalVeto.realGenerationVetoes(self)) return r;   // real generation never vetoes this class (overrides generate), so it exists
            Structure.GenerationStub stub = (Structure.GenerationStub) o.get();
            // memoised: StartVeto.check calls bb.get() up to 4x and each build re-runs jigsaw + bridge generation (cr-deadlock.md)
            Supplier<BoundingBox> bb = new dev.connerward.caravanroads.crsupport.Memo<>(() -> VillageOracle.jigsaw(() -> stub.getPiecesBuilder().build().calculateBoundingBox()));
            String why = FastHeights.with(() -> CanalVeto.check(level.registryAccess(), generator, generator.getBiomeSource(), randomState,
                    state.getLevelSeed(), cp, self, bb, level));
            if (why != null) {
                CaravanRoads.LOG.debug("CR-VETO oracle: {} at chunk {} {}", entry.structure().unwrapKey().map(k -> k.location().toString()).orElse("?"), cp, why);
                return Optional.empty();
            }
        } catch (RuntimeException e) {
            CaravanRoads.LOG.warn("CR-VETO oracle check skipped: {}", e.toString());
        }
        return r;
    }
}
