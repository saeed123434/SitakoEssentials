package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.BalanceEntry;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.economy.EconomyManager;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Full Economy Command Suite: /bal, /pay (with 10k/2.5m shorthand + click-to-confirm large payments),
 * /paytoggle, /payconfirm, /baltop (+ /baltop gui), /eco, /worth, /setworth.
 */
public final class EconomyCommands implements CommandExecutor, TabCompleter {

    private record PendingLargePay(UUID targetUuid, String targetName, double amount, long expiresAtMs) {}

    private final SitakoEssentialsPlugin plugin;
    private final EconomyManager eco;
    private final PlayerDataManager data;
    private final EssentialsDatabase db;
    private final Map<UUID, PendingLargePay> pendingPayConfirms = new ConcurrentHashMap<>();

    public EconomyCommands(SitakoEssentialsPlugin plugin, EconomyManager eco, PlayerDataManager data, EssentialsDatabase db) {
        this.plugin = plugin;
        this.eco = eco;
        this.data = data;
        this.db = db;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "bal" -> handleBalance(sender, args);
            case "pay" -> handlePay(sender, args);
            case "paytoggle" -> handlePayToggle(sender);
            case "payconfirm" -> handlePayConfirmToggle(sender);
            case "baltop" -> handleBaltop(sender, args);
            case "eco" -> handleEco(sender, args);
            case "worth" -> handleWorth(sender);
            case "setworth" -> handleSetWorth(sender, args);
        }
        return true;
    }

    private void handleBalance(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "balance")) { noPerm(sender); return; }
        if (args.length >= 1) {
            Player online = Bukkit.getPlayerExact(args[0]);
            if (online != null) {
                double bal = eco.getBalance(online.getUniqueId(), online.getName());
                sender.sendMessage(TextUtil.mm("<gold>Balance of <red>" + TextUtil.escape(online.getName()) + "</red>: <green>" + eco.format(bal) + "</green></gold>"));
                return;
            }
            PlayerProfile prof = data.findByName(args[0]);
            if (prof == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            sender.sendMessage(TextUtil.mm("<gold>Balance of <red>" + TextUtil.escape(prof.name()) + "</red>: <green>" + eco.format(prof.balance()) + "</green></gold>"));
            return;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /bal <player></yellow>"));
            return;
        }
        double bal = eco.getBalance(p.getUniqueId(), p.getName());
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>Your Balance: <green><bold>" + eco.format(bal) + "</bold></green></gold>"));
    }

    private void handlePay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "pay")) { noPerm(p); return; }

        if (args.length == 1 && args[0].equalsIgnoreCase("confirm")) {
            PendingLargePay pend = pendingPayConfirms.remove(p.getUniqueId());
            if (pend == null || System.currentTimeMillis() > pend.expiresAtMs()) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ No pending payment to confirm.</red>"));
                return;
            }
            executePay(p, pend.targetUuid(), pend.targetName(), pend.amount());
            return;
        }

        if (args.length < 2) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /pay <player> <amount></yellow> <gray>(supports 10k, 2.5m, 1b)</gray>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || TextUtil.isVanished(target, p)) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not online.</red>"));
            return;
        }
        if (target.equals(p)) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You cannot pay yourself.</red>"));
            return;
        }
        double amount = TextUtil.parseAmount(args[1]);
        double minPay = plugin.getConfig().getDouble("economy.min-pay-amount", 1.0);
        if (Double.isNaN(amount) || amount < minPay) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid amount (minimum " + eco.format(minPay) + ").</red>"));
            return;
        }

        PlayerProfile targetProf = data.getOrCreate(target.getUniqueId(), target.getName());
        if (!targetProf.payToggle() && !TextUtil.hasPerm(p, "paytoggle.bypass")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ <white>" + TextUtil.escape(target.getName()) + "</white> is not accepting payments right now.</red>"));
            return;
        }
        if (!eco.has(p.getUniqueId(), p.getName(), amount)) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Insufficient funds! Your balance is <yellow>" + eco.format(eco.getBalance(p.getUniqueId(), p.getName())) + "</yellow>.</red>"));
            return;
        }

        PlayerProfile senderProf = data.getOrCreate(p.getUniqueId(), p.getName());
        double threshold = plugin.getConfig().getDouble("economy.large-pay-confirm-threshold", 50_000.0);
        if (senderProf.payConfirm() && amount >= threshold) {
            pendingPayConfirms.put(p.getUniqueId(), new PendingLargePay(
                    target.getUniqueId(), target.getName(), amount, System.currentTimeMillis() + 30_000L));
            Component btn = TextUtil.mm("<green><bold>[✔ CONFIRM PAY " + eco.format(amount) + "]</bold></green>")
                    .clickEvent(ClickEvent.runCommand("/pay confirm"))
                    .hoverEvent(HoverEvent.showText(TextUtil.mm("<green>Click to send " + eco.format(amount) + " to " + TextUtil.escape(target.getName()) + "</green>")));
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>⚠ Large payment: confirm sending <green>" + eco.format(amount)
                    + "</green> to <white>" + TextUtil.escape(target.getName()) + "</white> (30s): </yellow>").append(btn));
            return;
        }

        executePay(p, target.getUniqueId(), target.getName(), amount);
    }

    private void executePay(Player sender, UUID targetUuid, String targetName, double amount) {
        if (!eco.withdraw(sender.getUniqueId(), sender.getName(), amount)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Insufficient funds.</red>"));
            return;
        }
        eco.deposit(targetUuid, targetName, amount);
        sender.playSound(sender.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Sent <yellow>" + eco.format(amount)
                + "</yellow> to <white>" + TextUtil.escape(targetName) + "</white>.</green>"));
        Player target = Bukkit.getPlayer(targetUuid);
        if (target != null && target.isOnline()) {
            target.playSound(target.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.5f);
            target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ You received <yellow>" + eco.format(amount)
                    + "</yellow> from <white>" + TextUtil.escape(sender.getName()) + "</white>!</green>"));
        }
    }

    private void handlePayToggle(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "paytoggle")) { noPerm(p); return; }
        PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
        boolean next = !cur.payToggle();
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), next, cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<green>✔ Incoming payments <bold>ENABLED</bold>.</green>"
                : "<red>✖ Incoming payments <bold>DISABLED</bold>.</red>")));
    }

    private void handlePayConfirmToggle(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "payconfirm") && !TextUtil.hasPerm(p, "payconfirmtoggle")) { noPerm(p); return; }
        PlayerProfile cur = data.getOrCreate(p.getUniqueId(), p.getName());
        boolean next = !cur.payConfirm();
        data.saveProfile(new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), next,
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        ));
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + (next
                ? "<green>✔ Large payment confirmation <bold>ENABLED</bold>.</green>"
                : "<yellow>✖ Large payment confirmation <bold>DISABLED</bold>.</yellow>")));
    }

    private void handleBaltop(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "baltop") && !TextUtil.hasPerm(sender, "balancetop")) {
            noPerm(sender);
            return;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("gui") && sender instanceof Player p) {
            plugin.getGuiManager().openBaltopGui(p);
            return;
        }
        int page = 1;
        if (args.length >= 1) {
            try { page = Math.max(1, Integer.parseInt(args[0])); } catch (NumberFormatException ignored) {}
        }
        int pageSize = 10;
        List<BalanceEntry> entries = eco.getTopBalances(pageSize, (page - 1) * pageSize);
        sender.sendMessage(TextUtil.mm("<gradient:#FFD54F:#00E676><bold>✦ TOP RICHEST PLAYERS (Page " + page + ") ✦</bold></gradient> <gray>| Total: <green>"
                + eco.format(eco.getServerTotalMoney()) + "</green></gray>"));
        int rank = (page - 1) * pageSize + 1;
        for (BalanceEntry e : entries) {
            sender.sendMessage(TextUtil.mm("<gray> " + rank + ". </gray><white>" + TextUtil.escape(e.name())
                    + "</white> <dark_gray>—</dark_gray> <green>" + eco.format(e.balance()) + "</green>"));
            rank++;
        }
        if (sender instanceof Player) {
            sender.sendMessage(TextUtil.mm("<gray>Tip: Type <yellow>/baltop gui</yellow> for the interactive Top Rich menu!</gray>"));
        }
    }

    private void handleEco(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "eco")) { noPerm(sender); return; }
        if (args.length < 2) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /eco <give|take|set|reset> <player> [amount]</yellow>"));
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        OfflinePlayer target = resolvePlayer(args[1]);
        String tName = target.getName() != null ? target.getName() : args[1];

        if (action.equals("reset")) {
            double start = plugin.getConfig().getDouble("economy.starting-balance", 500.0);
            eco.setBalance(target.getUniqueId(), tName, start);
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Reset <white>" + TextUtil.escape(tName) + "</white>'s balance to <yellow>" + eco.format(start) + "</yellow>.</green>"));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /eco " + action + " <player> <amount></yellow>"));
            return;
        }
        double amt = TextUtil.parseAmount(args[2]);
        if (Double.isNaN(amt)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid amount.</red>"));
            return;
        }
        switch (action) {
            case "give", "add" -> {
                eco.deposit(target.getUniqueId(), tName, amt);
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Added <yellow>" + eco.format(amt)
                        + "</yellow> to <white>" + TextUtil.escape(tName) + "</white> (New: <green>"
                        + eco.format(eco.getBalance(target.getUniqueId(), tName)) + "</green>).</green>"));
            }
            case "take", "remove" -> {
                double cur = eco.getBalance(target.getUniqueId(), tName);
                eco.setBalance(target.getUniqueId(), tName, Math.max(0.0, cur - amt));
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Removed <yellow>" + eco.format(amt)
                        + "</yellow> from <white>" + TextUtil.escape(tName) + "</white> (New: <green>"
                        + eco.format(eco.getBalance(target.getUniqueId(), tName)) + "</green>).</green>"));
            }
            case "set" -> {
                eco.setBalance(target.getUniqueId(), tName, amt);
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set <white>" + TextUtil.escape(tName)
                        + "</white>'s balance to <yellow>" + eco.format(amt) + "</yellow>.</green>"));
            }
            default -> sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /eco <give|take|set|reset> <player> [amount]</yellow>"));
        }
    }

    private void handleWorth(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "worth")) { noPerm(p); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold an item to check its worth.</red>"));
            return;
        }
        Double price = db.getWorth(hand.getType().name());
        if (price == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow><white>" + hand.getType().name() + "</white> has no configured worth price.</yellow>"));
            return;
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold><white>" + hand.getType().name() + "</white> x" + hand.getAmount()
                + " is worth <green><bold>" + eco.format(price * hand.getAmount()) + "</bold></green> <gray>(" + eco.format(price) + " each)</gray>.</gold>"));
    }

    private void handleSetWorth(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "setworth")) { noPerm(p); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || args.length < 1) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Hold an item and run /setworth <price></yellow>"));
            return;
        }
        double price = TextUtil.parseAmount(args[0]);
        if (Double.isNaN(price)) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid price.</red>"));
            return;
        }
        db.setWorth(hand.getType().name(), price);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set worth of <white>" + hand.getType().name()
                + "</white> to <yellow>" + eco.format(price) + "</yellow>.</green>"));
    }

    private static OfflinePlayer resolvePlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        return online != null ? online : Bukkit.getOfflinePlayer(name);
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
            if (cmd.equals("eco") && TextUtil.hasPerm(sender, "eco")) {
                for (String s : List.of("give", "take", "set", "reset")) if (s.startsWith(pref)) out.add(s);
            } else if (cmd.equals("baltop") && TextUtil.hasPerm(sender, "baltop")) {
                for (String s : List.of("gui", "1", "2", "3")) if (s.startsWith(pref)) out.add(s);
            } else if (cmd.equals("pay") && TextUtil.hasPerm(sender, "pay")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (sender instanceof Player sp && p.equals(sp)) continue;
                    if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
                }
            } else if (cmd.equals("bal") && TextUtil.hasPerm(sender, "balance")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
                }
            } else if (cmd.equals("setworth") && TextUtil.hasPerm(sender, "setworth")) {
                for (String s : List.of("10", "100", "500", "1k", "10k")) if (s.startsWith(pref)) out.add(s);
            }
        } else if (args.length == 2 && cmd.equals("eco") && TextUtil.hasPerm(sender, "eco")) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
            }
        } else if ((args.length == 2 && cmd.equals("pay") && TextUtil.hasPerm(sender, "pay"))
                || (args.length == 3 && cmd.equals("eco") && TextUtil.hasPerm(sender, "eco") && !args[0].equalsIgnoreCase("reset"))) {
            String pref = args[args.length - 1].toLowerCase(Locale.ROOT);
            for (String s : List.of("100", "1k", "10k", "100k", "1m")) if (s.startsWith(pref)) out.add(s);
        }
        return out;
    }
}
