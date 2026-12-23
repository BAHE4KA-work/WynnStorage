package com.wynnmestorage.model;

import com.wynnmestorage.bank.ComponentStyleUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Classifies Wynncraft 2.1 / 2026 (and legacy) items from their hover name RGB color,
 * tooltip emblem font glyph, profession tier color glyphs, TOOLTIP_STYLE, and lore text.
 */
public final class ItemClassifier {
    // Wynncraft 2.1 exact item name RGB colors (from IngredientAnnotator / MaterialAnnotator / TeleportScrollAnnotator)
    public static final int COLOR_INGREDIENT = 0x20AA20;
    public static final int COLOR_MATERIAL = 0x3CB0E6;
    public static final int COLOR_TELEPORT_SCROLL = 0x8193FF;

    // Wynncraft 2.1 tooltip/emblem/sprite normalized glyph codes (from GearType)
    public static final char EMBLEM_HELMET = '\uE000';
    public static final char EMBLEM_CHESTPLATE = '\uE001';
    public static final char EMBLEM_LEGGINGS = '\uE002';
    public static final char EMBLEM_BOOTS = '\uE003';
    public static final char EMBLEM_BOW = '\uE004';
    public static final char EMBLEM_DAGGER = '\uE005';
    public static final char EMBLEM_WAND = '\uE006';
    public static final char EMBLEM_RELIK = '\uE007';
    public static final char EMBLEM_SPEAR = '\uE008';
    public static final char EMBLEM_RING = '\uE014';
    public static final char EMBLEM_BRACELET = '\uE015';
    public static final char EMBLEM_NECKLACE = '\uE016';
    public static final char EMBLEM_TOME = '\uE028';
    public static final char EMBLEM_CHARM = '\uE031';

