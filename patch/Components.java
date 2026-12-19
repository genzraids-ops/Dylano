package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rust-style components, cactus flesh and cloth. The lore tag (black last line) matches the Skript recipe system (zz_components.sk, zz_materials.sk). */
public final class Components {
    private Components() {}

    private record Def(Material base, String name, String lore, String tag) {}

    private static final Map<String, Def> DEFS = new LinkedHashMap<>();

    private static void def(String key, Material m, String name, String lore) { DEFS.put(key, new Def(m, name, lore, "~gz~c~" + key + "~")); }

    static {
        def("gears", Material.IRON_NUGGET, "Gears", "Small metal gears for machines and weapons.");
        def("metalpipe", Material.BLAZE_ROD, "Metal Pipe", "A sturdy pipe. Used for gun barrels.");
        def("metalspring", Material.FIREWORK_STAR, "Metal Spring", "A strong spring for gun mechanisms.");
        def("metalblade", Material.SHEARS, "Metal Blade", "A sharp blade for melee weapons and tools.");
        def("sheetmetal", Material.COPPER_INGOT, "Sheet Metal", "Flat metal plates for doors and armor.");
        def("sticks", Material.STICK, "Sticks", "Simple sticks for spears and tools.");
        def("tarp", Material.PHANTOM_MEMBRANE, "Tarp", "Waterproof sheet for covers and vehicles.");
        def("glue", Material.SLIME_BALL, "Glue", "Holds things together.");
        def("ducttape", Material.CLAY_BALL, "Duct Tape", "Fixes almost anything.");
        def("sewingkit", Material.NAME_TAG, "Sewing Kit", "Needed for clothing and sleeping bags.");
        def("fuse", Material.GLOWSTONE_DUST, "Electric Fuse", "A fuse for electrical devices.");
        def("propane", Material.FIREWORK_ROCKET, "Empty Propane Tank", "An empty tank, useful in vehicles and rockets.");
        def("cctv", Material.SPYGLASS, "CCTV Camera", "A camera for security systems.");
        def("targeting", Material.CLOCK, "Targeting Computer", "Used in turrets and advanced electronics.");
    }

    /** True when the item is the given component (checked by its hidden lore tag). */
    public static boolean is(ItemStack it, String key) {
        if (it == null || !it.hasItemMeta()) return false;
        List<Component> l = it.getItemMeta().lore();
        if (l == null) return false;
        String want = "~gz~c~" + key + "~";
        for (Component x : l) if (net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(x).contains(want)) return true;
        return false;
    }

    public static boolean has(String key) { return DEFS.containsKey(key); }

    private static ItemStack make(Material base, int n, String name, String lore1, String lore2, String tag) {
        ItemStack it = new ItemStack(base, Math.max(1, n));
        ItemMeta im = it.getItemMeta();
        im.displayName(Component.text(name, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        l.add(Component.text(lore1, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        if (lore2 != null) l.add(Component.text(lore2, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        l.add(Component.text(tag, NamedTextColor.BLACK));
        im.lore(l);
        it.setItemMeta(im);
        return it;
    }

    public static ItemStack item(String key, int n) {
        Def d = DEFS.get(key);
        if (d == null) return new ItemStack(Material.STICK, n);
        return make(d.base(), n, d.name(), d.lore(), "Found in crates and on road signs.", d.tag());
    }

    /** Same item as mtCloth() in zz_materials.sk. */
    public static ItemStack cloth(int n) { return make(Material.STRING, n, "Cloth", "Soft cloth.", null, "~mt~cloth~"); }

    public static ItemStack cactusFlesh(int n) { return make(Material.GREEN_DYE, n, "Cactus Flesh", "Juicy cactus meat. Eat it or use it.", null, "~gz~cactus~"); }
}
