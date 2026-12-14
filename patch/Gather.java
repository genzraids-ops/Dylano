package net.genzraid.map;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rust-style gathering: trees and resource nodes are hit a few times. Hitting the marker (a red X on a tree,
 * a glowing star on a rock) does a lot of damage and gives the full yield; hitting anything else is slow and gives less.
 * A tree falls over (animated), a rock shatters (animated). Both grow back after a while.
 */
public final class Gather implements Listener {
    static final class Group {
        final String type;
        final List<int[]> pos = new ArrayList<>();
        final List<String> data = new ArrayList<>();
        final List<String> orig = new ArrayList<>();
        final Set<Long> keys = new HashSet<>();
        double hp = 100, good = 0, total = 0;
        long regrowAt = 0;
        double[] marker; // x, y, z
        int[] face;      // nx, ny, nz
        int lastFace = -1;
        int bx, by, bz;  // base (lowest block)
        double px, pz;   // where the player stands (the marker is put on a side that player can see)
        boolean hasView;
        int fails;       // times a new spot for this tree was not found
        final Map<UUID, ItemDisplay> shown = new HashMap<>();
        final Map<UUID, Long> seen = new HashMap<>();
        Group(String type) { this.type = type; }
        boolean tree() { return type.equals("tree"); }
    }

    private final GenzMapPlugin plugin;
    private final File file;
    private final Random rnd = new Random();
    private final List<Group> all = new ArrayList<>();
    private final Map<Long, Group> byBlock = new ConcurrentHashMap<>();
    private final Map<Long, List<Group>> byChunk = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cool = new HashMap<>();
    private volatile long treeRegrow, nodeRegrow;
    private volatile boolean dirty;
    private volatile boolean moveTree = true, moveNode = true;
    private int treeMinR = 12, treeMaxR = 150;

