package com.javorax.combatdx;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import static com.javorax.combatdx.CombatDX.now;

// Bukkit cooldowns are expressed in ticks, while charge windows use elapsed time.
// Each exhausted rule has one short-lived sync task on its player's region.
final class Sweeps {
    private record Key(UUID player, Material item) {}
    private static final class State {
        int endTick;
        int priorEnd;
        boolean owned;
    }

    private final ConcurrentHashMap<Key, State> active = new ConcurrentHashMap<>();
    private final CombatDX plugin;
    private final Windows windows;

    Sweeps(CombatDX plugin, Windows windows) {
        this.plugin = plugin;
        this.windows = windows;
    }

    void start(Player p, Material m) {
        Key key = new Key(p.getUniqueId(), m);
        State state = new State();
        if (active.putIfAbsent(key, state) == null) {
            // Vanilla may write its own shorter timer after a projectile launch.
            // Wait until the action that spent the last use has finished.
            schedule(p, key, state, 1);
        }
    }

    void restore(Player p) {
        var s = plugin.settings;
        for (var entry : s.limits().entrySet()) {
            Material m = entry.getKey();
            if (windows.remaining(p.getUniqueId(), m.name(), entry.getValue(), now()) > 0) start(p, m);
        }
    }

    private void schedule(Player p, Key key, State state, int delay) {
        plugin.threads.later(p, delay, () -> {
            if (active.get(key) != state) return;
            int next = 0;
            try {
                next = sync(p, key, state);
            } finally {
                if (next == 0) active.remove(key, state);
                else schedule(p, key, state, next);
            }
        }, () -> active.remove(key, state));
    }

    private int sync(Player p, Key key, State state) {
        var s = plugin.settings;
        var m = key.item();
        var rule = s.limits().get(m);
        long wait = rule == null ? 0 : windows.remaining(key.player(), m.name(), rule, now());
        if ((s.combatOnly() && plugin.combat.seconds(p) == 0) || p.hasPermission("combatdx.bypass.cooldowns"))
            wait = 0;

        int tick = p.getTicksLived();
        int current = p.getCooldown(m);
        if (state.owned && Math.abs(state.endTick - tick - current) > 1) state.owned = false;
        if (wait <= 0) {
            clear(p, key, state);
            return 0;
        }
        int ticks = (int) ((wait + 49) / 50);
        if (current + 1 < ticks || (state.owned && current > ticks + 3)) {
            if (!state.owned) state.priorEnd = tick + current;
            int wanted = Math.max(ticks, state.priorEnd - tick);
            p.setCooldown(m, wanted);
            state.endTick = tick + wanted;
            state.owned = true;
        }
        return Math.min(10, ticks);
    }

    private void clear(Player p, Key key, State state) {
        int tick = p.getTicksLived();
        int current = p.getCooldown(key.item());
        if (state.owned && current > 0 && Math.abs(state.endTick - tick - current) <= 1)
            p.setCooldown(key.item(), Math.max(0, state.priorEnd - tick));
    }

    void forget(UUID id) {
        active.keySet().removeIf(k -> k.player().equals(id));
    }

    void close() {
        if (!plugin.threads.folia()) active.forEach((key, state) -> {
            var p = Bukkit.getPlayer(key.player());
            if (p != null) clear(p, key, state);
        });
        active.clear();
    }
}
