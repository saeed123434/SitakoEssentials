package com.sitakoessentials;

import com.sitakoessentials.command.BackAndWarpCommands;
import com.sitakoessentials.command.DonorPerkCommands;
import com.sitakoessentials.command.EconomyCommands;
import com.sitakoessentials.command.HomeCommands;
import com.sitakoessentials.command.MovementCommands;
import com.sitakoessentials.command.SocialCommands;
import com.sitakoessentials.command.TpaCommands;
import com.sitakoessentials.command.UtilityAndAdminCommands;
import com.sitakoessentials.command.VaultCommand;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.economy.EconomyManager;
import com.sitakoessentials.economy.VaultEconomyBridge;
import com.sitakoessentials.gui.EssentialsGuiManager;
import com.sitakoessentials.listener.EssentialsListener;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.migration.EssentialsMigrator;
import com.sitakoessentials.teleport.TeleportEngine;
import com.sitakoessentials.teleport.TpaManager;
import com.sitakoessentials.vault.VaultManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.logging.Level;

/**
 * Main entrypoint for SitakoEssentials (Paper 1.20.1 / Java 17).
 */
public final class SitakoEssentialsPlugin extends JavaPlugin {

    private EssentialsDatabase database;
    private PlayerDataManager playerDataManager;
    private EconomyManager economyManager;
    private VaultEconomyBridge vaultEconomyBridge;
    private TeleportEngine teleportEngine;
    private TpaManager tpaManager;
    private EssentialsGuiManager guiManager;
    private EssentialsListener listener;
    private VaultManager vaultManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        database = new EssentialsDatabase(new File(getDataFolder(), "sitakoessentials.db"), getLogger());
        try {
            database.init();
        } catch (SQLException e) {
            getLogger().log(Level.SEVERE, "Failed to initialize SQLite database! Disabling SitakoEssentials.", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // Auto-migrate existing plugins/Essentials/ userdata (balances + homes + warps + worth) once!
        if (getConfig().getBoolean("migration.auto-migrate-on-startup", true)) {
            File essDir = new File(getDataFolder(), getConfig().getString("migration.essentials-folder", "../Essentials"));
            EssentialsMigrator.migrate(essDir, database, getLogger(), false);
        }

        playerDataManager = new PlayerDataManager(this, database);
        economyManager = new EconomyManager(this, database, playerDataManager);
        vaultEconomyBridge = new VaultEconomyBridge();
        vaultEconomyBridge.register(this, economyManager);

        teleportEngine = new TeleportEngine(this, database, playerDataManager);
        tpaManager = new TpaManager(this, playerDataManager, teleportEngine);
        guiManager = new EssentialsGuiManager(this, database);
        listener = new EssentialsListener(this, database, playerDataManager, teleportEngine);
        vaultManager = new VaultManager(this, database);
        DonorPerkCommands donorCmds = new DonorPerkCommands(this);

        Bukkit.getPluginManager().registerEvents(guiManager, this);
        Bukkit.getPluginManager().registerEvents(listener, this);
        Bukkit.getPluginManager().registerEvents(vaultManager, this);
        Bukkit.getPluginManager().registerEvents(donorCmds, this);
        listener.startTasks();

        // Register all command suites cleanly
        TpaCommands tpaCmds = new TpaCommands(this, tpaManager, playerDataManager);
        registerAll(tpaCmds, "tpa", "tpahere", "tpaall", "tpaccept", "tpdeny", "tpacancel", "tptoggle", "tpauto");

        HomeCommands homeCmds = new HomeCommands(this, database);
        registerAll(homeCmds, "home", "homes", "sethome", "delhome", "renamehome");

        BackAndWarpCommands backWarpCmds = new BackAndWarpCommands(this, database);
        registerAll(backWarpCmds, "back", "backgui", "ewarp", "setwarp", "delwarp", "warplist");

        MovementCommands moveCmds = new MovementCommands(this, playerDataManager);
        registerAll(moveCmds, "fly", "speed", "god", "top", "bottom", "jump", "tp", "tphere", "tppos", "tpall", "tpoffline", "world");

        EconomyCommands ecoCmds = new EconomyCommands(this, economyManager, playerDataManager, database);
        registerAll(ecoCmds, "bal", "pay", "paytoggle", "payconfirm", "baltop", "eco", "worth", "setworth");

        SocialCommands socialCmds = new SocialCommands(this, database, playerDataManager);
        registerAll(socialCmds, "msg", "r", "msgtoggle", "socialspy", "afk", "nick", "mail", "seen", "whois", "ping", "list", "suicide", "rules");

        UtilityAndAdminCommands utilCmds = new UtilityAndAdminCommands(this);
        registerAll(utilCmds, "repair", "trash", "workbench", "anvil", "loom", "grindstone", "stonecutter",
                "smithingtable", "cartographytable", "ext", "ptime", "pweather", "clearinventory",
                "gamemode", "gmc", "gms", "gma", "gmsp", "day", "night", "time", "weather", "sun",
                "rain", "thunder", "exp", "enchant", "give", "sitakoessentials");

        registerAll(donorCmds, "heal", "feed", "enderchest", "hat", "condense", "near",
                "nightvision", "smelt", "rest", "head", "invsee");

        VaultCommand vaultCmd = new VaultCommand(this, vaultManager);
        registerAll(vaultCmd, "pv");

        getLogger().info("SitakoEssentials v" + getDescription().getVersion() + " enabled! Players in DB: "
                + database.getPlayerCount() + ", Warps: " + database.listWarps().size());
    }

    @Override
    public void onDisable() {
        if (listener != null) listener.stopTasks();
        if (vaultManager != null) vaultManager.shutdown();
        if (teleportEngine != null) teleportEngine.shutdown();
        if (vaultEconomyBridge != null) vaultEconomyBridge.unregister();
        if (database != null) database.close();
        getLogger().info("SitakoEssentials disabled cleanly.");
    }

    private void registerAll(CommandExecutor exec, String... names) {
        for (String name : names) {
            PluginCommand cmd = getCommand(name);
            if (cmd == null) {
                getLogger().warning("Command '" + name + "' missing from plugin.yml!");
                continue;
            }
            cmd.setExecutor(exec);
            if (exec instanceof TabCompleter tc) {
                cmd.setTabCompleter(tc);
            }
        }
    }

    public String getPrefix() {
        return getConfig().getString("prefix", "<dark_gray>[<green>Sitako</green>]</dark_gray> ");
    }

    public EssentialsDatabase getDatabase() {
        return database;
    }

    public PlayerDataManager getPlayerDataManager() {
        return playerDataManager;
    }

    public EconomyManager getEconomyManager() {
        return economyManager;
    }

    public TeleportEngine getTeleportEngine() {
        return teleportEngine;
    }

    public TpaManager getTpaManager() {
        return tpaManager;
    }

    public EssentialsGuiManager getGuiManager() {
        return guiManager;
    }

    public VaultManager getVaultManager() {
        return vaultManager;
    }
}
