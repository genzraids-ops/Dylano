package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Small map in the lower right corner: the area around the player with their name and an arrow.
 * It is drawn in the action bar with glyphs from the resource pack (7 vertical strips of the picture).
 */
public final class Minimap {
    private static final int WIN = 56;            // window size in screen pixels
    private final GenzMapPlugin plugin;
    private final MapMenu menu;
    private final Set<UUID> off = new HashSet<>();
    private final Map<UUID, String> lastKey = new HashMap<>();
    private final Map<UUID, Long> lastSent = new HashMap<>();
    private int task = -1;

    public Minimap(GenzMapPlugin plugin, MapMenu menu) { this.plugin = plugin; this.menu = menu; }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 4L).getTaskId();
    }

    public void stop() { if (task != -1) Bukkit.getScheduler().cancelTask(task); }

    /** Toggle for one player; returns the new state (true = on). */
    public boolean toggle(Player p) {
        UUID u = p.getUniqueId();
        if (off.remove(u)) return true;
        off.add(u);
        lastKey.remove(u);
        p.sendActionBar(Component.empty());
        return false;
    }

    /** Pixel width of a name in the normal Minecraft font (close enough to put the map in the right place). */
    static int nameWidth(String s) {
        int w = 0;
        for (char c : s.toCharArray()) {
            switch (c) {
                case 'i', '!', '.', ',', ':', ';', '|' -> w += 2;
                case 'l' -> w += 3;
                case 'I', 't', '[', ']', ' ' -> w += 4;
                case 'f', 'k' -> w += 5;
                default -> w += 6;
            }
        }
        return w;
    }

    private void tick() {
        World w = plugin.getMapWorld();
        if (w == null || !plugin.getConfig().getBoolean("minimap", true)) return;
        long now = System.currentTimeMillis();
        for (Player p : w.getPlayers()) {
            UUID u = p.getUniqueId();
            if (off.contains(u) || menu.packProblem(u)) continue;
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof MapMenu.Holder) continue;
            Location l = p.getLocation();
            double px = (l.getX() / MapMenu.SPAN + 0.5) * 1024.0, py = (l.getZ() / MapMenu.SPAN + 0.5) * 1024.0;
            px = Math.max(0, Math.min(1023.9, px));
            py = Math.max(0, Math.min(1023.9, py));
            int c0 = Math.max(0, Math.min(57, (int) Math.round(px / 16.0 - 3.5)));
            int o = Math.max(0, Math.min(57, (int) Math.round(py / 16.0 - 3.5)));
            double mx = Math.max(0, Math.min(WIN - 0.1, (px - 16.0 * c0) * 0.5));
            int my = Math.max(0, Math.min(56, (int) Math.round((py - 16.0 * o) * 0.5)));
            int dir = MapMenu.dir8(l.getYaw());
            String key = c0 + "," + o + "," + (int) mx + "," + my + "," + dir;
            Long ls = lastSent.get(u);
            if (key.equals(lastKey.get(u)) && ls != null && now - ls < 1500) continue;
            lastKey.put(u, key);
            lastSent.put(u, now);
            p.sendActionBar(build(p.getName(), c0, o, (int) Math.round(mx), my, dir));
        }
        lastKey.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        lastSent.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    private Component build(String name, int c0, int o, int mx, int my, int dir) {
        int x0 = plugin.getConfig().getInt("minimap-x", 248);   // where the map starts, in pixels right of the screen centre
        int n = nameWidth(name), gap = 4;
        int lead = 2 * x0 + WIN - n - gap;
        StringBuilder a = new StringBuilder();
        MapMenu.spaces(a, lead);
        StringBuilder b = new StringBuilder();
        MapMenu.spaces(b, gap);
        for (int i = 0; i < 7; i++) { b.append((char) (0xE500 + o * 64 + c0 + i)); b.append((char) 0xE002); }
        MapMenu.spaces(b, -WIN);
        int at = Math.max(0, Math.min(WIN - 17, mx - 8));
        MapMenu.spaces(b, at);
        b.append((char) (0xF500 + dir * 57 + my));
        MapMenu.spaces(b, WIN - at - 17);
        return Component.text().color(NamedTextColor.WHITE)
                .append(Component.text(a.toString()).font(MapMenu.FONT))
                .append(Component.text(name))
                .append(Component.text(b.toString()).font(MapMenu.FONT))
                .build();
    }
}
