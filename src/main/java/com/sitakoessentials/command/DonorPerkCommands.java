package com.sitakoessentials.command;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rank & Staff Perk Commands for SitakoEssentials (Paper 1.20.1):
 * - /heal [player]            (Elite+, combat-safe, clears fire & debuffs, cooldown)
 * - /feed (/eat) [player]     (Hero+, restores full hunger & saturation, cooldown)
 * - /ec (/enderchest) [p]     (Hero+, staff inspection with read-only / modify split)
 * - /hat                      (Gang+, safe helmet swap with Curse of Binding check)
 * - /condense (/compact)      (Hero+, Slimefun-safe 9x/4x resource block compaction)
 * - /near [radius]            (Elite+, vanish-aware nearby players with distance & compass)
 * - /nightvision (/nv)        (Legend+, clean particle-free infinite night vision toggle)
 * - /smelt [hand|all]         (Supreme+ hand / God+ all, Slimefun-safe FurnaceRecipe smelting)
 * - /rest (/insomnia)         (Gang+, resets phantom rest timer)
 * - /head (/skull) [player]   (God+, player head generator with cooldown)
 * - /invsee <player>          (Helper+ read-only / H-Admin+ edit, Staff Shield aware)
 */
public final class DonorPerkCommands implements CommandExecutor, TabCompleter, Listener {

    public record CondenseRule(Material output, int requiredCount) {}

    private static final Map<Material, CondenseRule> CONDENSE_RULES = new EnumMap<>(Material.class);
    private static final Set<PotionEffectType> NEGATIVE_EFFECTS = Set.of(
            PotionEffectType.POISON,
            PotionEffectType.WITHER,
            PotionEffectType.HUNGER,
            PotionEffectType.BLINDNESS,
            PotionEffectType.DARKNESS,
            PotionEffectType.CONFUSION,
            PotionEffectType.SLOW,
            PotionEffectType.SLOW_DIGGING,
            PotionEffectType.WEAKNESS,
            PotionEffectType.LEVITATION,
            PotionEffectType.UNLUCK
    );

    static {
        // 9 -> 1 standard compactable resources
        CONDENSE_RULES.put(Material.COAL, new CondenseRule(Material.COAL_BLOCK, 9));
        CONDENSE_RULES.put(Material.RAW_IRON, new CondenseRule(Material.RAW_IRON_BLOCK, 9));
        CONDENSE_RULES.put(Material.RAW_GOLD, new CondenseRule(Material.RAW_GOLD_BLOCK, 9));
        CONDENSE_RULES.put(Material.RAW_COPPER, new CondenseRule(Material.RAW_COPPER_BLOCK, 9));
        CONDENSE_RULES.put(Material.IRON_NUGGET, new CondenseRule(Material.IRON_INGOT, 9));
        CONDENSE_RULES.put(Material.GOLD_NUGGET, new CondenseRule(Material.GOLD_INGOT, 9));
        CONDENSE_RULES.put(Material.IRON_INGOT, new CondenseRule(Material.IRON_BLOCK, 9));
        CONDENSE_RULES.put(Material.GOLD_INGOT, new CondenseRule(Material.GOLD_BLOCK, 9));
        CONDENSE_RULES.put(Material.COPPER_INGOT, new CondenseRule(Material.COPPER_BLOCK, 9));
        CONDENSE_RULES.put(Material.DIAMOND, new CondenseRule(Material.DIAMOND_BLOCK, 9));
        CONDENSE_RULES.put(Material.EMERALD, new CondenseRule(Material.EMERALD_BLOCK, 9));
        CONDENSE_RULES.put(Material.LAPIS_LAZULI, new CondenseRule(Material.LAPIS_BLOCK, 9));
        CONDENSE_RULES.put(Material.REDSTONE, new CondenseRule(Material.REDSTONE_BLOCK, 9));
        CONDENSE_RULES.put(Material.NETHERITE_INGOT, new CondenseRule(Material.NETHERITE_BLOCK, 9));
        CONDENSE_RULES.put(Material.WHEAT, new CondenseRule(Material.HAY_BLOCK, 9));
        CONDENSE_RULES.put(Material.SLIME_BALL, new CondenseRule(Material.SLIME_BLOCK, 9));
        CONDENSE_RULES.put(Material.DRIED_KELP, new CondenseRule(Material.DRIED_KELP_BLOCK, 9));
        CONDENSE_RULES.put(Material.BONE_MEAL, new CondenseRule(Material.BONE_BLOCK, 9));
        CONDENSE_RULES.put(Material.MELON_SLICE, new CondenseRule(Material.MELON, 9));
        // 4 -> 1 standard compactable resources
        CONDENSE_RULES.put(Material.QUARTZ, new CondenseRule(Material.QUARTZ_BLOCK, 4));
        CONDENSE_RULES.put(Material.GLOWSTONE_DUST, new CondenseRule(Material.GLOWSTONE, 4));
        CONDENSE_RULES.put(Material.SNOWBALL, new CondenseRule(Material.SNOW_BLOCK, 4));
        CONDENSE_RULES.put(Material.CLAY_BALL, new CondenseRule(Material.CLAY, 4));
        CONDENSE_RULES.put(Material.BRICK, new CondenseRule(Material.BRICKS, 4));
        CONDENSE_RULES.put(Material.NETHER_BRICK, new CondenseRule(Material.NETHER_BRICKS, 4));
        CONDENSE_RULES.put(Material.AMETHYST_SHARD, new CondenseRule(Material.AMETHYST_BLOCK, 4));
        CONDENSE_RULES.put(Material.HONEYCOMB, new CondenseRule(Material.HONEYCOMB_BLOCK, 4));
    }

