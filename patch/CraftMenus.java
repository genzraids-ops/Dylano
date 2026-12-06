package net.genzraid.map;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /craft (workbench levels, tools, medical) and /defense (craft defense blocks): chest menus drawn by the resource pack. */
public final class CraftMenus implements Listener {
    private static final Key FONT = Key.key("genzmap", "craft");
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.legacyAmpersand();

    /** A recipe of the /craft menu. cost = "key:amount,key:amount" (wood, iron, string, scrap). */
    private record Rec(int id, int cat, String name, String desc, String model, Material base, String cost, int level, int unlock, int time) {}

    private static final Rec[] RECIPES = {
            new Rec(1, 1, "&6Workbench Level 1", "&7Unlocks the Level 1 recipes.", "workbench1", Material.CRAFTING_TABLE, "wood:200,iron:50,scrap:30", 0, 0, 20),
            new Rec(2, 1, "&6Workbench Level 2", "&7Unlocks the Level 2 recipes.", "workbench2", Material.SMITHING_TABLE, "wood:300,iron:150,scrap:100", 1, 0, 30),
            new Rec(3, 1, "&6Workbench Level 3", "&7Unlocks the Level 3 recipes.", "workbench3", Material.ANVIL, "iron:500,scrap:250", 2, 0, 40),
            new Rec(10, 2, "&fHatchet", "&7Chops trees fast.", "hatchet", Material.IRON_AXE, "wood:50,iron:20", 1, 20, 10),
            new Rec(11, 2, "&fPickaxe", "&7Mines stone and ore.", "pickaxe", Material.IRON_PICKAXE, "wood:50,iron:20", 1, 30, 10),
            new Rec(12, 2, "&fSpear", "&7A simple melee weapon.", "spear", Material.STICK, "wood:100,iron:10", 1, 25, 10),
            new Rec(20, 3, "&fBandage", "&7Stops bleeding and heals a little.", "bandage", Material.PAPER, "string:3", 1, 15, 5),
            new Rec(21, 3, "&aMedkit", "&7Heals a lot.", "medkit", Material.RED_DYE, "string:10,iron:10,scrap:10", 2, 60, 15),
    };

    /** A defense block tier of the /defense menu. raid = the argument of /raidgive. */
    private record Tier(int n, String name, Material icon, String cost, String raid, boolean on) {}

    private static final Tier[] TIERS = {
            new Tier(1, "&6Wood Defense", Material.CRACKED_STONE_BRICKS, "planks:9", "block1", true),
            new Tier(2, "&7Stone Defense", Material.CRACKED_DEEPSLATE_BRICKS, "stone:9", "block3", true),
            new Tier(3, "&fStone + Iron Defense", Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, "stone:9,iron:5", "block5", true),
            new Tier(4, "&bIron + Hard Iron Defense", Material.POLISHED_BLACKSTONE_BRICKS, "iron:9,hardiron:4", "block7", false),
    };

