package net.genzraid.map;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

import java.util.Random;

/** Plants trees where the painted map is dark green (density from trees.bin). */
public final class TreePopulator extends BlockPopulator {
    /** No generated trees, boulders or resource nodes any more: the owner places those himself. */
    private static final boolean NO_TREES = true;
    private final MapData md;
    private final MapGenerator gen;

    public TreePopulator(MapData md, MapGenerator gen) { this.md = md; this.gen = gen; }

    @Override
    public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
        int bx = cx * 16, bz = cz * 16;
        World w0 = Bukkit.getWorld(info.getUID());
        if (w0 != null) nature(info, random, region, bx, bz, w0);
        double dens = md.treeAt(bx + 8, bz + 8) / 255.0;
        if (NO_TREES || dens < 0.02) return;
        double want = dens * 9.0;
        int tries = (int) want + (random.nextDouble() < want - Math.floor(want) ? 1 : 0);
        World w = Bukkit.getWorld(info.getUID());
        if (w == null) return;
        for (int i = 0; i < tries; i++) {
            int x = bx + random.nextInt(16), z = bz + random.nextInt(16);
            int b = md.biomeAt(x, z);
            if (b != 6 && b != 7) continue;
            if (gen.nearPad(x, z, 24)) continue;
            int y = gen.groundY(x, z);
            if (y <= MapGenerator.SEA + 1) continue;
            if (!region.isInRegion(x, y + 1, z)) continue;
            if (region.getType(x, y, z) != Material.GRASS_BLOCK) continue;
            double pick = random.nextDouble();
            if (pick < 0.135 && flat(x, z, pick < 0.01 ? 3 : 2, y)) {
                int kind = pick < 0.01 ? 5 : random.nextInt(5);
                if (TreeShapes.place(region, x, y + 1, z, kind, random)) continue;
            }
            TreeType t = random.nextInt(4) == 0 ? TreeType.BIRCH : TreeType.TREE;
            region.generateTree(new Location(w, x, y + 1, z), random, t);
        }
    }

    /** True when the ground around (x,z) is within 2 blocks of y (custom trees need fairly flat ground). */
    private boolean flat(int x, int z, int r, int y) {
        for (int dx = -r; dx <= r; dx += r) for (int dz = -r; dz <= r; dz += r) {
            if (Math.abs(gen.groundY(x + dx, z + dz) - y) > 2) return false;
        }
        return true;
    }

    private static final Material[] FLOWERS = {Material.DANDELION, Material.POPPY, Material.CORNFLOWER, Material.OXEYE_DAISY, Material.AZURE_BLUET,
            Material.ALLIUM, Material.LILY_OF_THE_VALLEY, Material.PINK_TULIP, Material.RED_TULIP, Material.ORANGE_TULIP, Material.WHITE_TULIP, Material.BLUE_ORCHID};

    private static boolean tall(LimitedRegion region, int x, int y, int z, Material m) {
        if (!region.isInRegion(x, y + 2, z) || !region.getType(x, y + 1, z).isAir() || !region.getType(x, y + 2, z).isAir()) return false;
        org.bukkit.block.data.Bisected lo = (org.bukkit.block.data.Bisected) m.createBlockData();
        lo.setHalf(org.bukkit.block.data.Bisected.Half.BOTTOM);
        org.bukkit.block.data.Bisected hi = (org.bukkit.block.data.Bisected) m.createBlockData();
        hi.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
        region.setBlockData(x, y + 1, z, (org.bukkit.block.data.BlockData) lo);
        region.setBlockData(x, y + 2, z, (org.bukkit.block.data.BlockData) hi);
        return true;
    }

    private static void bush(LimitedRegion region, Random random, int x, int y, int z) {
        if (!region.isInRegion(x - 2, y, z - 2) || !region.isInRegion(x + 2, y + 3, z + 2)) return;
        org.bukkit.block.data.BlockData bd = Material.OAK_LEAVES.createBlockData();
        if (bd instanceof org.bukkit.block.data.type.Leaves lv) lv.setPersistent(true);
        int rad = 1 + random.nextInt(2);
        for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) for (int dy = 1; dy <= 2; dy++) {
            if (dx * dx + dz * dz + (dy - 1) * (dy - 1) * 2 > rad * rad + 1) continue;
            if (random.nextInt(7) == 0) continue;
            if (region.getType(x + dx, y + dy, z + dz).isAir()) region.setBlockData(x + dx, y + dy, z + dz, bd);
        }
    }

    private void nature(WorldInfo info, Random random, LimitedRegion region, int bx, int bz, World w) {
        int b0 = md.biomeAt(bx + 8, bz + 8);
        if (gen.nearPad(bx + 8, bz + 8, 40)) return;
        boolean green = b0 == 6 || b0 == 7, dry = b0 == 3 || b0 == 5;
        if (!green && !dry) return;
        if (green) {
            double meadow = MapGenerator.fbm(bx * 0.012 + 55, bz * 0.012 - 21);
            Material theme = FLOWERS[(int) (MapGenerator.fbm(bx * 0.004 + 9, bz * 0.004 + 3) * FLOWERS.length * 0.999)];
            for (int i = 0; i < 110; i++) {
                int x = bx + random.nextInt(16), z = bz + random.nextInt(16);
                int y = gen.groundY(x, z);
                if (y <= MapGenerator.SEA + 1 || !region.isInRegion(x, y + 2, z)) continue;
                if (region.getType(x, y, z) != Material.GRASS_BLOCK || !region.getType(x, y + 1, z).isAir()) continue;
                double r = random.nextDouble();
                if (r < 0.38) region.setType(x, y + 1, z, Material.SHORT_GRASS);
                else if (r < 0.62) { if (!tall(region, x, y, z, Material.TALL_GRASS)) region.setType(x, y + 1, z, Material.SHORT_GRASS); }
                else if (r < 0.70) region.setType(x, y + 1, z, Material.FERN);
                else if (r < 0.75) { if (!tall(region, x, y, z, Material.LARGE_FERN)) region.setType(x, y + 1, z, Material.FERN); }
                else if (r < 0.79) {
                    org.bukkit.block.data.BlockData sb = Material.SWEET_BERRY_BUSH.createBlockData();
                    if (sb instanceof org.bukkit.block.data.Ageable ag) ag.setAge(random.nextInt(4));
                    region.setBlockData(x, y + 1, z, sb);
                }
                else region.setType(x, y + 1, z, random.nextInt(3) == 0 ? FLOWERS[random.nextInt(FLOWERS.length)] : theme);
                if (meadow > 0.52 && r < 0.38 && random.nextInt(3) == 0) region.setType(x, y + 1, z, theme);
            }
            for (int p = 0; p < 3; p++) {
                if (random.nextInt(100) >= 55) continue;
                int x0 = bx + 2 + random.nextInt(12), z0 = bz + 2 + random.nextInt(12);
                Material f = FLOWERS[random.nextInt(FLOWERS.length)];
                int rad = 2 + random.nextInt(2);
                for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) {
                    if (dx * dx + dz * dz > rad * rad || random.nextInt(100) > 55) continue;
                    int x = x0 + dx, z = z0 + dz, y = gen.groundY(x, z);
                    if (y <= MapGenerator.SEA + 1 || !region.isInRegion(x, y + 1, z)) continue;
                    if (region.getType(x, y, z) == Material.GRASS_BLOCK && region.getType(x, y + 1, z).isAir()) region.setType(x, y + 1, z, f);
                }
            }
            int bushes = random.nextInt(4);
            for (int i = 0; i < bushes; i++) {
                int x = bx + 3 + random.nextInt(10), z = bz + 3 + random.nextInt(10), y = gen.groundY(x, z);
                if (y > MapGenerator.SEA + 1 && region.isInRegion(x, y, z) && region.getType(x, y, z) == Material.GRASS_BLOCK) bush(region, random, x, y, z);
            }
            if (random.nextInt(9) == 0) {
                int x = bx + 2 + random.nextInt(12), z = bz + 2 + random.nextInt(12), y = gen.groundY(x, z);
                if (y > MapGenerator.SEA + 1 && region.isInRegion(x, y + 1, z) && region.getType(x, y, z) == Material.GRASS_BLOCK && region.getType(x, y + 1, z).isAir())
                    region.setType(x, y + 1, z, random.nextBoolean() ? Material.RED_MUSHROOM : Material.BROWN_MUSHROOM);
            }
        }
        if (dry) {
            boolean red = b0 == 5;
            for (int i = 0; i < 8; i++) {
                int x = bx + random.nextInt(16), z = bz + random.nextInt(16), y = gen.groundY(x, z);
                if (y <= MapGenerator.SEA + 1 || !region.isInRegion(x, y + 4, z)) continue;
                Material g = region.getType(x, y, z);
                if ((g != Material.SAND && g != Material.RED_SAND) || !region.getType(x, y + 1, z).isAir()) continue;
                double r = random.nextDouble();
                if (r < 0.45) region.setType(x, y + 1, z, Material.DEAD_BUSH);
                else if (random.nextInt(4) == 0) {
                    int h = 1 + random.nextInt(3);
                    boolean ok = true;
                    for (int dy = 1; dy <= h && ok; dy++) {
                        if (!region.getType(x + 1, y + dy, z).isAir() || !region.getType(x - 1, y + dy, z).isAir()
                                || !region.getType(x, y + dy, z + 1).isAir() || !region.getType(x, y + dy, z - 1).isAir()) ok = false;
                    }
                    if (ok) for (int dy = 1; dy <= h; dy++) region.setType(x, y + dy, z, Material.CACTUS);
                }
            }
            if (random.nextInt(4) == 0) {
                int x = bx + 3 + random.nextInt(10), z = bz + 3 + random.nextInt(10), y = gen.groundY(x, z);
                int h = 4 + random.nextInt(7);
                if (y > MapGenerator.SEA + 1 && region.isInRegion(x - 3, y, z - 3) && region.isInRegion(x + 3, y + h, z + 3)) {
                    Material[] bands = red
                            ? new Material[]{Material.RED_SANDSTONE, Material.ORANGE_TERRACOTTA, Material.TERRACOTTA, Material.YELLOW_TERRACOTTA, Material.RED_TERRACOTTA, Material.BROWN_TERRACOTTA}
                            : new Material[]{Material.SANDSTONE, Material.SMOOTH_SANDSTONE, Material.SANDSTONE, Material.CUT_SANDSTONE};
                    for (int dy = 0; dy < h; dy++) {
                        double rad = 2.4 - dy * (1.6 / h) + (random.nextDouble() - 0.5) * 0.5;
                        Material m = bands[(dy + random.nextInt(2)) % bands.length];
                        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                            if (dx * dx + dz * dz <= rad * rad) region.setType(x + dx, y + dy, z + dz, m);
                        }
                    }
                }
            }
            if (random.nextInt(28) == 0) {
                int x0 = bx + 5 + random.nextInt(6), z0 = bz + 5 + random.nextInt(6), y0 = gen.groundY(x0, z0);
                if (y0 > MapGenerator.SEA + 2 && region.isInRegion(x0 - 6, y0 - 4, z0 - 6) && region.isInRegion(x0 + 6, y0 + 8, z0 + 6)) {
                    for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                        double d = Math.hypot(dx, dz);
                        if (d > 5.0) continue;
                        int x = x0 + dx, z = z0 + dz;
                        for (int y = y0 + 1; y <= y0 + 6; y++) region.setType(x, y, z, Material.AIR);
                        for (int y = y0 - 1; y >= y0 - 6; y--) {
                            if (!region.getType(x, y, z).isAir() && !region.getType(x, y, z).isSolid()) region.setType(x, y, z, Material.SAND);
                            else if (region.getType(x, y, z).isAir()) region.setType(x, y, z, Material.SAND);
                            else break;
                        }
                        if (d <= 3.0) {
                            region.setType(x, y0, z, Material.WATER);
                            region.setType(x, y0 - 1, z, Material.WATER);
                            region.setType(x, y0 - 2, z, Material.SAND);
                        } else {
                            region.setType(x, y0, z, d < 4.3 ? Material.GRASS_BLOCK : Material.SAND);
                            if (d < 4.3 && random.nextInt(3) == 0) region.setType(x, y0 + 1, z, random.nextBoolean() ? Material.SHORT_GRASS : Material.FERN);
                        }
                    }
                    for (int t = 0; t < (NO_TREES ? 0 : 2); t++) {
                        double ang = random.nextDouble() * Math.PI * 2;
                        int px = x0 + (int) Math.round(Math.cos(ang) * 4.2), pz = z0 + (int) Math.round(Math.sin(ang) * 4.2);
                        int ph = 5 + random.nextInt(3);
                        org.bukkit.block.data.BlockData lf = Material.JUNGLE_LEAVES.createBlockData();
                        if (lf instanceof org.bukkit.block.data.type.Leaves lv) lv.setPersistent(true);
                        for (int dy = 1; dy <= ph; dy++) region.setType(px, y0 + dy, pz, Material.JUNGLE_LOG);
                        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                            if (Math.abs(dx) + Math.abs(dz) > 3 || (dx == 0 && dz == 0)) continue;
                            if (region.getType(px + dx, y0 + ph, pz + dz).isAir()) region.setBlockData(px + dx, y0 + ph, pz + dz, lf);
                            if (Math.abs(dx) + Math.abs(dz) == 3 && region.getType(px + dx, y0 + ph - 1, pz + dz).isAir()) region.setBlockData(px + dx, y0 + ph - 1, pz + dz, lf);
                        }
                        region.setBlockData(px, y0 + ph + 1, pz, lf);
                    }
                }
            }
        }
        // resource nodes (stone, coal, iron, sulfur) lying on the ground
        if (!NO_TREES && random.nextInt(green ? 12 : 9) == 0) {
            int x = bx + 3 + random.nextInt(10), z = bz + 3 + random.nextInt(10), y = gen.groundY(x, z);
            Material g = region.isInRegion(x, y, z) ? region.getType(x, y, z) : Material.AIR;
            if (y > MapGenerator.SEA + 2 && (g == Material.GRASS_BLOCK || g == Material.SAND || g == Material.RED_SAND || g == Material.DIRT || g == Material.COARSE_DIRT)) {
                double r = random.nextDouble();
                int kind = dry ? (r < 0.15 ? 0 : r < 0.30 ? 1 : r < 0.50 ? 2 : 3) : (r < 0.40 ? 0 : r < 0.65 ? 1 : r < 0.85 ? 2 : 3);
                Nodes.place(region, x, y, z, kind, random);
            }
        }
        if (!NO_TREES && green && random.nextInt(5) == 0) {
            int x = bx + 3 + random.nextInt(10), z = bz + 3 + random.nextInt(10);
            int y = gen.groundY(x, z);
            if (y > MapGenerator.SEA + 2 && region.isInRegion(x + 2, y + 2, z + 2) && region.isInRegion(x - 2, y, z - 2)) {
                int rad = 1 + random.nextInt(2);
                for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) for (int dy = 0; dy <= rad; dy++) {
                    if (dx * dx + dz * dz + dy * dy * 2 > rad * rad + 1) continue;
                    double t = random.nextDouble();
                    region.setType(x + dx, y + dy, z + dz, t < 0.55 ? Material.COBBLESTONE : t < 0.85 ? Material.MOSSY_COBBLESTONE : Material.STONE);
                }
            }
        }
    }
}
