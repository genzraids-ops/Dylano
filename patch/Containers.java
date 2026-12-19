package net.genzraid.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.nio.file.Files;
import org.bukkit.util.Vector;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Crates and barrels that spawn along the paths and around them: Oil Barrels (red, blue), Loot Crates, Heal Crates, Food Crates,
 * Toolboxes and the rare Elite Crate at monuments. Opening one shows a chest menu that reveals the loot slot by slot.
 * A box that was emptied disappears at once, every box disappears after 35 minutes at the latest.
 */
public final class Containers implements Listener {
    enum Type {
        BARREL_RED("barrel_red", "Oil Barrel", 0.62, 0.92, 3, 6, 18),
        BARREL_BLUE("barrel_blue", "Oil Barrel", 0.62, 0.92, 3, 6, 14),
        LOOT("crate_loot", "Loot Crate", 0.9, 0.95, 4, 8, 22),
        HEAL("crate_heal", "Heal Crate", 0.9, 0.95, 2, 4, 8),
        FOOD("crate_food", "Food Crate", 0.9, 0.7, 3, 6, 13),
        TOOLBOX("toolbox", "Toolbox", 0.8, 0.55, 2, 5, 10),
        ELITE("crate_elite", "Elite Crate", 0.95, 0.5, 3, 6, 0);
        final String model, title;
        final double w, h;
        final int lo, hi, weight;
        Type(String model, String title, double w, double h, int lo, int hi, int weight) { this.model = model; this.title = title; this.w = w; this.h = h; this.lo = lo; this.hi = hi; this.weight = weight; }
    }

    private static final class Box {
        Type type; Location at; long born; boolean animating; UUID viewer;
        final ItemStack[] items = new ItemStack[27];
        final boolean[] shown = new boolean[27];
        UUID interaction, display;
        boolean generated;
    }

