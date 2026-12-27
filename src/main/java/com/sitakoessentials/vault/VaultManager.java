package com.sitakoessentials.vault;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.VaultRecord;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Dupe-proof SQLite-backed Player Vaults (/pv, /vault, /vaults) for Paper 1.20.1.
 *
 * Features:
 * - Paper native NBT serialization (ItemStack.serializeAsBytes / deserializeBytes) — preserves 100% of
 *   Slimefun items, EcoEnchants, SitakoItems, SitakoGenPawners, Shulker Boxes, and custom PDC metadata.
 * - Single-viewer session locking per (ownerUuid, vaultNumber) to make duplication impossible.
 * - Automatic save on InventoryClose, PlayerQuit, and plugin shutdown().
 * - Interactive Vault Selector GUI with live item counts, custom vault names, custom icons, and quick actions.
 * - Staff read-only inspection (sitakoessentials.vault.others) and edit mode (sitakoessentials.vault.others.modify).
 */
public final class VaultManager implements Listener {

    private static final int BLOB_MAGIC = 0x53564C54; // "SVLT"
    private static final byte BLOB_VERSION = 1;
    public static final int VAULT_SLOTS = 54;

    public record VaultKey(UUID ownerUuid, int vaultNumber) {}

    public static final class VaultHolder implements InventoryHolder {
        final VaultKey key;
        final String ownerName;
        final UUID viewerUuid;
        final boolean readOnly;
        Inventory inventory;

