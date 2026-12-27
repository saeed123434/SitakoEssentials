package com.sitakoessentials.migration;

import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.database.EssentialsDatabase.StoredLocation;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Automatically imports existing EssentialsX userdata (balances, homes, toggles, logout/last locations, IPs),
 * warps/*.yml, and worth.yml into SitakoEssentials SQLite so zero player data is lost after removing Essentials!
 */
public final class EssentialsMigrator {

    public record MigrationResult(int players, int homes, int warps, int worthItems) {}

    private EssentialsMigrator() {
    }

    public static MigrationResult migrate(File essentialsDir, EssentialsDatabase db, Logger logger, boolean force) {
        if (essentialsDir == null || !essentialsDir.isDirectory()) {
            return new MigrationResult(0, 0, 0, 0);
        }
        if (!force && "done".equalsIgnoreCase(db.getMeta("essentials_migrated"))) {
            return new MigrationResult(0, 0, 0, 0);
        }

        int playersCount = 0;
        int homesCount = 0;
        int warpsCount = 0;
        int worthCount = 0;

        // 1. Userdata (*.yml)
        File userdataDir = new File(essentialsDir, "userdata");
        if (userdataDir.isDirectory()) {
            File[] files = userdataDir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
            if (files != null) {
                for (File f : files) {
                    String base = f.getName().substring(0, f.getName().length() - 4);
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(base);
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    try {
                        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
                        String name = yml.getString("last-account-name", base);
                        double money = parseDoubleSafe(yml.get("money"), 0.0);
                        String nick = yml.getString("nickname", null);
                        boolean tpEnabled = yml.getBoolean("teleportenabled", true);
                        boolean tpAuto = yml.getBoolean("teleportauto", false);
                        boolean payEnabled = yml.getBoolean("accepting-pay", true);
                        boolean godMode = yml.getBoolean("godmode", false);
                        boolean socialSpy = yml.getBoolean("socialspy", false);
                        String ip = yml.getString("ip-address", null);
                        long lastLogin = yml.getLong("timestamps.login", 0L);
                        long lastLogout = yml.getLong("timestamps.logout", 0L);

                        StoredLocation logoutLoc = readEssLocation(yml.getConfigurationSection("logoutlocation"));
                        StoredLocation lastLoc = readEssLocation(yml.getConfigurationSection("lastlocation"));

                        PlayerProfile existing = db.loadPlayer(uuid);
                        if (existing == null || force) {
                            PlayerProfile profile = new PlayerProfile(
                                    uuid, name, money, nick, tpEnabled, tpAuto, payEnabled, true,
                                    true, socialSpy, godMode, false, "NONE", logoutLoc, lastLogin, lastLogout, ip
                            );
                            db.savePlayer(profile);
                            playersCount++;
                        }
                        if (lastLoc != null) {
                            db.pushBackLocation(uuid, "TELEPORT", lastLoc, 5);
                        }

                        ConfigurationSection homesSec = yml.getConfigurationSection("homes");
                        if (homesSec != null) {
                            for (String homeKey : homesSec.getKeys(false)) {
                                StoredLocation hLoc = readEssLocation(homesSec.getConfigurationSection(homeKey));
                                if (hLoc != null) {
                                    db.saveHome(uuid, homeKey, hLoc, "RED_BED");
                                    homesCount++;
                                }
                            }
                        }
                    } catch (Throwable t) {
                        if (logger != null) {
                            logger.warning("Skipped malformed Essentials userdata file " + f.getName() + ": " + t.getMessage());
                        }
                    }
                }
            }
        }

        // 2. Warps (warps/*.yml)
        File warpsDir = new File(essentialsDir, "warps");
        if (warpsDir.isDirectory()) {
            File[] warpFiles = warpsDir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
            if (warpFiles != null) {
                for (File wf : warpFiles) {
                    try {
                        YamlConfiguration yml = YamlConfiguration.loadConfiguration(wf);
                        String warpName = yml.getString("name", wf.getName().substring(0, wf.getName().length() - 4));
                        StoredLocation loc = readEssLocation(yml);
                        if (loc != null && warpName != null && !warpName.isBlank()) {
                            db.saveWarp(warpName, loc, "EssentialsImport");
                            warpsCount++;
                        }
                    } catch (Throwable t) {
                        if (logger != null) {
                            logger.warning("Skipped malformed warp file " + wf.getName() + ": " + t.getMessage());
                        }
                    }
                }
            }
        }

        // 3. Worth (worth.yml)
        File worthFile = new File(essentialsDir, "worth.yml");
        if (worthFile.isFile()) {
            try {
                YamlConfiguration yml = YamlConfiguration.loadConfiguration(worthFile);
                ConfigurationSection sec = yml.getConfigurationSection("worth");
                if (sec != null) {
                    for (String matKey : sec.getKeys(false)) {
                        double price = parseDoubleSafe(sec.get(matKey), -1.0);
                        if (price > 0.0) {
                            db.setWorth(matKey.toUpperCase(Locale.ROOT), price);
                            worthCount++;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        db.setMeta("essentials_migrated", "done");
        if (logger != null && (playersCount > 0 || homesCount > 0 || warpsCount > 0 || worthCount > 0)) {
            logger.info("Auto-migrated from Essentials -> " + playersCount + " players, "
                    + homesCount + " homes, " + warpsCount + " warps, " + worthCount + " worth prices!");
        }
        return new MigrationResult(playersCount, homesCount, warpsCount, worthCount);
    }

    private static StoredLocation readEssLocation(ConfigurationSection sec) {
        if (sec == null) return null;
        String world = sec.getString("world-name");
        if (world == null || world.isBlank()) {
            world = sec.getString("world");
        }
        if (world == null || world.isBlank()) return null;
        return new StoredLocation(
                world,
                sec.getDouble("x"),
                sec.getDouble("y"),
                sec.getDouble("z"),
                (float) sec.getDouble("yaw"),
                (float) sec.getDouble("pitch")
        );
    }

    private static double parseDoubleSafe(Object obj, double def) {
        if (obj == null) return def;
        if (obj instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(obj.toString().trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
