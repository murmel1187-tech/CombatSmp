package de.combatsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.*;
import java.util.List;

public class Abilities implements Listener, CommandExecutor {
    enum Type {
        MACE("Earthquake", "Shockwave + 1-8 hearts damage"),
        SWORD("Stormblade", "15% chance: lightning, 2.5 hearts"),
        SHIELD("Bulwark", "Block: knockback + resistance (10s)"),
        CROSSBOW("Meteor", "20% chance: meteor, +2 hearts"),
        TRIDENT("Frog Tongue", "Throw: 33% tongue pull (15s)"),
        ARMOR("Titan", "Low HP: 10s invincible, no attacking (60s)"),
        AXE("Frostbite", "Charged hit: 10% freeze for 2s");

        final String title, info;
        Type(String t, String d) { title = t; info = d; }
    }

    private static class Menu implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }

    private static final NamespacedKey KEY = new NamespacedKey("combatsmp", "ability");
    private final CombatSMP plugin;
    private final YamlConfiguration data;

    Abilities(CombatSMP plugin) { this.plugin = plugin; data = plugin.load("abilities.yml"); }

    Type get(Player p) {
        String s = data.getString(p.getUniqueId().toString());
        if (s == null) s = p.getPersistentDataContainer().get(KEY, org.bukkit.persistence.PersistentDataType.STRING);
        return s == null ? null : Type.valueOf(s);
    }

    private static final int[] SLOTS = {10, 12, 14, 16, 29, 31, 33};

    void open(Player p) {
        Menu menu = new Menu();
        // \uE000 schiebt nach links, \uE001 ist das Mosaik aus dem Resource Pack
        menu.inv = Bukkit.createInventory(menu, 54, Component.text("\uE000\uE001", NamedTextColor.WHITE)
                .font(net.kyori.adventure.key.Key.key("combatsmp", "gui")));
        for (Type t : Type.values()) {
            ItemStack item = new ItemStack(Material.PAPER);
            item.editMeta(m -> {
                m.setItemModel(new NamespacedKey("combatsmp", t.name().toLowerCase()));
                m.displayName(Component.text(t.title, NamedTextColor.GOLD));
                m.lore(List.of(Component.text(t.info, NamedTextColor.GRAY),
                        Component.text("Click to choose", NamedTextColor.GREEN)));
            });
            menu.inv.setItem(SLOTS[t.ordinal()], item);
        }
        p.openInventory(menu.inv);
    }

    private void applyHealth(Player p) {
        p.getAttribute(Attribute.MAX_HEALTH).setBaseValue(20);
    }

    @EventHandler
    public void respawn(com.destroystokyo.paper.event.player.PlayerPostRespawnEvent e) {
        if (get(e.getPlayer()) != null) applyHealth(e.getPlayer());
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (get(p) != null) applyHealth(p);
        else {
            p.showTitle(net.kyori.adventure.title.Title.title(
                    Component.text("ABILITY SMP", NamedTextColor.DARK_PURPLE),
                    Component.text("Choose your power", NamedTextColor.GOLD)));
            p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, .6f, 1.4f);
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) open(p); }, 60);
        }
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int index = -1;
        for (int i = 0; i < SLOTS.length; i++) if (SLOTS[i] == e.getRawSlot()) index = i;
        if (index < 0) return;
        Type t = Type.values()[index];
        if (get(p) != null) {
            // Wechsel nur mit Ability Reset, und nur auf eine andere Faehigkeit
            if (get(p) == t || !Items.takeReset(p)) return;
        }
        data.set(p.getUniqueId().toString(), t.name());
        plugin.save(data, "abilities.yml");
        p.getPersistentDataContainer().set(KEY, org.bukkit.persistence.PersistentDataType.STRING, t.name());
        applyHealth(p);
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
        p.sendMessage(Component.text("Ability: " + t.title, NamedTextColor.GREEN));
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 60, .5, .8, .5, .2);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("item") && s.isOp() && s instanceof Player admin) {
            admin.getInventory().addItem(Items.resetItem());
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset") && s.isOp()) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { s.sendMessage("Spieler nicht online."); return true; }
            data.set(target.getUniqueId().toString(), null);
            target.getPersistentDataContainer().remove(KEY);
            plugin.save(data, "abilities.yml");
            applyHealth(target);
            open(target);
        } else if (s instanceof Player p) {
            if (get(p) == null) open(p);
            else p.sendMessage("Deine Faehigkeit: " + get(p).title + " (Wechsel nur mit Ability Reset)");
        }
        return true;
    }
}
