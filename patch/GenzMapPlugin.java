package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class GenzMapPlugin extends JavaPlugin implements Listener {
    private MapData md;
    private MapGenerator gen;
    private World world;
    private BufferedImage mapImg;
    private MapView view;
    private NamespacedKey mapKey;
    private final Map<UUID, Integer> zoom = new HashMap<>();
    private final Map<String, String> gangs = new HashMap<>();
    private File gangFile;
    private MapMenu menu;
    private BuildTracker builds;
    private TreeManager trees;
    private NodeManager nodes;
    private Gather gather;
    private Wildlife wild;
    private Vitals vitals;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        mapKey = new NamespacedKey(this, "genzmap");
        gangFile = new File(getDataFolder(), "gangs.yml");
        loadGangs();
        File dir = new File(getDataFolder(), "data");
        try {
            md = MapData.load(dir);
            mapImg = ImageIO.read(new File(dir, "map.jpg"));
            gen = new MapGenerator(md);
        } catch (Exception e) {
            getLogger().warning("No full map data in " + dir + " (" + e + "); using the low-resolution map built into the jar.");
            try (java.io.InputStream in = getResource("lowres.bin")) {
                md = MapData.loadEmbedded(in);
                mapImg = md.preview();
                gen = new MapGenerator(md);
            } catch (Exception e2) {
                getLogger().severe("Could not load embedded map data: " + e2);
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        if (md != null) {
            builds = new BuildTracker(this);
            getServer().getPluginManager().registerEvents(builds, this);
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> builds.save(), 6000L, 6000L);
            trees = new TreeManager(this);
            getServer().getPluginManager().registerEvents(trees, this);
            nodes = new NodeManager(this, trees);
            getServer().getPluginManager().registerEvents(nodes, this);
            BlockGuard guard = new BlockGuard(this, trees);
            getServer().getPluginManager().registerEvents(guard, this);
            vitals = new Vitals(this);
            getServer().getPluginManager().registerEvents(vitals, this);
            Bukkit.getCommandMap().register("genzmap", new Vitals.Cmd(vitals));
            wild = new Wildlife(this);
            getServer().getPluginManager().registerEvents(wild, this);
            gather = new Gather(this);
            getServer().getPluginManager().registerEvents(gather, this);
            Bukkit.getCommandMap().register("genzmap", new PlaceCommand(this, guard, gather, wild));
            SulfurItems.register(this);
            getServer().getPluginManager().registerEvents(new CraftMenus(this), this);
            menu = new MapMenu(this, md, builds);
            getServer().getPluginManager().registerEvents(menu, this);
        }
        // create/load the world once the server finished starting
        Bukkit.getScheduler().runTask(this, this::loadWorld);
    }

    private void loadWorld() {
        if (md == null) return;
        WorldCreator wc = new WorldCreator(getConfig().getString("world", "genzmap"));
        wc.generator(gen);
        wc.biomeProvider(new MapBiomeProvider(md));
        wc.generateStructures(false);
        world = wc.createWorld();
        if (world == null) { getLogger().severe("World creation failed"); return; }
        world.getWorldBorder().setCenter(0, 0);
        world.getWorldBorder().setSize(2.0 * md.half);
        Location sp = gen.getFixedSpawnLocation(world, null);
        world.setSpawnLocation(sp);
        attachMap();
        getLogger().info("World '" + world.getName() + "' ready (" + (2 * md.half) + " x " + (2 * md.half) + " blocks).");
    }

    @Override
    public void onDisable() {
        if (menu != null) menu.shutdown();
        if (builds != null) builds.save();
        if (trees != null) trees.save();
        if (nodes != null) nodes.save();
        if (gather != null) gather.save();
        if (wild != null) wild.shutdown();
        if (vitals != null) vitals.shutdown();
    }

    public World getMapWorld() { return world; }
    public int getZoom(UUID u) { return zoom.getOrDefault(u, 0); }
    public String getGang(String player) { return gangs.get(player.toLowerCase(Locale.ROOT)); }

    private void loadGangs() {
        gangs.clear();
        if (!gangFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(gangFile);
        for (String k : y.getKeys(false)) gangs.put(k, y.getString(k));
    }

    private void saveGangs() {
        YamlConfiguration y = new YamlConfiguration();
        gangs.forEach(y::set);
        try { y.save(gangFile); } catch (Exception e) { getLogger().warning("gangs.yml: " + e); }
    }

    /** Re-attach our renderer to the shared map (map ids survive restarts, renderers do not). */
    private void attachMap() {
        int id = getConfig().getInt("mapId", -1);
        if (id < 0) return;
        MapView v = Bukkit.getMap(id);
        if (v == null) return;
        setupView(v);
    }

    private void setupView(MapView v) {
        for (MapRenderer r : new ArrayList<>(v.getRenderers())) v.removeRenderer(r);
        v.addRenderer(new GenzMapRenderer(this, md, mapImg));
        v.setTrackingPosition(false);
        v.setUnlimitedTracking(false);
        v.setLocked(true);
        view = v;
    }

    private ItemStack mapItem() {
        if (view == null) {
            MapView v = Bukkit.createMap(world);
            setupView(v);
            getConfig().set("mapId", v.getId());
            saveConfig();
        }
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        MapMeta mm = (MapMeta) it.getItemMeta();
        mm.setMapView(view);
        mm.displayName(Component.text("Genzraid Map", NamedTextColor.GOLD));
        mm.lore(List.of(Component.text("Shift + right-click: zoom", NamedTextColor.GRAY),
                Component.text("Blue markers: your gang", NamedTextColor.GRAY)));
        mm.getPersistentDataContainer().set(mapKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(mm);
        return it;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!e.getPlayer().isSneaking()) return;
        ItemStack it = e.getItem();
        if (it == null || it.getType() != Material.FILLED_MAP || !it.hasItemMeta()) return;
        if (!it.getItemMeta().getPersistentDataContainer().has(mapKey, PersistentDataType.BYTE)) return;
        e.setCancelled(true);
        cycleZoom(e.getPlayer(), -1);
    }

    private void cycleZoom(Player p, int to) {
        int l = to >= 0 ? to : (getZoom(p.getUniqueId()) + 1) % GenzMapRenderer.SPANS.length;
        zoom.put(p.getUniqueId(), l);
        String[] names = {"Whole island", "Region", "Close-up"};
        p.sendActionBar(Component.text("Map zoom: " + names[l], NamedTextColor.YELLOW));
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName().toLowerCase(Locale.ROOT)) {
            case "gotomapp" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                if (world == null) { p.sendMessage(Component.text("The map world is not loaded (check the console).", NamedTextColor.RED)); return true; }
                Location to;
                if (a.length == 0) to = gen.getFixedSpawnLocation(world, null);
                else {
                    MapData.Monument m = md.find(String.join("_", a));
                    if (m == null) { p.sendMessage(Component.text("Unknown place. Try /gotomapp outpost", NamedTextColor.RED)); return true; }
                    int x = m.x() + (m.r() > 0 ? Math.min(m.r() - 10, 25) : 10), z = m.z();
                    to = new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5);
                }
                p.teleport(to);
                p.sendMessage(Component.text("Welcome to the Genzraid map.", NamedTextColor.GREEN));
            }
            case "map" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                if (world == null) { p.sendMessage(Component.text("The map world is not loaded.", NamedTextColor.RED)); return true; }
                if (a.length >= 1 && a[0].equalsIgnoreCase("builds") && builds != null) {
                    List<BuildTracker.Cell> l = builds.top(10);
                    if (l.isEmpty()) { p.sendMessage(Component.text("Er zijn nog geen bouwwerken van spelers.", NamedTextColor.GRAY)); return true; }
                    p.sendMessage(Component.text("Bouwwerken van spelers:", NamedTextColor.GOLD));
                    for (BuildTracker.Cell bc : l)
                        p.sendMessage(Component.text(" - " + bc.owner + " (" + bc.count + " blokken) rond x " + bc.centerX() + ", z " + bc.centerZ(), NamedTextColor.YELLOW));
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("open") && menu != null) { menu.show(p); return true; }
                if (menu != null) menu.open(p);
            }
            case "mapgang" -> {
                if (a.length < 2) { s.sendMessage("Usage: /mapgang <player> <gang|none>"); return true; }
                String k = a[0].toLowerCase(Locale.ROOT);
                if (a[1].equalsIgnoreCase("none")) gangs.remove(k); else gangs.put(k, a[1]);
                saveGangs();
                s.sendMessage("Map gang of " + a[0] + ": " + a[1]);
            }
            default -> { return false; }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (c.getName().equalsIgnoreCase("gotomapp") && md != null && a.length == 1) {
            for (MapData.Monument m : md.monuments) if (m.id().startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(m.id());
        } else if (c.getName().equalsIgnoreCase("map") && a.length == 1) { out.add("builds"); out.add("open"); }
        return out;
    }
}
