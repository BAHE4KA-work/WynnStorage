package com.wynnmestorage.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Advanced ME-style filter & search query evaluator.
 * Supports free text (name + optional lore) and inline tokens:
 *   @mythic / @fabled / @legendary / @rare / @unique / @crafted / @normal
 *   $lv>90 / $lv<50 / $lv:80-100 / $lv=100
 *   p:3 (page filter)
 *   t:3 (ingredient star tier >= 3)
 *   !unid (only unidentified) / !shiny (only shiny)
 */
public final class ItemFilterQuery {
    private static final Pattern LEVEL_RANGE = Pattern.compile("^\\$lv:(\\d+)-(\\d+)$");
    private static final Pattern LEVEL_GT = Pattern.compile("^\\$lv>=?(\\d+)$");
    private static final Pattern LEVEL_LT = Pattern.compile("^\\$lv<=?(\\d+)$");
    private static final Pattern LEVEL_EQ = Pattern.compile("^\\$lv=(\\d+)$");
    private static final Pattern PAGE_TOKEN = Pattern.compile("^p:(\\d+)$");
    private static final Pattern TIER_TOKEN = Pattern.compile("^t:([0-3])$");

    private final List<String> textTerms;
    private final WynnRarity inlineRarity;
    private final Integer minLevel;
    private final Integer maxLevel;
    private final Integer inlinePage;
    private final Integer minStars;
    private final boolean onlyUnidentified;
    private final boolean onlyShiny;

    private ItemFilterQuery(
            List<String> textTerms,
            WynnRarity inlineRarity,
            Integer minLevel,
            Integer maxLevel,
            Integer inlinePage,
            Integer minStars,
            boolean onlyUnidentified,
            boolean onlyShiny) {
        this.textTerms = textTerms;
        this.inlineRarity = inlineRarity;
        this.minLevel = minLevel;
        this.maxLevel = maxLevel;
        this.inlinePage = inlinePage;
        this.minStars = minStars;
        this.onlyUnidentified = onlyUnidentified;
        this.onlyShiny = onlyShiny;
    }

    public static ItemFilterQuery parse(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return new ItemFilterQuery(List.of(), null, null, null, null, null, false, false);
        }
        String[] parts = rawQuery.trim().toLowerCase(Locale.ROOT).split("\\s+");
        List<String> terms = new ArrayList<>();
        WynnRarity rarity = null;
        Integer minLv = null;
        Integer maxLv = null;
        Integer page = null;
        Integer stars = null;
        boolean unid = false;
        boolean shiny = false;

        for (String part : parts) {
            if (part.isEmpty()) continue;

            if (part.startsWith("@") && part.length() > 1) {
                WynnRarity parsed = parseRarityToken(part.substring(1));
                if (parsed != null) {
                    rarity = parsed;
                    continue;
                }
            }
            if (part.equals("!unid") || part.equals("unid")) {
                unid = true;
                continue;
            }
            if (part.equals("!shiny")) {
                shiny = true;
                continue;
            }
            Matcher mRange = LEVEL_RANGE.matcher(part);
            if (mRange.matches()) {
                minLv = Integer.parseInt(mRange.group(1));
                maxLv = Integer.parseInt(mRange.group(2));
                continue;
            }
            Matcher mGt = LEVEL_GT.matcher(part);
            if (mGt.matches()) {
                minLv = Integer.parseInt(mGt.group(1));
                continue;
            }
            Matcher mLt = LEVEL_LT.matcher(part);
            if (mLt.matches()) {
                maxLv = Integer.parseInt(mLt.group(1));
                continue;
            }
            Matcher mEq = LEVEL_EQ.matcher(part);
            if (mEq.matches()) {
                int lv = Integer.parseInt(mEq.group(1));
                minLv = lv;
                maxLv = lv;
                continue;
            }
            Matcher mPage = PAGE_TOKEN.matcher(part);
            if (mPage.matches()) {
                page = Integer.parseInt(mPage.group(1));
                continue;
            }
            Matcher mTier = TIER_TOKEN.matcher(part);
            if (mTier.matches()) {
                stars = Integer.parseInt(mTier.group(1));
                continue;
            }
            terms.add(part);
        }

