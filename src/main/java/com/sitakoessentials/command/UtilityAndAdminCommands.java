package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.migration.EssentialsMigrator;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Donor & Admin Utilities:
 * /repair (/fix), /trash (/disposal), portable stations (/craft, /anvil, /loom, /grindstone, /stonecutter,
 * /smithingtable, /cartographytable), /ext, /ptime, /pweather, /clearinventory, /gamemode (/gm, /gmc, /gms, /gma, /gmsp),
 * /day, /night, /time, /weather, /sun, /rain, /thunder, /exp, /enchant, /give, and /sitakoessentials (/se).
 */
public final class UtilityAndAdminCommands implements CommandExecutor, TabCompleter {

    private final SitakoEssentialsPlugin plugin;
    private final Map<UUID, Long> repairCooldowns = new ConcurrentHashMap<>();

    public UtilityAndAdminCommands(SitakoEssentialsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "repair" -> handleRepair(sender, args);
            case "trash" -> handleTrash(sender);
            case "workbench" -> openStation(sender, "workbench", p -> p.openWorkbench(null, true));
            case "anvil" -> openStation(sender, "anvil", p -> p.openAnvil(null, true));
            case "loom" -> openStation(sender, "loom", p -> p.openLoom(null, true));
            case "grindstone" -> openStation(sender, "grindstone", p -> p.openGrindstone(null, true));
            case "stonecutter" -> openStation(sender, "stonecutter", p -> p.openStonecutter(null, true));
            case "smithingtable" -> openStation(sender, "smithingtable", p -> p.openSmithingTable(null, true));
            case "cartographytable" -> openStation(sender, "cartographytable", p -> p.openCartographyTable(null, true));
            case "ext" -> handleExt(sender, args);
            case "ptime" -> handlePTime(sender, args);
            case "pweather" -> handlePWeather(sender, args);
            case "clearinventory" -> handleClear(sender, args);
            case "gamemode" -> handleGameMode(sender, args);
            case "gmc" -> setGmShortcut(sender, GameMode.CREATIVE, args);
            case "gms" -> setGmShortcut(sender, GameMode.SURVIVAL, args);
            case "gma" -> setGmShortcut(sender, GameMode.ADVENTURE, args);
            case "gmsp" -> setGmShortcut(sender, GameMode.SPECTATOR, args);
            case "day" -> setWorldTime(sender, 1000L, "Day");
            case "night" -> setWorldTime(sender, 13000L, "Night");
            case "time" -> handleTime(sender, args);
            case "weather" -> handleWeather(sender, args);
            case "sun" -> setWorldWeather(sender, false, false, "Clear");
            case "rain" -> setWorldWeather(sender, true, false, "Rain");
            case "thunder" -> setWorldWeather(sender, true, true, "Thunder");
            case "exp" -> handleExp(sender, args);
            case "enchant" -> handleEnchant(sender, args);
            case "give" -> handleGive(sender, args);
            case "sitakoessentials" -> handleAdmin(sender, args);
        }
        return true;
    }

    private void handleRepair(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "repair")) { noPerm(p); return; }

        int cdSec = Math.max(0, plugin.getConfig().getInt("repair.cooldown-seconds", 60));
        if (cdSec > 0 && !TextUtil.hasPerm(p, "repair.nocooldown") && !TextUtil.hasPerm(p, "admin")) {
            long now = System.currentTimeMillis();
            Long until = repairCooldowns.get(p.getUniqueId());
            if (until != null && now < until) {
                long rem = (until - now + 999L) / 1000L;
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Repair cooldown: wait <white>" + rem + "s</white>.</red>"));
                return;
            }
        }

        boolean all = args.length >= 1 && args[0].equalsIgnoreCase("all");
        boolean canEnchanted = TextUtil.hasPerm(p, "repair.enchanted")
                || plugin.getConfig().getBoolean("repair.allow-enchanted-default", true);
        int repaired = 0;

        if (all) {
            if (!TextUtil.hasPerm(p, "repair.all")) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You need Legend rank+ for <yellow>/fix all</yellow>.</red>"));
                return;
            }
            for (ItemStack item : p.getInventory().getContents()) {
                if (tryRepair(item, canEnchanted)) repaired++;
            }
            if (TextUtil.hasPerm(p, "repair.armor") || TextUtil.hasPerm(p, "repair.all")) {
                for (ItemStack armor : p.getInventory().getArmorContents()) {
                    if (tryRepair(armor, canEnchanted)) repaired++;
                }
            }
            if (tryRepair(p.getInventory().getItemInOffHand(), canEnchanted)) repaired++;
        } else {
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType().isAir()) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold a repairable item in your hand.</red>"));
                return;
            }
            if (!hand.getEnchantments().isEmpty() && !canEnchanted) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Repairing enchanted items requires a higher rank.</red>"));
                return;
            }
            if (tryRepair(hand, canEnchanted)) repaired = 1;
        }

        if (repaired == 0) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Nothing needed repairing.</yellow>"));
            return;
        }
        if (cdSec > 0) repairCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.3f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Repaired <yellow>" + repaired + "</yellow> item(s)!</green>"));
    }

    private static boolean tryRepair(ItemStack item, boolean allowEnchanted) {
        if (item == null || item.getType().isAir()) return false;
        if (!item.getEnchantments().isEmpty() && !allowEnchanted) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof Damageable dmg && dmg.hasDamage()) {
            dmg.setDamage(0);
            item.setItemMeta(meta);
            return true;
        }
        return false;
    }

    private void handleTrash(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "trash") && !TextUtil.hasPerm(p, "disposal")) { noPerm(p); return; }
        Inventory bin = Bukkit.createInventory(null, 36, TextUtil.gui("<red><bold>🗑 Trash Disposal (Items Deleted On Close)</bold></red>"));
        p.openInventory(bin);
    }

    private void openStation(CommandSender sender, String permNode, java.util.function.Consumer<Player> opener) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, permNode)) { noPerm(p); return; }
        opener.accept(p);
    }

    private void handleExt(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "ext")) { noPerm(sender); return; }
        Player target = (args.length >= 1 && TextUtil.hasPerm(sender, "ext.others"))
                ? Bukkit.getPlayerExact(args[0])
                : (sender instanceof Player p ? p : null);
        if (target == null) return;
        target.setFireTicks(0);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Extinguished!</green>"));
    }

    private void handlePTime(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "ptime")) { noPerm(p); return; }
        if (args.length < 1 || args[0].equalsIgnoreCase("reset")) {
            p.resetPlayerTime();
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Personal time synced back to server time.</green>"));
            return;
        }
        long ticks = switch (args[0].toLowerCase(Locale.ROOT)) {
            case "day", "morning" -> 1000L;
            case "noon" -> 6000L;
            case "sunset" -> 12000L;
            case "night" -> 13000L;
            case "midnight" -> 18000L;
            default -> {
                try { yield Long.parseLong(args[0]); } catch (NumberFormatException e) { yield -1L; }
            }
        };
        if (ticks < 0L) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /ptime <day|noon|night|midnight|ticks|reset></yellow>"));
            return;
        }
        p.setPlayerTime(ticks, false);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Personal time set to <yellow>" + args[0] + "</yellow>.</green>"));
    }

    private void handlePWeather(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "pweather")) { noPerm(p); return; }
        if (args.length < 1 || args[0].equalsIgnoreCase("reset")) {
            p.resetPlayerWeather();
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Personal weather synced back to server weather.</green>"));
            return;
        }
        String a = args[0].toLowerCase(Locale.ROOT);
        if (a.equals("sun") || a.equals("clear")) {
            p.setPlayerWeather(WeatherType.CLEAR);
        } else if (a.equals("rain") || a.equals("storm")) {
            p.setPlayerWeather(WeatherType.DOWNFALL);
        } else {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /pweather <sun|storm|reset></yellow>"));
            return;
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Personal weather set to <yellow>" + a + "</yellow>.</green>"));
    }

    private void handleClear(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "clearinventory.others")) { noPerm(sender); return; }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            if (sender instanceof Player actor && !actor.equals(target)
                    && plugin.getPlayerDataManager().isBlockedByStaffShield(actor, "/clear " + target.getName())) {
                return;
            }
        } else if (sender instanceof Player p) {
            if (!TextUtil.hasPerm(p, "clearinventory")) { noPerm(p); return; }
            target = p;
        } else {
            return;
        }
        target.getInventory().clear();
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Your inventory was cleared.</yellow>"));
        if (!target.equals(sender)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Cleared inventory of <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
        }
    }

    private void handleGameMode(CommandSender sender, String[] args) {
        boolean canAnyMode = canUseGameMode(sender, "survival")
                || canUseGameMode(sender, "creative")
                || canUseGameMode(sender, "adventure")
                || canUseGameMode(sender, "spectator");
        if (!canAnyMode) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /gm <s|c|a|sp> [player]</yellow>"));
            return;
        }
        GameMode gm = switch (args[0].toLowerCase(Locale.ROOT)) {
            case "0", "s", "survival" -> GameMode.SURVIVAL;
            case "1", "c", "creative" -> GameMode.CREATIVE;
            case "2", "a", "adventure" -> GameMode.ADVENTURE;
            case "3", "sp", "spectator" -> GameMode.SPECTATOR;
            default -> null;
        };
        if (gm == null) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid gamemode.</red>"));
            return;
        }
        String[] rem = args.length >= 2 ? new String[]{args[1]} : new String[0];
        setGmShortcut(sender, gm, rem);
    }

    private void setGmShortcut(CommandSender sender, GameMode gm, String[] args) {
        if (!canUseGameMode(sender, gm.name().toLowerCase(Locale.ROOT))) {
            noPerm(sender);
            return;
        }
        Player target;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "gamemode.others")) { noPerm(sender); return; }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
            if (sender instanceof Player actor && !actor.equals(target)
                    && plugin.getPlayerDataManager().isBlockedByStaffShield(actor, "/gm " + gm.name() + " " + target.getName())) {
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            return;
        }
        target.setGameMode(gm);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ GameMode changed to <yellow>" + gm.name() + "</yellow>.</green>"));
        if (!target.equals(sender)) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set <white>" + TextUtil.escape(target.getName())
                    + "</white>'s GameMode to <yellow>" + gm.name() + "</yellow>.</green>"));
        }
    }

    private void handleTime(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "time") && !TextUtil.hasPerm(sender, "time.set")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /time <day|noon|night|midnight|ticks></yellow>"));
            return;
        }
        long ticks = switch (args[0].toLowerCase(Locale.ROOT)) {
            case "day" -> 1000L;
            case "noon" -> 6000L;
            case "night" -> 13000L;
            case "midnight" -> 18000L;
            default -> {
                try { yield Long.parseLong(args[0]); } catch (NumberFormatException e) { yield -1L; }
            }
        };
        if (ticks < 0L) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid time.</red>"));
            return;
        }
        setWorldTime(sender, ticks, args[0]);
    }

    private void setWorldTime(CommandSender sender, long ticks, String label) {
        if (!TextUtil.hasPerm(sender, "time") && !TextUtil.hasPerm(sender, "day") && !TextUtil.hasPerm(sender, "night")) {
            noPerm(sender);
            return;
        }
        World w = (sender instanceof Player p) ? p.getWorld() : Bukkit.getWorlds().get(0);
        w.setTime(ticks);
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set time in <white>" + w.getName() + "</white> to <yellow>" + label + "</yellow>.</green>"));
    }

    private void handleWeather(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "weather")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /weather <sun|rain|thunder></yellow>"));
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "sun", "clear" -> setWorldWeather(sender, false, false, "Clear");
            case "rain", "storm" -> setWorldWeather(sender, true, false, "Rain");
            case "thunder" -> setWorldWeather(sender, true, true, "Thunder");
            default -> sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /weather <sun|rain|thunder></yellow>"));
        }
    }

    private void setWorldWeather(CommandSender sender, boolean storm, boolean thunder, String label) {
        if (!TextUtil.hasPerm(sender, "weather") && !TextUtil.hasPerm(sender, "thunder")) { noPerm(sender); return; }
        World w = (sender instanceof Player p) ? p.getWorld() : Bukkit.getWorlds().get(0);
        w.setStorm(storm);
        w.setThundering(thunder);
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Set weather in <white>" + w.getName() + "</white> to <yellow>" + label + "</yellow>.</green>"));
    }

    private void handleExp(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "exp")) { noPerm(sender); return; }
        if (args.length == 0 && sender instanceof Player p) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>Your Level: <green>" + p.getLevel() + "</green> (Total XP: <yellow>" + p.getTotalExperience() + "</yellow>)</gold>"));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /exp <give|set|take> <player> <levels></yellow>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
            return;
        }
        int val;
        try {
            val = Integer.parseInt(args[2].replace("L", "").replace("l", ""));
        } catch (NumberFormatException e) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid number.</red>"));
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give", "add" -> target.giveExpLevels(val);
            case "set" -> target.setLevel(Math.max(0, val));
            case "take" -> target.setLevel(Math.max(0, target.getLevel() - val));
        }
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Updated XP level of <white>" + TextUtil.escape(target.getName())
                + "</white> to <yellow>" + target.getLevel() + "</yellow>.</green>"));
    }

    private void handleEnchant(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "enchant")) { noPerm(p); return; }
        if (args.length < 2) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /enchant <enchantment> <level></yellow>"));
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold an item to enchant.</red>"));
            return;
        }
        Enchantment ench = Enchantment.getByKey(NamespacedKey.minecraft(args[0].toLowerCase(Locale.ROOT)));
        if (ench == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Unknown enchantment: <white>" + TextUtil.escape(args[0]) + "</white></red>"));
            return;
        }
        int lvl;
        try { lvl = Integer.parseInt(args[1]); } catch (NumberFormatException e) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid level.</red>"));
            return;
        }
        if (lvl <= 0) hand.removeEnchantment(ench);
        else hand.addUnsafeEnchantment(ench, lvl);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Applied <yellow>" + ench.getKey().getKey() + " " + lvl + "</yellow>.</green>"));
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "give") && !TextUtil.hasPerm(sender, "item")) { noPerm(sender); return; }
        if (args.length < 1) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /give <player> <material> [amount]</yellow>"));
            return;
        }
        Player target;
        String matArg;
        int amount = 1;
        if (args.length == 1 && sender instanceof Player p) {
            target = p;
            matArg = args[0];
        } else {
            Player maybe = Bukkit.getPlayerExact(args[0]);
            if (maybe != null) {
                target = maybe;
                matArg = args[1];
                if (args.length >= 3) {
                    try { amount = Math.max(1, Math.min(2304, Integer.parseInt(args[2]))); } catch (NumberFormatException ignored) {}
                }
            } else if (sender instanceof Player p) {
                target = p;
                matArg = args[0];
                try { amount = Math.max(1, Math.min(2304, Integer.parseInt(args[1]))); } catch (NumberFormatException ignored) {}
            } else {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player not found.</red>"));
                return;
            }
        }
        Material mat = Material.matchMaterial(matArg);
        if (mat == null || mat.isAir() || !mat.isItem()) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Unknown item: <white>" + TextUtil.escape(matArg) + "</white></red>"));
            return;
        }
        target.getInventory().addItem(new ItemStack(mat, amount));
        sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Gave <yellow>" + amount + "x " + mat.name()
                + "</yellow> to <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
    }

    private void handleAdmin(CommandSender sender, String[] args) {
        if (!TextUtil.hasPerm(sender, "admin")) { noPerm(sender); return; }
        if (args.length == 0 || args[0].equalsIgnoreCase("info")) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold><bold>SitakoEssentials v1.0.0</bold></gold>"));
            sender.sendMessage(TextUtil.mm("<gray> • Registered Players: </gray><yellow>" + plugin.getDatabase().getPlayerCount() + "</yellow>"));
            sender.sendMessage(TextUtil.mm("<gray> • Warps: </gray><yellow>" + plugin.getDatabase().listWarps().size() + "</yellow>"));
            sender.sendMessage(TextUtil.mm("<gray> • Active Player Vaults: </gray><yellow>" + plugin.getDatabase().countTotalVaults() + "</yellow>"));
            sender.sendMessage(TextUtil.mm("<gray> • Server Economy Total: </gray><green>" + plugin.getEconomyManager().format(plugin.getEconomyManager().getServerTotalMoney()) + "</green>"));
            return;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            plugin.reloadConfig();
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ SitakoEssentials config reloaded!</green>"));
        } else if (args[0].equalsIgnoreCase("migrate")) {
            File essDir = new File(plugin.getDataFolder(), plugin.getConfig().getString("migration.essentials-folder", "../Essentials"));
            var res = EssentialsMigrator.migrate(essDir, plugin.getDatabase(), plugin.getLogger(), true);
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Migrated <yellow>" + res.players() + "</yellow> players, <yellow>"
                    + res.homes() + "</yellow> homes, <yellow>" + res.warps() + "</yellow> warps, <yellow>" + res.worthItems() + "</yellow> worth items from Essentials!</green>"));
        }
    }

    private void noPerm(CommandSender s) {
        s.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission for that.</red>"));
    }

    private boolean canUseGameMode(CommandSender sender, String modeLower) {
        return sender.isOp()
                || sender.hasPermission("minecraft.command.gamemode")
                || TextUtil.hasPerm(sender, "gamemode")
                || TextUtil.hasPerm(sender, "gamemode.*")
                || TextUtil.hasPerm(sender, "gamemode." + modeLower);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        String al = alias == null ? cmd : alias.toLowerCase(Locale.ROOT);

        if (args.length == 1) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            switch (cmd) {
                case "repair" -> {
                    if (TextUtil.hasPerm(sender, "repair") && "hand".startsWith(pref)) out.add("hand");
                    if (TextUtil.hasPerm(sender, "repair.all") && "all".startsWith(pref)) out.add("all");
                }
                case "gamemode" -> {
                    for (String s : List.of("survival", "creative", "adventure", "spectator")) {
                        if (s.startsWith(pref) && canUseGameMode(sender, s)) {
                            out.add(s);
                        }
                    }
                }
                case "gmc" -> {
                    if (canUseGameMode(sender, "creative") && TextUtil.hasPerm(sender, "gamemode.others")) addVisiblePlayers(out, sender, pref);
                }
                case "gms" -> {
                    if (canUseGameMode(sender, "survival") && TextUtil.hasPerm(sender, "gamemode.others")) addVisiblePlayers(out, sender, pref);
                }
                case "gma" -> {
                    if (canUseGameMode(sender, "adventure") && TextUtil.hasPerm(sender, "gamemode.others")) addVisiblePlayers(out, sender, pref);
                }
                case "gmsp" -> {
                    if (canUseGameMode(sender, "spectator") && TextUtil.hasPerm(sender, "gamemode.others")) addVisiblePlayers(out, sender, pref);
                }
                case "ptime" -> {
                    if (TextUtil.hasPerm(sender, "ptime")) {
                        for (String s : List.of("day", "noon", "sunset", "night", "midnight", "reset")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "time" -> {
                    if (TextUtil.hasPerm(sender, "time") || TextUtil.hasPerm(sender, "time.set")) {
                        for (String s : List.of("day", "noon", "night", "midnight")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "pweather" -> {
                    if (TextUtil.hasPerm(sender, "pweather")) {
                        for (String s : List.of("sun", "storm", "reset")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "weather" -> {
                    if (TextUtil.hasPerm(sender, "weather")) {
                        for (String s : List.of("sun", "rain", "thunder")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "ext" -> {
                    if (TextUtil.hasPerm(sender, "ext.others")) addVisiblePlayers(out, sender, pref);
                }
                case "clearinventory" -> {
                    if (TextUtil.hasPerm(sender, "clearinventory.others")) addVisiblePlayers(out, sender, pref);
                }
                case "exp" -> {
                    if (TextUtil.hasPerm(sender, "exp")) {
                        for (String s : List.of("give", "set", "take")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                case "enchant" -> {
                    if (TextUtil.hasPerm(sender, "enchant")) {
                        for (Enchantment e : Enchantment.values()) {
                            String key = e.getKey().getKey().toLowerCase(Locale.ROOT);
                            if (key.startsWith(pref)) out.add(key);
                        }
                    }
                }
                case "give" -> {
                    if (TextUtil.hasPerm(sender, "give") || TextUtil.hasPerm(sender, "item")) {
                        if (al.equals("i") || al.equals("item")) {
                            addItemMaterials(out, pref, 40);
                        } else {
                            addVisiblePlayers(out, sender, pref);
                        }
                    }
                }
                case "sitakoessentials" -> {
                    if (TextUtil.hasPerm(sender, "admin")) {
                        for (String s : List.of("info", "reload", "migrate")) {
                            if (s.startsWith(pref)) out.add(s);
                        }
                    }
                }
                default -> {
                    // No-argument utility commands (trash, craft, anvil, day, night, sun, rain, thunder, etc.) -> empty!
                }
            }
        } else if (args.length == 2) {
            String pref = args[1].toLowerCase(Locale.ROOT);
            if (cmd.equals("gamemode") && TextUtil.hasPerm(sender, "gamemode.others")) {
                addVisiblePlayers(out, sender, pref);
            } else if (cmd.equals("exp") && TextUtil.hasPerm(sender, "exp")) {
                addVisiblePlayers(out, sender, pref);
            } else if (cmd.equals("enchant") && TextUtil.hasPerm(sender, "enchant")) {
                Enchantment ench = Enchantment.getByKey(NamespacedKey.minecraft(args[0].toLowerCase(Locale.ROOT)));
                int max = ench != null ? Math.max(5, ench.getMaxLevel()) : 5;
                for (int i = 1; i <= max; i++) {
                    String lvl = String.valueOf(i);
                    if (lvl.startsWith(pref)) out.add(lvl);
                }
                if ("0".startsWith(pref)) out.add("0");
            } else if (cmd.equals("give") && (TextUtil.hasPerm(sender, "give") || TextUtil.hasPerm(sender, "item"))) {
                if (al.equals("i") || al.equals("item")) {
                    for (String s : List.of("1", "16", "32", "64")) if (s.startsWith(pref)) out.add(s);
                } else {
                    addItemMaterials(out, pref, 40);
                }
            }
        } else if (args.length == 3) {
            String pref = args[2].toLowerCase(Locale.ROOT);
            if (cmd.equals("exp") && TextUtil.hasPerm(sender, "exp")) {
                for (String s : List.of("1", "5", "10", "30", "50", "100")) if (s.startsWith(pref)) out.add(s);
            } else if (cmd.equals("give") && !al.equals("i") && !al.equals("item")
                    && (TextUtil.hasPerm(sender, "give") || TextUtil.hasPerm(sender, "item"))) {
                for (String s : List.of("1", "16", "32", "64")) if (s.startsWith(pref)) out.add(s);
            }
        }
        return out;
    }

    private static void addVisiblePlayers(List<String> out, CommandSender sender, String pref) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                out.add(p.getName());
            }
        }
    }

    private static void addItemMaterials(List<String> out, String pref, int limit) {
        int count = 0;
        for (Material m : Material.values()) {
            if (m.isAir() || !m.isItem()) continue;
            String name = m.name().toLowerCase(Locale.ROOT);
            if (name.startsWith(pref)) {
                out.add(name);
                if (++count >= limit) break;
            }
        }
    }
}