        VaultHolder(VaultKey key, String ownerName, UUID viewerUuid, boolean readOnly) {
            this.key = key;
            this.ownerName = ownerName;
            this.viewerUuid = viewerUuid;
            this.readOnly = readOnly;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public static final class VaultSelectorHolder implements InventoryHolder {
        final UUID targetUuid;
        final String targetName;
        final int unlockedCount;
        final int displayCap;

        VaultSelectorHolder(UUID targetUuid, String targetName, int unlockedCount, int displayCap) {
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            this.unlockedCount = unlockedCount;
            this.displayCap = displayCap;
        }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final Map<VaultKey, VaultHolder> activeSessions = new ConcurrentHashMap<>();

    public VaultManager(SitakoEssentialsPlugin plugin, EssentialsDatabase db) {
        this.plugin = plugin;
        this.db = db;
    }

    public int getMaxVaultCap() {
        return Math.max(1, Math.min(27, plugin.getConfig().getInt("vaults.max-vaults", 27)));
    }

    /**
     * Resolves how many vaults a player has unlocked based on:
     * 1. sitakoessentials.vaults.unlimited / sitakoessentials.* -> max cap (27)
     * 2. Numeric permission sitakoessentials.vaults.<N> (or playervaults.amount.<N>) -> highest N
     * 3. Tier permission sitakoessentials.vaults.tier.<tier> matched against config.yml vaults.limits
     * 4. Default limit (config vaults.default-limit, default 1) if player has sitakoessentials.vault
     */
    public int resolveMaxVaults(Player player) {
        int cap = getMaxVaultCap();
        if (player == null) return 0;
        if (TextUtil.hasPerm(player, "vaults.unlimited") || player.hasPermission("sitakoessentials.*")) {
            return cap;
        }
        int best = TextUtil.hasPerm(player, "vault")
                ? Math.max(0, plugin.getConfig().getInt("vaults.default-limit", 1))
                : 0;

        for (int n = cap; n >= 1; n--) {
            if (n <= best) break;
            if (player.hasPermission("sitakoessentials.vaults." + n)
                    || player.hasPermission("playervaults.amount." + n)) {
                best = n;
                break;
            }
        }

        ConfigurationSection limits = plugin.getConfig().getConfigurationSection("vaults.limits");
        if (limits != null) {
            for (String tier : limits.getKeys(false)) {
                int val = Math.min(cap, limits.getInt(tier, best));
                if (val > best && TextUtil.hasPerm(player, "vaults.tier." + tier)) {
                    best = val;
                }
            }
        }
        return Math.min(cap, best);
    }

    public void openSelectorGui(Player viewer, UUID targetUuid, String targetName) {
        boolean isSelf = viewer.getUniqueId().equals(targetUuid);
        int cap = getMaxVaultCap();
        int unlocked;
        if (isSelf) {
            unlocked = resolveMaxVaults(viewer);
        } else {
            Player onlineTarget = Bukkit.getPlayer(targetUuid);
            unlocked = onlineTarget != null ? resolveMaxVaults(onlineTarget) : cap;
        }

        Map<Integer, VaultRecord> stored = db.listVaults(targetUuid);
        int totalStoredItems = 0;
        for (VaultRecord r : stored.values()) {
            totalStoredItems += r.itemCount();
        }
        // For staff inspecting offline players, show at least up to their highest stored vault
        if (!isSelf) {
            for (int num : stored.keySet()) {
                if (num > unlocked) unlocked = Math.min(cap, num);
            }
        }

        VaultSelectorHolder holder = new VaultSelectorHolder(targetUuid, targetName, unlocked, cap);
        String headerTitle = isSelf
                ? "<gradient:#FFD54F:#00E676><bold>✦ Personal Vaults</bold></gradient> <dark_gray>(" + unlocked + "/" + cap + ")</dark_gray>"
                : "<gradient:#FF7043:#FFD54F><bold>✦ " + TextUtil.escape(targetName) + "'s Vaults</bold></gradient>";
        Inventory inv = Bukkit.createInventory(holder, 54, TextUtil.gui(headerTitle));

        ItemStack border = makeItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = 45; i < 54; i++) inv.setItem(i, border);

        // Info header (slot 4)
        inv.setItem(4, makeItem(Material.ENDER_CHEST,
                "<gradient:#FFD54F:#00E676><bold>✦ Vault Storage Overview</bold></gradient>",
                List.of(
                        "<gray>Owner: <white>" + TextUtil.escape(targetName) + "</white></gray>",
                        "<gray>Unlocked Vaults: <green><bold>" + unlocked + "</bold></green><dark_gray>/" + cap + "</dark_gray></gray>",
                        "<gray>Total Occupied Slots: <yellow>" + totalStoredItems + "</yellow></gray>",
                        "",
                        "<aqua>▸ Commands:</aqua>",
                        "<gray>  /pv <#> — Open vault directly</gray>",
                        "<gray>  /pv rename <#> <name> — Rename vault</gray>",
                        "<gray>  /pv icon <#> — Set icon to held item</gray>"
                )));

        // Slots 9..35 => Vaults #1..#27 (3 clean rows of 9!)
        for (int num = 1; num <= cap; num++) {
            int slot = 8 + num; // 9..35
            VaultRecord rec = stored.get(num);
            boolean isUnlocked = num <= unlocked || (!isSelf && rec != null);

            if (isUnlocked) {
                int usedSlots = rec != null ? rec.itemCount() : 0;
                String customTitle = (rec != null && rec.customTitle() != null && !rec.customTitle().isBlank())
                        ? rec.customTitle()
                        : null;
                Material iconMat = Material.CHEST;
                if (rec != null && rec.iconMaterial() != null) {
                    Material parsed = Material.matchMaterial(rec.iconMaterial());
                    if (parsed != null && !parsed.isAir() && parsed.isItem()) {
                        iconMat = parsed;
                    }
                }
                if (iconMat == Material.CHEST && usedSlots > 0) {
                    iconMat = Material.TRAPPED_CHEST;
                }

                String displayTitle = customTitle != null
                        ? "<gradient:#FFD54F:#00E676><bold>Vault #" + num + "</bold></gradient> <dark_gray>—</dark_gray> <white>" + TextUtil.escape(customTitle) + "</white>"
                        : "<gradient:#FFD54F:#00E676><bold>✦ Vault #" + num + "</bold></gradient>";

                String fillColor = usedSlots >= 50 ? "<red>" : (usedSlots >= 30 ? "<yellow>" : "<green>");
                List<String> lore = new ArrayList<>();
                lore.add("<gray>Capacity: " + fillColor + usedSlots + "</green><dark_gray> / " + VAULT_SLOTS + " slots</dark_gray></gray>");
                if (activeSessions.containsKey(new VaultKey(targetUuid, num))) {
                    lore.add("<gold>⚡ Currently open</gold>");
                }
                lore.add("");
                lore.add("<green>▸ Left-Click:</green> <white>Open Vault #" + num + "</white>");
                if (isSelf) {
                    lore.add("<aqua>▸ Right-Click:</aqua> <white>Set icon to held item</white>");
                }

                ItemStack item = makeItem(iconMat, displayTitle, lore);
                item.setAmount(Math.max(1, Math.min(64, num)));
                inv.setItem(slot, item);
            } else {
                inv.setItem(slot, makeItem(Material.RED_STAINED_GLASS_PANE,
                        "<red><bold>✖ Vault #" + num + " (Locked)</bold></red>",
                        List.of(
                                "<gray>This vault is locked for your current rank.</gray>",
                                "",
                                "<gold>✦ Upgrade your rank to unlock more vaults!</gold>"
                        )));
            }
        }

        // Row 4 (36..44) subtle dark accent separator
        ItemStack accent = makeItem(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 36; i < 45; i++) inv.setItem(i, accent);

        // Quick-access utilities in bottom bar
        if (isSelf && TextUtil.hasPerm(viewer, "enderchest")) {
            inv.setItem(48, makeItem(Material.ENDER_EYE,
                    "<light_purple><bold>✦ Open Ender Chest</bold></light_purple>",
                    List.of("<gray>Quick shortcut to <yellow>/ec</yellow></gray>")));
        }
        if (isSelf && (TextUtil.hasPerm(viewer, "trash") || TextUtil.hasPerm(viewer, "disposal"))) {
            inv.setItem(49, makeItem(Material.LAVA_BUCKET,
                    "<red><bold>🗑 Open Trash Disposal</bold></red>",
                    List.of("<gray>Quick shortcut to <yellow>/trash</yellow></gray>")));
        }
        inv.setItem(53, makeItem(Material.BARRIER, "<red><bold>Close</bold></red>", List.of()));

        viewer.openInventory(inv);
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
    }

    public void openVault(Player viewer, UUID ownerUuid, String ownerName, int vaultNumber, boolean readOnly) {
        int cap = getMaxVaultCap();
        if (vaultNumber < 1 || vaultNumber > cap) {
            viewer.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Vault number must be between <yellow>1</yellow> and <yellow>" + cap + "</yellow>.</red>"));
            return;
        }

        boolean isSelf = viewer.getUniqueId().equals(ownerUuid);
        if (isSelf) {
            int max = resolveMaxVaults(viewer);
            if (vaultNumber > max) {
                viewer.sendMessage(TextUtil.mm(plugin.getPrefix()
                        + "<red>✖ You only have <yellow>" + max + "</yellow> vault(s) unlocked! Upgrade your rank to unlock Vault #" + vaultNumber + ".</red>"));
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
        }

        VaultKey key = new VaultKey(ownerUuid, vaultNumber);
        VaultHolder existing = activeSessions.get(key);
        if (existing != null) {
            if (existing.viewerUuid.equals(viewer.getUniqueId())) {
                return; // already viewing this exact vault
            }
            Player other = Bukkit.getPlayer(existing.viewerUuid);
            if (other != null && other.isOnline() && other.getOpenInventory().getTopInventory().getHolder() == existing) {
                if (!readOnly && TextUtil.hasPerm(viewer, "vault.others.modify")) {
                    // Admin override: safely save & close the other viewer first so zero dupe can happen!
                    saveAndReleaseSession(existing);
                    other.closeInventory();
                    other.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Your vault #" + vaultNumber + " was safely saved and closed by staff.</yellow>"));
                } else {
                    viewer.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Vault #" + vaultNumber + " is currently open by <white>"
                            + TextUtil.escape(other.getName()) + "</white>. Try again in a moment.</red>"));
                    return;
                }
            } else {
                // Stale session cleanup
                saveAndReleaseSession(existing);
            }
        }

        VaultRecord rec = db.loadVault(ownerUuid, vaultNumber);
        String customTitle = (rec != null && rec.customTitle() != null && !rec.customTitle().isBlank())
                ? " — " + TextUtil.escape(rec.customTitle())
                : "";
        String suffix = readOnly ? " <red>[READ-ONLY]</red>" : "";
        String guiTitle = isSelf
                ? "<gradient:#FFD54F:#00E676><bold>✦ Vault #" + vaultNumber + "</bold></gradient><white>" + customTitle + "</white>"
                : "<gradient:#FF7043:#FFD54F><bold>" + TextUtil.escape(ownerName) + "'s Vault #" + vaultNumber + "</bold></gradient>" + suffix;

        VaultHolder holder = new VaultHolder(key, ownerName, viewer.getUniqueId(), readOnly);
        Inventory inv = Bukkit.createInventory(holder, VAULT_SLOTS, TextUtil.gui(guiTitle));
        holder.inventory = inv;

        if (rec != null && rec.contentsBlob() != null && rec.contentsBlob().length > 0) {
            try {
                ItemStack[] items = deserializeContents(rec.contentsBlob(), VAULT_SLOTS);
                inv.setContents(items);
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to deserialize vault #" + vaultNumber + " for " + ownerUuid, e);
                viewer.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Error reading vault data! Contact an admin.</red>"));
                return;
            }
        }

        activeSessions.put(key, holder);
        viewer.openInventory(inv);
        viewer.playSound(viewer.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.7f, 1.05f);
    }

