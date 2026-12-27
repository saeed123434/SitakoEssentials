package com.sitakoessentials.economy;

import com.sitakoessentials.SitakoEssentialsPlugin;
import com.sitakoessentials.database.EssentialsDatabase;
import com.sitakoessentials.database.EssentialsDatabase.BalanceEntry;
import com.sitakoessentials.database.EssentialsDatabase.PlayerProfile;
import com.sitakoessentials.manager.PlayerDataManager;
import com.sitakoessentials.util.TextUtil;

import java.util.List;
import java.util.UUID;

/**
 * Thread-safe SQLite-backed Economy service powering Vault, /bal, /pay, /baltop, and /eco.
 */
public final class EconomyManager {

    private final SitakoEssentialsPlugin plugin;
    private final EssentialsDatabase db;
    private final PlayerDataManager dataManager;

    public EconomyManager(SitakoEssentialsPlugin plugin, EssentialsDatabase db, PlayerDataManager dataManager) {
        this.plugin = plugin;
        this.db = db;
        this.dataManager = dataManager;
    }

    public String getCurrencySymbol() {
        return plugin.getConfig().getString("economy.currency-symbol", "$");
    }

    public String getSingularName() {
        return plugin.getConfig().getString("economy.currency-name-singular", "Dollar");
    }

    public String getPluralName() {
        return plugin.getConfig().getString("economy.currency-name-plural", "Dollars");
    }

    public double getMaxBalance() {
        return plugin.getConfig().getDouble("economy.max-balance", 1_000_000_000_000.0);
    }

    public String format(double amount) {
        return TextUtil.formatMoney(amount, getCurrencySymbol());
    }

    public synchronized boolean hasAccount(UUID uuid) {
        return dataManager.getOrLoadOffline(uuid) != null;
    }

    public synchronized void ensureAccount(UUID uuid, String name) {
        dataManager.getOrCreate(uuid, name);
    }

    public synchronized double getBalance(UUID uuid, String fallbackName) {
        PlayerProfile p = dataManager.getOrCreate(uuid, fallbackName);
        return p.balance();
    }

    public synchronized boolean has(UUID uuid, String fallbackName, double amount) {
        if (amount < 0.0 || !Double.isFinite(amount)) return false;
        return getBalance(uuid, fallbackName) + 1e-6 >= amount;
    }

    public synchronized boolean setBalance(UUID uuid, String name, double newBalance) {
        if (!Double.isFinite(newBalance) || newBalance < 0.0) return false;
        double clamped = Math.min(getMaxBalance(), Math.round(newBalance * 100.0) / 100.0);
        PlayerProfile cur = dataManager.getOrCreate(uuid, name);
        PlayerProfile updated = new PlayerProfile(
                cur.uuid(), name != null ? name : cur.name(), clamped, cur.nickname(),
                cur.tpToggle(), cur.tpAuto(), cur.payToggle(), cur.payConfirm(),
                cur.msgToggle(), cur.socialSpy(), cur.godMode(), cur.flyEnabled(), cur.flyTrail(),
                cur.logoutLocation(), cur.lastLogin(), cur.lastLogout(), cur.lastIp()
        );
        dataManager.saveProfile(updated);
        return true;
    }

    public synchronized boolean deposit(UUID uuid, String name, double amount) {
        if (!Double.isFinite(amount) || amount < 0.0) return false;
        double cur = getBalance(uuid, name);
        return setBalance(uuid, name, cur + amount);
    }

    public synchronized boolean withdraw(UUID uuid, String name, double amount) {
        if (!Double.isFinite(amount) || amount < 0.0) return false;
        double cur = getBalance(uuid, name);
        if (cur + 1e-6 < amount) return false;
        return setBalance(uuid, name, Math.max(0.0, cur - amount));
    }

    public List<BalanceEntry> getTopBalances(int limit, int offset) {
        return db.getTopBalances(limit, offset);
    }

    public double getServerTotalMoney() {
        return db.getTotalEconomyBalance();
    }
}
