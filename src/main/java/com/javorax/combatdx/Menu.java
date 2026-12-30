package com.javorax.combatdx;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import java.util.*;
import java.util.function.Consumer;
import static com.javorax.combatdx.Text.*;
import static org.bukkit.Material.*;

final class Menu implements Listener {
    private final CombatDX plugin;

    Menu(CombatDX plugin) { this.plugin = plugin; }

    // No title matching or global player map. Each view owns its actions.
    private final class View implements InventoryHolder {
        final Inventory inventory;
        final Map<Integer, Consumer<ClickType>> clicks = new HashMap<>();
        final Settings revision = plugin.settings;

        View(String title) {
            inventory = Bukkit.createInventory(this, 54, "§4§lᴅx §8› " + small(title));
            ItemStack dim = icon(BLACK_STAINED_GLASS_PANE, " ");
            ItemStack red = icon(RED_STAINED_GLASS_PANE, " ");
            for (int i = 0; i < 54; i++) {
                if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8)
                    inventory.setItem(i, (i == 0 || i == 8 || i == 45 || i == 53) ? red : dim);
            }
        }

        @Override public Inventory getInventory() { return inventory; }

        void button(int slot, Material m, String name, Consumer<ClickType> click, String... lore) {
            inventory.setItem(slot, icon(m, "§f§l" + small(name), lore));
            if (click != null) clicks.put(slot, click);
        }

        void back(Runnable action) {
            button(49, ARROW, "Back", c -> action.run(), "§7Return to the previous menu");
        }

