package de.combatsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

public class Items implements Listener {
    private static final NamespacedKey RESET = new NamespacedKey("combatsmp", "ability_reset");
    private static final NamespacedKey GAP = new NamespacedKey("combatsmp", "light_gap");
    private final Abilities abilities;

    Items(CombatSMP plugin, Abilities abilities) {
        this.abilities = abilities;

        ItemStack reset = new ItemStack(Material.PAPER);
        reset.editMeta(m -> {
            m.itemName(Component.text("Ability Reset", NamedTextColor.LIGHT_PURPLE));
            m.setItemModel(RESET);
            m.getPersistentDataContainer().set(RESET, PersistentDataType.BOOLEAN, true);
        });
        ShapedRecipe r = new ShapedRecipe(RESET, reset);
        r.shape("GDG", "DWD", "GDG");
        r.setIngredient('G', Material.GLASS);
        r.setIngredient('D', Material.DIAMOND_BLOCK);
        r.setIngredient('W', Material.WITHER_SKELETON_SKULL);
        Bukkit.addRecipe(r);

        ShapelessRecipe gap = new ShapelessRecipe(GAP, new ItemStack(Material.GOLDEN_APPLE));
        gap.addIngredient(Material.APPLE);
        gap.addIngredient(2, Material.GOLD_INGOT);
        Bukkit.addRecipe(gap);
    }

    private static boolean isReset(ItemStack i) {
        return i != null && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(RESET);
    }

    static boolean takeReset(Player p) {
        for (ItemStack i : p.getInventory().getContents()) {
            if (!isReset(i)) continue;
            i.setAmount(i.getAmount() - 1);
            return true;
        }
        return false;
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(RESET);
        e.getPlayer().discoverRecipe(GAP);
    }

    @EventHandler
    public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isReset(e.getItem())) return;
        e.setCancelled(true);
        abilities.open(e.getPlayer());
    }

    // Reset-Item darf nicht als normales Papier verbraucht werden
    @EventHandler
    public void craft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix())
            if (isReset(i)) { e.getInventory().setResult(null); return; }
    }
}
