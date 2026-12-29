package com.javorax.combatdx;

import org.bukkit.World;
import org.bukkit.entity.Player;

interface Zones {
    Area in(Player p, World world);

    @FunctionalInterface
    interface Area {
        boolean safe(int x, int y, int z);
        default boolean near(int x, int y, int z, int radius) { return true; }
    }
}
