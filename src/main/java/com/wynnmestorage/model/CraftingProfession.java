package com.wynnmestorage.model;

import com.wynnmestorage.util.Loc;
import java.util.Locale;

/**
 * The 8 Wynncraft crafting professions usable by Crafting Ingredients.
 */
public enum CraftingProfession {
    ALCHEMISM("alchemism", "wynnmestorage.prof.alchemism", "Alchemism", "Alch"),
    ARMOURING("armouring", "wynnmestorage.prof.armouring", "Armouring", "Armr"),
    COOKING("cooking", "wynnmestorage.prof.cooking", "Cooking", "Cook"),
    JEWELING("jeweling", "wynnmestorage.prof.jeweling", "Jeweling", "Jewel"),
    SCRIBING("scribing", "wynnmestorage.prof.scribing", "Scribing", "Scrib"),
    TAILORING("tailoring", "wynnmestorage.prof.tailoring", "Tailoring", "Tail"),
    WEAPONSMITHING("weaponsmithing", "wynnmestorage.prof.weaponsmithing", "Weaponsmithing", "Weap"),
    WOODWORKING("woodworking", "wynnmestorage.prof.woodworking", "Woodworking", "Wood");

    private final String id;
    private final String translationKey;
    private final String fallbackLabel;
    private final String shortFallback;

    CraftingProfession(String id, String translationKey, String fallbackLabel, String shortFallback) {
        this.id = id;
        this.translationKey = translationKey;
        this.fallbackLabel = fallbackLabel;
        this.shortFallback = shortFallback;
    }

    public String id() {
        return id;
    }

    public String label() {
        return Loc.trOr(translationKey, fallbackLabel);
    }

    public static CraftingProfession fromToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String t = raw.trim().toLowerCase(Locale.ROOT);
        for (CraftingProfession p : values()) {
            if (p.id.equals(t) || p.fallbackLabel.toLowerCase(Locale.ROOT).equals(t)) {
                return p;
            }
        }
        // Prefix & common Russian aliases
        return switch (t) {
            case "alch", "алхимия", "алх" -> ALCHEMISM;
            case "armour", "armor", "armr", "бронник", "броня" -> ARMOURING;
            case "cook", "кулинария", "готовка", "еда" -> COOKING;
            case "jewel", "jewelling", "ювелирка", "ювелир" -> JEWELING;
            case "scrib", "scribe", "писарь", "свитки" -> SCRIBING;
            case "tailor", "tail", "портной", "шитьё" -> TAILORING;
            case "weapon", "weap", "weaponsmith", "оружейник" -> WEAPONSMITHING;
            case "wood", "woodwork", "столяр", "дерево" -> WOODWORKING;
            default -> {
                for (CraftingProfession p : values()) {
                    if (p.id.startsWith(t) && t.length() >= 3) {
                        yield p;
                    }
                }
                yield null;
            }
        };
    }
}
