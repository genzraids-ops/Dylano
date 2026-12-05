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
    private final MapData md;
    private final MapGenerator gen;

    public TreePopulator(MapData md, MapGenerator gen) { this.md = md; this.gen = gen; }

    @Override
    public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
        int bx = cx * 16, bz = cz * 16;
        World w0 = Bukkit.getWorld(info.getUID());
        if (w0 != null) nature(info, random, region, bx, bz, w0);
        double dens = md.treeAt(bx + 8, bz + 8) / 255.0;
        if (dens < 0.02) return;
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

    private void nature(WorldInfo info, Random random, LimitedRegion region, int bx, int bz, World w) {
        int b0 = md.biomeAt(bx + 8, bz + 8);
        if (gen.nearPad(bx + 8, bz + 8, 40)) return;
        boolean green = b0 == 6 || b0 == 7, dry = b0 == 3 || b0 == 5;
        if (!green && !dry) return;
        int n = green ? 26 : 5;
        for (int i = 0; i < n; i++) {
            int x = bx + random.nextInt(16), z = bz + random.nextInt(16);
            int y = gen.groundY(x, z);
            if (y <= MapGenerator.SEA + 1 || !region.isInRegion(x, y + 1, z)) continue;
            Material g = region.getType(x, y, z);
            if (green && g == Material.GRASS_BLOCK && region.getType(x, y + 1, z) == Material.AIR) {
                double r = random.nextDouble();
                Material m = r < 0.62 ? Material.SHORT_GRASS : r < 0.72 ? Material.FERN : r < 0.80 ? Material.DANDELION : r < 0.87 ? Material.POPPY
                        : r < 0.92 ? Material.CORNFLOWER : r < 0.96 ? Material.OXEYE_DAISY : Material.AZURE_BLUET;
                region.setType(x, y + 1, z, m);
            } else if (dry && (g == Material.SAND || g == Material.RED_SAND) && region.getType(x, y + 1, z) == Material.AIR) {
                region.setType(x, y + 1, z, random.nextInt(4) == 0 ? Material.CACTUS : Material.DEAD_BUSH);
            }
        }
        if (green && random.nextInt(6) == 0) {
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
        if (green && random.nextInt(3) == 0) {
            int x = bx + 2 + random.nextInt(12), z = bz + 2 + random.nextInt(12);
            int y = gen.groundY(x, z);
            if (y > MapGenerator.SEA + 1 && region.isInRegion(x + 1, y + 2, z + 1) && region.getType(x, y, z) == Material.GRASS_BLOCK) {
                for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) for (int dy = 1; dy <= 2; dy++) {
                    if (dy == 2 && random.nextBoolean()) continue;
                    org.bukkit.block.data.BlockData bd = Material.OAK_LEAVES.createBlockData();
                    if (bd instanceof org.bukkit.block.data.type.Leaves lv) lv.setPersistent(true);
                    region.setBlockData(x + dx, y + dy, z + dz, bd);
                }
            }
        }
    }
}