    private static final class Holder implements InventoryHolder {
        final int kind; // 0 craft, 1 defense
        Inventory inv;
        Holder(int kind) { this.kind = kind; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final GenzMapPlugin plugin;
    private final NamespacedKey tag;
    private final File file;
    private final YamlConfiguration data;
    private final Map<UUID, Integer> cat = new HashMap<>();

    CraftMenus(GenzMapPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "gitem");
        this.file = new File(plugin.getDataFolder(), "craft.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        for (Player op : Bukkit.getOnlinePlayers()) later(op, 20L);
        cmd("craft", (s, a) -> { if (s instanceof Player p) openCraft(p); else s.sendMessage("Players only."); }, "crafting");
        cmd("defense", (s, a) -> { if (s instanceof Player p) openDefense(p); else s.sendMessage("Players only."); });
        cmd("scrapgive", (s, a) -> {
            if (!(s instanceof Player p)) { s.sendMessage("Players only."); return; }
            if (!p.isOp()) { p.sendMessage("No permission."); return; }
            int n = 10;
            if (a.length > 0) { try { n = Math.max(1, Math.min(2304, Integer.parseInt(a[0]))); } catch (NumberFormatException ignored) { } }
            p.getInventory().addItem(scrap(n));
            p.sendMessage(LEG.deserialize("&aGave " + n + " scrap."));
        });
    }

    private interface Run { void run(CommandSender s, String[] a); }

    private void cmd(String name, Run r, String... aliases) {
        Command c = new Command(name, "", "/" + name, List.of(aliases)) {
            @Override public boolean execute(CommandSender sender, String label, String[] args) { r.run(sender, args); return true; }
        };
        Bukkit.getCommandMap().register("genzmap", c);
    }

    // ---------------------------------------------------------------- helpers

    private static Component c(String s) { return LEG.deserialize(s).decoration(TextDecoration.ITALIC, false); }

    private static Component title(char shift, char bg) {
        return Component.text("" + shift + bg).color(NamedTextColor.WHITE).font(FONT);
    }

    private ItemStack make(Material base, String model, String name, List<String> lore, boolean glow) {
        ItemStack it = new ItemStack(base);
        ItemMeta m = it.getItemMeta();
        m.displayName(c(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(c(s));
        m.lore(l);
        if (model != null) {
            NamespacedKey nk = new NamespacedKey("genzmap", glow ? model + "_sel" : model);
            m.setItemModel(nk);
        }
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(m);
        return it;
    }

    ItemStack scrap(int n) {
        ItemStack it = make(Material.IRON_NUGGET, "scrap", "&6Scrap", List.of("&7Currency"), false);
        ItemMeta m = it.getItemMeta();
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, "scrap");
        it.setItemMeta(m);
        it.setAmount(Math.max(1, n));
        return it;
    }

    private boolean isScrap(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return false;
        return "scrap".equals(s.getItemMeta().getPersistentDataContainer().get(tag, PersistentDataType.STRING));
    }

    private boolean match(ItemStack s, String key) {
        if (s == null || s.getType() == Material.AIR) return false;
        String t = s.getType().name();
        switch (key) {
            case "wood": return t.endsWith("_PLANKS") || t.endsWith("_LOG");
            case "planks": return t.endsWith("_PLANKS");
            case "stone": return s.getType() == Material.STONE || s.getType() == Material.COBBLESTONE;
            case "iron": return s.getType() == Material.IRON_INGOT;
            case "string": return s.getType() == Material.STRING;
            case "scrap": return isScrap(s);
            default: return false;
        }
    }

    private static String label(String key) {
        return switch (key) {
            case "wood" -> "Wood";
            case "planks" -> "Planks";
            case "stone" -> "Stone";
            case "iron" -> "Iron Ingot";
            case "string" -> "String";
            case "scrap" -> "Scrap";
            case "hardiron" -> "High Quality Metal";
            default -> "?";
        };
    }

    private int count(Player p, String key) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) if (match(s, key)) n += s.getAmount();
        return n;
    }

    private void take(Player p, String key, int n) {
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length && n > 0; i++) {
            if (!match(inv[i], key)) continue;
            int a = inv[i].getAmount();
            if (a <= n) { n -= a; inv[i] = null; }
            else { inv[i].setAmount(a - n); n = 0; }
        }
        p.getInventory().setStorageContents(inv);
    }

    private static String[][] parse(String cost) {
        String[] parts = cost.split(",");
        String[][] out = new String[parts.length][];
        for (int i = 0; i < parts.length; i++) out[i] = parts[i].split(":");
        return out;
    }

    private boolean has(Player p, String cost) {
        for (String[] kv : parse(cost)) if (count(p, kv[0]) < Integer.parseInt(kv[1])) return false;
        return true;
    }

    private void takeAll(Player p, String cost) {
        for (String[] kv : parse(cost)) take(p, kv[0], Integer.parseInt(kv[1]));
    }

    private List<String> costLines(Player p, String cost) {
        List<String> out = new ArrayList<>();
        for (String[] kv : parse(cost)) {
            int need = Integer.parseInt(kv[1]), have = count(p, kv[0]);
            out.add((have >= need ? "&a" : "&c") + "- " + need + " x " + label(kv[0]) + " &7(you have " + have + ")");
        }
        return out;
    }

    // ---------------------------------------------------------------- player data