    private final SitakoEssentialsPlugin plugin;
    private final Map<UUID, Long> healCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> feedCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> smeltCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> skullCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Inventory> readOnlyInspections = new ConcurrentHashMap<>();
    private Map<Material, Material> smeltCache;

    public DonorPerkCommands(SitakoEssentialsPlugin plugin) {
        this.plugin = plugin;
    }

    public static Map<Material, CondenseRule> getCondenseRules() {
        return CONDENSE_RULES;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "heal" -> handleHeal(sender, args);
            case "feed" -> handleFeed(sender, args);
            case "enderchest" -> handleEnderChest(sender, args);
            case "hat" -> handleHat(sender);
            case "condense" -> handleCondense(sender, args);
            case "near" -> handleNear(sender, args);
            case "nightvision" -> handleNightVision(sender);
            case "smelt" -> handleSmelt(sender, args);
            case "rest" -> handleRest(sender);
            case "head" -> handleHead(sender, args);
            case "invsee" -> handleInvsee(sender, args);
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // /heal [player]
    // -------------------------------------------------------------------------

    private void handleHeal(CommandSender sender, String[] args) {
        Player target;
        boolean self;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "heal.others")) { noPerm(sender); return; }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[0]) + "</white> is not online.</red>"));
                return;
            }
            self = sender instanceof Player p && p.equals(target);
        } else if (sender instanceof Player p) {
            if (!TextUtil.hasPerm(p, "heal")) { noPerm(p); return; }
            target = p;
            self = true;
        } else {
            sender.sendMessage("Usage: /heal <player>");
            return;
        }

        if (self && sender instanceof Player p) {
            if (plugin.getConfig().getBoolean("heal.block-in-combat", true)
                    && !TextUtil.hasPerm(p, "heal.combat.bypass")
                    && !TextUtil.hasPerm(p, "admin")) {
                long combatRem = plugin.getPlayerDataManager().getCombatFlightLockRemainingSec(p.getUniqueId());
                if (combatRem > 0L) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>⚔ You cannot use <yellow>/heal</yellow> during PvP combat (<white>" + combatRem + "s</white> left)!</red>"));
                    return;
                }
            }
            int cdSec = Math.max(0, plugin.getConfig().getInt("heal.cooldown-seconds", 60));
            if (cdSec > 0 && !TextUtil.hasPerm(p, "heal.nocooldown") && !TextUtil.hasPerm(p, "admin")) {
                long rem = getCooldownRemainingSec(healCooldowns, p.getUniqueId());
                if (rem > 0L) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Heal cooldown: wait <white>" + rem + "s</white>.</red>"));
                    return;
                }
                healCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
            }
        }

        AttributeInstance maxHpAttr = target.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 20.0;
        target.setHealth(maxHp);
        target.setFoodLevel(20);
        target.setSaturation(20f);
        target.setExhaustion(0f);
        target.setFireTicks(0);
        for (PotionEffect effect : new ArrayList<>(target.getActivePotionEffects())) {
            if (NEGATIVE_EFFECTS.contains(effect.getType())) {
                target.removePotionEffect(effect.getType());
            }
        }

        target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0, 1.3, 0), 8, 0.4, 0.3, 0.4, 0.05);
        target.playSound(target.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.55f, 1.6f);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>❤ You have been fully healed and cleansed!</green>"));
        if (!self) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Healed <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
        }
    }

    // -------------------------------------------------------------------------
    // /feed (/eat) [player]
    // -------------------------------------------------------------------------

    private void handleFeed(CommandSender sender, String[] args) {
        Player target;
        boolean self;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(sender, "feed.others")) { noPerm(sender); return; }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[0]) + "</white> is not online.</red>"));
                return;
            }
            self = sender instanceof Player p && p.equals(target);
        } else if (sender instanceof Player p) {
            if (!TextUtil.hasPerm(p, "feed")) { noPerm(p); return; }
            target = p;
            self = true;
        } else {
            sender.sendMessage("Usage: /feed <player>");
            return;
        }

        if (self && sender instanceof Player p) {
            int cdSec = Math.max(0, plugin.getConfig().getInt("feed.cooldown-seconds", 30));
            if (cdSec > 0 && !TextUtil.hasPerm(p, "feed.nocooldown") && !TextUtil.hasPerm(p, "admin")) {
                long rem = getCooldownRemainingSec(feedCooldowns, p.getUniqueId());
                if (rem > 0L) {
                    p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Feed cooldown: wait <white>" + rem + "s</white>.</red>"));
                    return;
                }
                feedCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
            }
        }

        target.setFoodLevel(20);
        target.setSaturation(20f);
        target.setExhaustion(0f);
        target.removePotionEffect(PotionEffectType.HUNGER);
        target.playSound(target.getLocation(), Sound.ENTITY_GENERIC_EAT, 0.7f, 1.15f);
        target.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>🍗 Your hunger has been fully restored!</green>"));
        if (!self) {
            sender.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Fed <white>" + TextUtil.escape(target.getName()) + "</white>.</green>"));
        }
    }

    // -------------------------------------------------------------------------
    // /ec (/enderchest) [player]
    // -------------------------------------------------------------------------

    private void handleEnderChest(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (args.length >= 1) {
            if (!TextUtil.hasPerm(p, "enderchest.others")) { noPerm(p); return; }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[0]) + "</white> must be online.</red>"));
                return;
            }
            if (!p.equals(target) && plugin.getPlayerDataManager().isBlockedByStaffShield(p, "/ec " + target.getName())) {
                return;
            }
            Inventory ec = target.getEnderChest();
            boolean canModify = p.equals(target) || TextUtil.hasPerm(p, "enderchest.modify");
            if (!canModify) {
                readOnlyInspections.put(p.getUniqueId(), ec);
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Inspecting <white>" + TextUtil.escape(target.getName()) + "</white>'s Ender Chest <dark_gray>(Read-Only)</dark_gray>.</yellow>"));
            }
            p.openInventory(ec);
            p.playSound(p.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.65f, 1.1f);
            return;
        }
        if (!TextUtil.hasPerm(p, "enderchest")) { noPerm(p); return; }
        p.openInventory(p.getEnderChest());
        p.playSound(p.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.65f, 1.1f);
    }

    // -------------------------------------------------------------------------
    // /hat
    // -------------------------------------------------------------------------

    private void handleHat(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "hat")) { noPerm(p); return; }

        PlayerInventory inv = p.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        if (hand.getType().isAir()) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold an item in your hand to wear as a hat!</red>"));
            return;
        }

        ItemStack currentHelmet = inv.getHelmet();
        if (currentHelmet != null && !currentHelmet.getType().isAir()
                && currentHelmet.containsEnchantment(Enchantment.BINDING_CURSE)
                && !TextUtil.hasPerm(p, "admin")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Your current helmet has Curse of Binding and cannot be swapped!</red>"));
            return;
        }

        ItemStack hatItem = hand.clone();
        hatItem.setAmount(1);
        if (hand.getAmount() > 1) {
            hand.setAmount(hand.getAmount() - 1);
            inv.setHelmet(hatItem);
            if (currentHelmet != null && !currentHelmet.getType().isAir()) {
                Map<Integer, ItemStack> overflow = inv.addItem(currentHelmet);
                for (ItemStack drop : overflow.values()) {
                    p.getWorld().dropItemNaturally(p.getLocation(), drop);
                }
            }
        } else {
            inv.setItemInMainHand(currentHelmet != null ? currentHelmet : new ItemStack(Material.AIR));
            inv.setHelmet(hatItem);
        }

        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 1.2f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>🎩 Enjoy your new hat!</green>"));
    }

    // -------------------------------------------------------------------------
    // /condense (/compact) [hand|all]
    // -------------------------------------------------------------------------

    private void handleCondense(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "condense")) { noPerm(p); return; }

        boolean handOnly = args.length >= 1 && args[0].equalsIgnoreCase("hand");
        Material onlyMat = null;
        if (handOnly) {
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType().isAir() || hasCustomMeta(hand) || !CONDENSE_RULES.containsKey(hand.getType())) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ The item in your hand cannot be condensed.</red>"));
                return;
            }
            onlyMat = hand.getType();
        }

        int totalBlocksCreated = 0;
        int totalItemsConsumed = 0;

        // Run up to 2 passes so nuggets -> ingots -> blocks chains cleanly!
        int passes = handOnly ? 1 : 2;
        for (int pass = 0; pass < passes; pass++) {
            Map<Material, Integer> counts = new EnumMap<>(Material.class);
            ItemStack[] storage = p.getInventory().getStorageContents();
            for (ItemStack item : storage) {
                if (item == null || item.getType().isAir() || hasCustomMeta(item)) continue;
                Material m = item.getType();
                if (onlyMat != null && m != onlyMat) continue;
                if (CONDENSE_RULES.containsKey(m)) {
                    counts.merge(m, item.getAmount(), Integer::sum);
                }
            }

            boolean didWork = false;
            for (var entry : counts.entrySet()) {
                Material source = entry.getKey();
                CondenseRule rule = CONDENSE_RULES.get(source);
                int total = entry.getValue();
                int blocks = total / rule.requiredCount();
                if (blocks <= 0) continue;

                int toRemove = blocks * rule.requiredCount();
                removePlainMaterial(p.getInventory(), source, toRemove);

                int remainingOut = blocks;
                int maxStack = rule.output().getMaxStackSize();
                while (remainingOut > 0) {
                    int give = Math.min(maxStack, remainingOut);
                    Map<Integer, ItemStack> overflow = p.getInventory().addItem(new ItemStack(rule.output(), give));
                    for (ItemStack drop : overflow.values()) {
                        p.getWorld().dropItemNaturally(p.getLocation(), drop);
                    }
                    remainingOut -= give;
                }

                totalBlocksCreated += blocks;
                totalItemsConsumed += toRemove;
                didWork = true;
            }
            if (!didWork) break;
        }

        if (totalBlocksCreated == 0) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Nothing in your inventory could be condensed.</yellow>"));
            return;
        }
        p.playSound(p.getLocation(), Sound.BLOCK_PISTON_CONTRACT, 0.7f, 1.35f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Condensed <yellow>" + totalItemsConsumed
                + "</yellow> items into <yellow>" + totalBlocksCreated + "</yellow> compact block(s)!</green>"));
    }

    // -------------------------------------------------------------------------
    // /near [radius]
    // -------------------------------------------------------------------------

    private void handleNear(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "near")) { noPerm(p); return; }

        int maxRad = Math.max(50, plugin.getConfig().getInt("near.max-radius", 500));
        int radius = Math.min(maxRad, plugin.getConfig().getInt("near.default-radius", 200));
        if (args.length >= 1) {
            try {
                radius = Math.max(10, Math.min(maxRad, Integer.parseInt(args[0])));
            } catch (NumberFormatException ignored) {}
        }

        Location origin = p.getLocation();
        double radSq = (double) radius * radius;
        record NearEntry(String name, int dist, String dir) {}
        List<NearEntry> found = new ArrayList<>();

        for (Player other : p.getWorld().getPlayers()) {
            if (other.equals(p)) continue;
            if (TextUtil.isVanished(other, p)) continue;
            double dSq = other.getLocation().distanceSquared(origin);
            if (dSq <= radSq) {
                int dist = (int) Math.round(Math.sqrt(dSq));
                String dir = compassDirection(origin, other.getLocation());
                found.add(new NearEntry(other.getName(), dist, dir));
            }
        }
        found.sort(Comparator.comparingInt(NearEntry::dist));

        if (found.isEmpty()) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gray>No players nearby within <yellow>" + radius + "m</yellow>.</gray>"));
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < found.size(); i++) {
            NearEntry e = found.get(i);
            if (i > 0) sb.append("<dark_gray>, </dark_gray>");
            sb.append("<white>").append(TextUtil.escape(e.name())).append("</white> <dark_gray>(</dark_gray><yellow>")
                    .append(e.dist()).append("m ").append(e.dir()).append("</yellow><dark_gray>)</dark_gray>");
        }
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<gold>Players within <yellow>" + radius + "m</yellow> (" + found.size() + "): </gold>" + sb));
    }

    // -------------------------------------------------------------------------
    // /nightvision (/nv, /vision)
    // -------------------------------------------------------------------------

    private void handleNightVision(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "nightvision")) { noPerm(p); return; }

        if (p.hasPotionEffect(PotionEffectType.NIGHT_VISION)) {
            p.removePotionEffect(PotionEffectType.NIGHT_VISION);
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.5f, 1.3f);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Night Vision <red>disabled</red>.</yellow>"));
        } else {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, PotionEffect.INFINITE_DURATION, 0, true, false, false));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.4f);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✦ Night Vision <bold>enabled</bold>!</green>"));
        }
    }

    // -------------------------------------------------------------------------
    // /smelt [hand|all]
    // -------------------------------------------------------------------------

    private void handleSmelt(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "smelt")) { noPerm(p); return; }

        boolean all = args.length >= 1 && args[0].equalsIgnoreCase("all");
        if (all && !TextUtil.hasPerm(p, "smelt.all")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You need God rank+ for <yellow>/smelt all</yellow>.</red>"));
            return;
        }

        int cdSec = Math.max(0, plugin.getConfig().getInt("smelt.cooldown-seconds", 30));
        if (cdSec > 0 && !TextUtil.hasPerm(p, "smelt.nocooldown") && !TextUtil.hasPerm(p, "admin")) {
            long rem = getCooldownRemainingSec(smeltCooldowns, p.getUniqueId());
            if (rem > 0L) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Smelt cooldown: wait <white>" + rem + "s</white>.</red>"));
                return;
            }
        }

        Map<Material, Material> recipes = getSmeltRecipes();
        int smeltedItems = 0;

        if (all) {
            ItemStack[] storage = p.getInventory().getStorageContents();
            for (int i = 0; i < storage.length; i++) {
                ItemStack item = storage[i];
                if (item == null || item.getType().isAir() || hasCustomMeta(item)) continue;
                Material out = recipes.get(item.getType());
                if (out != null && out.isItem()) {
                    smeltedItems += item.getAmount();
                    storage[i] = new ItemStack(out, item.getAmount());
                }
            }
            p.getInventory().setStorageContents(storage);
        } else {
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType().isAir() || hasCustomMeta(hand)) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Hold a smeltable vanilla item in your hand.</red>"));
                return;
            }
            Material out = recipes.get(hand.getType());
            if (out == null || !out.isItem()) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ That item cannot be smelted.</red>"));
                return;
            }
            smeltedItems = hand.getAmount();
            p.getInventory().setItemInMainHand(new ItemStack(out, hand.getAmount()));
        }

        if (smeltedItems == 0) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>No smeltable items found.</yellow>"));
            return;
        }
        if (cdSec > 0) smeltCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
        p.getWorld().spawnParticle(Particle.FLAME, p.getLocation().add(0, 1.0, 0), 10, 0.3, 0.25, 0.3, 0.02);
        p.playSound(p.getLocation(), Sound.BLOCK_FURNACE_FIRE_CRACKLE, 0.8f, 1.2f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>🔥 Instantly smelted <yellow>" + smeltedItems + "</yellow> item(s)!</green>"));
    }

    // -------------------------------------------------------------------------
    // /rest (/insomnia)
    // -------------------------------------------------------------------------

    private void handleRest(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "rest")) { noPerm(p); return; }
        p.setStatistic(Statistic.TIME_SINCE_REST, 0);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.25f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>🌙 Rest timer reset! Phantoms won't bother you.</green>"));
    }

    // -------------------------------------------------------------------------
    // /head (/skull) [player]
    // -------------------------------------------------------------------------

    private void handleHead(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "skull") && !TextUtil.hasPerm(p, "head")) { noPerm(p); return; }

        int cdSec = Math.max(0, plugin.getConfig().getInt("skull.cooldown-seconds", 300));
        if (cdSec > 0 && !TextUtil.hasPerm(p, "skull.nocooldown") && !TextUtil.hasPerm(p, "admin")) {
            long rem = getCooldownRemainingSec(skullCooldowns, p.getUniqueId());
            if (rem > 0L) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Head cooldown: wait <white>" + rem + "s</white>.</red>"));
                return;
            }
            skullCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + (cdSec * 1000L));
        }

        String targetName = args.length >= 1 ? args[0] : p.getName();
        if (!targetName.matches("[A-Za-z0-9_]{1,16}")) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Invalid Minecraft username.</red>"));
            return;
        }
        OfflinePlayer owner = Bukkit.getOfflinePlayer(targetName);
        ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
        if (skull.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(owner);
            sm.displayName(TextUtil.gui("<yellow>" + TextUtil.escape(targetName) + "'s Head</yellow>"));
            skull.setItemMeta(sm);
        }
        Map<Integer, ItemStack> overflow = p.getInventory().addItem(skull);
        for (ItemStack drop : overflow.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), drop);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.2f);
        p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Received <yellow>" + TextUtil.escape(targetName) + "</yellow>'s player head!</green>"));
    }

    // -------------------------------------------------------------------------
    // /invsee <player>
    // -------------------------------------------------------------------------

    private void handleInvsee(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        if (!TextUtil.hasPerm(p, "invsee")) { noPerm(p); return; }
        if (args.length < 1) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Usage: /invsee <player></yellow>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Player <white>" + TextUtil.escape(args[0]) + "</white> is not online.</red>"));
            return;
        }
        if (!p.equals(target) && plugin.getPlayerDataManager().isBlockedByStaffShield(p, "/invsee " + target.getName())) {
            return;
        }
        Inventory targetInv = target.getInventory();
        boolean canModify = p.equals(target) || TextUtil.hasPerm(p, "invsee.modify");
        if (!canModify) {
            readOnlyInspections.put(p.getUniqueId(), targetInv);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Inspecting <white>" + TextUtil.escape(target.getName()) + "</white>'s inventory <dark_gray>(Read-Only)</dark_gray>.</yellow>"));
        } else {
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>Opened <white>" + TextUtil.escape(target.getName()) + "</white>'s inventory <gold>(Editable)</gold>.</green>"));
        }
        p.openInventory(targetInv);
    }

    // -------------------------------------------------------------------------
    // Read-Only Inspection Protection for /ec <player> & /invsee <player>
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInspectClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        Inventory locked = readOnlyInspections.get(p.getUniqueId());
        if (locked != null && event.getView().getTopInventory().equals(locked)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInspectDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        Inventory locked = readOnlyInspections.get(p.getUniqueId());
        if (locked != null && event.getView().getTopInventory().equals(locked)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInspectClose(InventoryCloseEvent event) {
        readOnlyInspections.remove(event.getPlayer().getUniqueId());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Map<Material, Material> getSmeltRecipes() {
        if (smeltCache != null) return smeltCache;
        Map<Material, Material> map = new EnumMap<>(Material.class);
        Iterator<Recipe> it = Bukkit.recipeIterator();
        while (it.hasNext()) {
            Recipe r = it.next();
            if (r instanceof FurnaceRecipe fr) {
                ItemStack res = fr.getResult();
                if (res != null && !res.getType().isAir() && fr.getInput() != null) {
                    map.putIfAbsent(fr.getInput().getType(), res.getType());
                }
            }
        }
        smeltCache = map;
        return map;
    }

    private static boolean hasCustomMeta(ItemStack item) {
        if (!item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        if (meta == null) return false;
        return meta.hasDisplayName()
                || meta.hasLore()
                || meta.hasCustomModelData()
                || meta.hasEnchants()
                || !meta.getPersistentDataContainer().getKeys().isEmpty();
    }

    private static void removePlainMaterial(PlayerInventory inv, Material mat, int amountToRemove) {
        int remaining = amountToRemove;
        ItemStack[] storage = inv.getStorageContents();
        for (int i = 0; i < storage.length && remaining > 0; i++) {
            ItemStack item = storage[i];
            if (item == null || item.getType() != mat || hasCustomMeta(item)) continue;
            int take = Math.min(remaining, item.getAmount());
            if (take >= item.getAmount()) {
                storage[i] = null;
            } else {
                item.setAmount(item.getAmount() - take);
            }
            remaining -= take;
        }
        inv.setStorageContents(storage);
    }

    private static long getCooldownRemainingSec(Map<UUID, Long> map, UUID uuid) {
        Long until = map.get(uuid);
        if (until == null) return 0L;
        long rem = (until - System.currentTimeMillis() + 999L) / 1000L;
        if (rem <= 0L) {
            map.remove(uuid);
            return 0L;
        }
        return rem;
    }

    public static String compassDirection(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double angle = Math.toDegrees(Math.atan2(dz, dx));
        // Minecraft: +X = East (0°), +Z = South (90°), -X = West (180°), -Z = North (-90°)
        double norm = (angle + 360.0) % 360.0;
        String[] dirs = {"E", "SE", "S", "SW", "W", "NW", "N", "NE"};
        return dirs[(int) Math.round(norm / 45.0) % 8];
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
            if (cmd.equals("condense") && TextUtil.hasPerm(sender, "condense")) {
                for (String s : List.of("hand", "all")) {
                    if (s.startsWith(pref)) out.add(s);
                }
            } else if (cmd.equals("smelt")) {
                if (TextUtil.hasPerm(sender, "smelt") && "hand".startsWith(pref)) out.add("hand");
                if (TextUtil.hasPerm(sender, "smelt.all") && "all".startsWith(pref)) out.add("all");
            } else if (cmd.equals("near") && TextUtil.hasPerm(sender, "near")) {
                for (String s : List.of("50", "100", "200", "350", "500")) {
                    if (s.startsWith(pref)) out.add(s);
                }
            } else if (cmd.equals("heal") && TextUtil.hasPerm(sender, "heal.others")
                    || cmd.equals("feed") && TextUtil.hasPerm(sender, "feed.others")
                    || cmd.equals("enderchest") && TextUtil.hasPerm(sender, "enderchest.others")
                    || cmd.equals("invsee") && TextUtil.hasPerm(sender, "invsee")
                    || cmd.equals("head") && (TextUtil.hasPerm(sender, "skull") || TextUtil.hasPerm(sender, "head"))) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!TextUtil.isVanished(p, sender) && p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) {
                        out.add(p.getName());
                    }
                }
            }
        }
        return out;
    }
}
