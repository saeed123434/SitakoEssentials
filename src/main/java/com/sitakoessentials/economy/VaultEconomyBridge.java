package com.sitakoessentials.economy;

import com.sitakoessentials.SitakoEssentialsPlugin;
import net.milkbowl.vault.economy.AbstractEconomy;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

import java.util.Collections;
import java.util.List;

/**
 * Lazy-loaded Vault Economy bridge so ShopGUIPlus, AuctionMaster, DonutSell, Jobs, BountyHunters,
 * SitakoRanks {balance}, and TradeSystem work 100% seamlessly after removing EssentialsX!
 */
public final class VaultEconomyBridge {

    private Object provider;

    public void register(SitakoEssentialsPlugin plugin, EconomyManager eco) {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            plugin.getLogger().info("Vault not detected — running SitakoEssentials Economy in standalone mode.");
            return;
        }
        try {
            SitakoVaultEconomy impl = new SitakoVaultEconomy(eco);
            Bukkit.getServicesManager().register(Economy.class, impl, plugin, ServicePriority.Highest);
            this.provider = impl;
            plugin.getLogger().info("Registered SitakoEssentials as Vault Economy provider (ServicePriority.Highest)!");
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not register Vault Economy provider: " + t.getMessage());
        }
    }

    public void unregister() {
        if (provider == null) return;
        try {
            Bukkit.getServicesManager().unregister(Economy.class, provider);
            provider = null;
        } catch (Throwable ignored) {
        }
    }

    private static final class SitakoVaultEconomy extends AbstractEconomy {

        private final EconomyManager eco;

        SitakoVaultEconomy(EconomyManager eco) {
            this.eco = eco;
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String getName() {
            return "SitakoEssentials";
        }

        @Override
        public boolean hasBankSupport() {
            return false;
        }

        @Override
        public int fractionalDigits() {
            return 2;
        }

        @Override
        public String format(double amount) {
            return eco.format(amount);
        }

        @Override
        public String currencyNamePlural() {
            return eco.getPluralName();
        }

        @Override
        public String currencyNameSingular() {
            return eco.getSingularName();
        }

        private OfflinePlayer resolve(String playerName) {
            var online = Bukkit.getPlayerExact(playerName);
            return online != null ? online : Bukkit.getOfflinePlayer(playerName);
        }

        @Override
        public boolean hasAccount(OfflinePlayer player) {
            if (player == null) return false;
            eco.ensureAccount(player.getUniqueId(), player.getName());
            return true;
        }

        @Override
        public boolean hasAccount(String playerName) {
            return hasAccount(resolve(playerName));
        }

        @Override
        public boolean hasAccount(OfflinePlayer player, String worldName) {
            return hasAccount(player);
        }

        @Override
        public boolean hasAccount(String playerName, String worldName) {
            return hasAccount(playerName);
        }

        @Override
        public double getBalance(OfflinePlayer player) {
            return player == null ? 0.0 : eco.getBalance(player.getUniqueId(), player.getName());
        }

        @Override
        public double getBalance(String playerName) {
            return getBalance(resolve(playerName));
        }

        @Override
        public double getBalance(OfflinePlayer player, String world) {
            return getBalance(player);
        }

        @Override
        public double getBalance(String playerName, String world) {
            return getBalance(playerName);
        }

        @Override
        public boolean has(OfflinePlayer player, double amount) {
            return player != null && eco.has(player.getUniqueId(), player.getName(), amount);
        }

        @Override
        public boolean has(String playerName, double amount) {
            return has(resolve(playerName), amount);
        }

        @Override
        public boolean has(OfflinePlayer player, String worldName, double amount) {
            return has(player, amount);
        }

        @Override
        public boolean has(String playerName, String worldName, double amount) {
            return has(playerName, amount);
        }

        @Override
        public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
            if (player == null) return new EconomyResponse(0, 0, ResponseType.FAILURE, "Null player");
            if (amount < 0) return new EconomyResponse(0, getBalance(player), ResponseType.FAILURE, "Cannot withdraw negative");
            if (!eco.withdraw(player.getUniqueId(), player.getName(), amount)) {
                return new EconomyResponse(0, getBalance(player), ResponseType.FAILURE, "Insufficient funds");
            }
            return new EconomyResponse(amount, getBalance(player), ResponseType.SUCCESS, "");
        }

        @Override
        public EconomyResponse withdrawPlayer(String playerName, double amount) {
            return withdrawPlayer(resolve(playerName), amount);
        }

        @Override
        public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) {
            return withdrawPlayer(player, amount);
        }

        @Override
        public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) {
            return withdrawPlayer(playerName, amount);
        }

        @Override
        public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
            if (player == null) return new EconomyResponse(0, 0, ResponseType.FAILURE, "Null player");
            if (amount < 0) return new EconomyResponse(0, getBalance(player), ResponseType.FAILURE, "Cannot deposit negative");
            eco.deposit(player.getUniqueId(), player.getName(), amount);
            return new EconomyResponse(amount, getBalance(player), ResponseType.SUCCESS, "");
        }

        @Override
        public EconomyResponse depositPlayer(String playerName, double amount) {
            return depositPlayer(resolve(playerName), amount);
        }

        @Override
        public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) {
            return depositPlayer(player, amount);
        }

        @Override
        public EconomyResponse depositPlayer(String playerName, String worldName, double amount) {
            return depositPlayer(playerName, amount);
        }

        @Override
        public boolean createPlayerAccount(OfflinePlayer player) {
            if (player == null) return false;
            eco.ensureAccount(player.getUniqueId(), player.getName());
            return true;
        }

        @Override
        public boolean createPlayerAccount(String playerName) {
            return createPlayerAccount(resolve(playerName));
        }

        @Override
        public boolean createPlayerAccount(OfflinePlayer player, String worldName) {
            return createPlayerAccount(player);
        }

        @Override
        public boolean createPlayerAccount(String playerName, String worldName) {
            return createPlayerAccount(playerName);
        }

        @Override
        public EconomyResponse createBank(String name, String player) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse deleteBank(String name) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse bankBalance(String name) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse bankHas(String name, double amount) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse bankWithdraw(String name, double amount) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse bankDeposit(String name, double amount) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse isBankOwner(String name, String playerName) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public EconomyResponse isBankMember(String name, String playerName) {
            return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "No bank support");
        }

        @Override
        public List<String> getBanks() {
            return Collections.emptyList();
        }
    }
}