        void number(int slot, Material icon, String name, int current, String suffix,
                    int min, int max, Consumer<Integer> save) {
            button(slot, icon, name, click -> {
                int delta = (click.isRightClick() ? -1 : 1) * (click.isShiftClick() ? 5 : 1);
                save.accept(Math.clamp(current + delta, min, max));
            }, "§c" + current + suffix, " ", "§fLeft §7+1   §fRight §7−1", "§fShift §7adjusts by 5");
        }
    }

    private static ItemStack icon(Material m, String name, String... lore) {
        var stack = new ItemStack(m);
        var meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        stack.setItemMeta(meta);
        return stack;
    }

    private static String toggle(boolean value) { return value ? "§a● Enabled" : "§7○ Disabled"; }

    private void save(String path, Object value, Runnable next) {
        plugin.configure(config -> config.set(path, value));
        next.run();
    }

    void home(Player p) {
        View v = new View("Combat DX");
        Settings s = v.revision;
        v.button(4, NETHERITE_SWORD, "Combat DX", null, "§7JavoraX  §8•  §fv" + plugin.getDescription().getVersion(),
            "§7Changes save automatically");
        v.button(20, CLOCK, "Combat timer", c -> timer(p), "§c" + s.seconds() + " seconds", "§7" + small(s.display().name()),
                " ", "§fClick to edit §c›");
        v.button(22, s.material(), "Safe zones", c -> border(p), toggle(s.border()),
            plugin.zones == null ? "§eWorldGuard missing" : "§7WorldGuard connected", " ", "§fClick to edit §c›");
        v.button(24, ENDER_PEARL, "Item cooldowns", c -> list(p, 0), "§c" + s.limits().size() + " rules",
            s.combatOnly() ? "§7In combat only" : "§7Always active", " ", "§fClick to edit §c›");
        v.button(31, COMMAND_BLOCK, "Blocked commands", c -> commands(p, false, 0),
            "§c" + s.blockedCommands().size() + " blocked", "§7Only while tagged", " ", "§fClick to edit §c›");
        v.button(40, WRITABLE_BOOK, "Reload settings", c -> {
            plugin.configure(null);
            p.sendMessage(BRAND + "§aSettings reloaded.");
            home(p);
        }, "§7Read changes from config.yml");
        v.button(49, BARRIER, "Close", c -> p.closeInventory());
        p.openInventory(v.inventory);
    }

    private void commands(Player p, boolean adding, int page) {
        View v = new View(adding ? "Block a command" : "Blocked commands");
        var names = adding ? plugin.commandRules.choices(v.revision) : List.copyOf(v.revision.blockedCommands());
        int last = Math.max(0, (names.size() - 1) / 28);
        int current = Math.clamp(page, 0, last);
        v.button(4, adding ? REDSTONE : EMERALD, adding ? "View blocked" : "Add command",
            c -> commands(p, !adding, 0), "§7Only affects tagged players", "§7Custom command §f/cdx block <name>");
        if (names.isEmpty()) v.button(22, MAP, adding ? "No suggestions" : "No commands blocked", null,
            adding ? "§7Try §f/cdx block <name>" : "§7Click the emerald to add a rule");
        for (int i = current * 28; i < Math.min(names.size(), current * 28 + 28); i++) {
            String name = names.get(i);
            int slot = 10 + i % 28 / 7 * 9 + i % 7;
            v.button(slot, adding ? PAPER : RED_DYE, "/" + name, click -> {
                if (adding ? click != ClickType.LEFT : click != ClickType.SHIFT_RIGHT) return;
                plugin.commandRules.change(name, adding);
                commands(p, false, adding ? List.copyOf(plugin.settings.blockedCommands()).indexOf(name) / 28 : current);
            }, "§f/" + name, "§7Includes all arguments", " ",
                adding ? "§cLeft-click to block" : "§aShift + right-click to unblock");
        }
        if (current > 0) v.button(46, PAPER, "Previous", c -> commands(p, adding, current - 1));
        if (current < last) v.button(52, PAPER, "Next", c -> commands(p, adding, current + 1));
        v.button(48, BOOK, "Page " + (current + 1) + " of " + (last + 1), null, "§7" + names.size() + " commands");
        v.back(() -> { if (adding) commands(p, false, 0); else home(p); });
        p.openInventory(v.inventory);
    }

    private void timer(Player p) {
        View v = new View("Combat timer");
        Settings s = v.revision;
        v.number(20, CLOCK, "Tag duration", s.seconds(), "s", 1, 3600, n -> save("combat.seconds", n, () -> timer(p)));
        v.button(22, NAME_TAG, "Display", c -> save("combat.display", next(s.display(), Settings.Display.values()).name(),
            () -> timer(p)), "§c" + small(s.display().name()), " ", "§7Action bar above the hotbar", "§7Boss bar, chat or off", "§fClick to cycle §c›");
        v.number(24, PAPER, "Chat interval", s.chatInterval(), "s", 1, 60, n -> save("combat.chat-interval", n, () -> timer(p)));
        v.button(40, SPYGLASS, "Preview text", c -> bar(p, msg(s.timer(), s.seconds())), msg(s.timer(), s.seconds()), "§7Preview above your hotbar");
        v.back(() -> home(p));
        p.openInventory(v.inventory);
    }

    private void border(Player p) {
        View v = new View("Safe zones");
        Settings s = v.revision;
        v.button(4, SHIELD, "WorldGuard", null, plugin.zones == null ? "§eWorldGuard missing" : "§a● Connected",
            "§7Protect any PvP-denied region", "§f/rg flag spawn pvp deny");
        v.button(11, IRON_DOOR, "Block entry", c -> save("border.enabled", !s.border(), () -> border(p)),
            toggle(s.border()), "§7Click to toggle entry checks");
        v.button(13, GLASS, "Show wall", c -> save("border.visible", !s.visible(), () -> border(p)),
            toggle(s.visible()), "§7Toggle personal blocks only");
        v.button(15, s.material(), "Wall material", c -> {
            Material held = p.getInventory().getItemInMainHand().getType();
            if (!Settings.wall(held)) throw new IllegalArgumentException("Hold a solid, non-falling block in your main hand.");
            save("border.material", held.name(), () -> border(p));
        }, "§c" + small(s.material().name()), "§7Click to use your held block");
        v.number(29, COMPASS, "Radius", s.radius(), " blocks", 2, 8, n -> save("border.radius", n, () -> border(p)));
        v.number(33, LADDER, "Height", s.height(), " blocks", 2, 9, n -> save("border.height", n, () -> border(p)));
        Material[] colors = {RED_STAINED_GLASS, ORANGE_STAINED_GLASS, YELLOW_STAINED_GLASS,
                LIME_STAINED_GLASS, LIGHT_BLUE_STAINED_GLASS, PURPLE_STAINED_GLASS, BLACK_STAINED_GLASS};
        int index = 37;
        for (Material m : colors) v.button(index++, m, m.name(), c -> save("border.material", m.name(), () -> border(p)),
                m == s.material() ? "§a✔ Selected" : "§7Click to select");
        v.back(() -> home(p));
        p.openInventory(v.inventory);
    }

    private void list(Player p, int page) {
        View v = new View("Item cooldowns");
        var s = v.revision;
        var items = s.limits().keySet().stream().sorted(Comparator.comparing(Material::name)).toList();
        int end = Math.min(items.size(), page * 28 + 28);
        for (int i = page * 28; i < end; i++) {
            Material m = items.get(i);
            Limit rule = s.limits().get(m);
            v.button(10 + i % 28 / 7 * 9 + i % 7, m, m.name(), c -> edit(p, m, page),
                    "§c" + rule.uses() + " §7per §c" + rule.seconds() + "s", "§7" + small(rule.trigger().name()),
                    " ", "§fClick to edit §c›");
        }
        v.button(3, EMERALD, "Add held item", c -> {
            Material m = p.getInventory().getItemInMainHand().getType();
            if (m.isAir()) throw new IllegalArgumentException("Hold an item in your main hand.");
            if (!s.limits().containsKey(m)) plugin.rule(m, new Limit(10, 1, Limit.Trigger.AUTO));
            edit(p, m, page);
        }, "§7Hold an item and click here", "§7New rules start at §f1 per 10s");
        v.button(5, BLAZE_POWDER, "Scope", c -> save("cooldowns.combat-only", !s.combatOnly(), () -> list(p, page)),
            s.combatOnly() ? "§cCombat only" : "§aAlways active", "§7Click to toggle");
        if (page > 0) v.button(46, PAPER, "Previous", c -> list(p, page - 1));
        if (end < items.size()) v.button(52, PAPER, "Next", c -> list(p, page + 1));
        v.back(() -> home(p));
        p.openInventory(v.inventory);
    }

    private void edit(Player p, Material m, int page) {
        View v = new View("Edit rule");
        Limit l = v.revision.limits().get(m);
        if (l == null) { list(p, 0); return; }
        Consumer<Limit> save = value -> { plugin.rule(m, value); edit(p, m, page); };
        v.button(4, m, m.name(), null, "§7Each use recharges separately");
        v.number(20, CLOCK, "Recharge", l.seconds(), "s", 1, 86400,
                n -> save.accept(new Limit(n, l.uses(), l.trigger())));
        v.number(22, REPEATER, "Uses", l.uses(), " available", 1, 64,
                n -> save.accept(new Limit(l.seconds(), n, l.trigger())));
        v.button(24, TARGET, "Trigger", c -> save.accept(new Limit(l.seconds(), l.uses(), next(l.trigger(), Limit.Trigger.values()))),
            "§c" + small(l.trigger().name()), " ", "§7Auto, hit, launch, consume,", "§7place or right-click", "§fClick to cycle §c›");
        v.button(40, TNT, "Remove rule", c -> {
            if (c == ClickType.SHIFT_RIGHT) { plugin.rule(m, null); list(p, 0); }
        }, "§7Shift + right-click to remove");
        v.back(() -> list(p, page));
        p.openInventory(v.inventory);
    }

    private static <T extends Enum<T>> T next(T current, T[] all) { return all[(current.ordinal() + 1) % all.length]; }

    @EventHandler public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) event.setCancelled(true);
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof View view)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player p) || !p.hasPermission("combatdx.admin")) return;
        ClickType type = event.getClick();
        if (!type.isLeftClick() && !type.isRightClick()) return;
        var action = view.clicks.get(event.getRawSlot());
        if (action == null) return;
        plugin.threads.later(p, 1, () -> {
            if (!p.hasPermission("combatdx.admin") || p.getOpenInventory().getTopInventory().getHolder() != view) return;
            if (view.revision != plugin.settings) { home(p); return; }
            try {
                action.accept(type);
            } catch (IllegalArgumentException error) {
                p.sendMessage(BRAND + "§c" + error.getMessage());
            }
        }, () -> {});
    }
}
