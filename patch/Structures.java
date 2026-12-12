package net.genzraid.map;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.GlassPane;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.Rail;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

final class Structures {
    interface Sink { void set(int lx, int y, int lz, Material m); void data(int lx, int y, int lz, BlockData d); }

    static final ConcurrentHashMap<Long, List<Object[]>> LOOT = new ConcurrentHashMap<>();

    static long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xffffffffL); }

    private static final Material AIR = Material.AIR;
    private static final Material[] CONTAINER = {Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE,
            Material.GREEN_CONCRETE, Material.ORANGE_CONCRETE, Material.CYAN_CONCRETE};
    private static final Material[] CARPET = {Material.RED_CARPET, Material.BLUE_CARPET, Material.GREEN_CARPET, Material.BROWN_CARPET, Material.GRAY_CARPET};
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final Sink sink;
    private final int ox, oz, y0;
    private final Random rnd;
    private String kind = "house";

    private Structures(Sink sink, int ox, int oz, int y0, long seed) {
        this.sink = sink; this.ox = ox; this.oz = oz; this.y0 = y0;
        this.rnd = new Random(seed);
    }

    static void build(MapData.Monument m, int cx, int cz, int y0, Sink sink) {
        int ox = cx * 16, oz = cz * 16;
        int reach = m.r() + 60;
        if (m.x() + reach < ox || m.x() - reach > ox + 15 || m.z() + reach < oz || m.z() - reach > oz + 15) return;
        new Structures(sink, ox, oz, y0, m.id().hashCode() * 31L + 7).layout(m);
    }

    private void p(int x, int y, int z, Material m) {
        int lx = x - ox, lz = z - oz;
        if (lx < 0 || lx > 15 || lz < 0 || lz > 15) return;
        sink.set(lx, y, lz, m);
    }

    private void d(int x, int y, int z, BlockData bd) {
        int lx = x - ox, lz = z - oz;
        if (lx < 0 || lx > 15 || lz < 0 || lz > 15) return;
        sink.data(lx, y, lz, bd);
    }

    private void box(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        int a = Math.max(Math.min(x1, x2), ox), b = Math.min(Math.max(x1, x2), ox + 15);
        int c = Math.max(Math.min(z1, z2), oz), e = Math.min(Math.max(z1, z2), oz + 15);
        int ya = Math.min(y1, y2), yb = Math.max(y1, y2);
        for (int x = a; x <= b; x++) for (int z = c; z <= e; z++) for (int y = ya; y <= yb; y++) sink.set(x - ox, y, z - oz, m);
    }

    private void walls(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        box(x1, y1, z1, x2, y2, z1, m); box(x1, y1, z2, x2, y2, z2, m);
        box(x1, y1, z1, x1, y2, z2, m); box(x2, y1, z1, x2, y2, z2, m);
    }

    private int j(int range) { return rnd.nextInt(range * 2 + 1) - range; }

    private Material pick(Material... ms) { return ms[rnd.nextInt(ms.length)]; }

    private static double hash(int x, int z) { return MapGenerator.hash(x, z); }

    private void stair(int x, int y, int z, Material m, BlockFace f, boolean top) {
        BlockData b = m.createBlockData();
        if (b instanceof Stairs s) { s.setFacing(f); if (top) s.setHalf(Bisected.Half.TOP); d(x, y, z, s); } else p(x, y, z, m);
    }

    private void slab(int x, int y, int z, Material m, boolean top) {
        BlockData b = m.createBlockData();
        if (b instanceof Slab s) { if (top) s.setType(Slab.Type.TOP); d(x, y, z, s); } else p(x, y, z, m);
    }

    private void face(int x, int y, int z, Material m, BlockFace f) {
        BlockData b = m.createBlockData();
        if (b instanceof Directional dr) { dr.setFacing(f); d(x, y, z, dr); } else p(x, y, z, m);
    }

    private void lantern(int x, int y, int z, boolean hang) {
        BlockData b = Material.LANTERN.createBlockData();
        if (b instanceof Lantern l) { l.setHanging(hang); d(x, y, z, l); } else p(x, y, z, Material.LANTERN);
    }

    private void pane(int x, int y, int z, boolean alongX) {
        BlockData b = Material.GLASS_PANE.createBlockData();
        if (b instanceof GlassPane g) {
            if (alongX) { g.setFace(BlockFace.EAST, true); g.setFace(BlockFace.WEST, true); }
            else { g.setFace(BlockFace.NORTH, true); g.setFace(BlockFace.SOUTH, true); }
            d(x, y, z, g);
        } else p(x, y, z, Material.GLASS);
    }

    private void door(int x, int y, int z, Material m, BlockFace f) {
        BlockData b = m.createBlockData(), t = m.createBlockData();
        if (b instanceof Door lo && t instanceof Door hi) {
            lo.setFacing(f); lo.setHalf(Bisected.Half.BOTTOM); d(x, y, z, lo);
            hi.setFacing(f); hi.setHalf(Bisected.Half.TOP); d(x, y + 1, z, hi);
        } else { p(x, y, z, AIR); p(x, y + 1, z, AIR); }
    }

    private void bed(int x, int y, int z, Material m, BlockFace toHead) {
        BlockData a = m.createBlockData(), b = m.createBlockData();
        if (a instanceof Bed foot && b instanceof Bed head) {
            foot.setPart(Bed.Part.FOOT); foot.setFacing(toHead); d(x, y, z, foot);
            head.setPart(Bed.Part.HEAD); head.setFacing(toHead); d(x + toHead.getModX(), y, z + toHead.getModZ(), head);
        }
    }

    private void rail(int x, int y, int z, boolean alongX) {
        BlockData b = Material.RAIL.createBlockData();
        if (b instanceof Rail r) { r.setShape(alongX ? Rail.Shape.EAST_WEST : Rail.Shape.NORTH_SOUTH); d(x, y, z, r); } else p(x, y, z, Material.RAIL);
    }

    private void chest(int x, int y, int z, BlockFace f, String kind) {
        BlockData b = Material.CHEST.createBlockData();
        if (b instanceof Directional dr) dr.setFacing(f);
        d(x, y, z, b);
        int lx = x - ox, lz = z - oz;
        if (lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15)
            LOOT.computeIfAbsent(key(ox >> 4, oz >> 4), k -> Collections.synchronizedList(new ArrayList<>())).add(new Object[]{x, y, z, b.getAsString(), kind});
    }

    private void shutter(int x, int y, int z, BlockFace out) {
        BlockData b = Material.SPRUCE_TRAPDOOR.createBlockData();
        if (b instanceof TrapDoor t) { t.setFacing(out); t.setOpen(true); d(x, y, z, t); }
    }

    private static final Material[] POTS = {Material.POTTED_POPPY, Material.POTTED_DANDELION, Material.POTTED_BLUE_ORCHID, Material.POTTED_ALLIUM,
            Material.POTTED_AZURE_BLUET, Material.POTTED_RED_TULIP, Material.POTTED_CORNFLOWER, Material.POTTED_OXEYE_DAISY};
    private static final Material[] FLOWERS = {Material.POPPY, Material.DANDELION, Material.CORNFLOWER, Material.OXEYE_DAISY, Material.ALLIUM,
            Material.AZURE_BLUET, Material.RED_TULIP, Material.PINK_TULIP, Material.LILY_OF_THE_VALLEY, Material.BLUE_ORCHID};

    /** Shutters beside a window, and now and then a flower box under it. */
    private void winDecor(int x, int y, int z, BlockFace out, boolean alongX, boolean box) {
        int qx = out.getModX(), qz = out.getModZ();
        int px = alongX ? 1 : 0, pz = alongX ? 0 : 1;
        shutter(x - px + qx, y, z - pz + qz, out);
        shutter(x + px + qx, y, z + pz + qz, out);
        if (box && hash(x * 5 + 3, z * 7 + 1) < 0.65) {
            slab(x + qx, y0 + 1, z + qz, Material.DARK_OAK_SLAB, true);
            p(x + qx, y, z + qz, POTS[(int) (hash(x, z) * POTS.length)]);
        }
    }

    private void leaf(int x, int y, int z, Material m) {
        BlockData b = m.createBlockData();
        if (b instanceof Leaves l) { l.setPersistent(true); d(x, y, z, l); } else p(x, y, z, m);
    }

    private void crop(int x, int z, Material m) {
        BlockData b = m.createBlockData();
        if (b instanceof Ageable a) { a.setAge(a.getMaximumAge()); d(x, y0 + 1, z, a); } else p(x, y0 + 1, z, m);
    }

    /** Irregular, patchy yard instead of a perfect disc: wobbling edge, material fades out. */
    private void blob(int cx, int cz, int r, Material core, Material edge) {
        double ph1 = hash(cx, cz) * 6.28, ph2 = hash(cz, cx + 5) * 6.28;
        int reach = (int) (r * 1.25) + 2;
        for (int x = Math.max(cx - reach, ox); x <= Math.min(cx + reach, ox + 15); x++)
            for (int z = Math.max(cz - reach, oz); z <= Math.min(cz + reach, oz + 15); z++) {
                double ang = Math.atan2(z - cz, x - cx), dd = Math.hypot(x - cx, z - cz);
                double rr = r * (0.82 + 0.12 * Math.sin(3 * ang + ph1) + 0.08 * Math.sin(5 * ang + ph2) + 0.2 * (MapGenerator.vnoise(x * 0.05, z * 0.05) - 0.5));
                if (dd > rr) continue;
                double t = dd / rr, hv = hash(x * 7 + 3, z * 13 - 5);
                if (t > 0.62 && hv < (t - 0.62) / 0.38) continue;
                Material m = t < 0.6 ? (hv < 0.5 ? core : hv < 0.75 ? Material.GRAVEL : hv < 0.9 ? Material.COBBLESTONE : Material.MOSSY_COBBLESTONE)
                        : (hv < 0.5 ? edge : hv < 0.8 ? Material.GRAVEL : Material.COARSE_DIRT);
                sink.set(x - ox, y0, z - oz, m);
            }
    }

    /** Small decorations around a house: garden, woodpile, flowers, bench, barrels. */
    private void yard(int mx, int mz, int w, int d, int ox1, int oz1, String wn) {
        boolean sand = wn.contains("SAND"), snow = wn.startsWith("SNOW") || wn.contains("WHITE");
        int cbx = mx + (ox1 != 0 ? -ox1 * (w / 2 + 5) : 0), cbz = mz + (oz1 != 0 ? -oz1 * (d / 2 + 5) : 0);
        if (ox1 == 0 && oz1 == 0) return;
        int roll = rnd.nextInt(5);
        if (sand) {
            for (int i = 0; i < 3; i++) { int x = cbx + j(3), z = cbz + j(3); p(x, y0 + 1, z, Material.CACTUS); if (rnd.nextBoolean()) p(x, y0 + 2, z, Material.CACTUS); }
            for (int i = 0; i < 4; i++) p(cbx + j(4), y0 + 1, cbz + j(4), Material.DEAD_BUSH);
            p(cbx + 2, y0 + 1, cbz, Material.DECORATED_POT); p(cbx - 2, y0 + 1, cbz + 1, Material.DECORATED_POT);
            return;
        }
        if (snow || roll == 3) {
            for (int i = 0; i < 3; i++) for (int k = 0; k < 2; k++) { box(cbx - 2 + i, y0 + 1, cbz + k, cbx - 2 + i, y0 + 2 - (i == 1 ? 0 : 1), cbz + k, Material.OAK_LOG); }
            box(cbx - 2, y0 + 3, cbz, cbx, y0 + 3, cbz + 1, Material.SPRUCE_SLAB);
            for (int a : new int[]{-2, 0}) for (int k = 0; k < 2; k++) p(cbx + a, y0 + 2, cbz + k, Material.SPRUCE_FENCE);
            p(cbx + 2, y0 + 1, cbz, Material.BARREL); p(cbx + 3, y0 + 1, cbz + 1, Material.BARREL);
            return;
        }
        if (roll <= 1) {
            for (int x = cbx - 3; x <= cbx + 3; x++) for (int z = cbz - 2; z <= cbz + 2; z++) {
                boolean rim = x == cbx - 3 || x == cbx + 3 || z == cbz - 2 || z == cbz + 2;
                if (rim) { if (!(x == cbx && z == cbz + 2)) p(x, y0 + 1, z, Material.OAK_FENCE); else p(x, y0 + 1, z, Material.OAK_FENCE_GATE); continue; }
                if (x == cbx && z == cbz) { p(x, y0, z, Material.WATER); continue; }
                p(x, y0, z, Material.FARMLAND);
                crop(x, z, rnd.nextInt(3) == 0 ? Material.POTATOES : rnd.nextBoolean() ? Material.CARROTS : Material.WHEAT);
            }
            return;
        }
        for (int i = 0; i < 12; i++) {
            int x = cbx + j(5), z = cbz + j(4);
            p(x, y0, z, Material.GRASS_BLOCK);
            p(x, y0 + 1, z, FLOWERS[rnd.nextInt(FLOWERS.length)]);
        }
        for (int i = 0; i < 2; i++) { int x = cbx + j(4), z = cbz + j(3); leaf(x, y0 + 1, z, Material.AZALEA_LEAVES); leaf(x + 1, y0 + 1, z, Material.OAK_LEAVES); if (rnd.nextBoolean()) leaf(x, y0 + 2, z, Material.FLOWERING_AZALEA_LEAVES); }
        stair(cbx - 2, y0 + 1, cbz + 3, Material.OAK_STAIRS, BlockFace.NORTH, false); p(cbx - 1, y0 + 1, cbz + 3, Material.OAK_SLAB); stair(cbx, y0 + 1, cbz + 3, Material.OAK_STAIRS, BlockFace.NORTH, false);
    }

    private Material pathMat(int x, int z) {
        double h = hash(x * 3 + 11, z * 5 - 7);
        return h < 0.5 ? Material.DIRT_PATH : h < 0.75 ? Material.COARSE_DIRT : h < 0.9 ? Material.GRAVEL : Material.COBBLESTONE;
    }

    private void road(int x1, int z1, int x2, int z2, int cx, int cz, int maxR) {
        for (int x = Math.max(Math.min(x1, x2), ox); x <= Math.min(Math.max(x1, x2), ox + 15); x++)
            for (int z = Math.max(Math.min(z1, z2), oz); z <= Math.min(Math.max(z1, z2), oz + 15); z++)
                if (Math.hypot(x - cx, z - cz) <= maxR) {
                    sink.set(x - ox, y0, z - oz, pathMat(x, z));
                    if (hash(x * 17 + 3, z * 31 + 5) < 0.012) roadSign(x, z);
                }
    }

    /** A breakable road sign (warped sign). BlockGuard turns breaking it into scrap and components, and it grows back. */
    private void roadSign(int x, int z) {
        BlockData b = Material.WARPED_SIGN.createBlockData();
        if (b instanceof org.bukkit.block.data.Rotatable r) {
            BlockFace[] fs = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH_EAST, BlockFace.SOUTH_WEST};
            r.setRotation(fs[(int) (hash(x + 9, z - 4) * fs.length) % fs.length]);
            d(x, y0 + 1, z, r);
        }
    }

    /** Loose crates (chests with component loot) scattered around a build. */
    private void crates(int cx, int cz, int n, int range) {
        for (int i = 0; i < n; i++) {
            int x = cx + j(range), z = cz + j(range);
            chest(x, y0 + 1, z, SIDES[rnd.nextInt(4)], "crate");
        }
    }

    private void post(int x, int z, int h) {
        box(x, y0 + 1, z, x, y0 + h, z, Material.SPRUCE_FENCE);
        lantern(x, y0 + h + 1, z, false);
    }

    private void tree(int x, int z, int h) {
        for (int y = 1; y <= h; y++) p(x, y0 + y, z, Material.OAK_LOG);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 2; dy++) {
            int r = Math.abs(dx) + Math.abs(dz) + (dy > 0 ? dy * 2 - 1 : 0);
            if (r <= 3 && (dx != 0 || dz != 0 || dy > 0)) leaf(x + dx, y0 + h + dy, z + dz, Material.OAK_LEAVES);
        }
    }

    private void well(int cx, int cz) {
        box(cx - 2, y0, cz - 2, cx + 2, y0, cz + 2, Material.COBBLESTONE);
        walls(cx - 2, y0 + 1, cz - 2, cx + 2, y0 + 1, cz + 2, Material.COBBLESTONE);
        box(cx - 1, y0, cz - 1, cx + 1, y0, cz + 1, Material.WATER);
        for (int a = -2; a <= 2; a += 4) for (int b = -2; b <= 2; b += 4) box(cx + a, y0 + 2, cz + b, cx + a, y0 + 4, cz + b, Material.SPRUCE_FENCE);
        box(cx - 2, y0 + 5, cz - 2, cx + 2, y0 + 5, cz + 2, Material.SPRUCE_PLANKS);
        lantern(cx, y0 + 4, cz, true);
    }

    private void stall(int x, int z, Material wool) {
        for (int a = 0; a <= 4; a += 4) for (int b = 0; b <= 3; b += 3) box(x + a, y0 + 1, z + b, x + a, y0 + 3, z + b, Material.SPRUCE_FENCE);
        box(x - 1, y0 + 4, z - 1, x + 5, y0 + 4, z + 4, wool);
        box(x + 1, y0 + 1, z + 1, x + 3, y0 + 1, z + 1, Material.BARREL);
        p(x + 2, y0 + 2, z + 1, pick(Material.MELON, Material.PUMPKIN, Material.HAY_BLOCK));
    }

    private Material[] roofSet(Material roof) {
        String n = roof.name();
        if (n.startsWith("SNOW") || n.startsWith("WHITE")) return new Material[]{Material.QUARTZ_STAIRS, Material.QUARTZ_BLOCK};
        if (n.contains("SANDSTONE")) return new Material[]{Material.SANDSTONE_STAIRS, Material.SANDSTONE};
        if (n.startsWith("MOSS")) return new Material[]{Material.MOSSY_STONE_BRICK_STAIRS, Material.MOSSY_STONE_BRICKS};
        if (n.startsWith("RED")) return new Material[]{Material.BRICK_STAIRS, Material.BRICKS};
        if (n.startsWith("OAK") || n.startsWith("SPRUCE") || n.startsWith("DARK")) return new Material[]{Material.DARK_OAK_STAIRS, Material.DARK_OAK_PLANKS};
        if (n.startsWith("IRON")) return new Material[]{Material.STONE_BRICK_STAIRS, Material.IRON_BLOCK};
        if (n.startsWith("ORANGE")) return new Material[]{Material.RED_SANDSTONE_STAIRS, Material.RED_SANDSTONE};
        if (n.contains("GRAY") || n.contains("STONE")) return new Material[]{Material.STONE_BRICK_STAIRS, Material.STONE_BRICKS};
        return new Material[]{Material.COBBLESTONE_STAIRS, Material.COBBLESTONE};
    }

    private Material baseFor(Material wall) {
        String n = wall.name();
        if (n.contains("SAND")) return Material.CUT_SANDSTONE;
        if (n.startsWith("SNOW")) return Material.STONE_BRICKS;
        if (n.contains("MOSS")) return Material.MOSSY_COBBLESTONE;
        if (n.contains("PLANKS")) return Material.COBBLESTONE;
        if (n.contains("CONCRETE")) return Material.STONE_BRICKS;
        return Material.COBBLESTONE;
    }

    private void gable(int x1, int z1, int x2, int z2, int yb, Material[] set, Material gableMat, boolean alongX) {
        int u1 = alongX ? x1 : z1, u2 = alongX ? x2 : z2, v1 = alongX ? z1 : x1, v2 = alongX ? z2 : x2;
        for (int i = 0; ; i++) {
            int va = v1 - 1 + i, vb = v2 + 1 - i, y = yb + i;
            if (va > vb) break;
            BlockFace fa = alongX ? BlockFace.SOUTH : BlockFace.EAST, fb = alongX ? BlockFace.NORTH : BlockFace.WEST;
            if (va == vb) {
                for (int u = u1 - 1; u <= u2 + 1; u++) { if (alongX) p(u, y, va, set[1]); else p(va, y, u, set[1]); }
                for (int u : new int[]{u1, u2}) { if (alongX) p(u, y, va, gableMat); else p(va, y, u, gableMat); }
                break;
            }
            for (int u = u1 - 1; u <= u2 + 1; u++) {
                if (alongX) { stair(u, y, va, set[0], fa, false); stair(u, y, vb, set[0], fb, false); }
                else { stair(va, y, u, set[0], fa, false); stair(vb, y, u, set[0], fb, false); }
            }
            for (int v = va + 1; v <= vb - 1; v++) for (int u : new int[]{u1, u2}) { if (alongX) p(u, y, v, gableMat); else p(v, y, u, gableMat); }
        }
    }

    private int[] lw(int door, int x1, int z1, int x2, int z2, int s, int t) {
        return switch (door) {
            case 0 -> new int[]{x1 + 1 + s, z1 + 1 + t};
            case 1 -> new int[]{x1 + 1 + s, z2 - 1 - t};
            case 2 -> new int[]{x2 - 1 - t, z1 + 1 + s};
            default -> new int[]{x1 + 1 + t, z1 + 1 + s};
        };
    }

    private void building(int cx, int cz, int w, int d, int h, Material wall, Material roof, Material floor, int door, boolean furnish) {
        boolean tall = h > 9;
        int x1 = cx - w / 2, x2 = x1 + w - 1, z1 = cz - d / 2, z2 = z1 + d - 1;
        int mx = (x1 + x2) / 2, mz = (z1 + z2) / 2;
        Material base = baseFor(wall);
        String wn = wall.name();
        Material post = tall ? base : wn.contains("SAND") ? Material.CUT_SANDSTONE : wn.startsWith("SNOW") ? Material.SPRUCE_LOG : wn.contains("MOSS") ? Material.JUNGLE_LOG : Material.DARK_OAK_LOG;
        box(x1, y0, z1, x2, y0, z2, floor);
        walls(x1, y0 + 1, z1, x2, y0 + h, z2, wall);
        walls(x1, y0 + 1, z1, x2, y0 + 1, z2, base);
        for (int a : new int[]{x1, x2}) for (int b : new int[]{z1, z2}) box(a, y0 + 1, b, a, y0 + h, b, post);
        int storeys = tall ? Math.max(2, h / 5) : 1;
        for (int s = 1; s < storeys; s++) {
            int fy = y0 + s * 5;
            box(x1 + 1, fy, z1 + 1, x2 - 1, fy, z2 - 1, floor);
            box(x1 + 1, fy, z1 + 1, x1 + 1, fy, z1 + 1, AIR);
        }
        if (tall) for (int y = y0 + 1; y <= y0 + h - 1; y++) face(x1 + 1, y, z1 + 1, Material.LADDER, BlockFace.SOUTH);
        for (int s = 0; s < storeys; s++) {
            int by = y0 + s * 5;
            for (int row = 2; row <= 3; row++) {
                int y = by + row;
                if (y > y0 + h - 1) continue;
                if (!tall && h < 7 && row == 3) continue;
                for (int x = x1 + 2; x <= x2 - 2; x += 3) {
                    if (s == 0 && Math.abs(x - mx) <= 1 && (door == 0 || door == 1)) continue;
                    if (tall) { p(x, y, z1, Material.GLASS); p(x, y, z2, Material.GLASS); } else { pane(x, y, z1, true); pane(x, y, z2, true); winDecor(x, y, z1, BlockFace.NORTH, true, row == 2); winDecor(x, y, z2, BlockFace.SOUTH, true, row == 2); }
                }
                for (int z = z1 + 2; z <= z2 - 2; z += 3) {
                    if (s == 0 && Math.abs(z - mz) <= 1 && (door == 2 || door == 3)) continue;
                    if (tall) { p(x1, y, z, Material.GLASS); p(x2, y, z, Material.GLASS); } else { pane(x1, y, z, false); pane(x2, y, z, false); winDecor(x1, y, z, BlockFace.WEST, false, row == 2); winDecor(x2, y, z, BlockFace.EAST, false, row == 2); }
                }
            }
        }
        Material[] set = roofSet(roof);
        if (!tall) {
            gable(x1, z1, x2, z2, y0 + h + 1, set, wall, w >= d);
        } else {
            box(x1 - 1, y0 + h + 1, z1 - 1, x2 + 1, y0 + h + 1, z2 + 1, roof);
            walls(x1 - 1, y0 + h + 2, z1 - 1, x2 + 1, y0 + h + 2, z2 + 1, base);
            for (int x = x1; x <= x2; x += 2) { p(x, y0 + h + 3, z1 - 1, base); p(x, y0 + h + 3, z2 + 1, base); }
            for (int z = z1; z <= z2; z += 2) { p(x1 - 1, y0 + h + 3, z, base); p(x2 + 1, y0 + h + 3, z, base); }
            if (rnd.nextInt(3) == 0) box(mx, y0 + h + 2, mz, mx, y0 + h + 8, mz, Material.IRON_BARS);
            else box(x1 + 3, y0 + h + 2, z1 + 3, x1 + 5, y0 + h + 4, z1 + 5, Material.IRON_BLOCK);
        }
        Material dm = (wn.contains("CONCRETE") || wn.contains("IRON")) ? Material.IRON_DOOR : wn.contains("SAND") ? Material.JUNGLE_DOOR : Material.SPRUCE_DOOR;
        int ox1 = 0, oz1 = 0;
        BlockFace out;
        switch (door) {
            case 0 -> { out = BlockFace.NORTH; oz1 = -1; if (tall) box(mx - 1, y0 + 1, z1, mx + 1, y0 + 3, z1, AIR); else { box(mx, y0 + 1, z1, mx, y0 + 3, z1, AIR); door(mx, y0 + 1, z1, dm, out); } }
            case 1 -> { out = BlockFace.SOUTH; oz1 = 1; if (tall) box(mx - 1, y0 + 1, z2, mx + 1, y0 + 3, z2, AIR); else { box(mx, y0 + 1, z2, mx, y0 + 3, z2, AIR); door(mx, y0 + 1, z2, dm, out); } }
            case 2 -> { out = BlockFace.EAST; ox1 = 1; if (tall) box(x2, y0 + 1, mz - 1, x2, y0 + 3, mz + 1, AIR); else { box(x2, y0 + 1, mz, x2, y0 + 3, mz, AIR); door(x2, y0 + 1, mz, dm, out); } }
            default -> { out = BlockFace.WEST; ox1 = -1; if (tall) box(x1, y0 + 1, mz - 1, x1, y0 + 3, mz + 1, AIR); else { box(x1, y0 + 1, mz, x1, y0 + 3, mz, AIR); door(x1, y0 + 1, mz, dm, out); } }
        }
        int dx0 = door >= 2 ? (door == 2 ? x2 : x1) : mx, dz0 = door < 2 ? (door == 0 ? z1 : z2) : mz;
        for (int t = 1; t <= 7; t++) for (int wdt = -1; wdt <= 1; wdt++) {
            int px = dx0 + ox1 * t + (ox1 == 0 ? wdt : 0), pz = dz0 + oz1 * t + (oz1 == 0 ? wdt : 0);
            if (t <= 2) { p(px, y0, pz, Material.STONE_BRICKS); } else { int lx = px - ox, lz = pz - oz; if (lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15) sink.set(lx, y0, lz, pathMat(px, pz)); }
        }
        int sx = dx0 + ox1 * 2 + (ox1 == 0 ? 2 : 0), sz = dz0 + oz1 * 2 + (oz1 == 0 ? 2 : 0);
        if (!tall && h >= 4) {
            if (rnd.nextInt(3) != 0 && !wn.contains("SAND")) {
                Material tm = Material.DARK_OAK_LOG;
                for (int x = x1 + 3; x < x2 - 1; x += 3) { if (door < 2 && Math.abs(x - mx) <= 1) continue; box(x, y0 + 2, z1, x, y0 + h, z1, tm); box(x, y0 + 2, z2, x, y0 + h, z2, tm); }
                for (int z = z1 + 3; z < z2 - 1; z += 3) { if (door >= 2 && Math.abs(z - mz) <= 1) continue; box(x1, y0 + 2, z, x1, y0 + h, z, tm); box(x2, y0 + 2, z, x2, y0 + h, z, tm); }
                walls(x1, y0 + h, z1, x2, y0 + h, z2, tm);
            }
            if (h >= 5) {
                for (int t = 1; t <= 2; t++) for (int wdt = -1; wdt <= 1; wdt++) {
                    int qx = dx0 + ox1 * t + (ox1 == 0 ? wdt : 0), qz = dz0 + oz1 * t + (oz1 == 0 ? wdt : 0);
                    slab(qx, y0 + 4, qz, wn.contains("SAND") ? Material.SMOOTH_SANDSTONE_SLAB : Material.SPRUCE_SLAB, false);
                }
                for (int wdt = -1; wdt <= 1; wdt += 2) {
                    int qx = dx0 + ox1 * 2 + (ox1 == 0 ? wdt : 0), qz = dz0 + oz1 * 2 + (oz1 == 0 ? wdt : 0);
                    box(qx, y0 + 1, qz, qx, y0 + 3, qz, Material.SPRUCE_FENCE);
                }
                lantern(dx0 + ox1, y0 + 3, dz0 + oz1, true);
            }
        }
        post(sx, sz, 3);
        if (furnish && !tall && h >= 4) yard(mx, mz, w, d, ox1, oz1, wn);
        if (!furnish) return;
        int ly = y0 + Math.min(h, 4);
        lantern(mx, y0 + h, mz, true);
        if (tall) {
            for (int s = 0; s < storeys; s++) {
                int fy = y0 + s * 5 + 1;
                if (s > 0) lantern(mx, y0 + s * 5 + 4, mz, true);
                if (s > 0 && s < storeys - 1) lantern(x1 + 3, y0 + s * 5 + 4, z1 + 3, true);
                for (int k = 0; k < 3; k++) {
                    int px = x1 + 2 + rnd.nextInt(Math.max(1, w - 4)), pz = z1 + 2 + rnd.nextInt(Math.max(1, d - 4));
                    int kind = rnd.nextInt(4);
                    if (kind == 0) chest(px, fy, pz, SIDES[rnd.nextInt(4)], this.kind);
                    else if (kind == 1) p(px, fy, pz, Material.BARREL);
                    else if (kind == 2) { box(px, fy, pz, px, fy, pz, Material.SPRUCE_FENCE); p(px, fy + 1, pz, Material.STONE_PRESSURE_PLATE); }
                    else p(px, fy, pz, Material.CRAFTING_TABLE);
                }
                Material cp = CARPET[rnd.nextInt(CARPET.length)];
                int rx = x1 + 2 + rnd.nextInt(Math.max(1, w - 6)), rz = z1 + 2 + rnd.nextInt(Math.max(1, d - 6));
                box(rx, fy, rz, rx + 2, fy, rz + 2, cp);
            }
            return;
        }
        if (w < 7 || d < 6) return;
        BlockFace in = door == 0 ? BlockFace.SOUTH : door == 1 ? BlockFace.NORTH : door == 2 ? BlockFace.WEST : BlockFace.EAST;
        BlockFace back = in.getOppositeFace();
        int len = door < 2 ? w - 2 : d - 2, dep = door < 2 ? d - 2 : w - 2;
        Material cp = CARPET[rnd.nextInt(CARPET.length)];
        for (int s = len / 2 - 1; s <= len / 2 + 1; s++) for (int t = dep / 2 - 1; t <= dep / 2; t++) {
            int[] q = lw(door, x1, z1, x2, z2, s, t);
            p(q[0], y0 + 1, q[1], cp);
        }
        int[] q = lw(door, x1, z1, x2, z2, 0, dep - 2);
        bed(q[0], y0 + 1, q[1], rnd.nextBoolean() ? Material.RED_BED : Material.BLUE_BED, in);
        if (len >= 9) { q = lw(door, x1, z1, x2, z2, 2, dep - 2); bed(q[0], y0 + 1, q[1], Material.WHITE_BED, in); }
        q = lw(door, x1, z1, x2, z2, len - 1, dep - 1);
        chest(q[0], y0 + 1, q[1], back, kind);
        q = lw(door, x1, z1, x2, z2, len - 2, dep - 1);
        face(q[0], y0 + 1, q[1], rnd.nextBoolean() ? Material.FURNACE : Material.SMOKER, back);
        q = lw(door, x1, z1, x2, z2, len - 3, dep - 1);
        p(q[0], y0 + 1, q[1], Material.CRAFTING_TABLE);
        q = lw(door, x1, z1, x2, z2, len - 4, dep - 1);
        box(q[0], y0 + 1, q[1], q[0], y0 + 2, q[1], Material.BOOKSHELF);
        q = lw(door, x1, z1, x2, z2, len / 2, dep / 2 - 1);
        p(q[0], y0 + 1, q[1], Material.SPRUCE_FENCE);
        p(q[0], y0 + 2, q[1], Material.OAK_PRESSURE_PLATE);
        int[] ca = lw(door, x1, z1, x2, z2, len / 2 - 1, dep / 2 - 1), cb = lw(door, x1, z1, x2, z2, len / 2 + 1, dep / 2 - 1);
        BlockFace sideA = (door < 2) ? BlockFace.EAST : BlockFace.SOUTH, sideB = sideA.getOppositeFace();
        stair(ca[0], y0 + 1, ca[1], Material.SPRUCE_STAIRS, sideA, false);
        stair(cb[0], y0 + 1, cb[1], Material.SPRUCE_STAIRS, sideB, false);
        if (h >= 7) lantern(mx + 2, y0 + h, mz + 2, true);
        else p(mx + (door < 2 ? 3 : 0), y0 + 1, mz + (door < 2 ? 0 : 3), Material.FLOWER_POT);
        if (w >= 7 && d >= 6) {
            int fx = door == 3 ? x2 - 1 : x1 + 1;
            int topY = y0 + h + 1 + (Math.max(w, d) + 1) / 2 + 2;
            box(fx, y0 + 1, mz - 1, fx, y0 + 3, mz + 1, Material.STONE_BRICKS);
            p(fx, y0 + 1, mz, Material.CAMPFIRE);
            p(fx, y0 + 2, mz, AIR);
            box(fx, y0 + 4, mz, fx, topY, mz, Material.STONE_BRICKS);
            p(fx, topY + 1, mz, Material.CAMPFIRE);
            slab(fx + (fx == x1 + 1 ? 1 : -1), y0 + 1, mz, Material.STONE_BRICK_SLAB, false);
            for (int k = 0; k < 4; k++) {
                int[] q2 = lw(door, x1, z1, x2, z2, 1 + rnd.nextInt(Math.max(1, (door < 2 ? w : d) - 4)), dep - 1);
                Material fm = pick(Material.LOOM, Material.BARREL, Material.CAULDRON, Material.LECTERN, Material.CARTOGRAPHY_TABLE, Material.SMITHING_TABLE, Material.COMPOSTER, Material.BREWING_STAND);
                p(q2[0], y0 + 1, q2[1], fm);
            }
            p(mx, y0 + h - 1, mz, Material.SPRUCE_FENCE); lantern(mx, y0 + h - 2, mz, true);
        }
    }

    /** L-shaped extension: a lower wing sharing a wall with the main house, with an opening between the two. */
    private void wing(int x, int z, int w, int d, int h, Material wall, Material roof, Material floor, int door) {
        int wx1 = x - w / 2, wx2 = wx1 + w - 1, wz1 = z - d / 2, wz2 = wz1 + d - 1;
        boolean east = rnd.nextBoolean();
        int ww = Math.max(6, w / 2 + 1), wd = Math.max(6, d - 3), wh = Math.max(4, h - 1);
        int cxw = east ? wx2 + ww / 2 : wx1 - ww / 2 + (ww % 2 == 0 ? 1 : 0);
        int czw = z + (rnd.nextBoolean() ? 1 : -1) * Math.max(0, (d - wd) / 2);
        int wdoor = rnd.nextInt(2);
        building(cxw, czw, ww, wd, wh, wall, roof, floor, wdoor, false);
        int shared = east ? wx2 : wx1;
        box(shared, y0 + 1, czw, shared, y0 + 2, czw, AIR);
        p(shared, y0 + 3, czw, Material.SPRUCE_FENCE);
        int ix = east ? shared + 2 : shared - 2;
        lantern(ix, y0 + wh, czw, true);
        p(ix, y0 + 1, czw - 1, pick(Material.CRAFTING_TABLE, Material.BARREL, Material.LOOM));
        box(ix, y0 + 1, czw + 1, ix, y0 + 1, czw + 1, Material.AIR);
        p(ix + (east ? 1 : -1), y0 + 1, czw + 1, Material.BOOKSHELF);
        p(ix + (east ? 1 : -1), y0 + 2, czw + 1, Material.BOOKSHELF);
    }

    private void tower(int cx, int cz, int r, int h, Material wall, Material roof) {
        for (int x = Math.max(cx - r - 1, ox); x <= Math.min(cx + r + 1, ox + 15); x++) {
            for (int z = Math.max(cz - r - 1, oz); z <= Math.min(cz + r + 1, oz + 15); z++) {
                double dd = Math.hypot(x - cx, z - cz);
                if (dd <= r + 0.5) {
                    boolean edge = dd > r - 1.2;
                    sink.set(x - ox, y0, z - oz, wall);
                    for (int y = y0 + 1; y <= y0 + h; y++) {
                        int rel = y - y0;
                        if (edge) {
                            boolean win = (rel % 6 == 3 || rel % 6 == 4) && Math.floorMod(x + z, 4) == 0;
                            sink.set(x - ox, y, z - oz, win ? Material.GLASS : rel < 3 ? Material.COBBLESTONE : wall);
                        } else if (rel % 6 == 0 && (Math.abs(x - cx) > 1 || Math.abs(z - cz) > 1)) sink.set(x - ox, y, z - oz, Material.SPRUCE_PLANKS);
                        else if (rel % 6 != 0) sink.set(x - ox, y, z - oz, AIR);
                    }
                }
                if (dd <= r + 1.5) {
                    sink.set(x - ox, y0 + h + 1, z - oz, roof);
                    if (dd > r + 0.5 || (dd > r - 0.5 && (x + z) % 2 == 0)) sink.set(x - ox, y0 + h + 2, z - oz, wall);
                }
            }
        }
        if (!roof.name().contains("GLASS"))
            for (int i = 1; i <= r + 1; i++) cyl(cx, cz, r - i + 1, y0 + h + 2 + i, y0 + h + 2 + i, roof);
        box(cx, y0 + 1, cz + r - 1, cx + 1, y0 + 3, cz + r, AIR);
        box(cx, y0 + 1, cz, cx, y0 + h - 1, cz, AIR);
        for (int y = y0 + 1; y <= y0 + h - 1; y++) face(cx, y, cz + 1, Material.LADDER, BlockFace.NORTH);
        lantern(cx + 1, y0 + h, cz, true);
    }

    private void cyl(int cx, int cz, int r, int ya, int yb, Material m) {
        for (int x = Math.max(cx - r, ox); x <= Math.min(cx + r, ox + 15); x++)
            for (int z = Math.max(cz - r, oz); z <= Math.min(cz + r, oz + 15); z++)
                if (Math.hypot(x - cx, z - cz) <= r + 0.5) for (int y = ya; y <= yb; y++) sink.set(x - ox, y, z - oz, m);
    }

    private void ring(int cx, int cz, int r, int h, Material m, int gate) {
        for (int x = Math.max(cx - r, ox); x <= Math.min(cx + r, ox + 15); x++)
            for (int z = Math.max(cz - r, oz); z <= Math.min(cz + r, oz + 15); z++) {
                double dd = Math.hypot(x - cx, z - cz);
                if (dd > r || dd <= r - 2) continue;
                if (Math.abs(x - cx) <= gate / 2 || Math.abs(z - cz) <= gate / 2) continue;
                for (int y = y0 + 1; y <= y0 + h; y++) sink.set(x - ox, y, z - oz, y == y0 + 1 ? Material.COBBLESTONE : m);
                if ((x + z) % 2 == 0) sink.set(x - ox, y0 + h + 1, z - oz, m);
                if ((x + z) % 9 == 0 && dd > r - 1) sink.set(x - ox, y0 + h, z - oz, Material.IRON_BARS);
            }
        int g = gate / 2 + 1;
        for (int a : new int[]{-1, 1}) {
            for (int b : new int[]{-1, 1}) {
                box(cx + b * g, y0 + 1, cz + a * r, cx + b * g, y0 + h + 3, cz + a * r, Material.STONE_BRICKS);
                box(cx + a * r, y0 + 1, cz + b * g, cx + a * r, y0 + h + 3, cz + b * g, Material.STONE_BRICKS);
            }
            box(cx - g, y0 + h + 3, cz + a * r, cx + g, y0 + h + 3, cz + a * r, Material.STONE_BRICKS);
            box(cx + a * r, y0 + h + 3, cz - g, cx + a * r, y0 + h + 3, cz + g, Material.STONE_BRICKS);
        }
    }

    private void palm(int x, int z) {
        int h = 6 + rnd.nextInt(4);
        for (int y = 1; y <= h; y++) p(x + (y > h - 3 ? 1 : 0), y0 + y, z, Material.JUNGLE_LOG);
        int tx = x + 1;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            int a = Math.abs(dx) + Math.abs(dz);
            if (a <= 4 && a >= 1 && (Math.abs(dx) <= 1 || Math.abs(dz) <= 1)) p(tx + dx, y0 + h + (a >= 3 ? 0 : 1), z + dz, Material.JUNGLE_LEAVES);
        }
        p(tx, y0 + h + 1, z, Material.JUNGLE_LEAVES);
        p(tx + 1, y0 + h - 1, z, Material.COCOA);
    }

    private void container(int x, int z, boolean alongX, int stack) {
        Material c = CONTAINER[rnd.nextInt(CONTAINER.length)];
        int l = 11, w = 4;
        for (int s = 0; s < stack; s++)
            box(x, y0 + 1 + s * 4, z, alongX ? x + l : x + w, y0 + 4 + s * 4, alongX ? z + w : z + l, c);
    }

    private void frame(int x, int y, int z, boolean alongX, int width) {
        int a = width / 2;
        for (int s = -a; s <= a; s += a * 2) {
            int px = alongX ? x : x + s, pz = alongX ? z + s : z;
            box(px, y + 1, pz, px, y + 4, pz, Material.OAK_LOG);
        }
        if (alongX) box(x, y + 5, z - a, x, y + 5, z + a, Material.DARK_OAK_PLANKS); else box(x - a, y + 5, z, x + a, y + 5, z, Material.DARK_OAK_PLANKS);
        if (alongX) { lantern(x, y + 4, z - a + 1, true); lantern(x, y + 4, z + a - 1, true); }
        else { lantern(x - a + 1, y + 4, z, true); lantern(x + a - 1, y + 4, z, true); }
    }

    private void ramp(int x, int z, int dz, int len, int width) {
        for (int i = 0; i < len; i++) {
            int zz = z + dz * i, yy = y0 - i;
            box(x - width / 2, yy + 1, zz, x + width / 2, yy + 5, zz, AIR);
            box(x - width / 2, yy, zz, x + width / 2, yy, zz, Material.COBBLESTONE);
            if (i % 4 == 2) { box(x - width / 2 - 1, yy + 1, zz, x - width / 2 - 1, yy + 4, zz, Material.OAK_LOG); box(x + width / 2 + 1, yy + 1, zz, x + width / 2 + 1, yy + 4, zz, Material.OAK_LOG); box(x - width / 2 - 1, yy + 5, zz, x + width / 2 + 1, yy + 5, zz, Material.DARK_OAK_PLANKS); }
            if (i % 8 == 4) lantern(x, yy + 4, zz, true);
            if (i > 3 && width >= 5) rail(x, yy + 1, zz, false);
        }
    }

    private void tunnel(int x, int y, int z, int dx, int dz, int len, int width) {
        int hw = width / 2;
        for (int i = 0; i < len; i++) {
            int xx = x + dx * i, zz = z + dz * i;
            int ax = dz != 0 ? hw : 0, az = dx != 0 ? hw : 0;
            box(xx - ax, y + 1, zz - az, xx + ax, y + 4, zz + az, AIR);
            box(xx - ax, y, zz - az, xx + ax, y, zz + az, Material.COBBLESTONE);
            rail(xx, y + 1, zz, dx != 0);
            if (i % 5 == 2) {
                box(xx - ax - (dz != 0 ? 1 : 0), y + 1, zz - az - (dx != 0 ? 1 : 0), xx - ax - (dz != 0 ? 1 : 0), y + 4, zz - az - (dx != 0 ? 1 : 0), Material.OAK_LOG);
                box(xx + ax + (dz != 0 ? 1 : 0), y + 1, zz + az + (dx != 0 ? 1 : 0), xx + ax + (dz != 0 ? 1 : 0), y + 4, zz + az + (dx != 0 ? 1 : 0), Material.OAK_LOG);
                box(xx - ax - (dz != 0 ? 1 : 0), y + 5, zz - az - (dx != 0 ? 1 : 0), xx + ax + (dz != 0 ? 1 : 0), y + 5, zz + az + (dx != 0 ? 1 : 0), Material.DARK_OAK_PLANKS);
                lantern(xx, y + 4, zz, true);
            }
            if (i % 11 == 6) p(xx + (dz != 0 ? hw : 0), y + 4, zz + (dx != 0 ? hw : 0), Material.COBWEB);
        }
    }

    private void ores(int cx, int cz, int fy, int rx, int rz, int n) {
        Material[] o = {Material.COAL_ORE, Material.IRON_ORE, Material.COAL_ORE, Material.IRON_ORE, Material.GOLD_ORE, Material.REDSTONE_ORE, Material.COPPER_ORE, Material.DIAMOND_ORE, Material.LAPIS_ORE};
        for (int i = 0; i < n; i++) {
            int side = rnd.nextInt(4), t = rnd.nextInt(2 * rz + 1) - rz, y = fy + 1 + rnd.nextInt(5);
            int u = rnd.nextInt(2 * rx + 1) - rx;
            Material m = o[rnd.nextInt(o.length)];
            if (rnd.nextInt(5) == 0) m = Material.DEEPSLATE_DIAMOND_ORE;
            switch (side) {
                case 0 -> p(cx - rx - 1, y, cz + t, m);
                case 1 -> p(cx + rx + 1, y, cz + t, m);
                case 2 -> p(cx + u, y, cz - rz - 1, m);
                default -> p(cx + u, y, cz + rz + 1, m);
            }
        }
    }

    private void heap(int cx, int cz, int r, Material m) {
        for (int x = Math.max(cx - r, ox); x <= Math.min(cx + r, ox + 15); x++)
            for (int z = Math.max(cz - r, oz); z <= Math.min(cz + r, oz + 15); z++) {
                double dd = Math.hypot(x - cx, z - cz);
                if (dd > r) continue;
                int hh = (int) Math.round((r - dd) * 0.7 + hash(x, z) * 1.2);
                for (int y = 1; y <= hh; y++) sink.set(x - ox, y0 + y, z - oz, hash(x + y, z - y) < 0.2 ? Material.COAL_BLOCK : m);
            }
    }

    private void layout(MapData.Monument m) {
        int cx = m.x(), cz = m.z();
        if (m.type().equals("cave")) { kind = "cave"; cave(cx, cz); return; }
        switch (m.id()) {
            case "outpost" -> { kind = "outpost"; outpost(cx, cz); }
            case "mines" -> { kind = "mine"; mines(cx, cz); }
            case "snowcity" -> village(cx, cz, 4, 4, 58, 12, 20, 6, 11, Material.SNOW_BLOCK,
                    new Material[]{Material.WHITE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.RED_CONCRETE, Material.SPRUCE_PLANKS}, 220);
            case "desert" -> village(cx, cz, 6, 5, 40, 10, 16, 5, 8, Material.SMOOTH_SANDSTONE,
                    new Material[]{Material.SANDSTONE, Material.CUT_SANDSTONE, Material.SMOOTH_SANDSTONE}, 250);
            case "jungle" -> village(cx, cz, 5, 5, 50, 10, 18, 6, 14, Material.MOSS_BLOCK,
                    new Material[]{Material.MOSSY_STONE_BRICKS, Material.MOSSY_COBBLESTONE, Material.STONE_BRICKS}, 240);
            case "city" -> { kind = "city"; city(cx, cz); }
            case "military" -> { kind = "military"; military(cx, cz); }
            case "airfield" -> { kind = "military"; airfield(cx, cz); }
            case "refinery" -> { kind = "city"; refinery(cx, cz); }
            case "temple" -> { kind = "temple"; temple(cx, cz); }
            case "oasis" -> oasis(cx, cz);
            case "harbor" -> { kind = "city"; harbor(cx, cz); }
            case "light" -> lighthouse(cx, cz);
            case "research" -> { kind = "research"; research(cx, cz); }
            case "gas" -> gas(cx, cz);
            case "radio" -> radio(cx, cz);
            case "ranch" -> ranch(cx, cz);
            case "junkyard" -> junkyard(cx, cz);
            case "trainyard" -> trainyard(cx, cz);
            case "fishing" -> village(cx, cz, 3, 2, 22, 7, 10, 4, 5, Material.OAK_PLANKS,
                    new Material[]{Material.SPRUCE_PLANKS, Material.OAK_PLANKS, Material.DARK_OAK_PLANKS}, 60);
            case "volcano" -> { }
            default -> village(cx, cz, 3, 3, 28, 8, 12, 5, 7, Material.STONE_BRICKS,
                    new Material[]{Material.STONE_BRICKS, Material.COBBLESTONE}, Math.max(30, m.r() - 20));
        }
        switch (m.id()) {
            case "junkyard", "trainyard" -> crates(cx, cz, 14, 50);
            case "gas", "radio", "ranch", "harbor", "refinery" -> crates(cx, cz, 8, 35);
            case "military", "airfield" -> crates(cx, cz, 10, 45);
            default -> { }
        }
    }

    private void village(int cx, int cz, int nx, int nz, int sp, int wmin, int wmax, int hmin, int hmax, Material roof, Material[] walls, int maxR) {
        for (int i = 0; i < nx - 1; i++) { int x = cx + (int) ((i - (nx - 1) / 2.0 + 0.5) * sp); road(x - 1, cz - maxR, x + 1, cz + maxR, cx, cz, maxR); }
        for (int k = 0; k < nz - 1; k++) { int z = cz + (int) ((k - (nz - 1) / 2.0 + 0.5) * sp); road(cx - maxR, z - 1, cx + maxR, z + 1, cx, cz, maxR); }
        for (int i = 0; i < nx; i++) for (int k = 0; k < nz; k++) {
            int x = cx + (int) ((i - (nx - 1) / 2.0) * sp) + j(sp / 6), z = cz + (int) ((k - (nz - 1) / 2.0) * sp) + j(sp / 6);
            int w = wmin + rnd.nextInt(wmax - wmin + 1), d = wmin + rnd.nextInt(wmax - wmin + 1), h = hmin + rnd.nextInt(hmax - hmin + 1);
            Material wall = walls[rnd.nextInt(walls.length)];
            int door = rnd.nextInt(4);
            int tx = x + (rnd.nextBoolean() ? 1 : -1) * (wmax / 2 + 5), tz = z + (rnd.nextBoolean() ? 1 : -1) * (wmax / 2 + 5);
            boolean hasTree = rnd.nextInt(2) == 0;
            int th = 4 + rnd.nextInt(3);
            if (Math.hypot(x - cx, z - cz) > maxR) continue;
            building(x, z, w, d, h, wall, roof, Material.SPRUCE_PLANKS, door, true);
            if (w >= 9 && d >= 8 && h <= 9 && rnd.nextInt(100) < 45) wing(x, z, w, d, h, wall, roof, Material.SPRUCE_PLANKS, door);
            if (hasTree && Math.hypot(tx - cx, tz - cz) < maxR - 6) tree(tx, tz, th);
        }
        int wx = nx % 2 == 0 ? cx : cx + sp / 2, wz = nz % 2 == 0 ? cz : cz + sp / 2;
        if (nx >= 3 && Math.hypot(wx - cx, wz - cz) <= maxR) {
            well(wx, wz);
            stall(wx + 6, wz - 3, Material.RED_WOOL);
            stall(wx - 12, wz - 3, Material.BLUE_WOOL);
        }
        for (int i = 0; i < nx - 1; i++) for (int k = 0; k < nz - 1; k++) {
            int x = cx + (int) ((i - (nx - 1) / 2.0 + 0.5) * sp), z = cz + (int) ((k - (nz - 1) / 2.0 + 0.5) * sp);
            if (Math.hypot(x - cx, z - cz) < maxR - 10) { post(x + 2, z + 2, 3); post(x - 2, z - 2, 3); }
        }
    }

    private void city(int cx, int cz) {
        for (int i = -3; i < 3; i++) { int x = cx + i * 58 + 29; road(x - 2, cz - 250, x + 2, cz + 250, cx, cz, 250); }
        for (int k = -3; k < 3; k++) { int z = cz + k * 58 + 29; road(cx - 250, z - 2, cx + 250, z + 2, cx, cz, 250); }
        for (int i = -3; i <= 3; i++) for (int k = -3; k <= 3; k++) {
            int x = cx + i * 58 + j(8), z = cz + k * 58 + j(8);
            int w = 18 + rnd.nextInt(10), d = 18 + rnd.nextInt(10), h = 14 + rnd.nextInt(60);
            Material wall = pick(Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.STONE_BRICKS, Material.WHITE_CONCRETE, Material.CYAN_TERRACOTTA);
            int door = rnd.nextInt(4), dmg = rnd.nextInt(4);
            if (Math.hypot(x - cx, z - cz) > 245) continue;
            building(x, z, w, d, h, wall, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, door, true);
            if (dmg == 0) {
                int x1 = x - w / 2;
                box(x1 + 3, y0 + h - 12, z + d / 2 - 1, x1 + 10, y0 + h - 3, z + d / 2 + 1, AIR);
            }
            if (dmg == 1) box(x + w / 2 - 2, y0 + h - 8, z - d / 2, x + w / 2 + 1, y0 + h - 1, z - d / 2 + 4, AIR);
        }
        for (int i = 0; i < 30; i++) { int x = cx + j(240), z = cz + j(240); post(x, z, 3); }
    }

    private void outpost(int cx, int cz) {
        blob(cx, cz, 76, Material.COBBLESTONE, Material.COARSE_DIRT);
        for (int i = 0; i < 70; i++) { int x = cx + j(74), z = cz + j(74); p(x, y0, z, Material.STONE_BRICKS); p(x + 1, y0, z, Material.MOSSY_COBBLESTONE); }
        road(cx - 76, cz - 3, cx + 76, cz + 3, cx, cz, 76);
        road(cx - 3, cz - 76, cx + 3, cz + 76, cx, cz, 76);
        ring(cx, cz, 78, 7, Material.STONE_BRICKS, 12);
        building(cx, cz, 28, 20, 9, Material.ORANGE_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx - 42, cz - 28, 22, 14, 6, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 42, cz - 28, 22, 14, 6, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx - 38, cz + 36, 12, 12, 5, Material.BLUE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 0, true);
        building(cx + 38, cz + 36, 12, 12, 5, Material.RED_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 0, true);
        tower(cx - 56, cz - 54, 4, 22, Material.STONE_BRICKS, Material.GRAY_CONCRETE);
        tower(cx + 56, cz + 54, 4, 22, Material.STONE_BRICKS, Material.GRAY_CONCRETE);
        tower(cx + 56, cz - 54, 4, 22, Material.STONE_BRICKS, Material.GRAY_CONCRETE);
        tower(cx - 56, cz + 54, 4, 22, Material.STONE_BRICKS, Material.GRAY_CONCRETE);
        well(cx - 20, cz + 34);
        stall(cx + 14, cz + 30, Material.ORANGE_WOOL);
        stall(cx + 24, cz + 30, Material.WHITE_WOOL);
        stall(cx - 8, cz - 34, Material.RED_WOOL);
        for (int i = 0; i < 8; i++) { int x = cx + j(60), z = cz + j(60); if (Math.hypot(x - cx, z - cz) > 20) { box(x, y0 + 1, z, x + 1, y0 + 1, z, Material.HAY_BLOCK); p(x, y0 + 2, z, Material.HAY_BLOCK); } }
        for (int i = -1; i <= 1; i += 2) { box(cx + i * 16, y0 + 1, cz + 20, cx + i * 16, y0 + 12, cz + 20, Material.SPRUCE_FENCE); box(cx + i * 16 + 1, y0 + 10, cz + 20, cx + i * 16 + 3, y0 + 12, cz + 20, i > 0 ? Material.RED_WOOL : Material.BLUE_WOOL); }
        p(cx, y0 + 1, cz + 30, Material.CAMPFIRE);
        for (int a = -2; a <= 2; a += 4) p(cx + a, y0 + 1, cz + 30, Material.HAY_BLOCK);
        for (int i = 0; i < 12; i++) { int x = cx + (int) (Math.cos(i * 0.52) * 74), z = cz + (int) (Math.sin(i * 0.52) * 74); post(x, z, 3); }
    }

    private void mines(int cx, int cz) {
        blob(cx, cz, 90, Material.COARSE_DIRT, Material.PODZOL);
        for (int i = 0; i < 200; i++) { int x = cx + j(88), z = cz + j(88); p(x, y0, z, i % 3 == 0 ? Material.GRAVEL : Material.COBBLESTONE); }
        building(cx - 46, cz - 20, 22, 14, 6, Material.SPRUCE_PLANKS, Material.DARK_OAK_PLANKS, Material.SPRUCE_PLANKS, 3, true);
        building(cx + 44, cz - 24, 20, 14, 6, Material.STONE_BRICKS, Material.DARK_OAK_PLANKS, Material.COBBLESTONE, 2, true);
        building(cx - 40, cz + 34, 16, 12, 5, Material.SPRUCE_PLANKS, Material.DARK_OAK_PLANKS, Material.SPRUCE_PLANKS, 0, true);
        building(cx + 40, cz + 40, 16, 10, 5, Material.COBBLESTONE, Material.DARK_OAK_PLANKS, Material.COBBLESTONE, 0, true);
        for (int dy = 1; dy <= 9; dy++) { int xx = cx + 26, zz = cz - 4; box(xx - 4, y0 + dy, zz - 4, xx - 4, y0 + dy, zz - 4, Material.OAK_LOG); box(xx + 4, y0 + dy, zz - 4, xx + 4, y0 + dy, zz - 4, Material.OAK_LOG); box(xx - 4, y0 + dy, zz + 4, xx - 4, y0 + dy, zz + 4, Material.OAK_LOG); box(xx + 4, y0 + dy, zz + 4, xx + 4, y0 + dy, zz + 4, Material.OAK_LOG); }
        { int xx = cx + 26, zz = cz - 4;
          box(xx - 4, y0 + 5, zz - 4, xx + 4, y0 + 5, zz - 4, Material.DARK_OAK_PLANKS); box(xx - 4, y0 + 5, zz + 4, xx + 4, y0 + 5, zz + 4, Material.DARK_OAK_PLANKS);
          box(xx - 4, y0 + 9, zz - 4, xx + 4, y0 + 9, zz - 4, Material.DARK_OAK_PLANKS); box(xx - 4, y0 + 9, zz + 4, xx + 4, y0 + 9, zz + 4, Material.DARK_OAK_PLANKS);
          box(xx - 4, y0 + 10, zz - 4, xx + 4, y0 + 10, zz + 4, Material.DARK_OAK_SLAB);
          cyl(xx, zz, 2, y0 + 11, y0 + 11, Material.IRON_BARS); box(xx, y0 + 12, zz, xx, y0 + 13, zz, Material.IRON_BLOCK);
          box(xx - 2, y0 + 1, zz - 2, xx + 2, y0 + 1, zz + 2, Material.COBBLESTONE); box(xx - 1, y0 + 1, zz - 1, xx + 1, y0 + 1, zz + 1, AIR); }
        heap(cx - 12, cz - 50, 7, Material.IRON_ORE);
        heap(cx + 10, cz - 56, 6, Material.COAL_ORE);
        heap(cx + 28, cz + 22, 6, Material.RAW_COPPER_BLOCK);
        for (int i = -30; i <= 30; i++) rail(cx + i, y0 + 1, cz + 12, true);
        for (int i = -10; i <= 12; i++) rail(cx - 30, y0 + 1, cz + 12 + i, false);
        frame(cx, y0, cz + 22, true, 7);
        box(cx - 3, y0 + 1, cz + 22, cx + 3, y0 + 4, cz + 22, AIR);
        ramp(cx, cz + 20, -1, 34, 5);
        int ex = cx, ez = cz + 20 - 34, fy = y0 - 33;
        box(ex - 20, fy + 1, ez - 20, ex + 20, fy + 9, ez + 20, AIR);
        box(ex - 20, fy, ez - 20, ex + 20, fy, ez + 20, Material.COBBLESTONE);
        for (int a = -12; a <= 12; a += 12) for (int b = -12; b <= 12; b += 12)
            if (a != 0 || b != 0) { box(ex + a, fy + 1, ez + b, ex + a, fy + 9, ez + b, Material.OAK_LOG); box(ex + a - 1, fy + 9, ez + b - 1, ex + a + 1, fy + 9, ez + b + 1, Material.DARK_OAK_PLANKS); lantern(ex + a, fy + 8, ez + b + 1, true); }
        box(ex - 8, fy, ez + 8, ex + 8, fy, ez + 18, Material.WATER);
        box(ex - 8, fy - 1, ez + 8, ex + 8, fy - 1, ez + 18, Material.STONE);
        box(ex + 10, fy, ez - 18, ex + 18, fy, ez - 10, Material.LAVA);
        box(ex + 10, fy - 1, ez - 18, ex + 18, fy - 1, ez - 10, Material.STONE);
        chest(ex, fy + 1, ez, BlockFace.SOUTH, "mine");
        chest(ex - 15, fy + 1, ez - 15, BlockFace.EAST, "mine");
        p(ex, fy + 1, ez + 2, Material.ANVIL);
        p(ex + 2, fy + 1, ez, Material.CRAFTING_TABLE);
        ores(ex, ez, fy, 20, 20, 80);
        tunnel(ex - 20, fy, ez, -1, 0, 60, 3);
        tunnel(ex + 20, fy, ez, 1, 0, 60, 3);
        tunnel(ex, fy, ez - 20, 0, -1, 60, 3);
        box(ex - 82, fy + 1, ez - 6, ex - 70, fy + 6, ez + 6, AIR);
        box(ex - 82, fy, ez - 6, ex - 70, fy, ez + 6, Material.COBBLESTONE);
        chest(ex - 80, fy + 1, ez - 5, BlockFace.SOUTH, "mine");
        chest(ex - 72, fy + 1, ez + 5, BlockFace.NORTH, "mine");
        ores(ex - 76, ez, fy, 6, 6, 20);
        box(ex + 70, fy + 1, ez - 6, ex + 82, fy + 6, ez + 6, AIR);
        box(ex + 70, fy, ez - 6, ex + 82, fy, ez + 6, Material.COBBLESTONE);
        chest(ex + 80, fy + 1, ez + 5, BlockFace.NORTH, "mine");
        ores(ex + 76, ez, fy, 6, 6, 20);
        box(ex - 6, fy + 1, ez - 82, ex + 6, fy + 6, ez - 70, AIR);
        box(ex - 6, fy, ez - 82, ex + 6, fy, ez - 70, Material.COBBLESTONE);
        chest(ex, fy + 1, ez - 80, BlockFace.SOUTH, "mine");
        ores(ex, ez - 76, fy, 6, 6, 20);
    }

    private void cave(int cx, int cz) {
        box(cx - 4, y0 + 1, cz - 3, cx + 4, y0 + 7, cz + 3, Material.COBBLESTONE);
        box(cx - 3, y0 + 1, cz - 2, cx + 3, y0 + 5, cz + 4, AIR);
        for (int a = -4; a <= 4; a += 8) box(cx + a, y0 + 1, cz - 3, cx + a, y0 + 6, cz - 3, Material.MOSSY_STONE_BRICKS);
        box(cx - 4, y0 + 6, cz - 3, cx + 4, y0 + 6, cz - 3, Material.MOSSY_STONE_BRICKS);
        box(cx - 6, y0 + 1, cz - 5, cx + 6, y0 + 3, cz - 4, Material.MOSSY_COBBLESTONE);
        box(cx - 2, y0 + 1, cz - 5, cx + 2, y0 + 3, cz - 4, AIR);
        ramp(cx, cz, 1, 26, 5);
        int ez = cz + 26, fy = y0 - 25;
        box(cx - 12, fy + 1, ez, cx + 12, fy + 8, ez + 26, AIR);
        box(cx - 12, fy, ez, cx + 12, fy, ez + 26, Material.COBBLESTONE);
        box(cx - 9, fy, ez + 12, cx + 4, fy, ez + 20, Material.WATER);
        box(cx - 9, fy - 1, ez + 12, cx + 4, fy - 1, ez + 20, Material.STONE);
        for (int i = 0; i < 26; i++) { int sx = cx - 11 + rnd.nextInt(23), sz = ez + 1 + rnd.nextInt(25), sl = 1 + rnd.nextInt(4); box(sx, fy + 8 - sl, sz, sx, fy + 8, sz, Material.DRIPSTONE_BLOCK); }
        for (int i = 0; i < 18; i++) { int sx = cx - 11 + rnd.nextInt(23), sz = ez + 1 + rnd.nextInt(25); p(sx, fy + 1, sz, Material.MOSS_CARPET); p(sx, fy + 2, sz, rnd.nextInt(3) == 0 ? Material.COBWEB : AIR); }
        lantern(cx, fy + 7, ez + 6, true);
        lantern(cx + 8, fy + 7, ez + 22, true);
        lantern(cx - 9, fy + 7, ez + 4, true);
        chest(cx + 8, fy + 1, ez + 24, BlockFace.NORTH, "cave");
        chest(cx - 10, fy + 1, ez + 24, BlockFace.NORTH, "cave");
        ores(cx, ez + 13, fy, 12, 13, 36);
        tunnel(cx, fy, ez + 26, 0, 1, 24, 3);
        box(cx - 6, fy + 1, ez + 50, cx + 6, fy + 6, ez + 62, AIR);
        box(cx - 6, fy, ez + 50, cx + 6, fy, ez + 62, Material.COBBLESTONE);
        chest(cx, fy + 1, ez + 61, BlockFace.NORTH, "cave");
        box(cx - 1, fy + 1, ez + 56, cx + 1, fy + 1, ez + 56, Material.GOLD_BLOCK);
        lantern(cx, fy + 6, ez + 56, true);
    }

    private void military(int cx, int cz) {
        blob(cx, cz, 86, Material.STONE_BRICKS, Material.COARSE_DIRT);
        ring(cx, cz, 88, 4, Material.IRON_BARS, 12);
        ring(cx, cz, 90, 3, Material.COBBLESTONE, 12);
        road(cx - 88, cz - 3, cx + 88, cz + 3, cx, cz, 88);
        road(cx - 3, cz - 88, cx + 3, cz + 88, cx, cz, 88);
        building(cx - 30, cz - 20, 26, 18, 7, Material.GREEN_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 30, cz - 20, 26, 18, 7, Material.GREEN_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx - 30, cz + 28, 20, 14, 6, Material.GREEN_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 0, true);
        building(cx + 30, cz + 28, 20, 14, 6, Material.GREEN_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 0, true);
        tower(cx - 70, cz - 50, 4, 20, Material.GRAY_CONCRETE, Material.GREEN_CONCRETE);
        tower(cx + 70, cz + 50, 4, 20, Material.GRAY_CONCRETE, Material.GREEN_CONCRETE);
        tower(cx + 70, cz - 50, 4, 20, Material.GRAY_CONCRETE, Material.GREEN_CONCRETE);
        tower(cx - 70, cz + 50, 4, 20, Material.GRAY_CONCRETE, Material.GREEN_CONCRETE);
        for (int i = 0; i < 6; i++) box(cx - 12 + i * 5, y0 + 1, cz - 2, cx - 10 + i * 5, y0 + 2, cz - 1, Material.SMOOTH_SANDSTONE);
        for (int i = 0; i < 4; i++) { box(cx - 50 + i * 4, y0 + 1, cz + 60, cx - 48 + i * 4, y0 + 2, cz + 62, Material.GREEN_CONCRETE); box(cx - 50 + i * 4, y0 + 3, cz + 60, cx - 48 + i * 4, y0 + 3, cz + 62, Material.GRAY_CONCRETE); }
        box(cx + 50, y0 + 1, cz + 60, cx + 64, y0 + 3, cz + 66, Material.GREEN_CONCRETE);
        box(cx + 52, y0 + 4, cz + 62, cx + 60, y0 + 5, cz + 64, Material.GRAY_CONCRETE);
        p(cx + 62, y0 + 6, cz + 63, Material.IRON_BARS);
        box(cx + 62, y0 + 5, cz + 63, cx + 70, y0 + 5, cz + 63, Material.IRON_BARS);
    }

    private void airfield(int cx, int cz) {
        box(cx - 190, y0, cz - 13, cx + 190, y0, cz + 13, Material.BLACK_CONCRETE);
        for (int x = cx - 180; x <= cx + 180; x += 12) box(x, y0, cz, x + 5, y0, cz, Material.WHITE_CONCRETE);
        box(cx - 190, y0, cz - 13, cx + 190, y0, cz - 13, Material.WHITE_CONCRETE);
        box(cx - 190, y0, cz + 13, cx + 190, y0, cz + 13, Material.WHITE_CONCRETE);
        box(cx - 120, y0, cz - 50, cx + 120, y0, cz - 14, Material.GRAY_CONCRETE);
        for (int x = cx - 180; x <= cx + 180; x += 20) post(x, cz + 16, 4);
        building(cx - 80, cz - 55, 44, 22, 10, Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 10, cz - 60, 44, 32, 16, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 80, cz - 60, 44, 32, 16, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        tower(cx - 120, cz - 50, 5, 28, Material.WHITE_CONCRETE, Material.GLASS);
    }

    private void refinery(int cx, int cz) {
        for (int i = 0; i < 3; i++) for (int k = 0; k < 2; k++) {
            int x = cx - 34 + i * 34, z = cz - 30 + k * 34;
            cyl(x, z, 12, y0 + 1, y0 + 14, Material.ORANGE_TERRACOTTA);
            cyl(x, z, 12, y0 + 15, y0 + 15, Material.IRON_BLOCK);
            cyl(x, z, 13, y0 + 1, y0 + 1, Material.GRAY_CONCRETE);
            for (int y = 2; y <= 14; y += 4) cyl(x, z, 13, y0 + y, y0 + y, Material.IRON_BLOCK);
            for (int y = 1; y <= 14; y++) p(x + 13, y0 + y, z, Material.LADDER);
        }
        for (int x = cx - 46; x <= cx + 46; x++) { p(x, y0 + 8, cz + 2, Material.IRON_BARS); p(x, y0 + 9, cz + 2, Material.GRAY_CONCRETE); }
        tower(cx + 60, cz, 5, 46, Material.IRON_BLOCK, Material.GRAY_CONCRETE);
        building(cx - 20, cz + 40, 32, 18, 9, Material.GRAY_CONCRETE, Material.ORANGE_CONCRETE, Material.SMOOTH_STONE, 0, true);
        for (int i = 0; i < 6; i++) box(cx - 60 + i * 6, y0 + 1, cz + 62, cx - 58 + i * 6, y0 + 3, cz + 66, Material.BLACK_CONCRETE);
    }

    private void temple(int cx, int cz) {
        int half = 34;
        for (int i = 0; i <= half; i++) box(cx - half + i, y0 + i, cz - half + i, cx + half - i, y0 + i, cz + half - i, i % 6 == 5 ? Material.CHISELED_SANDSTONE : (i % 3 == 0 ? Material.CUT_SANDSTONE : Material.SANDSTONE));
        for (int i = 0; i <= 28; i++) stair(cx, y0 + i + 1, cz + half - i + 1, Material.SANDSTONE_STAIRS, BlockFace.NORTH, false);
        box(cx - 10, y0 + 1, cz - 10, cx + 10, y0 + 9, cz + 10, AIR);
        box(cx - 2, y0 + 1, cz + 10, cx + 2, y0 + 4, cz + half, AIR);
        p(cx, y0 + 8, cz, Material.GLOWSTONE);
        chest(cx, y0 + 1, cz, BlockFace.SOUTH, "temple");
        for (int a = -6; a <= 6; a += 12) for (int b = -6; b <= 6; b += 12) { box(cx + a, y0 + 1, cz + b, cx + a, y0 + 8, cz + b, Material.CHISELED_SANDSTONE); chest(cx + a, y0 + 1, cz + b + (b > 0 ? -1 : 1), BlockFace.SOUTH, "temple"); }
        box(cx - 1, y0 + 1, cz + 7, cx + 1, y0 + 1, cz + 7, Material.STONE_PRESSURE_PLATE);
        box(cx - 1, y0, cz + 7, cx + 1, y0, cz + 7, Material.TNT);
        for (int s = -1; s <= 1; s += 2) { box(cx + s * 12, y0 + 1, cz + 38, cx + s * 12, y0 + 7, cz + 38, Material.CHISELED_SANDSTONE); box(cx + s * 12, y0 + 8, cz + 38, cx + s * 12, y0 + 8, cz + 38, Material.CUT_SANDSTONE); }
        for (int s = 0; s < 4; s++) { int px = cx + (s % 2 == 0 ? -1 : 1) * 40, pz = cz + (s < 2 ? -1 : 1) * 40; box(px, y0 + 1, pz, px, y0 + 6, pz, Material.CHISELED_SANDSTONE); lantern(px, y0 + 7, pz, false); }
    }

    private void tent(int x, int z, Material c1, Material c2, boolean alongX) {
        for (int u = -5; u <= 5; u++) {
            for (int i = 0; i < 4; i++) {
                Material mm = Math.floorMod(u + i, 2) == 0 ? c1 : c2;
                for (int v = Math.max(0, 2 - i); v <= 3 - i; v++) {
                    for (int sgn = -1; sgn <= 1; sgn += 2) {
                        if (v == 0 && sgn > 0) continue;
                        int vv = v * sgn;
                        if (alongX) p(x + u, y0 + i + 1, z + vv, mm); else p(x + vv, y0 + i + 1, z + u, mm);
                    }
                }
            }
            if (alongX) { p(x + u, y0, z, Material.SMOOTH_SANDSTONE); } else p(x, y0, z + u, Material.SMOOTH_SANDSTONE);
        }
        for (int i = 0; i < 4; i++) for (int v = -(3 - i); v <= 3 - i; v++) { if (alongX) p(x + 5, y0 + i + 1, z + v, c1); else p(x + v, y0 + i + 1, z + 5, c1); }
        for (int u = -3; u <= 3; u++) for (int v = -1; v <= 1; v++) { Material cp = (u + v) % 2 == 0 ? Material.RED_CARPET : Material.ORANGE_CARPET; if (alongX) p(x + u, y0 + 1, z + v, cp); else p(x + v, y0 + 1, z + u, cp); }
        if (alongX) { chest(x + 4, y0 + 1, z, BlockFace.WEST, "house"); lantern(x, y0 + 4, z, true); } else { chest(x, y0 + 1, z + 4, BlockFace.NORTH, "house"); lantern(x, y0 + 4, z, true); }
    }

    private void oasis(int cx, int cz) {
        cyl(cx, cz, 15, y0 - 1, y0 - 1, Material.SAND);
        cyl(cx, cz, 14, y0, y0, Material.SAND);
        cyl(cx, cz, 12, y0, y0, Material.WATER);
        cyl(cx, cz, 12, y0 - 1, y0 - 1, Material.CLAY);
        for (int i = 0; i < 12; i++) { double a = i * Math.PI / 6; int x = cx + (int) (Math.cos(a) * 13.5), z = cz + (int) (Math.sin(a) * 13.5); if (i % 2 == 0) box(x, y0 + 1, z, x, y0 + 2 + rnd.nextInt(2), z, Material.SUGAR_CANE); }
        for (int i = 0; i < 10; i++) { double a = i * Math.PI / 5; palm(cx + (int) (Math.cos(a) * 19) + j(2), cz + (int) (Math.sin(a) * 19) + j(2)); }
        for (int i = 0; i < 5; i++) {
            double a = i * Math.PI * 2 / 5 + 0.3;
            int x = cx + (int) (Math.cos(a) * 40), z = cz + (int) (Math.sin(a) * 40);
            Material c1 = pick(Material.RED_WOOL, Material.ORANGE_WOOL, Material.YELLOW_WOOL, Material.BLUE_WOOL), c2 = Material.WHITE_WOOL;
            tent(x, z, c1, c2, i % 2 == 0);
        }
        box(cx - 1, y0 + 1, cz + 30, cx + 1, y0 + 1, cz + 30, Material.COBBLESTONE);
        p(cx, y0 + 2, cz + 30, Material.CAMPFIRE);
        for (int i = 0; i < 20; i++) { int x = cx + j(55), z = cz + j(55); p(x, y0 + 1, z, Material.DEAD_BUSH); }
    }

    private void harbor(int cx, int cz) {
        road(cx - 90, cz - 24, cx + 90, cz - 20, cx, cz, 120);
        building(cx - 40, cz - 50, 40, 22, 10, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 20, cz - 50, 40, 22, 10, Material.BLUE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        for (int row = 0; row < 3; row++) for (int c = 0; c < 6; c++)
            container(cx - 60 + c * 16, cz + 10 + row * 12, true, 1 + rnd.nextInt(3));
        for (int a = -1; a <= 1; a += 2) for (int b = 0; b <= 1; b++) box(cx + 70 + a * 6, y0 + 1, cz - 10 + b * 20, cx + 70 + a * 6, y0 + 30, cz - 10 + b * 20, Material.IRON_BLOCK);
        box(cx + 64, y0 + 30, cz - 10, cx + 76, y0 + 30, cz + 10, Material.ORANGE_CONCRETE);
        box(cx + 70, y0 + 28, cz + 10, cx + 70, y0 + 29, cz + 30, Material.IRON_BARS);
        for (int x = cx - 90; x <= cx + 90; x += 15) post(x, cz + 4, 4);
    }

    private void lighthouse(int cx, int cz) {
        for (int y = 1; y <= 40; y++) cyl(cx, cz, 5 - (y > 28 ? 1 : 0), y0 + y, y0 + y, (y / 5) % 2 == 0 ? Material.WHITE_CONCRETE : Material.RED_CONCRETE);
        cyl(cx, cz, 5, y0, y0, Material.STONE_BRICKS);
        for (int y = 1; y <= 39; y++) cyl(cx, cz, 2, y0 + y, y0 + y, AIR);
        for (int y = 1; y <= 39; y++) face(cx, y0 + y, cz + 2, Material.LADDER, BlockFace.NORTH);
        cyl(cx, cz, 5, y0 + 41, y0 + 41, Material.SMOOTH_STONE);
        cyl(cx, cz, 4, y0 + 42, y0 + 45, Material.GLASS);
        cyl(cx, cz, 1, y0 + 42, y0 + 44, Material.SEA_LANTERN);
        cyl(cx, cz, 5, y0 + 46, y0 + 46, Material.RED_CONCRETE);
        cyl(cx, cz, 3, y0 + 47, y0 + 47, Material.RED_CONCRETE);
        cyl(cx, cz, 1, y0 + 48, y0 + 49, Material.RED_CONCRETE);
        box(cx, y0 + 1, cz + 4, cx + 1, y0 + 3, cz + 5, AIR);
        building(cx + 14, cz, 10, 10, 5, Material.WHITE_CONCRETE, Material.RED_CONCRETE, Material.SPRUCE_PLANKS, 3, true);
    }

    private void research(int cx, int cz) {
        road(cx - 60, cz - 2, cx + 60, cz + 2, cx, cz, 70);
        building(cx - 25, cz, 24, 16, 7, Material.WHITE_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 18, cz - 8, 20, 14, 6, Material.LIGHT_BLUE_CONCRETE, Material.WHITE_CONCRETE, Material.SMOOTH_STONE, 1, true);
        building(cx + 6, cz + 26, 12, 12, 5, Material.ORANGE_CONCRETE, Material.WHITE_CONCRETE, Material.SMOOTH_STONE, 0, true);
        box(cx - 3, y0 + 1, cz - 30, cx - 3, y0 + 40, cz - 30, Material.IRON_BARS);
        cyl(cx + 40, cz + 20, 8, y0 + 1, y0 + 8, Material.GLASS);
        cyl(cx + 40, cz + 20, 7, y0 + 1, y0 + 7, AIR);
        cyl(cx + 40, cz + 20, 8, y0 + 9, y0 + 9, Material.WHITE_CONCRETE);
        chest(cx + 40, y0 + 1, cz + 20, BlockFace.NORTH, "research");
    }

    private void gas(int cx, int cz) {
        box(cx - 6, y0, cz - 12, cx + 20, y0, cz + 12, Material.GRAY_CONCRETE);
        building(cx - 18, cz, 16, 12, 5, Material.WHITE_CONCRETE, Material.RED_CONCRETE, Material.SMOOTH_STONE, 3, true);
        box(cx - 2, y0 + 5, cz - 8, cx + 16, y0 + 5, cz + 8, Material.RED_CONCRETE);
        box(cx - 2, y0 + 6, cz - 8, cx + 16, y0 + 6, cz - 8, Material.WHITE_CONCRETE);
        for (int a = 0; a <= 14; a += 14) for (int b = -7; b <= 7; b += 14) box(cx + a, y0 + 1, cz + b, cx + a, y0 + 4, cz + b, Material.IRON_BLOCK);
        box(cx + 4, y0 + 1, cz - 1, cx + 4, y0 + 2, cz - 1, Material.IRON_BLOCK);
        box(cx + 10, y0 + 1, cz + 1, cx + 10, y0 + 2, cz + 1, Material.IRON_BLOCK);
        box(cx + 30, y0 + 1, cz - 14, cx + 30, y0 + 12, cz - 14, Material.IRON_BARS);
        box(cx + 26, y0 + 12, cz - 14, cx + 34, y0 + 14, cz - 14, Material.RED_CONCRETE);
    }

    private void radio(int cx, int cz) {
        for (int a = -2; a <= 2; a += 4) for (int b = -2; b <= 2; b += 4) box(cx + a, y0 + 1, cz + b, cx + a, y0 + 50, cz + b, Material.IRON_BARS);
        for (int y = 6; y <= 50; y += 8) box(cx - 2, y0 + y, cz - 2, cx + 2, y0 + y, cz + 2, Material.IRON_BLOCK);
        for (int y = 1; y <= 50; y++) face(cx, y0 + y, cz, Material.LADDER, BlockFace.NORTH);
        box(cx, y0 + 51, cz, cx, y0 + 62, cz, Material.IRON_BARS);
        p(cx, y0 + 63, cz, Material.SEA_LANTERN);
        building(cx + 14, cz + 6, 10, 8, 4, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 3, true);
        for (int i = 0; i < 4; i++) box(cx - 12 + i * 3, y0 + 1, cz + 14, cx - 11 + i * 3, y0 + 2, cz + 15, Material.SMOOTH_STONE);
    }

    private void ranch(int cx, int cz) {
        building(cx - 20, cz, 24, 16, 8, Material.RED_CONCRETE, Material.OAK_PLANKS, Material.SPRUCE_PLANKS, 1, true);
        for (int x = cx + 4; x <= cx + 60; x++) { p(x, y0 + 1, cz - 20, Material.OAK_FENCE); p(x, y0 + 1, cz + 20, Material.OAK_FENCE); }
        for (int z = cz - 20; z <= cz + 20; z++) { p(cx + 4, y0 + 1, z, Material.OAK_FENCE); p(cx + 60, y0 + 1, z, Material.OAK_FENCE); }
        for (int i = 0; i < 6; i++) box(cx + 10 + i * 6, y0 + 1, cz + 8, cx + 11 + i * 6, y0 + 2, cz + 9, Material.HAY_BLOCK);
        building(cx + 20, cz - 40, 14, 12, 7, Material.RED_CONCRETE, Material.OAK_PLANKS, Material.HAY_BLOCK, 1, false);
        for (int x = cx + 6; x <= cx + 58; x += 2) for (int z = cz - 18; z <= cz - 6; z += 4) p(x, y0, z, Material.COARSE_DIRT);
        box(cx - 6, y0 + 1, cz + 20, cx - 4, y0 + 8, cz + 22, Material.IRON_BLOCK);
        cyl(cx - 5, cz + 21, 3, y0 + 9, y0 + 10, Material.IRON_BLOCK);
    }

    private void junkyard(int cx, int cz) {
        for (int i = 0; i < 14; i++) {
            int x = cx + j(50), z = cz + j(50), w = 4 + rnd.nextInt(5), l = 6 + rnd.nextInt(6), h = 1 + rnd.nextInt(4);
            Material mat = pick(Material.IRON_BLOCK, Material.COBBLESTONE, Material.RED_TERRACOTTA, Material.GRAY_CONCRETE, Material.ORANGE_TERRACOTTA);
            box(x, y0 + 1, z, x + w, y0 + h, z + l, mat);
            box(x + 1, y0 + h + 1, z + 1, x + w - 1, y0 + h + 1, z + l - 1, pick(Material.IRON_BARS, AIR));
        }
        for (int i = 0; i < 10; i++) { int x = cx + j(55), z = cz + j(55); box(x, y0 + 1, z, x + 3, y0 + 1, z + 1, Material.BLACK_CONCRETE); box(x + 1, y0 + 2, z, x + 2, y0 + 2, z + 1, Material.RED_CONCRETE); }
        building(cx - 30, cz - 30, 14, 10, 5, Material.GRAY_CONCRETE, Material.IRON_BLOCK, Material.COBBLESTONE, 1, true);
    }

    private void trainyard(int cx, int cz) {
        for (int k = -1; k <= 1; k++) for (int x = cx - 60; x <= cx + 60; x++) { p(x, y0, cz + k * 6, Material.GRAVEL); rail(x, y0 + 1, cz + k * 6, true); }
        building(cx - 30, cz - 26, 30, 14, 7, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.SMOOTH_STONE, 1, true);
        box(cx + 10, y0 + 1, cz + 6, cx + 32, y0 + 5, cz + 9, Material.RED_CONCRETE);
        box(cx + 10, y0 + 6, cz + 6, cx + 20, y0 + 7, cz + 9, Material.BLACK_CONCRETE);
        box(cx + 12, y0 + 8, cz + 7, cx + 12, y0 + 11, cz + 7, Material.IRON_BLOCK);
        for (int i = 0; i < 3; i++) box(cx - 20 + i * 14, y0 + 1, cz + 12, cx - 8 + i * 14, y0 + 4, cz + 14, CONTAINER[i]);
        for (int x = cx - 60; x <= cx + 60; x += 20) post(x, cz + 12, 4);
    }
}
