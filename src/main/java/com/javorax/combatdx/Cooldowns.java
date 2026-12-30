package com.javorax.combatdx;

import org.bukkit.Material;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.util.Vector;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import static com.javorax.combatdx.Limit.Trigger.*;
import static com.javorax.combatdx.CombatDX.now;

final class Cooldowns implements Listener {
    private final CombatDX plugin;
    private final Combat combat;
    final Windows windows = new Windows();
    private final Sweeps sweeps;
    private final ConcurrentHashMap<UUID, Material> spearHits = new ConcurrentHashMap<>();
    private boolean lungeEvent;

    Cooldowns(CombatDX plugin, Combat combat) {
        this.plugin = plugin;
        this.combat = combat;
        sweeps = new Sweeps(plugin, windows);
    }

    static boolean matches(Material m, Limit.Trigger configured, Limit.Trigger actual) {
        if (configured != AUTO) return configured == actual;
        if (m == Material.TRIDENT) return actual == HIT || actual == LAUNCH;
        String key = m.name();
        if (key.endsWith("_SPEAR")) return actual == HIT || actual == LAUNCH;
        if (key.endsWith("_SWORD") || key.endsWith("_AXE") || m == Material.MACE)
            return actual == HIT;
        return switch (m) {
            case ENDER_PEARL, EGG, BLUE_EGG, BROWN_EGG, SNOWBALL, EXPERIENCE_BOTTLE,
                 SPLASH_POTION, LINGERING_POTION, WIND_CHARGE, BOW, CROSSBOW -> actual == LAUNCH;
            case POTION, MILK_BUCKET, HONEY_BOTTLE, OMINOUS_BOTTLE -> actual == CONSUME;
            default -> actual == (m.isEdible() ? CONSUME : m.isBlock() ? PLACE : INTERACT);
        };
    }

    private boolean apply(Player p, Material m, Limit.Trigger type, Cancellable event, boolean commit) {
        Settings s = plugin.settings;
        Limit rule = s.limits().get(m);
        if (rule == null || !matches(m, rule.trigger(), type) || p.hasPermission("combatdx.bypass.cooldowns")) return true;
        if (s.combatOnly() && combat.seconds(p) == 0 && !(event instanceof EntityDamageByEntityEvent hit
                && hit.getEntity() instanceof Player && hit.getEntity() != p)) return true;
        long time = now();
        if (commit) {
            long wait = windows.charge(p.getUniqueId(), m.name(), rule, time);
            if (wait > 0) {
                sweeps.start(p, m);
                feedback(p, s, m, wait);
            }
        } else {
            long wait = windows.remaining(p.getUniqueId(), m.name(), rule, time);
            if (wait > 0) {
                if (event != null) event.setCancelled(true);
                feedback(p, s, m, wait);
                return false;
            }
        }
        return true;
    }

