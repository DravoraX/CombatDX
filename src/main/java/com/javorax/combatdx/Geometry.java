package com.javorax.combatdx;

import java.util.HashSet;
import java.util.Set;

final class Geometry {
    private Geometry() {}
    record Cell(int x, int y, int z) {}

    // Walk voxel faces in order to catch thin regions even during fast movement.
    // Long relocations have teleport semantics and only test the landing block.
    static boolean enters(Zones.Area area, double x, double y, double z, double tx, double ty, double tz) {
        int a = floor(x), b = floor(y), c = floor(z);
        int u = floor(tx), v = floor(ty), w = floor(tz);
        int steps = Math.abs(u - a) + Math.abs(v - b) + Math.abs(w - c);
        if (steps == 0) return false;
        if (steps > 64) return area.safe(u, v, w);
        boolean inside = area.safe(a, b, c);
        int dx = Integer.compare(u, a), dy = Integer.compare(v, b), dz = Integer.compare(w, c);
        while (steps-- > 0) {
            double i = edge(x, tx, a, u, dx);
            double j = edge(y, ty, b, v, dy);
            double k = edge(z, tz, c, w, dz);
            double min = Math.min(i, Math.min(j, k));
            if (i == min) a += dx;
            if (j == min) b += dy;
            if (k == min) c += dz;
            boolean next = area.safe(a, b, c);
            if (!inside && next) return true;
            if (a == u && b == v && c == w) break;
            inside = next;
        }
        return false;
    }

    private static int floor(double x) { return (int) Math.floor(x); }

    private static double edge(double start, double end, int cell, int target, int dir) {
        return cell == target ? Double.POSITIVE_INFINITY : (cell + (dir > 0 ? 1 : 0) - start) / (end - start);
    }

    static Set<Cell> wall(Zones.Area area, int x, int y, int z, int radius, int height) {
        int r = radius + 1;
        if (!area.near(x, y, z, r)) return Set.of();
        int width = 2 * r + 1;
        boolean[] grid = new boolean[width * width];
        for (int i = 0; i < grid.length; i++)
            grid[i] = area.safe(x + i % width - r, y, z + i / width - r);

        var result = new HashSet<Cell>();
        for (int i = -radius; i <= radius; i++) {
            for (int j = -radius; j <= radius; j++) {
                int n = (j + r) * width + i + r;
                if (!grid[n] || (grid[n-1] && grid[n+1] && grid[n-width] && grid[n+width])) continue;
                for (int dy = -1; dy < height - 1; dy++) {
                    if (dy == 0 || area.safe(x+i, y+dy, z+j)) result.add(new Cell(x+i, y+dy, z+j));
                }
            }
        }
        return result;
    }
}
