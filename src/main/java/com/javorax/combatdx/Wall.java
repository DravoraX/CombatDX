package com.javorax.combatdx;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.block.data.BlockData;
import java.util.*;
import static com.javorax.combatdx.Geometry.Cell;

final class Wall {
    private UUID world;
    private Cell center;
    private Settings last;
    private long refresh;
    private final Set<Cell> sent = new HashSet<>();
    private final Preview preview = new Preview();

    void draw(Player p, Zones zones, Settings s, Threads threads, long now) {
        if (zones == null || !s.border() || !s.visible() || p.hasPermission("combatdx.bypass.border")) {
            if (center != null) clear(p, threads);
            return;
        }
        var at = p.getLocation();
        var w = p.getWorld();
        var here = new Cell(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        if (!w.getUID().equals(world)) {
            sent.clear();
            world = w.getUID();
            center = null;
        }
        boolean redraw = last != s || refresh <= now;
        if (!redraw && here.equals(center)) return;
        center = here;
        last = s;
        if (redraw) refresh = now + 2000;
        var area = zones.in(p, w);
        if (redraw) preview.reset();
        Set<Cell> desired;
        try {
            desired = area == null ? Set.of() :
                Geometry.wall(preview.frame(area, here, now), here.x(), here.y(), here.z(), s.radius(), s.height());
        } finally {
            preview.release();
        }
        sent.removeIf(cell -> {
            if (desired.contains(cell)) return false;
            restore(p, w, cell, threads);
            return true;
        });
        if (desired.isEmpty()) return;
        BlockData fake = s.material().createBlockData();
        for (var cell : desired) {
            if (!redraw && sent.contains(cell)) continue;
            var loc = loaded(w, cell, threads);
            if (loc == null) continue;
            var real = loc.getBlock();
            if (real.getType().isAir()) {
                p.sendBlockChange(loc, fake);
                sent.add(cell);
            } else if (sent.remove(cell)) p.sendBlockChange(loc, real.getBlockData());
        }
    }

    void clear(Player p, Threads threads) {
        var w = p.getWorld();
        if (w.getUID().equals(world)) for (var cell : sent) restore(p, w, cell, threads);
        sent.clear();
        center = null;
        preview.reset();
    }

    private static void restore(Player p, World w, Cell cell, Threads threads) {
        var loc = loaded(w, cell, threads);
        if (loc != null) p.sendBlockChange(loc, loc.getBlock().getBlockData());
    }

    private static Location loaded(World w, Cell c, Threads threads) {
        if (c.y() < w.getMinHeight() || c.y() >= w.getMaxHeight()) return null;
        Location loc = new Location(w, c.x(), c.y(), c.z());
        return threads.owns(loc) && w.isChunkLoaded(c.x() >> 4, c.z() >> 4) ? loc : null;
    }
}
