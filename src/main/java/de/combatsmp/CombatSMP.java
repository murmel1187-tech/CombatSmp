package de.combatsmp;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.io.IOException;

public class CombatSMP extends JavaPlugin {
    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        Abilities abilities = new Abilities(this);
        Teams teams = new Teams(this);
        Combat combat = new Combat(this, abilities, teams);
        teams.combat = combat;
        Limits limits = new Limits(this);
        Graves graves = new Graves(this);
        Items items = new Items(this, abilities);
        for (var l : new org.bukkit.event.Listener[]{abilities, teams, combat, limits, graves, items})
            getServer().getPluginManager().registerEvents(l, this);
        getCommand("ability").setExecutor(abilities);
        getCommand("teams").setExecutor(teams);
    }

    YamlConfiguration load(String name) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), name));
    }

    void save(YamlConfiguration y, String name) {
        try { y.save(new File(getDataFolder(), name)); }
        catch (IOException e) { getLogger().severe("Speichern fehlgeschlagen: " + name); }
    }
}
