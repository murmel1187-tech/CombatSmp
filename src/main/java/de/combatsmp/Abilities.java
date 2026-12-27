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
        MACE("Earthquake", "Dein Mace-Treffer loest eine Schockwelle aus, macht 1 bis 8 Herzen und hat nur 30s Cooldown."),
        SWORD("Stormblade", "15% Chance pro Schwerttreffer auf einen Blitz mit 2 Herzen Schaden, egal welche Ruestung."),
        SHIELD("Bulwark", "33% Chance beim Blocken: Der Angreifer fliegt weg und bekommt 2s Slowness 4."),
        CROSSBOW("Meteor", "20% Chance pro Armbrusttreffer auf einen Meteor mit 2 Herzen Extraschaden."),
        TRIDENT("Frog Tongue", "33% Chance beim Werfen, den Gegner mit der Froschzunge heranzuziehen (15s Cooldown)."),
        ARMOR("Titan", "Bei wenig Leben bist du 10s unverwundbar, kannst aber nicht angreifen (3min Cooldown)."),
        AXE("Frostbite", "20% Chance bei voll aufgeladenem Axttreffer, den Gegner 2s einzufrieren.");

        final String title, info;
        Type(String t, String d) { title = t; info = d; }
    }

    private static final NamespacedKey KEY = new NamespacedKey("combatsmp", "ability");
    private final CombatSMP plugin;
    private final YamlConfiguration data;
    private final Set<UUID> rolling = new HashSet<>();
    Combat combat;

    Abilities(CombatSMP plugin) { this.plugin = plugin; data = plugin.load("abilities.yml"); }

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
            p.sendMessage(Component.text("Im Kampf kannst du nicht rerollen.", NamedTextColor.RED));
            return false;
        }
        List<Type> pool = new ArrayList<>(List.of(Type.values()));
        pool.remove(get(p));
        Type result = pool.get((int) (Math.random() * pool.size()));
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
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setPersistent(false);
                    d.setTeleportDuration(2);
                }));
            }
            p.playSound(p.getLocation(), Sound.ENTITY_VEX_CHARGE, 1, .7f);
        }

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
                    double a = ticks * .15 + i * Math.PI * 2 / ghosts.size();
                    var spot = center.clone().add(Math.cos(a) * 2.4, Math.sin(ticks * .2 + i) * .5, Math.sin(a) * 2.4);
                    ghosts.get(i).teleport(spot);
                    p.getWorld().spawnParticle(Particle.SOUL, spot, 1, .05, .05, .05, .01);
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
                    p.sendMessage(Component.text("✦ Deine Ability: " + result.title, NamedTextColor.GOLD));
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
            if (target == null) s.sendMessage("Spieler nicht online.");
            else roll(target, true);
        } else if (s instanceof Player p && get(p) != null) {
            p.sendMessage(Component.text("✦ " + get(p).title + ": " + get(p).info, NamedTextColor.GOLD));
        }
        return true;
    }
}
