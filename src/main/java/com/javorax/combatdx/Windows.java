package com.javorax.combatdx;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// All times are monotonic milliseconds. No player or world references survive logout.
final class Windows {
    private final Map<UUID, Map<String, Bucket>> players = new HashMap<>();

    private static final class Bucket {
        final Limit limit;
        final ArrayDeque<Long> ends = new ArrayDeque<>();

        Bucket(Limit limit) {
            this.limit = limit;
        }

        boolean prune(long now) {
            while (!ends.isEmpty() && ends.peekFirst() <= now) ends.removeFirst();
            return ends.isEmpty();
        }
    }

    synchronized long remaining(UUID id, String key, Limit limit, long now) {
        var items = players.get(id);
        if (items == null) return 0;
        var bucket = items.get(key);
        if (bucket == null || !bucket.limit.equals(limit) || bucket.prune(now)) return 0;
        return bucket.ends.size() < limit.uses() ? 0 : bucket.ends.getFirst() - now;
    }

    synchronized void charge(UUID id, String key, Limit limit, long now) {
        if (remaining(id, key, limit, now) > 0) return;
        var items = players.computeIfAbsent(id, ignored -> new HashMap<>());
        var bucket = items.compute(key, (k, old) ->
            old != null && old.limit.equals(limit) ? old : new Bucket(limit));
        bucket.ends.addLast(now + limit.seconds() * 1000L);
    }

    synchronized void sweep(long now) {
        players.values().removeIf(items -> {
            items.values().removeIf(b -> b.prune(now));
            return items.isEmpty();
        });
    }

    synchronized int size() { return players.size(); }
    synchronized void clear() { players.clear(); }
}
