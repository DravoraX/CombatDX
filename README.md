# Combat DX

**JavoraX**  ·  Java Edition  ·  Bukkit API 1.21.11–26.3

Tag both players after a damaging PvP hit. Keep the countdown above the hotbar, in a boss bar or in chat. Protect WorldGuard safe zones with personal walls and give each item its own recharge time and use limit.

[Download 1.1.0](https://github.com/DravoraX/CombatDX/releases/latest) · [Performance and verification](VERIFICATION.md) · [Default settings](src/main/resources/config.yml)

## Folia installation for pre-transfer protection

Folia can [skip the Bukkit teleport event](https://github.com/PaperMC/Folia/issues/490). Install both parts on Folia to check the destination before a transfer starts. The second JAR is a Java startup agent for the server owner. Paper, Spigot and CraftBukkit need only the regular plugin.

1. Stop the server. Replace the old plugin with `plugins/CombatDX-1.1.0.jar`. Keep your configuration.
2. Place `CombatDX-FoliaGuard-1.1.0.jar` **beside the Folia server JAR**, outside the plugins folder. Use Java 25.
3. Add the following JVM argument before `-jar`, preserving the rest of your launch options. Substitute your server filename.

```sh
java -javaagent:CombatDX-FoliaGuard-1.1.0.jar -jar folia.jar --nogui
```

4. Verify both **FoliaGuard ACTIVE** and **WorldGuard connected** in the console. Enable border enforcement in the editor. Test with an account without `combatdx.bypass.border`.

The agent inserts checks into two Folia methods in memory at startup. It does not modify the server JAR on disk. Use a matching agent and plugin version. A full restart is required to add, replace or remove the agent. Remove its JVM option before deleting the agent file. Without the agent, the plugin keeps the regular events and a one-tick recovery check. Eventless teleports may briefly enter a safe zone in that mode.

With the agent active, a tagged player can still teleport to a permitted location. Portals whose exits are resolved later and passenger transfers are blocked during combat. An unavailable destination region manager also blocks transfers for tagged players. If WorldGuard itself is absent, the entire border feature is unavailable.

## First start

1. Use the Java version required by your server. The plugin targets Java 21 bytecode. Use Java 25 for the 26.x servers.
2. Put the CombatDX JAR in `plugins/`. For borders, install matching Bukkit builds of WorldEdit and WorldGuard. On Folia both dependencies must support your server version.
3. Restart. Look for **WorldGuard connected** in the Combat DX banner. Without WorldGuard, tags and cooldowns still run, and entry protection is unavailable.
4. Mark an existing WorldGuard region with `/rg flag spawn pvp deny`. Replace `spawn` with your region ID. Do this for each safe zone.
5. Open **/cdx admin**. Changes save automatically. Use **/cdx reload** after editing the YAML yourself.

### The admin menu

| Section | What you can change |
| --- | --- |
| Combat timer | Duration, display mode, chat interval and a preview of the timer text |
| Safe zones | Entry checks, wall visibility, radius, height and material. Choose a swatch or hold a solid block and click the current material. |
| Item cooldowns | Scope, item, uses, seconds and event type. Hold an item and select **Add held item**. Shift-right-click the TNT to remove a rule. |

Left-click a number to increase it, right-click to decrease it. Hold Shift to change by five. Timer changes apply to new tags and refreshes. The action bar is the line above the hotbar. The boss bar is at the top of the screen.

### Commands and permissions

| Command | Access | Purpose |
| --- | --- | --- |
| `/cdx status` | Everyone | Check your remaining combat time |
| `/cdx admin` | `combatdx.admin` | Open the editor |
| `/cdx reload` | `combatdx.admin` | Validate and load config.yml |
| `/cdx add ENDER_PEARL 15 2` | `combatdx.admin` | Allow two throws per rolling 15 seconds |
| `/cdx add DIAMOND_SWORD 4 1 HIT` | `combatdx.admin` | Add or replace an explicit weapon rule |
| `/cdx remove MACE` | `combatdx.admin` | Delete a rule |

`/combatdx` and `/cdx` are interchangeable. Admin access defaults to operators. The optional permissions `combatdx.bypass.border` and `combatdx.bypass.cooldowns` default to false, including for operators. Check wildcard permissions when testing.

## How fights work

* The default tag lasts 20 seconds. Uncancelled positive damage between different players refreshes both timers, including player-fired projectiles. Death clears the victim's tag. A quick reconnect restores the remaining time. There is no logout kill, item loss or command blacklist.
* Border checks use WorldGuard's effective **pvp deny** at the player's feet, including region priorities and group rules. A higher-priority PvP arena can sit inside a protected spawn. Other flags, region names and unrelated land-claim plugins do not define safe zones.
* Moving into a protected block or teleporting to a protected destination while tagged is denied. A player already inside can walk out. Tagged players with active border protection cannot ride vehicles.
* Glass appears near the boundary at the player's elevation. Only that player receives fake blocks, only over air. No blocks are placed in the world. Invisible mode keeps server-side entry checks. The preview samples nearby columns, so horizontal floors and ceilings rely on the movement check.
* Timers and cooldowns are in memory and expire by elapsed time. A server restart resets them. Item rules apply everywhere by default. Enable **Combat only** to limit them to fights, including the opening weapon hit.

## Item rules

Every use returns individually. For example, two uses at 0s and 4s with a 10s duration become available at 10s and 14s. Each material is tracked separately per player, across both hands and inventory slots. Vanilla restrictions still apply.

```yaml
cooldowns:
  combat-only: false
  items:
    ENDER_PEARL: {seconds: 15, uses: 2, trigger: AUTO}
    MACE: {seconds: 5, uses: 1, trigger: HIT}
```

**AUTO** covers common projectiles, bows, tridents, melee weapons, foods, drinks and blocks. Other items default to right-click. Pick a trigger explicitly for custom setups.

| Trigger | Counts |
| --- | --- |
| HIT | Successful direct main-hand melee damage to a living target |
| LAUNCH | Supported projectile launch, bow shot or trident Riptide use |
| CONSUME | Completed eating or drinking |
| PLACE | Successful block placement |
| INTERACT | Permitted right-click attempt, including air. Use for items without a dedicated completion event. |

Seconds range from 1 to 86,400 and uses from 1 to 64. Item names follow Bukkit material names. Separate spear tiers have independent defaults. A trident's melee, throw and Riptide uses share the AUTO limit. Riptide is gated at right-click because Bukkit's activation event cannot be cancelled.

Edit `messages` for colors and translations. Use `&` formatting codes, `{time}` for seconds and `{item}` for the held item in cooldown feedback. Blank messages silence the corresponding text.

## Build

Use JDK 25 and the included Gradle wrapper. Run `./gradlew clean build` on macOS or Linux, or `.\gradlew.bat clean build` on Windows. Both JARs are in `build/libs/`. Run `./gradlew stressTest` for the standalone contention and retention workload. Compile against another API with `./gradlew compileJava -PapiVersion=26.3`. The plugin uses the oldest API. Integration tests use MockBukkit's 1.21.11 environment.

Copyright © 2026 JavoraX. [License](LICENSE).