    private static final Pattern LEVEL_COMBAT_PREFIX =
            Pattern.compile("(\\d+)\\s+combat\\s+level\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_COMBAT_MODERN =
            Pattern.compile("combat\\s+level\\D*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_CRAFTING_PREFIX =
            Pattern.compile("(\\d+)\\s+crafting\\s+level\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_CRAFTING_SUFFIX =
            Pattern.compile("crafting\\s+level\\D*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_RANGE =
            Pattern.compile("(\\d+)\\s*-\\s*(\\d+)\\s+level\\s+range", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_PROFESSION_PREFIX = Pattern.compile(
            "(\\d+)\\s+(?:woodcutting|mining|farming|fishing|alchemism|armouring|cooking|jeweling|scribing|tailoring|weaponsmithing|woodworking|profession)\\s*(?:level|lv\\.?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_PROFESSION = Pattern.compile(
            "(?:crafting|woodcutting|mining|farming|fishing|alchemism|armouring|cooking|jeweling|scribing|tailoring|weaponsmithing|woodworking|profession)\\s*(?:level|lv\\.?)\\D*(\\d+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEVEL_GENERIC =
            Pattern.compile("(?:combat\\s+lv\\.?\\s*(?:min\\.?\\s*)?:?\\s*|\\blv\\.?\\s*)(\\d+)", Pattern.CASE_INSENSITIVE);

    private static final Pattern POWDER_PATTERN =
            Pattern.compile("(earth|thunder|water|fire|air)\\s+powder\\s+(i{1,3}|iv|vi?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DPS_PATTERN = Pattern.compile("\\b[\\d,]+\\s+dps\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HITS_PER_SEC_PATTERN =
            Pattern.compile("\\(\\d+\\.\\d+\\s+hits/s\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEALTH_HEADER_PATTERN =
            Pattern.compile("^[+-][\\d,]+\\s+health$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGACY_STAR_PATTERN = Pattern.compile("\\[([★☆✪✫]{1,3})\\]");
    private static final Pattern MODERN_HEX_TIER_PATTERN =
            Pattern.compile("§#(e6e647|e647e6|47e6e6)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHARGES_USES_PATTERN =
            Pattern.compile("(?:\\b\\d+/\\d+\\s+charges\\b|\\[\\d+/\\d+\\])", Pattern.CASE_INSENSITIVE);
    private static final Pattern RUNE_PATTERN =
            Pattern.compile("^[a-z]{2,4}\\s+rune$", Pattern.CASE_INSENSITIVE);

    private ItemClassifier() {}

    public static ItemMetadata classify(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new ItemMetadata("", "", "", ItemCategory.MISC, WynnRarity.NORMAL, 0, 0, false, false, false);
        }

        Component hoverName = stack.getHoverName();
        String rawName = hoverName.getString();
        String cleanName = ComponentStyleUtil.cleanDisplayText(rawName);
        int nameRgb = ComponentStyleUtil.firstReadableRgbColor(hoverName);
        boolean hasUnidGlyph = rawName.indexOf('\uE008') >= 0;

        Identifier tooltipStyle = stack.get(DataComponents.TOOLTIP_STYLE);
        String tooltipStylePath = tooltipStyle != null ? tooltipStyle.getPath() : "";

        ItemLore loreComp = stack.get(DataComponents.LORE);
        List<String> cleanLore = new ArrayList<>();
        char emblemChar = 0;
        int modernTier = -1;

        if (loreComp != null) {
            for (Component line : loreComp.lines()) {
                if (emblemChar == 0) {
                    emblemChar = ComponentStyleUtil.extractTooltipEmblemChar(line);
                }
                int lineTier = ComponentStyleUtil.extractProfessionTierFromLine(line);
                if (lineTier > modernTier) {
                    modernTier = lineTier;
                }
                String cleaned = ComponentStyleUtil.cleanDisplayText(line.getString());
                if (!cleaned.isEmpty()) {
                    cleanLore.add(cleaned);
                }
            }
        }

        return classifyRaw(cleanName, nameRgb, emblemChar, modernTier, hasUnidGlyph, tooltipStylePath, cleanLore);
    }

    /** Convenience overload for legacy/unit tests without emblem/modernTier/tooltipStyle. */
    public static ItemMetadata classifyRaw(String plainName, int nameRgb, List<String> loreLines) {
        return classifyRaw(plainName, nameRgb, (char) 0, -1, false, "", loreLines);
    }

    public static ItemMetadata classifyRaw(
            String plainName,
            int nameRgb,
            char emblemChar,
            int modernTier,
            boolean hasUnidGlyph,
            String tooltipStylePath,
            List<String> loreLines) {

        String safeName = ComponentStyleUtil.cleanDisplayText(plainName);
        String lowerName = safeName.toLowerCase(Locale.ROOT);
        StringBuilder loreJoined = new StringBuilder();
        List<String> cleanLines = new ArrayList<>();

        int hexTierFromText = -1;
        if (loreLines != null) {
            for (String rawLine : loreLines) {
                if (rawLine == null) continue;
                Matcher hexM = MODERN_HEX_TIER_PATTERN.matcher(rawLine);
                if (hexM.find()) {
                    int t = switch (hexM.group(1).toLowerCase(Locale.ROOT)) {
                        case "e6e647" -> 1;
                        case "e647e6" -> 2;
                        case "47e6e6" -> 3;
                        default -> -1;
                    };
                    if (t > hexTierFromText) {
                        hexTierFromText = t;
                    }
                }
                String cleaned = ComponentStyleUtil.cleanDisplayText(rawLine);
                if (!cleaned.isEmpty()) {
                    cleanLines.add(cleaned);
                    if (!loreJoined.isEmpty()) {
                        loreJoined.append('\n');
                    }
                    loreJoined.append(cleaned.toLowerCase(Locale.ROOT));
                }
            }
        }
        String lowerLore = loreJoined.toString();

        boolean unidentified = hasUnidGlyph
                || lowerName.startsWith("unidentified ")
                || lowerLore.contains("right-click to identify")
                || lowerLore.contains("level range");
        boolean shiny = lowerName.startsWith("shiny ")
                || (tooltipStylePath != null && tooltipStylePath.endsWith("_shiny"))
                || lowerLore.contains("shiny stat");
        boolean protectedUi = isProtectedUiItem(lowerName, lowerLore);

        int ingredientTier = modernTier >= 0
                ? modernTier
                : (hexTierFromText >= 0 ? hexTierFromText : detectLegacyStars(safeName, cleanLines));
        int level = detectLevel(safeName, cleanLines);
        ItemCategory category = detectCategory(
                lowerName, nameRgb, emblemChar, ingredientTier, cleanLines, lowerLore);
        WynnRarity rarity = detectRarity(nameRgb, tooltipStylePath, lowerName, lowerLore, category);

        return new ItemMetadata(
                safeName,
                lowerName,
                lowerLore,
                category,
                rarity,
                level,
                Math.max(0, ingredientTier),
                unidentified,
                shiny,
                protectedUi);
    }

    private static boolean isProtectedUiItem(String lowerName, String lowerLore) {
        return lowerName.equals("character info")
                || lowerName.equals("content book")
                || lowerName.equals("quest book")
                || lowerName.equals("skill points")
                || lowerName.contains("ability tree")
                || (lowerLore.contains("soulbound") && lowerName.contains("book"));
    }

    private static int detectLegacyStars(String plainName, List<String> loreLines) {
        int fromName = countFilledStars(plainName);
        if (fromName > 0) {
            return fromName;
        }
        for (String line : loreLines) {
            int s = countFilledStars(line);
            if (s > 0) {
                return s;
            }
        }
        return 0;
    }

    private static int countFilledStars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        Matcher m = LEGACY_STAR_PATTERN.matcher(text);
        if (m.find()) {
            String stars = m.group(1);
            int filled = 0;
            for (int i = 0; i < stars.length(); i++) {
                char c = stars.charAt(i);
                if (c == '★' || c == '✪' || c == '✫') {
                    filled++;
                }
            }
            return filled;
        }
        return 0;
    }

    private static int detectLevel(String plainName, List<String> loreLines) {
        // 1. Modern Wynncraft 2.1 Combat Level ("Combat Level 99" or "53 Combat Level")
        for (String line : loreLines) {
            Matcher m1 = LEVEL_COMBAT_MODERN.matcher(line);
            if (m1.find()) {
                return safeParseInt(m1.group(1));
            }
            Matcher m2 = LEVEL_COMBAT_PREFIX.matcher(line);
            if (m2.find()) {
                return safeParseInt(m2.group(1));
            }
        }
        // 2. Modern Wynncraft 2.1 Ingredient Crafting Level ("14 Crafting Level" or "Crafting Level 14")
        for (String line : loreLines) {
            Matcher m1 = LEVEL_CRAFTING_PREFIX.matcher(line);
            if (m1.find()) {
                return safeParseInt(m1.group(1));
            }
            Matcher m2 = LEVEL_CRAFTING_SUFFIX.matcher(line);
            if (m2.find()) {
                return safeParseInt(m2.group(1));
            }
        }
        // 3. Unidentified gear level range ("96-100 Level Range")
        for (String line : loreLines) {
            Matcher m = LEVEL_RANGE.matcher(line);
            if (m.find()) {
                return safeParseInt(m.group(1));
            }
        }
        // 4. Gathering / Profession levels ("Mining Level 40", "40 Mining Level", etc.)
        for (String line : loreLines) {
            Matcher m1 = LEVEL_PROFESSION.matcher(line);
            if (m1.find()) {
                return safeParseInt(m1.group(1));
            }
            Matcher m2 = LEVEL_PROFESSION_PREFIX.matcher(line);
            if (m2.find()) {
                return safeParseInt(m2.group(1));
            }
        }
        // 5. Generic "Combat Lv. Min: X" / "Lv. X"
        for (String line : loreLines) {
            Matcher m = LEVEL_GENERIC.matcher(line);
            if (m.find()) {
                return safeParseInt(m.group(1));
            }
        }
        Matcher nameM = LEVEL_GENERIC.matcher(plainName);
        if (nameM.find()) {
            return safeParseInt(nameM.group(1));
        }
        return 0;
    }

    private static WynnRarity detectRarity(
            int nameRgb, String tooltipStylePath, String lowerName, String lowerLore, ItemCategory category) {
        // Ingredients and Materials use signature green/blue colors and star tiers, not gear rarities
        if (category == ItemCategory.INGREDIENT || category == ItemCategory.MATERIAL) {
            return WynnRarity.NORMAL;
        }

        // 1. Wynncraft 2.1 TOOLTIP_STYLE component (e.g. "mythic", "legendary_shiny", "fabled", "rare", "unique", "crafted")
        if (tooltipStylePath != null && !tooltipStylePath.isEmpty()) {
            String styleKey = tooltipStylePath.replace("_shiny", "").toLowerCase(Locale.ROOT);
            WynnRarity fromStyle = switch (styleKey) {
                case "mythic" -> WynnRarity.MYTHIC;
                case "fabled" -> WynnRarity.FABLED;
                case "legendary" -> WynnRarity.LEGENDARY;
                case "rare" -> WynnRarity.RARE;
                case "unique" -> WynnRarity.UNIQUE;
                case "crafted" -> WynnRarity.CRAFTED;
                case "set" -> WynnRarity.SET;
                default -> null;
            };
            if (fromStyle != null) {
                return fromStyle;
            }
        }

        // 2. Explicit rarity keywords in lore
        if (lowerLore.contains("mythic item") || lowerLore.contains("mythic aspect") || lowerLore.contains("mythic tome")) {
            return WynnRarity.MYTHIC;
        }
        if (lowerLore.contains("fabled item") || lowerLore.contains("fabled aspect") || lowerLore.contains("fabled tome")) {
            return WynnRarity.FABLED;
        }
        if (lowerLore.contains("legendary item")
                || lowerLore.contains("legendary aspect")
                || lowerLore.contains("legendary tome")) {
            return WynnRarity.LEGENDARY;
        }
        if (lowerLore.contains("rare item") || lowerLore.contains("rare aspect") || lowerLore.contains("rare tome")) {
            return WynnRarity.RARE;
        }
        if (lowerLore.contains("unique item") || lowerLore.contains("unique aspect") || lowerLore.contains("unique tome")) {
            return WynnRarity.UNIQUE;
        }
        if (lowerLore.contains("crafted by") || lowerLore.contains("crafted ") || lowerName.contains("crafted ")) {
            return WynnRarity.CRAFTED;
        }
        if (lowerLore.contains("set item")) {
            return WynnRarity.SET;
        }

        // 3. Readable name RGB color (handles modern & unidentified items properly!)
        if (nameRgb != -1) {
            return WynnRarity.fromRgb(nameRgb);
        }
        return WynnRarity.NORMAL;
    }

    private static ItemCategory detectCategory(
            String lowerName,
            int nameRgb,
            char emblemChar,
            int professionTier,
            List<String> cleanLines,
            String lowerLore) {

        // 1. Wynncraft 2.1 exact RGB signature for Crafting Ingredients (#20AA20) & Materials (#3CB0E6)
        if (nameRgb == COLOR_INGREDIENT) {
            return ItemCategory.INGREDIENT;
        }
        if (nameRgb == COLOR_MATERIAL) {
            return ItemCategory.MATERIAL;
        }

        // 2. Wynncraft 2.1 exact tooltip/emblem/sprite glyph (100% authoritative for Gear!)
        if (emblemChar != 0) {
            switch (emblemChar) {
                case EMBLEM_BOW, EMBLEM_DAGGER, EMBLEM_WAND, EMBLEM_RELIK, EMBLEM_SPEAR -> {
                    return ItemCategory.WEAPON;
                }
                case EMBLEM_HELMET, EMBLEM_CHESTPLATE, EMBLEM_LEGGINGS, EMBLEM_BOOTS -> {
                    return ItemCategory.ARMOR;
                }
                case EMBLEM_RING, EMBLEM_BRACELET, EMBLEM_NECKLACE -> {
                    return ItemCategory.ACCESSORY;
                }
                case EMBLEM_TOME, EMBLEM_CHARM -> {
                    return ItemCategory.MISC;
                }
                default -> {
                    // Fall through to text rules
                }
            }
        }

        // 3. Emeralds & Emerald Pouches
        if (lowerName.equals("emerald")
                || lowerName.equals("emerald block")
                || lowerName.equals("liquid emerald")
                || lowerName.startsWith("emerald pouch")) {
            return ItemCategory.EMERALD;
        }

        // 4. Powders
        if (POWDER_PATTERN.matcher(lowerName).find() || lowerLore.contains("powder master")) {
            return ItemCategory.POWDER;
        }

        // 5. Unidentified Gear Boxes (explicit type in name)
        if (lowerName.startsWith("unidentified ")) {
            if (containsAny(lowerName, "wand", "spear", "bow", "dagger", "relik")) {
                return ItemCategory.WEAPON;
            }
            if (containsAny(lowerName, "helmet", "chestplate", "leggings", "boots")) {
                return ItemCategory.ARMOR;
            }
            if (containsAny(lowerName, "ring", "bracelet", "necklace")) {
                return ItemCategory.ACCESSORY;
            }
        }

        // 6. Ingredients & Materials (fallback by lore / stars)
        if (lowerLore.contains("crafting ingredient")
                || lowerLore.contains("ingredient effectiveness")
                || lowerLore.contains("effectiveness")) {
            return ItemCategory.INGREDIENT;
        }
        if (lowerLore.contains("crafting material") || lowerLore.contains("refining")) {
            return ItemCategory.MATERIAL;
        }

        // 7. Consumables (Potions, Teleportation Scrolls, Dungeon Keys, Runes, Crafted Consumables)
        if (nameRgb == COLOR_TELEPORT_SCROLL
                || lowerName.startsWith("potion of ")
                || lowerName.contains("potions of healing")
                || lowerName.contains("teleportation scroll")
                || lowerName.endsWith(" key")
                || RUNE_PATTERN.matcher(lowerName).matches()
                || lowerLore.contains("right-click to consume")
                || lowerLore.contains("right-click to teleport")
                || lowerLore.contains("dungeon key")
                || (lowerLore.contains("duration") && CHARGES_USES_PATTERN.matcher(lowerLore).find())) {
            return ItemCategory.CONSUMABLE;
        }

        // 8. Weapons (ONLY explicit weapon markers — NEVER generic elemental damage % ID bonuses!)
        if (DPS_PATTERN.matcher(lowerLore).find()
                || HITS_PER_SEC_PATTERN.matcher(lowerLore).find()
                || lowerLore.contains("attack speed")
                || lowerLore.contains("class type")
                || containsAny(lowerName, "wand", "spear", "bow", "dagger", "relik")) {
            if (!containsAny(lowerName, "helmet", "chestplate", "leggings", "boots", "ring", "bracelet", "necklace", "tome", "charm", "aspect", "potion", "scroll", "powder")) {
                return ItemCategory.WEAPON;
            }
        }

        // 9. Armor (explicit armor names or "+XXX Health" armor header line without accessory keywords)
        if (containsAny(lowerName, "helmet", "chestplate", "leggings", "boots")) {
            return ItemCategory.ARMOR;
        }
        if (containsAny(lowerName, "ring", "bracelet", "necklace")) {
            return ItemCategory.ACCESSORY;
        }
        for (String line : cleanLines) {
            if (HEALTH_HEADER_PATTERN.matcher(line.trim()).matches()) {
                return ItemCategory.ARMOR;
            }
        }

        // 10. Items with profession stars not caught above (e.g. legacy starred materials/ingredients)
        if (professionTier > 0) {
            if (containsAny(lowerName, "wood", "ingot", "gem", "paper", "string", "oil", "grain", "meat", "ore", "fish")) {
                return ItemCategory.MATERIAL;
            }
            return ItemCategory.INGREDIENT;
        }

        return ItemCategory.MISC;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static int safeParseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
