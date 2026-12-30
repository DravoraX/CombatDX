package com.javorax.combatdx;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.server.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static com.javorax.combatdx.Text.BRAND;

public class CombatDX extends JavaPlugin implements Listener {
    volatile Settings settings;
    volatile Zones zones;
    Threads threads;
    Combat combat;
    FoliaPolicy policy;
    Cooldowns cooldowns;
    CombatCommands commandRules;
    Menu menu;
    private ScheduledExecutorService cleaner;
    private Path file;

    static long now() { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()); }

    @Override public void onEnable() {
        saveDefaultConfig();
        file = getDataFolder().toPath().resolve("config.yml");
        configure(null);
        threads = new Threads(this);
        combat = new Combat(this);
        cooldowns = new Cooldowns(this, combat);
        commandRules = new CombatCommands(this);
        menu = new Menu(this);
        var manager = Bukkit.getPluginManager();
        if (manager.isPluginEnabled("WorldGuard")) zones = new WorldGuardZones();
        if (threads.folia()) {
            try {
                policy = new FoliaPolicy(this);
                getLogger().info("FoliaGuard ACTIVE - pre-transfer destination checks enabled.");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                getLogger().warning("FoliaGuard INACTIVE - event and recovery mode only. "
                    + "For pre-transfer checks use the matching -javaagent on Java 25. " + error);
            }
        }
        for (Listener listener : List.of(this, cooldowns, combat, commandRules, menu)) manager.registerEvents(listener, this);
        cooldowns.registerLunge();
        cleaner = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "CombatDX-expiry");
            thread.setDaemon(true);
            return thread;
        });
        cleaner.scheduleWithFixedDelay(() -> {
            long time = now();
            cooldowns.windows.sweep(time);
            combat.sweep(time);
        }, 30, 30, TimeUnit.SECONDS);
        var console = Bukkit.getConsoleSender();
        console.sendMessage("§8┏━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        console.sendMessage("§8┃  §c§l⚔  ᴄᴏᴍʙᴀᴛ §f§lᴅx  §8/  §7v" + getDescription().getVersion() + "  §8·  §fJavoraX");
        console.sendMessage("§8┃  §a● §f" + Bukkit.getName() + "  §8·  §f" + settings.seconds() + "s  §8·  §f" +
                settings.limits().size() + " item rules");
        console.sendMessage("§8┃  " + (zones != null ? "§a● §fWorldGuard connected" : "§e○ §7WorldGuard offline") +
                "  §8·  §c/cdx admin");
        console.sendMessage("§8┗━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        if (zones == null && settings.border()) getLogger().warning("Borders unavailable. Install compatible WorldEdit and WorldGuard builds.");
    }

    @EventHandler public void enabled(PluginEnableEvent event) {
        if (event.getPlugin().getName().equals("WorldGuard")) zones = new WorldGuardZones();
    }

    @EventHandler public void disabled(PluginDisableEvent event) {
        if (event.getPlugin().getName().equals("WorldGuard")) zones = null;
    }

    @Override public void onDisable() {
        if (policy != null) policy.close();
        if (cleaner != null) cleaner.shutdownNow();
        if (combat != null) combat.close();
        if (cooldowns != null) cooldowns.close();
        zones = null;
    }

    // Admin transactions only. Re-read the file to preserve manual changes and
    // validate the entire candidate before replacing either disk or live data.
    synchronized void configure(Consumer<YamlConfiguration> change) {
        try {
            var candidate = new YamlConfiguration();
            candidate.load(file.toFile());
            if (change != null) change.accept(candidate);
            Settings valid = Settings.read(candidate);
            if (change != null) {
                Path temp = Files.createTempFile(file.getParent(), "cdx-", ".tmp");
                try {
                    Files.writeString(temp, candidate.saveToString());
                    try {
                        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            settings = valid;
        } catch (Exception error) {
            throw new IllegalArgumentException("Configuration rejected. " + error.getMessage(), error);
        }
    }

    void rule(Material m, Limit limit) {
        String path = "cooldowns.items." + m.name();
        configure(c -> {
            if (limit == null) c.set(path, null);
            else {
                c.set(path + ".seconds", limit.seconds());
                c.set(path + ".uses", limit.uses());
                c.set(path + ".trigger", limit.trigger().name());
            }
        });
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String alias, String[] args) {
        boolean admin = sender.hasPermission("combatdx.admin");
        String action = args.length == 0 ? (admin ? "admin" : "status") : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("status")) {
            long time = sender instanceof Player p ? combat.seconds(p) : 0;
            sender.sendMessage(BRAND + (time > 0 ? "§c" + time + "s remaining" : "§aOut of combat"));
            return true;
        }
        if (action.equals("tag")) {
            if (!admin && !sender.hasPermission("combatdx.tag")) {
                sender.sendMessage(BRAND + "§cYou need combatdx.tag.");
                return true;
            }
            int seconds = settings.seconds();
            if (args.length == 3) {
                try { seconds = Integer.parseInt(args[2]); }
                catch (NumberFormatException invalid) { seconds = 0; }
            }
            if (args.length < 2 || args.length > 3 || seconds < 1 || seconds > 3600) {
                sender.sendMessage(BRAND + "§7/cdx tag <player> [seconds] §8· §f1–3600s");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null || (sender instanceof Player viewer && !viewer.canSee(target))) {
                sender.sendMessage(BRAND + "§cNo online player with that name.");
                return true;
            }
            combat.mark(target, now() + seconds * 1000L);
            sender.sendMessage(BRAND + "§f" + target.getName() + " §7is in combat for §c" + combat.seconds(target) + "s§7.");
            return true;
        }
        if (!admin) {
            sender.sendMessage(BRAND + "§cYou need combatdx.admin.");
            return true;
        }
        try {
            switch (action) {
                case "admin" -> {
                    if (sender instanceof Player p) menu.home(p);
                    else sender.sendMessage(BRAND + "Open in game. Console supports tag, reload, add, remove, block, unblock and blocked.");
                }
                case "block", "unblock" -> {
                    if (args.length != 2) throw new IllegalArgumentException("/cdx " + action + " <command>");
                    String name = CombatCommands.label(args[1]);
                    boolean block = action.equals("block");
                    commandRules.change(name, block);
                    sender.sendMessage(BRAND + "§f/" + name + (block ? " §cis blocked during combat." : " §aremoved from the blocklist."));
                }
                case "blocked" -> {
                    var names = settings.blockedCommands();
                    sender.sendMessage(BRAND + (names.isEmpty() ? "§aNo commands blocked." :
                            "§7Blocked during combat §8› §f/" + String.join(", /", names)));
                }
                case "reload" -> {
                    configure(null);
                    sender.sendMessage(BRAND + "§aSettings reloaded.");
                }
                case "add", "remove" -> {
                    boolean add = action.equals("add");
                    if (add ? args.length < 3 || args.length > 5 : args.length != 2)
                        throw new IllegalArgumentException(add ? "/cdx add <item> <seconds> [uses] [trigger]" : "/cdx remove <item>");
                    Material m = Material.matchMaterial(args[1]);
                    if (m == null || m.isAir() || !m.isItem()) throw new IllegalArgumentException("Unknown item.");
                    Limit rule = add ? new Limit(Integer.parseInt(args[2]), args.length >= 4 ? Integer.parseInt(args[3]) : 1,
                        args.length == 5 ? Limit.Trigger.valueOf(args[4].toUpperCase(Locale.ROOT)) : Limit.Trigger.AUTO) : null;
                    rule(m, rule);
                    sender.sendMessage(BRAND + "§a" + Text.small(m.name()) + (add ? " saved." : " removed."));
                }
                default -> sender.sendMessage(BRAND + "§7/cdx <admin|status|tag|reload|add|remove|block|unblock|blocked>");
            }
        } catch (IllegalArgumentException error) {
            sender.sendMessage(BRAND + "§c" + error.getMessage());
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        boolean admin = sender.hasPermission("combatdx.admin");
        List<String> options = List.of();
        boolean tag = admin || sender.hasPermission("combatdx.tag");
        if (args.length == 1) options = admin ? List.of("admin","status","tag","reload","add","remove","block","unblock","blocked")
            : tag ? List.of("status","tag") : List.of("status");
        else if (tag && args.length == 2 && args[0].equalsIgnoreCase("tag"))
            options = Bukkit.getOnlinePlayers().stream()
                .filter(p -> !(sender instanceof Player viewer) || viewer.canSee(p)).map(Player::getName).toList();
        else if (admin && args.length == 2 && args[0].equalsIgnoreCase("block"))
            options = commandRules.choices(settings);
        else if (admin && args.length == 2 && args[0].equalsIgnoreCase("unblock"))
            options = List.copyOf(settings.blockedCommands());
        else if (admin && args.length == 2 && args[0].equalsIgnoreCase("remove"))
            options = settings.limits().keySet().stream().map(Enum::name).toList();
        else if (admin && args[0].equalsIgnoreCase("add")) {
            if (args.length == 2) options = Arrays.stream(Material.values()).filter(m -> !m.name().startsWith("LEGACY_")
                && m.isItem() && !m.isAir()).map(Enum::name).toList();
            if (args.length == 5) options = Arrays.stream(Limit.Trigger.values()).map(Enum::name).toList();
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).limit(80).toList();
    }
}
