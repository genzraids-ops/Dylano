package net.genzraid.map;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.generator.LimitedRegion;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** /genzplace tree|node <type> [count] [radius]: places trees and resource nodes (stone, coal, iron, sulfur) for the owner. */
public final class PlaceCommand extends Command {
    private final GenzMapPlugin plugin;
    private final BlockGuard guard;
    private final Gather gather;
    private final Random rnd = new Random();

    PlaceCommand(GenzMapPlugin plugin, BlockGuard guard, Gather gather) {
        super("genzplace", "Place trees and resource nodes", "/genzplace <tree|node> <type> [count] [radius]", List.of("plaats"));
        this.plugin = plugin;
        this.guard = guard;
        this.gather = gather;
    }

    private static final String[] TREES = {"random", "oak", "birch", "big", "1", "2", "3", "4", "5"};
    private static final String[] NODES = {"random", "stone", "coal", "iron", "sulfur"};

    @Override
    public List<String> tabComplete(CommandSender s, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) { out.add("tree"); out.add("node"); }
        else if (a.length == 2) for (String t : a[0].equalsIgnoreCase("tree") ? TREES : NODES) out.add(t);
        else if (a.length == 3) { out.add("1"); out.add("10"); out.add("50"); }
        else if (a.length == 4) { out.add("20"); out.add("40"); out.add("80"); }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(last));
        return out;
    }

    private static void msg(CommandSender s, String m) { s.sendMessage(net.kyori.adventure.text.Component.text(m)); }

    @Override
    public boolean execute(CommandSender s, String label, String[] a) {
        if (!(s instanceof Player p) || !p.isOp()) { msg(s, "Alleen voor ops."); return true; }
        World w = plugin.getMapWorld();
        if (w == null || !p.getWorld().equals(w)) { msg(p, "Dit kan alleen in de wereld genzmap."); return true; }
        if (a.length < 2 || !(a[0].equalsIgnoreCase("tree") || a[0].equalsIgnoreCase("node"))) {
            msg(p, "Gebruik: /genzplace tree <random|oak|birch|big|1-5> [aantal] [radius]");
            msg(p, "         /genzplace node <random|stone|coal|iron|sulfur> [aantal] [radius]");
            msg(p, "Zonder aantal: 1 op het blok waar je naar kijkt. Met aantal: verspreid om je heen.");
            return true;
        }
        boolean tree = a[0].equalsIgnoreCase("tree");
        String type = a[1].toLowerCase(Locale.ROOT);
        int count = 1, radius = 30;
        try {
            if (a.length > 2) count = Math.max(1, Math.min(400, Integer.parseInt(a[2])));
            if (a.length > 3) radius = Math.max(3, Math.min(250, Integer.parseInt(a[3])));
        } catch (NumberFormatException ex) { msg(p, "Aantal en radius moeten getallen zijn."); return true; }
        int done = 0, tries = 0;
        List<int[]> used = new ArrayList<>();
        int gap = tree ? 4 : 8;
        while (done < count && tries < count * 25) {
            tries++;
            Block ground;
            if (count == 1 && a.length <= 2) {
                Block t = p.getTargetBlockExact(120);
                if (t == null) { msg(p, "Kijk naar een blok op de grond."); return true; }
                ground = t;
                if (tries > 1) break;
            } else {
                double ang = rnd.nextDouble() * Math.PI * 2, r = Math.sqrt(rnd.nextDouble()) * radius;
                int x = p.getLocation().getBlockX() + (int) Math.round(Math.cos(ang) * r), z = p.getLocation().getBlockZ() + (int) Math.round(Math.sin(ang) * r);
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                ground = w.getBlockAt(x, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
                boolean close = false;
                for (int[] u : used) if (Math.abs(u[0] - x) < gap && Math.abs(u[1] - z) < gap) { close = true; break; }
                if (close) continue;
            }
            Material g = ground.getType();
            boolean okGround = tree ? (g == Material.GRASS_BLOCK || g == Material.DIRT || g == Material.PODZOL || g == Material.COARSE_DIRT)
                    : (g == Material.GRASS_BLOCK || g == Material.SAND || g == Material.RED_SAND || g == Material.DIRT || g == Material.COARSE_DIRT);
            if (!okGround) continue;
            int x = ground.getX(), y = ground.getY(), z = ground.getZ();
            List<Block> touched = new ArrayList<>();
            java.util.Map<Long, String> orig = new java.util.HashMap<>();
            LimitedRegion region = region(w, touched, orig);
            boolean ok;
            String kind = "tree";
            if (tree) ok = placeTree(w, region, type, x, y, z, touched);
            else { kind = nodeKind(type); ok = placeNode(region, kind, x, y, z); }
            if (ok) {
                done++; used.add(new int[]{x, z});
                for (Block b : touched) if (b.getBlockData() instanceof Leaves lv && !lv.isPersistent()) { lv.setPersistent(true); b.setBlockData(lv, false); }
                gather.create(w, kind, touched, orig);
            }
        }
        msg(p, done + " " + (tree ? "boom/bomen" : "node(s)") + " geplaatst" + (done < count ? " (van " + count + ", de rest paste niet)" : "") + ".");
        return true;
    }

    private boolean placeTree(World w, LimitedRegion region, String type, int x, int y, int z, List<Block> touched) {
        int custom = -1;
        TreeType vanilla = null;
        switch (type) {
            case "oak" -> vanilla = TreeType.TREE;
            case "birch" -> vanilla = TreeType.BIRCH;
            case "big" -> custom = 5;
            case "1", "2", "3", "4", "5" -> custom = Integer.parseInt(type) - 1;
            default -> {
                double pick = rnd.nextDouble();
                if (pick < 0.30) custom = rnd.nextInt(5);
                else vanilla = rnd.nextInt(4) == 0 ? TreeType.BIRCH : TreeType.TREE;
            }
        }
        if (custom >= 0 && TreeShapes.place(region, x, y + 1, z, custom, rnd)) return true;
        if (vanilla == null) vanilla = TreeType.TREE;
        return w.generateTree(new Location(w, x, y + 1, z), rnd, vanilla, (java.util.function.Predicate<org.bukkit.block.BlockState>) st -> { touched.add(st.getBlock()); return true; });
    }

    private String nodeKind(String type) {
        switch (type) {
            case "stone": case "coal": case "iron": case "sulfur": return type;
            default: { double r = rnd.nextDouble(); return r < 0.35 ? "stone" : r < 0.60 ? "coal" : r < 0.85 ? "iron" : "sulfur"; }
        }
    }

    private boolean placeNode(LimitedRegion region, String kindName, int x, int y, int z) {
        int kind = switch (kindName) { case "coal" -> 1; case "iron" -> 2; case "sulfur" -> 3; default -> 0; };
        Nodes.place(region, x, y, z, kind, rnd);
        return true;
    }

    /** A LimitedRegion look-alike that writes straight into the live world and remembers every block it touched. */
    private static LimitedRegion region(World w, List<Block> touched, java.util.Map<Long, String> orig) {
        return (LimitedRegion) Proxy.newProxyInstance(LimitedRegion.class.getClassLoader(), new Class<?>[]{LimitedRegion.class}, (proxy, m, args) -> {
            String n = m.getName();
            if (n.equals("isInRegion")) return Boolean.TRUE;
            if (n.equals("hashCode")) return System.identityHashCode(proxy);
            if (n.equals("equals")) return proxy == args[0];
            if (n.equals("toString")) return "PlaceRegion";
            if ((n.equals("setBlockData") || n.equals("setType")) && args != null && args.length >= 4 && args[0] instanceof Integer) {
                Block tb = w.getBlockAt((Integer) args[0], (Integer) args[1], (Integer) args[2]);
                orig.putIfAbsent(Nodes.key(tb.getX(), tb.getY(), tb.getZ()), tb.getBlockData().getAsString());
                touched.add(tb);
            }
            try {
                return m.invoke(w, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }
}
