package de.combatsmp;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import java.util.*;

public class Combat implements Listener {
    private final CombatSMP plugin;
    private final Abilities abilities;
    private final Map<UUID, Long> tagged = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Integer> swordHits = new HashMap<>();

    Combat(CombatSMP plugin, Abilities abilities) {
        this.plugin = plugin;
        this.abilities = abilities;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 20);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        tagged.entrySet().removeIf(en -> {
            Player p = Bukkit.getPlayer(en.getKey());
            long left = (en.getValue() - now + 999) / 1000;
            if (p != null) p.sendActionBar(left > 0
                    ? Component.text("⚔ Im Kampf: " + left + "s", NamedTextColor.RED)
                    : Component.text("✔ Nicht mehr im Kampf", NamedTextColor.GREEN));
            return left <= 0;
        });
    }

    private boolean ready(Player p, String key, int seconds) {
        long now = System.currentTimeMillis();
        String k = p.getUniqueId() + key;
        if (cooldowns.getOrDefault(k, 0L) > now) return false;
        cooldowns.put(k, now + seconds * 1000L);
        return true;
    }

    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    private static void fx(Player at, Particle particle, Sound sound) {
        at.getWorld().spawnParticle(particle, at.getLocation().add(0, 1, 0), 30, .4, .6, .4, .1);
        at.getWorld().playSound(at.getLocation(), sound, 1, 1);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void maceBlock(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p
                && p.getInventory().getItemInMainHand().getType() == Material.MACE
                && p.hasCooldown(Material.MACE)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) {
            if (e.getDamager() instanceof Player p) maceCooldown(p);
            return;
        }
        Player a = attacker(e.getDamager());
        if (a == null || a.equals(victim)) return;

        long until = System.currentTimeMillis() + 60_000;
        tagged.put(a.getUniqueId(), until);
        tagged.put(victim.getUniqueId(), until);

        boolean melee = e.getDamager() instanceof Player;
        Material weapon = a.getInventory().getItemInMainHand().getType();
        boolean blocked = victim.isBlocking() && e.getFinalDamage() == 0;

        // Stun: nach dem Axt-Schlag aufs Schild sofort wieder treffbar
        if (blocked && melee && weapon.name().endsWith("_AXE")) {
            Bukkit.getScheduler().runTask(plugin, () -> victim.setNoDamageTicks(0));
            fx(victim, Particle.CRIT, Sound.ENTITY_PLAYER_ATTACK_CRIT);
        }

        if (blocked && abilities.get(victim) == Abilities.Type.SHIELD && ready(victim, "shield", 10)) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 0));
            Vector push = a.getLocation().toVector().subtract(victim.getLocation().toVector());
            if (push.lengthSquared() > 0) a.setVelocity(push.normalize().multiply(1.1).setY(.4));
            fx(victim, Particle.EXPLOSION, Sound.ITEM_SHIELD_BLOCK);
        }

        Abilities.Type type = abilities.get(a);
        if (melee && weapon == Material.MACE) {
            if (type == Abilities.Type.MACE) {
                fx(victim, Particle.EXPLOSION, Sound.ITEM_MACE_SMASH_GROUND_HEAVY);
                for (Player near : victim.getLocation().getNearbyPlayers(4))
                    if (!near.equals(a) && !near.equals(victim)) near.setVelocity(new Vector(0, .8, 0));
            }
            maceCooldown(a);
        }
        if (blocked || type == null) return;

        if (type == Abilities.Type.SWORD && melee && weapon.name().endsWith("_SWORD")
                && swordHits.merge(a.getUniqueId(), 1, Integer::sum) % 4 == 0) {
            a.heal(2);
            fx(a, Particle.HEART, Sound.ENTITY_PLAYER_LEVELUP);
        }
        if (type == Abilities.Type.CROSSBOW && e.getDamager() instanceof AbstractArrow arrow
                && arrow.getWeapon() != null && arrow.getWeapon().getType() == Material.CROSSBOW
                && ready(a, "crossbow", 15)) {
            victim.getWorld().strikeLightningEffect(victim.getLocation());
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
        }
        boolean trident = e.getDamager() instanceof Trident || (melee && weapon == Material.TRIDENT);
        if (type == Abilities.Type.TRIDENT && trident && ready(a, "trident", 15)) {
            Vector pull = a.getLocation().toVector().subtract(victim.getLocation().toVector());
            if (pull.lengthSquared() > 0)
                Bukkit.getScheduler().runTask(plugin, () -> victim.setVelocity(pull.normalize().multiply(1.3).setY(.5)));
            fx(victim, Particle.ELECTRIC_SPARK, Sound.ITEM_TRIDENT_THUNDER);
        }
    }

    private void maceCooldown(Player p) {
        if (p.getInventory().getItemInMainHand().getType() != Material.MACE) return;
        int seconds = abilities.get(p) == Abilities.Type.MACE ? 30 : 60;
        cooldowns.put(p.getUniqueId() + "mace", System.currentTimeMillis() + seconds * 1000L);
        // einen Tick spaeter, damit der aktuelle Smash noch normal durchgeht
        Bukkit.getScheduler().runTask(plugin, () -> p.setCooldown(Material.MACE, seconds * 20));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void titan(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && abilities.get(p) == Abilities.Type.ARMOR
                && p.getHealth() - e.getFinalDamage() <= 8 && p.getHealth() > e.getFinalDamage()
                && ready(p, "titan", 60)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 200, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 0));
                fx(p, Particle.TOTEM_OF_UNDYING, Sound.BLOCK_BEACON_ACTIVATE);
            });
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void pearl(PlayerLaunchProjectileEvent e) {
        if (e.getProjectile() instanceof EnderPearl) {
            e.setCancelled(true);
            e.getPlayer().sendActionBar(Component.text("Enderperlen sind deaktiviert!", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void gapple(PlayerItemConsumeEvent e) {
        Material m = e.getItem().getType();
        if (m != Material.ENCHANTED_GOLDEN_APPLE) return;
        Player p = e.getPlayer();
        if (!ready(p, "gap", 60)) { e.setCancelled(true); return; }
        Bukkit.getScheduler().runTask(plugin, () -> p.setCooldown(m, 1200));
    }

    // Cooldowns ueberleben auch ein Relog
    @EventHandler
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        restore(p, "mace", Material.MACE);
        restore(p, "gap", Material.ENCHANTED_GOLDEN_APPLE);
    }

    private void restore(Player p, String key, Material m) {
        long left = cooldowns.getOrDefault(p.getUniqueId() + key, 0L) - System.currentTimeMillis();
        if (left > 0) p.setCooldown(m, (int) (left / 50));
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        var reason = e.getReason();
        boolean left = reason == PlayerQuitEvent.QuitReason.DISCONNECTED || reason == PlayerQuitEvent.QuitReason.TIMED_OUT;
        if (left && !Bukkit.isStopping() && tagged.containsKey(p.getUniqueId())) {
            p.setHealth(0);
            Bukkit.broadcast(Component.text(p.getName() + " hat sich im Kampf ausgeloggt!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void death(PlayerDeathEvent e) {
        tagged.remove(e.getPlayer().getUniqueId());
    }
}