    public void shutdown() {
        for (VaultHolder holder : new ArrayList<>(activeSessions.values())) {
            saveAndReleaseSession(holder);
            Player viewer = Bukkit.getPlayer(holder.viewerUuid);
            if (viewer != null && viewer.isOnline()
                    && viewer.getOpenInventory().getTopInventory().getHolder() == holder) {
                viewer.closeInventory();
            }
        }
        activeSessions.clear();
    }

    private void saveAndReleaseSession(VaultHolder holder) {
        if (holder == null) return;
        // Atomically remove only if still the registered holder for this key
        if (!activeSessions.remove(holder.key, holder)) {
            return;
        }
        if (holder.readOnly || holder.inventory == null) {
            return;
        }
        try {
            ItemStack[] contents = holder.inventory.getContents();
            int count = countNonEmpty(contents);
            byte[] blob = serializeContents(contents);
            db.saveVaultContents(holder.key.ownerUuid(), holder.key.vaultNumber(), blob, count);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "CRITICAL: Failed saving vault " + holder.key, e);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        InventoryHolder rawHolder = top.getHolder();

        if (rawHolder instanceof VaultSelectorHolder sh) {
            event.setCancelled(true);
            handleSelectorClick(player, sh, event.getRawSlot(), event.getClick());
            return;
        }

        if (rawHolder instanceof VaultHolder vh) {
            if (vh.readOnly) {
                event.setCancelled(true);
                return;
            }
            if (isBlockedVaultItem(event.getCurrentItem()) || isBlockedVaultItem(event.getCursor())) {
                // Only block moving restricted items INTO the top vault inventory
                boolean targetingTop = event.getRawSlot() >= 0 && event.getRawSlot() < top.getSize();
                if (targetingTop || event.isShiftClick()) {
                    if ((targetingTop && isBlockedVaultItem(event.getCursor()))
                            || (!targetingTop && event.isShiftClick() && isBlockedVaultItem(event.getCurrentItem()))) {
                        event.setCancelled(true);
                        player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ That item cannot be stored inside a Player Vault.</red>"));
                        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        InventoryHolder rawHolder = top.getHolder();
        if (rawHolder instanceof VaultSelectorHolder) {
            event.setCancelled(true);
            return;
        }
        if (rawHolder instanceof VaultHolder vh) {
            if (vh.readOnly) {
                event.setCancelled(true);
                return;
            }
            if (isBlockedVaultItem(event.getOldCursor())) {
                for (int rawSlot : event.getRawSlots()) {
                    if (rawSlot < top.getSize()) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        InventoryHolder rawHolder = event.getInventory().getHolder();
        if (rawHolder instanceof VaultHolder vh) {
            saveAndReleaseSession(vh);
            if (event.getPlayer() instanceof Player p) {
                p.playSound(p.getLocation(), Sound.BLOCK_CHEST_CLOSE, 0.6f, 1.05f);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        InventoryHolder rawHolder = p.getOpenInventory().getTopInventory().getHolder();
        if (rawHolder instanceof VaultHolder vh) {
            saveAndReleaseSession(vh);
        }
    }

    private void handleSelectorClick(Player player, VaultSelectorHolder sh, int slot, ClickType click) {
        if (slot == 53) {
            player.closeInventory();
            return;
        }
        boolean isSelf = player.getUniqueId().equals(sh.targetUuid);
        if (isSelf && slot == 48 && TextUtil.hasPerm(player, "enderchest")) {
            player.closeInventory();
            player.openInventory(player.getEnderChest());
            player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.7f, 1.1f);
            return;
        }
        if (isSelf && slot == 49 && (TextUtil.hasPerm(player, "trash") || TextUtil.hasPerm(player, "disposal"))) {
            player.closeInventory();
            Inventory bin = Bukkit.createInventory(null, 36, TextUtil.gui("<red><bold>🗑 Trash Disposal (Items Deleted On Close)</bold></red>"));
            player.openInventory(bin);
            return;
        }
        if (slot >= 9 && slot < 9 + sh.displayCap) {
            int vaultNum = (slot - 9) + 1;
            if (isSelf && click == ClickType.RIGHT) {
                if (vaultNum > sh.unlockedCount) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    return;
                }
                ItemStack held = player.getInventory().getItemInMainHand();
                if (held == null || held.getType().isAir()) {
                    player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<yellow>Hold any item in your main hand and Right-Click to set this vault's icon!</yellow>"));
                    return;
                }
                db.updateVaultIcon(player.getUniqueId(), vaultNum, held.getType().name());
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
                openSelectorGui(player, player.getUniqueId(), player.getName());
                return;
            }
            if (isSelf && vaultNum > sh.unlockedCount) {
                player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Vault #" + vaultNum + " is locked! Upgrade your rank to unlock more vaults.</red>"));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
            boolean readOnly = !isSelf && !TextUtil.hasPerm(player, "vault.others.modify");
            openVault(player, sh.targetUuid, sh.targetName, vaultNum, readOnly);
        }
    }

    private boolean isBlockedVaultItem(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material type = item.getType();
        if (!plugin.getConfig().getBoolean("vaults.allow-shulker-boxes", true)
                && type.name().endsWith("SHULKER_BOX")) {
            return true;
        }
        List<String> blacklist = plugin.getConfig().getStringList("vaults.blacklisted-materials");
        if (blacklist.isEmpty()) return false;
        Set<String> set = new HashSet<>();
        for (String s : blacklist) {
            set.add(s.trim().toUpperCase(Locale.ROOT));
        }
        return set.contains(type.name());
    }

    public static int countNonEmpty(ItemStack[] items) {
        if (items == null) return 0;
        int c = 0;
        for (ItemStack it : items) {
            if (it != null && !it.getType().isAir()) c++;
        }
        return c;
    }

    /**
     * Paper-native binary NBT serializer for an inventory slot array.
     */
    public static byte[] serializeContents(ItemStack[] contents) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(1024);
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeInt(BLOB_MAGIC);
            out.writeByte(BLOB_VERSION);
            int len = contents != null ? contents.length : 0;
            out.writeInt(len);
            for (int i = 0; i < len; i++) {
                ItemStack item = contents[i];
                if (item == null || item.getType().isAir()) {
                    out.writeInt(0);
                } else {
                    byte[] raw = item.serializeAsBytes();
                    out.writeInt(raw.length);
                    out.write(raw);
                }
            }
        }
        return baos.toByteArray();
    }

    /**
     * Paper-native binary NBT deserializer for an inventory slot array.
     */
    public static ItemStack[] deserializeContents(byte[] data, int targetSize) throws IOException {
        ItemStack[] result = new ItemStack[targetSize];
        if (data == null || data.length == 0) return result;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int magic = in.readInt();
            if (magic != BLOB_MAGIC) {
                throw new IOException("Invalid vault blob header: 0x" + Integer.toHexString(magic));
            }
            byte version = in.readByte();
            if (version != BLOB_VERSION) {
                throw new IOException("Unsupported vault blob version: " + version);
            }
            int len = in.readInt();
            for (int i = 0; i < len; i++) {
                int itemLen = in.readInt();
                if (itemLen <= 0) continue;
                byte[] raw = in.readNBytes(itemLen);
                if (i < targetSize) {
                    result[i] = ItemStack.deserializeBytes(raw);
                }
            }
        }
        return result;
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
