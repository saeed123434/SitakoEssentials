package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.util.TextUtil;
import com.sitakoessentials.vault.VaultManager;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Player Vaults command suite:
 * - /pv | /vault | /vaults            -> Interactive Vault Selector GUI
 * - /pv <1..27>                       -> Open Vault #N directly
 * - /pv rename <#> <name|reset>       -> Rename a vault
 * - /pv icon <#>                      -> Set a vault's selector icon to held item
 * - /pv <player> [number]             -> Staff inspection/editing of another player's vaults
 */
public final class VaultCommand implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final VaultManager vaultManager;

    public VaultCommand(SitakoEssentialsPlugin plugin, VaultManager vaultManager) {
        this.plugin = plugin;
        this.vaultManager = vaultManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return true;
        }
        if (!TextUtil.hasPerm(p, "vault") && !TextUtil.hasPerm(p, "vault.others")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission to use Player Vaults.</red>"));
            return true;
        }

        // /pv (no args) -> Open Vault Selector GUI
        if (args.length == 0) {
            vaultManager.openSelectorGui(p, p.getUniqueId(), p.getName());
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        // /pv rename <number> <newName|reset>
        if (sub.equals("rename") || sub.equals("name")) {
            if (args.length < 3) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /pv rename <number> <name|reset></yellow>"));
                return true;
            }
            int num = parsePositiveInt(args[1]);
            int max = vaultManager.resolveMaxVaults(p);
            if (num < 1 || num > max) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Pick one of your unlocked vaults (1-" + max + ").</red>"));
                return true;
            }
            String rawName = String.join(" ", Arrays.copyOfRange(args, 2, args.length)).trim();
            if (rawName.equalsIgnoreCase("reset") || rawName.equalsIgnoreCase("clear")) {
                plugin.getDatabase().updateVaultTitle(p.getUniqueId(), num, null);
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Reset Vault #" + num + "'s custom name.</green>"));
                return true;
            }
            if (rawName.length() > 24) {
                rawName = rawName.substring(0, 24);
            }
            plugin.getDatabase().updateVaultTitle(p.getUniqueId(), num, rawName);
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Renamed Vault #" + num + " to <yellow>" + TextUtil.escape(rawName) + "</yellow>!</green>"));
            return true;
        }

        // /pv icon <number>
        if (sub.equals("icon")) {
            if (args.length < 2) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /pv icon <number></yellow>"));
                return true;
            }
            int num = parsePositiveInt(args[1]);
            int max = vaultManager.resolveMaxVaults(p);
            if (num < 1 || num > max) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Pick one of your unlocked vaults (1-" + max + ").</red>"));
                return true;
            }
            ItemStack held = p.getInventory().getItemInMainHand();
            if (held == null || held.getType().isAir()) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold the item you want to use as Vault #" + num + "'s icon.</red>"));
                return true;
            }
            plugin.getDatabase().updateVaultIcon(p.getUniqueId(), num, held.getType().name());
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Updated Vault #" + num + "'s icon to <yellow>" + held.getType().name() + "</yellow>!</green>"));
            return true;
        }

        // /pv <number> -> Open own vault directly
        int directNum = parsePositiveInt(args[0]);
        if (directNum > 0) {
            vaultManager.openVault(p, p.getUniqueId(), p.getName(), directNum, false);
            return true;
        }

        // /pv <player> [number] -> Staff inspection
        if (!TextUtil.hasPerm(p, "vault.others")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /pv [number | rename <#> <name> | icon <#>]</yellow>"));
            return true;
        }

        Player online = Bukkit.getPlayerExact(args[0]);
        PlayerProfile targetProf = online != null
                ? plugin.getPlayerDataManager().getOrCreate(online.getUniqueId(), online.getName())
                : plugin.getPlayerDataManager().findByName(args[0]);
        if (targetProf == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[0]) + "</white> not found.</red>"));
            return true;
        }

        if (args.length >= 2) {
            int num = parsePositiveInt(args[1]);
            if (num < 1) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid vault number.</red>"));
                return true;
            }
            boolean readOnly = !p.getUniqueId().equals(targetProf.uuid()) && !TextUtil.hasPerm(p, "vault.others.modify");
            vaultManager.openVault(p, targetProf.uuid(), targetProf.name(), num, readOnly);
        } else {
            vaultManager.openSelectorGui(p, targetProf.uuid(), targetProf.name());
        }
        return true;
    }

    private static int parsePositiveInt(String s) {
        try {
            int v = Integer.parseInt(s);
            return v > 0 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(sender instanceof Player p)) return out;

        if (args.length == 1) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            int max = vaultManager.resolveMaxVaults(p);
            for (int i = 1; i <= max; i++) {
                String s = String.valueOf(i);
                if (s.startsWith(pref)) out.add(s);
            }
            for (String sub : List.of("rename", "icon")) {
                if (sub.startsWith(pref)) out.add(sub);
            }
            if (TextUtil.hasPerm(p, "vault.others")) {
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (other.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                        out.add(other.getName());
                    }
                }
            }
        } else if (args.length == 2) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            String first = args[0].toLowerCase(Locale.ROOT);
            int max = (first.equals("rename") || first.equals("icon"))
                    ? vaultManager.resolveMaxVaults(p)
                    : vaultManager.getMaxVaultCap();
            for (int i = 1; i <= max; i++) {
                String s = String.valueOf(i);
                if (s.startsWith(pref)) out.add(s);
            }
        }
        return out;
    }
}
