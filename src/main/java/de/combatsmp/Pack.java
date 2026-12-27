package de.combatsmp;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

// Schickt jedem beim Joinen das aktuelle Pack; ohne Pack kein Mitspielen
public class Pack implements Listener {
    private static final UUID ID = UUID.nameUUIDFromBytes("AbilitySMP".getBytes());
    private final CombatSMP plugin;
    private final String url;
    private volatile byte[] hash;

    Pack(CombatSMP plugin) {
        this.plugin = plugin;
        url = plugin.getConfig().getString("pack-url", "");
        if (url.isBlank()) {
            plugin.getLogger().warning("pack-url in config.yml fehlt, es wird kein Pack verschickt");
            return;
        }
        // beim Start und alle 5 Minuten pruefen, ob es ein neues Pack gibt
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refresh, 0, 20 * 300);
    }

    private void refresh() {
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var response = client.send(HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                plugin.getLogger().warning("Pack-Download fehlgeschlagen: HTTP " + response.statusCode());
                return;
            }
            byte[] fresh = MessageDigest.getInstance("SHA-1").digest(response.body());
            if (Arrays.equals(fresh, hash)) return;
            hash = fresh;
            Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::send));
        } catch (Exception e) {
            plugin.getLogger().warning("Pack-Download fehlgeschlagen: " + e.getMessage());
        }
    }

    private void send(Player p) {
        if (hash != null)
            p.setResourcePack(ID, url, hash, Component.text("AbilitySMP needs its resource pack."), true);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) { send(e.getPlayer()); }

    @EventHandler
    public void status(PlayerResourcePackStatusEvent e) {
        if (!ID.equals(e.getID())) return;
        var s = e.getStatus();
        if (s == PlayerResourcePackStatusEvent.Status.DECLINED
                || s == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD)
            e.getPlayer().kick(Component.text("You need the resource pack to play. Please rejoin and accept it."));
    }
}
