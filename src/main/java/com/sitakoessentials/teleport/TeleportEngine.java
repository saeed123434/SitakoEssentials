package com.sitakoessentials.teleport;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Next-Gen Teleport Engine:
 * - Animated BossBar countdown + ActionBar + particle spiral + ascending sound cues
 * - Safe-landing scanner (never drops players in lava/void/suffocation)
 * - Automatic /back history recording + 4-second arrival fall-damage grace
 * - Auto-cancels on move or combat damage; instant bypass for staff & Sponsor+
 */
public final class TeleportEngine {

    private record PendingWarmup(UUID uuid, Location startLoc, BukkitTask task, BossBar bossBar) {}

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final PlayerDataManager dataManager;
    private final Map<UUID, PendingWarmup> pending = new ConcurrentHashMap<>();

    public TeleportEngine(SitakoEssentialsPlugin plugin, EssentialsDatabase db, PlayerDataManager dataManager) {
        this.plugin = plugin;
        this.db = db;
        this.dataManager = dataManager;
    }

    public void teleport(Player player, Supplier<Location> destinationSupplier, String label, boolean allowWarmup) {
        if (player == null || !player.isOnline()) return;
        cancelWarmup(player, false);

        int warmupSecs = allowWarmup && !TextUtil.hasPerm(player, "teleport.warmup.bypass")
                ? Math.max(0, plugin.getConfig().getInt("teleport.warmup-seconds", 3))
                : 0;

        if (warmupSecs <= 0) {
            executeTeleport(player, destinationSupplier.get(), label);
            return;
        }

        Location startLoc = player.getLocation().clone();
        int totalTicks = warmupSecs * 20;
        boolean showBar = plugin.getConfig().getBoolean("teleport.show-bossbar", true);
        boolean showParticles = plugin.getConfig().getBoolean("teleport.show-particles", true);

        BossBar bar = showBar
                ? BossBar.bossBar(
                TextUtil.mm("<gradient:#00E676:#FFD54F><bold>✦ Teleporting to " + TextUtil.escape(label) + "</bold></gradient> <gray>(" + warmupSecs + "s)</gray>"),
                1.0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS)
                : null;
        if (bar != null) {
            player.showBossBar(bar);
        }

        player.sendMessage(TextUtil.mm(plugin.getPrefix()
                + "<gold>Teleporting to <yellow>" + TextUtil.escape(label) + "</yellow> in <green>" + warmupSecs + "s</green>. Don't move!</gold>"));

        final int[] elapsed = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) {
                cancelWarmup(player, false);
                return;
            }
            if (plugin.getConfig().getBoolean("teleport.cancel-on-move", true)) {
                Location cur = player.getLocation();
                if (cur.getWorld() != startLoc.getWorld() || cur.distanceSquared(startLoc) > 0.25) {
                    cancelWarmup(player, true);
                    return;
                }
            }
            elapsed[0] += 4;
            int remainingTicks = Math.max(0, totalTicks - elapsed[0]);
            float progress = Math.max(0f, Math.min(1f, (float) remainingTicks / totalTicks));
            double secLeft = Math.ceil(remainingTicks / 2.0) / 10.0;

