package net.genzraid.map;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.List;
import java.util.Random;

/** Chunk generator that builds the island from the exported map data. Chunks are created on demand. */
public final class MapGenerator extends ChunkGenerator {
    public static final int SEA = 62;
    private final MapData md;
    private final double[] padH;

    public MapGenerator(MapData md) {
        this.md = md;
        padH = new double[md.monuments.size()];
        for (int i = 0; i < padH.length; i++) {
            MapData.Monument m = md.monuments.get(i);
            padH[i] = Math.max(64, Math.round(md.heightAt(m.x(), m.z())));
        }
        MapData.Monument v = md.find("volcano");
        vx = v == null ? 0 : v.x(); vz = v == null ? 0 : v.z(); hasVolcano = v != null;
        volLava = hasVolcano ? (int) Math.floor(surface(vx, vz)) + 7 : 0;
    }

    private final int vx, vz;
    private final boolean hasVolcano;
    private final int volLava;
    private static final double VOL_R = 420, CRATER = 55;

    public int padY(MapData.Monument m) { return (int) padH[md.monuments.indexOf(m)]; }

    static double fbm(double x, double z) {
        return (0.5 * vnoise(x, z) + 0.25 * vnoise(x * 2.03 + 13.1, z * 2.03 - 7.7)
                + 0.125 * vnoise(x * 4.1 - 5.3, z * 4.1 + 9.9) + 0.0625 * vnoise(x * 8.3 + 1.7, z * 8.3 + 3.1)) / 0.9375;
    }

    static double ridged(double x, double z) { return 1.0 - Math.abs(2.0 * fbm(x, z) - 1.0); }

    /** 0 on monument pads, rising to 1 over 150 blocks: keeps the extra mountains away from the buildings. */
    private double calm(int wx, int wz) {
        double c = 1;
        for (MapData.Monument m : md.monuments) {
            if (m.r() <= 0) continue;
            double d = Math.hypot(wx - m.x(), wz - m.z());
            if (d < m.r() + 90) c = Math.min(c, smooth((d - m.r()) / 90.0));
        }
        return c;
    }

    // ---- small deterministic noise helpers
    static double hash(int x, int z) {
        long h = x * 374761393L + z * 668265263L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= (h >>> 16);
        return (h & 0xFFFFFF) / (double) 0xFFFFFF;
    }

    static double vnoise(double x, double z) {
        int xi = (int) Math.floor(x), zi = (int) Math.floor(z);
        double fx = x - xi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = hash(xi, zi), b = hash(xi + 1, zi), c = hash(xi, zi + 1), d = hash(xi + 1, zi + 1);
        double t = a + (b - a) * fx, u = c + (d - c) * fx;
        return t + (u - t) * fz;
    }

    /** Domain warp so the 10-block biome cells get natural edges. */
    static double[] warp(double x, double z) {
        return new double[]{(vnoise(x * 0.045, z * 0.045) - 0.5) * 18, (vnoise(x * 0.045 + 77.7, z * 0.045 - 31.1) - 0.5) * 18};
    }

    /** Terrain height (before flooring) including monument pads. */
    public double surface(int wx, int wz) {
        double base = md.heightAt(wx + 0.5, wz + 0.5);
        double e = base - SEA;
        double hh = base + (vnoise(wx * 0.07, wz * 0.07) - 0.5) * 2.4;
        double cm = calm(wx, wz);
        if (e > 1.0) {
            double k = smooth((e - 1.0) / 9.0) * cm;
            if (k > 0) {
                double hill = fbm(wx * 0.0075, wz * 0.0075) - 0.5, det = fbm(wx * 0.04, wz * 0.04) - 0.5;
                double rid = ridged(wx * 0.013 + 40, wz * 0.013 - 12), rr = ridged(wx * 0.0032, wz * 0.0032);
                double mm = smooth((fbm(wx * 0.0011 + 300, wz * 0.0011 - 200) - 0.42) / 0.22);
                double coarse = md.cell >= 100 ? 1.0 : 0.0;
                double add = hill * (coarse > 0 ? 55 : 14) + det * (coarse > 0 ? 10 : 6) + rid * (coarse > 0 ? 7 : 3) + coarse * (Math.max(0, e - 8) * 0.55 + mm * (rr * rr * 95 + 14));
                add += smooth((fbm(wx * 0.009 + 1500, wz * 0.009 + 700) - 0.46) / 0.2) * 30 + (fbm(wx * 0.022 + 800, wz * 0.022 - 300) - 0.5) * 14 + (fbm(wx * 0.05 - 90, wz * 0.05 + 410) - 0.5) * 7;
                hh += k * add;
            }
        }
        if (md.cell >= 100 && e > -1.0 && cm > 0.2) {
            double riv = ridged(wx * 0.0024 + 500, wz * 0.0024 - 900);
            double rw = smooth((riv - 0.945) / 0.045) * smooth((SEA + 18 - hh) / 9.0) * smooth((cm - 0.2) / 0.5);
            if (rw > 0) hh = hh * (1 - rw) + (SEA - 3) * rw;
        }
        if (hasVolcano) {
            double d = Math.hypot(wx - vx, wz - vz);
            if (d < VOL_R) {
                double cone = 48 * Math.pow(1 - d / VOL_R, 1.5);
                if (d < CRATER) cone = 48 * Math.pow(1 - CRATER / VOL_R, 1.5) - 20 * (1 - (d / CRATER) * (d / CRATER));
                hh += cone;
            }
        }
        for (int i = 0; i < padH.length; i++) {
            MapData.Monument m = md.monuments.get(i);
            if (m.r() <= 0) continue;
            double d = Math.hypot(wx - m.x(), wz - m.z());
            if (d > m.r() + 125) continue;
            d += (vnoise(wx * 0.021 + i * 9.1, wz * 0.021 - i * 4.3) - 0.5) * 0.18 * m.r();
            double w = d <= m.r() ? 1.0 : 1.0 - smooth((d - m.r()) / 110.0);
            hh = hh * (1 - w) + padH[i] * w;
        }
        return hh;
    }