    Gather(GenzMapPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "gather.txt");
        this.treeRegrow = Math.max(1L, plugin.getConfig().getLong("tree-regrow-minutes", 15L)) * 60_000L;
        this.nodeRegrow = Math.max(1L, plugin.getConfig().getLong("node-regrow-minutes", 15L)) * 60_000L;
        this.moveTree = plugin.getConfig().getBoolean("tree-respawn-elsewhere", true);
        this.moveNode = plugin.getConfig().getBoolean("node-respawn-elsewhere", true);
        this.treeMinR = Math.max(3, plugin.getConfig().getInt("tree-respawn-min", 12));
        this.treeMaxR = Math.max(treeMinR + 10, plugin.getConfig().getInt("tree-respawn-radius", 150));
        Nodes.SIZE = Math.max(0.2, Math.min(3.0, plugin.getConfig().getDouble("node-size", 0.5)));
        Bukkit.getScheduler().runTaskLater(plugin, this::load, 60L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::markers, 40L, 8L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::regrow, 200L, 100L);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> { if (dirty) save(); }, 1200L, 1200L);
    }

    private static long key(int x, int y, int z) { return Nodes.key(x, y, z); }
    private static long ck(int x, int z) { return ((long) (x >> 4) << 32) ^ ((z >> 4) & 0xffffffffL); }

    // ------------------------------------------------------------------ creating

    /** Registers a freshly placed tree (kind "tree") or node ("stone", "coal", "iron", "sulfur"). orig = what was there before (nodes only). */
    Group create(World w, String type, List<Block> blocks, Map<Long, String> orig) {
        Group g = new Group(type);
        for (Block b : blocks) {
            long k = key(b.getX(), b.getY(), b.getZ());
            if (g.keys.contains(k)) continue;
            Material m = b.getType();
            if (g.tree()) { if (!Tag.LOGS.isTagged(m) && !Tag.LEAVES.isTagged(m)) continue; }
            else if (m.isAir()) continue;
            g.keys.add(k);
            g.pos.add(new int[]{b.getX(), b.getY(), b.getZ()});
            g.data.add(b.getBlockData().getAsString());
            String o = g.tree() ? "minecraft:air" : orig.getOrDefault(k, "minecraft:air");
            g.orig.add(o);
        }
        if (g.pos.size() < 2) return null;
        finishSetup(g);
        activate(w, g);
        synchronized (all) { all.add(g); }
        dirty = true;
        return g;
    }

    /** Takes a placed tree or node away again (undo). */
    void remove(World w, Group g) {
        deactivate(g);
        hideMarkers(g);
        removeBlocks(w, g);
        synchronized (all) { all.remove(g); }
        dirty = true;
    }

    /** The placed tree or node that this block belongs to (null if none). */
    Group at(Block b) { return byBlock.get(key(b.getX(), b.getY(), b.getZ())); }

    /** All placed trees/nodes within r blocks of (x, z). only = "tree", "node" or "all". */
    List<Group> near(double x, double z, double r, String only) {
        List<Group> out = new ArrayList<>();
        synchronized (all) {
            for (Group g : all) {
                if (Math.hypot(g.bx + 0.5 - x, g.bz + 0.5 - z) > r) continue;
                if (only.equals("tree") && !g.tree()) continue;
                if (only.equals("node") && g.tree()) continue;
                out.add(g);
            }
        }
        return out;
    }

    void setRegrowMinutes(boolean tree, long minutes) {
        long ms = Math.max(1L, minutes) * 60_000L;
        if (tree) treeRegrow = ms; else nodeRegrow = ms;
    }

    private void finishSetup(Group g) {
        int best = 0;
        for (int i = 0; i < g.pos.size(); i++) if (g.pos.get(i)[1] < g.pos.get(best)[1]) best = i;
        int[] p = g.pos.get(best);
        g.bx = p[0]; g.by = p[1]; g.bz = p[2];
        if (g.tree()) {
            long sx = 0, sz = 0, n = 0;
            for (int[] q : g.pos) { if (q[1] == g.by) { sx += q[0]; sz += q[2]; n++; } }
            if (n > 0) { g.bx = (int) Math.floor((double) sx / n); g.bz = (int) Math.floor((double) sz / n); }
        }
    }

    private void activate(World w, Group g) {
        g.hp = 100; g.good = 0; g.total = 0; g.regrowAt = 0; g.lastFace = -1;
        for (int[] p : g.pos) byBlock.put(key(p[0], p[1], p[2]), g);
        byChunk.computeIfAbsent(ck(g.bx, g.bz), k -> new ArrayList<>()).add(g);
        relocate(w, g);
    }

    private void deactivate(Group g) {
        for (int[] p : g.pos) byBlock.remove(key(p[0], p[1], p[2]));
        List<Group> l = byChunk.get(ck(g.bx, g.bz));
        if (l != null) l.remove(g);
    }

    // ------------------------------------------------------------------ marker

    private void relocate(World w, Group g) {
        relocate0(w, g, g.hasView);
        if (g.marker == null && g.hasView) relocate0(w, g, false);
    }

    private void relocate0(World w, Group g, boolean viewOnly) {
        List<int[]> cand = new ArrayList<>();
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};
        for (int i = 0; i < g.pos.size(); i++) {
            int[] p = g.pos.get(i);
            if (g.tree()) {
                if (p[1] > g.by + 3 || !Tag.LOGS.isTagged(Material.valueOf(blockName(g.data.get(i))))) continue;
            }
            for (int d = 0; d < (g.tree() ? 4 : 5); d++) {
                int[] n = dirs[d];
                int nx = p[0] + n[0], ny = p[1] + n[1], nz = p[2] + n[2];
                if (g.keys.contains(key(nx, ny, nz))) continue;
                if (viewOnly && n[1] == 0 && n[0] * (g.px - (p[0] + 0.5)) + n[2] * (g.pz - (p[2] + 0.5)) < -0.1) continue;
                if (!w.isChunkLoaded(nx >> 4, nz >> 4)) continue;
                if (w.getBlockAt(nx, ny, nz).getType().isSolid()) continue;
                cand.add(new int[]{p[0], p[1], p[2], n[0], n[1], n[2]});
            }
        }
        if (cand.isEmpty()) { g.marker = null; g.face = null; return; }
        int[] c = cand.get(rnd.nextInt(cand.size()));
        for (int t = 0; t < 6 && cand.size() > 1 && java.util.Arrays.hashCode(c) == g.lastFace; t++) c = cand.get(rnd.nextInt(cand.size()));
        g.lastFace = java.util.Arrays.hashCode(c);
        double[] uv = tangents(c[3], c[4], c[5]);
        double a = (rnd.nextDouble() - 0.5) * 0.4, b = (rnd.nextDouble() - 0.5) * 0.4;
        g.marker = new double[]{
                c[0] + 0.5 + c[3] * 0.5 + uv[0] * a + uv[3] * b,
                c[1] + 0.5 + c[4] * 0.5 + uv[1] * a + uv[4] * b,
                c[2] + 0.5 + c[5] * 0.5 + uv[2] * a + uv[5] * b};
        g.face = new int[]{c[3], c[4], c[5]};
    }

    private static String blockName(String data) {
        String s = data.startsWith("minecraft:") ? data.substring(10) : data;
        int i = s.indexOf('[');
        if (i >= 0) s = s.substring(0, i);
        return s.toUpperCase(java.util.Locale.ROOT);
    }

    /** Two tangent vectors (u then v) of a face with normal (nx, ny, nz). */
    private static double[] tangents(int nx, int ny, int nz) {
        if (ny != 0) return new double[]{1, 0, 0, 0, 0, 1};
        return new double[]{nz, 0, -nx, 0, 1, 0};
    }

    private void markers() {
        long now = System.currentTimeMillis();
        List<Group> snap;
        synchronized (all) { snap = new ArrayList<>(all); }
        for (Group g : snap) {
            if (g.shown.isEmpty()) continue;
            java.util.Iterator<Map.Entry<UUID, ItemDisplay>> it = g.shown.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, ItemDisplay> en = it.next();
                Long s = g.seen.get(en.getKey());
                if (s == null || now - s > 4500 || g.regrowAt != 0 || Bukkit.getPlayer(en.getKey()) == null || !en.getValue().isValid()) {
                    en.getValue().remove();
                    it.remove();
                    g.seen.remove(en.getKey());
                }
            }
        }
    }

    /** Shows the marker (red X / star) to this player only, at the group's current marker spot. */
    private void showMarker(World w, Player p, Group g) {
        if (g.marker == null) return;
        g.seen.put(p.getUniqueId(), System.currentTimeMillis());
        org.bukkit.Location at = new org.bukkit.Location(w, g.marker[0] + g.face[0] * 0.08, g.marker[1] + g.face[1] * 0.08, g.marker[2] + g.face[2] * 0.08);
        ItemDisplay d = g.shown.get(p.getUniqueId());
        if (d != null && d.isValid()) { d.teleport(at); return; }
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("genzmap", g.tree() ? "marker_x" : "marker_star"));
        it.setItemMeta(m);
        ItemDisplay nd = w.spawn(at, ItemDisplay.class, e -> {
            e.setItemStack(it);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setViewRange(0.6f);
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.75f, 0.75f, 0.75f), new Quaternionf()));
        });
        p.showEntity(plugin, nd);
        g.shown.put(p.getUniqueId(), nd);
    }

    private void hideMarkers(Group g) {
        for (ItemDisplay d : g.shown.values()) if (d.isValid()) d.remove();
        g.shown.clear();
        g.seen.clear();
    }

    // ------------------------------------------------------------------ hitting

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (byBlock.containsKey(key(e.getBlock().getX(), e.getBlock().getY(), e.getBlock().getZ()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(BlockDamageEvent e) {
        Block b = e.getBlock();
        if (byBlock.containsKey(key(b.getX(), b.getY(), b.getZ()))) { e.setCancelled(true); e.setInstaBreak(false); }
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player p = e.getPlayer();
        World w = plugin.getMapWorld();
        if (w == null || !p.getWorld().equals(w)) return;
        RayTraceResult r = w.rayTraceBlocks(p.getEyeLocation(), p.getEyeLocation().getDirection(), 4.6, org.bukkit.FluidCollisionMode.NEVER, true);
        if (r == null || r.getHitBlock() == null) return;
        Block hb = r.getHitBlock();
        Group g = byBlock.get(key(hb.getX(), hb.getY(), hb.getZ()));
        if (g == null || g.regrowAt != 0) return;
        long now = System.currentTimeMillis();
        Long last = cool.get(p.getUniqueId());
        if (last != null && now - last < 450) return;
        cool.put(p.getUniqueId(), now);
        g.px = p.getLocation().getX(); g.pz = p.getLocation().getZ(); g.hasView = true;
        String tool = p.getInventory().getItemInMainHand().getType().name();
        boolean axe = tool.endsWith("_AXE"), pick = tool.endsWith("_PICKAXE");
        boolean soft = g.type.equals("dirt") || g.type.equals("sand");
        if (!soft && (g.tree() ? !(axe || pick) : !pick)) {
            p.sendActionBar(Component.text(g.tree() ? "Use an axe or pickaxe" : "Use a pickaxe"));
            return;
        }
        boolean good = g.marker != null && r.getHitPosition().distance(new Vector(g.marker[0], g.marker[1], g.marker[2])) <= 0.5;
        double dmg = good ? 34 : 9;
        if (soft && !tool.endsWith("_SHOVEL")) dmg *= 0.7;
        g.hp -= dmg; g.total += dmg; if (good) g.good += dmg;
        org.bukkit.Location at = r.getHitPosition().toLocation(w);
        BlockData bd = hb.getBlockData();
        if (g.hp <= 0) {
            if (g.tree()) fell(w, p, g); else shatter(w, p, g);
            return;
        }
        if (g.tree()) {
            w.playSound(at, good ? Sound.BLOCK_WOOD_BREAK : Sound.BLOCK_WOOD_HIT, 1f, good ? 0.8f : 1f);
        } else {
            w.playSound(at, good ? Sound.BLOCK_AMETHYST_BLOCK_CHIME : (soft ? (g.type.equals("sand") ? Sound.BLOCK_SAND_HIT : Sound.BLOCK_GRAVEL_HIT) : Sound.BLOCK_STONE_HIT), 1f, good ? 1.4f : 1f);
        }
        w.spawnParticle(Particle.BLOCK, at, good ? 14 : 5, 0.15, 0.15, 0.15, 0.05, bd);
        if (good) {
            w.spawnParticle(g.tree() ? Particle.CRIT : Particle.ELECTRIC_SPARK, at, 10, 0.2, 0.2, 0.2, 0.2);
            p.sendActionBar(Component.text("Raak!"));
            relocate(w, g);
        } else {
            p.sendActionBar(Component.text("Miss! Hit the " + (g.tree() ? "cross" : "light")));
        }
        showMarker(w, p, g);
    }

    // ------------------------------------------------------------------ results

    private double factor(Group g) { return 0.4 + 0.6 * (g.good / Math.max(1.0, g.total)); }

    private void removeBlocks(World w, Group g) {
        for (int i = 0; i < g.pos.size(); i++) {
            int[] p = g.pos.get(i);
            try { w.getBlockAt(p[0], p[1], p[2]).setBlockData(Bukkit.createBlockData(g.orig.get(i)), false); } catch (IllegalArgumentException ignored) { }
        }
    }

    private void drop(World w, org.bukkit.Location at, ItemStack it) {
        if (it.getAmount() <= 0) return;
        while (it.getAmount() > 64) { ItemStack part = it.clone(); part.setAmount(64); w.dropItemNaturally(at, part); it.setAmount(it.getAmount() - 64); }
        w.dropItemNaturally(at, it);
    }

    private void finish(Group g) {
        deactivate(g);
        hideMarkers(g);
        g.regrowAt = System.currentTimeMillis() + (g.tree() ? treeRegrow : nodeRegrow);
        dirty = true;
    }

    private void fell(World w, Player p, Group g) {
        finish(g);
        int logs = 0;
        for (String d : g.data) if (Tag.LOGS.isTagged(Material.valueOf(blockName(d)))) logs++;
        double dx = g.bx + 0.5 - p.getLocation().getX(), dz = g.bz + 0.5 - p.getLocation().getZ();
        double len = Math.hypot(dx, dz);
        if (len < 0.01) { dx = 1; dz = 0; len = 1; }
        dx /= len; dz /= len;
        final double fdx = dx, fdz = dz;
        float qx = (float) fdz, qz = (float) -fdx;
        Vector3f pivot = new Vector3f(g.bx + 0.5f, g.by, g.bz + 0.5f);
        List<BlockDisplay> ds = new ArrayList<>();
        List<Vector3f> corners = new ArrayList<>();
        int maxH = 1;
        for (int i = 0; i < g.pos.size(); i++) {
            int[] q = g.pos.get(i);
            BlockData bd = Bukkit.createBlockData(g.data.get(i));
            if (bd instanceof Leaves lv) lv.setPersistent(true);
            BlockDisplay d = w.spawn(new org.bukkit.Location(w, q[0], q[1], q[2]), BlockDisplay.class, e -> {
                e.setBlock(bd);
                e.setPersistent(false);
                e.setInterpolationDuration(0);
            });
            ds.add(d);
            corners.add(new Vector3f(q[0] - pivot.x, q[1] - pivot.y, q[2] - pivot.z));
            maxH = Math.max(maxH, q[1] - g.by + 1);
        }
        removeBlocks(w, g);
        w.playSound(new org.bukkit.Location(w, g.bx, g.by + 1, g.bz), Sound.BLOCK_WOOD_BREAK, 1.5f, 0.6f);
        // stage list: angle in degrees reached, ticks taken
        final float[][] stages = {{12, 8}, {40, 7}, {78, 5}, {90, 3}, {84, 3}, {90, 3}};
        runStage(w, g, ds, corners, qx, qz, stages, 0);
        final int fl = logs, fmaxH = maxH;
        long total = 0;
        for (float[] s : stages) total += (long) s[1];
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            org.bukkit.Location land = new org.bukkit.Location(w, g.bx + 0.5 + fdx * fmaxH * 0.6, g.by + 0.5, g.bz + 0.5 + fdz * fmaxH * 0.6);
            w.playSound(land, Sound.BLOCK_WOOD_FALL, 1.6f, 0.5f);
            w.playSound(land, Sound.BLOCK_GRASS_BREAK, 1.6f, 0.5f);
            w.spawnParticle(Particle.CLOUD, land, 25, 1.2, 0.2, 1.2, 0.02);
            int base = Math.max(6, Math.min(24, fl * 2));
            drop(w, land, new ItemStack(Material.OAK_PLANKS, Math.max(1, (int) Math.round(base * factor(g)))));
        }, total - 2);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (BlockDisplay d : ds) {
                if (d.isValid()) {
                    w.spawnParticle(Particle.BLOCK, d.getLocation().add(0.5, 0.5, 0.5), 2, 0.2, 0.2, 0.2, 0, d.getBlock());
                    d.remove();
                }
            }
        }, total + 30);
    }

    private void runStage(World w, Group g, List<BlockDisplay> ds, List<Vector3f> corners, float ax, float az, float[][] stages, int idx) {
        if (idx >= stages.length) return;
        float deg = stages[idx][0];
        int ticks = (int) stages[idx][1];
        Quaternionf rot = new Quaternionf(new AxisAngle4f((float) Math.toRadians(deg), ax, 0f, az));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (int i = 0; i < ds.size(); i++) {
                BlockDisplay d = ds.get(i);
                if (!d.isValid()) continue;
                Vector3f c = corners.get(i);
                Vector3f t = new Vector3f(c).rotate(rot).sub(c);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(ticks);
                d.setTransformation(new Transformation(t, new Quaternionf(rot), new Vector3f(1f, 1f, 1f), new Quaternionf()));
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> runStage(w, g, ds, corners, ax, az, stages, idx + 1), ticks);
        }, idx == 0 ? 1L : 0L);
    }

    private void shatter(World w, Player p, Group g) {
        finish(g);
        double cx = 0, cy = 0, cz = 0;
        for (int[] q : g.pos) { cx += q[0] + 0.5; cy += q[1] + 0.5; cz += q[2] + 0.5; }
        cx /= g.pos.size(); cy /= g.pos.size(); cz /= g.pos.size();
        org.bukkit.Location center = new org.bukkit.Location(w, cx, cy, cz);
        List<BlockDisplay> ds = new ArrayList<>();
        List<Vector3f> outs = new ArrayList<>();
        for (int i = 0; i < g.pos.size(); i++) {
            int[] q = g.pos.get(i);
            BlockData bd = Bukkit.createBlockData(g.data.get(i));
            BlockDisplay d = w.spawn(new org.bukkit.Location(w, q[0], q[1], q[2]), BlockDisplay.class, e -> { e.setBlock(bd); e.setPersistent(false); e.setInterpolationDuration(0); });
            ds.add(d);
            Vector3f o = new Vector3f((float) (q[0] + 0.5 - cx), (float) (q[1] + 0.5 - cy) + 0.4f, (float) (q[2] + 0.5 - cz));
            if (o.lengthSquared() < 0.01f) o.set(0, 1, 0);
            o.normalize().mul(1.4f + rnd.nextFloat() * 0.8f);
            outs.add(o);
        }
        removeBlocks(w, g);
        w.playSound(center, Sound.BLOCK_STONE_BREAK, 1.6f, 0.7f);
        w.playSound(center, Sound.BLOCK_DEEPSLATE_BREAK, 1.2f, 0.8f);
        w.spawnParticle(Particle.BLOCK, center, 40, 0.8, 0.6, 0.8, 0.1, Bukkit.createBlockData(g.data.get(0)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (int i = 0; i < ds.size(); i++) {
                BlockDisplay d = ds.get(i);
                if (!d.isValid()) continue;
                Quaternionf q = new Quaternionf(new AxisAngle4f(rnd.nextFloat() * 3f, rnd.nextFloat(), rnd.nextFloat(), rnd.nextFloat()).normalize());
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(14);
                d.setTransformation(new Transformation(outs.get(i), q, new Vector3f(0.15f, 0.15f, 0.15f), new Quaternionf()));
            }
        }, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { for (BlockDisplay d : ds) if (d.isValid()) d.remove(); }, 18L);
        int base = switch (g.type) { case "coal" -> 10; case "iron" -> 8; case "sulfur" -> 6; case "dirt", "sand" -> 16; default -> 14; };
        int n = Math.max(1, (int) Math.round(base * factor(g)));
        ItemStack main = switch (g.type) {
            case "coal" -> new ItemStack(Material.COAL, n);
            case "iron" -> new ItemStack(Material.RAW_IRON, n);
            case "sulfur" -> SulfurItems.raw(n);
            case "dirt" -> new ItemStack(Material.DIRT, n);
            case "sand" -> new ItemStack(Material.SAND, n);
            default -> new ItemStack(Material.STONE, n);
        };
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            drop(w, center, main);
            if (g.type.equals("dirt") && new java.util.Random().nextInt(100) < 50) drop(w, center, Components.cloth(1 + new java.util.Random().nextInt(3)));
            if (!g.type.equals("stone") && !g.type.equals("dirt") && !g.type.equals("sand")) drop(w, center, new ItemStack(Material.STONE, Math.max(1, (int) Math.round(4 * factor(g)))));
            if (g.type.equals("iron") && java.util.concurrent.ThreadLocalRandom.current().nextDouble() < 0.15) drop(w, center, hqm(3 + java.util.concurrent.ThreadLocalRandom.current().nextInt(3)));
        }, 6L);
    }

    /** High Quality Metal: 15% chance from an iron node, 3-5 pieces. Same item as the Skript bldHqmItem(). */
    private static ItemStack hqm(int n) {
        ItemStack it = new ItemStack(Material.NETHERITE_SCRAP, n);
        ItemMeta im = it.getItemMeta();
        net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer ls = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand();
        im.displayName(ls.deserialize("&b&lHigh Quality Metal").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        im.lore(List.of(ls.deserialize("&7Rare metal. Used for Armored structures.").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false), ls.deserialize("&0~gz~hqm~").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)));
        it.setItemMeta(im);
        return it;
    }

    // ------------------------------------------------------------------ a felled tree grows somewhere else

    private static boolean freeSpace(Material m) {
        return m.isAir() || Tag.REPLACEABLE.isTagged(m) || Tag.FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m);
    }

    /**
     * Grows this (felled) tree or node again at a random place around the world spawn. The place needs fitting ground (sand nodes: sand),
     * enough free room for the whole tree, no other tree within 2 blocks and no player close by.
     */
    private boolean moveGroup(World w, Group g) {
        org.bukkit.Location sp = w.getSpawnLocation();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (int[] q : g.pos) {
            minX = Math.min(minX, q[0]); maxX = Math.max(maxX, q[0]);
            minZ = Math.min(minZ, q[2]); maxZ = Math.max(maxZ, q[2]);
            maxY = Math.max(maxY, q[1]);
        }
        int loads = 0;
        int oldGy = 0;
        if (!g.tree()) {
            if (!w.isChunkLoaded(g.bx >> 4, g.bz >> 4)) w.getChunkAt(g.bx >> 4, g.bz >> 4);
            oldGy = w.getHighestBlockYAt(g.bx, g.bz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        }
        for (int t = 0; t < 40; t++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = treeMinR + Math.sqrt(rnd.nextDouble()) * (treeMaxR - treeMinR);
            int nx = sp.getBlockX() + (int) Math.round(Math.cos(ang) * r), nz = sp.getBlockZ() + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(nx >> 4, nz >> 4)) {
                if (loads >= 2) continue;
                loads++;
                w.getChunkAt(nx >> 4, nz >> 4);
            }
            int gy = w.getHighestBlockYAt(nx, nz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            String gn = w.getBlockAt(nx, gy, nz).getType().name();
            boolean sandy = gn.equals("SAND") || gn.equals("RED_SAND");
            boolean grassy = gn.equals("GRASS_BLOCK") || gn.equals("DIRT") || gn.equals("PODZOL") || gn.equals("COARSE_DIRT");
            boolean groundOk = switch (g.type) {
                case "sand" -> sandy;
                case "dirt", "tree" -> grassy;
                default -> grassy || sandy;
            };
            if (!groundOk) continue;
            int dx = nx - g.bx, dz = nz - g.bz;
            int dy = g.tree() ? gy + 1 - g.by : gy - oldGy;
            boolean ok = true;
            for (Player p : w.getPlayers()) {
                if (p.getLocation().getX() > minX + dx - 8 && p.getLocation().getX() < maxX + dx + 8
                        && p.getLocation().getZ() > minZ + dz - 8 && p.getLocation().getZ() < maxZ + dz + 8) { ok = false; break; }
            }
            if (!ok) continue;
            if (!g.tree()) {
                synchronized (all) {
                    for (Group o : all) {
                        if (o == g || o.regrowAt != 0) continue;
                        if (Math.abs(o.bx - nx) < 9 && Math.abs(o.bz - nz) < 9) { ok = false; break; }
                    }
                }
                if (!ok) continue;
            }
            // all chunks the tree touches must be loaded
            for (int cx = (minX + dx - 3) >> 4; ok && cx <= (maxX + dx + 3) >> 4; cx++) {
                for (int cz = (minZ + dz - 3) >> 4; cz <= (maxZ + dz + 3) >> 4; cz++) {
                    if (!w.isChunkLoaded(cx, cz)) { if (loads >= 4) { ok = false; break; } loads++; w.getChunkAt(cx, cz); }
                }
            }
            if (!ok) continue;
            // the tree must fit: every block free, trunk standing on solid ground
            for (int i = 0; i < g.pos.size() && ok; i++) {
                int[] q = g.pos.get(i);
                int x = q[0] + dx, y = q[1] + dy, z = q[2] + dz;
                Material at = w.getBlockAt(x, y, z).getType();
                if (!g.tree() && y <= gy) {
                    if (at.isAir() ? false : (at == Material.WATER || at == Material.LAVA || Tag.LOGS.isTagged(at) || Tag.LEAVES.isTagged(at) || byBlock.containsKey(key(x, y, z)))) ok = false;
                } else if (!freeSpace(at)) ok = false;
                else if (g.tree() && q[1] == g.by) {
                    Material below = w.getBlockAt(x, y - 1, z).getType();
                    if (!below.isSolid() || Tag.LEAVES.isTagged(below) || Tag.LOGS.isTagged(below)) ok = false;
                }
            }
            if (!ok) continue;
            // no other tree touching this one
            for (int x = minX + dx - 2; x <= maxX + dx + 2 && ok; x++) {
                for (int z = minZ + dz - 2; z <= maxZ + dz + 2 && ok; z++) {
                    for (int y = g.by + dy; y <= maxY + dy + 1; y++) {
                        Material m = w.getBlockAt(x, y, z).getType();
                        if (Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m)) { ok = false; break; }
                    }
                }
            }
            if (!ok) continue;
            // grow it here
            List<int[]> np = new ArrayList<>();
            g.keys.clear();
            for (int i = 0; i < g.pos.size(); i++) {
                int[] q = g.pos.get(i);
                int[] n = new int[]{q[0] + dx, q[1] + dy, q[2] + dz};
                np.add(n);
                g.keys.add(key(n[0], n[1], n[2]));
                if (!g.tree()) { // keep the node block registry in step with the new place
                    Nodes.REG.remove(key(q[0], q[1], q[2]));
                    Nodes.REG.put(key(n[0], n[1], n[2]), g.data.get(i));
                }
            }
            g.pos.clear();
            g.pos.addAll(np);
            for (int i = 0; i < g.orig.size(); i++) {
                int[] q = g.pos.get(i);
                g.orig.set(i, g.tree() ? "minecraft:air" : w.getBlockAt(q[0], q[1], q[2]).getBlockData().getAsString());
            }
            finishSetup(g);
            for (int i = 0; i < g.pos.size(); i++) {
                int[] p = g.pos.get(i);
                try {
                    BlockData bd = Bukkit.createBlockData(g.data.get(i));
                    if (bd instanceof Leaves lv) lv.setPersistent(true);
                    w.getBlockAt(p[0], p[1], p[2]).setBlockData(bd, false);
                } catch (IllegalArgumentException ignored) { }
            }
            g.fails = 0;
            activate(w, g);
            dirty = true;
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ regrow

    private void regrow() {
        World w = plugin.getMapWorld();
        if (w == null) return;
        long now = System.currentTimeMillis();
        List<Group> snap;
        synchronized (all) { snap = new ArrayList<>(all); }
        for (Group g : snap) {
            if (g.regrowAt == 0 || g.regrowAt > now) continue;
            if (g.tree() ? moveTree : moveNode) {
                if (moveGroup(w, g)) continue;
                if (++g.fails < 6) { g.regrowAt = now + 20_000L; dirty = true; continue; }
                g.fails = 0; // nothing found for a while: grow back where it stood
            }
            if (!w.isChunkLoaded(g.bx >> 4, g.bz >> 4)) continue;
            boolean busy = false;
            for (Player p : w.getPlayers()) {
                if (Math.abs(p.getLocation().getX() - g.bx) < 6 && Math.abs(p.getLocation().getZ() - g.bz) < 6) { busy = true; break; }
            }
            if (busy) continue;
            for (int i = 0; i < g.pos.size(); i++) {
                int[] p = g.pos.get(i);
                try {
                    BlockData bd = Bukkit.createBlockData(g.data.get(i));
                    if (bd instanceof Leaves lv) lv.setPersistent(true);
                    w.getBlockAt(p[0], p[1], p[2]).setBlockData(bd, false);
                } catch (IllegalArgumentException ignored) { }
            }
            activate(w, g);
            dirty = true;
        }
    }

    // ------------------------------------------------------------------ saving

    /** Snapshot on the calling thread (cheap list copies), string building + disk write off the main thread. */
    void save() {
        dirty = false;
        List<Object[]> snap = new ArrayList<>();
        synchronized (all) {
            for (Group g : all) snap.add(new Object[]{g.type, g.regrowAt, new ArrayList<>(g.pos), new ArrayList<>(g.data), new ArrayList<>(g.orig)});
        }
        Runnable job = () -> {
            List<String> out = new ArrayList<>(snap.size());
            for (Object[] e : snap) {
                @SuppressWarnings("unchecked") List<int[]> pos = (List<int[]>) e[2];
                @SuppressWarnings("unchecked") List<String> data = (List<String>) e[3];
                @SuppressWarnings("unchecked") List<String> orig = (List<String>) e[4];
                StringBuilder sb = new StringBuilder();
                sb.append(e[0]).append('|').append(e[1]).append('|');
                for (int i = 0; i < pos.size(); i++) {
                    int[] p = pos.get(i);
                    if (i > 0) sb.append('#');
                    sb.append(p[0]).append(' ').append(p[1]).append(' ').append(p[2]).append(' ').append(data.get(i)).append(' ').append(orig.get(i));
                }
                out.add(sb.toString());
            }
            synchronized (file) {
                try { Files.write(file.toPath(), out, StandardCharsets.UTF_8); } catch (Exception ex) { plugin.getLogger().warning("Could not save gather.txt: " + ex); }
            }
        };
        if (plugin.isEnabled()) Bukkit.getScheduler().runTaskAsynchronously(plugin, job); else job.run();
    }

    private void load() {
        World w = plugin.getMapWorld();
        if (w == null || !file.exists()) return;
        // parse off the main thread, then finish setup in small batches on the main thread
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            final java.util.ArrayDeque<Group> parsed = new java.util.ArrayDeque<>();
            try {
                for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                    int p1 = line.indexOf('|');
                    if (p1 < 0) continue;
                    int p2 = line.indexOf('|', p1 + 1);
                    if (p2 < 0) continue;
                    Group g = new Group(line.substring(0, p1));
                    g.regrowAt = Long.parseLong(line.substring(p1 + 1, p2));
                    String rest = line.substring(p2 + 1);
                    int i = 0, n = rest.length();
                    while (i <= n) {
                        int j = rest.indexOf('#', i);
                        if (j < 0) j = n;
                        String[] t = rest.substring(i, j).split(" ");
                        i = j + 1;
                        if (t.length < 5) continue;
                        int x = Integer.parseInt(t[0]), y = Integer.parseInt(t[1]), z = Integer.parseInt(t[2]);
                        g.pos.add(new int[]{x, y, z}); g.data.add(t[3]); g.orig.add(t[4]); g.keys.add(key(x, y, z));
                    }
                    if (g.pos.size() >= 2) parsed.add(g);
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("Could not read gather.txt: " + ex);
            }
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, new Runnable() {
                public void run() {
                    long end = System.nanoTime() + 20_000_000L;
                    while (!parsed.isEmpty() && System.nanoTime() < end) {
                        Group g = parsed.poll();
                        try {
                            finishSetup(g);
                            if (g.regrowAt == 0) activate(w, g);
                            synchronized (all) { all.add(g); }
                        } catch (Exception ex) { plugin.getLogger().warning("gather group failed: " + ex); }
                    }
                    if (!parsed.isEmpty() && plugin.isEnabled()) Bukkit.getScheduler().runTaskLater(plugin, this, 1L);
                }
            });
        });
    }
}
