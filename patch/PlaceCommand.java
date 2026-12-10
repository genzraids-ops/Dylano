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
    private final Wildlife wild;
    private final Random rnd = new Random();
    private final java.util.ArrayDeque<List<Gather.Group>> history = new java.util.ArrayDeque<>();

    PlaceCommand(GenzMapPlugin plugin, BlockGuard guard, Gather gather, Wildlife wild) {
        super("genzplace", "Place trees and resource nodes", "/genzplace <tree|node> <type> [count] [radius]", List.of("plaats"));
        this.plugin = plugin;
        this.guard = guard;
        this.gather = gather;
        this.wild = wild;
    }

    private static final String[] TREES = {"random", "oak", "birch", "big", "1", "2", "3", "4", "5"};
    private static final String[] NODES = {"random", "stone", "coal", "iron", "sulfur", "dirt", "sand"};

    @Override
    public List<String> tabComplete(CommandSender s, String alias, String[] a) {
        if (a.length >= 2 && a[0].equalsIgnoreCase("animal")) return wild.tab(a);
        List<String> out = new ArrayList<>();
        if (a.length == 1) { out.add("animal"); out.add("populate"); out.add("tree"); out.add("node"); out.add("undo"); out.add("remove"); out.add("size"); out.add("regrow"); }
        else if (a.length == 2) {
            if (a[0].equalsIgnoreCase("regrow")) { out.add("tree"); out.add("node"); }
            else if (a[0].equalsIgnoreCase("remove")) { out.add("5"); out.add("20"); out.add("50"); }
            else if (a[0].equalsIgnoreCase("size")) { out.add("0.5"); out.add("1"); }
            else for (String t : a[0].equalsIgnoreCase("tree") ? TREES : NODES) out.add(t);
        }
        else if (a.length == 3) { out.add("1"); out.add("10"); out.add("50"); }
        else if (a.length == 4) { out.add("20"); out.add("40"); out.add("80"); }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(last));
        return out;
    }

    private static void msg(CommandSender s, String m) { s.sendMessage(net.kyori.adventure.text.Component.text(m)); }

    @Override
    public boolean execute(CommandSender s, String label, String[] a) {
        if (a.length >= 1 && a[0].equalsIgnoreCase("populate") && (s.isOp() || s instanceof org.bukkit.command.ConsoleCommandSender)) return populate(s, a);
        if (!(s instanceof Player p) || !p.isOp()) { msg(s, "Alleen voor ops."); return true; }
        World w = plugin.getMapWorld();
        if (w == null || !p.getWorld().equals(w)) { msg(p, "Dit kan alleen in de wereld genzmap."); return true; }
        if (a.length >= 1 && a[0].equalsIgnoreCase("animal")) return wild.command(p, a);
        if (a.length >= 1 && a[0].equalsIgnoreCase("undo")) {
            if (history.isEmpty()) { msg(p, "Niets om ongedaan te maken."); return true; }
            List<Gather.Group> last = history.pop();
            for (Gather.Group gr : last) gather.remove(w, gr);
            msg(p, last.size() + " geplaatste item(s) weggehaald.");
            return true;
        }
        if (a.length >= 1 && a[0].equalsIgnoreCase("remove")) {
            if (a.length == 1) {
                Block tb = p.getTargetBlockExact(10);
                Gather.Group gr = tb == null ? null : gather.at(tb);
                if (gr == null) { msg(p, "Kijk naar een geplaatste boom of node (binnen 10 blokken)."); return true; }
                gather.remove(w, gr);
                msg(p, "Weggehaald.");
                return true;
            }
            int rad;
            try { rad = Math.max(1, Math.min(300, Integer.parseInt(a[1]))); } catch (NumberFormatException ex) { msg(p, "Geef een radius, bijvoorbeeld /genzplace remove 20"); return true; }
            String only = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "all";
            List<Gather.Group> hit = gather.near(p.getLocation().getX(), p.getLocation().getZ(), rad, only);
            for (Gather.Group gr : hit) gather.remove(w, gr);
            msg(p, hit.size() + " weggehaald binnen " + rad + " blokken.");
            return true;
        }
        if (a.length >= 1 && a[0].equalsIgnoreCase("size")) {
            if (a.length >= 2) {
                try { Nodes.SIZE = Math.max(0.2, Math.min(3.0, Double.parseDouble(a[1]))); } catch (NumberFormatException ex) { msg(p, "Geef een getal, bijvoorbeeld 0.5"); return true; }
                plugin.getConfig().set("node-size", Nodes.SIZE);
                plugin.saveConfig();
            }
            msg(p, "Node-grootte: " + Nodes.SIZE + " (1.0 = de oude grote nodes, 0.2 tot 3.0). Geldt voor nieuwe nodes.");
            return true;
        }
        if (a.length >= 1 && a[0].equalsIgnoreCase("regrow")) {
            if (a.length >= 3 && (a[1].equalsIgnoreCase("tree") || a[1].equalsIgnoreCase("node"))) {
                try {
                    long mins = Math.max(1L, Long.parseLong(a[2]));
                    boolean tr = a[1].equalsIgnoreCase("tree");
                    gather.setRegrowMinutes(tr, mins);
                    plugin.getConfig().set(tr ? "tree-regrow-minutes" : "node-regrow-minutes", mins);
                    plugin.saveConfig();
                } catch (NumberFormatException ex) { msg(p, "Geef een aantal minuten."); return true; }
            }
            msg(p, "Terugkomen: bomen " + plugin.getConfig().getLong("tree-regrow-minutes", 15L) + " min, nodes " + plugin.getConfig().getLong("node-regrow-minutes", 15L) + " min. Wijzig met /genzplace regrow tree|node <minuten>.");
            return true;
        }
        if (a.length < 2 || !(a[0].equalsIgnoreCase("tree") || a[0].equalsIgnoreCase("node"))) {
            msg(p, "Gebruik: /genzplace tree <random|oak|birch|big|1-5> [aantal] [radius]");
            msg(p, "         /genzplace animal <boar|chicken|deer|rabbit|wolf|bear|random> [aantal] [radius]  (zie ook /genzplace animal)");
            msg(p, "         /genzplace node <random|stone|coal|iron|sulfur|dirt|sand> [aantal] [radius]");
            msg(p, "Zonder aantal: 1 op het blok waar je naar kijkt. Met aantal: verspreid om je heen.");
            msg(p, "/genzplace undo = laatste keer weghalen | /genzplace remove [radius] [tree|node] = die waar je naar kijkt of alles om je heen weghalen | /genzplace size <0.2-3> = node-grootte | /genzplace regrow tree|node <minuten>");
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
        List<Gather.Group> batch = new ArrayList<>();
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
            if (!tree && type.equals("sand") && g != Material.SAND && g != Material.RED_SAND) continue;
            if (!tree && type.equals("dirt") && g == Material.SAND) continue;
            int x = ground.getX(), y = ground.getY(), z = ground.getZ();
            List<Block> touched = new ArrayList<>();
            java.util.Map<Long, String> orig = new java.util.HashMap<>();
            LimitedRegion region = region(w, touched, orig);
            boolean ok;
            String kind = "tree";
            if (tree) ok = placeTree(w, region, type, x, y, z, touched);
            else { kind = nodeKind(type, g); ok = placeNode(region, kind, x, y, z); }
            if (ok) {
                done++; used.add(new int[]{x, z});
                for (Block b : touched) if (b.getBlockData() instanceof Leaves lv && !lv.isPersistent()) { lv.setPersistent(true); b.setBlockData(lv, false); }
                Gather.Group gg = gather.create(w, kind, touched, orig);
                if (gg != null) batch.add(gg);
            }
        }
        if (!batch.isEmpty()) { history.push(batch); while (history.size() > 30) history.removeLast(); }
        msg(p, done + " " + (tree ? "boom/bomen" : "node(s)") + " geplaatst" + (done < count ? " (van " + count + ", de rest paste niet)" : "") + ".");
        return true;
    }

    // ---------------------------------------------------------------- populate: trees, nodes and animal spots spread around the map

    private final java.util.ArrayDeque<int[]> popQueue = new java.util.ArrayDeque<>();
    private org.bukkit.scheduler.BukkitTask popTask;
    private boolean popBusy;
    private long popSince;
    private int popDone, popAll, popTrees, popNodes, popAnimals;

    private boolean populate(CommandSender s, String[] a) {
        World w = plugin.getMapWorld();
        if (w == null) { msg(s, "Wereld genzmap niet gevonden."); return true; }
        if (a.length >= 2 && a[1].equalsIgnoreCase("stop")) { popQueue.clear(); msg(s, "Populate gestopt."); return true; }
        if (a.length >= 2 && a[1].equalsIgnoreCase("status")) {
            msg(s, "Populate: " + popDone + "/" + popAll + " plekken klaar, " + popTrees + " bomen, " + popNodes + " nodes, " + popAnimals + " dierplekken.");
            return true;
        }
        if (!popQueue.isEmpty() || (popBusy && System.currentTimeMillis() - popSince < 30000L)) { msg(s, "Er loopt al een populate. Stoppen kan met /genzplace populate stop."); return true; }
        int radius = 10000, step = 250; // default: the whole map
        double cx = w.getWorldBorder().getCenter().getX(), cz = w.getWorldBorder().getCenter().getZ();
        if (a.length > 1 && s instanceof Player pl && pl.getWorld().equals(w)) { cx = pl.getLocation().getX(); cz = pl.getLocation().getZ(); }
        try {
            if (a.length > 1) radius = Math.max(100, Math.min(20000, Integer.parseInt(a[1])));
            if (a.length > 2) step = Math.max(80, Math.min(1000, Integer.parseInt(a[2])));
            if (a.length > 4) { cx = Double.parseDouble(a[3]); cz = Double.parseDouble(a[4]); }
        } catch (NumberFormatException ex) { msg(s, "Gebruik: /genzplace populate [radius] [stap] [x z]  |  populate stop  |  populate status"); return true; }
        org.bukkit.WorldBorder wb = w.getWorldBorder();
        double lim = wb.getSize() / 2.0 - 40;
        double bx = wb.getCenter().getX(), bz = wb.getCenter().getZ();
        List<int[]> pts = new ArrayList<>();
        for (double x = cx - radius; x <= cx + radius; x += step) {
            for (double z = cz - radius; z <= cz + radius; z += step) {
                int px = (int) (x + (rnd.nextDouble() - 0.5) * step * 0.6), pz = (int) (z + (rnd.nextDouble() - 0.5) * step * 0.6);
                if (Math.abs(px - bx) > lim || Math.abs(pz - bz) > lim) continue;
                pts.add(new int[]{px, pz});
            }
        }
        final double fcx = cx, fcz = cz;
        pts.sort(java.util.Comparator.comparingDouble(q -> Math.hypot(q[0] - fcx, q[1] - fcz)));
        popQueue.addAll(pts);
        popAll = pts.size();
        popDone = 0; popTrees = 0; popNodes = 0; popAnimals = 0;
        msg(s, "Populate gestart: " + pts.size() + " plekken (radius " + radius + ", stap " + step + "), ongeveer 1 plek per seconde. Volg met /genzplace populate status.");
        if (popTask != null) popTask.cancel();
        popTask = org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, () -> popTick(w), 20L, 20L);
        return true;
    }

    private void popTick(World w) {
        if (popBusy && System.currentTimeMillis() - popSince < 30000L) return;
        popBusy = false;
        int[] pt = popQueue.poll();
        if (pt == null) {
            if (popTask != null) { popTask.cancel(); popTask = null; }
            plugin.getLogger().info("Populate klaar: " + popTrees + " bomen, " + popNodes + " nodes, " + popAnimals + " dierplekken.");
            return;
        }
        popBusy = true;
        popSince = System.currentTimeMillis();
        List<java.util.concurrent.CompletableFuture<org.bukkit.Chunk>> fs = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) fs.add(w.getChunkAtAsync((pt[0] >> 4) + dx, (pt[1] >> 4) + dz));
        java.util.concurrent.CompletableFuture.allOf(fs.toArray(new java.util.concurrent.CompletableFuture[0])).whenComplete((v, ex) ->
                org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
                    try { if (ex == null) popPoint(w, pt[0], pt[1]); }
                    catch (Throwable t) { plugin.getLogger().warning("Populate fout: " + t); }
                    finally { popDone++; popBusy = false; }
                }));
    }

    private void popPoint(World w, int cx, int cz) {
        popTrees += scatterAt(w, cx, cz, true, "random", 16, 44);
        popNodes += scatterAt(w, cx, cz, false, "stone", 3, 44);
        popNodes += scatterAt(w, cx, cz, false, "coal", 2, 44);
        popNodes += scatterAt(w, cx, cz, false, "iron", 2, 44);
        if (rnd.nextInt(3) == 0) popNodes += scatterAt(w, cx, cz, false, "sulfur", 1, 44);
        popNodes += scatterAt(w, cx, cz, false, "dirt", 2, 44);
        popNodes += scatterAt(w, cx, cz, false, "sand", 3, 44);
        popNodes += scatterAt(w, cx, cz, false, "cloth", 3, 44);
        if (rnd.nextInt(2) == 0) popAnimals += wild.scatter(w, cx, cz, 1, 44);
    }

    private int scatterAt(World w, int cx, int cz, boolean tree, String type, int count, int radius) {
        int done = 0, tries = 0;
        List<int[]> used = new ArrayList<>();
        int gap = tree ? 4 : 10;
        while (done < count && tries < count * (type.equals("sand") ? 70 : 30)) {
            tries++;
            double ang = rnd.nextDouble() * Math.PI * 2, r = Math.sqrt(rnd.nextDouble()) * radius;
            int x = cx + (int) Math.round(Math.cos(ang) * r), z = cz + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block ground = w.getBlockAt(x, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
            boolean close = false;
            for (int[] u : used) if (Math.abs(u[0] - x) < gap && Math.abs(u[1] - z) < gap) { close = true; break; }
            if (close) continue;
            Material g = ground.getType();
            boolean desert = g == Material.SAND || g == Material.RED_SAND;
            if (tree && desert && !type.equals("random")) continue;
            if (tree && desert && rnd.nextInt(4) != 0) continue;
            boolean okGround = tree ? (g == Material.GRASS_BLOCK || g == Material.DIRT || g == Material.PODZOL || g == Material.COARSE_DIRT || desert)
                    : (g == Material.GRASS_BLOCK || g == Material.SAND || g == Material.RED_SAND || g == Material.DIRT || g == Material.COARSE_DIRT);
            if (!okGround) continue;
            if (!tree && type.equals("sand") && g != Material.SAND && g != Material.RED_SAND) continue;
            if (!tree && type.equals("dirt") && g == Material.SAND) continue;
            int gx = ground.getX(), gy = ground.getY(), gz = ground.getZ();
            if (!tree && type.equals("cloth")) {
                if (!(g == Material.GRASS_BLOCK || g == Material.DIRT || g == Material.COARSE_DIRT)) continue;
                Block above = w.getBlockAt(gx, gy + 1, gz);
                if (!above.getType().isAir()) continue;
                above.setType(Material.FLOWERING_AZALEA, false);
                done++; used.add(new int[]{gx, gz});
                continue;
            }
            List<Block> touched = new ArrayList<>();
            java.util.Map<Long, String> orig = new java.util.HashMap<>();
            LimitedRegion region = region(w, touched, orig);
            boolean ok;
            String kind = "tree";
            if (tree) ok = desert ? placeDeadTree(region, gx, gy, gz) : placeTree(w, region, type, gx, gy, gz, touched);
            else { kind = nodeKind(type, g); ok = placeNode(region, kind, gx, gy, gz); }
            if (ok) {
                done++; used.add(new int[]{gx, gz});
                for (Block b : touched) if (b.getBlockData() instanceof Leaves lv && !lv.isPersistent()) { lv.setPersistent(true); b.setBlockData(lv, false); }
                gather.create(w, kind, touched, orig);
            }
        }
        return done;
    }

    /** A dead, bare desert tree: a trunk with a few bare branches. */
    private boolean placeDeadTree(LimitedRegion region, int x, int y, int z) {
        int h = 4 + rnd.nextInt(3);
        for (int i = 1; i <= h; i++) {
            if (!region.isInRegion(x, y + i, z)) return false;
            if (!region.getType(x, y + i, z).isAir()) return false;
        }
        for (int i = 1; i <= h; i++) region.setBlockData(x, y + i, z, Material.STRIPPED_OAK_LOG.createBlockData());
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int br = 2 + rnd.nextInt(2);
        for (int k = 0; k < br; k++) {
            int[] d = dirs[rnd.nextInt(4)];
            int by = y + h - 1 - rnd.nextInt(2);
            int len = 1 + rnd.nextInt(2);
            for (int l = 1; l <= len; l++) {
                int bx = x + d[0] * l, bz = z + d[1] * l;
                if (!region.isInRegion(bx, by, bz) || !region.getType(bx, by, bz).isAir()) break;
                region.setBlockData(bx, by, bz, Material.STRIPPED_OAK_LOG.createBlockData());
            }
        }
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

    private String nodeKind(String type, Material ground) {
        switch (type) {
            case "stone": case "coal": case "iron": case "sulfur": case "dirt": case "sand": return type;
            default: {
                double r = rnd.nextDouble();
                if (ground == Material.SAND || ground == Material.RED_SAND) return r < 0.6 ? "sand" : r < 0.75 ? "stone" : r < 0.88 ? "coal" : "iron";
                if (r < 0.22) return "dirt";
                r = rnd.nextDouble();
                return r < 0.35 ? "stone" : r < 0.60 ? "coal" : r < 0.85 ? "iron" : "sulfur";
            }
        }
    }

    private boolean placeNode(LimitedRegion region, String kindName, int x, int y, int z) {
        int kind = switch (kindName) { case "coal" -> 1; case "iron" -> 2; case "sulfur" -> 3; case "dirt" -> 4; case "sand" -> 5; default -> 0; };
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
