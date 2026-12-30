package com.javorax.combatdx;

import org.bukkit.Material;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CombatCommandsTest {
    private ServerMock server;
    private CombatDX plugin;
    private PlayerMock player;

    @BeforeEach void setup() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(CombatDX.class);
        player = server.addPlayer();
    }

    @AfterEach void cleanup() { MockBukkit.unmock(); }

    private void tag() { plugin.combat.mark(player, CombatDX.now() + 20_000); }

    private boolean blocked(String input) {
        var event = new PlayerCommandPreprocessEvent(player, input);
        server.getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    @Test void defaultShopRuleMatchesOnlyTheCommandTokenDuringCombat() {
        assertFalse(blocked("/shop"));
        tag();
        for (String message : List.of("/shop", "/Shop BUY", "/shop   1", "/shop\tbuy", "/sHoPpLuGiN:ShOp sell",
                "//shop", "/ shop", "/shopprobe:shop")) {
            assertTrue(blocked(message), message);
        }
        for (String message : List.of("/shopkeeper", "/buy shop", "/say /shop", "/shopping", "/cdx status", "/", "/  ")) {
            assertFalse(blocked(message), message);
        }
    }

    @Test void onlyPlayersWithALiveTagAreRestricted() {
        plugin.combat.mark(player, CombatDX.now() - 1);
        assertFalse(blocked("/shop"));
        tag();
        var other = server.addPlayer();
        var event = new PlayerCommandPreprocessEvent(other, "/shop");
        server.getPluginManager().callEvent(event);
        assertFalse(event.isCancelled());
        assertTrue(blocked("/shop"));
    }

    @Test void registeredPluginAliasesFollowThePrimaryCommand() {
        plugin.commandRules.change("combatdx", true);
        tag();
        assertTrue(blocked("/cdx status"));
        assertTrue(blocked("/combatdx:combatdx status"));
        assertFalse(blocked("/cdxadmin"));
    }

    @Test void bypassIsIndependentOfAdminAndOtherPermissions() {
        player.setOp(true);
        player.addAttachment(plugin, "combatdx.bypass.cooldowns", true);
        player.addAttachment(plugin, "combatdx.bypass.border", true);
        tag();
        assertTrue(blocked("/shop"));
        player.addAttachment(plugin, "combatdx.bypass.commands", true);
        assertFalse(blocked("/shop"));
    }

    @Test void preCancelledCommandsStayCancelledAndRewritesAreRechecked() {
        tag();
        var event = new PlayerCommandPreprocessEvent(player, "/say hello");
        event.setCancelled(true);
        server.getPluginManager().callEvent(event);
        assertTrue(event.isCancelled());
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void replace(PlayerCommandPreprocessEvent e) { e.setMessage("/shop buy"); }
        }, plugin);
        assertTrue(blocked("/openstore"));
    }

    @Test void staffChangesSurviveReloadAndRemovingLastEntryDisablesBlocking() {
        tag();
        server.dispatchCommand(player, "cdx unblock shop");
        server.dispatchCommand(player, "cdx block home");
        assertTrue(blocked("/shop"));
        assertFalse(blocked("/home"));
        player.addAttachment(plugin, "combatdx.admin", true);
        server.dispatchCommand(player, "cdx block /HOME");
        server.dispatchCommand(player, "cdx block home");
        server.dispatchCommand(server.getConsoleSender(), "cdx unblock /SHOP");
        server.dispatchCommand(server.getConsoleSender(), "cdx reload");
        assertEquals(Set.of("home"), plugin.settings.blockedCommands());
        assertTrue(blocked("/home bed"));
        assertFalse(blocked("/shop"));
        server.dispatchCommand(player, "cdx unblock home");
        plugin.configure(null);
        assertTrue(plugin.settings.blockedCommands().isEmpty());
        assertFalse(blocked("/home"));
        assertFalse(blocked("/shop"));
    }

    @Test void legacyConfigsGetShopAndInvalidEntriesAreRejectedWithoutLosingRules() {
        plugin.configure(c -> c.set("blocked-commands", null));
        assertEquals(Set.of("shop"), plugin.settings.blockedCommands());
        plugin.commandRules.change("spawn", true);
        var settings = plugin.settings;
        for (Object value : List.of("shop", List.of(""), List.of("shop buy"), List.of("*"), List.of(42),
                List.of("store:shop"), List.of(" / "))) {
            assertThrows(IllegalArgumentException.class, () -> plugin.configure(c -> c.set("blocked-commands", value)));
            assertSame(settings, plugin.settings);
        }
        plugin.configure(null);
        assertEquals(Set.of("shop", "spawn"), plugin.settings.blockedCommands());
    }

    @Test void feedbackUsesTheTypedLabelAndOmitsArguments() {
        plugin.configure(c -> {
            c.set("combat.display", "CHAT");
            c.set("messages.command-blocked", "Locked /{command} for {time}s");
        });
        tag();
        assertTrue(blocked("/myshop:shop private argument"));
        assertEquals("Locked /shop for 20s", player.nextMessage());
    }

    private void click(int slot, ClickType click) {
        var e = new InventoryClickEvent(player.getOpenInventory(), InventoryType.SlotType.CONTAINER, slot, click,
            InventoryAction.PICKUP_ALL);
        plugin.menu.click(e);
        assertTrue(e.isCancelled());
        server.getScheduler().performOneTick();
    }

    @Test void editorAddsAndRemovesRulesWithAnExplicitRemovalGesture() {
        player.setOp(true);
        plugin.menu.home(player);
        click(31, ClickType.LEFT);
        assertEquals(Material.RED_DYE, player.getOpenInventory().getTopInventory().getItem(10).getType());
        click(10, ClickType.LEFT);
        assertEquals(Set.of("shop"), plugin.settings.blockedCommands());
        click(10, ClickType.SHIFT_RIGHT);
        assertTrue(plugin.settings.blockedCommands().isEmpty());
        click(4, ClickType.LEFT);
        var first = plugin.commandRules.choices(plugin.settings).getFirst();
        click(10, ClickType.LEFT);
        plugin.configure(null);
        assertEquals(Set.of(first), plugin.settings.blockedCommands());
    }
}