    private int wb(Player p) { return data.getInt("wb." + p.getUniqueId(), 0); }

    private boolean unlocked(Player p, Rec r) {
        return r.unlock() == 0 || data.getIntegerList("un." + p.getUniqueId()).contains(r.id());
    }

    private void unlock(Player p, Rec r) {
        List<Integer> l = new ArrayList<>(data.getIntegerList("un." + p.getUniqueId()));
        l.add(r.id());
        data.set("un." + p.getUniqueId(), l);
        save();
    }

    private void save() {
        try { data.save(file); } catch (Exception e) { plugin.getLogger().warning("Could not save craft.yml: " + e); }
    }

    // ---------------------------------------------------------------- /craft

    private static final String[] CAT_NAMES = {"Basic", "Tools", "Healing", "Locked"};
    private static final int[] RS = {18, 20, 22, 24};   // top-left slot of the four 2x2 recipe cells
    private static final int BTN_SLOT = 1;

    private static final class Job {
        final Rec r; final int qty; final long end;
        Job(Rec r, int qty, long end) { this.r = r; this.qty = qty; this.end = end; }
    }

    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<UUID, Integer> qtyOf = new HashMap<>();
    private final Map<UUID, List<Job>> jobs = new ConcurrentHashMap<>();

    private boolean locked(Player p, Rec r) { return wb(p) < r.level() || !unlocked(p, r); }

    private int curCat(Player p) { return cat.getOrDefault(p.getUniqueId(), 1); }

    private List<Rec> recs(Player p) {
        int c = curCat(p);
        List<Rec> l = new ArrayList<>();
        for (Rec r : RECIPES) if (c == 4 ? locked(p, r) : r.cat() == c) l.add(r);
        return l.size() > 4 ? new ArrayList<>(l.subList(0, 4)) : l;
    }

    private Rec selectedRec(Player p) {
        int id = selected.getOrDefault(p.getUniqueId(), -1);
        for (Rec r : RECIPES) if (r.id() == id) return r;
        List<Rec> a = recs(p);
        return a.isEmpty() ? RECIPES[0] : a.get(0);
    }

    private int qty(Player p) { return Math.max(1, Math.min(20, qtyOf.getOrDefault(p.getUniqueId(), 1))); }

    // art regions: {x0 (gui, absolute), cols, rows, first char, chars per variant}
    private static final int[][] REG = {{85, 3, 3, 0xE400, 18}, {333, 3, 3, 0xE490, 18}, {529, 3, 3, 0xE4D8, 18}};
    private static final int CHEST_X = 339;

    private int effSelIndex(Player p) {
        List<Rec> shown = recs(p);
        Rec s0 = selectedRec(p);
        Rec sel = s0;
        boolean in = false;
        for (Rec x : shown) if (x.id() == s0.id()) in = true;
        if (!in && !shown.isEmpty()) sel = shown.get(0);
        for (int i = 0; i < RECIPES.length; i++) if (RECIPES[i].id() == sel.id()) return i;
        return 0;
    }

    private void mv(StringBuilder sb, int[] cur, int to) {
        int d = to - cur[0];
        while (d != 0) {
            int a = Math.abs(d), i = 9;
            while (i > 0 && (1 << i) > a) i--;
            sb.append((char) ((d > 0 ? 0xE010 : 0xE020) + i));
            d += d > 0 ? -(1 << i) : (1 << i);
        }
        cur[0] = to;
    }

    private void region(StringBuilder sb, int[] cur, int reg, int v) {
        int[] g = REG[reg];
        int x0 = g[0] - CHEST_X;
        for (int pass = 0; pass < 2; pass++) {
            for (int r = 0; r < g[2]; r++) {
                mv(sb, cur, x0 + pass * 42);
                for (int c = 0; c < g[1]; c++) sb.append((char) (g[3] + v * g[4] + pass * g[2] * g[1] + r * g[1] + c));
                cur[0] += 85 * g[1];
            }
        }
    }

    private Component craftTitle(Player p) {
        int cc = Math.max(1, Math.min(4, curCat(p)));
        StringBuilder sb = new StringBuilder();
        int[] cur = {8};
        region(sb, cur, 0, effSelIndex(p));
        region(sb, cur, 1, cc - 1);
        region(sb, cur, 2, effSelIndex(p));
        return Component.text(sb.toString()).color(NamedTextColor.WHITE).font(FONT);
    }

