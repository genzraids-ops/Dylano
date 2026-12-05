package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** Raw Sulfur and Sulfur Ingot: custom items (look comes from the resource pack), smelting recipe and /getsulfur. */
public final class SulfurItems implements CommandExecutor {
    private static NamespacedKey tag;

    private SulfurItems() {}

    static void register(GenzMapPlugin plugin) {
        tag = new NamespacedKey(plugin, "sulfur");
        try {
            Bukkit.addRecipe(new FurnaceRecipe(new NamespacedKey(plugin, "sulfur_ingot_furnace"), ingot(1), new RecipeChoice.ExactChoice(raw(1)), 0.7f, 160));
            Bukkit.addRecipe(new BlastingRecipe(new NamespacedKey(plugin, "sulfur_ingot_blast"), ingot(1), new RecipeChoice.ExactChoice(raw(1)), 0.7f, 80));
        } catch (Exception e) {
            plugin.getLogger().warning("Could not add the sulfur recipes: " + e);
        }
        final SulfurItems ex = new SulfurItems();
        Bukkit.getCommandMap().register("genzmap", new Command("getsulfur") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) { return ex.onCommand(sender, this, label, args); }
        });
    }

    private static ItemStack make(Material base, String name, String model, String kind, String line, int n) {
        ItemStack it = new ItemStack(base, Math.max(1, n));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text(name, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        NamespacedKey nk = NamespacedKey.fromString(model);
        if (nk != null) m.setItemModel(nk);
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind);
        it.setItemMeta(m);
        return it;
    }

    /** Base item has no use or smelting recipe of its own; the pack replaces how it looks. */
    public static ItemStack raw(int n) { return make(Material.NAUTILUS_SHELL, "Raw Sulfur", "genzmap:raw_sulfur", "raw", "Smelt it in a furnace.", n); }

    public static ItemStack ingot(int n) { return make(Material.ECHO_SHARD, "Sulfur Ingot", "genzmap:sulfur_ingot", "ingot", "Refined sulfur.", n); }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
        if (!p.hasPermission("genzmap.admin")) { p.sendMessage("No permission."); return true; }
        String what = a.length > 0 ? a[0].toLowerCase() : "raw";
        int n = 1;
        if (a.length > 1) { try { n = Math.max(1, Math.min(2304, Integer.parseInt(a[1]))); } catch (NumberFormatException ignored) { } }
        ItemStack it = what.startsWith("i") ? ingot(n) : raw(n);
        p.getInventory().addItem(it);
        p.sendMessage("Gave " + n + " " + (what.startsWith("i") ? "Sulfur Ingot" : "Raw Sulfur") + ".");
        return true;
    }
}
