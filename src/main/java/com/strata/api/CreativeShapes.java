package com.strata.api;

import com.dwinovo.numen.build.Design;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.BlockPos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure server-side geometry expander matching WorldEdit / {@code numen.shape} formulas
 * ({@code inv(r) = 1.0 / (r + 0.5)}), expanding shape batches into one deduplicated {@link Design}.
 */
public final class CreativeShapes {
    private static final int MAX_AXIS_RADIUS = 1024;

    private CreativeShapes() {}

    public static Design expand(List<CreativeApi.ShapeOp> ops, Optional<ObserveApi.Region> bounds, int maxCells) {
        if (ops == null || ops.isEmpty()) throw error("Expected at least one shape op.");
        if (maxCells < 1) throw error("Invalid maxCells: " + maxCells);
        if (bounds.isPresent()) {
            long vol = boxVolume(bounds.get().from(), bounds.get().to());
            if (vol > maxCells) throw error("bounds volume exceeds maximum " + maxCells + " cells: " + vol);
        }

        var cells = new LinkedHashMap<BlockPos, Design.Cell>();
        for (int i = 0; i < ops.size(); i++) {
            var op = ops.get(i);
            if (op == null) throw error("Shape op " + i + " is null.");
            if (op.kind() == null || op.kind().isBlank()) throw error("Shape op " + i + " missing kind.");
            if (op.block() == null || op.block().isBlank()) throw error("Shape op " + i + " missing block.");
            String kind = op.kind().trim().toLowerCase(Locale.ROOT);
            String block = op.block().trim();
            switch (kind) {
                case "box", "cuboid" -> addBox(cells, op, block, maxCells, i);
                case "walls" -> addWalls(cells, op, block, maxCells, i);
                case "cyl" -> addCyl(cells, op, block, false, maxCells, i);
                case "hcyl" -> addCyl(cells, op, block, true, maxCells, i);
                case "sphere" -> addSphere(cells, op, block, false, maxCells, i);
                case "hsphere" -> addSphere(cells, op, block, true, maxCells, i);
                default -> throw error("Shape op " + i + " unknown kind: " + op.kind()
                        + " (supported: box, cuboid, walls, cyl, hcyl, sphere, hsphere)");
            }
        }

        if (bounds.isPresent()) {
            var box = bounds.get();
            for (BlockPos p : BlockPos.betweenClosed(box.from(), box.to())) {
                BlockPos pos = p.immutable();
                if (!cells.containsKey(pos)) {
                    put(cells, pos, "minecraft:air", maxCells);
                }
            }
        }

        if (cells.isEmpty()) throw error("Shape batch produced 0 cells.");
        return new Design(List.copyOf(cells.values()));
    }

