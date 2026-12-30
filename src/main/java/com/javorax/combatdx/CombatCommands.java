package com.javorax.combatdx;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import java.util.*;
import java.util.regex.Pattern;

final class CombatCommands implements Listener {
    private static final String PATH = "blocked-commands";
    private static final Pattern LABEL = Pattern.compile("[\\p{L}\\p{N}_.+?-]+");
    private final CombatDX plugin;
    private final CommandMap commands;

    CombatCommands(CombatDX plugin) {
        this.plugin = plugin;
        commands = commandMap();
    }

    // Paper and CraftServer expose this accessor, but the oldest Bukkit
    // Server interface only provides getPluginCommand. Resolve it once.
    private static CommandMap commandMap() {
        var server = Bukkit.getServer();
        try {
            return (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
        } catch (ReflectiveOperationException | ClassCastException | SecurityException unavailable) {
            return null;
        }
    }

    static String label(String input) {
        String name = input.strip();
        if (name.startsWith("/")) name = name.substring(1);
        if (!LABEL.matcher(name).matches())
            throw new IllegalArgumentException("Enter one command name, like /shop, without arguments or a namespace.");
        return name.toLowerCase(Locale.ROOT);
    }

    static Set<String> read(ConfigurationSection config) {
        if (!config.contains(PATH)) return Set.of("shop");
        List<?> values = config.getList(PATH);
        if (values == null) throw new IllegalArgumentException(PATH + " must be a list of command names.");
        var names = new TreeSet<String>();
        for (Object value : values) {
            if (!(value instanceof String name))
                throw new IllegalArgumentException(PATH + " entries must be text.");
            names.add(label(name));
        }
        return Collections.unmodifiableSet(names);
    }

    // Re-read under the configuration lock so simultaneous edits on different
    // Folia regions and manual changes to the file are preserved.
    void change(String name, boolean block) {
        String key = label(name);
        plugin.configure(config -> {
            var names = new TreeSet<>(read(config));
            if (block) names.add(key);
            else names.remove(key);
            config.set(PATH, new ArrayList<>(names));
        });
    }

    // Only enumerate registered commands on an admin's request.
    List<String> choices(Settings settings) {
        var names = new TreeSet<String>();
        if (commands instanceof SimpleCommandMap map) {
            for (Command cmd : map.getCommands()) names.add(cmd.getName().toLowerCase(Locale.ROOT));
        } else {
            for (var installed : Bukkit.getPluginManager().getPlugins()) {
                var declared = installed.getDescription().getCommands();
                if (declared != null) declared.keySet().forEach(n -> names.add(n.toLowerCase(Locale.ROOT)));
            }
        }
        names.addAll(List.of("shop", "home", "spawn", "warp", "tpa", "tpaccept", "back", "sell", "ah"));
        names.removeIf(n -> !LABEL.matcher(n).matches() || settings.blockedCommands().contains(n));
        return List.copyOf(names);
    }

    private static String root(String label) {
        int start = label.lastIndexOf(':') + 1;
        while (start < label.length() && label.charAt(start) == '/') start++;
        return label.substring(start);
    }

    String match(String message, Set<String> names) {
        int start = 0;
        while (start < message.length() && (message.charAt(start) == '/' ||
                Character.isWhitespace(message.charAt(start)))) start++;
        int end = start;
        while (end < message.length() && !Character.isWhitespace(message.charAt(end))) end++;
        if (end == start) return null;
        String typed = message.substring(start, end).toLowerCase(Locale.ROOT);
        String key = root(typed);
        if (names.contains(key)) return key;
        Command command = commands == null ? Bukkit.getPluginCommand(typed) : commands.getCommand(typed);
        if (command != null && names.contains(root(command.getName().toLowerCase(Locale.ROOT)))) return key;
        return null;
    }

    // Stop ordinary preprocess listeners early. Recheck commands rewritten by
    // other plugins before dispatch. Respect existing cancellations at both stages.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void before(PlayerCommandPreprocessEvent event) { check(event); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void after(PlayerCommandPreprocessEvent event) { check(event); }

    private void check(PlayerCommandPreprocessEvent event) {
        Settings s = plugin.settings;
        if (s.blockedCommands().isEmpty()) return;
        var p = event.getPlayer();
        long seconds = plugin.combat.seconds(p);
        if (seconds <= 0) return;
        String command = match(event.getMessage(), s.blockedCommands());
        if (command == null || p.hasPermission("combatdx.bypass.commands")) return;
        event.setCancelled(true);
        if (!s.commandBlocked().isEmpty())
            plugin.combat.notice(p, Text.msg(s.commandBlocked(), seconds).replace("{command}", command));
    }
}
