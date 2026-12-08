package net.genzraid.map;

import org.bukkit.Material;
import org.bukkit.Tag;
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

    private static boolean free(Material m) {
        return m.isAir() || Tag.REPLACEABLE.isTagged(m) || Tag.FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m);
    }

    /**
     * kind: 0 stone, 1 coal, 2 iron, 3 sulfur, 4 dirt, 5 sand. (x, y, z) = the ground block under the middle of the node.
     * The node is a dome that sits ON the ground: it only fills free blocks above it, never digs into the ground.
     */
    static void place(LimitedRegion region, int x, int y, int z, int kind, Random r) {
        double S = SIZE * 2.0; // visibility boost: the default 0.5 now gives a clearly visible boulder
        double rx = (1.7 + r.nextDouble() * 1.3) * S, rz = rx * (0.8 + r.nextDouble() * 0.4), ry = (1.5 + r.nextDouble() * 1.0) * S;
        int R = (int) Math.ceil(Math.max(rx, rz)) + 1;
        Material ore = switch (kind) {
            case 1 -> Material.COAL_ORE;
            case 2 -> Material.IRON_ORE;
            case 3 -> Material.NETHER_GOLD_ORE; // the pack draws this block as sulfur ore
            default -> null;
        };
        double oreChance = kind == 0 ? 0.06 : kind == 1 ? 0.40 : kind == 2 ? 0.38 : 0.45;
        boolean any = false;
        int base = y + 1;
        int topX = x, topY = Integer.MIN_VALUE, topZ = z;
        for (int dx = -R; dx <= R; dx++) {
            for (int dz = -R; dz <= R; dz++) {
                for (int dy = 0; dy <= (int) ry + 1; dy++) {
                    double d = (dx / rx) * (dx / rx) + (dz / rz) * (dz / rz) + (dy / ry) * (dy / ry);
                    if (d > 1.0) continue;
                    if (d > 0.72 && r.nextDouble() < 0.18) continue;
                    int ax = x + dx, ay = base + dy, az = z + dz;
                    if (!region.isInRegion(ax, ay, az)) continue;
                    if (!free(region.getType(ax, ay, az))) continue;
                    if (dy == 0) {
                        Material under = region.getType(ax, ay - 1, az);
                        if (under == Material.WATER || under == Material.LAVA) continue;
                    }
                    Material m;
                    double p = r.nextDouble();
                    if (kind == 4) m = p < 0.40 ? Material.COARSE_DIRT : p < 0.65 ? Material.ROOTED_DIRT : p < 0.85 ? Material.MUD : Material.PACKED_MUD;
                    else if (kind == 5) m = p < 0.40 ? Material.RED_SANDSTONE : p < 0.65 ? Material.CUT_RED_SANDSTONE : p < 0.85 ? Material.SANDSTONE : Material.SMOOTH_RED_SANDSTONE;
                    else m = p < 0.55 ? Material.STONE : p < 0.80 ? Material.COBBLESTONE : Material.ANDESITE;
                    if (ore != null && d > 0.3 && r.nextDouble() < oreChance) { m = ore; any = true; }
                    else if (kind == 0 && d > 0.5 && r.nextDouble() < oreChance) { m = Material.NETHER_GOLD_ORE; }
                    BlockData bd = m.createBlockData();
                    region.setBlockData(ax, ay, az, bd);
                    REG.put(key(ax, ay, az), bd.getAsString());
                    if (ay > topY) { topX = ax; topY = ay; topZ = az; }
                    if (dy == 0) { // no gaps below the edge: a block rests on a block
                        for (int k = 1; k <= 2; k++) {
                            if (!free(region.getType(ax, ay - k, az)) || !region.isInRegion(ax, ay - k, az)) break;
                            region.setBlockData(ax, ay - k, az, bd);
                            REG.put(key(ax, ay - k, az), bd.getAsString());
                        }
                    }
                }
            }
        }
        if (ore != null && !any && topY != Integer.MIN_VALUE && region.isInRegion(topX, topY, topZ)) {
            BlockData bd = ore.createBlockData();
            region.setBlockData(topX, topY, topZ, bd);
            REG.put(key(topX, topY, topZ), bd.getAsString());
        }
    }
}
