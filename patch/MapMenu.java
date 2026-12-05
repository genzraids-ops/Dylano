package net.genzraid.map;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.Material;
import java.util.List;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Full-screen picture map: a chest-menu whose title is a big picture from the resource pack. Click a place twice to teleport. */
public final class MapMenu implements Listener {
    static final double SPAN = 19200.0;
    static final double S = 216.0;
    static final String DEFAULT_URL = "https:" + "/" + "/raw.githubusercontent.com/genzraids-ops/Dylano/main/patch/genzmap_pack.zip";
    static final String PACK_HASH = "bc51e127012d9be48e5a14ad80bb4819e8a782a5";
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("genzmap-pack".getBytes());

    private final GenzMapPlugin plugin;
    private final MapData md;
    private final BuildTracker builds;
    private final Set<UUID> loaded = new HashSet<>();
    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, String> selected = new HashMap<>();

    static final class Holder implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public MapMenu(GenzMapPlugin plugin, MapData md, BuildTracker builds) { this.plugin = plugin; this.md = md; this.builds = builds; }

    public void open(Player p) {
        UUID u = p.getUniqueId();
        if (!plugin.getConfig().getBoolean("send-pack", false)) { show(p); return; }
        if (loaded.contains(u)) { show(p); return; }
        pending.add(u);
        p.sendMessage(Component.text("Kaart wordt geladen... klik op Accepteren als Minecraft om de resourcepack vraagt.", NamedTextColor.YELLOW));
        String url = plugin.getConfig().getString("pack-url", DEFAULT_URL);
        p.setResourcePack(PACK_ID, url, plugin.getConfig().getString("pack-hash", PACK_HASH), Component.text("Genzraid kaart"), false);
    }

    /** The map picture is 8 x 8 font glyphs (each at most 128 px, Minecraft cannot draw bigger ones); this builds the title string. */
    static String title() {
        StringBuilder sb = new StringBuilder();
        sb.append('');
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) { sb.append((char) (0xE100 + r * 8 + c)); sb.append(''); }
            if (r < 7) sb.append('');
        }
        return sb.toString();
    }

    void show(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54, Component.text(title(), TextColor.color(0xFFFFFF)).font(Key.key("genzmap", "map")));
        h.inv = inv;
        selected.remove(p.getUniqueId());
        placeBuilds(inv);
        p.openInventory(inv);
    }

    /** Player buildings as door markers on the part of the map the top rows cover. */
    private void placeBuilds(Inventory inv) {
        if (builds == null) return;
        for (BuildTracker.Cell c : builds.top(60)) {
            double u = c.centerX() / SPAN + 0.5, v = c.centerZ() / SPAN + 0.5;
            double px = (88 - S / 2.0) + u * S, py = (117 - S / 2.0) + v * S;
            int col = (int) Math.round((px - 17) / 18.0), row = (int) Math.round((py - 27) / 18.0);
            if (col < 0 || col > 8 || row < 0 || row > 5) continue;
            int slot = row * 9 + col;
            if (inv.getItem(slot) != null) continue;
            ItemStack it = new ItemStack(Material.OAK_DOOR);
            ItemMeta im = it.getItemMeta();
            im.displayName(Component.text("Gebouw van " + c.owner, NamedTextColor.GOLD));
            im.lore(List.of(Component.text(c.count + " blokken geplaatst", NamedTextColor.GRAY), Component.text("Klik twee keer om erheen te gaan", NamedTextColor.YELLOW)));
            it.setItemMeta(im);
            inv.setItem(slot, it);
        }
    }

    private void handleBuildClick(Player p, int slot) {
        int col = slot % 9, row = slot / 9;
        double px = 17 + 18 * col, py = 27 + 18 * row;
        double bx = ((px - (88 - S / 2.0)) / S - 0.5) * SPAN, bz = ((py - (117 - S / 2.0)) / S - 0.5) * SPAN;
        BuildTracker.Cell best = null;
        double bd = 1e18;
        for (BuildTracker.Cell c : builds.top(60)) {
            double dd = Math.hypot(c.centerX() - bx, c.centerZ() - bz);
            if (dd < bd) { bd = dd; best = c; }
        }
        if (best == null || bd > 900) return;
        String key = "build:" + best.cx + "," + best.cz;
        UUID id = p.getUniqueId();
        if (key.equals(selected.get(id))) {
            World w = plugin.getMapWorld();
            if (w == null) return;
            int x = best.centerX(), z = best.centerZ();
            p.closeInventory();
            p.teleport(new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5));
            p.sendMessage(Component.text("Je bent bij het bouwwerk van " + best.owner + ".", NamedTextColor.GREEN));
        } else {
            selected.put(id, key);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            p.sendActionBar(Component.text("Gebouw van " + best.owner + "  -  klik nog een keer om te teleporteren", NamedTextColor.YELLOW));
        }
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                loaded.add(u);
                if (pending.remove(u)) Bukkit.getScheduler().runTask(plugin, () -> show(p));
            }
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> {
                if (pending.remove(u)) {
                    p.sendMessage(Component.text("De server-resourcepack is niet geladen (" + e.getStatus() + "). Heb je genzmap_pack zelf aangezet in je resourcepacks? Dan werkt de kaart toch. Anders: zet bij de serverlijst 'Server Resource Packs' op Aan.", NamedTextColor.RED));
                    Bukkit.getScheduler().runTask(plugin, () -> show(p));
                }
            }
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        loaded.remove(u); pending.remove(u); selected.remove(u);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) selected.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        if (raw < 0 || raw > 89) return;
        if (raw < 54 && e.getCurrentItem() != null && e.getCurrentItem().getType() == Material.OAK_DOOR && builds != null) { handleBuildClick(p, raw); return; }
        int col, cy;
        if (raw < 54) { col = raw % 9; cy = 27 + 18 * (raw / 9); }
        else if (raw < 81) { int i = raw - 54; col = i % 9; cy = 149 + 18 * (i / 9); }
        else { col = raw - 81; cy = 207; }
        double u = (17 + 18 * col - (88 - S / 2.0)) / S, v = (cy - (117 - S / 2.0)) / S;
        u = Math.max(0, Math.min(1, u)); v = Math.max(0, Math.min(1, v));
        double bx = (u - 0.5) * SPAN, bz = (v - 0.5) * SPAN;
        MapData.Monument best = null;
        double bd = 1e18;
        for (MapData.Monument m : md.monuments) {
            double dd = Math.hypot(m.x() - bx, m.z() - bz);
            if (dd < bd) { bd = dd; best = m; }
        }
        if (best == null || bd > 2800) { p.sendActionBar(Component.text("Hier is geen plek. Klik op een naam op de kaart.", NamedTextColor.GRAY)); return; }
        UUID id = p.getUniqueId();
        if (best.id().equals(selected.get(id))) {
            World w = plugin.getMapWorld();
            if (w == null) return;
            int x = best.x() + (best.r() > 0 ? Math.min(best.r() - 10, 25) : 10), z = best.z();
            Location to = new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5);
            p.closeInventory();
            p.teleport(to);
            p.sendMessage(Component.text("Je bent bij " + best.name() + ".", NamedTextColor.GREEN));
        } else {
            selected.put(id, best.id());
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            p.sendActionBar(Component.text(best.name() + "  -  klik nog een keer om te teleporteren", NamedTextColor.YELLOW));
        }
    }
}
