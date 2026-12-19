package net.genzraid.map;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Thirst (right, above the food bar) and stamina (left, above the hearts), drawn in the action bar
 * with a custom font from the resource pack (font genzmap:hud). Icons only, no text.
 * Stamina can be trained: sprinting and gathering slowly raise the maximum.
 */
public final class Vitals implements Listener {
    private static final char BF = (char) 0xE200, BH = (char) 0xE201, BE = (char) 0xE202;
    private static final char DF = (char) 0xE203, DH = (char) 0xE204, DE = (char) 0xE205;
    private static final char S1 = (char) 0xE210, S2 = (char) 0xE211, S4 = (char) 0xE212, S8 = (char) 0xE213, S16 = (char) 0xE214, G22 = (char) 0xE215;
    private static final double CAP = 150.0;
    private static final double TRAIN_PER_LEVEL = 300.0;

    static final class V {
        double thirst = 100, stam = 100, max = 100, xp = 0;
        double lx, lz;
        boolean exhausted;
        boolean fake;
        long hold;
    }

    private final GenzMapPlugin plugin;
    private final Map<UUID, V> data = new HashMap<>();
    private final Set<String> worlds = new HashSet<>();
    private final NamespacedKey kT, kS, kM, kX;
    private long n = 0;

    Vitals(GenzMapPlugin plugin) {
        this.plugin = plugin;
        kT = new NamespacedKey(plugin, "vt_thirst");
        kS = new NamespacedKey(plugin, "vt_stamina");
        kM = new NamespacedKey(plugin, "vt_max");
        kX = new NamespacedKey(plugin, "vt_xp");
        List<String> w = plugin.getConfig().getStringList("vitals-worlds");
        if (w.isEmpty()) w = List.of("genzrust", "genzflat", "genzmap");
        for (String s : w) worlds.add(s.toLowerCase(Locale.ROOT));
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 4L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::saveAll, 6000L, 6000L);
    }

    // ---------------------------------------------------------------- data

    private boolean enabled(Player p) {
        return worlds.contains(p.getWorld().getName().toLowerCase(Locale.ROOT));
    }

    V get(Player p) {
        V v = data.get(p.getUniqueId());
        if (v == null) {
            v = new V();
            PersistentDataContainer c = p.getPersistentDataContainer();
            Double t = c.get(kT, PersistentDataType.DOUBLE);
            Double s = c.get(kS, PersistentDataType.DOUBLE);
            Double m = c.get(kM, PersistentDataType.DOUBLE);
            Double x = c.get(kX, PersistentDataType.DOUBLE);
            if (t != null) v.thirst = t;
            if (m != null) v.max = Math.max(100.0, Math.min(CAP, m));
            if (s != null) v.stam = Math.min(v.max, s); else v.stam = v.max;
            if (x != null) v.xp = x;
            Location l = p.getLocation();
            v.lx = l.getX();
            v.lz = l.getZ();
            data.put(p.getUniqueId(), v);
        }
        return v;
    }

    private void save(Player p, V v) {
        PersistentDataContainer c = p.getPersistentDataContainer();
        c.set(kT, PersistentDataType.DOUBLE, v.thirst);
        c.set(kS, PersistentDataType.DOUBLE, v.stam);
        c.set(kM, PersistentDataType.DOUBLE, v.max);
        c.set(kX, PersistentDataType.DOUBLE, v.xp);
    }

    private void saveAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            V v = data.get(p.getUniqueId());
            if (v != null) save(p, v);
        }
    }

    void shutdown() { saveAll(); }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    private void train(V v, double amount) {
        if (v.max >= CAP) { v.xp = 0; return; }
        v.xp += amount;
        while (v.xp >= TRAIN_PER_LEVEL && v.max < CAP) {
            v.xp -= TRAIN_PER_LEVEL;
            v.max += 1.0;
        }
    }

    public void addThirst(UUID u, double d) {
        V v = data.get(u);
        if (v != null) v.thirst = clamp(v.thirst + d, 0, 100);
    }

    private double effMax(V v) { return v.max * (0.6 + 0.4 * (v.thirst / 100.0)); }

    // ---------------------------------------------------------------- main loop (every 4 ticks = 0.2 s)

    private void tick() {
        n++;
        double dt = 0.2;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!enabled(p)) continue;
            V v = get(p);
            Location l = p.getLocation();
            double dx = l.getX() - v.lx, dz = l.getZ() - v.lz;
            v.lx = l.getX();
            v.lz = l.getZ();
            boolean moving = dx * dx + dz * dz > 0.01;
            GameMode gm = p.getGameMode();
            if (gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE) {
                boolean sprint = p.isSprinting() && moving;
                v.thirst -= (sprint ? 0.2 : 0.1) * dt;
                if (sprint) {
                    double c = 4.0 * dt;
                    v.stam -= c;
                    train(v, c);
                } else {
                    double r = (moving ? 0.0 : 10.0) * dt * (v.thirst < 25 ? 0.4 : 1.0); // stamina only comes back while standing still
                    v.stam += r;
                }
                v.thirst = clamp(v.thirst, 0, 100);
                v.stam = clamp(v.stam, 0, effMax(v));
                if (v.stam <= 0) v.exhausted = true;
                else if (v.exhausted && v.stam >= 20) v.exhausted = false;
                boolean noSprint = v.exhausted || v.thirst <= 25;
                if (noSprint && p.isSprinting()) p.setSprinting(false);
                // the client only stops sprinting for real when its food level is 6 or lower, so tell it that (client-side only)
                if (noSprint) { p.sendHealthUpdate(p.getHealth(), 6, 0f); v.fake = true; }
                else if (v.fake) { p.sendHealthUpdate(); v.fake = false; }
                // sprinting is blocked on the server, but the client keeps running; a strong slowness makes running no faster than walking
                if (v.exhausted) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 2, true, false, false));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 40, 0, true, false, false));
                } else if (v.thirst <= 25) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, true, false, false));
                }
                if (v.thirst <= 0 && n % 50 == 0 && p.getHealth() > 2.0) p.damage(1.0);
            }
            if (n >= v.hold) p.sendActionBar(hud(v));
        }
    }

    // ---------------------------------------------------------------- drawing

    private static void pad(StringBuilder sb, int px) {
        while (px >= 16) { sb.append(S16); px -= 16; }
        if (px >= 8) { sb.append(S8); px -= 8; }
        if (px >= 4) { sb.append(S4); px -= 4; }
        if (px >= 2) { sb.append(S2); px -= 2; }
        if (px >= 1) sb.append(S1);
    }

    /** Left: stamina bolts (one icon = 10 points, more icons after training). Right: 10 thirst drops. */
    private Component hud(V v) {
        int nl = (int) Math.ceil(v.max / 10.0);
        int nr = 10;
        int lw = 8 * Math.max(nl, nr);
        StringBuilder sb = new StringBuilder();
        pad(sb, lw - 8 * nl);
        for (int i = 0; i < nl; i++) {
            double u = clamp(v.stam - 10.0 * i, 0, 10);
            sb.append(u >= 7.5 ? BF : u >= 2.5 ? BH : BE);
        }
        sb.append(G22);
        for (int i = 0; i < nr; i++) {
            double u = clamp(v.thirst - 10.0 * i, 0, 10);
            sb.append(u >= 7.5 ? DF : u >= 2.5 ? DH : DE);
        }
        pad(sb, lw - 8 * nr);
        return Component.text(sb.toString(), NamedTextColor.WHITE).font(Key.key("genzmap", "hud"));
    }

    // ---------------------------------------------------------------- events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { get(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        V v = data.remove(e.getPlayer().getUniqueId());
        if (v != null) save(e.getPlayer(), v);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        V v = get(e.getPlayer());
        v.thirst = 100;
        v.stam = v.max;
        v.exhausted = false;
    }

    @EventHandler
    public void onSprint(PlayerToggleSprintEvent e) {
        if (!e.isSprinting() || !enabled(e.getPlayer())) return;
        V v = get(e.getPlayer());
        if (v.exhausted || v.thirst <= 25 || v.stam < 5) e.setCancelled(true);
    }

    /** Swinging at a block (gathering, mining, chopping) costs a little stamina and trains it. */
    @EventHandler
    public void onSwing(PlayerAnimationEvent e) {
        Player p = e.getPlayer();
        if (!enabled(p) || p.getGameMode() != GameMode.SURVIVAL) return;
        if (p.getTargetBlockExact(5) == null) return;
        V v = get(p);
        if (v.stam <= 0) return;
        v.stam = Math.max(0, v.stam - 1.0);
        train(v, 1.0);
    }

    /** Exhausted players hit weaker. */
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && enabled(p)) {
            V v = get(p);
            if (v.exhausted) e.setDamage(e.getDamage() * 0.6);
        }
    }

    // ---------------------------------------------------------------- command (console / ops)

    static final class Cmd extends Command {
        private final Vitals vt;

        Cmd(Vitals vt) {
            super("vitals", "Thirst and stamina", "/vitals <thirst|stamina|max|reset|info> <player> [add|set] [number]", List.of());
            this.vt = vt;
        }

        @Override
        public List<String> tabComplete(CommandSender s, String alias, String[] a) {
            List<String> out = new ArrayList<>();
            if (a.length == 1) { out.add("thirst"); out.add("stamina"); out.add("max"); out.add("reset"); out.add("info"); out.add("hold"); }
            else if (a.length == 2) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            else if (a.length == 3) { out.add("add"); out.add("set"); }
            String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
            out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
            return out;
        }

        @Override
        public boolean execute(CommandSender s, String label, String[] a) {
            if (s instanceof Player pl && !pl.isOp()) return true;
            if (a.length < 2) { s.sendMessage(getUsage()); return true; }
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) return true;
            V v = vt.get(t);
            String sub = a[0].toLowerCase(Locale.ROOT);
            double num = 0;
            boolean set = a.length > 2 && a[2].equalsIgnoreCase("set");
            if (a.length > 3) {
                try { num = Double.parseDouble(a[3]); } catch (NumberFormatException ex) { return true; }
            }
            switch (sub) {
                case "thirst" -> { if (a.length > 3) v.thirst = clamp(set ? num : v.thirst + num, 0, 100); }
                case "stamina" -> { if (a.length > 3) v.stam = clamp(set ? num : v.stam + num, 0, v.max); }
                case "max" -> { if (a.length > 3) v.max = clamp(set ? num : v.max + num, 100, CAP); }
                case "hold" -> { if (a.length > 3) v.hold = vt.n + (long) (num / 4); }
                case "reset" -> { v.thirst = 100; v.max = 100; v.stam = 100; v.xp = 0; v.exhausted = false; }
                default -> { }
            }
            if (sub.equals("info")) {
                s.sendMessage(t.getName() + ": thirst " + Math.round(v.thirst) + "/100, stamina " + Math.round(v.stam) + "/" + Math.round(v.max) + " (training " + Math.round(v.xp) + "/" + Math.round(TRAIN_PER_LEVEL) + ")");
            }
            return true;
        }
    }
}
