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
        MACE("Earthquake", "Mace smash from above: earth shockwave, 1-8 hearts, only 30s cooldown."),
        SWORD("Stormblade", "15% chance per sword hit: lightning dealing 2 hearts, ignoring armor."),
        SHIELD("Bulwark", "Unbreakable shield. 33% chance when blocking: attacker is launched and gets Slowness IV for 2s."),
        CROSSBOW("Meteor", "20% chance per crossbow hit: fire a meteor dealing 2 extra hearts."),
        TRIDENT("Frog Tongue", "50% chance on a trident throw hit: pull your enemy in with a frog tongue."),
        ARMOR("Titan", "Low health: invincible for 10s but no attacking. Costs 25 armor durability (3min cooldown)."),
        AXE("Frostbite", "20% chance on a fully charged axe hit: freeze your enemy for 2s.");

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
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::shields), 10, 10);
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

        List<ItemDisplay> ghosts = new ArrayList<>();
        if (reroll) {
            for (Type t : Type.values()) {
                ItemStack item = new ItemStack(Material.PAPER);
                item.editMeta(m -> m.setItemModel(new NamespacedKey("combatsmp", "ghost_" + t.name().toLowerCase())));
                ghosts.add(p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> {
                    d.setItemStack(item);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setPersistent(false);
                    d.setTeleportDuration(2);
                }));
            }
            p.playSound(p.getLocation(), Sound.ENTITY_VEX_CHARGE, 1, .7f);
        }

        double[][] wild = new double[ghosts.size()][6];
        for (double[] w : wild)
            for (int i = 0; i < 6; i++) w[i] = Math.random();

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

                for (int i = 0; i < ghosts.size(); i++) {
                    double[] w = wild[i];
                    double dir = i % 2 == 0 ? 1 : -1;
                    double a = dir * ticks * (.09 + w[0] * .14) + w[1] * 6.3;
                    double radius = 1.6 + w[2] * 1.4 + Math.sin(ticks * .13 + w[3] * 6.3) * .8;
                    var spot = center.clone().add(Math.cos(a) * radius,
                            Math.sin(ticks * (.1 + w[4] * .2) + w[5] * 6.3) * 1.3, Math.sin(a) * radius);
                    var move = spot.toVector().subtract(ghosts.get(i).getLocation().toVector());
                    if (move.lengthSquared() > .001) spot.setDirection(move);
                    spot.setPitch(0);
                    ghosts.get(i).teleport(spot);
                    int[] rgb = {0xE1782D, 0x508CEB, 0x46C878, 0xAA5AE6, 0x2DC8B9, 0xE14B46, 0xA0D7F0};
                    p.getWorld().spawnParticle(Particle.DUST, spot, 4, .1, .2, .1,
                            new Particle.DustOptions(Color.fromRGB(rgb[i]), 1.1f));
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
                ghosts.forEach(Entity::remove);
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