    private static void addBox(LinkedHashMap<BlockPos, Design.Cell> out, CreativeApi.ShapeOp op,
                               String block, int maxCells, int index) {
        BlockPos from = requirePos(op.from(), "from", index);
        BlockPos to = requirePos(op.to(), "to", index);
        long vol = boxVolume(from, to);
        if (vol > maxCells) throw error("Shape op " + index + " box volume exceeds maximum " + maxCells + " cells: " + vol);
        int minX = Math.min(from.getX(), to.getX()), maxX = Math.max(from.getX(), to.getX());
        int minY = Math.min(from.getY(), to.getY()), maxY = Math.max(from.getY(), to.getY());
        int minZ = Math.min(from.getZ(), to.getZ()), maxZ = Math.max(from.getZ(), to.getZ());
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    put(out, new BlockPos(x, y, z), block, maxCells);
                }
            }
        }
    }

    private static void addWalls(LinkedHashMap<BlockPos, Design.Cell> out, CreativeApi.ShapeOp op,
                                 String block, int maxCells, int index) {
        BlockPos from = requirePos(op.from(), "from", index);
        BlockPos to = requirePos(op.to(), "to", index);
        int thickness = requireThickness(op.thickness(), index);
        int minX = Math.min(from.getX(), to.getX()), maxX = Math.max(from.getX(), to.getX());
        int minY = Math.min(from.getY(), to.getY()), maxY = Math.max(from.getY(), to.getY());
        int minZ = Math.min(from.getZ(), to.getZ()), maxZ = Math.max(from.getZ(), to.getZ());
        long spanX = (long) maxX - minX + 1L;
        long spanY = (long) maxY - minY + 1L;
        long spanZ = (long) maxZ - minZ + 1L;
        long innerX = Math.max(0L, spanX - 2L * thickness);
        long innerZ = Math.max(0L, spanZ - 2L * thickness);
        long wallVol = spanY * (spanX * spanZ - innerX * innerZ);
        if (wallVol > maxCells) throw error("Shape op " + index + " walls volume exceeds maximum " + maxCells + " cells: " + wallVol);
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean zWall = z < minZ + thickness || z > maxZ - thickness;
                for (int x = minX; x <= maxX; x++) {
                    if (zWall || x < minX + thickness || x > maxX - thickness) {
                        put(out, new BlockPos(x, y, z), block, maxCells);
                    }
                }
            }
        }
    }

    private static void addCyl(LinkedHashMap<BlockPos, Design.Cell> out, CreativeApi.ShapeOp op,
                               String block, boolean hollow, int maxCells, int index) {
        BlockPos center = requirePos(op.center(), "center", index);
        double rx = requireRadius(op.rx(), op.radius(), "rx/radius", index);
        double rz = requireRadius(op.rz(), op.radius(), "rz/radius", index);
        int height = op.height().orElse(1);
        if (height == 0) throw error("Shape op " + index + " height cannot be 0.");
        int thickness = hollow ? requireThickness(op.thickness(), index) : 0;

        int minY = height < 0 ? center.getY() + height : center.getY();
        int maxY = height < 0 ? center.getY() - 1 : center.getY() + height - 1;
        int layers = maxY - minY + 1;

        int[] outerWidths = cylWidths(rx, rz);
        int last = outerWidths.length - 1;
        int[] innerWidths = (hollow && rx >= thickness && rz >= thickness)
                ? cylWidths(rx - thickness, rz - thickness)
                : null;

        long perLayer = 0L;
        for (int dz = 0; dz <= last; dz++) {
            int rowSpan = dz == 0 ? 1 : 2;
            int outer = outerWidths[dz];
            int minDx = hollow ? hollowMinDx(dz, innerWidths, outerWidths, thickness) : 0;
            if (minDx > outer) continue;
            long rowCells = minDx == 0 ? (2L * outer + 1L) : 2L * (outer - minDx + 1L);
            perLayer += rowCells * rowSpan;
        }
        long total = perLayer * layers;
        if (total > maxCells) throw error("Shape op " + index + " cylinder exceeds maximum " + maxCells + " cells: " + total);

        int cx = center.getX(), cz = center.getZ();
        for (int dz = -last; dz <= last; dz++) {
            int adz = Math.abs(dz);
            int outer = outerWidths[adz];
            int minDx = hollow ? hollowMinDx(adz, innerWidths, outerWidths, thickness) : 0;
            if (minDx > outer) continue;
            int z = cz + dz;
            for (int y = minY; y <= maxY; y++) {
                if (minDx == 0) {
                    for (int dx = -outer; dx <= outer; dx++) {
                        put(out, new BlockPos(cx + dx, y, z), block, maxCells);
                    }
                } else {
                    for (int dx = minDx; dx <= outer; dx++) {
                        put(out, new BlockPos(cx + dx, y, z), block, maxCells);
                        put(out, new BlockPos(cx - dx, y, z), block, maxCells);
                    }
                }
            }
        }
    }

    private static void addSphere(LinkedHashMap<BlockPos, Design.Cell> out, CreativeApi.ShapeOp op,
                                  String block, boolean hollow, int maxCells, int index) {
        BlockPos center = requirePos(op.center(), "center", index);
        double rx = requireRadius(op.rx(), op.radius(), "rx/radius", index);
        double ry = requireRadius(op.ry(), op.radius(), "ry/radius", index);
        double rz = requireRadius(op.rz(), op.radius(), "rz/radius", index);
        int thickness = hollow ? requireThickness(op.thickness(), index) : 0;

        int[][] outer = ellipsoidWidths(rx, ry, rz);
        int lastY = outer.length - 1;
        int[][] inner = (hollow && rx >= thickness && ry >= thickness && rz >= thickness)
                ? ellipsoidWidths(rx - thickness, ry - thickness, rz - thickness)
                : null;

        long total = 0L;
        for (int dy = 0; dy <= lastY; dy++) {
            int ySpan = dy == 0 ? 1 : 2;
            int[] slice = outer[dy];
            for (int dz = 0; dz < slice.length; dz++) {
                int zSpan = dz == 0 ? 1 : 2;
                int w = slice[dz];
                int minDx = hollow ? hollowMinDx3D(dy, dz, inner, outer, thickness) : 0;
                if (minDx > w) continue;
                long rowCells = minDx == 0 ? (2L * w + 1L) : 2L * (w - minDx + 1L);
                total += rowCells * ySpan * zSpan;
            }
        }
        if (total > maxCells) throw error("Shape op " + index + " sphere exceeds maximum " + maxCells + " cells: " + total);

        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        for (int dy = -lastY; dy <= lastY; dy++) {
            int ady = Math.abs(dy);
            int[] slice = outer[ady];
            int lastZ = slice.length - 1;
            int y = cy + dy;
            for (int dz = -lastZ; dz <= lastZ; dz++) {
                int adz = Math.abs(dz);
                int w = slice[adz];
                int minDx = hollow ? hollowMinDx3D(ady, adz, inner, outer, thickness) : 0;
                if (minDx > w) continue;
                int z = cz + dz;
                if (minDx == 0) {
                    for (int dx = -w; dx <= w; dx++) {
                        put(out, new BlockPos(cx + dx, y, z), block, maxCells);
                    }
                } else {
                    for (int dx = minDx; dx <= w; dx++) {
                        put(out, new BlockPos(cx + dx, y, z), block, maxCells);
                        put(out, new BlockPos(cx - dx, y, z), block, maxCells);
                    }
                }
            }
        }
    }

    private static int hollowMinDx(int adz, int[] innerWidths, int[] outerWidths, int thickness) {
        if (thickness == 1) {
            int nextZ = (adz + 1 < outerWidths.length) ? outerWidths[adz + 1] : -1;
            return Math.min(outerWidths[adz], Math.max(0, nextZ + 1));
        }
        if (innerWidths == null || adz >= innerWidths.length) return 0;
        return Math.max(0, innerWidths[adz] + 1);
    }

    private static int hollowMinDx3D(int ady, int adz, int[][] inner, int[][] outer, int thickness) {
        if (thickness == 1) {
            int nextZ = (adz + 1 < outer[ady].length) ? outer[ady][adz + 1] : -1;
            int nextY = (ady + 1 < outer.length && adz < outer[ady + 1].length) ? outer[ady + 1][adz] : -1;
            int neighborMin = Math.min(nextZ, nextY);
            return Math.min(outer[ady][adz], Math.max(0, neighborMin + 1));
        }
        if (inner == null || ady >= inner.length || adz >= inner[ady].length) return 0;
        return Math.max(0, inner[ady][adz] + 1);
    }

    /** Matches {@code numen.shape} {@code inv(r) = 1.0 / (r + 0.5)} and {@code row_reach}. */
    private static int[] cylWidths(double rx, double rz) {
        double ix = inv(rx), iz = inv(rz);
        int maxZ = (int) Math.ceil(rz + 0.5);
        int[] tmp = new int[maxZ + 1];
        int count = 0;
        for (int z = 0; z <= maxZ; z++) {
            double zn = z * iz;
            if (zn * zn > 1.0) break;
            int est = (int) Math.floor(Math.sqrt(Math.max(0.0, 1.0 - zn * zn)) / ix);
            final int fz = z;
            int reach = adjustReach(est, x -> insideCyl(x, fz, ix, iz));
            tmp[count++] = reach;
        }
        int[] out = new int[count];
        System.arraycopy(tmp, 0, out, 0, count);
        return out;
    }

    private static int[][] ellipsoidWidths(double rx, double ry, double rz) {
        double ix = inv(rx), iy = inv(ry), iz = inv(rz);
        int maxY = (int) Math.ceil(ry + 0.5);
        int maxZ = (int) Math.ceil(rz + 0.5);
        int[][] tmpY = new int[maxY + 1][];
        int yCount = 0;
        for (int y = 0; y <= maxY; y++) {
            double yn = y * iy;
            double y2 = yn * yn;
            if (y2 > 1.0) break;
            int[] tmpZ = new int[maxZ + 1];
            int zCount = 0;
            for (int z = 0; z <= maxZ; z++) {
                double zn = z * iz;
                double yz2 = y2 + zn * zn;
                if (yz2 > 1.0) break;
                int est = (int) Math.floor(Math.sqrt(Math.max(0.0, 1.0 - yz2)) / ix);
                final int fy = y, fz = z;
                int reach = adjustReach(est, x -> insideEllipsoid(x, fy, fz, ix, iy, iz));
                tmpZ[zCount++] = reach;
            }
            int[] slice = new int[zCount];
            System.arraycopy(tmpZ, 0, slice, 0, zCount);
            tmpY[yCount++] = slice;
        }
        int[][] out = new int[yCount][];
        System.arraycopy(tmpY, 0, out, 0, yCount);
        return out;
    }

    private static double inv(double r) { return 1.0 / (r + 0.5); }

    private static boolean insideCyl(int x, int z, double ix, double iz) {
        double xn = x * ix, zn = z * iz;
        return xn * xn + zn * zn <= 1.0;
    }

    private static boolean insideEllipsoid(int x, int y, int z, double ix, double iy, double iz) {
        double xn = x * ix, yn = y * iy, zn = z * iz;
        return xn * xn + yn * yn + zn * zn <= 1.0;
    }

    @FunctionalInterface
    private interface IntTest { boolean test(int x); }

    private static int adjustReach(int est, IntTest inside) {
        int r = Math.max(0, est);
        while (inside.test(r + 1)) r++;
        while (r > 0 && !inside.test(r)) r--;
        return r;
    }

    private static void put(LinkedHashMap<BlockPos, Design.Cell> out, BlockPos pos, String block, int maxCells) {
        out.put(pos, new Design.Cell(pos, block));
        if (out.size() > maxCells) throw error("Maximum " + maxCells + " distinct cells.");
    }

    private static long boxVolume(BlockPos from, BlockPos to) {
        long dx = Math.abs((long) to.getX() - from.getX()) + 1L;
        long dy = Math.abs((long) to.getY() - from.getY()) + 1L;
        long dz = Math.abs((long) to.getZ() - from.getZ()) + 1L;
        if (dx > Long.MAX_VALUE / Math.max(1L, dy)) return Long.MAX_VALUE;
        long xy = dx * dy;
        if (xy > Long.MAX_VALUE / Math.max(1L, dz)) return Long.MAX_VALUE;
        return xy * dz;
    }

    private static BlockPos requirePos(Optional<BlockPos> value, String field, int index) {
        if (value == null || value.isEmpty()) throw error("Shape op " + index + " missing " + field + ".");
        return value.get();
    }

    private static double requireRadius(Optional<Double> axis, Optional<Double> fallback, String field, int index) {
        Optional<Double> chosen = (axis != null && axis.isPresent()) ? axis : fallback;
        if (chosen == null || chosen.isEmpty()) throw error("Shape op " + index + " missing " + field + ".");
        double r = chosen.get();
        if (!Double.isFinite(r) || r < 0.0) throw error("Shape op " + index + " invalid " + field + ": " + r);
        if (r > MAX_AXIS_RADIUS) throw error("Shape op " + index + " radius exceeds limit " + MAX_AXIS_RADIUS + ": " + r);
        return r;
    }

    private static int requireThickness(Optional<Integer> value, int index) {
        int t = (value == null || value.isEmpty()) ? 1 : value.get();
        if (t < 1) throw error("Shape op " + index + " thickness must be >= 1: " + t);
        return t;
    }

    private static ApiError error(String reason) { return new ApiError(ErrorKind.FAILED, reason, null); }
}
