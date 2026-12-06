package net.genzraid.map;

import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapPalette;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player map view: shows the island (3 zoom levels), your position and your gang members. */
public final class GenzMapRenderer extends MapRenderer {
    public static final double[] SPANS = {19200, 6400, 2000};
    private final GenzMapPlugin plugin;
    private final MapData md;
    private final BufferedImage img;
    private final short[] lut = new short[32768];
    private final Map<UUID, long[]> last = new HashMap<>();

    public GenzMapRenderer(GenzMapPlugin plugin, MapData md, BufferedImage img) {
        super(true); // contextual: every player gets their own canvas
        this.plugin = plugin; this.md = md; this.img = img;
        java.util.Arrays.fill(lut, (short) -1);
    }

    private byte color(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        int k = ((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3);
        if (lut[k] < 0) lut[k] = (short) (MapPalette.matchColor(new Color(r, g, b)) & 0xFF);
        return (byte) lut[k];
    }

    @Override
    public void render(MapView map, MapCanvas canvas, Player p) {
        World w = plugin.getMapWorld();
        boolean inWorld = w != null && p.getWorld().equals(w);
        double px = inWorld ? p.getLocation().getX() : 0, pz = inWorld ? p.getLocation().getZ() : 0;
        int lvl = plugin.getZoom(p.getUniqueId());
        double span = SPANS[lvl];
        double cxm = lvl == 0 ? 0 : Math.max(-md.half + span / 2, Math.min(md.half - span / 2, px));
        double czm = lvl == 0 ? 0 : Math.max(-md.half + span / 2, Math.min(md.half - span / 2, pz));
        double step = span / 128.0;
        long[] key = {lvl, Math.round(cxm / step), Math.round(czm / step)};
        long[] old = last.get(p.getUniqueId());
        if (old == null || old[0] != key[0] || old[1] != key[1] || old[2] != key[2]) {
            last.put(p.getUniqueId(), key);
            double x0 = cxm - span / 2, z0 = czm - span / 2;
            for (int j = 0; j < 128; j++) {
                int sz = (int) Math.max(0, Math.min(img.getHeight() - 1, (z0 + (j + 0.5) * step + md.half) / (2.0 * md.half) * img.getHeight()));
                for (int i = 0; i < 128; i++) {
                    int sx = (int) Math.max(0, Math.min(img.getWidth() - 1, (x0 + (i + 0.5) * step + md.half) / (2.0 * md.half) * img.getWidth()));
                    canvas.setPixel(i, j, color(img.getRGB(sx, sz)));
                }
            }
        }
        MapCursorCollection cc = canvas.getCursors();
        while (cc.size() > 0) cc.removeCursor(cc.getCursor(0));
        double x0 = cxm - span / 2, z0 = czm - span / 2;
        if (inWorld) {
            addCursor(cc, px, pz, x0, z0, span, p.getLocation().getYaw(), MapCursor.Type.PLAYER, true);
            String gang = plugin.getGang(p.getName());
            if (gang != null) {
                for (Player o : w.getPlayers()) {
                    if (o.equals(p) || !gang.equalsIgnoreCase(String.valueOf(plugin.getGang(o.getName())))) continue;
                    addCursor(cc, o.getLocation().getX(), o.getLocation().getZ(), x0, z0, span, o.getLocation().getYaw(), MapCursor.Type.BLUE_MARKER, false);
                }
            }
        }
    }

    private void addCursor(MapCursorCollection cc, double bx, double bz, double x0, double z0, double span, float yaw, MapCursor.Type type, boolean clamp) {
        int cx = (int) Math.round((bx - x0) / span * 256 - 128), cz = (int) Math.round((bz - z0) / span * 256 - 128);
        boolean off = cx < -128 || cx > 127 || cz < -128 || cz > 127;
        if (off && !clamp) return;
        cx = Math.max(-128, Math.min(127, cx));
        cz = Math.max(-128, Math.min(127, cz));
        byte dir = (byte) (((int) (((yaw % 360) + 360) % 360 / 22.5 + 0.5)) & 15);
        cc.addCursor(new MapCursor((byte) cx, (byte) cz, dir, off ? MapCursor.Type.PLAYER_OFF_MAP : type, true));
    }
}
