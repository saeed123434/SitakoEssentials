package com.sitakoessentials.gui;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.BackRecord;
import com.sitakoessentials.database.EssentialsDatabase.BalanceEntry;
import com.sitakoessentials.database.EssentialsDatabase.HomeRecord;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Interactive zero-flicker GUIs for SitakoEssentials:
 * 1. Homes GUI (/homes): custom icons, 1-click TP, Shift-Right-Click delete, + Set Home Here
 * 2. Back History GUI (/backgui): last 5 Death & Teleport locations
 * 3. Baltop GUI (/baltop gui): top 27 richest players with heads
 * 4. Fly Trail GUI (/fly trail): selectable particle trails for /fly
 */
public final class EssentialsGuiManager implements Listener {

    public static final class HomesHolder implements InventoryHolder {
        final UUID targetUuid;
        final String targetName;
        final List<HomeRecord> homes;
        HomesHolder(UUID targetUuid, String targetName, List<HomeRecord> homes) {
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            this.homes = homes;
        }
        @Override public Inventory getInventory() { return null; }
    }

    public static final class BackHolder implements InventoryHolder {
        final List<BackRecord> entries;
        BackHolder(List<BackRecord> entries) { this.entries = entries; }
        @Override public Inventory getInventory() { return null; }
    }

    public static final class BaltopHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    public static final class FlyTrailHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;

    public EssentialsGuiManager(SitakoEssentialsPlugin plugin, EssentialsDatabase db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void openHomesGui(Player viewer, UUID targetUuid, String targetName) {
        List<HomeRecord> homes = db.listHomes(targetUuid);
        boolean isSelf = viewer.getUniqueId().equals(targetUuid);
        int maxHomes = isSelf ? plugin.getPlayerDataManager().resolveMaxHomes(viewer) : homes.size();
        String capText = maxHomes == Integer.MAX_VALUE ? "∞" : String.valueOf(maxHomes);

        HomesHolder holder = new HomesHolder(targetUuid, targetName, homes);
        Inventory inv = Bukkit.createInventory(holder, 54,
                TextUtil.gui("<gradient:#00E676:#FFD54F><bold>✦ " + TextUtil.escape(targetName) + "'s Homes</bold></gradient> <dark_gray>(" + homes.size() + "/" + capText + ")</dark_gray>"));

        ItemStack border = makeItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = 45; i < 54; i++) inv.setItem(i, border);

        int slot = 9;
        for (HomeRecord h : homes) {
            if (slot >= 45) break;
            Material icon = Material.matchMaterial(h.iconMaterial());
            if (icon == null || icon.isAir()) icon = Material.RED_BED;
            List<String> lore = new ArrayList<>();
            lore.add("<gray>World: <white>" + TextUtil.escape(h.loc().world()) + "</white></gray>");
            lore.add("<gray>Coords: <yellow>" + (int) h.loc().x() + ", " + (int) h.loc().y() + ", " + (int) h.loc().z() + "</yellow></gray>");
            lore.add("");
            lore.add("<green>▸ Left-Click:</green> <white>Teleport here</white>");
            if (isSelf) {
                lore.add("<aqua>▸ Right-Click:</aqua> <white>Set icon to held item</white>");
                lore.add("<red>▸ Shift + Right-Click:</red> <white>Delete home</white>");
            }
            inv.setItem(slot++, makeItem(icon, "<gradient:#00E676:#FFD54F><bold>" + TextUtil.escape(h.name()) + "</bold></gradient>", lore));
        }

        if (isSelf) {
            inv.setItem(49, makeItem(Material.EMERALD, "<green><bold>+ Set New Home Here</bold></green>", List.of(
                    "<gray>Quickly creates a home at your</gray>",
                    "<gray>current position (<yellow>home" + (homes.size() + 1) + "</yellow>).</gray>",
                    "",
                    "<gray>Or type <yellow>/sethome <name></yellow></gray>"
            )));
        }
        inv.setItem(53, makeItem(Material.BARRIER, "<red><bold>Close</bold></red>", List.of()));
        viewer.openInventory(inv);
    }

