package net.genzraid.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.zip.Inflater;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Raster data exported from the painted map (see export_world.py). 1 grid cell = {@code cell} blocks. */
public final class MapData {
    public record Monument(String id, String name, String type, int x, int z, int r) {}

    /** Only these places stay in the world and on the map (everything else was removed). */
    public static final java.util.Set<String> KEEP = java.util.Set.of("volcano");

    public final int grid, cell, half, sea;
    public final short[] height; // height * 4
    public final byte[] biome;
    public final byte[] trees;
    public final List<Monument> monuments = new ArrayList<>();
    /** Every named place from meta.json (monuments, caves, structures, towns): shown on the map and usable with /gotomapp. */
    public final List<Monument> places = new ArrayList<>();
    public final String spawn;

    private MapData(int grid, int cell, int half, int sea, short[] h, byte[] b, byte[] t, String spawn) {
        this.grid = grid; this.cell = cell; this.half = half; this.sea = sea;
        this.height = h; this.biome = b; this.trees = t; this.spawn = spawn;
    }

    public static MapData load(File dir) throws IOException {
        JsonObject meta = JsonParser.parseString(Files.readString(new File(dir, "meta.json").toPath())).getAsJsonObject();
        int grid = meta.get("grid").getAsInt();
        int cell = meta.get("cell").getAsInt();
        int half = meta.get("half").getAsInt();
        int sea = meta.get("sea").getAsInt();
        String spawn = meta.get("spawn").getAsString();
        spawn = "";
        byte[] hb = Files.readAllBytes(new File(dir, "height.bin").toPath());
        short[] h = new short[grid * grid];
        ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(h);
        byte[] b = Files.readAllBytes(new File(dir, "biome.bin").toPath());
        byte[] t = Files.readAllBytes(new File(dir, "trees.bin").toPath());
        if (b.length != grid * grid || t.length != grid * grid) throw new IOException("data size mismatch");
        greenify(b, t);
        MapData md = new MapData(grid, cell, half, sea, h, b, t, spawn);
        JsonArray arr = meta.getAsJsonArray("locations");
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            Monument mo = new Monument(o.get("id").getAsString(), o.get("name").getAsString(), o.get("type").getAsString(),
                    o.get("x").getAsInt(), o.get("z").getAsInt(), o.get("r").getAsInt());
            md.places.add(mo);
            if (KEEP.contains(mo.id())) md.monuments.add(mo);
        }
        return md;
    }

    /** No snow area any more: the old snow becomes forest, frozen rivers become normal rivers. */
    static void greenify(byte[] b, byte[] t) {
        for (int i = 0; i < b.length; i++) {
            int v = b[i] & 0xFF;
            if (v == 4) { b[i] = 7; if ((t[i] & 0xFF) < 150) t[i] = (byte) 200; }
            else if (v == 9) b[i] = 2;
        }
    }


    /** Low-resolution map bundled inside the jar (used when plugins/GenzMap/data is missing). */
    public static MapData loadEmbedded(InputStream in) throws IOException {
        byte[] z = in.readAllBytes();
        Inflater inf = new Inflater();
        inf.setInput(z);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                bo.write(buf, 0, n);
            }
        } catch (java.util.zip.DataFormatException e) { throw new IOException(e); }
        byte[] raw = bo.toByteArray();
        ByteBuffer bb = ByteBuffer.wrap(raw);
        int ml = bb.getInt();
        byte[] mj = new byte[ml];
        bb.get(mj);
        JsonObject meta = JsonParser.parseString(new String(mj, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        int grid = meta.get("grid").getAsInt();
        int cell = meta.get("cell").getAsInt();
        int half = meta.get("half").getAsInt();
        int sea = meta.get("sea").getAsInt();
        String spawn = meta.get("spawn").getAsString();
        spawn = "";
        short[] h = new short[grid * grid];
        for (int z0 = 0; z0 < grid; z0++) {
            int acc = 0;
            for (int x0 = 0; x0 < grid; x0++) {
                acc += bb.get();
                h[z0 * grid + x0] = (short) (acc * 4);
            }
        }
        byte[] b = new byte[grid * grid];
        bb.get(b);
        byte[] t = new byte[grid * grid];
        for (int i = 0; i < t.length; i++) {
            int bi = b[i] & 0xFF;
            t[i] = (byte) (bi == 7 ? 200 : bi == 6 ? 40 : 0);
        }
        greenify(b, t);
        MapData md = new MapData(grid, cell, half, sea, h, b, t, spawn);
        for (JsonElement e : meta.getAsJsonArray("locations")) {
            JsonObject o = e.getAsJsonObject();
            Monument mo = new Monument(o.get("id").getAsString(), o.get("name").getAsString(), o.get("type").getAsString(),
                    o.get("x").getAsInt(), o.get("z").getAsInt(), o.get("r").getAsInt());
            md.places.add(mo);
            if (KEEP.contains(mo.id())) md.monuments.add(mo);
        }
        return md;
    }

    /** Simple colour preview of the grid (biome colour with height shading). */
    public BufferedImage preview() {
        int[] pal = {0x1f4f7a, 0x14344f, 0x2f6f9f, 0xe6d9a0, 0xf2f6fa, 0xb5543a, 0x6aa84f, 0x3b7a3b, 0x7a2a1a, 0xbcd6e8};
        BufferedImage im = new BufferedImage(grid, grid, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < grid; z++) for (int x = 0; x < grid; x++) {
            int c = pal[Math.min(9, biome[z * grid + x] & 0xFF)];
            double hh = height[z * grid + x] / 4.0;
            double k = hh > sea ? 0.8 + Math.min(0.4, (hh - sea) / 150.0) : 1.0;
            int r = Math.min(255, (int) (((c >> 16) & 255) * k)), g = Math.min(255, (int) (((c >> 8) & 255) * k)), bl = Math.min(255, (int) ((c & 255) * k));
            im.setRGB(x, z, (r << 16) | (g << 8) | bl);
        }
        return im;
    }

    private int idx(int gx, int gz) {
        gx = Math.max(0, Math.min(grid - 1, gx));
        gz = Math.max(0, Math.min(grid - 1, gz));
        return gz * grid + gx;
    }

    /** Bilinear terrain height in blocks at world block coordinates. */
    public double heightAt(double bx, double bz) {
        double gx = (bx + half) / cell - 0.5, gz = (bz + half) / cell - 0.5;
        int x0 = (int) Math.floor(gx), z0 = (int) Math.floor(gz);
        double fx = gx - x0, fz = gz - z0;
        double a = height[idx(x0, z0)], b = height[idx(x0 + 1, z0)], c = height[idx(x0, z0 + 1)], d = height[idx(x0 + 1, z0 + 1)];
        double top = a + (b - a) * fx, bot = c + (d - c) * fx;
        return (top + (bot - top) * fz) / 4.0;
    }

    public int biomeAt(double bx, double bz) {
        int gx = (int) Math.floor((bx + half) / cell), gz = (int) Math.floor((bz + half) / cell);
        return biome[idx(gx, gz)] & 0xFF;
    }

    public int treeAt(double bx, double bz) {
        int gx = (int) Math.floor((bx + half) / cell), gz = (int) Math.floor((bz + half) / cell);
        return trees[idx(gx, gz)] & 0xFF;
    }

    public Monument find(String key) {
        String k = key.toLowerCase().replace(' ', '_');
        for (Monument m : places) {
            String sid = m.id().startsWith("d_") ? m.id().substring(2) : m.id();
            if (m.id().equals(k) || sid.equals(k) || m.name().toLowerCase().replace(' ', '_').equals(k)) return m;
        }
        return null;
    }
}
