package net.genzraid.map;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.LimitedRegion;

import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/** Resource nodes lying on the ground: boulders of stone with coal, iron or sulfur ore in them. */
public final class Nodes {
    private Nodes() {}

    /** Every block that belongs to a node (position -> block data), so a broken block can grow back later. */
    static final ConcurrentHashMap<Long, String> REG = new ConcurrentHashMap<>();

    /** Size of a node: 1.0 is the old big size, the default is half of that. Set with /genzplace size. */
    static volatile double SIZE = 0.5;

    static long key(int x, int y, int z) {
        return ((long) (x + 33554432) & 0x3FFFFFF) | (((long) (y + 2048) & 0xFFF) << 26) | (((long) (z + 33554432) & 0x3FFFFFF) << 38);
    }

    /** kind: 0 stone, 1 coal, 2 iron, 3 sulfur, 4 dirt, 5 sand. (x, y, z) = the grass block under the middle of the node. */
    static void place(LimitedRegion region, int x, int y, int z, int kind, Random r) {
        double rx = (1.7 + r.nextDouble() * 1.3) * SIZE, rz = rx * (0.8 + r.nextDouble() * 0.4), ry = (1.4 + r.nextDouble() * 0.9) * SIZE;
        int R = (int) Math.ceil(Math.max(rx, rz)) + 1;
        Material ore = switch (kind) {
            case 1 -> Material.COAL_ORE;
            case 2 -> Material.IRON_ORE;
            case 3 -> Material.NETHER_GOLD_ORE; // the pack draws this block as sulfur ore
            default -> null;
        };
        double oreChance = kind == 0 ? 0.05 : kind == 1 ? 0.34 : kind == 2 ? 0.30 : 0.38;
        boolean any = false;
        int topX = x, topY = y, topZ = z;
        for (int dx = -R; dx <= R; dx++) {
            for (int dz = -R; dz <= R; dz++) {
                for (int dy = -1; dy <= (int) ry + 1; dy++) {
                    double d = (dx / rx) * (dx / rx) + (dz / rz) * (dz / rz) + ((dy - 0.3) / ry) * ((dy - 0.3) / ry);
                    if (d > 1.0) continue;
                    if (d > 0.72 && r.nextDouble() < 0.18) continue;
                    int ax = x + dx, ay = y + dy, az = z + dz;
                    if (!region.isInRegion(ax, ay, az)) continue;
                    Material m;
                    double p = r.nextDouble();
                    if (kind == 4) m = p < 0.60 ? Material.DIRT : p < 0.88 ? Material.COARSE_DIRT : Material.ROOTED_DIRT;
                    else if (kind == 5) m = dy <= 0 ? (p < 0.70 ? Material.SAND : Material.SANDSTONE) : (p < 0.85 ? Material.SANDSTONE : Material.CUT_SANDSTONE);
                    else m = p < 0.62 ? Material.STONE : p < 0.88 ? Material.COBBLESTONE : Material.ANDESITE;
                    if (ore != null && d > 0.35 && r.nextDouble() < oreChance) { m = ore; any = true; }
                    else if (kind == 0 && d > 0.5 && r.nextDouble() < oreChance) { m = Material.NETHER_GOLD_ORE; }
                    BlockData bd = m.createBlockData();
                    region.setBlockData(ax, ay, az, bd);
                    REG.put(key(ax, ay, az), bd.getAsString());
                    if (dy >= topY - y) { topX = ax; topY = ay; topZ = az; }
                }
            }
        }
        if (ore != null && !any && region.isInRegion(topX, topY, topZ)) {
            BlockData bd = ore.createBlockData();
            region.setBlockData(topX, topY, topZ, bd);
            REG.put(key(topX, topY, topZ), bd.getAsString());
        }
    }
}
