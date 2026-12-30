package com.javorax.combatdx;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import java.util.*;

record Settings(int seconds, Display display, int chatInterval, boolean border,
                boolean visible, Material material, int radius, int height,
                boolean combatOnly, Map<Material, Limit> limits,
                Set<String> blockedCommands, String commandBlocked,
                String timer, String clear, String denied, String waitText) {
    enum Display { ACTION_BAR, BOSS_BAR, CHAT, OFF }

    static Settings read(ConfigurationSection c) {
        var items = c.getConfigurationSection("cooldowns.items");
        if (items == null) throw new IllegalArgumentException("Missing cooldowns.items section");
        var limits = new EnumMap<Material, Limit>(Material.class);
        for (String name : items.getKeys(false)) {
            Material item = Material.valueOf(name);
            if (!item.isItem() || item.isAir() || name.startsWith("LEGACY_"))
                throw new IllegalArgumentException("Not an item: " + name);
            var section = items.getConfigurationSection(name);
            if (section == null) throw new IllegalArgumentException("Invalid rule for " + name);
            limits.put(item, new Limit(number(section, "seconds", 1, 86400),
                number(section, "uses", 1, 64),
                Limit.Trigger.valueOf(section.getString("trigger", "AUTO").toUpperCase(Locale.ROOT))));
        }
        Material block = Material.valueOf(c.getString("border.material", ""));
        if (!wall(block)) throw new IllegalArgumentException("Choose a solid placeable wall block.");
        for (String key : List.of("border.enabled", "border.visible", "cooldowns.combat-only"))
            if (!c.isBoolean(key)) throw new IllegalArgumentException(key + " must be true or false");
        return new Settings(number(c, "combat.seconds", 1, 3600),
            Display.valueOf(c.getString("combat.display", "").toUpperCase(Locale.ROOT)),
            number(c, "combat.chat-interval", 1, 60),
            c.getBoolean("border.enabled"), c.getBoolean("border.visible"), block,
            number(c, "border.radius", 2, 8), number(c, "border.height", 2, 9),
            c.getBoolean("cooldowns.combat-only"), Collections.unmodifiableMap(limits),
            CombatCommands.read(c),
            c.getString("messages.command-blocked", "&c⚠ &f/{command} &7is locked in combat &8• &c{time}s"),
            c.getString("messages.timer", "&c⚔ {time}s"), c.getString("messages.clear", ""),
            c.getString("messages.denied", "&cSafe zone locked"), c.getString("messages.wait", "&e{item} {time}s"));
    }

    static boolean wall(Material m) {
        return !m.name().startsWith("LEGACY_") && m.isBlock() && m.isItem() && m.isSolid() && !m.hasGravity();
    }

    static int number(ConfigurationSection c, String key, int min, int max) {
        int value = c.getInt(key);
        if (!c.isInt(key) || value < min || value > max)
            throw new IllegalArgumentException(c.getCurrentPath() + "." + key + " requires " + min + "–" + max);
        return value;
    }
}