    public void openBackGui(Player player) {
        List<BackRecord> entries = db.getBackHistory(player.getUniqueId(), 5);
        BackHolder holder = new BackHolder(entries);
        Inventory inv = Bukkit.createInventory(holder, 27,
                TextUtil.gui("<gradient:#FFD54F:#FF7043><bold>✦ Back History (Last 5)</bold></gradient>"));

        ItemStack border = makeItem(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 27; i++) inv.setItem(i, border);

        int[] slots = {11, 12, 13, 14, 15};
        for (int i = 0; i < slots.length; i++) {
            if (i < entries.size()) {
                BackRecord rec = entries.get(i);
                boolean isDeath = "DEATH".equalsIgnoreCase(rec.kind());
                Material mat = isDeath ? Material.SKELETON_SKULL : Material.ENDER_PEARL;
                String title = isDeath
                        ? "<red><bold>#" + (i + 1) + " Death Spot</bold></red>"
                        : "<aqua><bold>#" + (i + 1) + " Previous Teleport</bold></aqua>";
                inv.setItem(slots[i], makeItem(mat, title, List.of(
                        "<gray>World: <white>" + TextUtil.escape(rec.loc().world()) + "</white></gray>",
                        "<gray>Coords: <yellow>" + (int) rec.loc().x() + ", " + (int) rec.loc().y() + ", " + (int) rec.loc().z() + "</yellow></gray>",
                        "<gray>Saved: <white>" + TextUtil.formatAgo(rec.recordedAt()) + "</white></gray>",
                        "",
                        "<green>▸ Click to teleport back!</green>"
                )));
            } else {
                inv.setItem(slots[i], makeItem(Material.GRAY_DYE, "<dark_gray>Empty Slot #" + (i + 1) + "</dark_gray>", List.of()));
            }
        }
        player.openInventory(inv);
    }

    public void openBaltopGui(Player player) {
        List<BalanceEntry> top = plugin.getEconomyManager().getTopBalances(27, 0);
        Inventory inv = Bukkit.createInventory(new BaltopHolder(), 45,
                TextUtil.gui("<gradient:#FFD54F:#00E676><bold>✦ Top Richest Players</bold></gradient>"));

        ItemStack border = makeItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = 36; i < 45; i++) inv.setItem(i, border);

