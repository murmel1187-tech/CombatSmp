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
import org.bukkit.entity.Display;

public class Combat implements Listener, org.bukkit.command.CommandExecutor {
    private final Map<UUID, Long> draws = new HashMap<>(); // Zustimmung gilt 60s
    private final CombatSMP plugin;
    private final Abilities abilities;
    private final Map<UUID, Long> tagged = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private boolean lightning;
    private final Map<UUID, Long> stunned = new HashMap<>(); // Zeitfenster nach dem Stun
    private final Map<UUID, Boolean> smash = new HashMap<>();
    private final Map<UUID, Long> invincible = new HashMap<>();
    private final Map<UUID, Long> frozen = new HashMap<>();
    private final Map<UUID, Float> charge = new HashMap<>();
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
            a.sendActionBar(Component.text("Stay out: that's someone else's fight!", NamedTextColor.GOLD));
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        tagged.entrySet().removeIf(en -> {
            Player p = Bukkit.getPlayer(en.getKey());
            long left = (en.getValue() - now + 999) / 1000;
            if (p != null) p.sendActionBar(left > 0
                    ? Component.text("⚔ In combat: " + left + "s", NamedTextColor.RED)
                    : Component.text("✔ No longer in combat", NamedTextColor.GREEN));
            return left <= 0;
        });
    }

    boolean inCombat(Player p) {
        return tagged.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    // /draw: der Kampf endet erst, wenn alle Beteiligten zugestimmt haben
    @Override
    public boolean onCommand(org.bukkit.command.CommandSender s, org.bukkit.command.Command c,
                             String label, String[] args) {
        if (!(s instanceof Player p)) return true;
        if (!inCombat(p)) {
            p.sendMessage(Component.text("You're not in combat.", NamedTextColor.RED));
            return true;
        }
        long now = System.currentTimeMillis();
        draws.values().removeIf(t -> t <= now);
        draws.put(p.getUniqueId(), now + 60_000);

        String mine = side(p);
        Fight fight = fights.get(mine);
        String enemy = fight != null ? fight.enemy() : mine;
        List<Player> involved = new ArrayList<>();
        for (Player other : Bukkit.getOnlinePlayers())
            if (inCombat(other) && (side(other).equals(mine) || side(other).equals(enemy))) involved.add(other);
        long yes = involved.stream().filter(o -> draws.containsKey(o.getUniqueId())).count();

        if (yes < involved.size()) {
            for (Player o : involved)
                o.sendMessage(Component.text(p.getName() + " wants a draw (" + yes + "/" + involved.size()
                        + "). Type /draw within 60s to agree.", NamedTextColor.YELLOW));
            return true;
        }
        fights.remove(mine);
        fights.remove(enemy);
        for (Player o : involved) {
            tagged.remove(o.getUniqueId());
            draws.remove(o.getUniqueId());
            o.sendMessage(Component.text("✔ Draw! You're out of combat.", NamedTextColor.GREEN));
        }
        return true;
    }

    private static boolean limited(Material m) {
        return m == Material.EXPERIENCE_BOTTLE || m == Material.COBWEB
                || m == Material.GOLDEN_APPLE || m == Material.ENCHANTED_GOLDEN_APPLE;
    }

    private void deny(Player p) {
        p.sendActionBar(Component.text("You can't restock while in combat!", NamedTextColor.RED));
    }

    // Kisten und Graeber sind offen, nur limitierte Items duerfen nicht raus
    @EventHandler(ignoreCancelled = true)
    public void noRefill(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !inCombat(p)) return;
        if (e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        ItemStack current = e.getCurrentItem();
        boolean fromTop = e.getClickedInventory() == e.getView().getTopInventory()
                && current != null && limited(current.getType());
        boolean collect = e.getClick() == ClickType.DOUBLE_CLICK && limited(e.getCursor().getType());
        if (fromTop || collect) { e.setCancelled(true); deny(p); }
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
                && isSmash(p) && p.hasCooldown(Material.MACE)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) {
            Player p = attacker(e.getDamager());
            if (p != null && e.getEntity() instanceof LivingEntity mob && !(mob instanceof ArmorStand)) {
                offense(p, mob, e);
                if (e.getDamager() instanceof Player) maceCooldown(p);
            }
            return;
        }
        Player a = attacker(e.getDamager());
        if (a == null || a.equals(victim)) return;

        draws.remove(a.getUniqueId()); // wer weiter angreift, zieht sein /draw zurueck
        long until = System.currentTimeMillis() + 180_000;
        tagged.put(a.getUniqueId(), until);
        tagged.put(victim.getUniqueId(), until);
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
            stunned.put(victim.getUniqueId(), System.currentTimeMillis() + 1000);
            fx(victim, Particle.CRIT, Sound.ITEM_SHIELD_BREAK);
        }

        Abilities.Type type = abilities.get(a);
        if (melee && weapon == Material.MACE) {
            maceCooldown(a);
        }
        // Treffer direkt nach dem Stun: normal hoch fliegen (0.4 wie ein normaler Schlag)
        if (!blocked && melee && stunned.getOrDefault(victim.getUniqueId(), 0L) > System.currentTimeMillis()) {
            stunned.remove(victim.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                Vector v = victim.getVelocity();
                if (v.getY() < 0.4) victim.setVelocity(v.setY(0.4));
            });
        }
        if (!blocked) offense(a, victim, e);
    }

    private void offense(Player a, LivingEntity victim, EntityDamageByEntityEvent e) {
        Abilities.Type type = abilities.get(a);
        if (type == null) return;
        boolean melee = e.getDamager() instanceof Player;
        Material weapon = a.getInventory().getItemInMainHand().getType();

        if (type == Abilities.Type.MACE && melee && weapon == Material.MACE && isSmash(a)) shockwave(a, victim);
        if (type == Abilities.Type.SWORD && melee && weapon.name().endsWith("_SWORD")
                && !lightning && Math.random() < 0.12) {
            a.sendActionBar(Component.text("⚡ Stormblade! ⚡", NamedTextColor.AQUA));
            Bukkit.getScheduler().runTask(plugin, () -> strike(a, victim));
        }
        if (type == Abilities.Type.CROSSBOW && e.getDamager() instanceof AbstractArrow arrow
                && arrow.getWeapon() != null && arrow.getWeapon().getType() == Material.CROSSBOW
                && Math.random() < 0.20) {
            meteor(a, victim);
        }
        if (type == Abilities.Type.AXE && melee && weapon.name().endsWith("_AXE")
                && charge.getOrDefault(a.getUniqueId(), 0f) >= 0.99f && Math.random() < 0.12) {
            freeze(victim);
        }
    }

    // Eigener Blitz: gezackter Strahl mit Aesten, zweimal aufflackernd
    private void bolt(Location target) {
        World w = target.getWorld();
        w.strikeLightningEffect(target);
        w.playSound(target, Sound.ITEM_TRIDENT_THUNDER, 2, .6f);
        w.playSound(target, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 2, .8f);
        Runnable flash = () -> {
            List<BlockDisplay> parts = new ArrayList<>();
            Location from = target.clone().add(0, 14, 0);
            for (int i = 1; i <= 8; i++) {
                Location to = target.clone().add(jitter(i), 14 - i * 1.75, jitter(i));
                segment(parts, from, to, .22f);
                if (i % 2 == 0 && i < 8)
                    segment(parts, to, to.clone().add(jitter(0) * 2.5, -1.5, jitter(0) * 2.5), .09f);
                from = to;
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> parts.forEach(Entity::remove), 4);
        };
        flash.run();
        Bukkit.getScheduler().runTaskLater(plugin, flash, 6);
        w.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(0, 1, 0), 120, .5, 1, .5, .6);
        w.spawnParticle(Particle.END_ROD, target.clone().add(0, .2, 0), 40, .2, .1, .2, .25);
        for (int i = 0; i < 40; i++) {
            double angle = Math.PI * 2 * i / 40;
            w.spawnParticle(Particle.SOUL_FIRE_FLAME, target.getX(), target.getY() + .15, target.getZ(),
                    0, Math.cos(angle), 0, Math.sin(angle), .3);
        }
    }

    // der letzte Punkt (i = 8) trifft genau das Ziel
    private static double jitter(int i) {
        return i == 8 ? 0 : (Math.random() - .5) * 1.4;
    }

    private void segment(List<BlockDisplay> parts, Location from, Location to, float width) {
        Vector line = to.toVector().subtract(from.toVector());
        Location base = from.clone().setDirection(line);
        for (int layer = 0; layer < 2; layer++) {
            Material material = layer == 0 ? Material.SEA_LANTERN : Material.LIGHT_BLUE_STAINED_GLASS;
            float size = layer == 0 ? width : width * 2.4f;
            parts.add(from.getWorld().spawn(base, BlockDisplay.class, d -> {
                d.setBlock(material.createBlockData());
                d.setBrightness(new Display.Brightness(15, 15));
                d.setPersistent(false);
                d.setTransformation(shape((float) line.length(), size));
            }));
        }
    }

    private void strike(Player a, LivingEntity victim) {
        if (victim.isDead() || !victim.isValid()) return;
        bolt(victim.getLocation());
        trueDamage(a, victim, 4); // 2 Herzen
    }

    // Schaden, der Ruestung ignoriert
    private void trueDamage(Player a, LivingEntity victim, double damage) {
        if (victim.isDead() || !victim.isValid() || invincible(victim) || invincible(a)) return;
        if (victim instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || !canFight(a, p))) return;
        double absorbed = Math.min(damage, victim.getAbsorptionAmount());
        victim.setAbsorptionAmount(victim.getAbsorptionAmount() - absorbed);
        damage -= absorbed;
        if (damage < victim.getHealth()) {
            victim.setHealth(victim.getHealth() - damage);
            victim.playHurtAnimation(0);
            if (victim instanceof Player p) activateTitan(p, p.getHealth());
        } else {
            lightning = true;
            victim.setNoDamageTicks(0);
            victim.damage(1000, a);
            lightning = false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void tridentHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof Trident t) || !(t.getShooter() instanceof Player a)
                || !(e.getHitEntity() instanceof LivingEntity victim) || victim instanceof ArmorStand
                || victim.equals(a) || abilities.get(a) != Abilities.Type.TRIDENT) return;
        if (victim instanceof Player p && (!canFight(a, p)
                || teams.teamOf(a) != null && teams.teamOf(a).equals(teams.teamOf(p)))) return;
        if (Math.random() < 0.50) tongue(a, victim);
    }

    // ---------- Reach-Schutz ----------
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void reach(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || !(e.getDamager() instanceof Player a)
                || a.getGameMode() == GameMode.CREATIVE
                || a.getInventory().getItemInMainHand().getType().name().endsWith("_SPEAR")) return;
        var box = e.getEntity().getBoundingBox();
        Vector eye = a.getEyeLocation().toVector();
        Vector closest = new Vector(
                Math.max(box.getMinX(), Math.min(eye.getX(), box.getMaxX())),
                Math.max(box.getMinY(), Math.min(eye.getY(), box.getMaxY())),
                Math.max(box.getMinZ(), Math.min(eye.getZ(), box.getMaxZ())));
        if (eye.distance(closest) > 3.3) e.setCancelled(true); // 3.0 + 0.3 Lag-Toleranz
    }

    private boolean isSmash(Player p) {
        return smash.getOrDefault(p.getUniqueId(), false);
    }

    private void tongue(Player a, LivingEntity victim) {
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
                if (++ticks > 16 || !a.isOnline() || !victim.isValid() || victim.isDead()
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

    private void earthWave(Location center) {
        World w = center.getWorld();
        var below = center.clone().subtract(0, .5, 0).getBlock();
        var ground = below.getType().isSolid() ? below.getBlockData() : Material.DIRT.createBlockData();
        for (int r = 1; r <= 6; r++) {
            final int radius = r;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (int i = 0; i < radius * 5; i++) {
                    double angle = Math.PI * 2 * i / (radius * 5);
                    Location spot = center.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                    spot.setYaw((float) (Math.random() * 360));
                    spot.setPitch(0);
                    w.spawnParticle(Particle.BLOCK, spot.clone().add(0, .3, 0), 8, .2, .4, .2, ground);
                    BlockDisplay chunk = w.spawn(spot, BlockDisplay.class, d -> {
                        d.setBlock(ground);
                        d.setPersistent(false);
                        d.setTeleportDuration(4);
                        d.setTransformation(shape(.4f, .4f));
                    });
                    Bukkit.getScheduler().runTaskLater(plugin,
                            () -> chunk.teleport(spot.clone().add(0, .6 + Math.random() * .8, 0)), 2);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> chunk.teleport(spot), 7);
                    Bukkit.getScheduler().runTaskLater(plugin, chunk::remove, 12);
                }
            }, r);
        }
    }

    private void shockwave(Player a, LivingEntity hit) {
        var center = hit.getLocation();
        center.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, center, 2);
        earthWave(center.clone());
        center.getWorld().playSound(center, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2, .7f);
        for (LivingEntity near : center.getNearbyLivingEntities(6)) {
            if (near.equals(a) || near instanceof ArmorStand) continue;
            if (near instanceof Player other) {
                String team = teams.teamOf(a);
                if (other.getGameMode() == GameMode.SPECTATOR || !canFight(a, other)
                        || team != null && team.equals(teams.teamOf(other))) continue;
            }
            double closeness = 1 - Math.min(6, near.getLocation().distance(center)) / 6;
            double up = 0.92 + 0.45 * closeness; // ca. 5 bis 10 Bloecke
            launched.put(near.getUniqueId(), System.currentTimeMillis() + 8000);
            Bukkit.getScheduler().runTask(plugin, () -> near.setVelocity(new Vector(0, up, 0)));
        }
    }

    // Normale Maces und der Sturz nach der Schockwelle toeten nie, Earthquake schon
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void maceDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player a) || !(e.getEntity() instanceof Player victim)) return;
        if (a.getInventory().getItemInMainHand().getType() != Material.MACE || e.getFinalDamage() <= 0) return;
        if (abilities.get(a) == Abilities.Type.MACE && isSmash(a)) {
            double damage = 2 * (4 + (int) (Math.random() * 5)); // 4-8 Herzen
            a.sendActionBar(Component.text("Mace: " + (int) (damage / 2) + " hearts", NamedTextColor.GOLD));
            if (damage >= victim.getHealth() + victim.getAbsorptionAmount()) {
                e.setDamage(10_000); // toedlich, Totems funktionieren weiterhin
            } else {
                double absorbed = Math.min(damage, victim.getAbsorptionAmount());
                victim.setAbsorptionAmount(victim.getAbsorptionAmount() - absorbed);
                victim.setHealth(victim.getHealth() - (damage - absorbed));
                e.setDamage(0);
            }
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
        if (p.getInventory().getItemInMainHand().getType() != Material.MACE || !isSmash(p)) return;
        int seconds = abilities.get(p) == Abilities.Type.MACE ? 30 : 60;
        cooldowns.put(p.getUniqueId() + "mace", System.currentTimeMillis() + seconds * 1000L);
        // einen Tick spaeter, damit der aktuelle Smash noch normal durchgeht
        Bukkit.getScheduler().runTask(plugin, () -> p.setCooldown(Material.MACE, seconds * 20));
    }

    // ---------- Titan ----------
    private boolean invincible(Entity entity) {
        return invincible.getOrDefault(entity.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void titanBlock(EntityDamageEvent e) {
        var cause = e.getCause();
        if (invincible(e.getEntity()) && cause != EntityDamageEvent.DamageCause.VOID
                && cause != EntityDamageEvent.DamageCause.KILL) e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent by) {
            Player a = attacker(by.getDamager());
            if (a != null && invincible(a)) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void titan(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && p.getHealth() > e.getFinalDamage())
            activateTitan(p, p.getHealth() - e.getFinalDamage());
    }

    private void activateTitan(Player p, double healthAfter) {
        if (healthAfter > 8 || abilities.get(p) != Abilities.Type.ARMOR || !ready(p, "titan", 180)) return;
        invincible.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);
        p.sendMessage(Component.text("Titan: invincible for 10s, but you can't attack!", NamedTextColor.GOLD));
        fx(p, Particle.TOTEM_OF_UNDYING, Sound.BLOCK_BEACON_ACTIVATE);
        crackArmor(p);
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            @Override
            public void run() {
                if (!p.isOnline() || !invincible(p)) { cancel(); return; }
                double angle = ticks++ * .5;
                for (int i = 0; i < 3; i++) {
                    double a = angle + i * Math.PI * 2 / 3;
                    p.getWorld().spawnParticle(Particle.END_ROD,
                            p.getLocation().add(Math.cos(a), 1 + Math.sin(angle) * .7, Math.sin(a)), 1, 0, 0, 0, 0);
                }
            }
        }.runTaskTimer(plugin, 1, 2);
    }

    private void crackArmor(Player p) {
        ItemStack[] armor = p.getInventory().getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            ItemStack piece = armor[i];
            if (piece == null || !(piece.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable meta)
                    || meta.isUnbreakable()) continue;
            int max = meta.hasMaxDamage() ? meta.getMaxDamage() : piece.getType().getMaxDurability();
            if (max <= 0) continue;
            if (meta.getDamage() + 25 >= max) armor[i] = null;
            else {
                meta.setDamage(meta.getDamage() + 25);
                piece.setItemMeta(meta);
            }
        }
        p.getInventory().setArmorContents(armor);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.5f, .8f);
    }

    // ---------- Frostbite ----------
    @EventHandler(ignoreCancelled = true)
    public void charge(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        charge.put(p.getUniqueId(), p.getAttackCooldown());
        // Earthquake: jede Fallhoehe zaehlt, nur nicht im Stehen
        float minFall = abilities.get(p) == Abilities.Type.MACE ? 0f : 1.5f;
        smash.put(p.getUniqueId(), p.getFallDistance() > minFall && !p.isGliding());
    }

    private void freeze(LivingEntity victim) {
        if (isFrozen(victim)) return;
        iceBlock(victim);
        frozen.put(victim.getUniqueId(), System.currentTimeMillis() + 2000);
        if (victim instanceof Player p) {
            p.clearActiveItem(); // bricht Essen und Blocken ab
            p.closeInventory();
            p.sendActionBar(Component.text("❄ Frozen! ❄", NamedTextColor.AQUA));
        }
        victim.setFreezeTicks(victim.getMaxFreezeTicks());
        if (!(victim instanceof Player)) victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 9));
        var w = victim.getWorld();
        w.spawnParticle(Particle.SNOWFLAKE, victim.getLocation().add(0, 1, 0), 80, .4, .8, .4, .05);
        w.spawnParticle(Particle.BLOCK, victim.getLocation().add(0, 1, 0), 60, .3, .6, .3,
                Material.BLUE_ICE.createBlockData());
        w.playSound(victim.getLocation(), Sound.BLOCK_GLASS_BREAK, 1, .6f);
        Bukkit.getScheduler().runTask(plugin, () -> victim.setVelocity(new Vector()));
    }

    // Eisblock um das Ziel, zersplittert am Ende
    private void iceBlock(LivingEntity victim) {
        float width = (float) Math.max(1.0, victim.getWidth() + .4);
        float height = (float) victim.getHeight() + .25f;
        Location spawn = victim.getLocation();
        spawn.setYaw(0);
        spawn.setPitch(0);
        BlockDisplay ice = victim.getWorld().spawn(spawn, BlockDisplay.class, d -> {
            d.setBlock(Material.ICE.createBlockData());
            d.setPersistent(false);
            d.setTeleportDuration(1);
            d.setTransformation(new Transformation(new Vector3f(-width / 2, 0, -width / 2), new AxisAngle4f(),
                    new Vector3f(width, height, width), new AxisAngle4f()));
        });
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            @Override
            public void run() {
                if (++ticks < 40 && victim.isValid() && !victim.isDead()) {
                    Location at = victim.getLocation();
                    at.setYaw(0);
                    at.setPitch(0);
                    ice.teleport(at);
                    return;
                }
                cancel();
                Location middle = ice.getLocation().add(0, height / 2, 0);
                ice.remove();
                middle.getWorld().spawnParticle(Particle.BLOCK, middle, 90, .4, height / 3, .4,
                        Material.ICE.createBlockData());
                middle.getWorld().playSound(middle, Sound.BLOCK_GLASS_BREAK, 1.5f, .9f);
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private boolean isFrozen(Entity entity) {
        return frozen.getOrDefault(entity.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    // Eingefroren = gar nichts machen
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenUse(PlayerInteractEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenEat(PlayerItemConsumeEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenDrop(PlayerDropItemEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenSwap(PlayerSwapHandItemsEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenBreak(org.bukkit.event.block.BlockBreakEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenClick(InventoryClickEvent e) { if (isFrozen(e.getWhoClicked())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenShoot(PlayerLaunchProjectileEvent e) { if (isFrozen(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenHit(EntityDamageByEntityEvent e) { if (isFrozen(e.getDamager())) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.LOWEST)
    public void frozenBow(EntityShootBowEvent e) { if (isFrozen(e.getEntity())) e.setCancelled(true); }

    // ---------- Bulwark ----------
    @EventHandler(priority = EventPriority.NORMAL)
    public void bulwark(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamager() instanceof LivingEntity a)) return;
        if (!victim.isBlocking() || abilities.get(victim) != Abilities.Type.SHIELD) return;
        if (a instanceof Player p && (!canFight(p, victim)
                || teams.teamOf(p) != null && teams.teamOf(p).equals(teams.teamOf(victim)))) return;
        Vector away = a.getLocation().toVector().subtract(victim.getLocation().toVector()).setY(0);
        // nur von vorne, so wie das Schild auch blockt
        if (away.lengthSquared() == 0 || victim.getLocation().getDirection().setY(0).dot(away) <= 0) return;
        if (Math.random() >= 0.33) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            a.setVelocity(away.normalize().multiply(1.6).setY(.5));
            a.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 3));
        });
        fx(victim, Particle.EXPLOSION, Sound.ITEM_SHIELD_BLOCK);
        victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1, .7f);
    }

    @EventHandler(ignoreCancelled = true)
    public void frozenMove(PlayerMoveEvent e) {
        if (frozen.getOrDefault(e.getPlayer().getUniqueId(), 0L) <= System.currentTimeMillis()) return;
        var from = e.getFrom();
        var to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        var stay = from.clone();
        stay.setYaw(to.getYaw());
        stay.setPitch(to.getPitch());
        e.setTo(stay);
    }

    // ---------- Meteor ----------
    private void meteor(Player a, LivingEntity victim) {
        a.sendActionBar(Component.text("☄ Meteor! ☄", NamedTextColor.GOLD));
        World w = victim.getWorld();
        Location start = a.getEyeLocation().add(a.getLocation().getDirection().multiply(1.2)).add(0, 1.2, 0);
        Material[] blocks = {Material.MAGMA_BLOCK, Material.BLACKSTONE, Material.SHROOMLIGHT,
                Material.BLACKSTONE, Material.MAGMA_BLOCK, Material.NETHERRACK};
        List<BlockDisplay> rock = new ArrayList<>();
        for (int i = 0; i < blocks.length; i++) {
            Material m = blocks[i];
            float size = i < 3 ? 1.0f - i * .1f : .35f; // Kern und kreisende Brocken
            rock.add(w.spawn(start, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setBrightness(new Display.Brightness(15, 15));
                d.setPersistent(false);
                d.setTeleportDuration(2);
                d.setTransformation(new Transformation(new Vector3f(-size / 2), new AxisAngle4f(),
                        new Vector3f(size), new AxisAngle4f()));
            }));
        }
        w.playSound(start, Sound.ENTITY_BLAZE_SHOOT, 3, .5f);
        w.playSound(start, Sound.ITEM_FIRECHARGE_USE, 3, .6f);
        w.spawnParticle(Particle.FLAME, start, 80, .3, .3, .3, .2);
        int duration = (int) Math.max(12, Math.min(35, start.distance(victim.getLocation())));
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            Location target = victim.getLocation().add(0, 1, 0);
            @Override
            public void run() {
                if (victim.isValid() && victim.getWorld().equals(w)) target = victim.getLocation().add(0, 1, 0);
                double progress = ++ticks / (double) duration;
                Location now = start.clone().add(target.toVector().subtract(start.toVector()).multiply(progress));
                now.add(0, Math.sin(Math.PI * progress) * 3, 0); // Bogen
                for (int i = 0; i < rock.size(); i++) {
                    Location l = now.clone();
                    if (i >= 3) {
                        double angle = ticks * .7 + i * 2.1;
                        l.add(Math.cos(angle), Math.sin(angle * 1.3) * .7, Math.sin(angle));
                    }
                    l.setYaw(ticks * 28 + i * 40);
                    l.setPitch(ticks * 17 + i * 30);
                    rock.get(i).teleport(l);
                }
                for (int i = 0; i < 2; i++) {
                    double angle = ticks * .9 + i * Math.PI;
                    w.spawnParticle(Particle.SOUL_FIRE_FLAME,
                            now.clone().add(Math.cos(angle) * .9, Math.sin(angle) * .9, 0), 3, .05, .05, .05, 0);
                }
                w.spawnParticle(Particle.FLAME, now, 30, .35, .35, .35, .03);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, now, 3, .2, .2, .2, .01);
                w.spawnParticle(Particle.LAVA, now, 3);
                if (ticks < duration) return;
                cancel();
                rock.forEach(Entity::remove);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, target, 2);
                w.spawnParticle(Particle.FLAME, target, 200, .3, .3, .3, .4);
                w.spawnParticle(Particle.LAVA, target, 40, .8, .3, .8);
                w.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 2, .6f);
                trueDamage(a, victim, 4); // 2 Herzen
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    @EventHandler(ignoreCancelled = true)
    public void pearl(PlayerLaunchProjectileEvent e) {
        if (e.getProjectile() instanceof EnderPearl) {
            e.setCancelled(true);
            e.getPlayer().sendActionBar(Component.text("Ender pearls are disabled!", NamedTextColor.RED));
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
            Bukkit.broadcast(Component.text(p.getName() + " logged out during combat!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void death(PlayerDeathEvent e) {
        Player dead = e.getPlayer();
        tagged.remove(dead.getUniqueId());
        draws.remove(dead.getUniqueId());
        // Fight vorbei, wenn von dieser Seite keiner mehr kaempft
        String s = side(dead);
        boolean stillFighting = Bukkit.getOnlinePlayers().stream()
                .anyMatch(p -> tagged.containsKey(p.getUniqueId()) && side(p).equals(s));
        Fight fight = fights.get(s);
        if (!stillFighting && fight != null) {
            fights.remove(s);
            fights.remove(fight.enemy());
            // Gegnerteam ist ausgeloescht: Sieger sind sofort raus aus dem Combat
            for (Player winner : Bukkit.getOnlinePlayers()) {
                if (!side(winner).equals(fight.enemy()) || tagged.remove(winner.getUniqueId()) == null) continue;
                winner.sendActionBar(Component.text("✔ Fight won, you're out of combat!", NamedTextColor.GREEN));
                winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
            }
        }
    }
}
