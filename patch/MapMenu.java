package net.genzraid.map;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Full-screen picture map: a chest-menu whose title is a big picture from the resource pack.
 * While it is open the player's own items are put away (and given back on close) so nothing covers the picture.
 * You cannot teleport from it. Press F (swap hands) in the map world, or type /map, to open it.
 */
public final class MapMenu implements Listener {
    static final double SPAN = 19200.0;
    /** Size of the picture in menu pixels, its left edge (container x) and top edge (container y). */
    static final double S = 264.0, LEFT = -44.0, TOP = -19.0;
    static final String DEFAULT_URL = "https:" + "/" + "/raw.githubusercontent.com/genzraids-ops/Dylano/main/patch/genzmap_pack.zip";
    static final String PACK_HASH = "df08b87391ff375d2d5e2ce4eca19ae425b25a2d";
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("genzmap-pack".getBytes());
    static final Key FONT = Key.key("genzmap", "map");

    private final GenzMapPlugin plugin;
    private final MapData md;
    private final BuildTracker builds;
    private final Set<UUID> loaded = new HashSet<>();
    private final Set<UUID> pending = new HashSet<>();
    private final Set<UUID> declined = new HashSet<>();
    private final Map<UUID, ItemStack[]> stash = new HashMap<>();

    static final class Holder implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public MapMenu(GenzMapPlugin plugin, MapData md, BuildTracker builds) { this.plugin = plugin; this.md = md; this.builds = builds; }

    boolean packProblem(UUID u) { return declined.contains(u); }

    public void open(Player p) {
        UUID u = p.getUniqueId();
        if (!plugin.getConfig().getBoolean("send-pack", false)) { show(p); return; }
        if (loaded.contains(u)) { show(p); return; }
        pending.add(u);
        p.sendMessage(Component.text("Kaart wordt geladen... klik op Accepteren als Minecraft om de resourcepack vraagt.", NamedTextColor.YELLOW));
        String url = plugin.getConfig().getString("pack-url", DEFAULT_URL);
        p.setResourcePack(PACK_ID, url, plugin.getConfig().getString("pack-hash", PACK_HASH), Component.text("Genzraid kaart"), false);
    }

    // ---- shared helpers for the font (also used by the minimap) ----

    /** Appends invisible spaces that move the cursor by n pixels (negative = back). */
    static void spaces(StringBuilder sb, int n) {
        int base = n >= 0 ? 0xE010 : 0xE020;
        int a = Math.abs(n);
        while (a >= 256) { sb.append((char) (base + 8)); a -= 256; }
        for (int i = 7; i >= 0; i--) if ((a & (1 << i)) != 0) sb.append((char) (base + i));
    }

    /** 0 = north, 1 = north-east, ... clockwise, from the player's yaw. */
    static int dir8(float yaw) {
        double r = Math.toRadians(yaw);
        double dx = -Math.sin(r), dz = Math.cos(r);
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        return (((int) Math.round(deg / 45.0)) % 8 + 8) % 8;
    }

