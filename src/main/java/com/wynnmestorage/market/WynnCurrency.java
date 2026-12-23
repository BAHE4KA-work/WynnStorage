package com.wynnmestorage.market;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/**
 * Wynncraft emerald currency conversion, formatting, and user-input parser.
 * Ported from pet-wynntrade/src/currency.rs:
 *   1 EB  = 64 E
 *   1 LE  = 64 EB = 4,096 E
 *   1 STX = 64 LE = 262,144 E
 */
public final class WynnCurrency {
    public static final long EMERALDS_PER_EB = 64L;
    public static final long EMERALDS_PER_LE = 64L * 64L; // 4,096
    public static final long EMERALDS_PER_STX = 64L * 64L * 64L; // 262,144

    private WynnCurrency() {}

    public static String formatCompact(long emeralds) {
        String sign = emeralds < 0 ? "-" : "";
        double abs = Math.abs((double) emeralds);
        if (abs >= EMERALDS_PER_STX) {
            return String.format(Locale.ROOT, "%s%.2f STX", sign, abs / EMERALDS_PER_STX);
        }
        if (abs >= EMERALDS_PER_LE) {
            double le = abs / EMERALDS_PER_LE;
            return le >= 10.0
                    ? String.format(Locale.ROOT, "%s%.1f LE", sign, le)
                    : String.format(Locale.ROOT, "%s%.2f LE", sign, le);
        }
        if (abs >= EMERALDS_PER_EB) {
            return String.format(Locale.ROOT, "%s%.1f EB", sign, abs / EMERALDS_PER_EB);
        }
        return sign + Math.abs(emeralds) + " E";
    }

    public static String formatDetailed(long emeralds) {
        if (emeralds == 0L) {
            return "0 E";
        }
        String sign = emeralds < 0 ? "-" : "";
        long rem = Math.abs(emeralds);
        long stx = rem / EMERALDS_PER_STX;
        rem %= EMERALDS_PER_STX;
        long le = rem / EMERALDS_PER_LE;
        rem %= EMERALDS_PER_LE;
        long eb = rem / EMERALDS_PER_EB;
        long e = rem % EMERALDS_PER_EB;

        List<String> parts = new ArrayList<>(4);
        if (stx > 0) parts.add(stx + " STX");
        if (le > 0) parts.add(le + " LE");
        if (eb > 0) parts.add(eb + " EB");
        if (e > 0 && stx == 0) parts.add(e + " E");
        return parts.isEmpty() ? "0 E" : sign + String.join(" ", parts);
    }

    /**
     * Parses price inputs like "500000", "1.5stx", "12 le", "1stx 16le 5eb", "2.5k", "1.5m",
     * or Cyrillic abbreviations ("10ле", "2стх", "40еб").
     * Returns empty when blank or invalid.
     */
    public static OptionalLong parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return OptionalLong.empty();
        }
        String trimmed = raw.trim();

        // Fast path: plain integer with optional separators
        StringBuilder digitsOnly = new StringBuilder();
        boolean allDigitSep = true;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c >= '0' && c <= '9') {
                digitsOnly.append(c);
            } else if (c != ' ' && c != '_' && c != ',') {
                allDigitSep = false;
                break;
            }
        }
        if (allDigitSep && !digitsOnly.isEmpty()) {
            try {
                long v = Long.parseLong(digitsOnly.toString());
                return v >= 0 ? OptionalLong.of(v) : OptionalLong.empty();
            } catch (NumberFormatException ignored) {
                return OptionalLong.empty();
            }
        }

        String lower = trimmed.toLowerCase(Locale.ROOT).replace(',', '.');
        int n = lower.length();
        int i = 0;
        double total = 0.0;
        boolean parsedAny = false;

        while (i < n) {
            while (i < n && (Character.isWhitespace(lower.charAt(i)) || lower.charAt(i) == '+' || lower.charAt(i) == '_')) {
                i++;
            }
            if (i >= n) break;

            int numStart = i;
            boolean hasDot = false;
            while (i < n) {
                char c = lower.charAt(i);
                if (c >= '0' && c <= '9') {
                    i++;
                } else if (c == '.' && !hasDot) {
                    hasDot = true;
                    i++;
                } else {
                    break;
                }
            }
            if (i == numStart) {
                return OptionalLong.empty();
            }
            double value;
            try {
                value = Double.parseDouble(lower.substring(numStart, i));
            } catch (NumberFormatException e) {
                return OptionalLong.empty();
            }

            while (i < n && Character.isWhitespace(lower.charAt(i))) {
                i++;
            }
            int unitStart = i;
            while (i < n && Character.isLetter(lower.charAt(i))) {
                i++;
            }
            String unit = lower.substring(unitStart, i);

            double mult = switch (unit) {
                case "", "e", "em", "emerald", "emeralds", "е", "и" -> 1.0;
                case "eb", "еб" -> (double) EMERALDS_PER_EB;
                case "le", "ле" -> (double) EMERALDS_PER_LE;
                case "stx", "stack", "stacks", "стх", "стак" -> (double) EMERALDS_PER_STX;
                case "k", "к" -> 1_000.0;
                case "m", "м" -> 1_000_000.0;
                default -> -1.0;
            };
            if (mult < 0.0) {
                return OptionalLong.empty();
            }

            total += value * mult;
            parsedAny = true;
        }

        if (!parsedAny || !Double.isFinite(total) || total < 0.0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(Math.round(total));
    }
}
