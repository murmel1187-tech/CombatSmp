package de.combatsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Display;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import java.util.*;

public class Graves implements Listener {
    private final CombatSMP plugin;
    private final YamlConfiguration data;

    Graves(CombatSMP plugin) { this.plugin = plugin; data = plugin.load("graves.yml"); }

    private static String key(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean isGrave(Block b) { return data.contains(key(b)); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void death(PlayerDeathEvent e) {
        if (e.getKeepInventory() || e.getDrops().isEmpty()) return;
        var loc = e.getPlayer().getLocation();
        World w = loc.getWorld();
        int y = Math.max(w.getMinHeight() + 1, Math.min(loc.getBlockY(), w.getMaxHeight() - 2));
        Block b = w.getBlockAt(loc.getBlockX(), y, loc.getBlockZ());
        while (!(b.isReplaceable() && !isGrave(b)) && b.getY() < w.getMaxHeight() - 1) b = b.getRelative(0, 1, 0);
        if (!b.isReplaceable()) return; // dann normale Drops

        b.setType(Material.MOSSY_COBBLESTONE_WALL);
        data.set(key(b), new ArrayList<>(e.getDrops()));
        plugin.save(data, "graves.yml");
        e.getDrops().clear();

        String tag = "grave:" + key(b);
        w.spawn(b.getLocation().add(.5, 1.6, .5), TextDisplay.class, d -> {
            d.text(Component.text("☠ " + e.getPlayer().getName(), NamedTextColor.RED));
            d.setBillboard(Display.Billboard.CENTER);
            d.addScoreboardTag(tag);
        });
        w.spawnParticle(Particle.SOUL, b.getLocation().add(.5, 1, .5), 40, .3, .5, .3, .05);
        w.playSound(b.getLocation(), Sound.ENTITY_WITHER_SPAWN, .4f, 1.5f);
        e.getPlayer().sendMessage(Component.text("Dein Grab: " + b.getX() + " " + b.getY() + " " + b.getZ(), NamedTextColor.YELLOW));
    }

    private void open(Block b) {
        List<?> items = data.getList(key(b), List.of());
        data.set(key(b), null);
        plugin.save(data, "graves.yml");
        b.setType(Material.AIR);
        var center = b.getLocation().add(.5, .5, .5);
        for (Object o : items)
            if (o instanceof ItemStack it) b.getWorld().dropItemNaturally(center, it);
        for (var d : center.getNearbyEntitiesByType(TextDisplay.class, 2))
            if (d.getScoreboardTags().contains("grave:" + key(b))) d.remove();
        b.getWorld().spawnParticle(Particle.CLOUD, center, 30, .3, .3, .3, .05);
    }

    @EventHandler
    public void interact(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && b != null && isGrave(b)) {
            e.setCancelled(true);
            open(b);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void breakGrave(BlockBreakEvent e) {
        if (isGrave(e.getBlock())) { e.setCancelled(true); open(e.getBlock()); }
    }

    @EventHandler public void explode(EntityExplodeEvent e) { e.blockList().removeIf(this::isGrave); }
    @EventHandler public void explode(BlockExplodeEvent e) { e.blockList().removeIf(this::isGrave); }
    @EventHandler public void mob(EntityChangeBlockEvent e) { if (isGrave(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void push(BlockPistonExtendEvent e) { if (e.getBlocks().stream().anyMatch(this::isGrave)) e.setCancelled(true); }
    @EventHandler public void pull(BlockPistonRetractEvent e) { if (e.getBlocks().stream().anyMatch(this::isGrave)) e.setCancelled(true); }
}