    void openCraft(Player p) {
        Holder h = new Holder(0);
        h.inv = Bukkit.createInventory(h, 54, craftTitle(p));
        fillCraft(p, h.inv);
        p.openInventory(h.inv);
    }

    private ItemStack filler(String model, String name, List<String> lore) {
        return make(Material.PAPER, model, name, lore, false);
    }

    private Material resBase(String key) {
        return switch (key) {
            case "wood", "planks" -> Material.OAK_PLANKS;
            case "stone" -> Material.STONE;
            case "iron" -> Material.IRON_INGOT;
            case "string" -> Material.STRING;
            default -> Material.IRON_NUGGET;
        };
    }

    private static String fmt(int sec) {
        return sec >= 60 ? (sec / 60) + "m " + (sec % 60) + "s" : sec + "s";
    }

    private String costOf(Rec r, int q) {
        StringBuilder sb = new StringBuilder();
        for (String[] kv : parse(r.cost())) {
            if (sb.length() > 0) sb.append(",");
            sb.append(kv[0]).append(":").append(Integer.parseInt(kv[1]) * q);
        }
        return sb.toString();
    }

    private void fillCraft(Player p, Inventory inv) {
        inv.clear();
        int q = qty(p);
        List<Rec> shown = recs(p);
        Rec sel0 = selectedRec(p);
        boolean inShown = false;
        for (Rec x : shown) if (x.id() == sel0.id()) inShown = true;
        final Rec sel = (!shown.isEmpty() && !inShown) ? shown.get(0) : sel0;
        final Rec fs = sel;
        boolean lockedSel = locked(p, sel);
        boolean levelOk = wb(p) >= sel.level();
        // row 0: tabs (INVENTORY = slots 0-3, CRAFTING = 4-8)
        for (int i = 0; i < 4; i++) inv.setItem(i, filler("blank", "&7Inventory", List.of("&eClick to close this menu", "&7Then press E for your inventory")));
        for (int i = 4; i < 9; i++) inv.setItem(i, filler("blank", "&aCrafting", List.of()));
        // queue (slots 17, 26, 35)
        int[] qs = {17, 26, 35};
        List<Job> js = jobs.getOrDefault(p.getUniqueId(), List.of());
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            if (i < js.size()) {
                Job j = js.get(i);
                int left = (int) Math.max(0, (j.end - now + 999) / 1000);
                ItemStack it = make(j.r.base(), j.r.model(), j.r.name(), List.of("&7Amount: &f" + j.qty, "&7Ready in: &e" + fmt(left)), false);
                it.setAmount(Math.max(1, Math.min(64, j.qty)));
                inv.setItem(qs[i], it);
            } else {
                inv.setItem(qs[i], filler("blank", "&8Queue slot " + (i + 1), List.of("&7Empty")));
            }
        }
        // row 1: categories, 2 slots wide each (9-10, 11-12, 13-14, 15-16)
        for (int i = 0; i < 4; i++) {
            int n = 0;
            for (Rec r : RECIPES) if (i + 1 == 4 ? locked(p, r) : r.cat() == i + 1) n++;
            boolean on = curCat(p) == i + 1;
            ItemStack f = filler("blank", (on ? "&a" : "&7") + CAT_NAMES[i] + " &8(" + n + ")", List.of(on ? "&aSelected" : "&eClick to open"));
            inv.setItem(9 + 2 * i, f);
            inv.setItem(10 + 2 * i, f.clone());
        }
        // rows 2-3: recipes in 2x2 cells (item in the top-left slot, the other 3 slots are click areas)
        for (int i = 0; i < shown.size() && i < RS.length; i++) {
            ItemStack ic = recipeIcon(p, shown.get(i), shown.get(i).id() == fs.id());
            inv.setItem(RS[i], ic);
            for (int d : new int[]{1, 9, 10}) inv.setItem(RS[i] + d, filler("blank", "&7" + strip(shown.get(i).name()), List.of("&eClick to select")));
        }
        // rows 4-5: details. selected icon is the 2x2 cell at slots 36,37,45,46
        inv.setItem(36, recipeIcon(p, sel, false));
        String req = !levelOk ? "&cRequires Workbench Level " + sel.level() : (lockedSel ? "&eLocked - unlock for " + sel.unlock() + " scrap" : "&aUnlocked");
        if (!levelOk) {
            inv.setItem(38, make(Material.BARRIER, "lock", "&cNeeds Workbench Level " + sel.level(), List.of("&7Craft the workbench first."), false));
        } else if (lockedSel) {
            int have = count(p, "scrap");
            ItemStack it = scrap(Math.min(64, Math.max(1, sel.unlock())));
            ItemMeta m = it.getItemMeta();
            m.displayName(c("&eUnlock: " + sel.unlock() + " scrap"));
            m.lore(List.of(c((have >= sel.unlock() ? "&a" : "&c") + "You have " + have)));
            it.setItemMeta(m);
            inv.setItem(38, it);
        } else {
            String[][] rq = parse(sel.cost());
            for (int k = 0; k < rq.length && k < 3; k++) {
                int need = Integer.parseInt(rq[k][1]) * q, have = count(p, rq[k][0]);
                ItemStack it = "scrap".equals(rq[k][0]) ? scrap(Math.min(64, need)) : make(resBase(rq[k][0]), null, "&f" + label(rq[k][0]), List.of(), false);
                ItemMeta m = it.getItemMeta();
                m.displayName(c("&f" + need + " x " + label(rq[k][0])));
                m.lore(List.of(c((have >= need ? "&a" : "&c") + "You have " + have), c(req)));
                it.setItemMeta(m);
                it.setAmount(Math.max(1, Math.min(64, need)));
                inv.setItem(38 + k, it);
            }
        }
        inv.setItem(41, make(Material.CLOCK, null, "&fCraft time: &e" + fmt(sel.time()), List.of("&7For " + q + "x: &f" + fmt(sel.time() * q)), false));
        inv.setItem(42, filler("n" + Math.min(99, sel.time()), "&fCraft time: &e" + fmt(sel.time()), List.of("&7For " + q + "x: &f" + fmt(sel.time() * q))));
        // amount (row 5, cols 2-4 = slots 47, 48, 49)
        inv.setItem(47, filler("blank", "&c- 1", List.of("&7Make less")));
        inv.setItem(48, filler("n" + q, "&fAmount: " + q, List.of()));
        inv.setItem(49, filler("blank", "&a+ 1", List.of("&7Make more")));
        // craft button (row 5, cols 5-8 = slots 50-53)
        String st = status(p, sel, q);
        String model = "blank";
        if (!levelOk || (!lockedSel && !has(p, costOf(sel, q))) || (lockedSel && count(p, "scrap") < sel.unlock())) model = "dim";
        else if (lockedSel) model = "blue";
        for (int k = 0; k < 4; k++) inv.setItem(50 + k, filler(model, st, List.of("&7" + strip(sel.name()), "&7Scrap: &f" + count(p, "scrap"))));
    }

    private String status(Player p, Rec r, int q) {
        if (wb(p) < r.level()) return "&cNeeds Workbench Level " + r.level();
        if (!unlocked(p, r)) return "&eLocked - click to unlock for " + r.unlock() + " scrap";
        if (has(p, costOf(r, q))) return "&aClick to craft " + q + "x";
        return "&cNot enough resources";
    }

    private ItemStack recipeIcon(Player p, Rec r, boolean glow) {
        List<String> lore = new ArrayList<>();
        lore.add(r.desc());
        lore.add("&7Craft time: &f" + fmt(r.time()));
        lore.add("");
        lore.add("&eCost:");
        lore.addAll(costLines(p, r.cost()));
        lore.add("");
        lore.add(status(p, r, 1));
        if (locked(p, r)) return make(Material.BARRIER, "lock_b", "&8" + strip(r.name()), lore, glow);
        return make(r.base(), r.model() + "_b", r.name(), lore, glow);
    }

    private static String strip(String s) { return s.replaceAll("&.", ""); }

    private ItemStack result(Rec r, int q) {
        List<String> lore = new ArrayList<>();
        lore.add(r.desc());
        if (r.id() == 20) { lore.clear(); lore.add("&7Right-click to heal 3 hearts."); lore.add("&7Takes 2 seconds. Don't move!"); lore.add("&0~sv~bandage~"); }
        if (r.id() == 21) { lore.clear(); lore.add("&7Right-click to heal fully and"); lore.add("&7cure poison. Takes 4 seconds. Don't move!"); lore.add("&0~sv~medkit~"); }
        ItemStack it = make(r.base(), r.model(), r.name(), lore, false);
        it.setAmount(Math.max(1, Math.min(64, q)));
        return it;
    }

    private void deliver(Player p, Job j) {
        if (j.r.id() <= 3) {
            data.set("wb." + p.getUniqueId(), j.r.id());
            save();
            p.sendMessage(c("&aYour workbench is now level " + j.r.id() + "."));
            return;
        }
        int left = j.qty;
        while (left > 0) {
            int n = Math.min(left, 64);
            left -= n;
            p.getInventory().addItem(result(j.r, n)).values().forEach(it -> p.getWorld().dropItemNaturally(p.getLocation(), it));
        }
        p.sendMessage(c("&aCrafted " + j.qty + "x " + j.r.name() + "&a."));
    }

    private void craftAction(Player p, Rec r) {
        int q = qty(p);
        if (wb(p) < r.level()) { p.sendMessage(c("&cYou need Workbench Level " + r.level() + " first.")); return; }
        if (!unlocked(p, r)) {
            if (count(p, "scrap") < r.unlock()) { p.sendMessage(c("&cYou need " + r.unlock() + " scrap to unlock this.")); return; }
            take(p, "scrap", r.unlock());
            unlock(p, r);
            p.sendMessage(c("&aUnlocked " + r.name() + "&a."));
            return;
        }
        List<Job> js = jobs.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
        if (js.size() >= 3) { p.sendMessage(c("&cYour queue is full (3).")); return; }
        if (r.id() <= 3) q = 1;
        String cost = costOf(r, q);
        if (!has(p, cost)) { p.sendMessage(c("&cYou do not have enough resources.")); return; }
        takeAll(p, cost);
        long start = js.isEmpty() ? System.currentTimeMillis() : js.get(js.size() - 1).end;
        js.add(new Job(r, q, start + 1000L * r.time() * q));
        p.sendMessage(c("&7Added to the queue: &f" + q + "x " + strip(r.name())));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, List<Job>> en : jobs.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null) continue;
            List<Job> js = en.getValue();
            boolean changed = false;
            while (!js.isEmpty() && js.get(0).end <= now) { deliver(p, js.remove(0)); changed = true; }
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder h && h.kind == 0 && (changed || !js.isEmpty())) {
                fillCraft(p, h.inv);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        List<Job> js = jobs.remove(e.getPlayer().getUniqueId());
        if (js != null) for (Job j : js) deliver(e.getPlayer(), j);
    }

    // ---------------------------------------------------------------- "Crafting" button in your own inventory

    private ItemStack button() {
        return filler("blank", "&6Crafting", List.of("&7Click to open the crafting menu"));
    }

    private void setButton(Player p) {
        if (!p.isOnline() || p.getOpenInventory().getType() != InventoryType.CRAFTING) return;
        for (int i = 1; i <= 4; i++) p.getOpenInventory().getTopInventory().setItem(i, button());
        p.updateInventory();
    }

    private void later(Player p, long ticks) { Bukkit.getScheduler().runTaskLater(plugin, () -> setButton(p), ticks); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { later(e.getPlayer(), 20L); }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) { later(e.getPlayer(), 5L); }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        if (e.getView().getType() == InventoryType.CRAFTING) {
            for (int i = 0; i <= 4; i++) e.getView().getTopInventory().setItem(i, null);
        }
        later(p, 3L);
    }

    // ---------------------------------------------------------------- /defense

    private static final int[] TIER_SLOTS = {10, 12, 14, 16};

    void openDefense(Player p) {
        Holder h = new Holder(1);
        h.inv = Bukkit.createInventory(h, 27, title((char) 0xE001, (char) 0xE002));
        fillDefense(p, h.inv);
        p.openInventory(h.inv);
    }

    private void fillDefense(Player p, Inventory inv) {
        inv.clear();
        for (int i = 0; i < TIERS.length; i++) {
            Tier t = TIERS[i];
            List<String> lore = new ArrayList<>();
            lore.add("&7Tier " + t.n());
            lore.add("");
            lore.add("&eCost:");
            for (String[] kv : parse(t.cost())) {
                int need = Integer.parseInt(kv[1]), have = count(p, kv[0]);
                lore.add((have >= need ? "&a" : "&c") + "- " + need + " x " + label(kv[0]) + " &7(you have " + have + ")");
            }
            lore.add("");
            lore.add(!t.on() ? "&cNot available yet" : has(p, t.cost()) ? "&aClick to craft" : "&cYou do not have enough");
            inv.setItem(TIER_SLOTS[i], t.on() ? make(t.icon(), null, t.name(), lore, false) : make(Material.BARRIER, "lock", "&8" + strip(t.name()), lore, false));
        }
        inv.setItem(26, make(Material.BARRIER, null, "&cClose", List.of(), false));
    }

    private void defenseAction(Player p, Tier t) {
        if (!t.on()) { p.sendMessage(c("&cThis tier is not available yet.")); return; }
        if (!has(p, t.cost())) { p.sendMessage(c("&cYou do not have enough materials.")); return; }
        if (Bukkit.getCommandMap().getCommand("raidgive") == null) { p.sendMessage(c("&cThe raid system is not loaded.")); return; }
        boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "raidgive " + t.raid() + " 1 " + p.getName());
        if (!ok) { p.sendMessage(c("&cCould not give the defense block.")); return; }
        takeAll(p, t.cost());
        p.sendMessage(c("&aCrafted " + t.name() + "&a."));
    }

    // ---------------------------------------------------------------- clicks

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getType() == InventoryType.CRAFTING && !(e.getView().getTopInventory().getHolder() instanceof Holder)) {
            int raw = e.getRawSlot();
            if (e.getClickedInventory() == e.getView().getTopInventory() && raw >= 0 && raw <= 4) {
                e.setCancelled(true);
                if (raw >= 0 && e.getWhoClicked() instanceof Player pl) Bukkit.getScheduler().runTask(plugin, () -> openCraft(pl));
            }
            return;
        }
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        int slot = e.getSlot();
        if (h.kind == 0) {
            if (slot <= 3) { p.closeInventory(); return; }
            if (slot <= 8) return;
            if (slot >= 9 && slot <= 16) {
                cat.put(p.getUniqueId(), (slot - 9) / 2 + 1);
                selected.remove(p.getUniqueId());
                openCraft(p);
                return;
            }
            if (slot >= 50 && slot <= 53) { craftAction(p, selectedRec(p)); fillCraft(p, h.inv); return; }
            if (slot == 47) { qtyOf.put(p.getUniqueId(), Math.max(1, qty(p) - 1)); fillCraft(p, h.inv); return; }
            if (slot == 49) { qtyOf.put(p.getUniqueId(), Math.min(20, qty(p) + 1)); fillCraft(p, h.inv); return; }
            for (int i = 0; i < RS.length; i++) {
                int b0 = RS[i];
                if (slot == b0 || slot == b0 + 1 || slot == b0 + 9 || slot == b0 + 10) { pick(p, h, recs(p), i); return; }
            }
        } else {
            if (slot == 26) { p.closeInventory(); return; }
            for (int i = 0; i < 4; i++) if (slot == TIER_SLOTS[i]) { defenseAction(p, TIERS[i]); fillDefense(p, h.inv); return; }
        }
    }

    private void pick(Player p, Holder h, List<Rec> l, int i) {
        if (i >= l.size()) return;
        selected.put(p.getUniqueId(), l.get(i).id());
        openCraft(p);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) { e.setCancelled(true); return; }
        if (e.getView().getType() == InventoryType.CRAFTING) {
            for (int s : e.getRawSlots()) if (s >= 0 && s <= 4) { e.setCancelled(true); return; }
        }
    }
}
