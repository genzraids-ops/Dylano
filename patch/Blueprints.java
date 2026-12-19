package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Blueprint items. They are found in crates and barrels and developed in the /craft menu. Every craftable thing that is not "standard" has one. */
public final class Blueprints {
    private Blueprints() {}

    public record Bp(String key, String name, String group, int weight) {}

    public static final Map<String, Bp> ALL = new LinkedHashMap<>();

    private static void bp(String key, String name, String group, int w) { ALL.put(key, new Bp(key, name, group, w)); }

    static {
        // weapons
        bp("revolver", "Revolver", "Weapon", 6); bp("pistol", "Pistol", "Weapon", 6); bp("smg", "SMG", "Weapon", 4);
        bp("shotgun", "Shotgun", "Weapon", 4); bp("rifle", "Assault Rifle", "Weapon", 2); bp("bolt", "Bolt Action Rifle", "Weapon", 2);
        bp("crossbow", "Crossbow", "Weapon", 5); bp("machete", "Machete", "Weapon", 6); bp("metalspear", "Metal Spear", "Weapon", 6);
        bp("satchel", "Satchel Charge", "Weapon", 2); bp("grenade", "Grenade", "Weapon", 3);
        // armor
        bp("metalhelmet", "Metal Helmet", "Armor", 4); bp("metalchest", "Metal Chestplate", "Armor", 3); bp("metalpants", "Metal Leggings", "Armor", 4);
        bp("metalboots", "Metal Boots", "Armor", 4); bp("signvest", "Road Sign Vest", "Armor", 5);
        // tools and medical
        bp("metalhatchet", "Metal Hatchet", "Tool", 6); bp("metalpick", "Metal Pickaxe", "Tool", 6); bp("medkit", "Medkit", "Medical", 5);
        bp("furnace", "Large Furnace", "Tool", 4);
        // building
        bp("sheetdoor", "Sheet Metal Door", "Building", 7); bp("metalwall", "Metal Wall", "Building", 6); bp("metalfloor", "Metal Floor", "Building", 6);
        bp("metalfound", "Metal Foundation", "Building", 5); bp("stonewall", "Stone Wall", "Building", 8); bp("stonefloor", "Stone Floor", "Building", 8);
        bp("stonefound", "Stone Foundation", "Building", 7); bp("metalwindow", "Metal Window", "Building", 5);
        // defense blocks
        bp("stonedefense", "Stone Defense", "Defense", 6); bp("irondefense", "Stone + Iron Defense", "Defense", 4); bp("harddefense", "Hard Iron Defense", "Defense", 2);
    }

    private static NamespacedKey tag;
    static void init(GenzMapPlugin plugin) { tag = new NamespacedKey(plugin, "blueprint"); }
    public static NamespacedKey tagKey() { return tag; }

    public static ItemStack item(String key, int n) {
        Bp b = ALL.get(key);
        if (b == null) return new ItemStack(Material.PAPER, Math.max(1, n));
        ItemStack it = new ItemStack(Material.PAPER, Math.max(1, n));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Blueprint: " + b.name(), NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        l.add(Component.text(b.group() + " blueprint", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        l.add(Component.text("Develop it in the /craft menu to learn how to make it.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        m.lore(l);
        NamespacedKey nk = NamespacedKey.fromString("genzmap:blueprint");
        if (nk != null) m.setItemModel(nk);
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, key);
        it.setItemMeta(m);
        return it;
    }

    /** The blueprint key of an item, or null when it is not a blueprint. */
    public static String keyOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(tag, PersistentDataType.STRING);
    }

    public static String random(Random r) {
        int total = 0;
        for (Bp b : ALL.values()) total += b.weight();
        int pick = r.nextInt(total);
        for (Bp b : ALL.values()) { pick -= b.weight(); if (pick < 0) return b.key(); }
        return "revolver";
    }

    /** Random blueprint of one group (Weapon, Armor, ...), for the military crate. */
    public static String random(Random r, String group) {
        List<Bp> l = new ArrayList<>();
        for (Bp b : ALL.values()) if (b.group().equalsIgnoreCase(group)) l.add(b);
        if (l.isEmpty()) return random(r);
        return l.get(r.nextInt(l.size())).key();
    }
}
