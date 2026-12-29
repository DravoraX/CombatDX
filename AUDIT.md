# Combat DX 1.0.0 verification

## Evidence

The release build targets Java 21 bytecode and uses the 1.21.11 Spigot API. Builds and Minecraft launches used JDK 25. The plugin's only runtime integrations are supplied by the server and optional WorldGuard installation.

| Check | Result |
| --- | --- |
| Gradle, JUnit and MockBukkit | 24 passed, 0 skipped, 0 failed |
| Spigot API compilation | Passed on 1.21.11, 26.1, 26.1.1, 26.1.2, 26.2 and 26.3 |
| Paper 1.21.11 #133 | Boot, WorldGuard hook, commands, reload, shutdown and two-client gameplay |
| Folia 1.21.11 #14 | Boot, WorldGuard hook, commands, reload, shutdown and two-client gameplay |
| Paper 26.3 #278 | Boot, WorldGuard hook, commands, reload, shutdown and two-client gameplay |
| Folia 26.3 #31 | Boot, WorldGuard hook, commands, reload, shutdown and two-client gameplay |
| Spigot 26.3 | Local BuildTools build, startup, WorldGuard hook, status, reload and shutdown |
| CraftBukkit 26.3 | Local BuildTools build, startup, WorldGuard hook, status, reload and shutdown |

WorldEdit 7.4.6 was paired with WorldGuard 7.0.17 for 1.21.11 and 7.0.22 for 26.3. Use a dependency pair that supports the specific server. Run the tests with `./gradlew clean build`. The XML results are under `build/test-results/test`.

The 1.21.11 tests used native protocol clients. The 26.3 servers first passed startup checks with just WorldEdit, WorldGuard and Combat DX. Gameplay on those servers used 1.21.11 clients through ViaVersion and ViaBackwards 5.13.2. No adapter is required by Combat DX. The final JAR was rebuilt offline with the same SHA-256 digest as the tested copy.

## Findings and fixes

* A three-client Paper 1.21.11 run confirmed that the two combatants saw red glass while the untagged player saw air at the same coordinates. With the visual wall disabled and the protected region starting at x=6, the tagged player stopped at x=5.97. The untagged player walked to x=9.54. The server rejected an unauthorized menu command and a repeated mace hit during cooldown.

* A live Folia teleport initially crossed a PvP-denied boundary. [Folia issue 490](https://github.com/PaperMC/Folia/issues/490) describes missing teleport events. Combat DX now checks positions on the player's scheduler every two ticks and asynchronously returns the player to the last known outside position when needed. The same two-player test returned the attacker from x=8.5 to x=2.5. An eventless teleport can briefly cross the line before correction. A valid previous outside position is required.
* The client showed the teleport command's normal success message even when entry was rejected. The test used the player's resulting position to verify enforcement.
* Both participants saw a 20-second countdown, and the client reported red glass at the protected boundary. After expiry the client reported air. Two rapid throws with four pearls left three pearls. The admin GUI opened and navigated into the timer editor, and the command path added and removed a temporary item rule.
* A separate Folia test changed to a four-second tag and lime glass. Both clients received boss bar updates and removals, then a chat countdown. The UTF-8 server log preserved the startup banner. Terminals with limited character sets can display replacement characters.

## Review scope

Spigot and CraftBukkit were tested with console commands. The intermediate 26.1.x and 26.2 versions were checked by API compilation only. No production-scale load test, extended heap profile or exhaustive combination of server plugins was performed.

The review included a JDK bytecode dependency scan with `jdeps` and a review of the production source. Regression tests exercise cancelled pearl launches, projectile attribution, self-damage and separate permission bypasses.

* Inspected source, permissions, plugin descriptor and JAR entries. The plugin contains its own classes, settings, descriptor, manifest and license. No bundled server, updater, analytics, remote license check, native code, shell execution, network client, hidden operator grant or player-specific bypass was found. Reflection is restricted to public scheduler, region-ownership and teleport methods for Folia.
* Commands, inventory click handling and delayed GUI changes check the admin permission. GUI identity uses an inventory holder. Invalid settings leave the running configuration intact. Admin changes use a validated temporary file and replacement in the plugin's data folder. Administrative disk writes run synchronously, outside the movement and damage paths.
* Combat updates run only for active tags. No global player sweep reads Bukkit entities. The expiry worker touches UUIDs, item identifiers and deadlines only. Wall queries skip unchanged positions between refreshes, check nearby regions, and avoid fetching blocks from unloaded or unowned chunks. Wall radius and height are bounded. Dense overlapping regions and many moving fighters can still cost CPU, so reduce the radius or disable the visual wall if needed.
* The concurrent cleanup test created 20,000 synthetic player IDs with two charges each, verified their deadlines and checked that all buckets were released. This tests expiry logic. It is neither a multiplayer throughput benchmark nor a long-running heap profile.
* Tests cover timed limits, material selection, both hands, cancelled hits, zero damage, tag refresh, reconnect, configuration validation, admin access, GUI construction, teleport denial, geometric edges, vertical movement and thin boundaries. Geometry tests use synthetic areas. Live tests used a WorldGuard cuboid.

## Server-owner acceptance checks

1. On a staging server, set an existing spawn to `pvp deny` and a higher-priority arena inside it to `pvp allow`. Use ordinary player accounts without wildcard permissions.
2. Confirm a spectator outside combat sees the real world. Exchange melee and ranged hits in the arena. Check timer refresh, knockback, walking, teleport and pearl destinations. Check death, reconnect, expiry and boundary restoration.
3. Try `/cdx add ENDER_PEARL 15 2`. Throw twice at different times, allowing any vanilla cooldown to pass. Confirm the third attempt is blocked and the two charges recover separately. Repeat with your actual items and any custom item plugins.
4. Exercise the wall and HUD at peak expected player counts with your actual region layout and profiling tools. Check logs for errors, memory growth and plugin conflicts.

## Design references

The per-player wall follows the behavior described in [DeluxeCombat's border guide](https://deluxecombat.com/wiki/faq). Combat DX protects entry into regions where WorldGuard resolves PvP to deny. See [WorldGuard flag priorities](https://worldguard.enginehub.org/en/latest/regions/priorities/), [region query threading](https://worldguard.enginehub.org/en/latest/developer/regions/) and [Paper's Folia scheduler guide](https://docs.papermc.io/paper/dev/folia-support/).
