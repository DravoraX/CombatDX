package com.javorax.combatdx;

import org.bukkit.Material;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import static com.javorax.combatdx.Limit.Trigger.*;
import static com.javorax.combatdx.CombatDX.now;

final class Cooldowns implements Listener {
    private final CombatDX plugin;
    private final Combat combat;
    final Windows windows = new Windows();

    Cooldowns(CombatDX plugin, Combat combat) {
        this.plugin = plugin;
        this.combat = combat;
    }

    static boolean matches(Material m, Limit.Trigger configured, Limit.Trigger actual) {
        if (configured != AUTO) return configured == actual;
        if (m == Material.TRIDENT) return actual == HIT || actual == LAUNCH;
        String key = m.name();
        if (key.endsWith("_SPEAR") || key.endsWith("_SWORD") || key.endsWith("_AXE") || m == Material.MACE)
            return actual == HIT;
        return switch (m) {
            case ENDER_PEARL, EGG, BLUE_EGG, BROWN_EGG, SNOWBALL, EXPERIENCE_BOTTLE,
                 SPLASH_POTION, LINGERING_POTION, WIND_CHARGE, BOW, CROSSBOW -> actual == LAUNCH;
            case POTION, MILK_BUCKET, HONEY_BOTTLE, OMINOUS_BOTTLE -> actual == CONSUME;
            default -> actual == (m.isEdible() ? CONSUME : m.isBlock() ? PLACE : INTERACT);
        };
    }

    private void apply(Player p, Material m, Limit.Trigger type, Cancellable event, boolean commit) {
        Settings s = plugin.settings;
        Limit rule = s.limits().get(m);
        if (rule == null || !matches(m, rule.trigger(), type) || p.hasPermission("combatdx.bypass.cooldowns")) return;
        if (s.combatOnly() && combat.seconds(p) == 0 && !(event instanceof EntityDamageByEntityEvent hit
                && hit.getEntity() instanceof Player && hit.getEntity() != p)) return;
        long time = now();
        if (commit) {
            windows.charge(p.getUniqueId(), m.name(), rule, time);
        } else {
            long wait = windows.remaining(p.getUniqueId(), m.name(), rule, time);
            if (wait > 0) {
                event.setCancelled(true);
                combat.notice(p, Text.msg(s.waitText(), (wait + 999) / 1000).replace("{item}", Text.small(m.name())));
            }
        }
    }

    // Gate before the action, then account only for events other plugins allow.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void checkHit(EntityDamageByEntityEvent e) { hit(e, false); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countHit(EntityDamageByEntityEvent e) { hit(e, true); }

    private void hit(EntityDamageByEntityEvent e, boolean commit) {
        if (e.getDamager() instanceof Player p && e.getEntity() instanceof LivingEntity
                && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK)
                && e.getFinalDamage() > 0) {
            apply(p, p.getInventory().getItemInMainHand().getType(), HIT, e, commit);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void checkConsume(PlayerItemConsumeEvent e) { apply(e.getPlayer(), e.getItem().getType(), CONSUME, e, false); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countConsume(PlayerItemConsumeEvent e) { apply(e.getPlayer(), e.getItem().getType(), CONSUME, e, true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void checkPlace(BlockPlaceEvent e) { apply(e.getPlayer(), e.getItemInHand().getType(), PLACE, e, false); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countPlace(BlockPlaceEvent e) {
        if (e.canBuild()) apply(e.getPlayer(), e.getItemInHand().getType(), PLACE, e, true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void checkLaunch(ProjectileLaunchEvent e) { launch(e, false); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countLaunch(ProjectileLaunchEvent e) { launch(e, true); }

    private void launch(ProjectileLaunchEvent e, boolean commit) {
        var shot = e.getEntity();
        if (!(shot.getShooter() instanceof Player p)) return;
        Material m = null;
        if (shot instanceof Trident) m = Material.TRIDENT;
        else if (shot instanceof EnderPearl) m = Material.ENDER_PEARL;
        else if (shot instanceof WindCharge) m = Material.WIND_CHARGE;
        else if (shot instanceof ThrowableProjectile thrown) m = thrown.getItem().getType();
        else if (shot instanceof ThrownPotion potion) m = potion.getItem().getType();
        if (m != null) apply(p, m, LAUNCH, e, commit);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void checkBow(EntityShootBowEvent e) { bow(e, false); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countBow(EntityShootBowEvent e) { bow(e, true); }

    private void bow(EntityShootBowEvent e, boolean commit) {
        if (e.getEntity() instanceof Player p && e.getBow() != null)
            apply(p, e.getBow().getType(), LAUNCH, e, commit);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void checkUse(PlayerInteractEvent e) {
        if (!rightClick(e)) return;
        Material m = e.getItem().getType();
        Limit rule = plugin.settings.limits().get(m);
        if (rule == null) return;
        // Prevent starting a long eating/charging animation while still locked.
        for (var trigger : new Limit.Trigger[]{CONSUME, LAUNCH, INTERACT}) {
            if (matches(m, rule.trigger(), trigger)) {
                apply(e.getPlayer(), m, trigger, e, false);
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void countUse(PlayerInteractEvent e) {
        if (rightClick(e)) apply(e.getPlayer(), e.getItem().getType(), INTERACT, e, true);
    }

    private static boolean rightClick(PlayerInteractEvent e) {
        return e.getItem() != null && e.useItemInHand() != Event.Result.DENY &&
            (e.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
            || e.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void riptide(PlayerRiptideEvent e) {
        // Riptide itself is not cancellable. The interaction gate prevents reuse.
        apply(e.getPlayer(), e.getItem().getType(), LAUNCH, null, true);
    }
}
