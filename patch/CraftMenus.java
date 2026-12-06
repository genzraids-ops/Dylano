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

/** /craft (workbench levels, tools, medical) and /defense (craft defense blocks): chest menus drawn by the resource pack. */
public final class CraftMenus implements Listener {
    private static final Key FONT = Key.key("genzmap", "craft");
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.legacyAmpersand();

    /** A recipe of the /craft menu. cost = "key:amount,key:amount" (wood, iron, string, scrap). */
    private record Rec(int id, int cat, String name, String desc, String model, Material base, String cost, int level, int unlock) {}

    private static final Rec[] RECIPES = {
            new Rec(1, 1, "&6Workbench Level 1", "&7Unlocks the Level 1 recipes.", "workbench1", Material.CRAFTING_TABLE, "wood:200,iron:50,scrap:30", 0, 0),
            new Rec(2, 1, "&6Workbench Level 2", "&7Unlocks the Level 2 recipes.", "workbench2", Material.SMITHING_TABLE, "wood:300,iron:150,scrap:100", 1, 0),
            new Rec(3, 1, "&6Workbench Level 3", "&7Unlocks the Level 3 recipes.", "workbench3", Material.ANVIL, "iron:500,scrap:250", 2, 0),
            new Rec(10, 2, "&fHatchet", "&7Chops trees fast.", "hatchet", Material.IRON_AXE, "wood:50,iron:20", 1, 20),
            new Rec(11, 2, "&fPickaxe", "&7Mines stone and ore.", "pickaxe", Material.IRON_PICKAXE, "wood:50,iron:20", 1, 30),
            new Rec(12, 2, "&fSpear", "&7A simple melee weapon.", "spear", Material.STICK, "wood:100,iron:10", 1, 25),
            new Rec(20, 3, "&fBandage", "&7Stops bleeding and heals a little.", "bandage", Material.PAPER, "string:3", 1, 15),
            new Rec(21, 3, "&aMedkit", "&7Heals a lot.", "medkit", Material.RED_DYE, "string:10,iron:10,scrap:10", 2, 60),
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
            NamespacedKey nk = new NamespacedKey("genzmap", model);
            m.setItemModel(nk);
        }
        if (glow) m.setEnchantmentGlintOverride(true);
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

    private Rec[] inCat(int c) {
        List<Rec> l = new ArrayList<>();
        for (Rec r : RECIPES) if (r.cat() == c) l.add(r);
        return l.toArray(new Rec[0]);
    }

    private final Map<UUID, Integer> selected = new HashMap<>();

    private int slotOf(int i) { return 9 * (1 + i / 4) + 2 + i % 4; }

    private char bgChar(Player p) {
        int lvl = Math.max(0, Math.min(3, wb(p)));
        return (char) (0xE010 + lvl * 3 + (cat.getOrDefault(p.getUniqueId(), 1) - 1));
    }

    private Rec selectedRec(Player p) {
        int c = cat.getOrDefault(p.getUniqueId(), 1);
        Rec[] list = inCat(c);
        int id = selected.getOrDefault(p.getUniqueId(), -1);
        for (Rec r : list) if (r.id() == id) return r;
        return list[0];
    }

    void openCraft(Player p) {
        Holder h = new Holder(0);
        h.inv = Bukkit.createInventory(h, 54, title((char) 0xE001, bgChar(p)));
        fillCraft(p, h.inv);
        p.openInventory(h.inv);
    }

    private ItemStack filler(String model, String name, List<String> lore) {
        return make(Material.PAPER, model, name, lore, false);
    }

    private static final String[] CAT_NAMES = {"Workbench", "Tools", "Healing"};

    private Material resBase(String key) {
        return switch (key) {
            case "wood", "planks" -> Material.OAK_PLANKS;
            case "stone" -> Material.STONE;
            case "iron" -> Material.IRON_INGOT;
            case "string" -> Material.STRING;
            default -> Material.IRON_NUGGET;
        };
    }

    private void fillCraft(Player p, Inventory inv) {
        inv.clear();
        int cur = cat.getOrDefault(p.getUniqueId(), 1);
        Rec sel = selectedRec(p);
        for (int i = 0; i < 3; i++) {
            boolean on = cur == i + 1;
            ItemStack f = filler("blank", (on ? "&a" : "&7") + CAT_NAMES[i], List.of(on ? "&aSelected" : "&eClick to open"));
            inv.setItem(9 * (i + 1), f);
            inv.setItem(9 * (i + 1) + 1, f.clone());
        }
        Rec[] list = inCat(cur);
        for (int i = 0; i < list.length && i < 16; i++) inv.setItem(slotOf(i), recipeIcon(p, list[i], list[i].id() == sel.id()));
        inv.setItem(16, recipeIcon(p, sel, false));
        // what it needs
        boolean levelOk = wb(p) >= sel.level();
        boolean isUnlocked = unlocked(p, sel);
        if (!levelOk) {
            inv.setItem(33, make(Material.BARRIER, "lock", "&cNeeds Workbench Level " + sel.level(), List.of("&7Craft the workbench first."), false));
        } else if (!isUnlocked) {
            int have = count(p, "scrap");
            ItemStack it = scrap(Math.min(64, sel.unlock()));
            ItemMeta m = it.getItemMeta();
            m.displayName(c("&eUnlock: " + sel.unlock() + " scrap"));
            m.lore(List.of(c((have >= sel.unlock() ? "&a" : "&c") + "You have " + have)));
            it.setItemMeta(m);
            inv.setItem(33, it);
        } else {
            String[][] req = parse(sel.cost());
            for (int k = 0; k < req.length && k < 3; k++) {
                int need = Integer.parseInt(req[k][1]), have = count(p, req[k][0]);
                ItemStack it = "scrap".equals(req[k][0]) ? scrap(Math.min(64, need))
                        : make(resBase(req[k][0]), null, "&f" + label(req[k][0]), List.of(), false);
                ItemMeta m = it.getItemMeta();
                m.displayName(c("&f" + need + " x " + label(req[k][0])));
                m.lore(List.of(c((have >= need ? "&a" : "&c") + "You have " + have)));
                it.setItemMeta(m);
                it.setAmount(Math.max(1, Math.min(64, need)));
                inv.setItem(33 + k, it);
            }
        }
        // craft button: 3 slots, dimmed when you can not do it
        String st = status(p, sel);
        String model = "blank";
        if (!levelOk || (isUnlocked && !has(p, sel.cost())) || (!isUnlocked && count(p, "scrap") < sel.unlock())) model = "dim";
        else if (!isUnlocked) model = "blue";
        for (int k = 0; k < 3; k++) inv.setItem(51 + k, filler(model, st, List.of("&7" + strip(sel.name()))));
        inv.setItem(45, make(Material.BARRIER, null, "&cClose", List.of(), false));
        inv.setItem(47, make(Material.IRON_NUGGET, "scrap", "&6Scrap: " + count(p, "scrap"), List.of("&7Workbench level: &f" + wb(p)), false));
    }

