package com.javorax.combatdx;

import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Predicate;

// Registered only for Folia. The callback runs during transfer on the source
// entity's owning thread. No chunk reads, destination tasks or blocking waits.
final class FoliaPolicy implements Predicate<Object[]> {
    private final CombatDX plugin;
    private final Field field;
    private final Method wrapper, world, x, y, z;
    private volatile long lastWarning;

    FoliaPolicy(CombatDX plugin) throws ReflectiveOperationException {
        this.plugin = plugin;
        Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
        field = entity.getField("combatdx$denyV1");
        wrapper = entity.getMethod("getBukkitEntity");
        world = Class.forName("net.minecraft.server.level.ServerLevel").getMethod("getWorld");
        var vector = Class.forName("net.minecraft.world.phys.Vec3");
        x = vector.getMethod("x");
        y = vector.getMethod("y");
        z = vector.getMethod("z");
        if (field.get(null) != null) throw new IllegalStateException("Duplicate Combat DX policy");
        field.set(null, this);
    }

    @Override public boolean test(Object[] args) {
        if (!plugin.settings.border() || plugin.zones == null || !plugin.combat.hasTags()) return false;
        try {
            var root = (Entity) wrapper.invoke(args[0]);
            if (!plugin.threads.local(root)) return true;
            return denied(root, args[1], args[2], false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            long time = CombatDX.now();
            if (time >= lastWarning) {
                lastWarning = time + 10000;
                plugin.getLogger().warning("Folia transfer denied after check failed: " + failure);
            }
            return true;
        }
    }

    private boolean denied(Entity e, Object level, Object position, boolean riding) throws ReflectiveOperationException {
        if (e instanceof Player player && plugin.combat.guarded(player)) {
            // Passengers can have offsets. Portal exits may be resolved only
            // after detaching the player, so reject both before detachment.
            boolean block = riding || position == null || level == null;
            if (!block) {
                World target = (World) world.invoke(level);
                var area = plugin.zones.in(player, target);
                block = area == null || area.safe(floor(x, position), floor(y, position), floor(z, position));
            }
            if (block) {
                plugin.combat.denyNotice(player);
                return true;
            }
        }
        for (Entity passenger : e.getPassengers())
            if (denied(passenger, level, position, true)) return true;
        return false;
    }

    private static int floor(Method axis, Object target) throws ReflectiveOperationException {
        return (int) Math.floor((double) axis.invoke(target));
    }

    void close() {
        try {
            if (field.get(null) == this) field.set(null, null);
        } catch (IllegalAccessException ex) {
            plugin.getLogger().severe("Cannot unregister FoliaGuard: " + ex);
        }
    }
}
