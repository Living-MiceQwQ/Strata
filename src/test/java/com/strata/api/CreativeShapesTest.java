package com.strata.api;

import com.dwinovo.numen.build.Design;
import com.dwinovo.numen.script.ApiError;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CreativeShapesTest {

    private static CreativeApi.ShapeOp box(String kind, String block, BlockPos from, BlockPos to, Integer thickness) {
        return new CreativeApi.ShapeOp(kind, block, Optional.of(from), Optional.of(to),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.ofNullable(thickness));
    }

    private static CreativeApi.ShapeOp cyl(String kind, String block, BlockPos center,
                                           Double radius, Double rx, Double rz, Integer height, Integer thickness) {
        return new CreativeApi.ShapeOp(kind, block, Optional.empty(), Optional.empty(),
                Optional.of(center), Optional.ofNullable(radius), Optional.ofNullable(rx),
                Optional.empty(), Optional.ofNullable(rz), Optional.ofNullable(height), Optional.ofNullable(thickness));
    }

    private static CreativeApi.ShapeOp sphere(String kind, String block, BlockPos center,
                                              Double radius, Double rx, Double ry, Double rz, Integer thickness) {
        return new CreativeApi.ShapeOp(kind, block, Optional.empty(), Optional.empty(),
                Optional.of(center), Optional.ofNullable(radius), Optional.ofNullable(rx),
                Optional.ofNullable(ry), Optional.ofNullable(rz), Optional.empty(), Optional.ofNullable(thickness));
    }

    private static Map<BlockPos, String> toMap(Design design) {
        var map = new HashMap<BlockPos, String>();
        for (var cell : design.cells()) {
            assertNull(map.put(cell.pos(), cell.block()), "Duplicate cell at " + cell.pos());
        }
        return map;
    }

    @Test
    void boxAndCuboidAndWallsMatchExpectedCounts() {
        var b = CreativeShapes.expand(
                List.of(box("box", "stone", new BlockPos(0, 64, 0), new BlockPos(2, 65, 3), null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        assertEquals(3 * 2 * 4, b.cells().size());

        var c = CreativeShapes.expand(
                List.of(box("cuboid", "oak_planks", new BlockPos(2, 65, 3), new BlockPos(0, 64, 0), null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        assertEquals(b.cells().size(), c.cells().size());

        // 5x2x5 walls with thickness 1: perimeter = 16 per layer, 2 layers = 32 cells
        var w = CreativeShapes.expand(
                List.of(box("walls", "stone_bricks", new BlockPos(0, 64, 0), new BlockPos(4, 65, 4), 1)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        var wm = toMap(w);
        assertEquals(32, wm.size());
        assertFalse(wm.containsKey(new BlockPos(2, 64, 2)));
        assertTrue(wm.containsKey(new BlockPos(0, 64, 2)));
    }

    @Test
    void cylSupportsRadiusZeroOne32NegativeHeightAndEllipse() {
        var r0 = CreativeShapes.expand(
                List.of(cyl("cyl", "stone", new BlockPos(0, 10, 0), 0.0, null, null, 1, null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        assertEquals(1, r0.cells().size());

        // WorldEdit inv(1) = 1 / 1.5 = 2/3 -> (x*2/3)^2 + (z*2/3)^2 <= 1 => x^2 + z^2 <= 2.25 => 3x3 = 9 cells
        var r1 = CreativeShapes.expand(
                List.of(cyl("cyl", "stone", new BlockPos(0, 10, 0), 1.0, null, null, 1, null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        assertEquals(9, r1.cells().size());

        // Radius 32 single-layer floor matches arena scale (~3317 cells, well under 16384)
        var r32 = CreativeShapes.expand(
                List.of(cyl("cyl", "quartz_block", new BlockPos(0, 64, 0), 32.0, null, null, 1, null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        var r32m = toMap(r32);
        assertTrue(r32m.size() > 3200 && r32m.size() < 3400, "unexpected r=32 area: " + r32m.size());
        assertTrue(r32m.containsKey(new BlockPos(32, 64, 0)));
        assertFalse(r32m.containsKey(new BlockPos(33, 64, 0)));

        // Negative height extends downward from center.y - 1
        var neg = CreativeShapes.expand(
                List.of(cyl("cyl", "dirt", new BlockPos(0, 10, 0), 0.0, null, null, -3, null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        var negm = toMap(neg);
        assertEquals(3, negm.size());
        assertFalse(negm.containsKey(new BlockPos(0, 10, 0)));
        assertTrue(negm.containsKey(new BlockPos(0, 9, 0)));
        assertTrue(negm.containsKey(new BlockPos(0, 7, 0)));

        // Elliptical cyl (rx=4, rz=2)
        var el = CreativeShapes.expand(
                List.of(cyl("cyl", "glass", new BlockPos(0, 10, 0), null, 4.0, 2.0, 1, null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        var elm = toMap(el);
        assertTrue(elm.containsKey(new BlockPos(4, 10, 0)));
        assertFalse(elm.containsKey(new BlockPos(0, 10, 4)));
        assertTrue(elm.containsKey(new BlockPos(0, 10, 2)));
    }

    @Test
    void hcylAndHsphereHollowCorrectlyIncludingFlatFacesAndThickness() {
        // r=1 solid cyl is 3x3 (9 cells); hcyl thickness=1 keeps the 8 border cells and omits center (0,0)
        var h1 = toMap(CreativeShapes.expand(
                List.of(cyl("hcyl", "stone", new BlockPos(0, 0, 0), 1.0, null, null, 1, 1)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        assertEquals(8, h1.size());
        assertFalse(h1.containsKey(new BlockPos(0, 0, 0)));
        assertTrue(h1.containsKey(new BlockPos(1, 0, 0)));
        assertTrue(h1.containsKey(new BlockPos(1, 0, 1)));

        // r=5 hcyl thickness=2 strictly thicker than thickness=1
        var t1 = toMap(CreativeShapes.expand(
                List.of(cyl("hcyl", "stone", new BlockPos(0, 0, 0), 5.0, null, null, 1, 1)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        var t2 = toMap(CreativeShapes.expand(
                List.of(cyl("hcyl", "stone", new BlockPos(0, 0, 0), 5.0, null, null, 1, 2)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        assertTrue(t2.size() > t1.size());
        assertFalse(t2.containsKey(new BlockPos(0, 0, 0)));
        assertTrue(t2.containsKey(new BlockPos(4, 0, 0)));

        // r=1 solid sphere is 19 cells or 27? (1/1.5)^2 * 3 = 1.33 > 1, so corners excluded => 19 cells
        var s1 = toMap(CreativeShapes.expand(
                List.of(sphere("sphere", "stone", new BlockPos(0, 0, 0), 1.0, null, null, null, null)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        assertEquals(19, s1.size());
        var hs1 = toMap(CreativeShapes.expand(
                List.of(sphere("hsphere", "stone", new BlockPos(0, 0, 0), 1.0, null, null, null, 1)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        assertEquals(18, hs1.size());
        assertFalse(hs1.containsKey(new BlockPos(0, 0, 0)));
        assertTrue(hs1.containsKey(new BlockPos(1, 0, 0)));
        assertTrue(hs1.containsKey(new BlockPos(0, 1, 0)));
    }

    @Test
    void laterOpsOverwriteEarlierAndBoundsFillsAir() {
        var d = toMap(CreativeShapes.expand(
                List.of(
                        box("box", "stone", new BlockPos(0, 0, 0), new BlockPos(2, 0, 2), null),
                        box("box", "gold_block", new BlockPos(1, 0, 1), new BlockPos(1, 0, 1), null)),
                Optional.of(new ObserveApi.Region(new BlockPos(0, 0, 0), new BlockPos(3, 0, 2))),
                CreativeApi.MAX_CELLS));
        assertEquals(12, d.size());
        assertEquals("gold_block", d.get(new BlockPos(1, 0, 1)));
        assertEquals("stone", d.get(new BlockPos(0, 0, 0)));
        assertEquals("minecraft:air", d.get(new BlockPos(3, 0, 2)));
    }

    @Test
    void enforcesMaxCellsAndRejectsInvalidInputs() {
        // 128 x 128 = 16384 fits exactly
        var exact = CreativeShapes.expand(
                List.of(box("box", "stone", new BlockPos(0, 0, 0), new BlockPos(127, 0, 127), null)),
                Optional.empty(), CreativeApi.MAX_CELLS);
        assertEquals(16384, exact.cells().size());

        // 16385 fails fast
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(box("box", "stone", new BlockPos(0, 0, 0), new BlockPos(128, 0, 127), null)),
                Optional.empty(), CreativeApi.MAX_CELLS));

        // empty ops
        assertThrows(ApiError.class, () -> CreativeShapes.expand(List.of(), Optional.empty(), CreativeApi.MAX_CELLS));
        // unknown kind
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(box("pyramid", "stone", new BlockPos(0, 0, 0), new BlockPos(1, 1, 1), null)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        // negative radius
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(cyl("cyl", "stone", new BlockPos(0, 0, 0), -1.0, null, null, 1, null)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        // zero height
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(cyl("cyl", "stone", new BlockPos(0, 0, 0), 2.0, null, null, 0, null)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        // thickness < 1
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(cyl("hcyl", "stone", new BlockPos(0, 0, 0), 2.0, null, null, 1, 0)),
                Optional.empty(), CreativeApi.MAX_CELLS));
        // missing from/to
        assertThrows(ApiError.class, () -> CreativeShapes.expand(
                List.of(new CreativeApi.ShapeOp("box", "stone", Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty())),
                Optional.empty(), CreativeApi.MAX_CELLS));
    }
}
