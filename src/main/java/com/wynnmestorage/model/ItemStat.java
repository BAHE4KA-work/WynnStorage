package com.wynnmestorage.model;

import java.util.Locale;

/**
 * Represents either an existing identification/stat on gear/consumables (minValue == maxValue)
 * OR a resulting crafting stat / modifier on a Crafting Ingredient (minValue .. maxValue).
 */
public record ItemStat(
        String displayName,
        String normalizedName,
        String apiName,
        int minValue,
        int maxValue,
        String unit) {

    public static ItemStat of(String displayName, String apiName, int minValue, int maxValue, String unit) {
        String safeDisplay = displayName == null ? "" : displayName.trim();
        String safeApi = apiName == null ? "" : apiName.trim();
        int lo = Math.min(minValue, maxValue);
        int hi = Math.max(minValue, maxValue);
        return new ItemStat(
                safeDisplay,
                safeDisplay.toLowerCase(Locale.ROOT),
                safeApi.toLowerCase(Locale.ROOT),
                lo,
                hi,
                unit == null ? "RAW" : unit);
    }

    public static ItemStat single(String displayName, int value, String unit) {
        return of(displayName, "", value, value, unit);
    }

    /**
     * Checks whether this stat matches a user stat query (supports substring, apiName,
     * and common Wynncraft/Russian stat aliases like "ws", "sd", "xp", "mr", "прочность").
     */
    public boolean matchesQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return false;
        }
        String q = rawQuery.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
        if (normalizedName.contains(q) || (!apiName.isEmpty() && apiName.contains(q.replace(" ", "")))) {
            return true;
        }
        String canonical = expandAlias(q);
        if (canonical != null) {
            return normalizedName.contains(canonical)
                    || (!apiName.isEmpty() && apiName.contains(canonical.replace(" ", "")));
        }
        return false;
    }

    /**
     * Checks whether this stat's value (or resulting ingredient roll range [minValue..maxValue])
     * satisfies optional [minReq..maxReq] bounds.
     * For ranges (ingredients), returns true if the range overlaps [minReq..maxReq] (i.e. maxValue >= minReq and minValue <= maxReq),
     * matching pet-wynntrade's intuitive ingredient stat filtering.
     */
    public boolean matchesRange(Integer minReq, Integer maxReq) {
        if (minReq != null && maxValue < minReq) {
            return false;
        }
        if (maxReq != null && minValue > maxReq) {
            return false;
        }
        return true;
    }

    public String formatValue() {
        if (minValue == maxValue) {
            return formatOne(maxValue);
        }
        return formatOne(minValue) + ".." + formatOne(maxValue);
    }

    private String formatOne(int v) {
        String sign = v > 0 ? "+" : "";
        return switch (unit) {
            case "PERCENT" -> sign + v + "%";
            case "PER_5_S" -> sign + v + "/5s";
            case "PER_3_S" -> sign + v + "/3s";
            case "SECONDS" -> sign + v + "s";
            case "TIER" -> sign + v + " tier";
            default -> sign + v;
        };
    }

    private static String expandAlias(String q) {
        return switch (q) {
            case "ws", "скорость бега", "скорость" -> "walk speed";
            case "sd", "урон спеллов", "спелл" -> "spell damage";
            case "md", "main attack", "урон атаки" -> "main attack damage";
            case "mr", "мана реген" -> "mana regen";
            case "ms", "мана стил" -> "mana steal";
            case "ls", "лайф стил", "вампиризм" -> "life steal";
            case "hr", "хп реген", "реген хп" -> "health regen";
            case "hp", "хп", "здоровье" -> "health";
            case "xp", "опыт", "xp bonus" -> "combat experience";
            case "gxp", "gathering xp", "опыт сбора" -> "gathering";
            case "gs", "gathering speed", "скорость сбора" -> "gathering speed";
            case "lb", "лут бонус" -> "loot bonus";
            case "lq", "качество лута" -> "loot quality";
            case "яд" -> "poison";
            case "прочность", "dura", "dur" -> "durability";
            case "длительность", "длител" -> "duration";
            case "заряды", "заряд" -> "charges";
            case "эффективность", "eff", "соседние" -> "touching";
            case "слева" -> "pos left";
            case "справа" -> "pos right";
            case "сверху" -> "pos above";
            case "снизу" -> "pos under";
            case "сила", "str" -> "strength";
            case "ловкость", "dex" -> "dexterity";
            case "интеллект", "int" -> "intelligence";
            case "защита", "def" -> "defence";
            case "проворство", "agi" -> "agility";
            default -> null;
        };
    }
}
