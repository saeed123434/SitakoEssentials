package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.MailRecord;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Messaging, SocialSpy, AFK, Nicknames (with Hex/Gradient support), Mail Inbox, Seen, Whois, Ping, List, Suicide & Rules.
 */
public final class SocialCommands implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final PlayerDataManager data;

    public SocialCommands(SitakoEssentialsPlugin plugin, EssentialsDatabase db, PlayerDataManager data) {
        this.plugin = plugin;
        this.db = db;
        this.data = data;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "msg" -> handleMsg(sender, args);
            case "r" -> handleReply(sender, args);
            case "msgtoggle" -> handleMsgToggle(sender);
            case "socialspy" -> handleSocialSpy(sender);
            case "afk" -> handleAfk(sender, args);
            case "nick" -> handleNick(sender, args);
            case "mail" -> handleMail(sender, args);
            case "seen" -> handleSeen(sender, args);
            case "whois" -> handleWhois(sender, args);
            case "ping" -> handlePing(sender, args);
            case "list" -> handleList(sender);
            case "suicide" -> handleSuicide(sender);
            case "rules" -> handleRules(sender);
        }
        return true;
    }

    private void handleMsg(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "msg")) { noPerm(sender); return; }
        if (args.length < 2) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /msg <player> <message></yellow>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || TextUtil.isVanished(target, sender)) {
            sender.sendMessage(TextUtil.mm("<red>Error: Player not found.</red>"));
            return;
        }
        String body = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        sendPrivateMessage(sender, target, body);
    }

    private void handleReply(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "reply") && !TextUtil.hasPerm(p, "msg")) { noPerm(p); return; }
        if (args.length < 1) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /r <message></yellow>"));
            return;
        }
        UUID lastId = data.getLastReply(p.getUniqueId());
        Player target = lastId != null ? Bukkit.getPlayer(lastId) : null;
        if (target == null || !target.isOnline() || TextUtil.isVanished(target, p)) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You have nobody online to reply to.</red>"));
            return;
        }
        sendPrivateMessage(p, target, String.join(" ", args));
    }

    private void sendPrivateMessage(CommandSender sender, Player target, String body) {
        PlayerProfile tProf = data.getOrCreate(target.getUniqueId(), target.getName());
        if (!tProf.msgToggle() && !TextUtil.hasPerm(sender, "msgtoggle.bypass")) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ <white>" + TextUtil.escape(target.getName()) + "</white> has private messages disabled.</red>"));
            return;
        }
        String safeBody = TextUtil.escape(body);
        sender.sendMessage(TextUtil.mm("<gold>[<red>me</red> -> <red>" + TextUtil.escape(target.getName()) + "</red>]</gold> <white>" + safeBody + "</white>"));
        target.sendMessage(TextUtil.mm("<gold>[<red>" + TextUtil.escape(sender.getName()) + "</red> -> <red>me</red>]</gold> <white>" + safeBody + "</white>"));
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.5f);

        if (sender instanceof Player sp) {
            data.setLastReply(sp.getUniqueId(), target.getUniqueId());
        }
        // SocialSpy broadcast to moderators+
        Component spy = TextUtil.mm("<dark_gray>[<aqua>Spy</aqua>]</dark_gray> <gray>" + TextUtil.escape(sender.getName())
                + " -> " + TextUtil.escape(target.getName()) + ":</gray> <white>" + safeBody + "</white>");
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.equals(sender) || staff.equals(target)) continue;
            if (!TextUtil.hasPerm(staff, "socialspy")) continue;
            if (data.getOrCreate(staff.getUniqueId(), staff.getName()).socialSpy()) {
                staff.sendMessage(spy);
            }
        }
    }

    private void handleMsgToggle(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "msgtoggle")) { noPerm(p); return; }
        PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
        boolean next = !cur.msgToggle();
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                next, cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<green>✔ Private messages <bold>ENABLED</bold>.</green>"
                : "<red>✖ Private messages <bold>DISABLED</bold>.</red>")));
    }

    private void handleSocialSpy(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "socialspy")) { noPerm(p); return; }
        PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
        boolean next = !cur.socialSpy();
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), next, cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<aqua>✔ SocialSpy <bold>ENABLED</bold>.</aqua>"
                : "<yellow>✖ SocialSpy <bold>DISABLED</bold>.</yellow>")));
    }

    private void handleAfk(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "afk")) { noPerm(p); return; }
        boolean currently = data.isAfk(p.getUniqueId());
        String reason = args.length > 0 ? String.join(" ", args) : null;
        data.setAfk(p, !currently, reason);
    }

    private void handleNick(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "nick")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /nick <newName|off> [player]</yellow>"));
            return;
        }
        Player target;
        if (args.length >= 2 && TextUtil.hasPerm(sender, "nick.others")) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            return;
        }
        String raw = args[0];
        PlayerProfile cur = data.getOrCreate(target.getUniqueId(), target.getName());
        if (raw.equalsIgnoreCase("off") || raw.equalsIgnoreCase("reset")) {
            target.displayName(Component.text(target.getName()));
            data.saveProfile(new PlayerProfile(
                    cur.uuid(), cur.name(), cur.balance(), null,
                    cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                    cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                    cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
            ));
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Nickname reset for <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
            return;
        }

        Component comp;
        if (TextUtil.hasPerm(sender, "nick.rgb") && raw.contains("<")) {
            comp = TextUtil.mm(raw);
        } else if (TextUtil.hasPerm(sender, "nick.color")) {
            comp = TextUtil.LEGACY_AMP.deserialize(raw);
        } else {
            comp = Component.text(raw.replaceAll("&[0-9a-fk-orA-FK-OR]", ""));
        }
        target.displayName(comp);
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), raw,
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Nickname set to </green>").append(comp));
    }

    private void handleMail(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "mail")) { noPerm(p); return; }
        if (args.length == 0 || args[0].equalsIgnoreCase("read")) {
            List<MailRecord> list = db.getMail(p.getUniqueId());
            if (list.isEmpty()) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gray>Your mailbox is empty.</gray>"));
                return;
            }
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold><bold>✉ Your Mailbox (" + list.size() + ")</bold></gold>"));
            for (MailRecord m : list) {
                String badge = m.read() ? "<gray>[Read]</gray>" : "<green><bold>[NEW]</bold></green>";
                p.sendMessage(TextUtil.mm(" " + badge + " <yellow>" + TextUtil.escape(m.fromName())
                        + "</yellow> <dark_gray>(" + TextUtil.formatAgo(m.sentAt()) + "):</dark_gray> <white>"
                        + TextUtil.escape(m.message()) + "</white>"));
            }
            db.markAllMailRead(p.getUniqueId());
            return;
        }
        if (args[0].equalsIgnoreCase("clear")) {
            int n = db.clearMail(p.getUniqueId());
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Cleared <yellow>" + n + "</yellow> mail message(s).</green>"));
            return;
        }
        if (args[0].equalsIgnoreCase("send") && args.length >= 3) {
            PlayerProfile target = data.findByName(args[1]);
            Player online = Bukkit.getPlayerExact(args[1]);
            UUID toUuid = online != null ? online.getUniqueId() : (target != null ? target.uuid() : null);
            String toName = online != null ? online.getName() : (target != null ? target.name() : null);
            if (toUuid == null) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[1]) + "</white> has never joined.</red>"));
                return;
            }
            String body = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            db.sendMail(toUuid, p.getName(), body);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Mail sent to <white>" + TextUtil.escape(toName) + "</white>!</green>"));
            if (online != null && online.isOnline()) {
                online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
                online.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>✉ New mail from <yellow>" + TextUtil.escape(p.getName())
                        + "</yellow>! Type <green>/mail read</green>.</gold>"));
            }
            return;
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /mail <read|clear|send <player> <message>></yellow>"));
    }

    private void handleSeen(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "seen")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /seen <player></yellow>"));
            return;
        }
        Player online = Bukkit.getPlayerExact(args[0]);
        if (online != null && !TextUtil.isVanished(online, sender)) {
            PlayerProfile prof = data.getOrCreate(online.getUniqueId(), online.getName());
            sender.sendMessage(TextUtil.mm("<gold>Player <red>" + TextUtil.escape(online.getName())
                    + "</red> is <green>ONLINE</green> (logged in " + TextUtil.formatAgo(prof.lastLogin()) + ").</gold>"));
            if (TextUtil.hasPerm(sender, "seen.ip") && prof.lastIp() != null) {
                sender.sendMessage(TextUtil.mm("<gray> • IP: <white>" + prof.lastIp() + "</white></gray>"));
            }
            return;
        }
        PlayerProfile prof = data.findByName(args[0]);
        if (prof == null) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        sender.sendMessage(TextUtil.mm("<gold>Player <red>" + TextUtil.escape(prof.name())
                + "</red> has been <red>OFFLINE</red> since <yellow>" + TextUtil.formatAgo(prof.lastLogout()) + "</yellow>.</gold>"));
        if (prof.logoutLocation() != null) {
            sender.sendMessage(TextUtil.mm("<gray> • Last Location: <white>" + prof.logoutLocation().world()
                    + " (" + (int) prof.logoutLocation().x() + ", " + (int) prof.logoutLocation().y() + ", " + (int) prof.logoutLocation().z() + ")</white></gray>"));
        }
        if (TextUtil.hasPerm(sender, "seen.ip") && prof.lastIp() != null) {
            sender.sendMessage(TextUtil.mm("<gray> • Last IP: <white>" + prof.lastIp() + "</white></gray>"));
        }
    }

    private void handleWhois(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "whois") && !TextUtil.hasPerm(sender, "seen")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /whois <player></yellow>"));
            return;
        }
        Player online = Bukkit.getPlayerExact(args[0]);
        PlayerProfile prof = online != null ? data.getOrCreate(online.getUniqueId(), online.getName()) : data.findByName(args[0]);
        if (prof == null) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold><bold>Whois: <white>" + TextUtil.escape(prof.name()) + "</white></bold></gold>"));
        sender.sendMessage(TextUtil.mm("<gray> • Status: </gray>" + (online != null ? "<green>ONLINE</green>" : "<red>OFFLINE (" + TextUtil.formatAgo(prof.lastLogout()) + ")</red>")));
        sender.sendMessage(TextUtil.mm("<gray> • Balance: </gray><green>" + plugin.getEconomyManager().format(prof.balance()) + "</green>"));
        sender.sendMessage(TextUtil.mm("<gray> • Homes: </gray><yellow>" + db.listHomes(prof.uuid()).size() + "</yellow>"));
        if (online != null) {
            sender.sendMessage(TextUtil.mm("<gray> • World/Coords: </gray><white>" + online.getWorld().getName()
                    + " (" + online.getLocation().getBlockX() + ", " + online.getLocation().getBlockY() + ", " + online.getLocation().getBlockZ() + ")</white>"));
            sender.sendMessage(TextUtil.mm("<gray> • GameMode / Fly / God: </gray><aqua>" + online.getGameMode().name()
                    + "</aqua> | Fly=" + online.getAllowFlight() + " | God=" + prof.godMode()));
        }
        if ((TextUtil.hasPerm(sender, "whois.ip") || TextUtil.hasPerm(sender, "seen.ip")) && prof.lastIp() != null) {
            sender.sendMessage(TextUtil.mm("<gray> • IP: </gray><white>" + prof.lastIp() + "</white>"));
        }
    }

    private void handlePing(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "ping")) { noPerm(sender); return; }
        Player target = args.length >= 1 ? Bukkit.getPlayerExact(args[0]) : (sender instanceof Player p ? p : null);
        if (target == null || TextUtil.isVanished(target, sender)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        int ping = target.getPing();
        String color = ping < 80 ? "<green>" : (ping < 160 ? "<yellow>" : "<red>");
        sender.sendMessage(TextUtil.mm("<gray><white>" + TextUtil.escape(target.getName()) + "</white>'s ping: " + color + ping + "ms</" + color.substring(1) + "</gray>"));
    }

    private void handleList(CommandSender sender) {
        if (!TextUtil.hasPerm(sender, "list")) { noPerm(sender); return; }
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!TextUtil.isVanished(p, sender)) names.add(p.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        sender.sendMessage(TextUtil.mm("<gold>There are <red>" + names.size() + "</red> out of maximum <red>"
                + Bukkit.getMaxPlayers() + "</red> players online.</gold>"));
        sender.sendMessage(TextUtil.mm("<gold>Online: <white>" + String.join("<gray>, </gray><white>", names) + "</white></gold>"));
    }

    private void handleSuicide(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "suicide")) { noPerm(p); return; }
        p.setHealth(0.0);
    }

    private void handleRules(CommandSender sender) {
        if (!TextUtil.hasPerm(sender, "rules")) { noPerm(sender); return; }
        for (String line : plugin.getConfig().getStringList("rules")) {
            sender.sendMessage(TextUtil.mm(line));
        }
    }

    private void noPerm(CommandSender s) {
        s.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission for that.</red>"));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            if (cmd.equals("mail") && TextUtil.hasPerm(sender, "mail")) {
                for (String s : List.of("read", "send", "clear")) if (s.startsWith(pref)) out.add(s);
            } else if (cmd.equals("nick") && TextUtil.hasPerm(sender, "nick")) {
                if ("off".startsWith(pref)) out.add("off");
            } else if (cmd.equals("msg") && TextUtil.hasPerm(sender, "msg")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (sender instanceof Player sp && p.equals(sp)) continue;
                    if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
                }
            } else if ((cmd.equals("seen") && TextUtil.hasPerm(sender, "seen"))
                    || (cmd.equals("whois") && TextUtil.hasPerm(sender, "whois"))
                    || (cmd.equals("ping") && TextUtil.hasPerm(sender, "ping"))) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
                }
            }
        } else if (args.length == 2 && cmd.equals("mail") && args[0].equalsIgnoreCase("send") && TextUtil.hasPerm(sender, "mail")) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player sp && p.equals(sp)) continue;
                if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
            }
        } else if (args.length == 2 && cmd.equals("nick") && TextUtil.hasPerm(sender, "nick.others")) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
            }
        }
        return out;
    }
}
