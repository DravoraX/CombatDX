package com.javorax.combatdx;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.function.Consumer;

final class Threads {
    private final Plugin plugin;
    private final Method scheduler, delayed, owns, ownerOfEntity, teleport;

    Threads(Plugin plugin) {
        this.plugin = plugin;
        Method entity = null, later = null, owner = null, entityOwner = null, async = null;
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            entity = Entity.class.getMethod("getScheduler");
            later = entity.getReturnType().getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
            owner = Bukkit.class.getMethod("isOwnedByCurrentRegion", Location.class);
            entityOwner = Bukkit.class.getMethod("isOwnedByCurrentRegion", Entity.class);
            async = Entity.class.getMethod("teleportAsync", Location.class);
        } catch (ClassNotFoundException classic) {
            // Spigot and standard Paper have a single main tick thread.
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Unsupported Folia scheduler API", ex);
        }
        scheduler = entity;
        delayed = later;
        owns = owner;
        ownerOfEntity = entityOwner;
        teleport = async;
    }

    boolean folia() { return scheduler != null; }

    boolean local(Entity player) {
        if (!folia()) return true;
        try {
            return (boolean) ownerOfEntity.invoke(null, player);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // Folia omits PlayerTeleportEvent for some paths (PaperMC/Folia #490).
    // Never wait for the destination region from the source tick thread.
    java.util.concurrent.Future<?> returnTo(Player player, Location at) {
        try {
            return (java.util.concurrent.Future<?>) teleport.invoke(player, at);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot return player to the combat area", ex);
        }
    }

    void later(Player player, long ticks, Runnable action, Runnable retired) {
        if (!folia()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) action.run();
                else retired.run();
            }, ticks);
            return;
        }
        try {
            Consumer<Object> run = task -> action.run();
            if (delayed.invoke(scheduler.invoke(player), plugin, run, retired, ticks) == null) retired.run();
        } catch (ReflectiveOperationException ex) {
            retired.run();
            throw new IllegalStateException("Entity scheduler unavailable", ex);
        }
    }

    boolean owns(Location at) {
        if (!folia()) return true;
        try {
            return (boolean) owns.invoke(null, at);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