    private void feedback(Player p, Settings s, Material m, long wait) {
        if (!s.waitText().isEmpty())
            combat.notice(p, Text.msg(s.waitText(), (wait + 999) / 1000).replace("{item}", Text.small(m.name())));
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
            // Riptide spin damage belongs to the already charged activation.
            Material m = p.getInventory().getItemInMainHand().getType();
            if (m == Material.TRIDENT && p.isRiptiding()) return;
            var rule = plugin.settings.limits().get(m);
            if (rule == null) return;
            apply(p, m, HIT, e, commit);
            if (commit && m.name().endsWith("_SPEAR") && matches(m, rule.trigger(), HIT)) {
                // Vanilla performs stab damage immediately before the Lunge effect.
                UUID id = p.getUniqueId();
                spearHits.put(id, m);
                Runnable expire = () -> spearHits.remove(id, m);
                plugin.threads.later(p, 1, expire, expire);
            }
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

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkRiptide(PlayerRiptideEvent e) {
        // Spigot has only the interaction gate. Paper also allows cancellation on release.
        if (e instanceof Cancellable cancel) apply(e.getPlayer(), Material.TRIDENT, LAUNCH, cancel, false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void countRiptide(PlayerRiptideEvent e) {
        apply(e.getPlayer(), Material.TRIDENT, LAUNCH, null, true);
    }

    void registerLunge() {
        try {
            var type = Class.forName("io.papermc.paper.event.entity.EntityLungeEvent").asSubclass(EntityEvent.class);
            for (var priority : new EventPriority[]{EventPriority.HIGHEST, EventPriority.MONITOR}) {
                plugin.getServer().getPluginManager().registerEvent(type, this, priority, (listener, event) -> {
                    if (((EntityEvent) event).getEntity() instanceof Player p)
                        lunge(p, (Cancellable) event, priority == EventPriority.MONITOR);
                }, plugin, true);
            }
            lungeEvent = true;
        } catch (ClassNotFoundException olderApi) {
            plugin.getLogger().info("Using Bukkit Lunge compatibility checks.");
        }
    }

    boolean lunge(Player p, Cancellable e, boolean commit) {
        Material m = p.getInventory().getItemInMainHand().getType();
        if (!m.name().endsWith("_SPEAR")) return true;
        if (spearHits.get(p.getUniqueId()) == m) {
            if (commit) spearHits.remove(p.getUniqueId(), m);
            return true;
        }
        var rule = plugin.settings.limits().get(m);
        return rule == null || apply(p, m, rule.trigger() == HIT ? HIT : LAUNCH, e, commit);
    }

    // Only the Lunge enchantment's own wear is refundable. Mining and melee
    // wear go through the same Bukkit event, but not ChangeItemDamage.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void spearWear(PlayerItemDamageEvent e) {
        if (lungeEvent || e.getDamage() != 1 || !e.getItem().getType().name().endsWith("_SPEAR")
                || !e.getItem().containsEnchantment(Enchantment.LUNGE)) return;
        Player p = e.getPlayer();
        Material m = e.getItem().getType();
        Limit rule = plugin.settings.limits().get(m);
        if (rule == null || spearHits.get(p.getUniqueId()) == m ||
                windows.remaining(p.getUniqueId(), m.name(), rule, now()) == 0) return;
        if (StackWalker.getInstance().walk(frames -> frames.anyMatch(f ->
                f.getClassName().endsWith(".enchantment.effects.ChangeItemDamage"))))
            lunge(p, e, false);
    }

    // On older builds vanilla applies exhaustion immediately before adding the
    // horizontal Lunge impulse. Cancelling exhaustion alone does not stop motion.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void exhaust(EntityExhaustionEvent e) {
        if (lungeEvent || !(e.getEntity() instanceof Player p) || e.getExhaustion() < 4) return;
        String reason = e.getExhaustionReason().name();
        if (!reason.equals("ENCHANTMENT_EFFECT") && !reason.equals("UNKNOWN")) return;
        ItemStack spear = p.getInventory().getItemInMainHand();
        if (!spear.getType().name().endsWith("_SPEAR") || !spear.containsEnchantment(Enchantment.LUNGE)) return;
        // An exhaustion cancellation by another plugin still permits the impulse.
        if (lunge(p, null, false)) {
            lunge(p, null, true);
            return;
        }
        e.setCancelled(true);
        // Vanilla adds the impulse synchronously after this callback. Some
        // builds then send motion directly, skipping PlayerVelocityEvent.
        p.setVelocity(p.getVelocity().subtract(impulse(p, spear)));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void velocity(PlayerVelocityEvent e) {
        if (lungeEvent) return;
        Player p = e.getPlayer();
        // Creative players incur neither exhaustion nor durability. Only match
        // a vanilla Lunge impulse, never arbitrary knockback while holding a spear.
        if (p.getGameMode() != org.bukkit.GameMode.CREATIVE) return;
        ItemStack spear = p.getInventory().getItemInMainHand();
        if (!spear.getType().name().endsWith("_SPEAR") || !spear.containsEnchantment(Enchantment.LUNGE)) return;
        Vector expected = impulse(p, spear);
        Vector rest = e.getVelocity().clone().subtract(expected);
        if (expected.lengthSquared() < 0.0001 || rest.getX()*rest.getX() + rest.getZ()*rest.getZ() > 0.0001) return;
        if (lunge(p, null, false)) lunge(p, null, true);
        else e.setVelocity(rest);
    }

    private static Vector impulse(Player p, ItemStack spear) {
        return p.getLocation().getDirection().setY(0).multiply(0.458 * spear.getEnchantmentLevel(Enchantment.LUNGE));
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        sweeps.forget(id);
        spearHits.remove(id);
    }

    @EventHandler public void join(PlayerJoinEvent e) { sweeps.restore(e.getPlayer()); }
    @EventHandler public void respawn(PlayerRespawnEvent e) { sweeps.restore(e.getPlayer()); }
    void tagged(Player p) { if (plugin.settings.combatOnly()) sweeps.restore(p); }

    void close() {
        sweeps.close();
        spearHits.clear();
        windows.clear();
    }
}
