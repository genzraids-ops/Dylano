package net.genzraid.map;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.Sheep;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Wild animals: boar, chicken, deer, rabbit, wolf, bear.
 * A spawn point keeps one animal alive (a vanilla mob as body, optionally shown with a custom model),
 * the animal respawns some minutes after it was killed, and it drops meat, fat, fur, feathers and dung.
 */
public final class Wildlife implements Listener {
    static final String[] KINDS = {"boar", "chicken", "deer", "rabbit", "wolf", "bear"};

    static final class Spot {
        final String kind;
        final String world;
        final double x, y, z;
        UUID mob;
        UUID disp;
        UUID[] pd = new UUID[7];
        float amp;
        long respawnAt;
        long poopAt;
        boolean auto;
        double lx, lz, phase;
        long blinkAt;
        boolean shut;

        Spot(String kind, String world, double x, double y, double z) {
            this.kind = kind;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final GenzMapPlugin plugin;
    private final File file;
    private final List<Spot> spots = new ArrayList<>();
    private final Map<UUID, Spot> byEntity = new HashMap<>();
    private final ArrayDeque<List<Spot>> history = new ArrayDeque<>();
    private final Random rnd = new Random();
    private long tick = 0;
    private long respawnMinutes;
    private boolean models;
    private double scale, yOff, yawOff;
    private boolean autoOn;
    private int autoCap;
    private List<String> autoWorlds;

    Wildlife(GenzMapPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "animals.txt");
        respawnMinutes = plugin.getConfig().getLong("animal-respawn-minutes", 15L);
        models = plugin.getConfig().getBoolean("animal-models", false);
        scale = plugin.getConfig().getDouble("animal-scale", 1.0);
        yOff = plugin.getConfig().getDouble("animal-y", 0.0);
        yawOff = plugin.getConfig().getDouble("animal-yaw", 180.0);
        autoOn = plugin.getConfig().getBoolean("animal-auto", true);
        autoCap = plugin.getConfig().getInt("animal-auto-cap", 8);
        autoWorlds = plugin.getConfig().getStringList("animal-auto-worlds");
        if (autoWorlds.isEmpty()) autoWorlds = List.of("genzrust", "genzflat", "genzmap");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::run, 40L, 1L);
    }

    // ---------------------------------------------------------------- persistence

