package com.javorax.combatdx;

import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/** Synthetic contention and retention experiment. No server, network or real players. */
public final class Stress {
    static final int WORKERS = 4, IDS = 5000, PASSES = 20;
    static final Limit LIMIT = new Limit(8, 2, Limit.Trigger.AUTO);
    static final String[] ITEMS = {"MACE", "ENDER_PEARL", "GOLDEN_APPLE"};
    static final Windows windows = new Windows();

    public static void main(String[] args) throws Exception {
        var pool = Executors.newFixedThreadPool(WORKERS + 1);
        try {
            System.out.printf("workers=%d idsPerRound=%d passes=%d maxHeap=%d%n",
                WORKERS, WORKERS * IDS, PASSES, Runtime.getRuntime().maxMemory());
            for (int round = 0; round < 16; round++) cycle(pool, round);
            wallTrial();
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    static void cycle(ExecutorService pool, int round) throws Exception {
        long now = 100_000L * round;
        var jobs = new ArrayList<Future<?>>();
        var gate = new CountDownLatch(1);
        var checks = new LongAdder();
        var samples = new long[WORKERS][IDS * PASSES / 100];
        for (int worker = 0; worker < WORKERS; worker++) {
            int w = worker;
            jobs.add(pool.submit(() -> {
                gate.await();
                UUID[] ids = new UUID[IDS];
                var random = new SplittableRandom(round * 100L + w);
                for (int n = 0; n < IDS; n++) ids[n] = new UUID(random.nextLong(), random.nextLong());
                for (int pass = 0; pass < PASSES; pass++) {
                    long time = now + pass * 100;
                    for (int i = 0; i < IDS; i++) {
                        long start = i % 100 == 0 ? System.nanoTime() : 0;
                        for (String key : ITEMS) {
                            long delay = windows.remaining(ids[i], key, LIMIT, time);
                            if (pass < 2) {
                                if (delay != 0) throw new AssertionError("Premature lockout");
                                windows.charge(ids[i], key, LIMIT, time);
                            } else if (delay != 8000 - pass * 100) throw new AssertionError("Lost use");
                        }
                        if (start != 0) samples[w][(pass * IDS + i) / 100] = System.nanoTime() - start;
                    }
                }
                checks.add((long) IDS * PASSES * ITEMS.length);
                return null;
            }));
        }
        jobs.add(pool.submit(() -> {
            gate.await();
            for (int i = 0; i < 5; i++) {
                Thread.sleep(10);
                windows.sweep(now);
            }
            return null;
        }));
        long start = System.nanoTime();
        gate.countDown();
        for (var job : jobs) job.get(45, TimeUnit.SECONDS);
        long elapsed = System.nanoTime() - start;
        if (windows.size() != IDS * WORKERS) throw new AssertionError("Missing IDs");
        windows.sweep(now + 8100);
        if (windows.size() != 0) throw new AssertionError("Retained IDs");
        long[] sorted = Arrays.stream(samples).flatMapToLong(Arrays::stream).sorted().toArray();
        System.gc();
        Thread.sleep(80);
        long bytes = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        System.out.printf(Locale.ROOT,
            "round=%d checks=%d checksPerSecond=%.0f p99BatchUs=%.2f retainedIds=%d heapBytes=%d%n",
            round, checks.sum(), checks.sum() * 1e9 / elapsed, sorted[sorted.length * 99 / 100] / 1000.0,
            windows.size(), bytes);
    }

    static void wallTrial() {
        long[] calls = {0};
        Zones.Area zone = (x,y,z) -> { calls[0]++; return x >= 6; };
        var cache = new Preview();
        for (int n = 0; n < 10000; n++) {
            var at = new Geometry.Cell(3, 70, (n % 5) - 2);
            var wall = Geometry.wall(cache.frame(zone, at, n * 250L), at.x(), at.y(), at.z(), 5, 5);
            cache.release();
            if (wall.size() != 55) throw new AssertionError("Boundary mismatch");
        }
        long cached = calls[0];
        calls[0] = 0;
        for (int n = 0; n < 10000; n++) Geometry.wall(zone, 3, 70, (n % 5) - 2, 5, 5);
        System.out.printf("wallFrames=10000 cachedQueries=%d uncachedQueries=%d%n", cached, calls[0]);
    }
}
