package de.combatsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import java.util.*;

public class Graves implements Listener {
    private static class Grave implements InventoryHolder {
        final Block block; Inventory inv;
        Grave(Block block) { this.block = block; }
        public Inventory getInventory() { return inv; }
    }

    private final CombatSMP plugin;
    private final YamlConfiguration data;
    // ein gemeinsames Inventar pro Grab, damit nichts dupliziert werden kann
    private final Map<String, Grave> open = new HashMap<>();

    Graves(CombatSMP plugin) {
        this.plugin = plugin;
        data = plugin.load("graves.yml");
    }

    private static String key(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean isGrave(Block b) { return data.contains(key(b)); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void death(PlayerDeathEvent e) {
        if (e.getKeepInventory() || e.getDrops().isEmpty()) return;
        var loc = e.getPlayer().getLocation();
        World w = loc.getWorld();
        int y = Math.max(w.getMinHeight() + 1, Math.min(loc.getBlockY(), w.getMaxHeight() - 3));
        Block b = w.getBlockAt(loc.getBlockX(), y, loc.getBlockZ());
        while (!(b.isReplaceable() && !isGrave(b)) && b.getY() < w.getMaxHeight() - 1) b = b.getRelative(0, 1, 0);
        if (!b.isReplaceable()) return;

        b.setType(Material.BARRIER);
        data.set(key(b), new ArrayList<>(e.getDrops()));
        plugin.save(data, "graves.yml");
        e.getDrops().clear();

        String tag = "grave:" + key(b);
        ItemStack model = new ItemStack(Material.PAPER);
        model.editMeta(m -> m.setItemModel(new NamespacedKey("combatsmp", "grave")));
        Location center = b.getLocation().add(.5, .5, .5);
        float yaw = Math.round(loc.getYaw() / 90f) * 90f;
        center.setYaw(yaw);
        w.spawn(center, ItemDisplay.class, d -> {
            d.setItemStack(model);
            d.addScoreboardTag(tag);
        });
        var front = center.clone().getDirection().setY(0); // Vorderseite des Steins

        // Kopf des Spielers schaut aus der Erde
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, m -> m.setPlayerProfile(e.getPlayer().getPlayerProfile()));
        Location headSpot = center.clone().add(front.clone().multiply(.08)).add(0, -.02, 0);
        w.spawn(headSpot, ItemDisplay.class, d -> {
            d.setItemStack(head);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(),
                    new org.joml.Quaternionf().rotateY((float) Math.PI).rotateX(.3f).rotateZ(.15f),
                    new org.joml.Vector3f(.95f), new org.joml.Quaternionf()));
            d.addScoreboardTag(tag);
        });

        // Name auf dem Grabstein
        Location text = center.clone().subtract(front.clone().multiply(.17)).add(0, .2, 0);
        w.spawn(text, TextDisplay.class, d -> {
            d.text(Component.text(e.getPlayer().getName(), NamedTextColor.WHITE));
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf(),
                    new org.joml.Vector3f(.45f), new org.joml.Quaternionf()));
            d.addScoreboardTag(tag);
        });
        w.spawnParticle(Particle.SOUL, center, 40, .3, .5, .3, .05);
        w.playSound(center, Sound.ENTITY_WITHER_SPAWN, .4f, 1.5f);
        e.getPlayer().sendMessage(Component.text("Your grave: " + b.getX() + " " + b.getY() + " " + b.getZ(), NamedTextColor.YELLOW));
    }

    @EventHandler
    public void interact(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null || !isGrave(b)) return;
        e.setCancelled(true);
        if (e.getPlayer().getGameMode() == GameMode.SPECTATOR) return;
        Grave grave = open.computeIfAbsent(key(b), k -> {
            Grave g = new Grave(b);
            g.inv = Bukkit.createInventory(g, 54, Component.text("☠ Grave", NamedTextColor.DARK_RED));
            for (Object o : data.getList(k, List.of()))
                if (o instanceof ItemStack it) g.inv.addItem(it.clone());
            return g;
        });
        e.getPlayer().openInventory(grave.inv);
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_CHEST_OPEN, 1, .7f);
    }

    private void store(Grave g) {
        String k = key(g.block);
        if (!data.contains(k)) return;
        data.set(k, Arrays.stream(g.inv.getContents()).filter(Objects::nonNull).map(ItemStack::clone).toList());
        plugin.save(data, "graves.yml");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void click(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Grave g)
            Bukkit.getScheduler().runTask(plugin, () -> store(g));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void drag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Grave g)
            Bukkit.getScheduler().runTask(plugin, () -> store(g));
    }

    @EventHandler
    public void close(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Grave g)) return;
        store(g);
        if (g.inv.isEmpty() && isGrave(g.block)) Bukkit.getScheduler().runTask(plugin, () -> remove(g.block));
    }

    private void remove(Block b) {
        String k = key(b);
        if (!data.contains(k)) return;
        data.set(k, null);
        plugin.save(data, "graves.yml");
        Grave g = open.remove(k);
        if (g != null) List.copyOf(g.inv.getViewers()).forEach(HumanEntity::closeInventory);
        b.setType(Material.AIR);
        var center = b.getLocation().add(.5, .5, .5);
        for (var d : center.getNearbyEntitiesByType(Display.class, 2))
            if (d.getScoreboardTags().contains("grave:" + k)) d.remove();
        b.getWorld().spawnParticle(Particle.CLOUD, center, 30, .3, .3, .3, .05);
    }
}
