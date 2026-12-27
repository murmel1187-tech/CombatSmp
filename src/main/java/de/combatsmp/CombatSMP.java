package de.combatsmp;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.io.IOException;

public class CombatSMP extends JavaPlugin {
    @Override
    public void onEnable() {
        java.io.File old = new java.io.File(getDataFolder().getParentFile(), "CombatSMP");
        if (old.exists() && !getDataFolder().exists() && !old.renameTo(getDataFolder()))
            getLogger().warning("Alten Ordner CombatSMP bitte manuell in AbilitySMP umbenennen");
        getDataFolder().mkdirs();
        getServer().getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void ping(org.bukkit.event.server.ServerListPingEvent e) {
                e.motd(net.kyori.adventure.text.Component.text("AbilitySMP",
                        net.kyori.adventure.text.format.NamedTextColor.LIGHT_PURPLE));
            }
        }, this);
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(new Pack(this), this);
        Abilities abilities = new Abilities(this);
        Teams teams = new Teams(this);
        Combat combat = new Combat(this, abilities, teams);
        teams.combat = combat;
        abilities.combat = combat;
        Limits limits = new Limits(this);
        Graves graves = new Graves(this);
        Items items = new Items(this, abilities);
        getServer().getPluginManager().registerEvents(new Tridents(this, abilities), this);
        for (var l : new org.bukkit.event.Listener[]{abilities, teams, combat, limits, graves, items})
            getServer().getPluginManager().registerEvents(l, this);
        getCommand("ability").setExecutor(abilities);
        getCommand("teams").setExecutor(teams);
        getCommand("draw").setExecutor(combat);
    }

    YamlConfiguration load(String name) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), name));
    }

    void save(YamlConfiguration y, String name) {
        try { y.save(new File(getDataFolder(), name)); }
        catch (IOException e) { getLogger().severe("Speichern fehlgeschlagen: " + name); }
    }
}
