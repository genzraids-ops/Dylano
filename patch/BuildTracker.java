package net.genzraid.map;

import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers where players build (blocks placed per 64x64 area) so /map can show those places. */
public final class BuildTracker implements Listener {
    static final int CELL = 64;
    static final int MIN_BLOCKS = 12;

    static final class Cell {
        final int cx, cz;
        volatile String owner;
        volatile int count;
        volatile long last;
        Cell(int cx, int cz, String owner, int count, long last) { this.cx = cx; this.cz = cz; this.owner = owner; this.count = count; this.last = last; }
        int centerX() { return cx * CELL + CELL / 2; }
        int centerZ() { return cz * CELL + CELL / 2; }
    }

    private final GenzMapPlugin plugin;
    private final File file;
    private final Map<Long, Cell> cells = new ConcurrentHashMap<>();
    private volatile boolean dirty;

    BuildTracker(GenzMapPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "builds.yml");
        load();
    }

    private static long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xffffffffL); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        World w = plugin.getMapWorld();
        if (w == null || !e.getBlock().getWorld().equals(w)) return;
        int cx = Math.floorDiv(e.getBlock().getX(), CELL), cz = Math.floorDiv(e.getBlock().getZ(), CELL);
        Cell c = cells.computeIfAbsent(key(cx, cz), k -> new Cell(cx, cz, e.getPlayer().getName(), 0, 0));
        c.count++;
        c.last = System.currentTimeMillis();
        dirty = true;
    }

    /** Areas with enough placed blocks, biggest first. */
    List<Cell> top(int limit) {
        List<Cell> out = new ArrayList<>();
        for (Cell c : cells.values()) if (c.count >= MIN_BLOCKS) out.add(c);
        out.sort(Comparator.comparingInt((Cell c) -> c.count).reversed());
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    Cell get(int cx, int cz) {
        Cell c = cells.get(key(cx, cz));
        return c != null && c.count >= MIN_BLOCKS ? c : null;
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String s : y.getStringList("cells")) {
            try {
                String[] p = s.split(";");
                int cx = Integer.parseInt(p[0]), cz = Integer.parseInt(p[1]);
                cells.put(key(cx, cz), new Cell(cx, cz, p[2], Integer.parseInt(p[3]), Long.parseLong(p[4])));
            } catch (Exception ignored) { }
        }
    }

    void save() {
        if (!dirty) return;
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        List<String> l = new ArrayList<>();
        for (Cell c : cells.values()) if (c.count >= 3) l.add(c.cx + ";" + c.cz + ";" + c.owner + ";" + c.count + ";" + c.last);
        y.set("cells", l);
        try { y.save(file); } catch (Exception ex) { plugin.getLogger().warning("builds.yml: " + ex); }
    }
}
