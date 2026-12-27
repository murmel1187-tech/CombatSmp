package de.combatsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import java.util.*;

public class Teams implements Listener, CommandExecutor {
    private final CombatSMP plugin;
    private final YamlConfiguration data;
    private final Map<UUID, String> invites = new HashMap<>();

    private final YamlConfiguration glow;
    private final fr.skytasul.glowingentities.GlowingEntities glowing;

    Teams(CombatSMP plugin) {
        this.plugin = plugin;
        data = plugin.load("teams.yml");
        glow = plugin.load("glow.yml");
        glowing = new fr.skytasul.glowingentities.GlowingEntities(plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::update, 20, 20);
    }

    private void update() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            apply(viewer);
            String mine = teamOf(viewer);
            boolean on = glow.getBoolean(viewer.getUniqueId().toString());
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.equals(viewer)) continue;
                try {
                    if (on && mine != null && mine.equals(teamOf(other))) glowing.setGlowing(other, viewer);
                    else glowing.unsetGlowing(other, viewer);
                } catch (ReflectiveOperationException ex) {
                    plugin.getLogger().warning("Glow fehlgeschlagen: " + ex.getMessage());
                }
            }
        }
    }

    Combat combat;

    String teamOf(Player p) {
        for (String t : data.getKeys(false))
            if (data.getStringList(t).contains(p.getUniqueId().toString())) return t;
        return null;
    }

    private void apply(Player p) {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        String name = teamOf(p);
        var current = board.getEntryTeam(p.getName());
        Component shown = Component.text(p.getName());
        if (name != null) {
            var team = board.getTeam("cs_" + name);
            if (team == null) team = board.registerNewTeam("cs_" + name);
            Component prefix = Component.text("[" + name + "] ", NamedTextColor.AQUA);
            team.prefix(prefix);
            team.color(NamedTextColor.AQUA);
            team.setAllowFriendlyFire(false);
            if (!team.equals(current)) team.addEntry(p.getName());
            shown = prefix.append(Component.text(p.getName(), NamedTextColor.WHITE));
        } else if (current != null && current.getName().startsWith("cs_")) {
            current.removeEntry(p.getName());
        }
        p.displayName(shown);
        p.playerListName(shown);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) { apply(e.getPlayer()); }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (!(s instanceof Player p) || args.length == 0) return false;
        String mine = teamOf(p);
        String arg = args.length > 1 ? args[1] : "";
        String id = p.getUniqueId().toString();
        if (combat.inCombat(p) && !args[0].equalsIgnoreCase("glow")) {
            p.sendMessage("Im Kampf kannst du dein Team nicht aendern.");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "create" -> {
                if (mine != null) p.sendMessage("Du bist schon in einem Team.");
                else if (!arg.matches("[A-Za-z0-9_]{1,12}")) p.sendMessage("Name: 1-12 Zeichen (A-Z, 0-9, _)");
                else if (data.getKeys(false).stream().anyMatch(arg::equalsIgnoreCase)) p.sendMessage("Name ist vergeben.");
                else { data.set(arg, List.of(id)); finish(p, "Team " + arg + " erstellt!"); }
            }
            case "invite" -> {
                Player t = Bukkit.getPlayerExact(arg);
                if (mine == null) p.sendMessage("Du bist in keinem Team.");
                else if (t == null || teamOf(t) != null) p.sendMessage("Spieler offline oder schon in einem Team.");
                else if (data.getStringList(mine).size() >= 3) p.sendMessage("Dein Team ist voll (max. 3).");
                else {
                    invites.put(t.getUniqueId(), mine);
                    t.sendMessage("Einladung von Team " + mine + ": /teams accept");
                    p.sendMessage("Einladung gesendet.");
                }
            }
            case "accept" -> {
                String team = invites.remove(p.getUniqueId());
                if (team == null || mine != null || !data.contains(team)) p.sendMessage("Keine gueltige Einladung.");
                else if (data.getStringList(team).size() >= 3) p.sendMessage("Das Team ist voll.");
                else {
                    List<String> members = data.getStringList(team);
                    members.add(id);
                    data.set(team, members);
                    finish(p, "Du bist Team " + team + " beigetreten!");
                }
            }
            case "leave" -> {
                if (mine == null) p.sendMessage("Du bist in keinem Team.");
                else {
                    List<String> members = data.getStringList(mine);
                    members.remove(id);
                    data.set(mine, members.isEmpty() ? null : members);
                    finish(p, "Team verlassen.");
                }
            }
            case "glow" -> {
                boolean on = !glow.getBoolean(id);
                glow.set(id, on);
                plugin.save(glow, "glow.yml");
                p.sendMessage("Team-Glow " + (on ? "an" : "aus"));
            }
            default -> { return false; }
        }
        return true;
    }

    private void finish(Player p, String message) {
        plugin.save(data, "teams.yml");
        apply(p);
        p.sendMessage(message);
    }
}