    private static double smooth(double t) { t = Math.max(0, Math.min(1, t)); return t * t * (3 - 2 * t); }

    public int groundY(int wx, int wz) { return (int) Math.floor(surface(wx, wz)); }

    public boolean nearPad(int wx, int wz, int margin) {
        for (MapData.Monument m : md.monuments) {
            if (m.r() > 0 && Math.hypot(wx - m.x(), wz - m.z()) < m.r() + margin) return true;
        }
        return false;
    }

    @Override
    public void generateNoise(WorldInfo info, Random random, int cx, int cz, ChunkData data) {
        int minY = data.getMinHeight(), maxY = data.getMaxHeight();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = cx * 16 + x, wz = cz * 16 + z;
                double hh = surface(wx, wz);
                int h = (int) Math.floor(hh);
                h = Math.max(minY + 6, Math.min(maxY - 40, h));
                double[] w = warp(wx, wz);
                int b = md.biomeAt(wx + w[0], wz + w[1]);
                double slope = Math.abs(hh - surface(wx + 3, wz)) / 3.0 + Math.abs(hh - surface(wx, wz + 3)) / 3.0;
                Material top, sub;
                switch (b) {
                    case 0: case 1: top = Material.SAND; sub = Material.SAND; break;
                    case 2: case 9: top = hash(wx >> 2, wz >> 2) > 0.5 ? Material.GRAVEL : Material.SAND; sub = Material.SAND; break;
                    case 3: top = Material.SAND; sub = Material.SAND; break;
                    case 4: top = Material.SNOW_BLOCK; sub = Material.STONE; break;
                    case 5: top = Material.RED_SAND; sub = Material.ORANGE_TERRACOTTA; break;
                    case 8: top = Material.BASALT; sub = Material.BLACKSTONE; break;
                    default: top = Material.GRASS_BLOCK; sub = Material.DIRT; break;
                }
                if (h <= SEA + 1 && b != 0 && b != 1 && b != 2 && b != 9) { top = Material.SAND; sub = Material.SAND; }
                if (slope > 1.4 && h > SEA + 4 && b != 8) { top = Material.STONE; sub = Material.STONE; }
                if (h > 150 && b != 5 && b != 8 && b != 3) { top = Material.STONE; sub = Material.STONE; }
                else if (h > 118 && slope > 0.7 && b != 8) { top = Material.STONE; sub = Material.STONE; }
                else if (h > 118 && b != 5 && b != 8 && b != 3 && b != 4) { top = Material.COARSE_DIRT; sub = Material.DIRT; }
                data.setBlock(x, minY, z, Material.BEDROCK);
                int stoneTop = h - 3;
                int deepTop = Math.min(stoneTop, 0);
                if (deepTop > minY + 1) data.setRegion(x, minY + 1, z, x + 1, deepTop, z + 1, Material.DEEPSLATE);
                int sFrom = Math.max(minY + 1, 0);
                if (stoneTop > sFrom) data.setRegion(x, sFrom, z, x + 1, stoneTop, z + 1, Material.STONE);
                data.setRegion(x, Math.max(minY + 1, stoneTop), z, x + 1, h, z + 1, sub);
                data.setBlock(x, h, z, top);
                if (h < SEA) {
                    data.setRegion(x, h + 1, z, x + 1, SEA + 1, z + 1, Material.WATER);
                    if (b == 9) data.setBlock(x, SEA, z, Material.ICE);
                }
            }
        }
        if (hasVolcano) {
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int wx = cx * 16 + x, wz = cz * 16 + z;
                if (Math.hypot(wx - vx, wz - vz) < CRATER - 3) {
                    int g = groundY(wx, wz);
                    for (int y = g + 1; y <= volLava; y++) data.setBlock(x, y, z, Material.LAVA);
                }
            }
        }
        for (MapData.Monument m : md.monuments) {
            if (m.r() <= 0) continue;
            Structures.build(m, cx, cz, padY(m), new Structures.Sink() {
                public void set(int lx, int y, int lz, Material mat) { if (y >= minY && y < maxY) data.setBlock(lx, y, lz, mat); }
                public void data(int lx, int y, int lz, org.bukkit.block.data.BlockData bd) { if (y >= minY && y < maxY) data.setBlock(lx, y, lz, bd); }
            });
        }
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) { return new MapBiomeProvider(md); }

    @Override
    public List<BlockPopulator> getDefaultPopulators(World world) { return List.of(new TreePopulator(md, this), new LootPopulator()); }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        int x = 0, z = 0;
        search:
        for (int r = 0; r <= 4000; r += 40) {
            for (int k = 0; k < 16; k++) {
                int tx = (int) Math.round(Math.cos(k * Math.PI / 8) * r), tz = (int) Math.round(Math.sin(k * Math.PI / 8) * r);
                int bi = md.biomeAt(tx, tz);
                if (surface(tx, tz) > SEA + 4 && bi != 0 && bi != 1 && bi != 2 && bi != 8) { x = tx; z = tz; break search; }
            }
        }
        return new Location(world, x + 0.5, groundY(x, z) + 1, z + 0.5);
    }
}
