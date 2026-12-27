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
            p.sendMessage("You can't change your team during combat.");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "create" -> {
                if (mine != null) p.sendMessage("You're already in a team.");
                else if (!arg.matches("[A-Za-z0-9_]{1,12}")) p.sendMessage("Name: 1-12 characters (A-Z, 0-9, _)");
                else if (data.getKeys(false).stream().anyMatch(arg::equalsIgnoreCase)) p.sendMessage("That name is taken.");
                else { data.set(arg, List.of(id)); finish(p, "Team " + arg + " created!"); }
            }
            case "invite" -> {
                Player t = Bukkit.getPlayerExact(arg);
                if (mine == null) p.sendMessage("You're not in a team.");
                else if (t == null || teamOf(t) != null) p.sendMessage("Player is offline or already in a team.");
                else if (data.getStringList(mine).size() >= 3) p.sendMessage("Your team is full (max. 3).");
                else {
                    invites.put(t.getUniqueId(), mine);
                    t.sendMessage("Invite from team " + mine + ": /teams accept");
                    p.sendMessage("Invite sent.");
                }
            }
            case "accept" -> {
                String team = invites.remove(p.getUniqueId());
                if (team == null || mine != null || !data.contains(team)) p.sendMessage("No valid invite.");
                else if (data.getStringList(team).size() >= 3) p.sendMessage("That team is full.");
                else {
                    List<String> members = data.getStringList(team);
                    members.add(id);
                    data.set(team, members);
                    finish(p, "You joined team " + team + "!");
                }
            }
            case "leave" -> {
                if (mine == null) p.sendMessage("You're not in a team.");
                else {
                    List<String> members = data.getStringList(mine);
                    members.remove(id);
                    data.set(mine, members.isEmpty() ? null : members);
                    finish(p, "You left the team.");
                }
            }
            case "glow" -> {
                boolean on = !glow.getBoolean(id);
                glow.set(id, on);
                plugin.save(glow, "glow.yml");
                p.sendMessage("Team-Glow " + (on ? "on" : "off"));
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