    private String status(Player p, Rec r) {
        if (wb(p) < r.level()) return "&cNeeds Workbench Level " + r.level();
        if (!unlocked(p, r)) return "&eLocked - click to unlock for " + r.unlock() + " scrap";
        if (has(p, r.cost())) return "&aClick to craft";
        return "&cNot enough resources";
    }

    private ItemStack recipeIcon(Player p, Rec r, boolean glow) {
        List<String> lore = new ArrayList<>();
        lore.add(r.desc());
        lore.add("");
        lore.add("&eCost:");
        lore.addAll(costLines(p, r.cost()));
        lore.add("");
        lore.add(status(p, r));
        boolean locked = wb(p) >= r.level() && !unlocked(p, r);
        if (locked) return make(Material.BARRIER, "lock", "&8" + strip(r.name()), lore, glow);
        return make(r.base(), r.model(), r.name(), lore, glow);
    }

    private static String strip(String s) { return s.replaceAll("&.", ""); }

    private ItemStack result(Rec r) {
        List<String> lore = new ArrayList<>();
        lore.add(r.desc());
        if (r.id() == 20) { lore.clear(); lore.add("&7Right-click to heal 3 hearts."); lore.add("&7Takes 2 seconds. Don't move!"); lore.add("&0~sv~bandage~"); }
        if (r.id() == 21) { lore.clear(); lore.add("&7Right-click to heal fully and"); lore.add("&7cure poison. Takes 4 seconds. Don't move!"); lore.add("&0~sv~medkit~"); }
        return make(r.base(), r.model(), r.name(), lore, false);
    }

    private void craftAction(Player p, Rec r) {
        if (wb(p) < r.level()) { p.sendMessage(c("&cYou need Workbench Level " + r.level() + " first.")); return; }
        if (!unlocked(p, r)) {
            if (count(p, "scrap") < r.unlock()) { p.sendMessage(c("&cYou need " + r.unlock() + " scrap to unlock this.")); return; }
            take(p, "scrap", r.unlock());
            unlock(p, r);
            p.sendMessage(c("&aUnlocked " + r.name() + "&a."));
            return;
        }
        if (!has(p, r.cost())) { p.sendMessage(c("&cYou do not have enough resources.")); return; }
        takeAll(p, r.cost());
        if (r.id() <= 3) {
            data.set("wb." + p.getUniqueId(), r.id());
            save();
            p.sendMessage(c("&aYour workbench is now level " + r.id() + "."));
        } else {
            p.getInventory().addItem(result(r)).values().forEach(it -> p.getWorld().dropItemNaturally(p.getLocation(), it));
            p.sendMessage(c("&aCrafted " + r.name() + "&a."));
        }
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
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        int slot = e.getSlot();
        if (h.kind == 0) {
            if (slot == 45) { p.closeInventory(); return; }
            for (int i = 0; i < 3; i++) {
                if (slot == 9 * (i + 1) || slot == 9 * (i + 1) + 1) {
                    cat.put(p.getUniqueId(), i + 1);
                    selected.remove(p.getUniqueId());
                    openCraft(p);
                    return;
                }
            }
            if (slot >= 51 && slot <= 53) {
                int before = wb(p);
                craftAction(p, selectedRec(p));
                if (wb(p) != before) openCraft(p); else fillCraft(p, h.inv);
                return;
            }
            int r = slot / 9, col = slot % 9;
            if (r >= 1 && r <= 4 && col >= 2 && col <= 5) {
                Rec[] list = inCat(cat.getOrDefault(p.getUniqueId(), 1));
                int i = (r - 1) * 4 + (col - 2);
                if (i < list.length) { selected.put(p.getUniqueId(), list[i].id()); fillCraft(p, h.inv); }
            }
        } else {
            if (slot == 26) { p.closeInventory(); return; }
            for (int i = 0; i < 4; i++) if (slot == TIER_SLOTS[i]) { defenseAction(p, TIERS[i]); fillDefense(p, h.inv); return; }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
