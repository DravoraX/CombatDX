# Combat DX

**JavoraX**  ·  Java Edition  ·  Bukkit API 1.21.11–26.3

Tag both players after a damaging PvP hit. Keep the countdown above the hotbar, in a boss bar or in chat. Protect WorldGuard safe zones with personal walls, set item cooldowns and choose which commands are unavailable during combat.

[Download 1.3.0](https://github.com/DravoraX/CombatDX/releases/latest) · [Performance and verification](VERIFICATION.md) · [Default settings](src/main/resources/config.yml)

## Folia installation for pre-transfer protection

Folia can [skip the Bukkit teleport event](https://github.com/PaperMC/Folia/issues/490). Install both parts on Folia to check the destination before a transfer starts. The second JAR is a Java startup agent for the server owner. Paper, Spigot and CraftBukkit need only the regular plugin.

1. Stop the server. Replace the old plugin with `plugins/CombatDX-1.3.0.jar`. Keep your configuration.
2. Place `CombatDX-FoliaGuard-1.3.0.jar` **beside the Folia server JAR**, outside the plugins folder. Use Java 25.
3. Add the following JVM argument before `-jar`, preserving the rest of your launch options. Substitute your server filename.

```sh
java -javaagent:CombatDX-FoliaGuard-1.3.0.jar -jar folia.jar --nogui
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
| Blocked commands | Click the emerald to browse commands, then left-click one to block it. Shift-right-click a red dye to unblock it. |

Left-click a number to increase it, right-click to decrease it. Hold Shift to change by five. Timer changes apply to new tags and refreshes. The action bar is the line above the hotbar. The boss bar is at the top of the screen.

On plain CraftBukkit without the Spigot chat library, action-bar messages fall back to chat. Select **Boss bar** for a visual countdown above the game.

### Commands and permissions

| Command | Access | Purpose |
| --- | --- | --- |
| `/cdx status` | Everyone | Check your remaining combat time |
| `/combatdx tag Total_1` | `combatdx.tag` or `combatdx.admin` | Tag an online player for the configured combat duration |
| `/cdx tag Total_1 45` | `combatdx.tag` or `combatdx.admin` | Tag for 45 seconds. Accepts 1–3,600 seconds |
| `/cdx admin` | `combatdx.admin` | Open the editor |
| `/cdx reload` | `combatdx.admin` | Validate and load config.yml |
| `/cdx block shop` | `combatdx.admin` | Stop tagged players from using /shop |
| `/cdx unblock shop` | `combatdx.admin` | Remove the shop rule |
| `/cdx blocked` | `combatdx.admin` | Show the current list |
| `/cdx add ENDER_PEARL 15 2` | `combatdx.admin` | Allow two throws per rolling 15 seconds |
| `/cdx add DIAMOND_SWORD 4 1 HIT` | `combatdx.admin` | Add or replace an explicit weapon rule |
| `/cdx remove MACE` | `combatdx.admin` | Delete a rule |

`/combatdx` and `/cdx` are interchangeable. Use the full online name or tab completion. The console can also tag players. A tag activates the normal timer, safe-zone rules and combat-only cooldowns. A shorter tag preserves the existing deadline.

Admin and tag access default to operators. Give staff just `combatdx.tag` to allow tagging without configuration access. The optional permissions `combatdx.bypass.commands`, `combatdx.bypass.border` and `combatdx.bypass.cooldowns` default to false, including for operators. Check wildcard permissions when testing.

## Block commands during combat

**Shop is blocked by default**, including on upgrades where `blocked-commands` is absent. Run `/cdx unblock shop` to remove it. Add any command with `/cdx block <name>` or use **/cdx admin → Blocked commands**. Both methods work immediately and save to disk. The console can edit the list even if you block Combat DX itself.

To edit `plugins/CombatDX/config.yml` directly, use a top-level list and run `/cdx reload` afterwards.

```yaml
blocked-commands:
  - shop
  - home
  - spawn
```

* Use one command name per entry, with or without the initial slash. Set `blocked-commands: []` to allow all commands.
* The rule for `shop` covers `/SHOP`, `/shop buy` and `/myplugin:shop`. Players can still use `/shopkeeper` and mention `/shop` in chat. All arguments of a blocked command are covered.
* Block the primary name to include aliases that Bukkit resolves to the same command. Add independent shortcuts or commands that open the same menu separately. Combat DX checks player command events. Server-side dispatches, proxy commands and GUI actions outside those events are outside its scope.
* Edit `messages.command-blocked` to change the warning. Use `{command}` for the typed command name and `{time}` for remaining seconds. An empty string silences the warning.

## How fights work

* The default tag lasts 20 seconds. Uncancelled positive damage between different players refreshes both timers, including player-fired projectiles. Death clears the victim's tag. A quick reconnect restores the remaining time. There is no logout kill or item loss.
* Border checks use WorldGuard's effective **pvp deny** at the player's feet, including region priorities and group rules. A higher-priority PvP arena can sit inside a protected spawn. Other flags, region names and unrelated land-claim plugins do not define safe zones.
* Moving into a protected block or teleporting to a protected destination while tagged is denied. A player already inside can walk out. Tagged players with active border protection cannot ride vehicles.
* Glass appears near the boundary at the player's elevation. Only that player receives fake blocks, only over air. No blocks are placed in the world. Invisible mode keeps server-side entry checks. The preview samples nearby columns, so horizontal floors and ceilings rely on the movement check.
* Timers and cooldowns are in memory and expire by elapsed time. A server restart resets them. Item rules apply everywhere by default. Enable **Combat only** to limit them to fights, including the opening weapon hit.

## Item rules

Every use returns individually. For example, two uses at 0s and 4s with a 10s duration become available at 10s and 14s. Each material is tracked separately per player, across both hands and inventory slots. Vanilla restrictions still apply.

Spending the last available use shows the vanilla gray cooldown sweep over the item icon along with the configured wait message. The sweep ends when the first use returns. A longer vanilla or third-party timer can keep the item locked. Vanilla cooldowns apply to the whole material, so an exhausted weapon can also lose its right-click action temporarily.

Use **AUTO** for spears and tridents. These commands restore the default rules for a diamond spear and trident on an existing server.

```text
/cdx add DIAMOND_SPEAR 3 1 AUTO
/cdx add TRIDENT 4 1 AUTO
```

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
| HIT | Direct main-hand melee damage to a living target. Spear rules also count Lunge |
| LAUNCH | Supported projectile launch, bow shot, trident Riptide or spear Lunge |
| CONSUME | Completed eating or drinking |
| PLACE | Successful block placement |
| INTERACT | Permitted right-click attempt, including air. Use for items without a dedicated completion event. |

Seconds range from 1 to 86,400 and uses from 1 to 64. Item names follow Bukkit material names. Each spear tier has its own limit. A Lunge counts even when it misses. A stab and its Lunge share one use. Trident melee, throwing and Riptide share the AUTO limit. Combat DX checks both hands before charging and checks Riptide on release on servers that support cancellation.

On builds with Paper's `EntityLungeEvent`, Combat DX can cancel Lunge before the enchantment runs. Other builds use the vanilla exhaustion and impulse sequence. The sound can still play, and custom datapacks that change the impulse may affect movement. Creative players skip exhaustion. Creative Lunge detection on those older APIs depends on a matching velocity event, which plain CraftBukkit and Spigot 26.3 can skip. Use Paper or Folia with the dedicated event for Creative PvP.

Edit `messages` for colors and translations. Use `&` formatting codes, `{time}` for seconds and `{item}` for the held item in cooldown feedback. Blank messages silence the corresponding text.

## Build

Use JDK 25 and the included Gradle wrapper. Run `./gradlew clean build` on macOS or Linux, or `.\gradlew.bat clean build` on Windows. Both JARs are in `build/libs/`. Run `./gradlew stressTest` for the standalone contention and retention workload. Compile against another API with `./gradlew compileJava -PapiVersion=26.3`. The plugin uses the oldest API. Integration tests use MockBukkit's 1.21.11 environment.

Copyright © 2026 JavoraX. [License](LICENSE).
