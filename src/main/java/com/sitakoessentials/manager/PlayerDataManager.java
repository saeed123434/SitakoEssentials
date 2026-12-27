package com.sitakoessentials.manager;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.database.EssentialsDatabase.StoredLocation;
import com.sitakoessentials.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages cached PlayerProfiles, AFK states, last private-message reply partners,
 * rank-based home limits, combat flight locks, and SitakoModerate Staff Shield integration.
 */
public final class PlayerDataManager {

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final Map<UUID, PlayerProfile> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActivityMs = new ConcurrentHashMap<>();
    private final Map<UUID, String> afkReasons = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> lastReplyTarget = new ConcurrentHashMap<>();
    private final Map<UUID, Long> combatFlyLockUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> fallGraceUntil = new ConcurrentHashMap<>();

    public PlayerDataManager(SitakoEssentialsPlugin plugin, EssentialsDatabase db) {
        this.plugin = plugin;
        this.db = db;
    }

    public PlayerProfile getOrCreate(UUID uuid, String name) {
        return cache.computeIfAbsent(uuid, id -> {
            PlayerProfile loaded = db.loadPlayer(id);
            if (loaded != null) {
                return loaded;
            }
            double startBal = plugin.getConfig().getDouble("economy.starting-balance", 500.0);
            PlayerProfile fresh = new PlayerProfile(
                    id, name != null ? name : id.toString(), startBal, null,
                    true, false, true, true, true, false, false, false, "NONE",
                    null, System.currentTimeMillis(), 0L, null
            );
            db.savePlayer(fresh);
            return fresh;
        });
    }

    public PlayerProfile getOrLoadOffline(UUID uuid) {
        PlayerProfile cached = cache.get(uuid);
        return cached != null ? cached : db.loadPlayer(uuid);
    }

    public PlayerProfile findByName(String name) {
        for (PlayerProfile p : cache.values()) {
            if (p.name() != null && p.name().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return db.loadPlayerByName(name);
    }

    public void saveProfile(PlayerProfile profile) {
        cache.put(profile.uuid(), profile);
        db.savePlayer(profile);
    }

    public void evictOnlineOnly(UUID uuid) {
        cache.remove(uuid);
        lastActivityMs.remove(uuid);
        afkReasons.remove(uuid);
        combatFlyLockUntil.remove(uuid);
    }

    public void markActivity(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        lastActivityMs.put(id, System.currentTimeMillis());
        if (afkReasons.remove(id) != null) {
            if (plugin.getConfig().getBoolean("afk.broadcast", true)) {
                Bukkit.broadcast(TextUtil.mm("<gray>* <white>" + TextUtil.escape(player.getName()) + "</white> is no longer AFK.</gray>"));
            }
            player.sendActionBar(TextUtil.mm(""));
        }
    }

    public long getLastActivityMs(UUID uuid) {
        return lastActivityMs.getOrDefault(uuid, System.currentTimeMillis());
    }

    public boolean isAfk(UUID uuid) {
        return afkReasons.containsKey(uuid);
    }

    public void setAfk(Player player, boolean afk, String reason) {
        UUID id = player.getUniqueId();
        if (afk) {
            String r = (reason == null || reason.isBlank()) ? "AFK" : reason;
            afkReasons.put(id, r);
            if (plugin.getConfig().getBoolean("afk.broadcast", true)) {
                Bukkit.broadcast(TextUtil.mm("<gray>* <white>" + TextUtil.escape(player.getName())
                        + "</white> is now AFK" + (reason != null && !reason.isBlank() ? " <dark_gray>(" + TextUtil.escape(reason) + ")</dark_gray>" : "") + ".</gray>"));
            }
        } else {
            markActivity(player);
        }
    }

    public void setLastReply(UUID a, UUID b) {
        lastReplyTarget.put(a, b);
        lastReplyTarget.put(b, a);
    }

    public UUID getLastReply(UUID uuid) {
        return lastReplyTarget.get(uuid);
    }

    public void lockFlightForCombat(UUID uuid, int seconds) {
        combatFlyLockUntil.put(uuid, System.currentTimeMillis() + (seconds * 1000L));
    }

    public long getCombatFlightLockRemainingSec(UUID uuid) {
        Long until = combatFlyLockUntil.get(uuid);
        if (until == null) return 0L;
        long rem = (until - System.currentTimeMillis() + 999L) / 1000L;
        if (rem <= 0L) {
            combatFlyLockUntil.remove(uuid);
            return 0L;
        }
        return rem;
    }

    public void grantFallGrace(UUID uuid, int seconds) {
        if (seconds <= 0) return;
        fallGraceUntil.put(uuid, System.currentTimeMillis() + (seconds * 1000L));
    }

    public boolean hasFallGrace(UUID uuid) {
        Long until = fallGraceUntil.get(uuid);
        if (until == null) return false;
        if (System.currentTimeMillis() <= until) return true;
        fallGraceUntil.remove(uuid);
        return false;
    }

    /**
     * Resolves maximum homes allowed for a player based on sitakoessentials.sethome.multiple.<tier>
     * (with seamless fallback to essentials.sethome.multiple.<tier>).
     */
    public int resolveMaxHomes(Player player) {
        if (TextUtil.hasPerm(player, "sethome.unlimited") || player.hasPermission("sitakoessentials.*")) {
            return Integer.MAX_VALUE;
        }
        int best = plugin.getConfig().getInt("homes.default-limit", 3);
        ConfigurationSection limits = plugin.getConfig().getConfigurationSection("homes.limits");
        if (limits != null) {
            for (String tier : limits.getKeys(false)) {
                int val = limits.getInt(tier, best);
                if (val > best && TextUtil.hasPerm(player, "sethome.multiple." + tier)) {
                    best = val;
                }
            }
        }
        return best;
    }

    public static Location toBukkitLocation(StoredLocation loc) {
        if (loc == null || loc.world() == null) return null;
        World w = Bukkit.getWorld(loc.world());
        if (w == null) return null;
        return new Location(w, loc.x(), loc.y(), loc.z(), loc.yaw(), loc.pitch());
    }

    public static StoredLocation fromBukkitLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        return new StoredLocation(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
    }

    /**
     * Soft-reflection check into SitakoModerate Staff Shield so lower staff cannot /tp, /tphere, /fly, /god,
     * /clear, etc. higher-ranked staff who enabled Staff Shield.
     */
    public boolean isBlockedByStaffShield(Player actor, String rawCommand) {
        try {
            Plugin mod = Bukkit.getPluginManager().getPlugin("SitakoModerate");
            if (mod == null || !mod.isEnabled()) return false;
            Method getShield = mod.getClass().getMethod("getStaffProtectionManager");
            Object shieldMgr = getShield.invoke(mod);
            if (shieldMgr == null) return false;
            Method check = shieldMgr.getClass().getMethod("checkRawCommandAndDeny", Player.class, String.class);
            Object res = check.invoke(shieldMgr, actor, rawCommand);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
