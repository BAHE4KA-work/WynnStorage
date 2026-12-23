package com.wynnmestorage.model;

import com.wynnmestorage.bank.ComponentStyleUtil;
import com.wynnmestorage.market.WynnTradeCache;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Classifies Wynncraft 2.1 / 2026 (and legacy) items from their hover name RGB color,
 * tooltip emblem font glyph, profession tier color glyphs, TOOLTIP_STYLE, lore stats/professions,
 * and optional WynnTrade v3 item catalog enrichment.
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

    // Wynncraft 2.1 stat lines:
    //   "Thunder Damage+3% to +5%" / "Health+10 to +15" / "Thunder Damage+3% to"
    private static final Pattern MODERN_STAT_RANGE = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9' .%-]{1,42}?)\\s*([+-]\\d+)\\s*(%|/3s|/5s|s|\\s+tier)?\\s*(?:to|\\.\\.)\\s*([+-]?\\d+)?\\s*(%|/3s|/5s|s|\\s+tier)?$",
            Pattern.CASE_INSENSITIVE);
    //   "Combat Experience+6%", "Life Steal+46/3s", "Durability-66", "Duration-80s", "Spell Damage+19"
    private static final Pattern MODERN_STAT_SINGLE = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9' .%-]{1,42}?)\\s*([+-]\\d+)\\s*(%|/3s|/5s|s|\\s+tier)?$",
            Pattern.CASE_INSENSITIVE);
    // Legacy/standard format:
    //   "+25% Walk Speed", "-12% Health Regen", "+3 to +5% Thunder Damage", "+2500 Health"
    private static final Pattern LEGACY_STAT_RANGE = Pattern.compile(
            "^([+-]\\d+)\\s*(%|/3s|/5s|s)?\\s*(?:to|\\.\\.)\\s*([+-]?\\d+)\\s*(%|/3s|/5s|s)?\\s+([A-Za-z][A-Za-z0-9' .-]{1,42})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGACY_STAT_SINGLE = Pattern.compile(
            "^([+-]\\d+)\\s*(%|/3s|/5s|s|\\s+tier)?\\s+([A-Za-z][A-Za-z0-9' .-]{1,42})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PROFESSION_WORD = Pattern.compile(
            "\\b(alchemism|armouring|cooking|jeweling|scribing|tailoring|weaponsmithing|woodworking)\\b",
            Pattern.CASE_INSENSITIVE);

    private ItemClassifier() {}

    public static ItemMetadata classify(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new ItemMetadata("", "", "", ItemCategory.MISC, WynnRarity.NORMAL, 0, 0, false, false, false);
        }

        WynnTradeCache cache = WynnTradeCache.get();
        cache.ensureLoaded(false);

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

        WynnTradeCache.CatalogEntry catalogEntry = cache.lookupCatalog(cleanName);
        return classifyRaw(
                cleanName, nameRgb, emblemChar, modernTier, hasUnidGlyph, tooltipStylePath, cleanLore, catalogEntry);
    }

    /** Convenience overload for legacy/unit tests without emblem/modernTier/tooltipStyle/catalog. */
    public static ItemMetadata classifyRaw(String plainName, int nameRgb, List<String> loreLines) {
        return classifyRaw(plainName, nameRgb, (char) 0, -1, false, "", loreLines, null);
    }

    public static ItemMetadata classifyRaw(
            String plainName,
            int nameRgb,
            char emblemChar,
            int modernTier,
            boolean hasUnidGlyph,
            String tooltipStylePath,
            List<String> loreLines) {
        return classifyRaw(plainName, nameRgb, emblemChar, modernTier, hasUnidGlyph, tooltipStylePath, loreLines, null);
    }

    public static ItemMetadata classifyRaw(
            String plainName,
            int nameRgb,
            char emblemChar,
            int modernTier,
            boolean hasUnidGlyph,
            String tooltipStylePath,
            List<String> loreLines,
            WynnTradeCache.CatalogEntry catalogEntry) {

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
        if (level == 0 && catalogEntry != null && catalogEntry.level() > 0) {
            level = catalogEntry.level();
        }
        ItemCategory category = detectCategory(
                lowerName, nameRgb, emblemChar, ingredientTier, cleanLines, lowerLore);
        WynnRarity rarity = detectRarity(nameRgb, tooltipStylePath, lowerName, lowerLore, category);

        Set<CraftingProfession> professions = detectProfessions(cleanLines, catalogEntry, category);
        List<ItemStat> stats = extractStats(cleanLines, catalogEntry, category);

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
                protectedUi,
                stats,
                professions);
    }

    private static Set<CraftingProfession> detectProfessions(
            List<String> cleanLines, WynnTradeCache.CatalogEntry catalogEntry, ItemCategory category) {
        EnumSet<CraftingProfession> profs = EnumSet.noneOf(CraftingProfession.class);
        if (catalogEntry != null && !catalogEntry.professions().isEmpty()) {
            profs.addAll(catalogEntry.professions());
        }
        if (category == ItemCategory.INGREDIENT || profs.isEmpty()) {
            for (String line : cleanLines) {
                // Skip requirement lines like "40 Armouring Level" on tools/materials unless it's an ingredient
                String lower = line.toLowerCase(Locale.ROOT);
                if (category != ItemCategory.INGREDIENT && lower.contains("level")) {
                    continue;
                }
                Matcher m = PROFESSION_WORD.matcher(line);
                while (m.find()) {
                    CraftingProfession p = CraftingProfession.fromToken(m.group(1));
                    if (p != null) {
                        profs.add(p);
                    }
                }
            }
        }
        return profs.isEmpty() ? Set.of() : Collections.unmodifiableSet(profs);
    }

    private static List<ItemStat> extractStats(
            List<String> cleanLines, WynnTradeCache.CatalogEntry catalogEntry, ItemCategory category) {
        Map<String, ItemStat> byKey = new LinkedHashMap<>();

        // 1. For ingredients, authoritative Wynncraft v3 catalog gives exact min..max resulting stats + modifiers
        if (catalogEntry != null && !catalogEntry.ingredientStats().isEmpty()) {
            for (ItemStat st : catalogEntry.ingredientStats()) {
                byKey.put(st.normalizedName(), st);
            }
        }

        // 2. Parse stats directly from tooltip lore (works for all gear, consumables, AND ingredients without catalog)
        for (String rawLine : cleanLines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            // Strip leading star/bullet markers or trailing "[98%]" Wynntils roll annotations
            String stripped = line.replaceAll("\\s*\\[[^\\]]*]$", "").replaceAll("^[•*-]\\s*", "").trim();
            if (stripped.isEmpty()) continue;

            ItemStat parsed = parseSingleStatLine(stripped);
            if (parsed == null) continue;
            if (parsed.minValue() == 0 && parsed.maxValue() == 0) continue;

            // Preserve catalog's full min..max range for ingredients when lore truncated the upper bound
            byKey.putIfAbsent(parsed.normalizedName(), parsed);
        }

        return byKey.isEmpty() ? List.of() : List.copyOf(byKey.values());
    }

    private static ItemStat parseSingleStatLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (lower.contains("combat level")
                || lower.contains("crafting level")
                || lower.contains("level range")
                || lower.contains("powder slot")
                || lower.contains("durability ")
                || lower.startsWith("price")
                || lower.contains("hits/s")
                || lower.contains("dps")) {
            return null;
        }

        // 1. Wynncraft 2.1 range: "Thunder Damage+3% to +5%" or "Thunder Damage+3% to"
        Matcher mModRange = MODERN_STAT_RANGE.matcher(line);
        if (mModRange.matches()) {
            String name = cleanStatName(mModRange.group(1));
            if (isValidStatName(name)) {
                int lo = safeParseSignedInt(mModRange.group(2));
                String hiRaw = mModRange.group(4);
                int hi = (hiRaw != null && !hiRaw.isEmpty()) ? safeParseSignedInt(hiRaw) : lo;
                String unit = normalizeUnit(mModRange.group(3) != null ? mModRange.group(3) : mModRange.group(5));
                return ItemStat.of(name, "", lo, hi, unit);
            }
        }

        // 2. Wynncraft 2.1 single: "Combat Experience+6%", "Life Steal+46/3s", "Durability-66", "Spell Damage+19"
        Matcher mModSingle = MODERN_STAT_SINGLE.matcher(line);
        if (mModSingle.matches()) {
            String name = cleanStatName(mModSingle.group(1));
            if (isValidStatName(name)) {
                int val = safeParseSignedInt(mModSingle.group(2));
                String unit = normalizeUnit(mModSingle.group(3));
                return ItemStat.single(name, val, unit);
            }
        }

        // 3. Legacy range: "+3 to +5% Thunder Damage"
        Matcher mLegRange = LEGACY_STAT_RANGE.matcher(line);
        if (mLegRange.matches()) {
            String name = cleanStatName(mLegRange.group(5));
            if (isValidStatName(name)) {
                int lo = safeParseSignedInt(mLegRange.group(1));
                int hi = safeParseSignedInt(mLegRange.group(3));
                String unit = normalizeUnit(mLegRange.group(4) != null ? mLegRange.group(4) : mLegRange.group(2));
                return ItemStat.of(name, "", lo, hi, unit);
            }
        }

        // 4. Legacy single: "+25% Walk Speed", "-12% Health Regen", "+2500 Health"
        Matcher mLegSingle = LEGACY_STAT_SINGLE.matcher(line);
        if (mLegSingle.matches()) {
            String name = cleanStatName(mLegSingle.group(3));
            if (isValidStatName(name)) {
                int val = safeParseSignedInt(mLegSingle.group(1));
                String unit = normalizeUnit(mLegSingle.group(2));
                return ItemStat.single(name, val, unit);
            }
        }

        return null;
    }

    private static String cleanStatName(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[:*]+$", "").replaceAll("\\s+", " ").trim();
    }

    private static boolean isValidStatName(String name) {
        if (name == null || name.length() < 3) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("click ") || lower.startsWith("right-click") || lower.startsWith("left-click")) {
            return false;
        }
        int letters = 0;
        for (int i = 0; i < name.length(); i++) {
            if (Character.isLetter(name.charAt(i))) letters++;
        }
        return letters >= 3;
    }

    private static String normalizeUnit(String raw) {
        if (raw == null || raw.isBlank()) return "RAW";
        String u = raw.trim().toLowerCase(Locale.ROOT);
        return switch (u) {
            case "%" -> "PERCENT";
            case "/3s" -> "PER_3_S";
            case "/5s" -> "PER_5_S";
            case "s" -> "SECONDS";
            case "tier" -> "TIER";
            default -> "RAW";
        };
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
        if (category == ItemCategory.INGREDIENT || category == ItemCategory.MATERIAL) {
            return WynnRarity.NORMAL;
        }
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
        if (nameRgb == COLOR_INGREDIENT) {
            return ItemCategory.INGREDIENT;
        }
        if (nameRgb == COLOR_MATERIAL) {
            return ItemCategory.MATERIAL;
        }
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
                default -> {}
            }
        }
        if (lowerName.equals("emerald")
                || lowerName.equals("emerald block")
                || lowerName.equals("liquid emerald")
                || lowerName.startsWith("emerald pouch")) {
            return ItemCategory.EMERALD;
        }
        if (POWDER_PATTERN.matcher(lowerName).find() || lowerLore.contains("powder master")) {
            return ItemCategory.POWDER;
        }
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
        if (lowerLore.contains("crafting ingredient")
                || lowerLore.contains("ingredient effectiveness")
                || lowerLore.contains("effectiveness")) {
            return ItemCategory.INGREDIENT;
        }
        if (lowerLore.contains("crafting material") || lowerLore.contains("refining")) {
            return ItemCategory.MATERIAL;
        }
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
        if (DPS_PATTERN.matcher(lowerLore).find()
                || HITS_PER_SEC_PATTERN.matcher(lowerLore).find()
                || lowerLore.contains("attack speed")
                || lowerLore.contains("class type")
                || containsAny(lowerName, "wand", "spear", "bow", "dagger", "relik")) {
            if (!containsAny(lowerName, "helmet", "chestplate", "leggings", "boots", "ring", "bracelet", "necklace", "tome", "charm", "aspect", "potion", "scroll", "powder")) {
                return ItemCategory.WEAPON;
            }
        }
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

    private static int safeParseSignedInt(String s) {
        try {
            return Integer.parseInt(s.trim().replace("+", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
