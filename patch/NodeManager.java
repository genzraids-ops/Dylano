package net.genzraid.map;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Breaking a resource node: sulfur ore gives Raw Sulfur, and every node block grows back after a while. */
public final class NodeManager implements Listener {
    private final GenzMapPlugin plugin;
    private final TreeManager trees;
    private final File file;
    private final long regrowMs;
    private final Random rnd = new Random();

    NodeManager(GenzMapPlugin plugin, TreeManager trees) {
        this.plugin = plugin;
        this.trees = trees;
        this.file = new File(plugin.getDataFolder(), "nodes.txt");
        this.regrowMs = Math.max(1L, plugin.getConfig().getLong("node-regrow-minutes", 10L)) * 60_000L;
        load();
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::save, 6000L, 6000L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        World w = plugin.getMapWorld();
        if (w == null || !b.getWorld().equals(w)) return;
        String data = Nodes.REG.get(Nodes.key(b.getX(), b.getY(), b.getZ()));
        if (data == null) return;
        if (b.getType() == Material.NETHER_GOLD_ORE) {
            e.setDropItems(false);
            ItemStack tool = e.getPlayer().getInventory().getItemInMainHand();
            if (b.isPreferredTool(tool)) {
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), SulfurItems.raw(1 + rnd.nextInt(3)));
            }
        }
        trees.schedule(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), data, regrowMs);
    }

    void save() {
        try {
            List<String> out = new ArrayList<>();
            for (Map.Entry<Long, String> en : Nodes.REG.entrySet()) {
                long k = en.getKey();
                int x = (int) (k & 0x3FFFFFF) - 33554432;
                int y = (int) ((k >> 26) & 0xFFF) - 2048;
                int z = (int) ((k >> 38) & 0x3FFFFFF) - 33554432;
                out.add(x + " " + y + " " + z + " " + en.getValue());
            }
            Files.write(file.toPath(), out, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not save nodes.txt: " + ex);
        }
    }

    private void load() {
        if (!file.exists()) return;
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.split(" ", 4);
                if (p.length < 4) continue;
                Nodes.REG.put(Nodes.key(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])), p[3]);
            }
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not read nodes.txt: " + ex);
        }
    }
}
