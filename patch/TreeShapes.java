package net.genzraid.map;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.LimitedRegion;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Custom oak tree shapes (oak logs + oak leaves). Shapes: 0 V-Crown, 1 Big Cloud, 2 Triple Crown, 3 Leaning Dome, 4 Lumpy Oval, 5 Giant. */
public final class TreeShapes {
    private TreeShapes() {}

    private static final class Vox {
        final Set<Long> logs = new HashSet<>();
        final Set<Long> leaves = new HashSet<>();
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 512) & 0x3FFFFF) | (((long) (y + 512) & 0x3FFFFF) << 22) | (((long) (z + 512) & 0x3FFFFF) << 44);
    }

    private static int kx(long k) { return (int) (k & 0x3FFFFF) - 512; }
    private static int ky(long k) { return (int) ((k >> 22) & 0x3FFFFF) - 512; }
    private static int kz(long k) { return (int) ((k >> 44) & 0x3FFFFF) - 512; }

    private static void blob(Vox v, double cx, double cy, double cz, double rx, double ry, double rz, double rnd, Random r) {
        for (int x = (int) (cx - rx - 1); x < (int) (cx + rx + 2); x++)
            for (int y = (int) (cy - ry - 1); y < (int) (cy + ry + 2); y++)
                for (int z = (int) (cz - rz - 1); z < (int) (cz + rz + 2); z++) {
                    double dx = (x - cx) / rx, dy = (y - cy) / ry, dz = (z - cz) / rz;
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d <= 1.0 && !(rnd > 0 && d > 0.7 && r.nextDouble() < rnd)) v.leaves.add(key(x, y, z));
                }
    }

    private static void line(Vox v, int ax, int ay, int az, int bx, int by, int bz) {
        int n = Math.max(Math.abs(bx - ax), Math.max(Math.abs(by - ay), Math.abs(bz - az)));
        for (int k = 0; k <= n; k++) {
            double t = k / (double) Math.max(n, 1);
            v.logs.add(key((int) Math.rint(ax + (bx - ax) * t), (int) Math.rint(ay + (by - ay) * t), (int) Math.rint(az + (bz - az) * t)));
        }
    }

    private static void pole(Vox v, int h) { for (int y = 0; y < h; y++) v.logs.add(key(0, y, 0)); }

    private static Vox build(int kind, Random r) {
        Vox v = new Vox();
        switch (kind) {
            case 0 -> { // V-Crown
                pole(v, 5);
                line(v, 0, 4, 0, -3, 8, 0); line(v, 0, 4, 0, 3, 8, 0);
                blob(v, -3, 9.5, 0, 2.6, 2.6, 2.6, .12, r); blob(v, 3, 9.5, 0, 2.6, 2.6, 2.6, .12, r);
                blob(v, 0, 8.5, 0, 1.5, 1.4, 1.5, 0, r);
            }
            case 1 -> { // Big Cloud Oak (2x2 trunk)
                for (int y = 0; y < 8; y++) for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) v.logs.add(key(dx, y, dz));
                blob(v, .5, 11, .5, 3, 3, 3, .1, r); blob(v, 5, 8, .5, 2.6, 2.6, 2.6, .1, r); blob(v, -4, 8.5, .5, 2.6, 2.6, 2.6, .1, r);
                line(v, 1, 6, 0, 5, 7, 0); line(v, 0, 6, 1, -4, 8, 1);
            }
            case 2 -> { // Triple Crown
                pole(v, 4);
                line(v, 0, 3, 0, -3, 7, 0); line(v, 0, 3, 0, 3, 7, 0); line(v, 0, 3, 0, 0, 8, 3);
                blob(v, -3, 8.5, 0, 2.3, 2.3, 2.3, .12, r); blob(v, 3, 8.5, 0, 2.3, 2.3, 2.3, .12, r); blob(v, 0, 8.5, 3, 2.3, 2.3, 2.3, .12, r);
                blob(v, 0, 9, 0, 1.6, 1.6, 1.6, 0, r);
            }
            case 3 -> { // Leaning Dome
                int[][] p = {{0, 0, 0}, {0, 2, 0}, {1, 4, 0}, {1, 6, 0}, {2, 8, 0}};
                for (int i = 0; i + 1 < p.length; i++) line(v, p[i][0], p[i][1], p[i][2], p[i + 1][0], p[i + 1][1], p[i + 1][2]);
                blob(v, 2, 11, 0, 4.4, 3.6, 4.4, .08, r); blob(v, 2, 8, 0, 3.2, 1, 3.2, .1, r);
            }
            case 4 -> { // Tall Lumpy Oval
                pole(v, 6);
                blob(v, 0, 10, 0, 3.4, 5, 3.4, .05, r);
                double[][] b = {{3, 0, 8}, {-3, 1, 10}, {1, -3, 12}, {-1, 3, 7}, {3, 2, 11}, {-3, -2, 8}};
                for (double[] q : b) blob(v, q[0], q[2], q[1], 1.8, 1.8, 1.8, .1, r);
            }
            default -> { // Giant
                for (int y = 0; y < 18; y++) for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++) v.logs.add(key(dx, y, dz));
                int[][] roots = {{-1, 1}, {3, 1}, {1, -1}, {1, 3}};
                for (int[] q : roots) { v.logs.add(key(q[0], 0, q[1])); v.logs.add(key(q[0], 1, q[1])); }
                int[][] arms = {{-6, 1, 15}, {8, 1, 14}, {1, -6, 15}, {1, 8, 14}};
                for (int[] q : arms) line(v, 1, 11, 1, q[0], q[2], q[1]);
                double[][] cr = {{1, 22, 1, 5}, {-6, 17, 1, 3.6}, {8, 16, 1, 3.6}, {1, 17, -6, 3.6}, {1, 16, 8, 3.6},
                        {-3, 20, -3, 3}, {5, 20, 5, 3}, {-3, 19, 5, 3}, {5, 19, -3, 3}};
                for (double[] c : cr) blob(v, c[0], c[1], c[2], c[3], c[3] * .85, c[3], .1, r);
            }
        }
        v.leaves.removeAll(v.logs);
        return v;
    }

    private static boolean free(Material m) {
        return m.isAir() || m == Material.SHORT_GRASS || m == Material.TALL_GRASS || m == Material.FERN || m == Material.DANDELION
                || m == Material.POPPY || m == Material.CORNFLOWER || m == Material.OXEYE_DAISY || m == Material.AZURE_BLUET
                || m == Material.OAK_LEAVES || m == Material.BIRCH_LEAVES;
    }

    /** Places a custom tree with its base at (x, y, z) (y = first block above ground). Returns false if it does not fit. */
    public static boolean place(LimitedRegion region, int x, int y, int z, int kind, Random rnd) {
        Vox v = build(kind, rnd);
        int rot = rnd.nextInt(4);
        boolean mir = rnd.nextBoolean();
        java.util.List<int[]> lg = new java.util.ArrayList<>(), lv = new java.util.ArrayList<>();
        for (long k : v.logs) lg.add(xf(kx(k), ky(k), kz(k), rot, mir));
        for (long k : v.leaves) lv.add(xf(kx(k), ky(k), kz(k), rot, mir));
        for (int[] p : lg) if (!region.isInRegion(x + p[0], y + p[1], z + p[2])) return false;
        for (int[] p : lv) if (!region.isInRegion(x + p[0], y + p[1], z + p[2])) return false;
        for (int[] p : lg) if (!free(region.getType(x + p[0], y + p[1], z + p[2]))) return false;
        BlockData log = Material.OAK_LOG.createBlockData();
        BlockData leaf = Material.OAK_LEAVES.createBlockData();
        if (leaf instanceof org.bukkit.block.data.type.Leaves l) l.setPersistent(true);
        for (int[] p : lv) {
            int ax = x + p[0], ay = y + p[1], az = z + p[2];
            if (region.getType(ax, ay, az).isAir() || free(region.getType(ax, ay, az))) region.setBlockData(ax, ay, az, leaf);
        }
        for (int[] p : lg) {
            int ax = x + p[0], ay = y + p[1], az = z + p[2];
            region.setBlockData(ax, ay, az, log);
            if (p[1] == 0 && ay > 0 && region.isInRegion(ax, ay - 1, az) && !region.getType(ax, ay - 1, az).isSolid()) region.setType(ax, ay - 1, az, Material.DIRT);
        }
        return true;
    }

    private static int[] xf(int x, int y, int z, int rot, boolean mir) {
        if (mir) x = -x;
        for (int i = 0; i < rot; i++) { int t = x; x = -z; z = t; }
        return new int[]{x, y, z};
    }
}
