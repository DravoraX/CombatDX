package com.javorax.combatdx;

import org.bukkit.*;
import org.bukkit.boss.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.javorax.combatdx.CombatDX.now;

final class Combat implements Listener {
    private final CombatDX plugin;
    private final ConcurrentHashMap<UUID, Tag> tags = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> away = new ConcurrentHashMap<>();

    // Only timer data is touched by foreign regions. HUD and wall belong to
    // the player's scheduler. Exactly one pulse chain exists per active tag.
    private static final class Tag {
        volatile long end;
        volatile int duration;
        int shown;
        long quiet;
        BossBar boss;
        Location outside;
        java.util.concurrent.Future<?> correction;
        long nextWall;
        final Wall wall = new Wall();

        void hide() {
            if (boss != null) boss.removeAll();
            boss = null;
        }
    }

    Combat(CombatDX plugin) { this.plugin = plugin; }

    boolean hasTags() { return !tags.isEmpty(); }

    long seconds(Player player) {
        Tag tag = tags.get(player.getUniqueId());
        return tag == null ? 0 : left(tag.end, now());
    }

    static int left(long end, long now) {
        return (int) Math.max(0, (end - now + 999) / 1000);
    }

    static Player source(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p) return p;
        if (event.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Player p) return p;
        return event.getDamageSource().getCausingEntity() instanceof Player p ? p : null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || event.getFinalDamage() <= 0) return;
        Player attacker = source(event);
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;
        long end = now() + plugin.settings.seconds() * 1000L;
        mark(victim, end);
        mark(attacker, end);
    }

    void mark(Player p, long end) {
        UUID id = p.getUniqueId();
        var created = new AtomicBoolean();
        Tag tag = tags.compute(id, (uuid, current) -> {
            if (current == null) {
                current = new Tag();
                created.set(true);
            }
            if (created.get() || end > current.end) {
                current.duration = Math.max(1, left(end, now()));
                current.end = end;
            }
            return current;
        });
        if (created.get()) {
            plugin.threads.later(p, 1, () -> {
                plugin.cooldowns.tagged(p);
                pulse(p, id, tag);
            }, () -> tags.remove(id, tag));
            if (plugin.threads.folia() && plugin.threads.local(p)) checkPosition(p, tag);
        }
    }

    private boolean checkPosition(Player p, Tag tag) {
        Zones zones = plugin.zones;
        if (zones == null || !guarded(p)) {
            tag.outside = null;
            return false;
        }
        if (tag.correction != null && !tag.correction.isDone()) return true;
        tag.correction = null;
        Location at = p.getLocation();
        Location last = tag.outside;
        if (last != null && last.isWorldLoaded() && last.getWorld() == at.getWorld()
                && last.getBlockX() == at.getBlockX() && last.getBlockY() == at.getBlockY()
                && last.getBlockZ() == at.getBlockZ()) {
            tag.outside = at;
            return false;
        }
        var area = zones.in(p, at.getWorld());
        if (area == null || !area.safe(at.getBlockX(), at.getBlockY(), at.getBlockZ())) {
            tag.outside = at;
            return false;
        }
        if (last == null || !last.isWorldLoaded()) return false;
        // Region changes can invalidate the old position. Never bounce in a loop.
        var origin = zones.in(p, last.getWorld());
        if (origin != null && origin.safe(last.getBlockX(), last.getBlockY(), last.getBlockZ())) {
            tag.outside = null;
            return false;
        }
        notice(p, Text.msg(plugin.settings.denied(), seconds(p)));
        tag.correction = plugin.threads.returnTo(p, last);
        return true;
    }

    private void pulse(Player p, UUID id, Tag tag) {
        if (tags.get(id) != tag) return;
        long time = now();
        if (tag.end <= time) {
            if (tags.computeIfPresent(id, (key, active) -> active == tag && active.end <= time ? null : active) == null) {
                finish(p, tag, true);
                return;
            }
        }
        Settings s = plugin.settings;
        int seconds = left(tag.end, time);
        try {
            if (p.isInsideVehicle() && guarded(p)) p.leaveVehicle();
            if (plugin.threads.folia() && checkPosition(p, tag)) return;
            if (time >= tag.nextWall) {
                tag.wall.draw(p, plugin.zones, s, plugin.threads, time);
                tag.nextWall = time + 190;
            }
            if (s.display() != Settings.Display.BOSS_BAR) tag.hide();
            if (seconds != tag.shown && time >= tag.quiet) {
                String message = Text.msg(s.timer(), seconds);
                switch (s.display()) {
                    case ACTION_BAR -> Text.bar(p, message);
                    case CHAT -> {
                        if (!message.isEmpty() && (tag.shown == 0 || seconds > tag.shown
                                || seconds % s.chatInterval() == 0 || seconds <= 3)) p.sendMessage(message);
                    }
                    case BOSS_BAR -> {
                        if (tag.boss == null) {
                            tag.boss = Bukkit.createBossBar(message, BarColor.RED, BarStyle.SEGMENTED_10);
                            tag.boss.addPlayer(p);
                        }
                        tag.boss.setTitle(message);
                        tag.boss.setProgress(Math.min(1.0, (double) seconds / tag.duration));
                    }
                    case OFF -> { }
                }
                tag.shown = seconds;
            }
        } finally {
            if (plugin.isEnabled() && tags.get(id) == tag)
                plugin.threads.later(p, plugin.threads.folia() && plugin.policy == null ? 1 : 5,
                    () -> pulse(p, id, tag), () -> tags.remove(id, tag));
        }
    }

    private void finish(Player p, Tag tag, boolean notify) {
        tag.hide();
        tag.wall.clear(p, plugin.threads);
        Settings s = plugin.settings;
        if (notify && s.display() != Settings.Display.OFF) Text.feedback(p, s, Text.msg(s.clear(), 0));
    }

    boolean guarded(Player p) {
        return plugin.zones != null && plugin.settings.border() && seconds(p) > 0
            && !p.hasPermission("combatdx.bypass.border");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void move(PlayerMoveEvent e) {
        Location a = e.getFrom(), b = e.getTo();
        if (b == null || (a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY()
                && a.getBlockZ() == b.getBlockZ() && a.getWorld() == b.getWorld())) return;
        Player player = e.getPlayer();
        if (!guarded(player)) return;
        var area = plugin.zones.in(player, b.getWorld());
        if (area != null && Geometry.enters(area, a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ()))
            block(e, player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        var p = e.getPlayer();
        var to = e.getTo();
        if (to == null || !guarded(p)) return;
        var area = plugin.zones.in(p, to.getWorld());
        if (area == null || area.safe(to.getBlockX(), to.getBlockY(), to.getBlockZ())) block(e, p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void portal(PlayerPortalEvent e) { teleport(e); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void ride(EntityMountEvent e) {
        if (e.getEntity() instanceof Player p && guarded(p)) block(e, p);
    }

    private void block(Cancellable event, Player p) {
        event.setCancelled(true);
        denyNotice(p);
    }

    void denyNotice(Player p) {
        notice(p, Text.msg(plugin.settings.denied(), seconds(p)));
    }

    void notice(Player p, String message) {
        Tag tag = tags.get(p.getUniqueId());
        if (tag != null) {
            long time = now();
            if (time < tag.quiet) return;
            tag.quiet = time + 900;
            tag.shown = 0;
        }
        Text.feedback(p, plugin.settings, message);
    }

    @EventHandler public void death(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Tag tag = tags.remove(p.getUniqueId());
        if (tag != null) finish(p, tag, false);
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Tag tag = tags.remove(id);
        if (tag != null) {
            tag.hide();
            if (tag.end > now()) away.put(id, tag.end);
        }
    }

    @EventHandler public void join(PlayerJoinEvent e) {
        Long deadline = away.remove(e.getPlayer().getUniqueId());
        if (deadline != null && deadline > now()) mark(e.getPlayer(), deadline);
    }

    void sweep(long time) { away.values().removeIf(end -> end <= time); }

    void close() {
        if (!plugin.threads.folia()) tags.forEach((id, tag) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) finish(p, tag, false);
        });
        tags.clear();
        away.clear();
    }
}
