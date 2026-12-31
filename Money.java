package me.reinforce;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Kept separate so the plugin still loads without Vault. */
final class Money {
    enum Result { PAID, TOO_POOR, NO_ECONOMY }

    static Result charge(Player p, double cost) {
        if (cost <= 0) return Result.PAID;
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) return Result.NO_ECONOMY;
        var provider = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (provider == null) return Result.NO_ECONOMY;
        Economy economy = provider.getProvider();
        if (!economy.has(p, cost)) return Result.TOO_POOR;
        return economy.withdrawPlayer(p, cost).transactionSuccess() ? Result.PAID : Result.TOO_POOR;
    }
}
