package de.combatsmp;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import java.time.Duration;
import java.util.*;

public class Abilities implements Listener, CommandExecutor {
    enum Type {
        MACE("Earthquake", "Mace smash from above: earth shockwave, 4-8 hearts, can kill, only 30s cooldown."),
        SWORD("Stormblade", "12% chance per sword hit: lightning dealing 2 hearts, ignoring armor."),
        SHIELD("Bulwark", "Unbreakable shield. 33% chance when blocking: attacker is launched and gets Slowness IV for 2s."),
        CROSSBOW("Meteor", "20% chance per crossbow hit: fire a meteor dealing 2 extra hearts."),
        TRIDENT("Frog Tongue", "50% chance on a trident throw hit: pull your enemy in with a frog tongue."),
        ARMOR("Titan", "Low health: invincible for 10s but no attacking. Costs 25 armor durability (3min cooldown)."),
        AXE("Frostbite", "12% chance on a fully charged axe hit: freeze your enemy for 2s.");

        final String title, info;
        Type(String t, String d) { title = t; info = d; }
    }

    private static final NamespacedKey KEY = new NamespacedKey("combatsmp", "ability");
    private final CombatSMP plugin;
    private final YamlConfiguration data;
    private final Set<UUID> rolling = new HashSet<>();
    Combat combat;

