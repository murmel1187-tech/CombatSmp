package de.combatsmp;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.player.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import java.util.*;

public class Combat implements Listener {
    private final CombatSMP plugin;
    private final Abilities abilities;
    private final Map<UUID, Long> tagged = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private boolean lightning;
    private final Map<UUID, Long> launched = new HashMap<>();

    private final Teams teams;
    private record Fight(String enemy, long until) {}
    private final Map<String, Fight> fights = new HashMap<>();

    Combat(CombatSMP plugin, Abilities abilities, Teams teams) {
        this.teams = teams;
        this.plugin = plugin;
        this.abilities = abilities;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 20);
    }

    // Eine Seite ist ein Team oder ein einzelner Spieler ohne Team
    private String side(Player p) {
        String team = teams.teamOf(p);
        return team != null ? "team:" + team : p.getUniqueId().toString();
    }

    private boolean canFight(Player a, Player b) {
        long now = System.currentTimeMillis();
        fights.values().removeIf(f -> f.until() <= now);
        String x = side(a), y = side(b);
        Fight fx = fights.get(x), fy = fights.get(y);
        return (fx == null || fx.enemy().equals(y)) && (fy == null || fy.enemy().equals(x));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void thirdParty(EntityDamageByEntityEvent e) {
        Player a = attacker(e.getDamager());
        if (a == null || !(e.getEntity() instanceof Player victim) || a.equals(victim)) return;
        if (!canFight(a, victim)) {
            e.setCancelled(true);
            a.sendActionBar(Component.text("Nicht einmischen: hier laeuft ein anderer Fight!", NamedTextColor.GOLD));
        }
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

    boolean inCombat(Player p) {
        return tagged.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    private static boolean limited(Material m) {
        return m == Material.EXPERIENCE_BOTTLE || m == Material.COBWEB
                || m == Material.GOLDEN_APPLE || m == Material.ENCHANTED_GOLDEN_APPLE;
    }

    private void deny(Player p) {
        p.sendActionBar(Component.text("Im Kampf kannst du nicht nachfuellen!", NamedTextColor.RED));
    }

    @EventHandler(ignoreCancelled = true)
    public void noContainer(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p && inCombat(p)) { e.setCancelled(true); deny(p); }
    }

    @EventHandler(ignoreCancelled = true)
    public void noPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && inCombat(p) && limited(e.getItem().getItemStack().getType()))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void noCraft(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p && inCombat(p) && limited(e.getRecipe().getResult().getType())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void noBundle(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !inCombat(p)) return;
        ItemStack current = e.getCurrentItem();
        if (e.getCursor().getType().name().endsWith("BUNDLE")
                || current != null && current.getType().name().endsWith("BUNDLE")) {
            e.setCancelled(true);
            deny(p);
        }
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

        long until = System.currentTimeMillis() + 180_000;
        tagged.put(a.getUniqueId(), until);
        tagged.put(victim.getUniqueId(), until);
        // offene Kisten beim Kampfbeginn schliessen
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player p : new Player[]{a, victim})
                if (p.getOpenInventory().getType() != InventoryType.CRAFTING) p.closeInventory();
        });
        String x = side(a), y = side(victim);
        if (!x.equals(y)) {
            fights.put(x, new Fight(y, until));
            fights.put(y, new Fight(x, until));
        }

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
            if (type == Abilities.Type.MACE) shockwave(a, victim);
            maceCooldown(a);
        }
        if (blocked || type == null) return;

        if (type == Abilities.Type.SWORD && melee && weapon.name().endsWith("_SWORD")
                && !lightning && Math.random() < 0.15) {
            Bukkit.getScheduler().runTask(plugin, () -> strike(a, victim));
        }
        if (type == Abilities.Type.CROSSBOW && e.getDamager() instanceof AbstractArrow arrow
                && arrow.getWeapon() != null && arrow.getWeapon().getType() == Material.CROSSBOW
                && ready(a, "crossbow", 15)) {
            victim.getWorld().strikeLightningEffect(victim.getLocation());
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
        }
        if (type == Abilities.Type.TRIDENT && e.getDamager() instanceof Trident
                && Math.random() < 0.33 && ready(a, "trident", 15)) {
            tongue(a, victim);
        }
    }

    // 7 Schaden = 3,5 Herzen, ignoriert Ruestung
    private void strike(Player a, Player victim) {
        if (victim.isDead() || !victim.isOnline()) return;
        victim.getWorld().strikeLightningEffect(victim.getLocation());
        double damage = 7;
        double absorbed = Math.min(damage, victim.getAbsorptionAmount());
        victim.setAbsorptionAmount(victim.getAbsorptionAmount() - absorbed);
        damage -= absorbed;
        if (damage < victim.getHealth()) {
            victim.setHealth(victim.getHealth() - damage);
            victim.playHurtAnimation(0);
        } else {
            lightning = true;
            victim.setNoDamageTicks(0);
            victim.damage(1000, a);
            lightning = false;
        }
    }

    private void tongue(Player a, Player victim) {
        a.getWorld().playSound(a.getLocation(), Sound.ENTITY_FROG_TONGUE, 2, .8f);
        a.getWorld().playSound(a.getLocation(), Sound.ENTITY_FROG_AMBIENT, 2, 1);
        BlockDisplay tongue = a.getWorld().spawn(a.getEyeLocation(), BlockDisplay.class, d -> {
            d.setBlock(Material.PINK_CONCRETE.createBlockData());
            d.setPersistent(false);
            d.setTransformation(shape(0.01f, .25f));
        });
        BlockDisplay tip = a.getWorld().spawn(a.getEyeLocation(), BlockDisplay.class, d -> {
            d.setBlock(Material.PINK_WOOL.createBlockData());
            d.setPersistent(false);
            d.setTransformation(shape(.5f, .5f));
        });
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            @Override
            public void run() {
                if (++ticks > 16 || !a.isOnline() || !victim.isOnline() || victim.isDead()
                        || !a.getWorld().equals(victim.getWorld())) {
                    tongue.remove();
                    tip.remove();
                    cancel();
                    return;
                }
                var mouth = a.getEyeLocation().add(0, -.3, 0);
                Vector line = victim.getLocation().add(0, 1, 0).toVector().subtract(mouth.toVector());
                double length = line.length() * Math.min(1, ticks / 4.0); // Zunge schiesst raus
                if (length < .1) return;
                Vector dir = line.normalize();
                var base = mouth.clone().setDirection(dir);
                tongue.teleport(base);
                tongue.setTransformation(shape((float) length, .25f));
                tip.teleport(base.clone().add(dir.clone().multiply(length)));
                if (ticks >= 5 && ticks % 2 == 1) {
                    double distance = victim.getLocation().distance(a.getLocation());
                    if (distance > 2.5)
                        victim.setVelocity(a.getLocation().toVector().subtract(victim.getLocation().toVector())
                                .normalize().multiply(Math.min(1.6, .3 + distance * .08)).setY(.35));
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private static Transformation shape(float length, float width) {
        return new Transformation(new Vector3f(-width / 2, -width / 2, 0), new AxisAngle4f(),
                new Vector3f(width, width, length), new AxisAngle4f());
    }

    private void shockwave(Player a, Player victim) {
        var center = victim.getLocation();
        center.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, center, 2);
        center.getWorld().spawnParticle(Particle.CLOUD, center, 150, 3, .2, 3, .15);
        center.getWorld().playSound(center, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2, .7f);
        for (Player near : center.getNearbyPlayers(6)) {
            if (near.equals(a) || near.getGameMode() == GameMode.SPECTATOR) continue;
            String team = teams.teamOf(a);
            if (team != null && team.equals(teams.teamOf(near))) continue;
            if (!canFight(a, near)) continue;
            double closeness = 1 - Math.min(6, near.getLocation().distance(center)) / 6;
            double up = 0.92 + 0.45 * closeness; // ca. 5 bis 10 Bloecke
            launched.put(near.getUniqueId(), System.currentTimeMillis() + 8000);
            Bukkit.getScheduler().runTask(plugin, () -> near.setVelocity(new Vector(0, up, 0)));
        }
    }

    // Maces (und der Sturz nach der Schockwelle) toeten nie: Minimum 0,5 Herzen
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void maceDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player a) || !(e.getEntity() instanceof Player victim)) return;
        if (a.getInventory().getItemInMainHand().getType() != Material.MACE || e.getFinalDamage() <= 0) return;
        if (abilities.get(a) == Abilities.Type.MACE) {
            double damage = 2 * (1 + (int) (Math.random() * 8)); // 1-8 Herzen
            a.sendActionBar(Component.text("Mace: " + (int) (damage / 2) + " Herzen", NamedTextColor.GOLD));
            double absorbed = Math.min(damage, victim.getAbsorptionAmount());
            victim.setAbsorptionAmount(victim.getAbsorptionAmount() - absorbed);
            keepAlive(victim, damage - absorbed);
            e.setDamage(0);
        } else if (e.getFinalDamage() > victim.getHealth() - 1) {
            victim.setAbsorptionAmount(0);
            keepAlive(victim, victim.getHealth());
            e.setDamage(0);
        }
    }

    private void keepAlive(Player p, double damage) {
        p.setHealth(Math.max(Math.min(1, p.getHealth()), p.getHealth() - damage));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void shockFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) return;
        Long until = launched.remove(p.getUniqueId());
        if (until != null && until > System.currentTimeMillis() && e.getFinalDamage() > p.getHealth() - 1) {
            keepAlive(p, p.getHealth());
            e.setDamage(0);
        }
    }

    private void maceCooldown(Player p) {
        if (p.getInventory().getItemInMainHand().getType() != Material.MACE) return;
        int seconds = 60;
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
        if (!ready(p, "gap", 180)) { e.setCancelled(true); return; }
        Bukkit.getScheduler().runTask(plugin, () -> p.setCooldown(m, 3600));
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
        Player dead = e.getPlayer();
        tagged.remove(dead.getUniqueId());
        // Fight vorbei, wenn von dieser Seite keiner mehr kaempft
        String s = side(dead);
        boolean stillFighting = Bukkit.getOnlinePlayers().stream()
                .anyMatch(p -> tagged.containsKey(p.getUniqueId()) && side(p).equals(s));
        if (!stillFighting) {
            fights.remove(s);
            fights.values().removeIf(f -> f.enemy().equals(s));
        }
    }
}
