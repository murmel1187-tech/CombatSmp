package de.combatsmp;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

// Ersetzt die Optik geworfener Dreizacke durch das 3D-Modell
public class Tridents implements Listener {
    private static final float SCALE = 0.7f;
    private final CombatSMP plugin;
    private final Abilities abilities;

    Tridents(CombatSMP plugin, Abilities abilities) {
        this.plugin = plugin;
        this.abilities = abilities;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void launch(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof Trident t) Bukkit.getScheduler().runTask(plugin, () -> attach(t));
    }

    @EventHandler
    public void load(EntitiesLoadEvent e) {
        for (Entity entity : e.getEntities())
            if (entity instanceof Trident t) attach(t);
    }

    private void attach(Trident t) {
        if (!t.isValid()) return;
        // Frosch-Optik nur fuer Spieler mit der Frog-Tongue-Ability
        if (!(t.getShooter() instanceof Player p) || abilities.get(p) != Abilities.Type.TRIDENT) return;
        t.setVisibleByDefault(false);
        Vector start = t.getVelocity();
        if (start.lengthSquared() < .01) start = t.getLocation().getDirection();
        final Vector dir = start.normalize();
        ItemStack item = new ItemStack(Material.TRIDENT);
        item.editMeta(m -> m.setItemModel(Abilities.FROG));
        ItemDisplay display = t.getWorld().spawn(place(t, dir), ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setTransformation(turn(dir));
        });
        new BukkitRunnable() {
            Vector last = dir;
            @Override
            public void run() {
                if (!t.isValid()) { display.remove(); cancel(); return; }
                if (!t.isInBlock() && t.getVelocity().lengthSquared() > .04) {
                    last = t.getVelocity().normalize();
                    display.setTransformation(turn(last));
                }
                display.teleport(place(t, last));
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    // Spitze sitzt an der Position des Dreizacks
    private static Location place(Trident t, Vector dir) {
        Location l = t.getLocation().subtract(dir.clone().multiply(1.1 * SCALE));
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    private static Transformation turn(Vector dir) {
        Quaternionf q = new Quaternionf().rotationTo(0, 1, 0,
                (float) dir.getX(), (float) dir.getY(), (float) dir.getZ());
        return new Transformation(new Vector3f(), q, new Vector3f(SCALE), new Quaternionf());
    }
}
