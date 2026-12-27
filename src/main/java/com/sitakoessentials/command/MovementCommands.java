package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Flight (with trail GUI, safe-login, combat lock & fall-grace), Speed, God, Top, Bottom, Jump,
 * TP, TPHere, TPPos, TPAll, TPOffline, and World teleport commands.
 */
public final class MovementCommands implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final PlayerDataManager data;

    public MovementCommands(SitakoEssentialsPlugin plugin, PlayerDataManager data) {
        this.plugin = plugin;
        this.data = data;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "fly" -> handleFly(sender, args);
            case "speed" -> handleSpeed(sender, label, args);
            case "god" -> handleGod(sender, args);
            case "top" -> handleTop(sender);
            case "bottom" -> handleBottom(sender);
            case "jump" -> handleJump(sender);
            case "tp" -> handleTp(sender, args);
            case "tphere" -> handleTpHere(sender, args);
            case "tppos" -> handleTpPos(sender, args);
            case "tpall" -> handleTpAll(sender);
            case "tpoffline" -> handleTpOffline(sender, args);
            case "world" -> handleWorld(sender, args);
        }
        return true;
    }

    private void handleFly(CommandSender sender, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("trail")) {
            if (!(sender instanceof Player p)) return;
            if (!TextUtil.hasPerm(p, "fly.trail") && !TextUtil.hasPerm(p, "fly")) {
                noPerm(p);
                return;
            }
            plugin.getGuiManager().openFlyTrailGui(p);
            return;
        }
        Player target;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "fly.others")) {
                noPerm(sender);
                return;
            }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            if (sender instanceof Player actor && !actor.equals(target)
                    && data.isBlockedByStaffShield(actor, "/fly " + target.getName())) {
                return;
            }
        } else {
            if (!(sender instanceof Player p)) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /fly <player></yellow>"));
                return;
            }
            if (!TextUtil.hasPerm(p, "fly")) {
                noPerm(p);
                return;
            }
            long lockRem = data.getCombatFlightLockRemainingSec(p.getUniqueId());
            if (lockRem > 0L && !p.getAllowFlight() && !TextUtil.hasPerm(p, "fly.combat.bypass")) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>⚔ You cannot enable flight during PvP combat (<white>" + lockRem + "s</white> remaining)!</red>"));
                return;
            }
            target = p;
        }

        boolean next = !target.getAllowFlight();
        if (!next && target.getGameMode() != GameMode.CREATIVE && target.getGameMode() != GameMode.SPECTATOR) {
            int grace = Math.max(0, plugin.getConfig().getInt("flight.disable-fall-grace-seconds", 5));
            data.grantFallGrace(target.getUniqueId(), grace);
            target.setFlying(false);
        }
        target.setAllowFlight(next);

        PlayerProfile cur = data.getOrCreate(target.getUniqueId(), target.getName());
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), next, cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));

        target.playSound(target.getLocation(), next ? Sound.ENTITY_PHANTOM_FLAP : Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, next ? 1.4f : 0.8f);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<green>✔ Flight mode <bold>ENABLED</bold>!</green> <gray>(Customize particles: <aqua>/fly trail</aqua>)</gray>"
                : "<yellow>✖ Flight mode <bold>DISABLED</bold>.</yellow>")));
        if (!target.equals(sender)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Flight for <white>" + TextUtil.escape(target.getName())
                    + "</white> set to <yellow>" + (next ? "ON" : "OFF") + "</yellow>.</green>"));
        }
    }

    private void handleSpeed(CommandSender sender, String label, String[] args) {
        if (!TextUtil.hasPerm(sender, "speed") && !TextUtil.hasPerm(sender, "speed.fly") && !TextUtil.hasPerm(sender, "speed.walk")) {
            noPerm(sender);
            return;
        }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /speed <1-10|reset> [fly|walk] [player]</yellow>"));
            return;
        }
        boolean isReset = args[0].equalsIgnoreCase("reset");
        float num = 1.0f;
        if (!isReset) {
            try {
                num = Float.parseFloat(args[0]);
            } catch (NumberFormatException e) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Enter a speed between 1 and 10 (or 'reset').</red>"));
                return;
            }
            num = Math.max(0.1f, Math.min(10.0f, num));
        }

        Boolean forceFly = null;
        if (label.equalsIgnoreCase("flyspeed")) forceFly = true;
        else if (label.equalsIgnoreCase("walkspeed")) forceFly = false;

        Player target = (sender instanceof Player p) ? p : null;
        for (int i = 1; i < args.length; i++) {
            String a = args[i].toLowerCase(Locale.ROOT);
            if (a.equals("fly") || a.equals("flying")) forceFly = true;
            else if (a.equals("walk") || a.equals("walking")) forceFly = false;
            else if (TextUtil.hasPerm(sender, "speed.others")) {
                Player found = Bukkit.getPlayerExact(args[i]);
                if (found != null) target = found;
            }
        }
        if (target == null) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Specify an online player.</red>"));
            return;
        }
        boolean flyMode = forceFly != null ? forceFly : target.isFlying();
        if (isReset) {
            if (flyMode) target.setFlySpeed(0.1f);
            else target.setWalkSpeed(0.2f);
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Reset " + (flyMode ? "fly" : "walk")
                    + " speed for <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
            return;
        }
        float raw = flyMode ? Math.min(1.0f, num * 0.1f) : Math.min(1.0f, 0.2f + ((num - 1.0f) * 0.088f));
        if (flyMode) target.setFlySpeed(raw);
        else target.setWalkSpeed(raw);
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set " + (flyMode ? "fly" : "walk")
                + " speed to <yellow>" + num + "</yellow> for <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
    }

    private void handleGod(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "god.others")) {
                noPerm(sender);
                return;
            }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            if (sender instanceof Player actor && !actor.equals(target)
                    && data.isBlockedByStaffShield(actor, "/god " + target.getName())) {
                return;
            }
        } else if (sender instanceof Player p) {
            if (!TextUtil.hasPerm(p, "god")) {
                noPerm(p);
                return;
            }
            target = p;
        } else {
            return;
        }
        PlayerProfile cur = data.getOrCreate(target.getUniqueId(), target.getName());
        boolean next = !cur.godMode();
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), next, cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<green>✔ God Mode <bold>ENABLED</bold>.</green>"
                : "<yellow>✖ God Mode <bold>DISABLED</bold>.</yellow>")));
        if (!target.equals(sender)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ God Mode for <white>"
                    + TextUtil.escape(target.getName()) + "</white>: <yellow>" + (next ? "ON" : "OFF") + "</yellow>.</green>"));
        }
    }

    private void handleTop(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "top")) { noPerm(p); return; }
        Location cur = p.getLocation();
        int topY = cur.getWorld().getHighestBlockYAt(cur.getBlockX(), cur.getBlockZ());
        Location dest = new Location(cur.getWorld(), cur.getBlockX() + 0.5, topY + 1.0, cur.getBlockZ() + 0.5, cur.getYaw(), cur.getPitch());
        plugin.getTeleportEngine().executeTeleport(p, dest, "Top");
    }

    private void handleBottom(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "bottom")) { noPerm(p); return; }
        Location cur = p.getLocation();
        World w = cur.getWorld();
        for (int y = w.getMinHeight() + 1; y < cur.getBlockY(); y++) {
            Block below = w.getBlockAt(cur.getBlockX(), y - 1, cur.getBlockZ());
            Block feet = w.getBlockAt(cur.getBlockX(), y, cur.getBlockZ());
            Block head = w.getBlockAt(cur.getBlockX(), y + 1, cur.getBlockZ());
            if (below.getType().isSolid() && !feet.getType().isSolid() && !head.getType().isSolid()) {
                Location dest = new Location(w, cur.getBlockX() + 0.5, y, cur.getBlockZ() + 0.5, cur.getYaw(), cur.getPitch());
                plugin.getTeleportEngine().executeTeleport(p, dest, "Bottom");
                return;
            }
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No safe space found below you.</red>"));
    }

    private void handleJump(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "jump")) { noPerm(p); return; }
        Block target = p.getTargetBlockExact(120);
        if (target == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No block in sight (max 120 blocks).</red>"));
            return;
        }
        Location dest = target.getLocation().add(0.5, 1.0, 0.5);
        dest.setYaw(p.getLocation().getYaw());
        dest.setPitch(p.getLocation().getPitch());
        plugin.getTeleportEngine().executeTeleport(p, dest, "Target Block");
    }

    private void handleTp(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "tp") && !TextUtil.hasPerm(sender, "tpo")) {
            noPerm(sender);
            return;
        }
        if (args.length == 1 && sender instanceof Player p) {
            Player dest = Bukkit.getPlayerExact(args[0]);
            if (dest == null) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            if (data.isBlockedByStaffShield(p, "/tp " + dest.getName())) return;
            plugin.getTeleportEngine().executeTeleport(p, dest.getLocation(), dest.getName());
        } else if (args.length >= 2) {
            if (!TextUtil.hasPerm(sender, "tp.others")) {
                noPerm(sender);
                return;
            }
            Player a = Bukkit.getPlayerExact(args[0]);
            Player b = Bukkit.getPlayerExact(args[1]);
            if (a == null || b == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ One or both players are offline.</red>"));
                return;
            }
            if (sender instanceof Player actor && (data.isBlockedByStaffShield(actor, "/tp " + a.getName())
                    || data.isBlockedByStaffShield(actor, "/tp " + b.getName()))) {
                return;
            }
            plugin.getTeleportEngine().executeTeleport(a, b.getLocation(), b.getName());
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Teleported <white>" + TextUtil.escape(a.getName())
                    + "</white> to <white>" + TextUtil.escape(b.getName()) + "</white>.</green>"));
        } else {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tp <player> [target]</yellow>"));
        }
    }

    private void handleTpHere(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "tphere") && !TextUtil.hasPerm(p, "tpohere")) {
            noPerm(p);
            return;
        }
        if (args.length < 1) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tphere <player></yellow>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        if (data.isBlockedByStaffShield(p, "/tphere " + target.getName())) return;
        plugin.getTeleportEngine().executeTeleport(target, p.getLocation(), p.getName());
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Teleported <white>" + TextUtil.escape(target.getName()) + "</white> to you.</green>"));
    }

    private void handleTpPos(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "tppos") && !TextUtil.hasPerm(p, "tp.position")) {
            noPerm(p);
            return;
        }
        if (args.length < 3) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tppos <x> <y> <z> [world]</yellow>"));
            return;
        }
        try {
            double x = Double.parseDouble(args[0]);
            double y = Double.parseDouble(args[1]);
            double z = Double.parseDouble(args[2]);
            World w = args.length >= 4 ? Bukkit.getWorld(args[3]) : p.getWorld();
            if (w == null) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ World not found.</red>"));
                return;
            }
            plugin.getTeleportEngine().executeTeleport(p, new Location(w, x, y, z, p.getLocation().getYaw(), p.getLocation().getPitch()),
                    (int) x + ", " + (int) y + ", " + (int) z);
        } catch (NumberFormatException e) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Coordinates must be valid numbers.</red>"));
        }
    }

    private void handleTpAll(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "tpall")) { noPerm(p); return; }
        int n = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p)) continue;
            if (data.isBlockedByStaffShield(p, "/tphere " + other.getName())) continue;
            plugin.getTeleportEngine().executeTeleport(other, p.getLocation(), p.getName());
            n++;
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Teleported <yellow>" + n + "</yellow> players to you.</green>"));
    }

    private void handleTpOffline(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "tpoffline")) { noPerm(p); return; }
        if (args.length < 1) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /tpoffline <player></yellow>"));
            return;
        }
        PlayerProfile prof = data.findByName(args[0]);
        if (prof == null || prof.logoutLocation() == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No saved logout location for <white>" + TextUtil.escape(args[0]) + "</white>.</red>"));
            return;
        }
        Location dest = PlayerDataManager.toBukkitLocation(prof.logoutLocation());
        plugin.getTeleportEngine().executeTeleport(p, dest, prof.name() + "'s Logout Spot");
    }

    private void handleWorld(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "world") && !TextUtil.hasPerm(p, "worlds")) { noPerm(p); return; }
        if (args.length < 1) {
            List<String> worlds = Bukkit.getWorlds().stream().map(World::getName).toList();
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>Loaded Worlds: <white>" + String.join("<gray>, </gray><white>", worlds) + "</white></gold>"));
            return;
        }
        World w = Bukkit.getWorld(args[0]);
        if (w == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ World not found: <white>" + TextUtil.escape(args[0]) + "</white></red>"));
            return;
        }
        plugin.getTeleportEngine().executeTeleport(p, w.getSpawnLocation(), "World: " + w.getName());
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
            switch (cmd) {
                case "fly" -> {
                    if (TextUtil.hasPerm(sender, "fly.trail") && "trail".startsWith(pref)) out.add("trail");
                    if (TextUtil.hasPerm(sender, "fly.others")) addOnline(out, sender, pref);
                }
                case "world" -> {
                    if (TextUtil.hasPerm(sender, "world") || TextUtil.hasPerm(sender, "worlds")) {
                        for (World w : Bukkit.getWorlds()) {
                            if (w.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(w.getName());
                        }
                    }
                }
                case "speed" -> {
                    if (TextUtil.hasPerm(sender, "speed")) {
                        for (String s : List.of("1", "2", "3", "5", "10", "reset")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "god" -> {
                    if (TextUtil.hasPerm(sender, "god.others")) addOnline(out, sender, pref);
                }
                case "tp" -> {
                    if (TextUtil.hasPerm(sender, "tp") || TextUtil.hasPerm(sender, "tpo")) addOnline(out, sender, pref);
                }
                case "tphere" -> {
                    if (TextUtil.hasPerm(sender, "tphere") || TextUtil.hasPerm(sender, "tpohere")) addOnline(out, sender, pref);
                }
                case "tpoffline" -> {
                    if (TextUtil.hasPerm(sender, "tpoffline")) addOnline(out, sender, pref);
                }
                case "tppos" -> {
                    if (TextUtil.hasPerm(sender, "tppos") && sender instanceof Player p) {
                        String x = String.valueOf(p.getLocation().getBlockX());
                        if (x.startsWith(pref)) out.add(x);
                    }
                }
                default -> {
                    // top, bottom, jump, tpall -> no args
                }
            }
        } else if (args.length == 2) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            if (cmd.equals("tp") && TextUtil.hasPerm(sender, "tp.others")) {
                addOnline(out, sender, pref);
            } else if (cmd.equals("speed") && TextUtil.hasPerm(sender, "speed")) {
                for (String s : List.of("walk", "fly")) if (s.startsWith(pref)) out.add(s);
            } else if (cmd.equals("tppos") && TextUtil.hasPerm(sender, "tppos") && sender instanceof Player p) {
                String y = String.valueOf(p.getLocation().getBlockY());
                if (y.startsWith(pref)) out.add(y);
            }
        } else if (args.length == 3) {
            String pref = args[2].toLowerCase(Locale.ROOT);
            if (cmd.equals("speed") && TextUtil.hasPerm(sender, "speed.others")) {
                addOnline(out, sender, pref);
            } else if (cmd.equals("tppos") && TextUtil.hasPerm(sender, "tppos") && sender instanceof Player p) {
                String z = String.valueOf(p.getLocation().getBlockZ());
                if (z.startsWith(pref)) out.add(z);
            }
        } else if (args.length == 4 && cmd.equals("tppos") && TextUtil.hasPerm(sender, "tppos")) {
            String pref = args[3].toLowerCase(Locale.ROOT);
            for (World w : Bukkit.getWorlds()) {
                if (w.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(w.getName());
            }
        }
        return out;
    }

    private static void addOnline(List<String> out, CommandSender sender, String pref) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
        }
    }
}