    private static final class Holder implements InventoryHolder {
        final Box box; Inventory inv;
        Holder(Box b) { box = b; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final long LIFE_MS = 35L * 60_000L;
    private static final String TAG = "gzbox";

    private final GenzMapPlugin plugin;
    private final MapData md;
    private final Vitals vitals;
    private final Random rnd = new Random();
    private final Map<UUID, Box> boxes = new HashMap<>();   // by interaction entity id
    private final List<double[][]> paths = new ArrayList<>();
    private final List<int[]> elite = new ArrayList<>();    // x, z, r
    private final File cfgFile;
    private YamlConfiguration cfg;
    private final NamespacedKey drinkKey;
    private boolean models = true;
    private int perPlayer = 10, cap = 120;

    Containers(GenzMapPlugin plugin, MapData md, Vitals vitals) {
        this.plugin = plugin; this.md = md; this.vitals = vitals;
        this.drinkKey = new NamespacedKey(plugin, "drink");
        Blueprints.init(plugin);
        cfgFile = new File(plugin.getDataFolder(), "containers.yml");
        loadConfig();
        loadPaths();
        Bukkit.getScheduler().runTaskTimer(plugin, this::spawnTick, 200L, 100L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::lifeTick, 400L, 400L);
        register("crate", this::crateCmd);
        register("blueprint", this::blueprintCmd);
    }

    // ------------------------------------------------------------------ config

    private void loadConfig() {
        cfg = YamlConfiguration.loadConfiguration(cfgFile);
        models = cfg.getBoolean("models", true);
        perPlayer = cfg.getInt("per-player", 10);
        cap = cfg.getInt("max-total", 120);
        elite.clear();
        List<?> es = cfg.getList("elite-spots");
        if (es != null) {
            for (Object o : es) if (o instanceof List<?> l && l.size() >= 3) elite.add(new int[]{((Number) l.get(0)).intValue(), ((Number) l.get(1)).intValue(), ((Number) l.get(2)).intValue()});
        }
        if (elite.isEmpty() && md != null) {
            for (MapData.Monument m : md.places) {
                String t = m.type() == null ? "" : m.type().toLowerCase(Locale.ROOT);
                if (t.contains("monument")) elite.add(new int[]{m.x(), m.z(), Math.max(30, m.r())});
            }
            if (elite.isEmpty()) for (MapData.Monument m : md.monuments) elite.add(new int[]{m.x(), m.z(), Math.max(30, m.r())});
        }
        if (!cfgFile.exists()) {
            cfg.set("models", true); cfg.set("per-player", 10); cfg.set("max-total", 120);
            cfg.set("elite-spots", null);
            try { cfg.save(cfgFile); } catch (Exception ignored) { }
        }
    }

    /** data/paths.json: {"paths": [[[x,z],[x,z],...], ...]} in block coordinates. */
    private void loadPaths() {
        paths.clear();
        File f = new File(plugin.getDataFolder(), "data/paths.json");
        if (!f.exists()) { plugin.getLogger().info("No data/paths.json: crates spawn on random open ground near players."); return; }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f.toPath())).getAsJsonObject();
            for (JsonElement pe : o.getAsJsonArray("paths")) {
                JsonArray a = pe.getAsJsonArray();
                double[][] pts = new double[a.size()][2];
                for (int i = 0; i < a.size(); i++) { JsonArray c = a.get(i).getAsJsonArray(); pts[i][0] = c.get(0).getAsDouble(); pts[i][1] = c.get(1).getAsDouble(); }
                paths.add(pts);
            }
            plugin.getLogger().info("Loaded " + paths.size() + " paths for crate spawns.");
        } catch (Exception e) { plugin.getLogger().warning("Could not read paths.json: " + e); }
    }

    // ------------------------------------------------------------------ spawning

    private void spawnTick() {
        World w = plugin.getMapWorld();
        if (w == null) return;
        List<Player> ps = new ArrayList<>(w.getPlayers());
        if (ps.isEmpty()) return;
        int mine = boxes.size();
        if (mine >= Math.min(cap, perPlayer * ps.size())) return;
        for (int tries = 0; tries < 4; tries++) {
            Player p = ps.get(rnd.nextInt(ps.size()));
            Location base = p.getLocation();
            Location at = pickSpot(w, base);
            if (at == null) continue;
            Type t = pickType();
            spawn(t, at);
            break;
        }
        // the Elite Crate only at monuments, rare
        if (!elite.isEmpty() && rnd.nextInt(14) == 0) {
            int[] s = elite.get(rnd.nextInt(elite.size()));
            boolean near = false;
            for (Player p : ps) if (Math.hypot(p.getLocation().getX() - s[0], p.getLocation().getZ() - s[1]) < 220) near = true;
            if (near) {
                int cnt = 0;
                for (Box b : boxes.values()) if (b.type == Type.ELITE && Math.hypot(b.at.getX() - s[0], b.at.getZ() - s[1]) < s[2] + 10) cnt++;
                if (cnt < 2) {
                    double a = rnd.nextDouble() * Math.PI * 2, d = rnd.nextDouble() * s[2] * 0.8;
                    Location l = surface(w, (int) Math.round(s[0] + Math.cos(a) * d), (int) Math.round(s[1] + Math.sin(a) * d));
                    if (l != null && farFromPlayers(l, 6)) spawn(Type.ELITE, l);
                }
            }
        }
    }

    private Type pickType() {
        int total = 0;
        for (Type t : Type.values()) total += t.weight;
        int pick = rnd.nextInt(total);
        for (Type t : Type.values()) { pick -= t.weight; if (pick < 0) return t; }
        return Type.LOOT;
    }

    private Location pickSpot(World w, Location around) {
        for (int i = 0; i < 10; i++) {
            double x, z;
            if (!paths.isEmpty() && rnd.nextInt(10) < 8) {
                double[] pt = randomPathPoint(around.getX(), around.getZ(), 140);
                if (pt == null) continue;
                double a = rnd.nextDouble() * Math.PI * 2, d = 2 + rnd.nextDouble() * 9;
                x = pt[0] + Math.cos(a) * d; z = pt[1] + Math.sin(a) * d;
            } else {
                double a = rnd.nextDouble() * Math.PI * 2, d = 35 + rnd.nextDouble() * 85;
                x = around.getX() + Math.cos(a) * d; z = around.getZ() + Math.sin(a) * d;
            }
            if (Math.hypot(x - around.getX(), z - around.getZ()) < 22) continue;
            Location l = surface(w, (int) Math.round(x), (int) Math.round(z));
            if (l == null || !farFromPlayers(l, 18) || nearBox(l, 7)) continue;
            return l;
        }
        return null;
    }

    private double[] randomPathPoint(double x, double z, double r) {
        List<double[]> near = new ArrayList<>();
        for (double[][] pa : paths) for (int i = 0; i < pa.length; i += 2) if (Math.hypot(pa[i][0] - x, pa[i][1] - z) < r) near.add(pa[i]);
        return near.isEmpty() ? null : near.get(rnd.nextInt(near.size()));
    }

    private boolean farFromPlayers(Location l, double d) {
        for (Player p : l.getWorld().getPlayers()) if (p.getLocation().distanceSquared(l) < d * d) return false;
        return true;
    }

    private boolean nearBox(Location l, double d) {
        for (Box b : boxes.values()) if (b.at.getWorld() == l.getWorld() && b.at.distanceSquared(l) < d * d) return true;
        return false;
    }

    /** Open ground (grass, sand, dirt, stone ...) with free air above; null otherwise. */
    private Location surface(World w, int x, int z) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return null;
        int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block b = w.getBlockAt(x, y, z);
        Material m = b.getType();
        if (!m.isSolid() || m == Material.ICE || m == Material.PACKED_ICE || m.name().contains("LEAVES")) return null;
        if (!b.getRelative(0, 1, 0).isPassable() || !b.getRelative(0, 2, 0).isPassable() || b.getRelative(0, 1, 0).isLiquid()) return null;
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (!w.isChunkLoaded((x + d[0]) >> 4, (z + d[1]) >> 4)) return null;
            int y2 = w.getHighestBlockYAt(x + d[0], z + d[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (Math.abs(y2 - y) > 1) return null;
        }
        return new Location(w, x + 0.5, y + 1, z + 0.5);
    }

    private Box spawn(Type t, Location ground) {
        World w = ground.getWorld();
        float yaw = rnd.nextInt(24) * 15f;
        Box bx = new Box();
        bx.type = t; bx.at = ground.clone(); bx.born = System.currentTimeMillis();
        Interaction in = w.spawn(ground, Interaction.class, i -> {
            i.setInteractionWidth((float) t.w); i.setInteractionHeight((float) t.h); i.setResponsive(true);
            i.setPersistent(false); i.addScoreboardTag(TAG);
        });
        bx.interaction = in.getUniqueId();
        Location dl = ground.clone().add(0, 0.5, 0);
        dl.setYaw(yaw);
        ItemDisplay d = w.spawn(dl, ItemDisplay.class, e -> {
            ItemStack it;
            if (models) {
                it = new ItemStack(Material.PAPER);
                ItemMeta m = it.getItemMeta();
                NamespacedKey nk = NamespacedKey.fromString("genzmap:" + t.model);
                if (nk != null) m.setItemModel(nk);
                it.setItemMeta(m);
            } else it = new ItemStack(t.title.contains("Barrel") ? Material.BARREL : Material.CHEST);
            e.setItemStack(it);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setPersistent(false); e.addScoreboardTag(TAG);
            e.setViewRange(1.0f);
        });
        bx.display = d.getUniqueId();
        fill(bx);
        boxes.put(bx.interaction, bx);
        return bx;
    }

    private void remove(Box b, boolean effect) {
        boxes.remove(b.interaction);
        Entity e1 = Bukkit.getEntity(b.interaction), e2 = Bukkit.getEntity(b.display);
        if (effect && b.at.getWorld() != null) {
            b.at.getWorld().spawnParticle(Particle.POOF, b.at.clone().add(0, 0.4, 0), 14, 0.3, 0.2, 0.3, 0.02);
            b.at.getWorld().playSound(b.at, Sound.BLOCK_WOOD_BREAK, 0.8f, 0.8f);
        }
        if (e1 != null) e1.remove();
        if (e2 != null) e2.remove();
    }

    private void lifeTick() {
        long now = System.currentTimeMillis();
        Iterator<Box> it = new ArrayList<>(boxes.values()).iterator();
        while (it.hasNext()) {
            Box b = it.next();
            boolean gone = Bukkit.getEntity(b.interaction) == null && b.at.getWorld() != null && b.at.getWorld().isChunkLoaded(b.at.getBlockX() >> 4, b.at.getBlockZ() >> 4);
            if (gone || now - b.born > LIFE_MS) remove(b, !gone);
        }
    }

    @EventHandler
    public void onEntities(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) if (en.getScoreboardTags().contains(TAG) && !boxes.containsKey(en.getUniqueId()) && !isKnownDisplay(en.getUniqueId())) en.remove();
    }

    private boolean isKnownDisplay(UUID id) {
        for (Box b : boxes.values()) if (id.equals(b.display)) return true;
        return false;
    }

    void shutdown() {
        for (Box b : new ArrayList<>(boxes.values())) remove(b, false);
    }

    // ------------------------------------------------------------------ opening

    @EventHandler
    public void onUse(PlayerInteractEntityEvent e) {
        Box b = boxes.get(e.getRightClicked().getUniqueId());
        if (b == null) return;
        e.setCancelled(true);
        open(e.getPlayer(), b);
    }

    @EventHandler
    public void onHit(EntityDamageByEntityEvent e) {
        Box b = boxes.get(e.getEntity().getUniqueId());
        if (b == null) return;
        e.setCancelled(true);
        if (e.getDamager() instanceof Player p) {
            if (b.type == Type.BARREL_RED || b.type == Type.BARREL_BLUE) b.at.getWorld().playSound(b.at, Sound.BLOCK_ANVIL_LAND, 0.4f, 1.6f);
            open(p, b);
        }
    }

    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent e) {
        Box b = boxes.get(e.getAttacked().getUniqueId());
        if (b == null) return;
        e.setCancelled(true);
        if (b.type == Type.BARREL_RED || b.type == Type.BARREL_BLUE) b.at.getWorld().playSound(b.at, Sound.BLOCK_ANVIL_LAND, 0.4f, 1.6f);
        open(e.getPlayer(), b);
    }

    private void open(Player p, Box b) {
        if (b.viewer != null && !b.viewer.equals(p.getUniqueId())) {
            Player v = Bukkit.getPlayer(b.viewer);
            if (v != null && v.isOnline() && v.getOpenInventory().getTopInventory().getHolder() instanceof Holder h && h.box == b) { p.sendActionBar(Component.text("Someone else is looking through this.", NamedTextColor.RED)); return; }
        }
        Holder h = new Holder(b);
        h.inv = Bukkit.createInventory(h, 27, Component.text(b.type.title, NamedTextColor.DARK_GRAY));
        b.viewer = p.getUniqueId();
        for (int i = 0; i < 27; i++) h.inv.setItem(i, b.shown[i] ? b.items[i] : pane());
        p.openInventory(h.inv);
        boolean barrel = b.type == Type.BARREL_RED || b.type == Type.BARREL_BLUE;
        p.playSound(p.getLocation(), barrel ? Sound.BLOCK_BARREL_OPEN : Sound.BLOCK_CHEST_OPEN, 0.7f, 1.0f);
        animate(p, h, 0);
    }

    private static ItemStack pane() {
        ItemStack it = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Searching...", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        it.setItemMeta(m);
        return it;
    }

    /** Reveal one slot every 3 ticks (a slot with nothing in it just clears its pane). */
    private void animate(Player p, Holder h, int slot) {
        Box b = h.box;
        while (slot < 27 && b.shown[slot]) slot++;
        if (slot >= 27) { b.animating = false; return; }
        b.animating = true;
        final int s = slot;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != h) { b.animating = false; return; }
            b.shown[s] = true;
            h.inv.setItem(s, b.items[s]);
            if (b.items[s] != null) p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.35f, 0.8f + rnd.nextFloat() * 0.6f);
            animate(p, h, s + 1);
        }, b.items[s] == null ? 1L : 4L);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        Box b = h.box;
        Inventory top = e.getView().getTopInventory();
        if (e.getClickedInventory() == top) {
            int s = e.getSlot();
            if (s < 0 || s >= 27) return;
            if (!b.shown[s]) { e.setCancelled(true); return; }
            switch (e.getAction()) {
                case PICKUP_ALL, PICKUP_HALF, PICKUP_ONE, PICKUP_SOME, MOVE_TO_OTHER_INVENTORY, DROP_ALL_SLOT, DROP_ONE_SLOT, HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> { }
                default -> { e.setCancelled(true); return; }
            }
            Bukkit.getScheduler().runTask(plugin, () -> sync(h));
        } else if (e.isShiftClick()) {
            e.setCancelled(true);   // nothing goes into the box
        } else if (e.getAction() == org.bukkit.event.inventory.InventoryAction.COLLECT_TO_CURSOR) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder)) return;
        for (int s : e.getRawSlots()) if (s < 27) { e.setCancelled(true); return; }
    }

    private void sync(Holder h) {
        Box b = h.box;
        for (int i = 0; i < 27; i++) if (b.shown[i]) b.items[i] = clean(h.inv.getItem(i));
    }

    private static ItemStack clean(ItemStack it) { return it == null || it.getType().isAir() ? null : it; }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        Box b = h.box;
        sync(h);
        if (e.getPlayer().getUniqueId().equals(b.viewer)) b.viewer = null;
        if (!boxes.containsKey(b.interaction)) return;
        boolean empty = true, allShown = true;
        for (int i = 0; i < 27; i++) { if (b.items[i] != null) empty = false; if (!b.shown[i]) allShown = false; }
        if (empty && allShown) remove(b, true);
    }

    @EventHandler
    public void onDrink(PlayerItemConsumeEvent e) {
        ItemStack it = e.getItem();
        if (!it.hasItemMeta()) return;
        Integer v = it.getItemMeta().getPersistentDataContainer().get(drinkKey, PersistentDataType.INTEGER);
        if (v != null && vitals != null) vitals.addThirst(e.getPlayer().getUniqueId(), v);
    }

    // ------------------------------------------------------------------ loot

    private static Object[] E(Object what, int lo, int hi, int w) { return new Object[]{what, lo, hi, w}; }

    private static final Object[][] FOOD = {
            E("beans", 1, 2, 12), E("water", 1, 2, 12), E("soda", 1, 2, 8), E(Material.BREAD, 1, 3, 10), E(Material.COOKED_BEEF, 1, 2, 8),
            E(Material.APPLE, 1, 3, 10), E(Material.COOKED_CHICKEN, 1, 2, 7), E(Material.BAKED_POTATO, 1, 3, 7), E(Material.CARROT, 2, 4, 6),
            E(Material.MELON_SLICE, 2, 5, 5), E(Material.COOKED_PORKCHOP, 1, 2, 6), E(Material.COOKIE, 2, 5, 4)
    };
    private static final Object[][] HEAL = {
            E("bandage", 1, 3, 20), E("medkit", 1, 1, 7), E(Material.GOLDEN_APPLE, 1, 1, 3), E("water", 1, 1, 6), E(Material.HONEY_BOTTLE, 1, 2, 5), E("bp:medkit", 1, 1, 2)
    };
    private static final Object[][] TOOLS = {
            E(Material.IRON_PICKAXE, 1, 1, 4), E(Material.IRON_AXE, 1, 1, 4), E(Material.IRON_SHOVEL, 1, 1, 3), E(Material.IRON_SWORD, 1, 1, 3),
            E(Material.STONE_PICKAXE, 1, 1, 5), E(Material.STONE_AXE, 1, 1, 5), E(Material.SHEARS, 1, 1, 3), E(Material.FLINT_AND_STEEL, 1, 1, 3),
            E(Material.TORCH, 6, 20, 6), E(Material.COAL, 3, 10, 6), E(Material.STICK, 4, 12, 5), E(Material.IRON_INGOT, 2, 8, 6),
            E("gears", 1, 3, 6), E("metalpipe", 1, 2, 5), E("sheetmetal", 1, 3, 5), E("metalspring", 1, 2, 4), E("metalblade", 1, 2, 3),
            E("tarp", 1, 2, 3), E("glue", 1, 2, 3), E("ducttape", 1, 2, 3), E("sewingkit", 1, 1, 2), E("cloth", 2, 6, 4), E("sticks", 4, 10, 4)
    };
    private static final Object[][] GEAR = {
            E(Material.IRON_HELMET, 1, 1, 3), E(Material.IRON_CHESTPLATE, 1, 1, 2), E(Material.IRON_LEGGINGS, 1, 1, 3), E(Material.IRON_BOOTS, 1, 1, 3),
            E(Material.CHAINMAIL_HELMET, 1, 1, 3), E(Material.CHAINMAIL_CHESTPLATE, 1, 1, 2), E(Material.CHAINMAIL_LEGGINGS, 1, 1, 2), E(Material.CHAINMAIL_BOOTS, 1, 1, 3),
            E(Material.LEATHER_CHESTPLATE, 1, 1, 4), E(Material.LEATHER_BOOTS, 1, 1, 4), E(Material.SHIELD, 1, 1, 3), E(Material.BOW, 1, 1, 4),
            E(Material.CROSSBOW, 1, 1, 2), E(Material.IRON_SWORD, 1, 1, 3), E(Material.ARROW, 8, 24, 8), E("ammo", 8, 24, 6)
    };
    private static final Object[][] ELITE_TABLE = {
            E("custom:elite", 1, 1, 18), E("ammo", 20, 48, 10), E(Material.DIAMOND_CHESTPLATE, 1, 1, 2), E(Material.DIAMOND_HELMET, 1, 1, 2),
            E(Material.DIAMOND_SWORD, 1, 1, 2), E(Material.NETHERITE_INGOT, 1, 1, 1), E("bpw", 1, 1, 12), E("bpa", 1, 1, 6), E("medkit", 1, 2, 5),
            E(Material.GOLDEN_APPLE, 1, 3, 4), E("sheetmetal", 3, 8, 6), E("gears", 2, 6, 5), E("metalspring", 2, 4, 4), E("metalpipe", 2, 4, 4)
    };

    private void fill(Box b) {
        List<ItemStack> out = new ArrayList<>();
        int n = b.type.lo + rnd.nextInt(b.type.hi - b.type.lo + 1);
        for (int i = 0; i < n; i++) {
            ItemStack st = switch (b.type) {
                case FOOD -> roll(FOOD);
                case HEAL -> roll(HEAL);
                case TOOLBOX -> rnd.nextInt(5) == 0 ? blueprint() : roll(TOOLS);
                case ELITE -> roll(ELITE_TABLE);
                case LOOT -> switch (rnd.nextInt(10)) { case 0, 1, 2 -> blueprint(); case 3, 4 -> roll(GEAR); case 5 -> roll(FOOD); default -> roll(TOOLS); };
                default -> switch (rnd.nextInt(10)) { case 0, 1 -> blueprint(); case 2, 3 -> roll(GEAR); case 4 -> roll(FOOD); default -> roll(TOOLS); };
            };
            if (st != null) out.add(st);
        }
        // spread over random slots
        for (ItemStack st : out) {
            for (int tries = 0; tries < 40; tries++) {
                int s = rnd.nextInt(27);
                if (b.items[s] == null) { b.items[s] = st; break; }
            }
        }
        b.generated = true;
    }

    private ItemStack blueprint() { return Blueprints.item(Blueprints.random(rnd), 1); }

    private ItemStack roll(Object[][] table) {
        int total = 0;
        for (Object[] e : table) total += (Integer) e[3];
        int pick = rnd.nextInt(total);
        for (Object[] e : table) {
            pick -= (Integer) e[3];
            if (pick < 0) return make(e[0], (Integer) e[1] + rnd.nextInt((Integer) e[2] - (Integer) e[1] + 1));
        }
        return null;
    }

    private ItemStack make(Object what, int amt) {
        if (what instanceof Material m) return new ItemStack(m, amt);
        String k = (String) what;
        switch (k) {
            case "cloth": return Components.cloth(amt);
            case "bandage": return heal("Bandage", "bandage", Material.PAPER, "~sv~bandage~", amt, "Right-click to heal 3 hearts.", "Takes 2 seconds. Don't move!");
            case "medkit": return heal("Medkit", "medkit", Material.RED_DYE, "~sv~medkit~", amt, "Right-click to heal fully and", "cure poison. Takes 4 seconds. Don't move!");
            case "beans": { ItemStack it = new ItemStack(Material.BEETROOT_SOUP, 1); named(it, "Canned Beans", "Cold, but filling."); return it; }
            case "water": return drink(Material.POTION, "Water Bottle", "Clean drinking water.", 35, amt);
            case "soda": return drink(Material.HONEY_BOTTLE, "Soda", "Sweet and fizzy.", 20, amt);
            case "ammo": return saved("ammo", amt, new ItemStack(Material.ARROW, amt));
            case "bpw": return Blueprints.item(Blueprints.random(rnd, "Weapon"), 1);
            case "bpa": return Blueprints.item(Blueprints.random(rnd, "Armor"), 1);
            default:
                if (k.startsWith("bp:")) return Blueprints.item(k.substring(3), 1);
                if (k.startsWith("custom:")) return saved(k.substring(7), amt, blueprintFallback());
                if (Components.has(k)) return Components.item(k, amt);
                return new ItemStack(Material.STICK, amt);
        }
    }

    private ItemStack blueprintFallback() { return Blueprints.item(Blueprints.random(rnd, "Weapon"), 1); }

    /** Items the owner saved with /crate saveitem (custom guns, ammo ...): picks a random one, otherwise the fallback. */
    private ItemStack saved(String list, int amt, ItemStack fallback) {
        List<?> l = cfg.getList("custom." + list);
        if (l == null || l.isEmpty()) return fallback;
        Object o = l.get(rnd.nextInt(l.size()));
        if (o instanceof ItemStack it) { ItemStack c = it.clone(); if (c.getMaxStackSize() > 1) c.setAmount(Math.max(1, Math.min(amt, c.getMaxStackSize()))); return c; }
        return fallback;
    }

    private ItemStack heal(String name, String model, Material base, String tag, int amt, String l1, String l2) {
        ItemStack it = new ItemStack(base, Math.max(1, amt));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text(name, name.equals("Medkit") ? NamedTextColor.GREEN : NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text(l1, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false), Component.text(l2, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false), Component.text(tag, NamedTextColor.BLACK)));
        NamespacedKey nk = NamespacedKey.fromString("genzmap:" + model);
        if (nk != null) m.setItemModel(nk);
        it.setItemMeta(m);
        return it;
    }

    private void named(ItemStack it, String name, String lore) {
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text(name, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text(lore, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        it.setItemMeta(m);
    }

    private ItemStack drink(Material mat, String name, String lore, int thirst, int amt) {
        ItemStack it = new ItemStack(mat, Math.max(1, Math.min(amt, mat == Material.POTION ? 1 : 16)));
        ItemMeta m = it.getItemMeta();
        if (m instanceof PotionMeta pm) pm.setBasePotionType(PotionType.WATER);
        m.displayName(Component.text(name, NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text(lore, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false), Component.text("Restores " + thirst + " thirst.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(drinkKey, PersistentDataType.INTEGER, thirst);
        it.setItemMeta(m);
        return it;
    }

    // ------------------------------------------------------------------ commands

    private interface Run { boolean run(CommandSender s, String[] a); }

    private void register(String name, Run r) {
        Bukkit.getCommandMap().register("genzmap", new Command(name) {
            @Override public boolean execute(CommandSender sender, String label, String[] args) { return r.run(sender, args); }
            @Override public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                List<String> o = new ArrayList<>();
                if (name.equals("crate")) {
                    if (args.length == 1) { o.add("spawn"); o.add("spawnall"); o.add("give"); o.add("clear"); o.add("saveitem"); o.add("reload"); o.add("count"); }
                    else if (args.length == 2 && args[0].equalsIgnoreCase("spawn")) for (Type t : Type.values()) o.add(t.name().toLowerCase(Locale.ROOT));
                    else if (args.length == 2 && args[0].equalsIgnoreCase("give")) o.addAll(GIVE);
                    else if (args.length == 2 && args[0].equalsIgnoreCase("saveitem")) { o.add("elite"); o.add("ammo"); }
                } else if (args.length == 1) { o.add("list"); o.add("all"); o.add("random"); for (String k : Blueprints.ALL.keySet()) o.add(k); }
                String pre = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
                o.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(pre));
                return o;
            }
        });
    }

    private static final List<String> GIVE = List.of("beans", "water", "soda", "bandage", "medkit", "cloth", "ammo");

    private boolean crateCmd(CommandSender s, String[] a) {
        if (!s.hasPermission("genzmap.admin") && !s.isOp()) { s.sendMessage("No permission."); return true; }
        if (a.length == 0) { s.sendMessage("/crate spawn <type> | spawnall | give <item> [n] | clear | count | reload | saveitem <elite|ammo>"); return true; }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "count" -> s.sendMessage(boxes.size() + " crates and barrels in the world.");
            case "reload" -> { loadConfig(); loadPaths(); s.sendMessage("Reloaded."); }
            case "clear" -> { int n = boxes.size(); for (Box b : new ArrayList<>(boxes.values())) remove(b, false); s.sendMessage("Removed " + n + "."); }
            case "spawn" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                Type t = Type.LOOT;
                if (a.length > 1) { try { t = Type.valueOf(a[1].toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { s.sendMessage("Types: barrel_red, barrel_blue, loot, heal, food, toolbox, elite"); return true; } }
                Location l = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(2.5));
                l.setY(p.getLocation().getY());
                spawn(t, l);
                s.sendMessage("Spawned a " + t.title + ".");
            }
            case "spawnall" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                Vector dir = p.getLocation().getDirection().setY(0).normalize();
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                int i = 0, n = Type.values().length;
                for (Type t : Type.values()) {
                    Location l = p.getLocation().add(dir.clone().multiply(4)).add(side.clone().multiply((i - (n - 1) / 2.0) * 2.0));
                    l.setY(p.getLocation().getY());
                    spawn(t, l); i++;
                }
                s.sendMessage("Spawned one of each type in a row.");
            }
            case "give" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                if (a.length < 2) { s.sendMessage("/crate give <" + GIVE + "> [amount]"); return true; }
                int n = 1;
                if (a.length > 2) { try { n = Math.max(1, Math.min(64, Integer.parseInt(a[2]))); } catch (NumberFormatException ignored) { } }
                String k = a[1].toLowerCase(Locale.ROOT);
                if (!GIVE.contains(k)) { s.sendMessage("Items: " + GIVE); return true; }
                ItemStack it = make(k, n);
                if (it != null) p.getInventory().addItem(it).values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
                s.sendMessage("Gave " + n + " x " + k + ".");
            }
            case "saveitem" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                ItemStack h = p.getInventory().getItemInMainHand();
                if (h.getType().isAir()) { s.sendMessage("Hold the item in your main hand."); return true; }
                String list = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "elite";
                List<ItemStack> l = new ArrayList<>();
                List<?> old = cfg.getList("custom." + list);
                if (old != null) for (Object o : old) if (o instanceof ItemStack it) l.add(it);
                l.add(h.clone());
                cfg.set("custom." + list, l);
                try { cfg.save(cfgFile); } catch (Exception e) { s.sendMessage("Could not save: " + e); return true; }
                s.sendMessage("Saved. '" + list + "' now has " + l.size() + " item(s).");
            }
            default -> s.sendMessage("/crate spawn <type> | spawnall | give <item> [n] | clear | count | reload | saveitem <elite|ammo>");
        }
        return true;
    }

    /** /blueprint list | <key|random|all> [amount]: players only, needs permission. */
    private boolean blueprintCmd(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
        if (!p.hasPermission("genzmap.admin") && !p.isOp()) { p.sendMessage("No permission."); return true; }
        if (a.length == 0 || a[0].equalsIgnoreCase("list")) {
            StringBuilder sb = new StringBuilder("Blueprints: ");
            for (Blueprints.Bp b : Blueprints.ALL.values()) sb.append(b.key()).append(", ");
            p.sendMessage(sb.substring(0, sb.length() - 2));
            p.sendMessage("/blueprint <key|random|all> [amount]");
            return true;
        }
        int n = 1;
        if (a.length > 1) { try { n = Math.max(1, Math.min(64, Integer.parseInt(a[1]))); } catch (NumberFormatException ignored) { } }
        String k = a[0].toLowerCase(Locale.ROOT);
        if (k.equals("all")) {
            for (String key : Blueprints.ALL.keySet()) p.getInventory().addItem(Blueprints.item(key, 1)).values().forEach(it -> p.getWorld().dropItemNaturally(p.getLocation(), it));
            p.sendMessage("Gave every blueprint (" + Blueprints.ALL.size() + ").");
        } else if (k.equals("random")) {
            for (int i = 0; i < n; i++) p.getInventory().addItem(Blueprints.item(Blueprints.random(rnd), 1)).values().forEach(it -> p.getWorld().dropItemNaturally(p.getLocation(), it));
            p.sendMessage("Gave " + n + " random blueprint(s).");
        } else if (Blueprints.ALL.containsKey(k)) {
            p.getInventory().addItem(Blueprints.item(k, n)).values().forEach(it -> p.getWorld().dropItemNaturally(p.getLocation(), it));
            p.sendMessage("Gave " + n + " x Blueprint: " + Blueprints.ALL.get(k).name() + ".");
        } else p.sendMessage("Unknown blueprint. Use /blueprint list.");
        return true;
    }
}
