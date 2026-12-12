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
            java.util.Random rr = new java.util.Random();
            b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), Components.cactusFlesh(1 + rr.nextInt(3)));
            long delay = 30L * 60_000L;
            Block c = b;
            while (c.getType() == org.bukkit.Material.CACTUS) {
                trees.schedule(c.getWorld().getName(), c.getX(), c.getY(), c.getZ(), c.getBlockData().getAsString(), delay);
                if (c != b) c.setType(org.bukkit.Material.AIR, false);
                c = c.getRelative(0, 1, 0);
            }
            return;
        }
        if ((b.getType() == org.bukkit.Material.WARPED_SIGN || b.getType() == org.bukkit.Material.WARPED_WALL_SIGN) && !placed(b)) {
            // road sign: breaks into scrap and components, grows back after 15 minutes
            e.setDropItems(false);
            java.util.Random rr = new java.util.Random();
            org.bukkit.Location at = b.getLocation().add(0.5, 0.5, 0.5);
            b.getWorld().dropItemNaturally(at, Components.item("scrap", 1 + rr.nextInt(3)));
            if (rr.nextInt(100) < 35) b.getWorld().dropItemNaturally(at, Components.item("sheetmetal", 1 + rr.nextInt(2)));
            if (rr.nextInt(100) < 20) b.getWorld().dropItemNaturally(at, Components.item("gears", 1));
            if (rr.nextInt(100) < 12) b.getWorld().dropItemNaturally(at, Components.item("metalpipe", 1));
            if (rr.nextInt(100) < 10) b.getWorld().dropItemNaturally(at, Components.item("tarp", 1));
            trees.schedule(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), b.getBlockData().getAsString(), 15L * 60_000L);
            return;
        }
        if (!placed(b) && soft(b.getType()) && inOwnCupboard(e.getPlayer(), b)) {
            // inside your own cupboard area plants and leaves can be cleared, without drops
            e.setDropItems(false);
            return;
        }
        if (placed(b)) unmark(b);
        else e.setCancelled(true);
    }

    private static boolean soft(org.bukkit.Material m) {
        String n = m.name();
        if (n.endsWith("_LEAVES") || n.endsWith("_SAPLING")) return true;
        if (org.bukkit.Tag.FLOWERS.isTagged(m)) return true;
        switch (n) {
            case "SHORT_GRASS": case "TALL_GRASS": case "FERN": case "LARGE_FERN": case "DEAD_BUSH":
            case "SWEET_BERRY_BUSH": case "VINE": case "BROWN_MUSHROOM": case "RED_MUSHROOM": case "LILY_PAD":
            case "SUGAR_CANE": case "SEAGRASS": case "TALL_SEAGRASS": case "LEAF_LITTER": case "BUSH":
            case "SUNFLOWER": case "LILAC": case "ROSE_BUSH": case "PEONY": case "FIREFLY_BUSH": case "PINK_PETALS": case "WILDFLOWERS": case "SNOW":
                return true;
            default:
                return false;
        }
    }

    private static java.lang.reflect.Method skGet;
    private static boolean skTried;

    /** Reads a Skript variable (the cupboard script keeps its areas there). */
    private static Object sk(String name) {
        try {
            if (!skTried) {
                skTried = true;
                org.bukkit.plugin.Plugin s = org.bukkit.Bukkit.getPluginManager().getPlugin("Skript");
                if (s != null) {
                    Class<?> c = s.getClass().getClassLoader().loadClass("ch.njol.skript.variables.Variables");
                    skGet = c.getMethod("getVariable", String.class, org.bukkit.event.Event.class, boolean.class);
                }
            }
            return skGet == null ? null : skGet.invoke(null, name, null, false);
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when the block lies inside a cupboard area the player owns or is a member of. */
    private boolean inOwnCupboard(org.bukkit.entity.Player p, Block b) {
        Object ids = sk("cb::ids::" + b.getWorld().getName().toLowerCase() + "::*");
        if (!(ids instanceof Map<?, ?> m)) return false;
        String u = p.getUniqueId().toString();
        for (Object idv : m.values()) {
            String id = String.valueOf(idv);
            Object lvl = sk("cb::" + id + "::lvl");
            Object x = sk("cb::" + id + "::x");
            Object z = sk("cb::" + id + "::z");
            if (!(lvl instanceof Number) || !(x instanceof Number) || !(z instanceof Number)) continue;
            int l = ((Number) lvl).intValue();
            int r = l <= 1 ? 8 : l == 2 ? 12 : l == 3 ? 16 : 22;
            if (Math.abs(b.getX() - ((Number) x).doubleValue()) > r) continue;
            if (Math.abs(b.getZ() - ((Number) z).doubleValue()) > r) continue;
            if (u.equals(String.valueOf(sk("cb::" + id + "::owner")))) return true;
            Object mem = sk("cb::" + id + "::members::*");
            if (mem instanceof Map<?, ?> mm) {
                for (Object mv : mm.values()) if (u.equals(String.valueOf(mv))) return true;
            }
        }
        return false;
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