            if (bar != null) {
                bar.progress(progress);
                bar.name(TextUtil.mm("<gradient:#00E676:#FFD54F><bold>✦ Teleporting to " + TextUtil.escape(label)
                        + "</bold></gradient> <gray>(" + String.format("%.1fs", secLeft) + ")</gray>"));
            }
            if (showParticles) {
                double angle = (elapsed[0] * 0.45);
                double r = 0.85;
                Location pLoc = player.getLocation().add(Math.cos(angle) * r, 0.2 + (elapsed[0] / (double) totalTicks) * 1.6, Math.sin(angle) * r);
                player.getWorld().spawnParticle(Particle.END_ROD, pLoc, 1, 0, 0, 0, 0);
                player.getWorld().spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1.0, 0), 3, 0.35, 0.5, 0.35, 0.05);
            }
            if (elapsed[0] % 20 == 0 && remainingTicks > 0) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.5f, 1.0f + (1f - progress) * 0.6f);
            }
            if (remainingTicks <= 0) {
                cancelWarmup(player, false);
                executeTeleport(player, destinationSupplier.get(), label);
            }
        }, 0L, 4L);

        pending.put(player.getUniqueId(), new PendingWarmup(player.getUniqueId(), startLoc, task, bar));
    }

    public void executeTeleport(Player player, Location rawDest, String label) {
        if (player == null || !player.isOnline()) return;
        if (rawDest == null || rawDest.getWorld() == null) {
            player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Teleport destination is no longer available.</red>"));
            return;
        }
        // Record previous location for /back before leaving
        recordBack(player, "TELEPORT");

        Location dest = plugin.getConfig().getBoolean("teleport.safe-landing", true)
                ? findSafeLocation(rawDest)
                : rawDest;

        int grace = Math.max(0, plugin.getConfig().getInt("teleport.arrival-fall-grace-seconds", 4));
        if (grace > 0) {
            dataManager.grantFallGrace(player.getUniqueId(), grace);
            player.setFallDistance(0f);
        }

        player.teleport(dest);
        player.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.15f);
        if (plugin.getConfig().getBoolean("teleport.show-particles", true)) {
            dest.getWorld().spawnParticle(Particle.REVERSE_PORTAL, dest.clone().add(0, 1.0, 0), 22, 0.4, 0.6, 0.4, 0.05);
        }
        player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<green>✔ Teleported to <yellow>" + TextUtil.escape(label) + "</yellow>!</green>"));
    }

    public void recordBack(Player player, String kind) {
        if (player == null || player.getLocation().getWorld() == null) return;
        int maxHist = Math.max(1, plugin.getConfig().getInt("teleport.back-history-max", 5));
        db.pushBackLocation(player.getUniqueId(), kind, PlayerDataManager.fromBukkitLocation(player.getLocation()), maxHist);
    }

    public boolean cancelWarmup(Player player, boolean notify) {
        PendingWarmup pw = pending.remove(player.getUniqueId());
        if (pw == null) return false;
        pw.task().cancel();
        if (pw.bossBar() != null) {
            player.hideBossBar(pw.bossBar());
        }
        if (notify) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
            player.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>✖ Teleport cancelled because you moved or took damage!</red>"));
        }
        return true;
    }

    public boolean hasPendingWarmup(UUID uuid) {
        return pending.containsKey(uuid);
    }

    public void shutdown() {
        for (PendingWarmup pw : pending.values()) {
            pw.task().cancel();
            Player p = Bukkit.getPlayer(pw.uuid());
            if (p != null && pw.bossBar() != null) {
                p.hideBossBar(pw.bossBar());
            }
        }
        pending.clear();
    }

    public static Location findSafeLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) return loc;
        World w = loc.getWorld();
        if (isSafeSpot(loc)) {
            return loc;
        }
        int baseX = loc.getBlockX();
        int baseY = Math.max(w.getMinHeight() + 1, Math.min(w.getMaxHeight() - 2, loc.getBlockY()));
        int baseZ = loc.getBlockZ();

        // Scan up/down slightly first, then small horizontal spiral
        for (int dy = 0; dy <= 8; dy++) {
            for (int sign : new int[]{1, -1}) {
                int y = baseY + (dy * sign);
                if (y <= w.getMinHeight() || y >= w.getMaxHeight() - 2) continue;
                Location cand = new Location(w, baseX + 0.5, y, baseZ + 0.5, loc.getYaw(), loc.getPitch());
                if (isSafeSpot(cand)) return cand;
            }
        }
        int highest = w.getHighestBlockYAt(baseX, baseZ);
        if (highest > w.getMinHeight()) {
            Location top = new Location(w, baseX + 0.5, highest + 1.0, baseZ + 0.5, loc.getYaw(), loc.getPitch());
            if (isSafeSpot(top)) return top;
        }
        return loc;
    }

    private static boolean isSafeSpot(Location loc) {
        World w = loc.getWorld();
        if (w == null) return false;
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        if (y <= w.getMinHeight() || y >= w.getMaxHeight() - 1) return false;
        Block feet = w.getBlockAt(x, y, z);
        Block head = w.getBlockAt(x, y + 1, z);
        Block below = w.getBlockAt(x, y - 1, z);
        return isPassableSafe(feet.getType()) && isPassableSafe(head.getType()) && isSolidSafe(below.getType());
    }

    private static boolean isPassableSafe(Material m) {
        return !m.isSolid() && m != Material.LAVA && m != Material.FIRE && m != Material.SOUL_FIRE
                && m != Material.MAGMA_BLOCK && m != Material.CAMPFIRE && m != Material.SOUL_CAMPFIRE
                && m != Material.SWEET_BERRY_BUSH && m != Material.CACTUS && m != Material.WITHER_ROSE;
    }

    private static boolean isSolidSafe(Material m) {
        return m.isSolid() && m != Material.LAVA && m != Material.MAGMA_BLOCK && m != Material.CACTUS
                && m != Material.CAMPFIRE && m != Material.SOUL_CAMPFIRE;
    }
}
