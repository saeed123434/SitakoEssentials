package com.sitakoessentials.teleport;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clickable TPA / TPAHere / TPAAll manager with multi-request support, /tpauto, /tptoggle, and hover tooltips.
 */
public final class TpaManager {

    public enum RequestType { TPA, TPA_HERE }

    public record TpaRequest(UUID requester, String requesterName, UUID target, RequestType type, long expiresAtMs) {}

    private final SitakoEssentialsPlugin plugin;
    private final PlayerDataManager dataManager;
    private final TeleportEngine teleportEngine;

    // target UUID -> list of incoming requests (newest last)
    private final Map<UUID, List<TpaRequest>> incomingByTarget = new ConcurrentHashMap<>();

    public TpaManager(SitakoEssentialsPlugin plugin, PlayerDataManager dataManager, TeleportEngine teleportEngine) {
        this.plugin = plugin;
        this.dataManager = dataManager;
        this.teleportEngine = teleportEngine;
    }

    public void sendRequest(Player sender, Player target, RequestType type) {
        if (sender.getUniqueId().equals(target.getUniqueId())) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You cannot send a teleport request to yourself.</red>"));
            return;
        }
        PlayerProfile targetProf = dataManager.getOrCreate(target.getUniqueId(), target.getName());
        if (!targetProf.tpToggle() && !TextUtil.hasPerm(sender, "tptoggle.bypass")) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ <white>" + TextUtil.escape(target.getName()) + "</white> has teleport requests disabled.</red>"));
            return;
        }

        // Auto-accept (/tpauto) check
        if (targetProf.tpAuto() && type == RequestType.TPA) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ <white>" + TextUtil.escape(target.getName()) + "</white> auto-accepted your teleport request!</green>"));
            target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gray>Auto-accepted teleport request from <white>" + TextUtil.escape(sender.getName()) + "</white>.</gray>"));
            teleportEngine.teleport(sender, target::getLocation, target.getName(), true);
            return;
        }

        int expireSec = Math.max(10, plugin.getConfig().getInt("teleport.tpa-expire-seconds", 60));
        long expiresAt = System.currentTimeMillis() + (expireSec * 1000L);
        TpaRequest req = new TpaRequest(sender.getUniqueId(), sender.getName(), target.getUniqueId(), type, expiresAt);

        List<TpaRequest> list = incomingByTarget.computeIfAbsent(target.getUniqueId(), k -> new ArrayList<>());
        synchronized (list) {
            pruneExpired(list);
            list.removeIf(r -> r.requester().equals(sender.getUniqueId()));
            list.add(req);
        }

        // Exact crisp sender feedback
        sender.sendMessage(TextUtil.mm("<gold>Request sent to <red>" + TextUtil.escape(target.getName()) + "</red>.</gold>"));
        sender.sendMessage(TextUtil.mm("<gold>To cancel this request, type <red>/tpacancel</red>.</gold>"));

        // Clickable target notification with hover world & distance!
        String distInfo = sender.getWorld().equals(target.getWorld())
                ? ((int) Math.round(sender.getLocation().distance(target.getLocation()))) + " blocks away"
                : "World: " + sender.getWorld().getName();
        String prompt = (type == RequestType.TPA)
                ? "<white>" + TextUtil.escape(sender.getName()) + "</white> <gold>wants to teleport to <yellow>you</yellow>.</gold>"
                : "<white>" + TextUtil.escape(sender.getName()) + "</white> <gold>wants <yellow>you</yellow> to teleport to them.</gold>";

        Component acceptBtn = TextUtil.mm("<green><bold>[✔ ACCEPT]</bold></green>")
                .clickEvent(ClickEvent.runCommand("/tpaccept " + sender.getName()))
                .hoverEvent(HoverEvent.showText(TextUtil.mm("<green>Click to accept teleport</green>\n<gray>" + distInfo + "</gray>")));
        Component denyBtn = TextUtil.mm("<red><bold>[✖ DENY]</bold></red>")
                .clickEvent(ClickEvent.runCommand("/tpdeny " + sender.getName()))
                .hoverEvent(HoverEvent.showText(TextUtil.mm("<red>Click to deny teleport</red>")));

        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + prompt + " <gray>(" + distInfo + " | " + expireSec + "s)</gray>"));
        target.sendMessage(Component.text("  ").append(acceptBtn).append(Component.text("   ")).append(denyBtn));
    }

    public void accept(Player target, String optionalRequesterName) {
        TpaRequest req = popRequest(target.getUniqueId(), optionalRequesterName);
        if (req == null) {
            target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You have no pending teleport requests.</red>"));
            return;
        }
        Player requester = Bukkit.getPlayer(req.requester());
        if (requester == null || !requester.isOnline()) {
            target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ That player is no longer online.</red>"));
            return;
        }
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Accepted teleport request from <white>" + TextUtil.escape(requester.getName()) + "</white>.</green>"));
        requester.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ <white>" + TextUtil.escape(target.getName()) + "</white> accepted your teleport request!</green>"));

        if (req.type() == RequestType.TPA) {
            teleportEngine.teleport(requester, target::getLocation, target.getName(), true);
        } else {
            teleportEngine.teleport(target, requester::getLocation, requester.getName(), true);
        }
    }

    public void deny(Player target, String optionalRequesterName) {
        TpaRequest req = popRequest(target.getUniqueId(), optionalRequesterName);
        if (req == null) {
            target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You have no pending teleport requests.</red>"));
            return;
        }
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Denied teleport request from <white>" + TextUtil.escape(req.requesterName()) + "</white>.</yellow>"));
        Player requester = Bukkit.getPlayer(req.requester());
        if (requester != null && requester.isOnline()) {
            requester.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ <white>" + TextUtil.escape(target.getName()) + "</white> denied your teleport request.</red>"));
        }
    }

    public int cancelOutgoing(Player sender, String optionalTargetName) {
        int removed = 0;
        for (Map.Entry<UUID, List<TpaRequest>> entry : incomingByTarget.entrySet()) {
            Player t = Bukkit.getPlayer(entry.getKey());
            if (optionalTargetName != null && (t == null || !t.getName().equalsIgnoreCase(optionalTargetName))) {
                continue;
            }
            List<TpaRequest> list = entry.getValue();
            synchronized (list) {
                pruneExpired(list);
                Iterator<TpaRequest> it = list.iterator();
                while (it.hasNext()) {
                    TpaRequest r = it.next();
                    if (r.requester().equals(sender.getUniqueId())) {
                        it.remove();
                        removed++;
                    }
                }
            }
        }
        return removed;
    }

    public List<String> getIncomingRequesterNames(UUID targetUuid) {
        List<String> out = new ArrayList<>();
        List<TpaRequest> list = incomingByTarget.get(targetUuid);
        if (list == null) return out;
        synchronized (list) {
            pruneExpired(list);
            for (TpaRequest r : list) {
                out.add(r.requesterName());
            }
        }
        return out;
    }

    private TpaRequest popRequest(UUID targetUuid, String requesterName) {
        List<TpaRequest> list = incomingByTarget.get(targetUuid);
        if (list == null) return null;
        synchronized (list) {
            pruneExpired(list);
            if (list.isEmpty()) return null;
            if (requesterName != null && !requesterName.isBlank()) {
                for (int i = list.size() - 1; i >= 0; i--) {
                    if (list.get(i).requesterName().equalsIgnoreCase(requesterName)) {
                        return list.remove(i);
                    }
                }
                return null;
            }
            return list.remove(list.size() - 1);
        }
    }

    private static void pruneExpired(List<TpaRequest> list) {
        long now = System.currentTimeMillis();
        list.removeIf(r -> now > r.expiresAtMs());
    }
}
