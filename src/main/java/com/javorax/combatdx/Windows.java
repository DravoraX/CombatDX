package com.javorax.combatdx;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// All times are monotonic milliseconds. No player or world references survive logout.
final class Windows {
    // A sweep holds one stripe at a time, never a server-wide cooldown lock.
    private static final class Stripe {
        final Map<UUID, Map<String, Bucket>> players = new HashMap<>();
    }
    private final Stripe[] stripes = new Stripe[64];

    Windows() { java.util.Arrays.setAll(stripes, ignored -> new Stripe()); }
    private Stripe stripe(UUID id) {
        int h = id.hashCode();
        return stripes[(h ^ (h >>> 16)) & (stripes.length - 1)];
    }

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

    long remaining(UUID id, String key, Limit limit, long now) {
        var stripe = stripe(id);
        synchronized (stripe) {
            var items = stripe.players.get(id);
            if (items == null) return 0;
            var bucket = items.get(key);
            if (bucket == null || !bucket.limit.equals(limit) || bucket.prune(now)) return 0;
            return bucket.ends.size() < limit.uses() ? 0 : bucket.ends.getFirst() - now;
        }
    }

    long charge(UUID id, String key, Limit limit, long now) {
        var stripe = stripe(id);
        synchronized (stripe) {
            var items = stripe.players.computeIfAbsent(id, ignored -> new HashMap<>());
            var bucket = items.compute(key, (k, old) ->
                old != null && old.limit.equals(limit) ? old : new Bucket(limit));
            bucket.prune(now);
            if (bucket.ends.size() < limit.uses()) bucket.ends.addLast(now + limit.seconds() * 1000L);
            return bucket.ends.size() < limit.uses() ? 0 : bucket.ends.getFirst() - now;
        }
    }

    void sweep(long now) {
        for (var stripe : stripes) synchronized (stripe) {
            stripe.players.values().removeIf(items -> {
                items.values().removeIf(b -> b.prune(now));
                return items.isEmpty();
            });
        }
    }

    int size() {
        int count = 0;
        for (var stripe : stripes) synchronized (stripe) { count += stripe.players.size(); }
        return count;
    }
    void clear() {
        for (var stripe : stripes) synchronized (stripe) { stripe.players.clear(); }
    }
}