    /** The picture is 8 x 8 font glyphs of 33 px; then the (small) arrow of the player is put on the right spot. */
    static String title(double bx, double bz, int dir) {
        StringBuilder sb = new StringBuilder();
        sb.append((char) 0xE001);
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) { sb.append((char) (0xE100 + r * 8 + c)); sb.append((char) 0xE002); }
            sb.append((char) 0xE003);
        }
        double u = Math.max(0.0, Math.min(1.0, bx / SPAN + 0.5)), v = Math.max(0.0, Math.min(1.0, bz / SPAN + 0.5));
        int k = Math.max(8, Math.min(89, (int) Math.round(v * 88.0)));
        spaces(sb, (int) Math.round(u * S - 10.0));
        sb.append((char) (0xE200 + dir * 90 + k));
        return sb.toString();
    }

    void show(Player p) {
        if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) p.closeInventory();
        Location l = p.getLocation();
        Holder h = new Holder();
        String t = title(l.getX(), l.getZ(), dir8(l.getYaw()));
        Inventory inv = Bukkit.createInventory(h, 54, Component.text(t, TextColor.color(0xFFFFFF)).font(FONT));
        h.inv = inv;
        placeBuilds(inv);
        putAway(p);
        p.openInventory(inv);
    }

    // ---- put the player's own items away while the map is open ----

    private File stashFile(UUID u) { return new File(new File(plugin.getDataFolder(), "stash"), u + ".yml"); }

    private void putAway(Player p) {
        UUID u = p.getUniqueId();
        if (stash.containsKey(u)) return;
        ItemStack[] items = p.getInventory().getStorageContents().clone();
        stash.put(u, items);
        try {
            File f = stashFile(u);
            f.getParentFile().mkdirs();
            YamlConfiguration y = new YamlConfiguration();
            y.set("items", java.util.Arrays.asList(items));
            y.save(f);
        } catch (Exception ex) { plugin.getLogger().warning("Could not save inventory backup: " + ex); }
        p.getInventory().setStorageContents(new ItemStack[items.length]);
    }

    private void giveBack(Player p) {
        UUID u = p.getUniqueId();
        ItemStack[] saved = stash.remove(u);
        if (saved == null) return;
        ItemStack[] now = p.getInventory().getStorageContents();
        if (p.isDead()) {
            for (ItemStack it : saved) if (it != null) p.getWorld().dropItemNaturally(p.getLocation(), it);
        } else {
            p.getInventory().setStorageContents(saved);
            for (ItemStack it : now) {
                if (it == null) continue;
                for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
            }
        }
        stashFile(u).delete();
    }

    /** Called when the plugin is switched off: nobody may keep an empty inventory. */
    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) p.closeInventory();
            giveBack(p);
        }
    }

    /** Backup from a crash: give the items back when the player comes back. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        File f = stashFile(p.getUniqueId());
        if (!f.exists() || stash.containsKey(p.getUniqueId())) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            List<?> l = y.getList("items");
            if (l != null) {
                ItemStack[] saved = new ItemStack[l.size()];
                for (int i = 0; i < saved.length; i++) saved[i] = (ItemStack) l.get(i);
                stash.put(p.getUniqueId(), saved);
                giveBack(p);
                p.sendMessage(Component.text("Je spullen zijn teruggezet.", NamedTextColor.GREEN));
            }
        } catch (Exception ex) { plugin.getLogger().warning("Could not restore inventory backup: " + ex); }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && stash.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    /** F (swap hands) opens the map in the map world. */
    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (!plugin.getConfig().getBoolean("open-with-f", true)) return;
        Player p = e.getPlayer();
        if (plugin.getMapWorld() == null || !p.getWorld().equals(plugin.getMapWorld())) return;
        e.setCancelled(true);
        open(p);
    }

    /** Markers on the picture (information only): red dots for player bases (cupboards), gold dots for named places. */
    private void placeBuilds(Inventory inv) {
        // monuments / builds from meta.json: red dots
        for (MapData.Monument mo : md.places) {
            if (!"monument".equals(mo.type())) continue;
            mark(inv, mo.x(), mo.z(), Material.RED_DYE, Component.text(mo.name(), NamedTextColor.RED), null);
        }
        // player bases = cupboards (kept by the cupboard script in Skript variables)
        org.bukkit.World mw = plugin.getMapWorld();
        if (mw != null) {
            Object ids = BlockGuard.sk("cb::ids::" + mw.getName().toLowerCase() + "::*");
            if (ids instanceof Map<?, ?> m) {
                for (Object idv : m.values()) {
                    String id = String.valueOf(idv);
                    Object x = BlockGuard.sk("cb::" + id + "::x"), z = BlockGuard.sk("cb::" + id + "::z");
                    if (!(x instanceof Number) || !(z instanceof Number)) continue;
                    String name = "unknown";
                    try {
                        String own = String.valueOf(BlockGuard.sk("cb::" + id + "::owner"));
                        String nm = Bukkit.getOfflinePlayer(UUID.fromString(own)).getName();
                        if (nm != null) name = nm;
                    } catch (Exception ignored) { }
                    mark(inv, ((Number) x).doubleValue(), ((Number) z).doubleValue(), Material.YELLOW_DYE,
                            Component.text("(Player Base) " + name, NamedTextColor.YELLOW), null);
                }
            }
        }
    }

    private void mark(Inventory inv, double wx, double wz, Material mat, Component name, String lore) {
        double u = wx / SPAN + 0.5, v = wz / SPAN + 0.5;
        double px = LEFT + u * S, py = TOP + v * S;
        int col = (int) Math.round((px - 17) / 18.0), row = (int) Math.round((py - 27) / 18.0);
        if (col < 0 || col > 8 || row < 0 || row > 5) return;
        int slot = row * 9 + col;
        if (inv.getItem(slot) != null) return;
        ItemStack it = new ItemStack(mat);
        ItemMeta im = it.getItemMeta();
        im.displayName(name);
        try {
            if (mat == Material.YELLOW_DYE) im.setItemModel(new org.bukkit.NamespacedKey("genzmap", "player_dot"));
            else if (mat == Material.RED_DYE) im.setItemModel(new org.bukkit.NamespacedKey("genzmap", "monument_dot"));
        } catch (Throwable ignored) { }
        if (lore != null) im.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        it.setItemMeta(im);
        inv.setItem(slot, it);
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                loaded.add(u);
                declined.remove(u);
                if (pending.remove(u)) Bukkit.getScheduler().runTask(plugin, () -> show(p));
            }
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> {
                declined.add(u);
                if (pending.remove(u)) {
                    p.sendMessage(Component.text("The server resource pack is not loaded (" + e.getStatus() + "). Set 'Server Resource Packs' to Enabled in the server list.", NamedTextColor.RED));
                    Bukkit.getScheduler().runTask(plugin, () -> show(p));
                }
            }
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        giveBack(p);
        loaded.remove(u); pending.remove(u); declined.remove(u);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Holder && e.getPlayer() instanceof Player p) giveBack(p);
    }

    /** Clicking does nothing: you cannot teleport from the map. */
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
