package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.teleport.TpaManager;
import com.sitakoessentials.teleport.TpaManager.RequestType;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TpaCommands implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final TpaManager tpa;
    private final PlayerDataManager data;

    public TpaCommands(SitakoEssentialsPlugin plugin, TpaManager tpa, PlayerDataManager data) {
        this.plugin = plugin;
        this.tpa = tpa;
        this.data = data;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>Only players can use teleport commands.</red>"));
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "tpa" -> {
                if (!TextUtil.hasPerm(p, "tpa")) return noPerm(p);
                if (args.length < 1) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tpa <player></yellow>"));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null || TextUtil.isVanished(target, p)) {
                    p.sendMessage(TextUtil.mm("<red>Error: Player not found.</red>"));
                    return true;
                }
                tpa.sendRequest(p, target, RequestType.TPA);
            }
            case "tpahere" -> {
                if (!TextUtil.hasPerm(p, "tpahere")) return noPerm(p);
                if (args.length < 1) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tpahere <player></yellow>"));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null || TextUtil.isVanished(target, p)) {
                    p.sendMessage(TextUtil.mm("<red>Error: Player not found.</red>"));
                    return true;
                }
                tpa.sendRequest(p, target, RequestType.TPA_HERE);
            }
            case "tpaall" -> {
                if (!TextUtil.hasPerm(p, "tpaall")) return noPerm(p);
                int count = 0;
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (other.equals(p)) continue;
                    tpa.sendRequest(p, other, RequestType.TPA_HERE);
                    count++;
                }
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Sent teleport-here request to <yellow>" + count + "</yellow> players.</green>"));
            }
            case "tpaccept" -> {
                if (!TextUtil.hasPerm(p, "tpaccept")) return noPerm(p);
                tpa.accept(p, args.length > 0 ? args[0] : null);
            }
            case "tpdeny" -> {
                if (!TextUtil.hasPerm(p, "tpdeny")) return noPerm(p);
                tpa.deny(p, args.length > 0 ? args[0] : null);
            }
            case "tpacancel" -> {
                if (!TextUtil.hasPerm(p, "tpacancel")) return noPerm(p);
                int removed = tpa.cancelOutgoing(p, args.length > 0 ? args[0] : null);
                if (removed > 0) {
                    p.sendMessage(TextUtil.mm("<gold>All outstanding teleport requests have been cancelled.</gold>"));
                } else {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>You have no outgoing teleport requests to cancel.</yellow>"));
                }
            }
            case "tptoggle" -> {
                if (!TextUtil.hasPerm(p, "tptoggle")) return noPerm(p);
                PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
                boolean next = !cur.tpToggle();
                data.saveProfile(new PlayerProfile(
                        cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                        next, cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                        cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                        cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
                ));
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                        ? "<green>✔ Incoming teleport requests are now <bold>ENABLED</bold>.</green>"
                        : "<red>✖ Incoming teleport requests are now <bold>DISABLED</bold>.</red>")));
            }
            case "tpauto" -> {
                if (!TextUtil.hasPerm(p, "tpauto")) return noPerm(p);
                PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
                boolean next = !cur.tpAuto();
                data.saveProfile(new PlayerProfile(
                        cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                        cur.tpToggle(), next, cur.payToggle(), cur.payConfirm(),
                        cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                        cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
                ));
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                        ? "<green>✔ TPA Auto-Accept is now <bold>ON</bold>.</green>"
                        : "<yellow>TPA Auto-Accept is now <bold>OFF</bold>.</yellow>")));
            }
        }
        return true;
    }

    private boolean noPerm(Player p) {
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission for that.</red>"));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length != 1) return out;
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        String pref = args[0].toLowerCase(Locale.ROOT);
        if ((cmd.equals("tpaccept") || cmd.equals("tpdeny")) && sender instanceof Player p) {
            for (String n : tpa.getIncomingRequesterNames(p.getUniqueId())) {
                if (n.toLowerCase(Locale.ROOT).startsWith(pref)) out.add(n);
            }
        } else if ((cmd.equals("tpa") && TextUtil.hasPerm(sender, "tpa"))
                || (cmd.equals("tpahere") && TextUtil.hasPerm(sender, "tpahere"))
                || (cmd.equals("tpacancel") && TextUtil.hasPerm(sender, "tpacancel"))) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player sp && online.equals(sp)) continue;
                if (TextUtil.isVanished(online, sender)) continue;
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(online.getName());
            }
        }
        return out;
    }
}
