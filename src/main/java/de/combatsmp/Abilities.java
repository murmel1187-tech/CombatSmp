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
        MACE(Material.MACE, "Meteor", "Mace-Cooldown 30s statt 60s + Schockwelle"),
        SWORD(Material.DIAMOND_SWORD, "Blutdurst", "Jeder 4. Schwerthit heilt 1 Herz"),
        SHIELD(Material.SHIELD, "Bollwerk", "Blocken: Rueckstoss + Resistenz (10s CD)"),
        CROSSBOW(Material.CROSSBOW, "Donnerbolzen", "Treffer: Blitz + Slowness (15s CD)"),
        TRIDENT(Material.TRIDENT, "Poseidon", "Treffer: zieht Gegner zu dir (15s CD)"),
        ARMOR(Material.DIAMOND_CHESTPLATE, "Titan", "+2 Herzen, Notschild bei wenig HP (60s CD)");

        final Material icon; final String title, info;
        Type(Material i, String t, String d) { icon = i; title = t; info = d; }
    }

    private static class Menu implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }

    private final CombatSMP plugin;
    private final YamlConfiguration data;

    Abilities(CombatSMP plugin) { this.plugin = plugin; data = plugin.load("abilities.yml"); }

    Type get(Player p) {
        String s = data.getString(p.getUniqueId().toString());
        return s == null ? null : Type.valueOf(s);
    }

    private void open(Player p) {
        Menu menu = new Menu();
        menu.inv = Bukkit.createInventory(menu, 9, Component.text("Waehle deine Faehigkeit"));
        for (Type t : Type.values()) {
            ItemStack item = new ItemStack(t.icon);
            item.editMeta(m -> {
                m.displayName(Component.text(t.title, NamedTextColor.GOLD));
                m.lore(List.of(Component.text(t.info, NamedTextColor.GRAY)));
            });
            menu.inv.addItem(item);
        }
        p.openInventory(menu.inv);
    }

    private void applyHealth(Player p) {
        p.getAttribute(Attribute.MAX_HEALTH).setBaseValue(get(p) == Type.ARMOR ? 24 : 20);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (get(p) != null) applyHealth(p);
        else Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) open(p); }, 20);
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (get(p) != null || slot < 0 || slot >= Type.values().length) return;
        Type t = Type.values()[slot];
        data.set(p.getUniqueId().toString(), t.name());
        plugin.save(data, "abilities.yml");
        applyHealth(p);
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
        p.sendMessage(Component.text("Faehigkeit gewaehlt: " + t.title, NamedTextColor.GREEN));
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 60, .5, .8, .5, .2);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("reset") && s.isOp()) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { s.sendMessage("Spieler nicht online."); return true; }
            data.set(target.getUniqueId().toString(), null);
            plugin.save(data, "abilities.yml");
            applyHealth(target);
            open(target);
        } else if (s instanceof Player p) {
            if (get(p) == null) open(p);
            else p.sendMessage("Deine Faehigkeit: " + get(p).title + " (nur ein Admin kann sie zuruecksetzen)");
        }
        return true;
    }
}