    private void load() {
        spots.clear();
        if (!file.exists()) return;
        try {
            for (String line : Files.readAllLines(file.toPath())) {
                String[] p = line.trim().split(";");
                if (p.length < 5) continue;
                spots.add(new Spot(p[0], p[1], Double.parseDouble(p[2]), Double.parseDouble(p[3]), Double.parseDouble(p[4])));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("animals.txt: " + e);
        }
    }

    void save() {
        try {
            file.getParentFile().mkdirs();
            List<String> out = new ArrayList<>();
            for (Spot s : spots) if (!s.auto) out.add(String.format(Locale.ROOT, "%s;%s;%.2f;%.2f;%.2f", s.kind, s.world, s.x, s.y, s.z));
            Files.write(file.toPath(), out);
        } catch (Exception e) {
            plugin.getLogger().warning("animals.txt: " + e);
        }
    }

    void shutdown() {
        for (Spot s : spots) {
            if (s.mob != null) {
                Entity m = Bukkit.getEntity(s.mob);
                if (m != null) m.remove();
            }
            removeDisp(s);
        }
        save();
    }

    // ---------------------------------------------------------------- main loop

    private void run() {
        tick++;
        long now = System.currentTimeMillis();
        if (tick % 100 == 0) autoSpawn();
        for (Spot s : new ArrayList<>(spots)) {
            World w = Bukkit.getWorld(s.world);
            if (w == null) continue;
            if (s.auto && tick % 40 == 0 && !playerNear(new Location(w, s.x, s.y, s.z), 140)) { removeSpot(s); continue; }
            LivingEntity le = null;
            if (s.mob != null) {
                Entity m = Bukkit.getEntity(s.mob);
                if (m instanceof LivingEntity x && x.isValid()) le = x;
            }
            if (le != null) {
                if (models) {
                    ItemDisplay d = dispOf(s);
                    if (d != null) update(s, le, d);
                    else if (tick % 20 == 0) attachDisplay(s, le);
                }
                if (tick % 20 == 0) behave(s, le);
                if (tick % 20 == 0 && now >= s.poopAt) {
                    if (s.poopAt > 0) {
                        Location pl = le.getLocation();
                        pl.getWorld().dropItem(pl, dung(1));
                    }
                    s.poopAt = now + (10L + rnd.nextInt(11)) * 60000L;
                }
                continue;
            }
            if (s.mob != null) {
                byEntity.remove(s.mob);
                s.mob = null;
            }
            if (s.disp != null) removeDisp(s);
            if (s.auto) { removeSpot(s); continue; }
            if (tick % 40 != 0) continue;
            if (now < s.respawnAt) continue;
            if (!w.isChunkLoaded(((int) Math.floor(s.x)) >> 4, ((int) Math.floor(s.z)) >> 4)) continue;
            Location home = new Location(w, s.x, s.y, s.z);
            if (!playerNear(home, 96)) continue;
            spawn(s, home);
        }
    }

    private boolean playerNear(Location l, double r) {
        for (Player p : l.getWorld().getPlayers()) if (p.getLocation().distanceSquared(l) < r * r) return true;
        return false;
    }

    private void behave(Spot s, LivingEntity le) {
        double range = switch (s.kind) {
            case "boar" -> 12.0;
            case "wolf" -> 14.0;
            case "bear" -> 10.0;
            default -> 0.0;
        };
        if (!(le instanceof Mob mob)) return;
        if (range > 0) {
            Player best = null;
            double bd = range * range;
            for (Player p : le.getWorld().getPlayers()) {
                if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
                double d = p.getLocation().distanceSquared(le.getLocation());
                if (d < bd) { bd = d; best = p; }
            }
            if (best != null) mob.setTarget(best);
            else if (mob.getTarget() != null) mob.setTarget(null);
        }
        if (mob.getTarget() == null) {
            double dx = le.getLocation().getX() - s.x, dz = le.getLocation().getZ() - s.z;
            double d2 = dx * dx + dz * dz;
            if (d2 > 60 * 60) le.teleport(new Location(le.getWorld(), s.x, s.y, s.z));
            else if (d2 > 25 * 25) mob.getPathfinder().moveTo(new Location(le.getWorld(), s.x, s.y, s.z));
        }
    }

    // ---------------------------------------------------------------- spawning

    private void spawn(Spot s, Location l) {
        EntityType t = switch (s.kind) {
            case "boar" -> EntityType.HOGLIN;
            case "chicken" -> EntityType.CHICKEN;
            case "deer" -> EntityType.SHEEP;
            case "rabbit" -> EntityType.RABBIT;
            case "wolf" -> EntityType.WOLF;
            default -> EntityType.POLAR_BEAR;
        };
        Entity e = l.getWorld().spawnEntity(l, t);
        if (!(e instanceof LivingEntity le)) { e.remove(); return; }
        e.setPersistent(false);
        if (e instanceof Ageable ag) ag.setAdult();
        if (e instanceof Hoglin h) { h.setImmuneToZombification(true); h.setIsAbleToBeHunted(false); }
        if (e instanceof Sheep sh) sh.setColor(DyeColor.BROWN);
        if (e instanceof Rabbit rb) rb.setRabbitType(Rabbit.Type.BROWN);
        le.setCanPickupItems(false);
        if (models) le.setInvisible(true);
        s.mob = e.getUniqueId();
        s.poopAt = System.currentTimeMillis() + (10L + rnd.nextInt(11)) * 60000L;
        s.lx = l.getX();
        s.lz = l.getZ();
        byEntity.put(s.mob, s);
        if (models) attachDisplay(s, le);
    }

    private static final String[] PN = {"body", "head", "tail", "legFL", "legFR", "legBL", "legBR"};

    /** model pivots (model pixels) per part: body, head, tail, legFL, legFR, legBL, legBR; null = part absent */
    private static float[][] pivots(String kind) {
        return switch (kind) {
            case "rabbit" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 5.1f, 5.2f}, new float[]{8f, 6.84f, 12.4f}, new float[]{6.4f, 2.576f, 5.3f}, new float[]{9.6f, 2.576f, 5.3f}, new float[]{5.6f, 5.06f, 10.2f}, new float[]{10.4f, 5.06f, 10.2f}};
            case "chicken" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 8.989f, 5.0f}, new float[]{8f, 8.032f, 11f}, new float[]{6.8f, 3.864f, 6.775f}, new float[]{9.2f, 3.864f, 6.775f}, null, null};
            case "deer" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 13.028f, 4.5f}, new float[]{8f, 16.067f, 14f}, new float[]{6.3f, 7.36f, 5.05f}, new float[]{9.7f, 7.36f, 5.05f}, new float[]{6.3f, 7.663f, 13.384f}, new float[]{9.7f, 7.663f, 13.384f}};
            case "boar" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 5.265f, 3.4f}, new float[]{8f, 7.29f, 14.4f}, new float[]{5.6f, 3.68f, 5.05f}, new float[]{10.4f, 3.68f, 5.05f}, new float[]{5.8f, 4.132f, 12.975f}, new float[]{10.2f, 4.132f, 12.975f}};
            case "bear" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 7.71f, 3.0f}, new float[]{8f, 8.46f, 14.2f}, new float[]{4.6f, 4.048f, 3.95f}, new float[]{11.4f, 4.048f, 3.95f}, new float[]{4.6f, 4.132f, 12.783f}, new float[]{11.4f, 4.132f, 12.783f}};
            case "wolf" -> new float[][]{new float[]{8f, 8f, 8f}, new float[]{8f, 6.105f, 3.6f}, new float[]{8f, 6.93f, 13.2f}, new float[]{6.0f, 4.416f, 4.6f}, new float[]{10.0f, 4.416f, 4.6f}, new float[]{6.0f, 4.691f, 12.132f}, new float[]{10.0f, 4.691f, 12.132f}};
            default -> null;
        };
    }

    private void attachDisplay(Spot s, LivingEntity le) {
        removeDisp(s);
        float[][] pv = pivots(s.kind);
        Location l = le.getLocation().clone();
        l.setPitch(0f);
        for (int i = 0; i < PN.length; i++) {
            if (pv != null && pv[i] == null) continue;
            final String mname = "genzmap:m3_" + s.kind + (pv == null ? "" : "_" + PN[i].toLowerCase());
            ItemDisplay d = le.getWorld().spawn(l, ItemDisplay.class, disp -> {
                ItemStack it = new ItemStack(Material.PAPER);
                ItemMeta im = it.getItemMeta();
                NamespacedKey k = NamespacedKey.fromString(mname);
                if (k != null) im.setItemModel(k);
                it.setItemMeta(im);
                disp.setItemStack(it);
                disp.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                disp.setPersistent(false);
                disp.setInterpolationDelay(0);
                disp.setInterpolationDuration(2);
            });
            s.pd[i] = d.getUniqueId();
            if (i == 0) s.disp = d.getUniqueId();
        }
        le.setInvisible(true);
    }

    private ItemDisplay dispOf(Spot s) {
        if (s.disp == null) return null;
        for (UUID u : s.pd) {
            if (u == null) continue;
            Entity pe = Bukkit.getEntity(u);
            if (pe == null || !pe.isValid()) return null;
        }
        Entity e = Bukkit.getEntity(s.disp);
        return e instanceof ItemDisplay d && d.isValid() ? d : null;
    }

    private void removeDisp(Spot s) {
        for (int i = 0; i < s.pd.length; i++) {
            if (s.pd[i] == null) continue;
            Entity e = Bukkit.getEntity(s.pd[i]);
            if (e != null) e.remove();
            s.pd[i] = null;
        }
        if (s.disp != null) {
            Entity e = Bukkit.getEntity(s.disp);
            if (e != null) e.remove();
        }
        s.disp = null;
    }

    /** Moves all model parts with the animal: legs swing, head and tail move, bear blinks. */
    private void update(Spot s, LivingEntity le, ItemDisplay d) {
        Location l = le.getLocation();
        double dx = l.getX() - s.lx, dz = l.getZ() - s.lz;
        s.lx = l.getX();
        s.lz = l.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        boolean mv = dist > 0.02;
        boolean run = dist > 0.2;
        String kd = s.kind;
        boolean heavy = kd.equals("bear") || kd.equals("boar");
        boolean hop = kd.equals("rabbit");
        if (mv) s.phase += Math.max(0.15, Math.min(0.8, dist * 5.5)) * (heavy ? 0.8 : 1.0);
        float want = mv ? (run ? 1.4f : 1f) : 0f;
        s.amp += (want - s.amp) * 0.25f;
        float amp = s.amp;
        float ph = (float) s.phase;
        double now = System.currentTimeMillis() / 1000.0;
        float off = (float) ((s.x * 7.3 + s.z * 3.1) % 6.28);
        float sw = (float) Math.toRadians(heavy ? 24 : kd.equals("chicken") ? 26 : 30) * amp;
        float f = (float) Math.sin(ph);
        float[] leg = new float[4];
        float bob;
        if (hop) {
            leg[0] = -0.8f * f * sw * 1.3f; leg[1] = leg[0]; leg[2] = f * sw * 1.3f; leg[3] = leg[2];
            bob = Math.abs(f) * 0.15f * amp;
        } else {
            leg[0] = f * sw; leg[1] = -f * sw; leg[2] = -f * sw; leg[3] = f * sw;
            bob = Math.abs(f) * (heavy ? 0.012f : 0.03f) * amp;
        }
        float roll = heavy ? f * 0.03f * amp : 0f;
        float idle = 1f - Math.min(1f, amp);
        float hyaw = (float) (0.3 * Math.sin(now * 0.9 + off)) * idle;
        float hpit = (float) (0.08 * Math.sin(now * 1.3 + off)) * idle - (mv ? 0.1f * amp : 0f);
        if (kd.equals("chicken")) {
            double pk = Math.max(0, Math.sin(now * 2.6 + off));
            hpit -= (float) (0.8 * Math.pow(pk, 4)) * idle;
            if (mv) hpit -= 0.15f * (float) Math.sin(ph * 2) * amp;
        } else if (kd.equals("boar")) {
            hpit -= (float) (0.35 * Math.pow(Math.max(0, Math.sin(now * 1.6 + off)), 2)) * idle;
        } else if (kd.equals("deer")) {
            hyaw *= 1.3f;
        }
        float tyaw = (float) (0.3 * Math.sin(ph) * amp + 0.15 * Math.sin(now * 3 + off) * idle);
        if (kd.equals("bear")) {
            long ms = System.currentTimeMillis();
            if (s.blinkAt == 0) s.blinkAt = ms + 2500 + rnd.nextInt(4000);
            if (ms >= s.blinkAt && s.pd[1] != null && Bukkit.getEntity(s.pd[1]) instanceof ItemDisplay hd) {
                s.shut = !s.shut;
                s.blinkAt = ms + (s.shut ? 200 : 2500 + rnd.nextInt(5000));
                ItemStack bi = hd.getItemStack();
                ItemMeta bm = bi.getItemMeta();
                NamespacedKey bk = NamespacedKey.fromString("genzmap:m3_bear_head" + (s.shut ? "_blink" : ""));
                if (bk != null) bm.setItemModel(bk);
                bi.setItemMeta(bm);
                hd.setItemStack(bi);
            }
        }
        float[][] pv = pivots(s.kind);
        if (pv == null) return;
        Location t = l.clone();
        t.setPitch(0f);
        float sc = (float) scale;
        float yaw = (float) Math.toRadians(yawOff);
        for (int i = 0; i < PN.length; i++) {
            if (s.pd[i] == null || pv[i] == null) continue;
            if (!(Bukkit.getEntity(s.pd[i]) instanceof ItemDisplay pdp)) continue;
            Vector3f tr = new Vector3f((pv[i][0] - 8f) / 16f * sc, pv[i][1] / 16f * sc, (pv[i][2] - 8f) / 16f * sc);
            tr.rotateY(yaw);
            tr.y += (float) yOff + bob;
            Quaternionf q = new Quaternionf().rotateY(yaw);
            switch (i) {
                case 0 -> q.rotateZ(roll);
                case 1 -> q.rotateX(hpit).rotateY(hyaw);
                case 2 -> q.rotateY(tyaw);
                default -> q.rotateX(leg[i - 3]);
            }
            pdp.teleport(t);
            pdp.setTransformation(new Transformation(tr, q, new Vector3f(sc, sc, sc), new Quaternionf()));
        }
    }

    private void applyModels() {
        for (Spot s : spots) {
            if (s.mob == null) continue;
            Entity m = Bukkit.getEntity(s.mob);
            if (!(m instanceof LivingEntity le)) continue;
            le.setInvisible(models);
            if (models) attachDisplay(s, le); else removeDisp(s);
        }
    }

    // ---------------------------------------------------------------- drops

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        Spot s = byEntity.remove(e.getEntity().getUniqueId());
        if (s == null) return;
        s.respawnAt = System.currentTimeMillis() + respawnMinutes * 60000L;
        s.mob = null;
        removeDisp(s);
        if (s.auto) spots.remove(s);
        e.getDrops().clear();
        e.getDrops().addAll(drops(s.kind));
        e.setDroppedExp(1 + rnd.nextInt(3));
    }

    private List<ItemStack> drops(String kind) {
        List<ItemStack> out = new ArrayList<>();
        switch (kind) {
            case "boar" -> {
                out.add(meat("boar", 2 + rnd.nextInt(2)));
                out.add(fat(1 + rnd.nextInt(2)));
                out.add(fur("boar", 1));
            }
            case "chicken" -> {
                out.add(meat("chicken", 1));
                out.add(feather(1 + rnd.nextInt(2)));
            }
            case "deer" -> {
                out.add(meat("deer", 2 + rnd.nextInt(2)));
                out.add(fat(1));
                out.add(fur("deer", 1 + rnd.nextInt(2)));
            }
            case "rabbit" -> {
                out.add(meat("rabbit", 1));
                if (rnd.nextBoolean()) out.add(fur("rabbit", 1));
            }
            case "wolf" -> {
                out.add(meat("wolf", 1 + rnd.nextInt(2)));
                out.add(fat(1));
                out.add(fur("wolf", 1));
            }
            default -> {
                out.add(meat("bear", 3 + rnd.nextInt(3)));
                out.add(fat(2 + rnd.nextInt(2)));
                out.add(fur("bear", 2));
            }
        }
        return out;
    }

    static String nameOf(String kind) {
        return switch (kind) {
            case "boar" -> "boar";
            case "chicken" -> "chicken";
            case "deer" -> "deer";
            case "rabbit" -> "rabbit";
            case "wolf" -> "wolf";
            default -> "bear";
        };
    }

    private static ItemStack named(Material m, int n, String name, NamedTextColor c, String tag, String... lore) {
        ItemStack it = new ItemStack(m, n);
        ItemMeta im = it.getItemMeta();
        im.displayName(Component.text(name, c).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String x : lore) l.add(Component.text(x, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        l.add(Component.text(tag, NamedTextColor.BLACK));
        im.lore(l);
        it.setItemMeta(im);
        return it;
    }

    public static ItemStack meat(String kind, int n) {
        Material m = switch (kind) {
            case "boar" -> Material.PORKCHOP;
            case "chicken" -> Material.CHICKEN;
            case "rabbit" -> Material.RABBIT;
            case "wolf" -> Material.MUTTON;
            default -> Material.BEEF;
        };
        return named(m, n, "Raw " + nameOf(kind) + " meat", NamedTextColor.RED, "~gz~meat~" + kind + "~", "Cook or roast it first.");
    }

    public static ItemStack fat(int n) {
        return named(Material.HONEYCOMB, n, "Animal Fat", NamedTextColor.YELLOW, "~gz~fat~", "For tanning and cooking.");
    }

    public static ItemStack fur(String kind, int n) {
        return named(Material.RABBIT_HIDE, n, "Fur (" + nameOf(kind) + ")", NamedTextColor.GOLD, "~gz~fur~" + kind + "~", "Make clothes from it.");
    }

    public static ItemStack feather(int n) {
        return named(Material.FEATHER, n, "Feather", NamedTextColor.WHITE, "~gz~feather~");
    }

    public static ItemStack dung(int n) {
        return named(Material.BROWN_DYE, n, "Dung", NamedTextColor.DARK_GREEN, "~gz~dung~", "Mix with soil for potting soil.");
    }

    // ---------------------------------------------------------------- command: /genzplace animal ...

    private static void msg(Player p, String m) { p.sendMessage(Component.text(m)); }

    List<String> tab(String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 2) {
            for (String k : KINDS) out.add(k);
            out.add("random"); out.add("list"); out.add("auto"); out.add("remove"); out.add("undo"); out.add("respawn"); out.add("models"); out.add("tune");
        } else if (a.length == 3) {
            if (a[1].equalsIgnoreCase("models")) { out.add("on"); out.add("off"); }
            else if (a[1].equalsIgnoreCase("tune")) { out.add("scale"); out.add("y"); out.add("yaw"); }
            else if (a[1].equalsIgnoreCase("auto")) { out.add("on"); out.add("off"); out.add("8"); }
            else if (a[1].equalsIgnoreCase("remove")) { out.add("5"); out.add("20"); out.add("50"); }
            else { out.add("1"); out.add("5"); out.add("10"); }
        } else if (a.length == 4 && !a[1].equalsIgnoreCase("tune")) { out.add("20"); out.add("40"); out.add("80"); }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(last));
        return out;
    }

    boolean command(Player p, String[] a) {
        World w = p.getWorld();
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (sub.isEmpty()) {
            msg(p, "Gebruik: /genzplace animal <boar|chicken|deer|rabbit|wolf|bear|random> [aantal] [radius]");
            msg(p, "  list | undo | remove [radius] | respawn <minuten> | models on|off | tune scale|y|yaw <getal>");
            return true;
        }
        if (sub.equals("auto")) {
            if (a.length > 2) {
                if (a[2].equalsIgnoreCase("on") || a[2].equalsIgnoreCase("off")) {
                    autoOn = a[2].equalsIgnoreCase("on");
                    plugin.getConfig().set("animal-auto", autoOn);
                } else {
                    try { autoCap = Math.max(0, Math.min(40, Integer.parseInt(a[2]))); plugin.getConfig().set("animal-auto-cap", autoCap); }
                    catch (NumberFormatException ex) { msg(p, "Gebruik: /genzplace animal auto on|off|<max dieren rond een speler>"); return true; }
                }
                plugin.saveConfig();
            }
            msg(p, "Vanzelf spawnende dieren: " + (autoOn ? "aan" : "uit") + ", maximaal " + autoCap + " rond elke speler.");
            return true;
        }
        if (sub.equals("list")) {
            Map<String, Integer> c = new HashMap<>();
            int autoN = 0;
            for (Spot s : spots) { if (s.auto) autoN++; else c.merge(s.kind, 1, Integer::sum); }
            msg(p, "Dieren-spawnpunten: " + (spots.size() - autoN) + " " + c + " | vanzelf gespawnd: " + autoN + " | respawn " + respawnMinutes + " min | modellen " + (models ? "aan" : "uit"));
            return true;
        }
        if (sub.equals("undo")) {
            if (history.isEmpty()) { msg(p, "Niets om ongedaan te maken."); return true; }
            List<Spot> last = history.pop();
            for (Spot s : last) removeSpot(s);
            save();
            msg(p, last.size() + " dier(en) weggehaald.");
            return true;
        }
        if (sub.equals("remove")) {
            double rad = 8;
            try { if (a.length > 2) rad = Math.max(1, Math.min(300, Double.parseDouble(a[2]))); } catch (NumberFormatException ex) { msg(p, "Geef een radius, bijvoorbeeld 20."); return true; }
            List<Spot> hit = new ArrayList<>();
            for (Spot s : spots) {
                if (!s.world.equals(w.getName())) continue;
                double dx = s.x - p.getLocation().getX(), dz = s.z - p.getLocation().getZ();
                if (dx * dx + dz * dz <= rad * rad) hit.add(s);
            }
            for (Spot s : hit) removeSpot(s);
            save();
            msg(p, hit.size() + " dier(en) weggehaald binnen " + (int) rad + " blokken.");
            return true;
        }
        if (sub.equals("respawn")) {
            try {
                respawnMinutes = Math.max(1L, Long.parseLong(a[2]));
                plugin.getConfig().set("animal-respawn-minutes", respawnMinutes);
                plugin.saveConfig();
            } catch (Exception ex) { /* just show the current value */ }
            msg(p, "Dieren komen " + respawnMinutes + " min na de dood terug. Wijzig met /genzplace animal respawn <minuten>.");
            return true;
        }
        if (sub.equals("models")) {
            if (a.length > 2) {
                models = a[2].equalsIgnoreCase("on");
                plugin.getConfig().set("animal-models", models);
                plugin.saveConfig();
                applyModels();
            }
            msg(p, "Eigen dieren-modellen: " + (models ? "aan (resourcepack nodig, anders zie je niets)" : "uit (gewone mobs)") + ".");
            return true;
        }
        if (sub.equals("tune")) {
            if (a.length > 3) {
                try {
                    double v = Double.parseDouble(a[3]);
                    switch (a[2].toLowerCase(Locale.ROOT)) {
                        case "scale" -> { scale = Math.max(0.2, Math.min(5.0, v)); plugin.getConfig().set("animal-scale", scale); }
                        case "y" -> { yOff = Math.max(-2.0, Math.min(2.0, v)); plugin.getConfig().set("animal-y", yOff); }
                        case "yaw" -> { yawOff = v; plugin.getConfig().set("animal-yaw", yawOff); }
                        default -> { msg(p, "Kies scale, y of yaw."); return true; }
                    }
                    plugin.saveConfig();
                } catch (NumberFormatException ex) { msg(p, "Geef een getal."); return true; }
            }
            msg(p, "Model: scale " + scale + ", y " + yOff + ", yaw " + yawOff + ". Wijzig met /genzplace animal tune scale|y|yaw <getal>.");
            return true;
        }
        String kind = sub;
        boolean random = kind.equals("random");
        if (!random) {
            boolean known = false;
            for (String k : KINDS) if (k.equals(kind)) known = true;
            if (!known) { msg(p, "Onbekend dier. Kies: boar, chicken, deer, rabbit, wolf, bear of random."); return true; }
        }
        int count = 1, radius = 30;
        try {
            if (a.length > 2) count = Math.max(1, Math.min(200, Integer.parseInt(a[2])));
            if (a.length > 3) radius = Math.max(3, Math.min(250, Integer.parseInt(a[3])));
        } catch (NumberFormatException ex) { msg(p, "Aantal en radius moeten getallen zijn."); return true; }
        int done = 0, tries = 0;
        List<Spot> batch = new ArrayList<>();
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
                for (Spot o : batch) if (Math.abs(o.x - x) < 5 && Math.abs(o.z - z) < 5) { close = true; break; }
                if (close) continue;
            }
            if (!ground.getType().isSolid() || ground.isLiquid() || !ground.getRelative(0, 1, 0).isPassable()) continue;
            String k = random ? KINDS[rnd.nextInt(KINDS.length)] : kind;
            Spot s = new Spot(k, w.getName(), ground.getX() + 0.5, ground.getY() + 1.0, ground.getZ() + 0.5);
            spots.add(s);
            batch.add(s);
            spawn(s, new Location(w, s.x, s.y, s.z));
            done++;
        }
        if (!batch.isEmpty()) { history.push(batch); while (history.size() > 30) history.removeLast(); save(); }
        msg(p, done + " dier(en) geplaatst" + (done < count ? " (van " + count + ", de rest paste niet)" : "") + ".");
        return true;
    }

    // ---------------------------------------------------------------- random spawning around players

    /** Used by /genzplace populate: puts a few permanent animal spots around a point. */
    int scatter(World w, int cx, int cz, int count, int radius) {
        int done = 0, tries = 0;
        while (done < count && tries < count * 25) {
            tries++;
            double ang = rnd.nextDouble() * Math.PI * 2, r = Math.sqrt(rnd.nextDouble()) * radius;
            int x = cx + (int) Math.round(Math.cos(ang) * r), z = cz + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block g = w.getBlockAt(x, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
            if (!groundOk(g) || g.isLiquid() || !g.getRelative(0, 1, 0).isPassable() || !g.getRelative(0, 2, 0).isPassable()) continue;
            Spot s = new Spot(pickKind(g), w.getName(), g.getX() + 0.5, g.getY() + 1.0, g.getZ() + 0.5);
            spots.add(s);
            spawn(s, new Location(w, s.x, s.y, s.z));
            done++;
        }
        if (done > 0) save();
        return done;
    }

    private static boolean groundOk(Block g) {
        String n = g.getType().name();
        return n.equals("GRASS_BLOCK") || n.equals("DIRT") || n.equals("COARSE_DIRT") || n.equals("PODZOL") || n.equals("ROOTED_DIRT")
                || n.equals("MOSS_BLOCK") || n.equals("MYCELIUM") || n.equals("SAND") || n.equals("RED_SAND") || n.equals("SNOW_BLOCK");
    }

    private String pickKind(Block g) {
        String biome = g.getBiome().getKey().getKey();
        boolean wild = biome.contains("forest") || biome.contains("taiga") || biome.contains("snow") || biome.contains("grove") || biome.contains("peaks") || biome.contains("jungle");
        int r = rnd.nextInt(wild ? 15 : 12);
        if (r < 3) return "chicken";
        if (r < 6) return "rabbit";
        if (r < 9) return "deer";
        if (r < 11) return "boar";
        if (!wild) return "deer";
        return r < 14 ? "wolf" : "bear";
    }

    /** Every few seconds: keep a handful of wild animals around each player, a good distance away. */
    private void autoSpawn() {
        if (!autoOn) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            World w = p.getWorld();
            if (!autoWorlds.contains(w.getName())) continue;
            if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
            int near = 0;
            Location pl = p.getLocation();
            for (Spot s : spots) {
                if (!s.world.equals(w.getName())) continue;
                double dx = s.x - pl.getX(), dz = s.z - pl.getZ();
                if (dx * dx + dz * dz < 110 * 110) near++;
            }
            if (near >= autoCap) continue;
            for (int t = 0; t < 6; t++) {
                double ang = rnd.nextDouble() * Math.PI * 2, r = 40 + rnd.nextDouble() * 55;
                int x = pl.getBlockX() + (int) Math.round(Math.cos(ang) * r), z = pl.getBlockZ() + (int) Math.round(Math.sin(ang) * r);
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                Block g = w.getBlockAt(x, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
                if (!groundOk(g) || !g.getRelative(0, 1, 0).isPassable() || !g.getRelative(0, 2, 0).isPassable()) continue;
                Spot s = new Spot(pickKind(g), w.getName(), g.getX() + 0.5, g.getY() + 1.0, g.getZ() + 0.5);
                s.auto = true;
                spots.add(s);
                spawn(s, new Location(w, s.x, s.y, s.z));
                break;
            }
        }
    }

    private void removeSpot(Spot s) {
        if (s.mob != null) {
            byEntity.remove(s.mob);
            Entity m = Bukkit.getEntity(s.mob);
            if (m != null) m.remove();
            s.mob = null;
        }
        removeDisp(s);
        spots.remove(s);
    }
}
