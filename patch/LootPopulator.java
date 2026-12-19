package net.genzraid.map;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Fills the chests that the procedural buildings placed with loot that fits the place. */
public final class LootPopulator extends BlockPopulator {
    @Override
    public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
        List<Object[]> list = Structures.LOOT.remove(Structures.key(cx, cz));
        if (list == null) return;
        List<Object[]> copy;
        synchronized (list) { copy = new ArrayList<>(list); }
        for (Object[] o : copy) {
            int x = (Integer) o[0], y = (Integer) o[1], z = (Integer) o[2];
            try {
                if (!region.isInRegion(x, y, z)) continue;
                region.setBlockData(x, y, z, Bukkit.createBlockData((String) o[3]));
                BlockState st = region.getBlockState(x, y, z);
                if (st instanceof Chest c) fill(c.getBlockInventory(), (String) o[4], random);
            } catch (Exception ignored) { }
        }
    }

    private static final Object[][] COMMON = {
            {Material.BREAD, 1, 4, 10}, {Material.COOKED_BEEF, 1, 3, 8}, {Material.APPLE, 1, 3, 8}, {Material.ARROW, 4, 16, 8},
            {Material.COAL, 2, 8, 8}, {Material.IRON_INGOT, 1, 4, 6}, {Material.STICK, 2, 8, 6}, {Material.TORCH, 4, 16, 6},
            {Material.GOLD_INGOT, 1, 3, 3}, {Material.LEATHER, 1, 4, 3}, {Material.BONE, 1, 4, 3}, {Material.GUNPOWDER, 1, 4, 3}
    };
    private static final Object[][] GEAR = {
            {Material.IRON_SWORD, 1, 1, 3}, {Material.IRON_PICKAXE, 1, 1, 3}, {Material.IRON_AXE, 1, 1, 2}, {Material.BOW, 1, 1, 3},
            {Material.IRON_HELMET, 1, 1, 2}, {Material.IRON_CHESTPLATE, 1, 1, 2}, {Material.IRON_LEGGINGS, 1, 1, 2}, {Material.IRON_BOOTS, 1, 1, 2},
            {Material.SHIELD, 1, 1, 2}, {Material.CROSSBOW, 1, 1, 2}, {"metalpipe", 1, 2, 3}, {"metalspring", 1, 2, 3}, {"gears", 1, 3, 3}, {"sheetmetal", 1, 3, 3}, {Material.GOLDEN_APPLE, 1, 2, 2}, {Material.TNT, 1, 4, 3}
    };
    private static final Object[][] RARE = {
            {Material.DIAMOND, 1, 3, 3}, {Material.EMERALD, 1, 4, 3}, {Material.ENDER_PEARL, 1, 3, 2}, {Material.GOLDEN_APPLE, 1, 2, 3},
            {Material.DIAMOND_SWORD, 1, 1, 1}, {Material.DIAMOND_PICKAXE, 1, 1, 1}, {Material.ENCHANTED_GOLDEN_APPLE, 1, 1, 1}, {Material.NETHERITE_SCRAP, 1, 2, 1}
    };
    private static final Object[][] CRATE = {
            {"sheetmetal", 1, 3, 8}, {"gears", 1, 3, 8}, {"metalpipe", 1, 2, 6}, {"metalspring", 1, 2, 6}, {"metalblade", 1, 2, 5},
            {"sheetmetal", 1, 3, 6}, {"sticks", 4, 10, 6}, {"tarp", 1, 2, 5}, {"glue", 1, 2, 4}, {"ducttape", 1, 2, 4},
            {"sewingkit", 1, 1, 3}, {"fuse", 1, 1, 3}, {"propane", 1, 1, 2}, {"cctv", 1, 1, 1}, {"targeting", 1, 1, 1}, {"cloth", 2, 6, 6}
    };
    private static final Object[][] MINE = {
            {Material.RAW_IRON, 2, 8, 10}, {Material.RAW_GOLD, 1, 5, 6}, {Material.COAL, 4, 16, 10}, {Material.RAW_COPPER, 2, 8, 6},
            {Material.REDSTONE, 4, 12, 6}, {Material.LAPIS_LAZULI, 2, 8, 5}, {Material.IRON_PICKAXE, 1, 1, 4}, {Material.RAIL, 8, 24, 6},
            {Material.TORCH, 8, 24, 6}, {"gears", 1, 3, 5}, {Material.TNT, 2, 6, 4}, {Material.DIAMOND, 1, 3, 3}, {Material.BREAD, 2, 5, 5}
    };

    private void fill(Inventory inv, String kind, Random r) {
        int n = 3 + r.nextInt(5);
        Object[][][] tables;
        switch (kind) {
            case "crate" -> tables = new Object[][][]{CRATE, CRATE, CRATE, COMMON};
            case "mine" -> tables = new Object[][][]{MINE, MINE, COMMON};
            case "cave" -> tables = new Object[][][]{MINE, RARE, COMMON};
            case "temple" -> tables = new Object[][][]{RARE, RARE, COMMON, GEAR};
            case "military", "outpost", "research" -> tables = new Object[][][]{GEAR, GEAR, COMMON, RARE};
            case "city" -> tables = new Object[][][]{COMMON, COMMON, GEAR};
            default -> tables = new Object[][][]{COMMON, COMMON, COMMON, GEAR};
        }
        for (int i = 0; i < n; i++) {
            Object[][] t = tables[r.nextInt(tables.length)];
            int total = 0;
            for (Object[] e : t) total += (Integer) e[3];
            int pick = r.nextInt(total);
            for (Object[] e : t) {
                pick -= (Integer) e[3];
                if (pick < 0) {
                    int lo = (Integer) e[1], hi = (Integer) e[2];
                    int amt = lo + r.nextInt(hi - lo + 1);
                    ItemStack st;
                    if (e[0] instanceof String key) st = key.equals("cloth") ? Components.cloth(amt) : Components.item(key, amt);
                    else st = new ItemStack((Material) e[0], amt);
                    inv.setItem(r.nextInt(inv.getSize()), st);
                    break;
                }
            }
        }
    }
}
