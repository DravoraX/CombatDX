package com.javorax.combatdx;

import java.util.Arrays;

// Per-player visual cache only. Movement and transfers always query live flags.
// A 32x32 window with a nine-block margin covers the largest supported scan.
final class Preview implements Zones.Area {
    private byte[] flags;
    private long until;
    private int left, top, y;
    private Zones.Area source;

    Preview frame(Zones.Area source, Geometry.Cell center, long now) {
        this.source = source;
        int dx = center.x() - left, dz = center.z() - top;
        if (flags == null || now >= until || center.y() != y || dx < 9 || dz < 9 || dx > 22 || dz > 22) {
            if (flags == null) flags = new byte[1024];
            else Arrays.fill(flags, (byte) 0);
            left = center.x() - 16;
            top = center.z() - 16;
            y = center.y();
            until = now + 950;
        }
        return this;
    }

    @Override public boolean near(int x, int y, int z, int r) { return source.near(x, y, z, r); }

    @Override public boolean safe(int x, int height, int z) {
        if (height != y) return source.safe(x, height, z);
        int i = (z - top) * 32 + x - left;
        if (flags[i] == 0) flags[i] = (byte) (source.safe(x, height, z) ? 2 : 1);
        return flags[i] == 2;
    }

    void release() { source = null; }
    void reset() { until = Long.MIN_VALUE; release(); }
}
