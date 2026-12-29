package com.javorax.combatdx;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import org.bukkit.World;
import org.bukkit.entity.Player;

// Loaded only when WorldGuard is enabled. Use its flag calculator for inheritance,
// global flags, overlapping priorities and player-specific group associations.
final class WorldGuardZones implements Zones {
    @Override public Area in(Player p, World world) {
        var manager = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
        if (manager == null) return null;
        var local = WorldGuardPlugin.inst().wrapPlayer(p);
        return new Area() {
            @Override public boolean safe(int x, int y, int z) {
                return manager.getApplicableRegions(BlockVector3.at(x, y, z))
                    .queryState(local, Flags.PVP) == StateFlag.State.DENY;
            }

            @Override public boolean near(int x, int y, int z, int r) {
                // A global flag alone cannot create an edge.
                var box = new ProtectedCuboidRegion("combatdx_probe", true,
                    BlockVector3.at(x - r, y, z - r), BlockVector3.at(x + r, y, z + r));
                return manager.getApplicableRegions(box).size() != 0;
            }
        };
    }
}
