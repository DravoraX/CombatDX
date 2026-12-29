package com.javorax.combatdx;

import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.damage.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;

class PluginTest {
    private ServerMock server;
    private CombatDX plugin;
    private PlayerMock a, b;

    @BeforeEach void setup() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(CombatDX.class);
        a = server.addPlayer();
        b = server.addPlayer();
    }
    @AfterEach void cleanup() { MockBukkit.unmock(); }

    private EntityDamageByEntityEvent attack(double damage, boolean cancelled) {
        var source = DamageSource.builder(DamageType.PLAYER_ATTACK).withCausingEntity(a).withDirectEntity(a).build();
        var event = new EntityDamageByEntityEvent(a, b, EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, damage);
        event.setCancelled(cancelled);
        server.getPluginManager().callEvent(event);
        return event;
    }

    @Test void loadsDefaults() {
        assertTrue(plugin.isEnabled());
        assertNull(plugin.zones);
        assertEquals(12, plugin.settings.limits().size());
        assertEquals(20, plugin.settings.seconds());
    }

    @Test void bothTaggedOnlyForRealDamage() {
        attack(4, true);
        attack(0, false);
        assertEquals(0, plugin.combat.seconds(a));
        assertEquals(0, plugin.combat.seconds(b));
        attack(3, false);
        assertTrue(plugin.combat.seconds(a) > 0);
        assertTrue(plugin.combat.seconds(b) > 0);
    }

    @Test void cancelledHitDoesNotChargeMace() {
        a.getInventory().setItemInMainHand(new ItemStack(Material.MACE));
        attack(3, true);
        assertFalse(attack(3, false).isCancelled());
        assertTrue(attack(3, false).isCancelled());
    }

    @Test void consumeBothHandsSharesRule() {
        for (EquipmentSlot hand : new EquipmentSlot[]{EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
            var event = new PlayerItemConsumeEvent(a, new ItemStack(Material.GOLDEN_APPLE), hand);
            server.getPluginManager().callEvent(event);
            assertEquals(hand == EquipmentSlot.OFF_HAND, event.isCancelled());
        }
    }

    @Test void safeEntryAndTeleportAreDeniedOnlyInCombat() {
        plugin.zones = (player, world) -> (x,y,z) -> x > 5;
        var from = new Location(a.getWorld(), 5,64,0);
        var to = new Location(a.getWorld(), 6,64,0);
        var move = new PlayerMoveEvent(a, from, to);
        plugin.combat.move(move);
        assertFalse(move.isCancelled());
        plugin.combat.mark(a, CombatDX.now() + 5000);
        plugin.combat.move(move);
        assertTrue(move.isCancelled());
        var tp = new PlayerTeleportEvent(a, from, to, PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        plugin.combat.teleport(tp);
        assertTrue(tp.isCancelled());
    }

    @Test void adminOnlyAndConfigurationRollback() {
        server.dispatchCommand(a, "cdx add STICK 9 2");
        assertFalse(plugin.settings.limits().containsKey(Material.STICK));
        a.setOp(true);
        server.dispatchCommand(a, "cdx add STICK 9 2");
        assertEquals(2, plugin.settings.limits().get(Material.STICK).uses());
        var original = plugin.settings;
        assertThrows(IllegalArgumentException.class, () -> plugin.configure(c -> c.set("combat.seconds", 0)));
        assertSame(original, plugin.settings);
        server.dispatchCommand(a, "cdx remove STICK");
        assertFalse(plugin.settings.limits().containsKey(Material.STICK));
    }

    @Test void scopeCanBeRestrictedToCombat() {
        plugin.configure(c -> c.set("cooldowns.combat-only", true));
        for (int n = 0; n < 2; n++) {
            var eat = new PlayerItemConsumeEvent(a, new ItemStack(Material.GOLDEN_APPLE), EquipmentSlot.HAND);
            server.getPluginManager().callEvent(eat);
            assertFalse(eat.isCancelled());
        }
        a.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SPEAR));
        assertFalse(attack(4, false).isCancelled());
        assertTrue(attack(4, false).isCancelled());
    }

    @Test void changingDisplaysAndWallMaterialPersists() {
        for (var display : Settings.Display.values()) {
            plugin.configure(c -> {
                c.set("combat.display", display.name());
                c.set("border.material", "LIME_STAINED_GLASS");
            });
            plugin.configure(null);
            assertEquals(display, plugin.settings.display());
            assertEquals(Material.LIME_STAINED_GLASS, plugin.settings.material());
        }
    }

    @Test void autoSelectsOnlyIntendedActions() {
        var auto = Limit.Trigger.AUTO;
        for (Material m : Material.values()) {
            if (m.name().endsWith("_SPEAR")) assertTrue(Cooldowns.matches(m, auto, Limit.Trigger.HIT));
        }
        assertTrue(Cooldowns.matches(Material.TRIDENT, auto, Limit.Trigger.HIT));
        assertTrue(Cooldowns.matches(Material.TRIDENT, auto, Limit.Trigger.LAUNCH));
        assertFalse(Cooldowns.matches(Material.TRIDENT, auto, Limit.Trigger.INTERACT));
        assertTrue(Cooldowns.matches(Material.ENDER_PEARL, auto, Limit.Trigger.LAUNCH));
        assertTrue(Cooldowns.matches(Material.ENCHANTED_GOLDEN_APPLE, auto, Limit.Trigger.CONSUME));
        assertTrue(Cooldowns.matches(Material.COBBLESTONE, auto, Limit.Trigger.PLACE));
        assertFalse(Cooldowns.matches(Material.MACE, auto, Limit.Trigger.INTERACT));
    }

    @Test void refreshExtendsActiveTagAndLogoutRestoresIt() {
        plugin.combat.mark(a, CombatDX.now() + 3000);
        plugin.combat.mark(a, CombatDX.now() + 15000);
        assertTrue(plugin.combat.seconds(a) > 10);
        plugin.combat.quit(new PlayerQuitEvent(a, "left"));
        assertEquals(0, plugin.combat.seconds(a));
        plugin.combat.join(new PlayerJoinEvent(a, "back"));
        assertTrue(plugin.combat.seconds(a) > 10);
    }

    @Test void cancelledLaunchDoesNotSpendAPearl() {
        var pearl = a.getWorld().spawn(a.getLocation(), org.bukkit.entity.EnderPearl.class);
        pearl.setShooter(a);
        var cancelled = new ProjectileLaunchEvent(pearl);
        cancelled.setCancelled(true);
        server.getPluginManager().callEvent(cancelled);
        for (int n = 0; n < 2; n++) {
            var event = new ProjectileLaunchEvent(pearl);
            server.getPluginManager().callEvent(event);
            assertEquals(n == 1, event.isCancelled());
        }
    }

    @Test void projectileTagsShooterButSelfDamageDoesNot() {
        var shot = a.getWorld().spawn(a.getLocation(), org.bukkit.entity.Arrow.class);
        shot.setShooter(a);
        var source = DamageSource.builder(DamageType.ARROW).withCausingEntity(a).withDirectEntity(shot).build();
        for (var target : new PlayerMock[]{a, b}) {
            var hit = new EntityDamageByEntityEvent(shot, target, EntityDamageEvent.DamageCause.PROJECTILE, source, 4);
            server.getPluginManager().callEvent(hit);
            assertEquals(target == b, plugin.combat.seconds(a) > 0);
            assertEquals(target == b, plugin.combat.seconds(b) > 0);
        }
    }

    @Test void bypassesAreIndependentAndNotGrantedToAdmins() {
        a.setOp(true);
        plugin.zones = (player, world) -> (x,y,z) -> true;
        a.getInventory().setItemInMainHand(new ItemStack(Material.TRIDENT));
        assertFalse(attack(1, false).isCancelled());
        assertTrue(plugin.combat.guarded(a));
        a.addAttachment(plugin, "combatdx.bypass.border", true);
        assertFalse(plugin.combat.guarded(a));
        assertTrue(attack(1, false).isCancelled());
        a.addAttachment(plugin, "combatdx.bypass.cooldowns", true);
        assertFalse(attack(1, false).isCancelled());
    }

    @Test void menuIsAccessibleToAdmins() {
        a.setOp(true);
        server.dispatchCommand(a, "cdx admin");
        assertEquals(54, a.getOpenInventory().getTopInventory().getSize());
        assertEquals(Material.CLOCK, a.getOpenInventory().getTopInventory().getItem(20).getType());
    }

    @Test void teleportsUseOnlyTheDestinationAndFreshFlags() {
        plugin.combat.mark(a, CombatDX.now() + 5000);
        var from = new Location(a.getWorld(), -4, 70, 1);
        var to = new Location(a.getWorld(), 9, 70, 1);
        plugin.zones = (p,w) -> (x,y,z) -> x == 5;
        var across = new PlayerTeleportEvent(a, from, to);
        plugin.combat.teleport(across);
        assertFalse(across.isCancelled());
        plugin.zones = (p,w) -> (x,y,z) -> x == 9;
        for (var cause : PlayerTeleportEvent.TeleportCause.values()) {
            var into = new PlayerTeleportEvent(a, from, to, cause);
            plugin.combat.teleport(into);
            assertTrue(into.isCancelled(), cause.name());
        }
        assertFalse(plugin.combat.guarded(b));
    }

    @Test void aMissingDestinationManagerDeniesProtectedTransfers() {
        plugin.zones = (p,w) -> null;
        var tp = new PlayerTeleportEvent(a, a.getLocation(), a.getLocation().add(4,0,0));
        plugin.combat.mark(a, CombatDX.now() + 5000);
        plugin.combat.teleport(tp);
        assertTrue(tp.isCancelled());
        plugin.configure(c -> c.set("border.enabled",false));
        var disabled = new PlayerTeleportEvent(a, a.getLocation(), a.getLocation().add(4,0,0));
        plugin.combat.teleport(disabled);
        assertFalse(disabled.isCancelled());
    }
}
