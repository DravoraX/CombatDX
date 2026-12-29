# Combat DX 1.1.0 verification

## What to install

Folia server owners should use the **Folia kit**, Java 25 and the startup option in the [installation guide](README.md). Keep the agent outside the plugins directory. The standard plugin supports existing configurations.

## What changed

Folia can omit `PlayerTeleportEvent` for asynchronous transfers. See [PaperMC/Folia #490](https://github.com/PaperMC/Folia/issues/490). The 1.0.0 fallback detected a player after arrival. The optional startup agent checks the server's resolved destination before transfer. The direct transition overload resolves relative coordinates before calling the guarded absolute-coordinate method. The other check is at the portal eligibility method, before detachment. Returning false uses Folia's normal declined-transfer path.

* The agent transforms only the initial definition of `net.minecraft.world.entity.Entity`. It matches two method names and descriptors. The callback is empty until Combat DX registers and is cleared on plugin disable. There is no runtime attachment, disk patch, network download or third-party runtime dependency.
* A tagged player is checked on the source entity's owning thread. WorldGuard resolves effective PvP denial in the destination world. This does not load destination chunks. Missing destination managers, unresolved portal exits and passenger transfers are denied while protected. The bypass permission and border toggle still apply.
* The standard plugin keeps event checks and recovery. With no agent on Folia, checks run once per tick. A skipped event can still allow temporary entry. A missing WorldGuard installation disables borders. Check both startup messages.
* A cover-all guarantee would require control over every server implementation and plugin. Direct position writes outside these transfer methods, a permission bypass, changed protection after scheduling or a future server revision can change behavior. Test after server upgrades. Use a staging server before production.
* Each cooldown operation locks one of 64 independent groups instead of a global map. Expiry processes one group at a time. A per-player 32×32 cache reuses visual samples for at most 950 ms between nearby frames. The cache never authorizes a move or teleport.

## Compatibility checks

All 28 unit and MockBukkit tests passed. The regular plugin compiled against Spigot APIs 1.21.11, 26.1, 26.1.1, 26.1.2, 26.2 and 26.3. This API matrix does not validate internal server methods. FoliaGuard was exercised on Folia 1.21.11 build 14 and Folia 26.3 build 31. The intermediate releases have no runtime results for this agent.

Folia 26.3 used WorldEdit 7.4.6 and WorldGuard 7.0.22. The two 1.21.11 clients connected through ViaVersion and ViaBackwards 5.13.2. The earlier Folia version used native clients and WorldGuard 7.0.17. Visual checks used client packet and block data.

On both Folia versions, the client received zero inside position packets during direct, namespaced, relative, nested and console requests plus a pearl throw. A permitted teleport to x=3.5 succeeded while tagged. The player remained in the Overworld while standing in a Nether portal during combat, then reached x=8.5 inside the cuboid after expiry. The command issuer could still see vanilla success text, so the checks used actual positions.

## Live test design

An isolated localhost Folia 1.21.11 build 14 server ran on Java 25 with three JVM-visible processors, a 1,280 MiB heap cap, WorldEdit 7.4.6 and WorldGuard 7.0.17. A cuboid with PvP denied began at x=6. The preview used radius 5, height 5 and a 20-second combat tag. Clients were held in the same region to concentrate load.

Three waves each used 16 connected protocol clients with fresh identities. A separate local test plugin dispatched synthetic PvP damage and apple consumption events and called the actual player teleport API. Every other tick it requested a protected destination, and every sixth tick it requested a permitted move near the wall. Each measurement lasted roughly 42 seconds. The controller disconnected everyone, waited through expiry and compared live object histograms between waves. Neither the test plugin nor its control command is included in the release.

Tick intervals are elapsed time between consecutive one-tick callbacks on one player's entity scheduler. They include scheduling jitter and pauses and do not measure CPU time per tick. Transfer latency is the elapsed time from the denied API request until future completion. Measurements use wall time on a shared Windows workstation.

## Live results

All 19,584 attempts to transfer a tagged player into the protected cuboid returned false. All 6,592 permitted moves completed. No client position packet or sampled server position entered the cuboid while protected. The workload included 4,000 synthetic damage events and 9,936 consumption attempts.

| Wave | Denied | Permitted | Transfer p99 | Tick median | Tick p99 | Longest tick interval |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 6,272 | 2,112 | 0.313 ms | 47.815 ms | 72.882 ms | 765.280 ms |
| 2 | 6,656 | 2,240 | 0.179 ms | 50.006 ms | 51.949 ms | 66.892 ms |
| 3 | 6,656 | 2,240 | 0.182 ms | 50.005 ms | 61.083 ms | 97.536 ms |

The server emitted one watchdog warning during the initial logins, before the timed workload. The region went unresponsive for 5.15 seconds while the sampled thread was loading classes. The first measured wave also had a 765 ms interval. Available physical memory was low during the run. The data does not isolate the cause of those pauses. These are results for this host and workload, not a throughput guarantee.

## Retention and contention

The empty server had 226.81 MiB of live objects before the first login. Each logout snapshot contained 16 cooldown buckets, which are intentionally kept across short reconnects. Every post-expiry snapshot contained zero Combat DX tags, walls, preview objects, geometry cells and cooldown buckets.

| Wave | Live objects after logout | Live objects after expiry | Remaining plugin-class instances after expiry |
| --- | ---: | ---: | ---: |
| 1 | 255.87 MiB | 246.76 MiB | 99 |
| 2 | 256.34 MiB | 247.17 MiB | 99 |
| 3 | 256.78 MiB | 247.56 MiB | 99 |

These totals sum the live object sizes in the whole server JVM. The last column counts objects whose class name begins with the plugin package. It excludes arrays and JDK collection storage. The 0.80 MiB total JVM increase between the first and third expiry samples cannot be attributed to a specific plugin from a histogram. The observed player-state counts recovered on every wave. This short run cannot rule out a slower leak.

The separate [synthetic workload](src/stress/java/com/javorax/combatdx/Stress.java) used four workers, concurrent sweeps, 16 rounds of 20,000 fresh IDs and three materials per ID. It made 19.2 million checks and 1.92 million charges under a 128 MiB cap. Every round ended with zero IDs. After warm-up the post-GC heap ranged from 1,999,608 to 1,999,640 bytes. This exercises the cooldown data structure independently of Minecraft.

A deterministic moving-wall workload compared 10,000 visual frames against the same synthetic boundary. It made 979,500 flag queries with caching and 2,130,000 without it, a 54% reduction for that path. The live movement and transfer gates do not use those cached decisions.

## Reproduction

1. Run `./gradlew clean build` with JDK 25. The tests use MockBukkit and deterministic unit cases. Run `./gradlew stressTest` separately to exercise concurrency and bounded retention under a 128 MiB heap cap.
2. For gameplay testing, set the region to x=6–15, y=60–85, z=−8–8. Place two players outside. Check that combat activates, then attempt direct, namespaced, relative, nested and console teleports into the region. Throw a pearl at a solid block inside it. Record client position packets during the attempts. A rejected transfer should send no inside position. Confirm that an outside destination still works and that the player can enter after expiry.
3. For a load trial, use the workload above on a dedicated test instance with no production data. Collect live objects using `jcmd <pid> GC.class_histogram` at baseline, after disconnect and again after 53 seconds. The command can induce a pause. Keep it outside the timing window. Inspect Combat DX tag, wall, cell, preview and cooldown bucket counts separately from the entire server.
4. Run longer tests for production capacity planning. No long-duration heap profile, multi-machine simulation or exhaustive third-party plugin matrix was performed. Previous compatibility checks are documented in the [1.0.0 audit](AUDIT.md).
