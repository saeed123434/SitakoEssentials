package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.HomeRecord;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Next-Gen Homes commands:
 * /home [name | share <name> <player> | accept]
 * /homes [player] (Interactive GUI!)
 * /sethome [name]
 * /delhome <name>
 * /renamehome <old> <new>
 */
public final class HomeCommands implements CommandExecutor, TabCompleter {

    private record SharedHomeInvite(UUID ownerUuid, String ownerName, String homeName, long expiresAtMs) {}

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final Map<UUID, SharedHomeInvite> pendingShares = new ConcurrentHashMap<>();

    public HomeCommands(SitakoEssentialsPlugin plugin, EssentialsDatabase db) {
        this.plugin = plugin;
        this.db = db;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>Only players can use home commands.</red>"));
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "homes" -> {
                if (!TextUtil.hasPerm(p, "home")) return noPerm(p);
                if (args.length >= 1 && TextUtil.hasPerm(p, "home.others")) {
                    PlayerProfile other = plugin.getPlayerDataManager().findByName(args[0]);
                    if (other == null) {
                        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                        return true;
                    }
                    plugin.getGuiManager().openHomesGui(p, other.uuid(), other.name());
                } else {
                    plugin.getGuiManager().openHomesGui(p, p.getUniqueId(), p.getName());
                }
            }
            case "home" -> {
                if (!TextUtil.hasPerm(p, "home")) return noPerm(p);
                if (args.length == 0) {
                    List<HomeRecord> homes = db.listHomes(p.getUniqueId());
                    if (homes.size() == 1) {
                        HomeRecord h = homes.get(0);
                        plugin.getTeleportEngine().teleport(p, () -> PlayerDataManager.toBukkitLocation(h.loc()), "Home: " + h.name(), true);
                    } else {
                        plugin.getGuiManager().openHomesGui(p, p.getUniqueId(), p.getName());
                    }
                    return true;
                }
                if (args[0].equalsIgnoreCase("share") && args.length >= 3) {
                    handleShare(p, args[1], args[2]);
                    return true;
                }
                if (args[0].equalsIgnoreCase("accept")) {
                    handleAcceptShare(p);
                    return true;
                }
                // Admin staff syntax: /home <player>:<home>
                String raw = args[0];
                if (raw.contains(":") && TextUtil.hasPerm(p, "home.others")) {
                    String[] sp = raw.split(":", 2);
                    PlayerProfile other = plugin.getPlayerDataManager().findByName(sp[0]);
                    if (other == null) {
                        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                        return true;
                    }
                    HomeRecord h = db.getHome(other.uuid(), sp[1]);
                    if (h == null) {
                        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Home not found for " + TextUtil.escape(other.name()) + ".</red>"));
                        return true;
                    }
                    plugin.getTeleportEngine().teleport(p, () -> PlayerDataManager.toBukkitLocation(h.loc()), other.name() + ":" + h.name(), true);
                    return true;
                }
                HomeRecord h = db.getHome(p.getUniqueId(), raw);
                if (h == null) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Home <white>" + TextUtil.escape(raw)
                            + "</white> not found! Type <yellow>/homes</yellow> to view your homes.</red>"));
                    return true;
                }
                Location dest = PlayerDataManager.toBukkitLocation(h.loc());
                plugin.getTeleportEngine().teleport(p, () -> dest, "Home: " + h.name(), true);
            }
            case "sethome" -> {
                if (!TextUtil.hasPerm(p, "sethome")) return noPerm(p);
                String name = args.length >= 1 ? sanitizeName(args[0]) : "home";
                if (name.isEmpty()) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Home names must use letters, numbers, or underscores.</red>"));
                    return true;
                }
                HomeRecord existing = db.getHome(p.getUniqueId(), name);
                if (existing == null) {
                    List<HomeRecord> current = db.listHomes(p.getUniqueId());
                    int max = plugin.getPlayerDataManager().resolveMaxHomes(p);
                    if (current.size() >= max) {
                        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You reached your home limit (<white>" + current.size() + "/" + max + "</white>). Delete a home or upgrade your rank!</red>"));
                        return true;
                    }
                }
                String icon = existing != null ? existing.iconMaterial() : "RED_BED";
                db.saveHome(p.getUniqueId(), name, PlayerDataManager.fromBukkitLocation(p.getLocation()), icon);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Home <yellow>" + TextUtil.escape(name)
                        + "</yellow> saved! Use <aqua>/homes</aqua> to manage & customize icons.</green>"));
            }
            case "delhome" -> {
                if (!TextUtil.hasPerm(p, "delhome")) return noPerm(p);
                if (args.length < 1) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /delhome <name></yellow>"));
                    return true;
                }
                if (db.deleteHome(p.getUniqueId(), args[0])) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Deleted home <yellow>" + TextUtil.escape(args[0]) + "</yellow>.</green>"));
                } else {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Home <white>" + TextUtil.escape(args[0]) + "</white> not found.</red>"));
                }
            }
            case "renamehome" -> {
                if (!TextUtil.hasPerm(p, "renamehome")) return noPerm(p);
                if (args.length < 2) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /renamehome <oldName> <newName></yellow>"));
                    return true;
                }
                String newName = sanitizeName(args[1]);
                if (newName.isEmpty()) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid new home name.</red>"));
                    return true;
                }
                if (db.getHome(p.getUniqueId(), newName) != null) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You already have a home named <white>" + newName + "</white>.</red>"));
                    return true;
                }
                if (db.renameHome(p.getUniqueId(), args[0], newName)) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Renamed home <white>" + TextUtil.escape(args[0])
                            + "</white> to <yellow>" + newName + "</yellow>.</green>"));
                } else {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Home <white>" + TextUtil.escape(args[0]) + "</white> not found.</red>"));
                }
            }
        }
        return true;
    }

    private void handleShare(Player owner, String homeName, String targetName) {
        HomeRecord h = db.getHome(owner.getUniqueId(), homeName);
        if (h == null) {
            owner.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have a home named <white>" + TextUtil.escape(homeName) + "</white>.</red>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || target.equals(owner) || TextUtil.isVanished(target, owner)) {
            owner.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        pendingShares.put(target.getUniqueId(), new SharedHomeInvite(
                owner.getUniqueId(), owner.getName(), h.name(), System.currentTimeMillis() + 60_000L));
        owner.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Invited <white>" + TextUtil.escape(target.getName())
                + "</white> to your home <yellow>" + h.name() + "</yellow> (valid 60s).</green>"));

        Component btn = TextUtil.mm("<green><bold>[✔ TELEPORT TO HOME]</bold></green>")
                .clickEvent(ClickEvent.runCommand("/home accept"))
                .hoverEvent(HoverEvent.showText(TextUtil.mm("<green>Click to teleport to " + TextUtil.escape(owner.getName()) + "'s home!</green>")));
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<white>" + TextUtil.escape(owner.getName())
                + "</white> <gold>invited you to visit their home <yellow>" + h.name() + "</yellow>!</gold> "));
        target.sendMessage(Component.text("  ").append(btn));
    }

    private void handleAcceptShare(Player guest) {
        SharedHomeInvite inv = pendingShares.remove(guest.getUniqueId());
        if (inv == null || System.currentTimeMillis() > inv.expiresAtMs()) {
            guest.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You have no active home share invite.</red>"));
            return;
        }
        HomeRecord h = db.getHome(inv.ownerUuid(), inv.homeName());
        if (h == null) {
            guest.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ That home no longer exists.</red>"));
            return;
        }
        plugin.getTeleportEngine().teleport(guest, () -> PlayerDataManager.toBukkitLocation(h.loc()),
                inv.ownerName() + "'s Home (" + h.name() + ")", true);
    }

    private static String sanitizeName(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }

    private boolean noPerm(Player p) {
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission for that.</red>"));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(sender instanceof Player p)) return out;
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1 && (cmd.equals("home") || cmd.equals("delhome") || cmd.equals("renamehome"))) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            if (cmd.equals("home")) {
                if ("share".startsWith(pref)) out.add("share");
                if ("accept".startsWith(pref)) out.add("accept");
            }
            for (HomeRecord h : db.listHomes(p.getUniqueId())) {
                if (h.name().startsWith(pref)) out.add(h.name());
            }
        } else if (args.length == 1 && cmd.equals("homes") && TextUtil.hasPerm(p, "home.others")) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!TextUtil.isVanished(online, p) && online.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                    out.add(online.getName());
                }
            }
        } else if (args.length == 2 && cmd.equals("home") && args[0].equalsIgnoreCase("share")) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            for (HomeRecord h : db.listHomes(p.getUniqueId())) {
                if (h.name().startsWith(pref)) out.add(h.name());
            }
        } else if (args.length == 3 && cmd.equals("home") && args[0].equalsIgnoreCase("share")) {
            String pref = args[2].toLowerCase(Locale.ROOT);
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.equals(p) && !TextUtil.isVanished(online, p)
                        && online.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                    out.add(online.getName());
                }
            }
        }
        return out;
    }
}
