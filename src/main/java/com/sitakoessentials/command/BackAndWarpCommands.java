package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.BackRecord;
import com.sitakoessentials.database.EssentialsDatabase.WarpRecord;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Multi-history /back + /backgui and /ewarp (/swarp), /setwarp, /delwarp, /warplist.
 * Intentionally leaves /warps and /warp to DeluxeMenus' custom Warps GUI!
 */
public final class BackAndWarpCommands implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;

    public BackAndWarpCommands(SitakoEssentialsPlugin plugin, EssentialsDatabase db) {
        this.plugin = plugin;
        this.db = db;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "backgui" -> {
                if (!(sender instanceof Player p)) return true;
                if (!TextUtil.hasPerm(p, "back.gui") && !TextUtil.hasPerm(p, "back")) return noPerm(p);
                plugin.getGuiManager().openBackGui(p);
            }
            case "back" -> {
                if (!(sender instanceof Player p)) return true;
                if (!TextUtil.hasPerm(p, "back")) return noPerm(p);
                if (args.length >= 1 && (args[0].equalsIgnoreCase("list") || args[0].equalsIgnoreCase("gui"))) {
                    if (!TextUtil.hasPerm(p, "back.gui")) {
                        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Back History GUI unlocks at Legend rank (use <yellow>/back</yellow> for your latest spot).</red>"));
                        return true;
                    }
                    plugin.getGuiManager().openBackGui(p);
                    return true;
                }
                List<BackRecord> hist = db.getBackHistory(p.getUniqueId(), 5);
                if (hist.isEmpty()) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You have no previous location to return to.</red>"));
                    return true;
                }
                int idx = 0;
                if (args.length >= 1 && TextUtil.hasPerm(p, "back.gui")) {
                    try {
                        idx = Math.max(0, Math.min(hist.size() - 1, Integer.parseInt(args[0]) - 1));
                    } catch (NumberFormatException ignored) {
                    }
                }
                BackRecord targetRec = null;
                for (int i = idx; i < hist.size(); i++) {
                    BackRecord r = hist.get(i);
                    if ("DEATH".equalsIgnoreCase(r.kind()) && !TextUtil.hasPerm(p, "back.ondeath")) {
                        continue;
                    }
                    targetRec = r;
                    break;
                }
                if (targetRec == null) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No accessible /back location found.</red>"));
                    return true;
                }
                Location dest = PlayerDataManager.toBukkitLocation(targetRec.loc());
                plugin.getTeleportEngine().teleport(p, () -> dest,
                        "DEATH".equalsIgnoreCase(targetRec.kind()) ? "Death Location" : "Previous Location", true);
            }
            case "ewarp" -> {
                if (args.length < 1) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /ewarp <warpName></yellow>"));
                    return true;
                }
                String warpName = args[0].toLowerCase(Locale.ROOT);
                Player target;
                if (args.length >= 2 && TextUtil.hasPerm(sender, "warp.otherplayers")) {
                    target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                        return true;
                    }
                } else if (sender instanceof Player p) {
                    target = p;
                } else {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>Specify a player from console.</red>"));
                    return true;
                }
                if (sender instanceof Player p && !TextUtil.hasPerm(p, "warp")
                        && !TextUtil.hasPerm(p, "warps." + warpName)
                        && !TextUtil.hasPerm(p, "warps.*")) {
                    return noPerm(p);
                }
                WarpRecord w = db.getWarp(warpName);
                if (w == null) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Warp <white>" + TextUtil.escape(warpName) + "</white> does not exist.</red>"));
                    return true;
                }
                Location dest = PlayerDataManager.toBukkitLocation(w.loc());
                plugin.getTeleportEngine().teleport(target, () -> dest, "Warp: " + w.name(), target.equals(sender));
            }
            case "setwarp" -> {
                if (!(sender instanceof Player p)) return true;
                if (!TextUtil.hasPerm(p, "setwarp")) return noPerm(p);
                if (args.length < 1) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /setwarp <name></yellow>"));
                    return true;
                }
                String name = args[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
                db.saveWarp(name, PlayerDataManager.fromBukkitLocation(p.getLocation()), p.getName());
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Warp <yellow>" + name + "</yellow> set!</green>"));
            }
            case "delwarp" -> {
                if (!TextUtil.hasPerm(sender, "delwarp")) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No permission.</red>"));
                    return true;
                }
                if (args.length < 1) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /delwarp <name></yellow>"));
                    return true;
                }
                if (db.deleteWarp(args[0])) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Deleted warp <yellow>" + TextUtil.escape(args[0]) + "</yellow>.</green>"));
                } else {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Warp not found.</red>"));
                }
            }
            case "warplist" -> {
                if (!TextUtil.hasPerm(sender, "warp.list") && !TextUtil.hasPerm(sender, "setwarp")) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No permission.</red>"));
                    return true;
                }
                List<WarpRecord> warps = db.listWarps();
                if (warps.isEmpty()) {
                    sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>No warps set.</yellow>"));
                    return true;
                }
                List<String> names = warps.stream().map(WarpRecord::name).toList();
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>Warps (<yellow>" + names.size()
                        + "</yellow>): <white>" + String.join("<gray>, </gray><white>", names) + "</white></gold>"));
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
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1 && ((cmd.equals("ewarp") && TextUtil.hasPerm(sender, "warp"))
                || (cmd.equals("delwarp") && TextUtil.hasPerm(sender, "delwarp")))) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            for (WarpRecord w : db.listWarps()) {
                if (w.name().startsWith(pref)) out.add(w.name());
            }
        } else if (args.length == 2 && cmd.equals("ewarp") && TextUtil.hasPerm(sender, "warp.others")) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!TextUtil.isVanished(online, sender) && online.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                    out.add(online.getName());
                }
            }
        } else if (args.length == 1 && cmd.equals("back") && TextUtil.hasPerm(sender, "back")) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            if (TextUtil.hasPerm(sender, "back.gui") && "gui".startsWith(pref)) out.add("gui");
            for (String s : List.of("list", "1", "2", "3", "4", "5")) {
                if (s.startsWith(pref)) out.add(s);
            }
        }
        return out;
    }
}