        return new ItemFilterQuery(terms, rarity, minLv, maxLv, page, stars, unid, shiny);
    }

    public boolean matches(
            BankItemEntry entry,
            ItemCategory categoryFilter,
            WynnRarity rarityFilter,
            Integer pageFilter,
            int minStarFilter,
            boolean searchLore) {
        ItemMetadata meta = entry.metadata();

        if (categoryFilter != null && categoryFilter != ItemCategory.ALL && meta.category() != categoryFilter) {
            return false;
        }

        WynnRarity effectiveRarity = inlineRarity != null ? inlineRarity : rarityFilter;
        if (effectiveRarity != null && meta.rarity() != effectiveRarity) {
            return false;
        }

        Integer effectivePage = inlinePage != null ? inlinePage : pageFilter;
        if (effectivePage != null && !entry.isOnPage(effectivePage)) {
            return false;
        }

        int effectiveMinStars = minStars != null ? Math.max(minStars, minStarFilter) : minStarFilter;
        if (effectiveMinStars > 0 && meta.ingredientTier() < effectiveMinStars) {
            return false;
        }

        if (onlyUnidentified && !meta.unidentified()) {
            return false;
        }
        if (onlyShiny && !meta.shiny()) {
            return false;
        }

        if (minLevel != null && meta.combatLevel() < minLevel) {
            return false;
        }
        if (maxLevel != null && (meta.combatLevel() == 0 || meta.combatLevel() > maxLevel)) {
            return false;
        }

        for (String term : textTerms) {
            boolean inName = meta.plainNameLower().contains(term);
            boolean inLore = searchLore && meta.lorePlainLower().contains(term);
            if (!inName && !inLore) {
                return false;
            }
        }
        return true;
    }

    public static Comparator<BankItemEntry> comparator(SortMode mode, boolean descending) {
        return comparator(mode, descending, null);
    }

    /**
     * Comparator that always places pinned items first regardless of sort mode or direction,
     * while sorting pinned items among themselves and unpinned items among themselves using {@code mode}.
     */
    public static Comparator<BankItemEntry> comparator(
            SortMode mode, boolean descending, java.util.function.Predicate<BankItemEntry> isPinned) {
        Comparator<BankItemEntry> base = switch (mode) {
            case COUNT -> Comparator.comparingInt(BankItemEntry::totalCount)
                    .thenComparing(e -> e.metadata().plainNameLower());
            case NAME -> Comparator.comparing(e -> e.metadata().plainNameLower());
            case RARITY -> Comparator.comparingInt((BankItemEntry e) -> e.metadata().rarity().rank())
                    .thenComparingInt(BankItemEntry::totalCount)
                    .thenComparing(e -> e.metadata().plainNameLower());
            case LEVEL -> Comparator.comparingInt((BankItemEntry e) -> e.metadata().combatLevel())
                    .thenComparingInt((BankItemEntry e) -> e.metadata().rarity().rank())
                    .thenComparing(e -> e.metadata().plainNameLower());
            case PAGE -> Comparator.comparingInt(BankItemEntry::firstPage)
                    .thenComparingInt(BankItemEntry::firstSlot);
        };
        Comparator<BankItemEntry> ordered = descending ? base.reversed() : base;
        if (isPinned == null) {
            return ordered;
        }
        return Comparator.<BankItemEntry>comparingInt(e -> isPinned.test(e) ? 0 : 1).thenComparing(ordered);
    }

    private static WynnRarity parseRarityToken(String token) {
        return switch (token) {
            case "mythic", "m" -> WynnRarity.MYTHIC;
            case "fabled", "f" -> WynnRarity.FABLED;
            case "legendary", "leg", "l" -> WynnRarity.LEGENDARY;
            case "rare", "r" -> WynnRarity.RARE;
            case "unique", "u" -> WynnRarity.UNIQUE;
            case "crafted", "c" -> WynnRarity.CRAFTED;
            case "set", "s" -> WynnRarity.SET;
            case "normal", "n" -> WynnRarity.NORMAL;
            default -> null;
        };
    }
}
