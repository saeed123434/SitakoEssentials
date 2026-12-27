package com.sitakoessentials.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Adventure MiniMessage, currency shorthand parser, and dual-permission helper.
 */
public final class TextUtil {

    public static final MiniMessage MM = MiniMessage.miniMessage();
    public static final LegacyComponentSerializer LEGACY_AMP = LegacyComponentSerializer.legacyAmpersand();
    private static final DecimalFormatSymbols US = DecimalFormatSymbols.getInstance(Locale.US);

    private TextUtil() {
    }

    public static Component mm(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return MM.deserialize(raw);
    }

    public static Component gui(String raw) {
        return mm(raw).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static String escape(String raw) {
        if (raw == null) return "";
        return raw.replace("<", "\\<");
    }

    /**
     * Checks sitakoessentials.<node> first, with seamless fallback to essentials.<node>
     * (so staff ranks inheriting default's -sitakoessentials.<node> negation while granting
     * essentials.<node> or essentials.<node>.* still resolve accurately!).
     */
    public static boolean hasPerm(CommandSender sender, String node) {
        if (sender == null) return false;
        if (sender.hasPermission("sitakoessentials." + node)) {
            return true;
        }
        return sender.hasPermission("essentials." + node);
    }

    /**
     * Parses money amounts with shorthand suffixes: "500", "10k", "2.5m", "1.2b".
     * Returns NaN if invalid or negative/zero.
     */
    public static double parseAmount(String raw) {
        if (raw == null || raw.isBlank()) return Double.NaN;
        String s = raw.trim().toLowerCase(Locale.ROOT).replace(",", "").replace("$", "");
        if (s.isEmpty()) return Double.NaN;
        double mult = 1.0;
        char last = s.charAt(s.length() - 1);
        if (last == 'k') {
            mult = 1_000.0;
            s = s.substring(0, s.length() - 1);
        } else if (last == 'm') {
            mult = 1_000_000.0;
            s = s.substring(0, s.length() - 1);
        } else if (last == 'b') {
            mult = 1_000_000_000.0;
            s = s.substring(0, s.length() - 1);
        } else if (last == 't') {
            mult = 1_000_000_000_000.0;
            s = s.substring(0, s.length() - 1);
        }
        try {
            double val = Double.parseDouble(s) * mult;
            if (!Double.isFinite(val) || val < 0.0) return Double.NaN;
            return Math.round(val * 100.0) / 100.0;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    public static String formatMoney(double amount, String symbol) {
        if (!Double.isFinite(amount)) amount = 0.0;
        DecimalFormat df = new DecimalFormat("#,##0.##", US);
        return (symbol != null ? symbol : "$") + df.format(amount);
    }

    public static String formatAgo(long epochMs) {
        if (epochMs <= 0L) return "Unknown";
        long secs = Math.max(0L, (System.currentTimeMillis() - epochMs) / 1000L);
        long days = secs / 86400L;
        long hours = (secs % 86400L) / 3600L;
        long mins = (secs % 3600L) / 60L;
        long rem = secs % 60L;
        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0) sb.append(hours).append("h ");
        if (mins > 0) sb.append(mins).append("m ");
        if (sb.length() == 0) sb.append(rem).append("s");
        return sb.toString().trim() + " ago";
    }

    public static boolean isVanished(Player target, CommandSender viewer) {
        if (target == null) return false;
        if (viewer != null && viewer.hasPermission("sitakomoderate.vanish.see")) return false;
        for (var mv : target.getMetadata("vanished")) {
            if (mv.asBoolean()) return true;
        }
        return false;
    }
}