    Abilities(CombatSMP plugin) {
        this.plugin = plugin;
        data = plugin.load("abilities.yml");
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(p -> { shields(p); tridents(p); }), 10, 10);
    }

    private static final NamespacedKey SHIELD_MARK = new NamespacedKey("combatsmp", "bulwark_shield");

    private void shields(Player p) {
        boolean owner = get(p) == Type.SHIELD;
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            if (item == null || item.getType() != Material.SHIELD) continue;
            var meta = item.getItemMeta();
            if (meta.getPersistentDataContainer().has(SHIELD_MARK) == owner) continue;
            if (owner) meta.getPersistentDataContainer().set(SHIELD_MARK, PersistentDataType.BOOLEAN, true);
            else meta.getPersistentDataContainer().remove(SHIELD_MARK);
            meta.setItemModel(owner ? SHIELD_MARK : null);
            meta.setUnbreakable(owner);
            item.setItemMeta(meta);
            p.getInventory().setItem(i, item);
        }
    }

    static final NamespacedKey FROG = new NamespacedKey("combatsmp", "frog_trident");

    // Frosch-Modell nur auf Dreizacken von Spielern mit der Ability
    private void tridents(Player p) {
        boolean owner = get(p) == Type.TRIDENT;
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            if (item == null || item.getType() != Material.TRIDENT) continue;
            var meta = item.getItemMeta();
            boolean marked = meta.hasItemModel() && FROG.equals(meta.getItemModel());
            if (marked == owner) continue;
            meta.setItemModel(owner ? FROG : null);
            item.setItemMeta(meta);
            p.getInventory().setItem(i, item);
        }
    }

    Type get(Player p) {
        String s = data.getString(p.getUniqueId().toString());
        if (s == null) s = p.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        return s == null ? null : Type.valueOf(s);
    }

    private void set(Player p, Type t) {
        data.set(p.getUniqueId().toString(), t.name());
        plugin.save(data, "abilities.yml");
        p.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, t.name());
    }

    // Zufaellig wuerfeln; beim Reroll immer eine andere Faehigkeit
    boolean roll(Player p, boolean reroll) {
        if (rolling.contains(p.getUniqueId())) return false;
        if (reroll && combat.inCombat(p)) {
            p.sendMessage(Component.text("You can't reroll during combat.", NamedTextColor.RED));
            return false;
        }
        List<Type> pool = new ArrayList<>(List.of(Type.values()));
        String path = "history." + p.getUniqueId();
        List<String> had = data.getStringList(path);
        Type current = get(p);
        if (current != null && !had.contains(current.name())) had.add(current.name());
        pool.removeIf(t -> had.contains(t.name()));
        if (pool.isEmpty()) { // alle gehabt: von vorne, aber nicht dieselbe
            had.clear();
            if (current != null) had.add(current.name());
            pool = new ArrayList<>(List.of(Type.values()));
            pool.remove(current);
        }
        Type result = pool.get((int) (Math.random() * pool.size()));
        had.add(result.name());
        data.set(path, had);
        set(p, result); // sofort speichern, damit Ausloggen nicht neu wuerfelt
        animate(p, result, reroll);
        return true;
    }

    private void animate(Player p, Type result, boolean reroll) {
        rolling.add(p.getUniqueId());
        p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 100, 0, false, false));
        p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, .6f, 1.4f);

        // Ein eigener Geist pro Ability
        List<List<Display>> ghosts = new ArrayList<>();
        List<double[]> paths = new ArrayList<>();
        for (Type t : Type.values()) {
            ghosts.add(ghost(p.getLocation(), t));
            paths.add(new double[]{Math.random(), Math.random(), Math.random(), Math.random()});
        }
        p.playSound(p.getLocation(), Sound.PARTICLE_SOUL_ESCAPE, 2, .8f);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks++;
                if (!p.isOnline() || p.isDead()) { stop(); return; }
                var center = p.getLocation().add(0, 1, 0);

                // zwei Partikel-Spiralen
                for (int i = 0; i < 2; i++) {
                    double a = ticks * .35 + i * Math.PI;
                    var point = p.getLocation().add(Math.cos(a) * 1.2, (ticks % 40) / 18.0, Math.sin(a) * 1.2);
                    p.getWorld().spawnParticle(Particle.END_ROD, point, 2, 0, 0, 0, .01);
                    p.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, point, 3, .1, .1, .1, .01);
                }
                p.getWorld().spawnParticle(Particle.PORTAL, center, 20, .3, .5, .3, .8);

                // Geister jagen im Kreis: Kopf voraus, Schweif folgt der Kurve
                for (int i = 0; i < ghosts.size(); i++) {
                    double[] r = paths.get(i);
                    List<Display> parts = ghosts.get(i);
                    Location base = p.getLocation();
                    for (int k = 0; k <= TAIL; k++) {
                        double time = ticks - k * 1.4;
                        Location spot = orbit(base, r, i, time);
                        spot.setDirection(orbit(base, r, i, time + 1).toVector().subtract(spot.toVector()));
                        if (k == 0) {
                            for (int j = TAIL; j < parts.size(); j++) parts.get(j).teleport(spot);
                        } else parts.get(k - 1).teleport(spot);
                    }
                }

                // Gluecksrad: Logos wechseln immer langsamer
                if (ticks <= 70 && ticks % (ticks < 40 ? 3 : 7) == 0) {
                    Type shown = Type.values()[(int) (Math.random() * Type.values().length)];
                    logo(p, shown, Component.text("???", NamedTextColor.GRAY), 15);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, .7f, .8f + ticks / 70f);
                }
                if (ticks == 75) {
                    logo(p, result, Component.text(result.title, NamedTextColor.GOLD), 50);
                    p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, center, 150, .4, .6, .4, .5);
                    p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
                    p.sendMessage(Component.text("✦ Your ability: " + result.title, NamedTextColor.GOLD));
                    p.sendMessage(Component.text(result.info, NamedTextColor.GRAY));
                }
                if (ticks >= 100) stop();
            }

            private void stop() {
                cancel();
                ghosts.forEach(g -> g.forEach(Entity::remove));
                rolling.remove(p.getUniqueId());
                if (p.isOnline()) {
                    p.removePotionEffect(PotionEffectType.LEVITATION);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 120, 0, false, false));
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private void logo(Player p, Type t, Component name, int stayTicks) {
        Component icon = Component.text(String.valueOf((char) ('\uE010' + t.ordinal())), NamedTextColor.WHITE)
                .font(Key.key("combatsmp", "icons"));
        p.showTitle(Title.title(icon, name,
                Title.Times.times(Duration.ZERO, Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(300))));
    }

    private static final int TAIL = 12;

    // Punkt auf der Kreisbahn eines Geists
    private static Location orbit(Location base, double[] r, int i, double t) {
        double dir = i % 2 == 0 ? 1 : -1;
        double a = dir * t * (.11 + r[0] * .06) + r[1] * Math.PI * 2;
        double radius = 2.0 + r[2] * 1.4;
        double height = .4 + r[3] * 1.6 + t * .012 + Math.sin(t * .14 + r[0] * 6) * .6;
        return base.clone().add(Math.cos(a) * radius, height, Math.sin(a) * radius);
    }

    // Schlanker Geist, liegt in Flugrichtung (+Z = vorne). Erst TAIL Schweifteile, dann Kopf
    private List<Display> ghost(Location at, Type t) {
        Material[] glass = {Material.ORANGE_STAINED_GLASS, Material.BLUE_STAINED_GLASS,
                Material.GREEN_STAINED_GLASS, Material.RED_STAINED_GLASS, Material.LIME_STAINED_GLASS,
                Material.YELLOW_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS};
        Material[] icon = {Material.MACE, Material.IRON_SWORD, Material.SHIELD, Material.CROSSBOW,
                Material.TRIDENT, Material.DIAMOND_CHESTPLATE, Material.DIAMOND_AXE};
        int n = t.ordinal();
        Location spawn = at.clone();
        List<Display> parts = new ArrayList<>();
        for (int k = 0; k < TAIL; k++) {
            float w = .34f * (1 - k / (float) (TAIL + 1));
            parts.add(part(spawn, glass[n], new float[]{0, 0, 0, w, w * .7f, .38f}));
        }
        // drei gekreuzte Quader ergeben einen runden Kopf
        for (float[] b : new float[][]{{0, 0, .32f, .46f, .34f, .34f}, {0, 0, .32f, .34f, .46f, .34f},
                {0, 0, .32f, .34f, .34f, .46f}})
            parts.add(part(spawn, glass[n], b));
        parts.add(part(spawn, Material.PEARLESCENT_FROGLIGHT, new float[]{0, 0, .28f, .16f, .16f, .16f}));
        for (float x : new float[]{-.08f, .08f})
            parts.add(part(spawn, Material.BLACK_CONCRETE, new float[]{x, .03f, .555f, .07f, .1f, .02f}));
        parts.add(spawn.getWorld().spawn(spawn, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(icon[n]));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, .34f, 0),
                    new org.joml.Quaternionf().rotateY((float) Math.PI / 2), new org.joml.Vector3f(.38f),
                    new org.joml.Quaternionf()));
        }));
        return parts;
    }

    private BlockDisplay part(Location at, Material m, float[] b) {
        return at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setTransformation(new org.bukkit.util.Transformation(
                    new org.joml.Vector3f(b[0] - b[3] / 2, b[1] - b[4] / 2, b[2] - b[5] / 2),
                    new org.joml.Quaternionf(), new org.joml.Vector3f(b[3], b[4], b[5]),
                    new org.joml.Quaternionf()));
        });
    }

    // Waehrend der Animation ist man geschuetzt und kann selbst nicht schlagen
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void protect(EntityDamageEvent e) {
        if (rolling.contains(e.getEntity().getUniqueId())
                || e instanceof EntityDamageByEntityEvent by && rolling.contains(by.getDamager().getUniqueId()))
            e.setCancelled(true);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        p.getAttribute(Attribute.MAX_HEALTH).setBaseValue(20);
        if (get(p) == null)
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline() && get(p) == null) roll(p, false); }, 60);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("item") && s.isOp() && s instanceof Player admin) {
            admin.getInventory().addItem(Items.resetItem());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("reset") && s.isOp()) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) s.sendMessage("Player is not online.");
            else roll(target, true);
        } else if (s instanceof Player p && get(p) != null) {
            p.sendMessage(Component.text("✦ " + get(p).title + ": " + get(p).info, NamedTextColor.GOLD));
        }
        return true;
    }
}
