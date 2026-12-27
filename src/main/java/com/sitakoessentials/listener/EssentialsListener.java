package com.sitakoessentials.listener;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.teleport.TeleportEngine;
import com.sitakoessentials.util.TextUtil;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

/**
 * Core runtime listeners for SitakoEssentials:
 * - Safe-login flight restore + unread mail alert + last-login/logout tracking
 * - Death location recording for /back
 * - God mode, arrival/fly-off fall-damage grace, PvP combat flight auto-disable
 * - AFK activity detector + Flight Particle Trail scheduler
 */
public final class EssentialsListener implements Listener {

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final PlayerDataManager dataManager;
    private final TeleportEngine teleportEngine;
    private BukkitTask trailTask;
    private BukkitTask afkTask;

    public EssentialsListener(
            SitakoEssentialsPlugin plugin,
            EssentialsDatabase db,
            PlayerDataManager dataManager,
            TeleportEngine teleportEngine
    ) {
        this.plugin = plugin;
        this.db = db;
        this.dataManager = dataManager;
        this.teleportEngine = teleportEngine;
    }

    public void startTasks() {
        // Flight particle trails (every 5 ticks)
        trailTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.getConfig().getBoolean("flight.trails-enabled", true)) return;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.isFlying() || p.getGameMode() == GameMode.SPECTATOR) continue;
                PlayerProfile prof = dataManager.getOrCreate(p.getUniqueId(), p.getName());
                String trail = prof.flyTrail();
                if (trail == null || trail.equalsIgnoreCase("NONE")) continue;
                Particle particle = switch (trail.toUpperCase()) {
                    case "CLOUD" -> Particle.CLOUD;
                    case "SPARKLE" -> Particle.END_ROD;
                    case "EMERALD" -> Particle.VILLAGER_HAPPY;
                    case "SOUL_FLAME" -> Particle.SOUL_FIRE_FLAME;
                    case "CHERRY" -> Particle.CHERRY_LEAVES;
                    case "FLAME" -> Particle.FLAME;
                    default -> null;
                };
                if (particle != null) {
                    p.getWorld().spawnParticle(particle, p.getLocation().add(0, 0.1, 0), 2, 0.25, 0.05, 0.25, 0.01);
                }
            }
        }, 10L, 5L);

        // Auto-AFK check (every 5 seconds)
        afkTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long timeoutSec = plugin.getConfig().getLong("afk.auto-afk-seconds", 300L);
            if (timeoutSec <= 0L) return;
            long now = System.currentTimeMillis();
            boolean actionbar = plugin.getConfig().getBoolean("afk.actionbar-reminder", true);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (dataManager.isAfk(p.getUniqueId())) {
                    if (actionbar) {
                        p.sendActionBar(TextUtil.mm("<yellow><bold>✦ YOU ARE AFK ✦</bold></yellow> <gray>Move or chat to return</gray>"));
                    }
                    continue;
                }
                if (TextUtil.hasPerm(p, "afk.auto.exempt")) continue;
                if ((now - dataManager.getLastActivityMs(p.getUniqueId())) >= timeoutSec * 1000L) {
                    dataManager.setAfk(p, true, null);
                }
            }
        }, 100L, 100L);
    }

    public void stopTasks() {
        if (trailTask != null) {
            trailTask.cancel();
            trailTask = null;
        }
        if (afkTask != null) {
            afkTask.cancel();
            afkTask = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        PlayerProfile cur = dataManager.getOrCreate(p.getUniqueId(), p.getName());
        String ip = p.getAddress() != null && p.getAddress().getAddress() != null
                ? p.getAddress().getAddress().getHostAddress()
                : cur.lastIp();
        PlayerProfile updated = new PlayerProfile(
                cur.uuid(), p.getName(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), System.currentTimeMillis(), cur.lastLogout(), ip
        );
        dataManager.saveProfile(updated);
        dataManager.markActivity(p);

        // Safe-login flight restore (never drop mid-air donors/staff!)
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                if (TextUtil.hasPerm(p, "fly") && (updated.flyEnabled()
                        || (!p.isOnGround() && TextUtil.hasPerm(p, "fly.safelogin")))) {
                    p.setAllowFlight(true);
                    if (!p.isOnGround()) {
                        p.setFlying(true);
                    }
                }
            }
            int unread = db.countUnreadMail(p.getUniqueId());
            if (unread > 0) {
                p.sendMessage(TextUtil.mm(plugin.getPrefix()
                        + "<gold>✉ You have <yellow><bold>" + unread + "</bold></yellow> unread mail message(s)! Type <green>/mail read</green>.</gold>"));
            }
        }, 5L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        teleportEngine.cancelWarmup(p, false);
        PlayerProfile cur = dataManager.getOrCreate(p.getUniqueId(), p.getName());
        boolean wasFlying = p.getAllowFlight() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
        PlayerProfile updated = new PlayerProfile(
                cur.uuid(), p.getName(), cur.balance(), cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), wasFlying, cur.flyTrail(),
                PlayerDataManager.fromBukkitLocation(p.getLocation()), cur.lastLogin(), System.currentTimeMillis(), cur.lastIp()
        );
        dataManager.saveProfile(updated);
        dataManager.evictOnlineOnly(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        teleportEngine.cancelWarmup(p, false);
        teleportEngine.recordBack(p, "DEATH");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockY() != event.getTo().getBlockY()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()) {
            dataManager.markActivity(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (dataManager.isAfk(p.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> dataManager.markActivity(p));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        PlayerProfile prof = dataManager.getOrCreate(p.getUniqueId(), p.getName());
        if (prof.godMode() && TextUtil.hasPerm(p, "god")) {
            event.setCancelled(true);
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && dataManager.hasFallGrace(p.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (plugin.getConfig().getBoolean("teleport.cancel-on-damage", true) && teleportEngine.hasPendingWarmup(p.getUniqueId())) {
            teleportEngine.cancelWarmup(p, true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPvpCombat(EntityDamageByEntityEvent event) {
        if (!plugin.getConfig().getBoolean("flight.disable-on-pvp-combat", true)) return;
        if (!(event.getEntity() instanceof Player victim) || !(event.getDamager() instanceof Player attacker)) return;
        if (victim.equals(attacker)) return;
        int lockSec = Math.max(1, plugin.getConfig().getInt("flight.combat-lock-seconds", 12));
        disableCombatFlight(victim, lockSec);
        disableCombatFlight(attacker, lockSec);
    }

    private void disableCombatFlight(Player p, int lockSec) {
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (TextUtil.hasPerm(p, "fly.combat.bypass")) return;
        dataManager.lockFlightForCombat(p.getUniqueId(), lockSec);
        if (p.getAllowFlight()) {
            p.setFlying(false);
            p.setAllowFlight(false);
            dataManager.grantFallGrace(p.getUniqueId(), 4);
            p.sendMessage(TextUtil.mm(plugin.getPrefix() + "<red>⚔ Flight disabled during PvP combat (" + lockSec + "s)!</red>"));
        }
    }
}
