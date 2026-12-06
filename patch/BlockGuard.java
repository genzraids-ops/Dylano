package net.genzraid.map;

import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.type.Door;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The generated world cannot be broken. Only blocks that players placed (or grew from a sapling) can be broken. */
public final class BlockGuard implements Listener {
    static BlockGuard INSTANCE;
    private final GenzMapPlugin plugin;
    private final NamespacedKey key;
    private final Map<Long, Set<Integer>> cache = new ConcurrentHashMap<>();

    private final TreeManager trees;

    BlockGuard(GenzMapPlugin plugin, TreeManager trees) {
        this.plugin = plugin;
        this.trees = trees;
        this.key = new NamespacedKey(plugin, "placed");
        INSTANCE = this;
    }

    private boolean inMap(Block b) {
        World w = plugin.getMapWorld();
        return w != null && b.getWorld().equals(w);
    }

    private static long ck(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xffffffffL); }
    private static int local(Block b) { return (b.getX() & 15) | ((b.getZ() & 15) << 4) | ((b.getY() + 64) << 8); }

    private Set<Integer> set(Chunk c) {
        return cache.computeIfAbsent(ck(c.getX(), c.getZ()), k -> {
            Set<Integer> s = new HashSet<>();
            int[] a = c.getPersistentDataContainer().get(key, PersistentDataType.INTEGER_ARRAY);
            if (a != null) for (int v : a) s.add(v);
            return s;
        });
    }

    private void save(Chunk c, Set<Integer> s) {
        int[] a = new int[s.size()];
        int i = 0;
        for (int v : s) a[i++] = v;
        c.getPersistentDataContainer().set(key, PersistentDataType.INTEGER_ARRAY, a);
    }

    private boolean placed(Block b) {
        Set<Integer> s = set(b.getChunk());
        synchronized (s) { return s.contains(local(b)); }
    }

    void markAll(List<Block> blocks) {
        java.util.Map<Long, Chunk> changed = new java.util.HashMap<>();
        for (Block b : blocks) {
            Chunk c = b.getChunk();
            Set<Integer> s = set(c);
            synchronized (s) { if (s.add(local(b))) changed.put(ck(c.getX(), c.getZ()), c); }
        }
        for (Chunk c : changed.values()) {
            Set<Integer> s = set(c);
            synchronized (s) { save(c, s); }
        }
    }

    private void mark(List<Block> blocks) { markAll(blocks); }

    /** Marks one block as player-owned (used when a broken resource block grows back). */
    static void markPlaced(Block b) {
        if (INSTANCE != null && INSTANCE.inMap(b)) INSTANCE.markAll(List.of(b));
    }

    private void unmark(Block b) {
        Chunk c = b.getChunk();
        Set<Integer> s = set(c);
        synchronized (s) { if (s.remove(local(b))) save(c, s); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (!inMap(b)) return;
        List<Block> l = new ArrayList<>();
        l.add(b);
        if (b.getBlockData() instanceof Door) l.add(b.getRelative(0, 1, 0));
        if (e instanceof BlockMultiPlaceEvent mp) for (BlockState s : mp.getReplacedBlockStates()) l.add(s.getBlock());
        mark(l);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        if (!inMap(e.getLocation().getBlock())) return;
        List<Block> l = new ArrayList<>();
        for (BlockState s : e.getBlocks()) l.add(s.getBlock());
        mark(l);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!inMap(b) || e.getPlayer().hasPermission("genzmap.bypass")) return;
        if (b.getType() == org.bukkit.Material.CACTUS && !placed(b)) {
            // natural cactus can be cut (a custom food will be added later); the whole stack grows back slowly
            e.setDropItems(false);
            long delay = 30L * 60_000L;
            Block c = b;
            while (c.getType() == org.bukkit.Material.CACTUS) {
                trees.schedule(c.getWorld().getName(), c.getX(), c.getY(), c.getZ(), c.getBlockData().getAsString(), delay);
                if (c != b) c.setType(org.bukkit.Material.AIR, false);
                c = c.getRelative(0, 1, 0);
            }
            return;
        }
        if (placed(b)) unmark(b);
        else e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (inMap(e.getBlock()) && !placed(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (inMap(e.getLocation().getBlock())) e.blockList().removeIf(b -> !placed(b));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (inMap(e.getBlock())) e.blockList().removeIf(b -> !placed(b));
    }

    @EventHandler
    public void onUnload(ChunkUnloadEvent e) {
        cache.remove(ck(e.getChunk().getX(), e.getChunk().getZ()));
    }
}
