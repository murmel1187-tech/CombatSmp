package de.combatsmp;

import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import java.util.Map;

public class Limits implements Listener {
    private record Cap(java.util.Set<Material> types, int max) {}
    private static final java.util.List<Cap> CAPS = java.util.List.of(
            new Cap(java.util.Set.of(Material.EXPERIENCE_BOTTLE), 192),
            new Cap(java.util.Set.of(Material.COBWEB), 128),
            new Cap(java.util.Set.of(Material.GOLDEN_APPLE, Material.ENCHANTED_GOLDEN_APPLE), 128));

    Limits(CombatSMP plugin) {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::check), 10, 10);
    }

    private void check(Player p) {
        var inv = p.getInventory();
        ItemStack[] items = inv.getContents();
        for (int i = 0; i < items.length; i++)
            if (items[i] != null && fix(items[i])) inv.setItem(i, items[i]);

        for (Cap cap : CAPS) {
            int extra = count(p, cap) - cap.max();
            for (int i = items.length - 1; i >= 0 && extra > 0; i--) {
                ItemStack it = inv.getItem(i);
                if (it == null || !cap.types().contains(it.getType())) continue;
                int take = Math.min(extra, it.getAmount());
                ItemStack drop = it.clone();
                drop.setAmount(take);
                it.setAmount(it.getAmount() - take);
                inv.setItem(i, it);
                p.getWorld().dropItemNaturally(p.getLocation(), drop).setPickupDelay(60);
                extra -= take;
            }
        }
    }

    private int count(Player p, Cap cap) {
        int n = 0;
        for (ItemStack it : p.getInventory().getContents())
            if (it != null && cap.types().contains(it.getType())) n += it.getAmount();
        return n;
    }

    private int limit(ItemStack item, Enchantment e, int level) {
        if (item.getType() == Material.MACE && !e.equals(Enchantment.UNBREAKING) && !e.equals(Enchantment.MENDING)) return 0;
        if (e.equals(Enchantment.FLAME) || e.equals(Enchantment.FIRE_ASPECT)) return 0;
        if (e.equals(Enchantment.PROTECTION)) return Math.min(level, 4);
        if (e.equals(Enchantment.SHARPNESS)) return Math.min(level, 5);
        return level;
    }

    private boolean fix(ItemStack item) {
        boolean changed = false;
        for (var en : Map.copyOf(item.getEnchantments()).entrySet()) {
            int allowed = limit(item, en.getKey(), en.getValue());
            if (allowed == en.getValue()) continue;
            item.removeEnchantment(en.getKey());
            if (allowed > 0) item.addUnsafeEnchantment(en.getKey(), allowed);
            changed = true;
        }
        return changed;
    }

    @EventHandler(ignoreCancelled = true)
    public void table(EnchantItemEvent e) {
        var add = e.getEnchantsToAdd();
        for (var ench : java.util.List.copyOf(add.keySet())) {
            int allowed = limit(e.getItem(), ench, add.get(ench));
            if (allowed == 0) add.remove(ench); else add.put(ench, allowed);
        }
    }

    @EventHandler
    public void anvil(PrepareAnvilEvent e) {
        ItemStack result = e.getResult();
        if (result != null && fix(result)) e.setResult(result);
    }

    @EventHandler(ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent e) {
        Material m = e.getItem().getItemStack().getType();
        if (!(e.getEntity() instanceof Player p)) return;
        for (Cap cap : CAPS)
            if (cap.types().contains(m) && count(p, cap) >= cap.max()) e.setCancelled(true);
    }

    @EventHandler
    public void anvilDamage(com.destroystokyo.paper.event.block.AnvilDamagedEvent e) {
        e.setCancelled(true);
    }
}