        int slot = 9;
        int rank = 1;
        for (BalanceEntry e : top) {
            if (slot >= 36) break;
            ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
            ItemMeta rawMeta = skull.getItemMeta();
            if (rawMeta instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.uuid()));
                String medal = switch (rank) {
                    case 1 -> "<gold><bold>🥇 #1 ";
                    case 2 -> "<white><bold>🥈 #2 ";
                    case 3 -> "<#CD7F32><bold>🥉 #3 ";
                    default -> "<gray>#" + rank + " <white>";
                };
                sm.displayName(TextUtil.gui(medal + TextUtil.escape(e.name()) + "</bold>"));
                sm.lore(List.of(
                        TextUtil.gui("<gray>Balance: <green><bold>" + plugin.getEconomyManager().format(e.balance()) + "</bold></green></gray>")
                ));
                skull.setItemMeta(sm);
            }
            inv.setItem(slot++, skull);
            rank++;
        }

        inv.setItem(40, makeItem(Material.GOLD_INGOT,
                "<gold><bold>Server Economy Total</bold></gold>",
                List.of("<green>" + plugin.getEconomyManager().format(plugin.getEconomyManager().getServerTotalMoney()) + "</green>")));
        player.openInventory(inv);
    }

    public void openFlyTrailGui(Player player) {
        PlayerProfile prof = plugin.getPlayerDataManager().getOrCreate(player.getUniqueId(), player.getName());
        String current = prof.flyTrail() != null ? prof.flyTrail().toUpperCase(Locale.ROOT) : "NONE";

        Inventory inv = Bukkit.createInventory(new FlyTrailHolder(), 27,
                TextUtil.gui("<gradient:#00E5FF:#00E676><bold>✦ Flight Particle Trails</bold></gradient>"));

        ItemStack border = makeItem(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 27; i++) inv.setItem(i, border);

        inv.setItem(10, makeTrailItem(Material.BARRIER, "NONE", "<gray><bold>None</bold></gray>", "No flight particles", current));
        inv.setItem(11, makeTrailItem(Material.WHITE_WOOL, "CLOUD", "<white><bold>Cloud Wings</bold></white>", "Soft white cloud puffs", current));
        inv.setItem(12, makeTrailItem(Material.END_ROD, "SPARKLE", "<yellow><bold>Starlight Sparkle</bold></yellow>", "Glowing End Rod sparkles", current));
        inv.setItem(13, makeTrailItem(Material.EMERALD, "EMERALD", "<green><bold>Sitako Emerald</bold></green>", "Emerald happy-villager aura", current));
        inv.setItem(14, makeTrailItem(Material.SOUL_TORCH, "SOUL_FLAME", "<aqua><bold>Soul Flame</bold></aqua>", "Blue mystic soul fire", current));
        inv.setItem(15, makeTrailItem(Material.PINK_PETALS, "CHERRY", "<light_purple><bold>Cherry Blossom</bold></light_purple>", "Floating cherry leaves", current));
        inv.setItem(16, makeTrailItem(Material.BLAZE_POWDER, "FLAME", "<gold><bold>Solar Flame</bold></gold>", "Fiery golden embers", current));

        player.openInventory(inv);
    }

    private ItemStack makeTrailItem(Material mat, String id, String title, String desc, String current) {
        boolean active = id.equalsIgnoreCase(current);
        return makeItem(mat, title + (active ? " <green>[ACTIVE]</green>" : ""), List.of(
                "<gray>" + desc + "</gray>",
                "",
                active ? "<green>✔ Currently selected</green>" : "<yellow>▸ Click to select</yellow>"
        ));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof HomesHolder hh) {
            event.setCancelled(true);
            handleHomesClick(player, hh, event.getRawSlot(), event.getClick());
        } else if (holder instanceof BackHolder bh) {
            event.setCancelled(true);
            handleBackClick(player, bh, event.getRawSlot());
        } else if (holder instanceof BaltopHolder) {
            event.setCancelled(true);
        } else if (holder instanceof FlyTrailHolder) {
            event.setCancelled(true);
            handleFlyTrailClick(player, event.getRawSlot());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof HomesHolder || holder instanceof BackHolder
                || holder instanceof BaltopHolder || holder instanceof FlyTrailHolder) {
            event.setCancelled(true);
        }
    }

    private void handleHomesClick(Player player, HomesHolder hh, int slot, ClickType click) {
        if (slot == 53) {
            player.closeInventory();
            return;
        }
        boolean isSelf = player.getUniqueId().equals(hh.targetUuid);
        if (slot == 49 && isSelf) {
            int max = plugin.getPlayerDataManager().resolveMaxHomes(player);
            if (hh.homes.size() >= max) {
                player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You reached your maximum home limit (" + max + ").</red>"));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
            String autoName = "home" + (hh.homes.size() + 1);
            int idx = hh.homes.size() + 1;
            while (db.getHome(player.getUniqueId(), autoName) != null) {
                autoName = "home" + (++idx);
            }
            db.saveHome(player.getUniqueId(), autoName, PlayerDataManager.fromBukkitLocation(player.getLocation()), "RED_BED");
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
            player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Created home <yellow>" + autoName + "</yellow> at your location!</green>"));
            openHomesGui(player, player.getUniqueId(), player.getName());
            return;
        }
        if (slot >= 9 && slot < 45) {
            int idx = slot - 9;
            if (idx >= hh.homes.size()) return;
            HomeRecord h = hh.homes.get(idx);
            if (click == ClickType.SHIFT_RIGHT && isSelf) {
                db.deleteHome(player.getUniqueId(), h.name());
                player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_BREAK, 0.5f, 1.3f);
                player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Deleted home <white>" + TextUtil.escape(h.name()) + "</white>.</yellow>"));
                openHomesGui(player, player.getUniqueId(), player.getName());
            } else if (click == ClickType.RIGHT && isSelf) {
                ItemStack held = player.getInventory().getItemInMainHand();
                if (held == null || held.getType().isAir()) {
                    player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Hold any block or item in your main hand and Right-Click to set this home's icon!</yellow>"));
                    return;
                }
                db.updateHomeIcon(player.getUniqueId(), h.name(), held.getType().name());
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
                openHomesGui(player, player.getUniqueId(), player.getName());
            } else {
                player.closeInventory();
                Location dest = PlayerDataManager.toBukkitLocation(h.loc());
                plugin.getTeleportEngine().teleport(player, () -> dest, "Home: " + h.name(), true);
            }
        }
    }

    private void handleBackClick(Player player, BackHolder bh, int slot) {
        int[] slots = {11, 12, 13, 14, 15};
        for (int i = 0; i < slots.length; i++) {
            if (slot == slots[i] && i < bh.entries.size()) {
                BackRecord rec = bh.entries.get(i);
                if ("DEATH".equalsIgnoreCase(rec.kind()) && !TextUtil.hasPerm(player, "back.ondeath")) {
                    player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ You don't have permission to /back to death locations.</red>"));
                    return;
                }
                player.closeInventory();
                Location dest = PlayerDataManager.toBukkitLocation(rec.loc());
                plugin.getTeleportEngine().teleport(player, () -> dest, "Back #" + (i + 1), true);
                return;
            }
        }
    }

    private void handleFlyTrailClick(Player player, int slot) {
        String chosen = switch (slot) {
            case 10 -> "NONE";
            case 11 -> "CLOUD";
            case 12 -> "SPARKLE";
            case 13 -> "EMERALD";
            case 14 -> "SOUL_FLAME";
            case 15 -> "CHERRY";
            case 16 -> "FLAME";
            default -> null;
        };
        if (chosen == null) return;
        PlayerProfile cur = plugin.getPlayerDataManager().getOrCreate(player.getUniqueId(), player.getName());
        PlayerProfile updated = new PlayerProfile(
                cur.uuid(), cur.name(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), chosen,
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        );
        plugin.getPlayerDataManager().saveProfile(updated);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
        player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Flight trail set to <yellow>" + chosen + "</yellow>!</green>"));
        openFlyTrailGui(player);
    }

    private static ItemStack makeItem(Material mat, String title, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(TextUtil.gui(title));
            if (lore != null && !lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (String s : lore) {
                    lines.add(TextUtil.gui(s));
                }
                meta.lore(lines);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
