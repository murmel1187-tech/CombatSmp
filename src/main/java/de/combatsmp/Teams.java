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

    Teams(CombatSMP plugin) { this.plugin = plugin; data = plugin.load("teams.yml"); }

    private String teamOf(Player p) {
        for (String t : data.getKeys(false))
            if (data.getStringList(t).contains(p.getUniqueId().toString())) return t;
        return null;
    }

    private void apply(Player p) {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        var old = board.getEntryTeam(p.getName());
        if (old != null && old.getName().startsWith("cs_")) old.removeEntry(p.getName());
        String name = teamOf(p);
        Component shown = Component.text(p.getName());
        if (name != null) {
            var team = board.getTeam("cs_" + name);
            if (team == null) team = board.registerNewTeam("cs_" + name);
            Component prefix = Component.text("[" + name + "] ", NamedTextColor.AQUA);
            team.prefix(prefix);
            team.setAllowFriendlyFire(false);
            team.addEntry(p.getName());
            shown = prefix.append(Component.text(p.getName(), NamedTextColor.WHITE));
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
