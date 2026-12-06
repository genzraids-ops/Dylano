package net.genzraid.map;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.LeavesDecayEvent;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.PriorityBlockingQueue;

/**
 * Trees in the map world: when a tree is chopped, its leaves fall off quickly (much faster than vanilla),
 * and every broken log / leaf block grows back after a fixed time (default 20 minutes).
 */
public final class TreeManager implements Listener {
    private static final class Entry {
        final long at; final String world; final int x, y, z; final String data;
        Entry(long at, String world, int x, int y, int z, String data) { this.at = at; this.world = world; this.x = x; this.y = y; this.z = z; this.data = data; }
    }

    private final GenzMapPlugin plugin;
    private final File file;
    private final long regrowMs;
    private final PriorityBlockingQueue<Entry> queue = new PriorityBlockingQueue<>(64, (a, b) -> Long.compare(a.at, b.at));
    private final Set<Long> placed = new HashSet<>();            // log/leaf blocks put down by players (these do not grow back)
    private final Map<Long, int[]> pendingScan = new HashMap<>();  // 16x16 column -> last broken log position
    private final Random rnd = new Random();

    TreeManager(GenzMapPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "tree_regrow.txt");
        this.regrowMs = Math.max(1L, plugin.getConfig().getLong("tree-regrow-minutes", 20L)) * 60_000L;
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::restoreDue, 200L, 200L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::save, 6000L, 6000L);
    }

    private static boolean isTree(Material m) { return Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m); }

    private static long pos(Block b) {
        return ((long) (b.getX() + 33554432) & 0x3FFFFFF) | (((long) (b.getY() + 2048) & 0xFFF) << 26) | (((long) (b.getZ() + 33554432) & 0x3FFFFFF) << 38);
    }

    private boolean inMap(Block b) {
        World w = plugin.getMapWorld();
        return w != null && b.getWorld().equals(w);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (inMap(b) && isTree(b.getType())) placed.add(pos(b));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!inMap(b) || !isTree(b.getType())) return;
        if (placed.remove(pos(b))) return;
        record(b);
        if (Tag.LOGS.isTagged(b.getType())) scheduleScan(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        Block b = e.getBlock();
        if (inMap(b) && !placed.remove(pos(b))) record(b);
    }

    /** Puts a block back at the given place after delayMs (used for resource nodes). */
    void schedule(String world, int x, int y, int z, String data, long delayMs) {
        queue.add(new Entry(System.currentTimeMillis() + delayMs, world, x, y, z, data));
    }

    private void record(Block b) {
        queue.add(new Entry(System.currentTimeMillis() + regrowMs, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), b.getBlockData().getAsString()));
    }

    private void scheduleScan(Block b) {
        long ck = ((long) (b.getX() >> 4) << 32) ^ ((b.getZ() >> 4) & 0xffffffffL);
        boolean first = !pendingScan.containsKey(ck);
        pendingScan.put(ck, new int[]{b.getX(), b.getY(), b.getZ()});
        if (!first) return;
        World w = b.getWorld();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            int[] p = pendingScan.remove(ck);
            if (p != null) decayAround(w, p[0], p[1], p[2]);
        }, 8L);
    }

    /** Leaves with no log within 6 leaf-steps fall off after 0.3 to 2.5 seconds. */
    private void decayAround(World w, int cx, int cy, int cz) {
        final int R = 9, S = 6, T = R + S;
        Map<Long, Integer> dist = new HashMap<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        for (int x = cx - T; x <= cx + T; x++) for (int y = cy - T; y <= cy + T; y++) for (int z = cz - T; z <= cz + T; z++) {
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            if (Tag.LOGS.isTagged(w.getBlockAt(x, y, z).getType())) { dist.put(k(x, y, z), 0); q.add(new int[]{x, y, z}); }
        }
        int[][] d6 = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!q.isEmpty()) {
            int[] c = q.poll();
            int dd = dist.get(k(c[0], c[1], c[2]));
            if (dd >= S) continue;
            for (int[] o : d6) {
                int x = c[0] + o[0], y = c[1] + o[1], z = c[2] + o[2];
                long kk = k(x, y, z);
                if (dist.containsKey(kk) || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
                if (!Tag.LEAVES.isTagged(w.getBlockAt(x, y, z).getType())) continue;
                dist.put(kk, dd + 1);
                q.add(new int[]{x, y, z});
            }
        }
        List<Block> falling = new ArrayList<>();
        for (int x = cx - R; x <= cx + R; x++) for (int y = cy - R; y <= cy + R; y++) for (int z = cz - R; z <= cz + R; z++) {
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block b = w.getBlockAt(x, y, z);
            if (Tag.LEAVES.isTagged(b.getType()) && !dist.containsKey(k(x, y, z)) && !placed.contains(pos(b))) falling.add(b);
        }
        for (Block b : falling) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!Tag.LEAVES.isTagged(b.getType())) return;
                record(b);
                b.breakNaturally();
            }, 6L + rnd.nextInt(45));
        }
    }

    private static long k(int x, int y, int z) {
        return ((long) (x + 33554432) & 0x3FFFFFF) | (((long) (y + 2048) & 0xFFF) << 26) | (((long) (z + 33554432) & 0x3FFFFFF) << 38);
    }

    private void restoreDue() {
        long now = System.currentTimeMillis();
        int budget = 400;
        List<Entry> retry = new ArrayList<>();
        while (budget > 0) {
            Entry en = queue.peek();
            if (en == null || en.at > now) break;
            queue.poll();
            budget--;
            World w = Bukkit.getWorld(en.world);
            if (w == null) continue;
            if (!w.isChunkLoaded(en.x >> 4, en.z >> 4)) { retry.add(new Entry(now + 60_000L, en.world, en.x, en.y, en.z, en.data)); continue; }
            Block b = w.getBlockAt(en.x, en.y, en.z);
            Material m = b.getType();
            boolean free = m.isAir() || m == Material.SHORT_GRASS || m == Material.TALL_GRASS || m == Material.FERN || m == Material.SNOW
                    || m == Material.OAK_SAPLING || m == Material.BIRCH_SAPLING || m == Material.STICK || m == Material.DANDELION || m == Material.POPPY;
            if (!free) continue; // something else is here now: skip
            boolean busy = false;
            for (org.bukkit.entity.Player p : w.getPlayers()) {
                org.bukkit.Location l = p.getLocation();
                if (Math.abs(l.getBlockX() - en.x) <= 1 && Math.abs(l.getBlockZ() - en.z) <= 1 && l.getBlockY() >= en.y - 2 && l.getBlockY() <= en.y + 1) { busy = true; break; }
            }
            if (busy) { retry.add(new Entry(now + 30_000L, en.world, en.x, en.y, en.z, en.data)); continue; }
            try {
                BlockData bd = Bukkit.createBlockData(en.data);
                if (bd instanceof Leaves lv) lv.setPersistent(true);
                b.setBlockData(bd, false);
                BlockGuard.markPlaced(b);
            } catch (IllegalArgumentException ignored) { }
        }
        queue.addAll(retry);
    }

    void save() {
        try {
            List<String> out = new ArrayList<>();
            for (Entry e : queue) out.add(e.at + "|" + e.world + "|" + e.x + "|" + e.y + "|" + e.z + "|" + e.data);
            Files.write(file.toPath(), out, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not save tree_regrow.txt: " + ex);
        }
    }

    private void load() {
        if (!file.exists()) return;
        try {
            List<Entry> list = new ArrayList<>();
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.split(java.util.regex.Pattern.quote("|"), 6);
                if (p.length < 6) continue;
                list.add(new Entry(Long.parseLong(p[0]), p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), p[5]));
            }
            queue.addAll(list);
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not read tree_regrow.txt: " + ex);
        }
    }
}
