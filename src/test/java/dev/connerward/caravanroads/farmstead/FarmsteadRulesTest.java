package dev.connerward.caravanroads.farmstead;

import static org.junit.jupiter.api.Assertions.*;

import dev.connerward.caravanroads.farmstead.FarmsteadRules.Lot;
import dev.connerward.caravanroads.farmstead.FarmsteadRules.Tpl;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarmsteadRulesTest {
    // an ellipse like Country Roads' field: 30 along x, 21 along z
    private static final FarmsteadRules.InField FIELD = (x, z) -> (x / 31.0) * (x / 31.0) + (z / 22.0) * (z / 22.0) <= 1;

    private static List<double[]> road() {
        List<double[]> r = new ArrayList<>();
        for (int x = -80; x <= 80; x++) r.add(new double[] {x, 30});
        return r;
    }

    @Test void lotsAreOutsideFieldNearRoadAndDeterministic() {
        List<Lot> a = FarmsteadRules.candidates(0, 0, road(), 42L, FIELD);
        List<Lot> b = FarmsteadRules.candidates(0, 0, road(), 42L, FIELD);
        assertFalse(a.isEmpty());
        assertEquals(a, b);
        for (Lot l : a) {
            assertFalse(FIELD.at(l.x(), l.z()));
            assertTrue(l.roadDist() >= FarmsteadRules.ROAD_GAP);
        }
        assertTrue(a.get(0).roadDist() < 14, "best lot hugs the road");
        assertNotEquals(a.get(0), FarmsteadRules.candidates(0, 0, road(), 43L, FIELD).get(0));
    }

    @Test void noRoadNoLot() { assertTrue(FarmsteadRules.candidates(0, 0, List.of(), 1L, FIELD).isEmpty()); }

    @Test void footprintClearOfField() {
        assertTrue(FarmsteadRules.clearOfField(new int[] {-5, 30, 3, 36}, FIELD));
        assertFalse(FarmsteadRules.clearOfField(new int[] {-5, 15, 3, 21}, FIELD));
    }

    @Test void doorFacesRoadWhenNearElseField() {
        Lot near = new Lot(0, 30, 6, 0, 36, 0);
        assertEquals(2, FarmsteadRules.doorFacing(near, 0, 0));   // road to the south
        Lot far = new Lot(0, 30, 40, 0, 70, 0);
        assertEquals(0, FarmsteadRules.doorFacing(far, 0, 0));    // field to the north
        assertEquals(1, FarmsteadRules.doorFacing(new Lot(0, 0, 3, 5, 0, 0), 0, 0));
        assertEquals(3, FarmsteadRules.doorFacing(new Lot(0, 0, 3, -5, 1, 0), 0, 0));
    }

    @Test void rotation() {
        assertEquals(0, FarmsteadRules.rotationSteps(2, 2));
        assertEquals(1, FarmsteadRules.rotationSteps(0, 1));
        assertEquals(3, FarmsteadRules.rotationSteps(1, 0));
        assertEquals(0, FarmsteadRules.rotationSteps(-1, 3));
        assertArrayEquals(new int[] {5, 7}, FarmsteadRules.rotatedSize(7, 5, 1));
    }

    @Test void siteRulesWaterAndRange() {
        assertTrue(FarmsteadRules.siteOk(false, 64, 67, 3));
        assertFalse(FarmsteadRules.siteOk(false, 64, 68, 3));
        assertFalse(FarmsteadRules.siteOk(true, 64, 64, 3));
        int[] box = FarmsteadRules.boxAround(10, 10, 7, 5);
        int[] wb = FarmsteadRules.waterBox(box);
        assertArrayEquals(new int[] {box[0] - 2, box[1] - 2, box[2] + 2, box[3] + 2}, wb);
    }

    @Test void taperNeverVertical() {
        for (int nat = 40; nat <= 90; nat++) for (int d = 1; d <= FarmsteadRules.TAPER_REACH; d++) {
            int t = FarmsteadRules.taperTop(nat, 64, d);
            assertTrue(Math.abs(t - 64) <= d, "within 1:1 of the pad");
            assertTrue(Math.abs(FarmsteadRules.taperTop(nat, 64, d) - FarmsteadRules.taperTop(nat, 64, d + 1)) <= 1);
        }
        assertEquals(63, FarmsteadRules.taperTop(40, 64, 1));
        assertEquals(65, FarmsteadRules.taperTop(90, 64, 1));
        assertEquals(65, FarmsteadRules.padTop(63, 66));
    }

    @Test void loneMeansOutsideAllPieceBoxes() {
        List<int[]> boxes = List.of(new int[] {0, 0, 20, 20}, new int[] {100, 100, 130, 130});
        assertFalse(FarmsteadRules.isLone(boxes, 10, 10, 0));
        assertFalse(FarmsteadRules.isLone(boxes, 22, 10, 3));
        assertTrue(FarmsteadRules.isLone(boxes, 22, 10, 0));
        assertTrue(FarmsteadRules.isLone(boxes, 60, 60, 3));
        assertTrue(FarmsteadRules.isLone(List.of(), 0, 0, 3));
    }

    @Test void fieldKeyAndSeedStable() {
        assertEquals(FarmsteadRules.fieldKey(-466, -231), FarmsteadRules.fieldKey(-466, -231));
        assertNotEquals(FarmsteadRules.fieldKey(-466, -231), FarmsteadRules.fieldKey(-231, -466));
        assertNotEquals(FarmsteadRules.fieldKey(1, 2), FarmsteadRules.fieldKey(1, 3));
        assertEquals(FarmsteadRules.fieldSeed(291L, 115, -2020), FarmsteadRules.fieldSeed(291L, 115, -2020));
        assertNotEquals(FarmsteadRules.fieldSeed(291L, 115, -2020), FarmsteadRules.fieldSeed(292L, 115, -2020));
    }

    @Test void templateChoicePrefersFarmThenSmallComposterHouse() {
        Tpl big = new Tpl("minecraft:village/plains/houses/big_house_1", 15, 8, 12, true, false, 2);
        Tpl tiny = new Tpl("minecraft:village/plains/houses/small_house_2", 5, 5, 5, true, false, 2);
        Tpl farmer = new Tpl("minecraft:village/plains/houses/farm_house_1", 7, 6, 9, true, true, 2);
        Tpl noBed = new Tpl("minecraft:village/plains/houses/stall", 4, 4, 4, false, false, 2);
        Tpl hall = new Tpl("minecraft:village/plains/houses/hall", 16, 9, 16, true, true, 2);
        assertEquals(farmer, FarmsteadRules.chooseTemplate(List.of(big, tiny, farmer, noBed, hall), 5L));
        Tpl comp = new Tpl("x:village/a/houses/cottage", 6, 5, 6, true, true, 1);
        Tpl plain = new Tpl("x:village/a/houses/hut", 4, 4, 4, true, false, 1);
        assertEquals(comp, FarmsteadRules.chooseTemplate(List.of(big, comp), 7L), "composter house is the workstation house");
        for (long seed = 0; seed < 20; seed++) assertTrue(List.of(comp, plain).contains(FarmsteadRules.chooseTemplate(List.of(big, plain, comp), seed)));
        assertNull(FarmsteadRules.chooseTemplate(List.of(big, noBed, hall), 1L));
        assertNull(FarmsteadRules.chooseTemplate(List.of(), 1L));
        assertEquals(FarmsteadRules.chooseTemplate(List.of(big, tiny, plain, comp), 9L), FarmsteadRules.chooseTemplate(List.of(comp, plain, tiny, big), 9L));
    }

    @Test void fieldPresentNeedsCrops() {
        assertFalse(FarmsteadRules.fieldPresent(0));
        assertFalse(FarmsteadRules.fieldPresent(1));
        assertTrue(FarmsteadRules.fieldPresent(2));
    }
}
