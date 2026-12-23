package com.wynnmestorage.model;

import com.wynnmestorage.market.WynnCurrency;
import com.wynnmestorage.market.WynnTradeCache;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Advanced ME-style filter & search query evaluator.
 * Supports free text (name + optional lore) and inline tokens:
 *   @mythic / @fabled / @legendary / @rare / @unique / @crafted / @normal
 *   $lv>90 / $lv<50 / $lv:80-100 / $lv=100
 *   $prof:jeweling / $prof:alchemism
 *   $price>=1le / $price<=16le / $price:1eb-1le
 *   $stat:walk_speed>=15 / $stat:durability>=-50 / $stat:poison
 *   p:3 (page filter)
 *   t:3 (ingredient star tier >= 3)
 *   !unid (only unidentified) / !shiny (only shiny)
 */
public final class ItemFilterQuery {
    private static final Pattern LEVEL_RANGE = Pattern.compile("^\\$lv:(\\d+)-(\\d+)$");
    private static final Pattern LEVEL_GT = Pattern.compile("^\\$lv>=?(\\d+)$");
    private static final Pattern LEVEL_LT = Pattern.compile("^\\$lv<=?(\\d+)$");
    private static final Pattern LEVEL_EQ = Pattern.compile("^\\$lv=(\\d+)$");
    private static final Pattern PROF_TOKEN = Pattern.compile("^\\$prof:([a-zа-яё]+)$");
    private static final Pattern PRICE_RANGE = Pattern.compile("^\\$price:([^\\s-]+)-([^\\s-]+)$");
    private static final Pattern PRICE_GT = Pattern.compile("^\\$price>=?(.+)$");
    private static final Pattern PRICE_LT = Pattern.compile("^\\$price<=?(.+)$");
    private static final Pattern STAT_TOKEN =
            Pattern.compile("^\\$stat:([a-z0-9_.-]+?)(?:(>=|<=|>|<|=)([+-]?\\d+))?$");
    private static final Pattern PAGE_TOKEN = Pattern.compile("^p:(\\d+)$");
    private static final Pattern TIER_TOKEN = Pattern.compile("^t:([0-3])$");

    public record InlineStatRule(String statQuery, Integer minValue, Integer maxValue) {}

    private final List<String> textTerms;
    private final WynnRarity inlineRarity;
    private final Integer minLevel;
    private final Integer maxLevel;
    private final Integer inlinePage;
    private final Integer minStars;
    private final boolean onlyUnidentified;
    private final boolean onlyShiny;
    private final Set<CraftingProfession> inlineProfessions;
    private final Long minPrice;
    private final Long maxPrice;
    private final List<InlineStatRule> inlineStats;

    private ItemFilterQuery(
            List<String> textTerms,
            WynnRarity inlineRarity,
            Integer minLevel,
            Integer maxLevel,
            Integer inlinePage,
            Integer minStars,
            boolean onlyUnidentified,
            boolean onlyShiny,
            Set<CraftingProfession> inlineProfessions,
            Long minPrice,
            Long maxPrice,
            List<InlineStatRule> inlineStats) {
        this.textTerms = textTerms;
        this.inlineRarity = inlineRarity;
        this.minLevel = minLevel;
        this.maxLevel = maxLevel;
        this.inlinePage = inlinePage;
        this.minStars = minStars;
        this.onlyUnidentified = onlyUnidentified;
        this.onlyShiny = onlyShiny;
        this.inlineProfessions = inlineProfessions;
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.inlineStats = inlineStats;
    }

    public static ItemFilterQuery parse(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return new ItemFilterQuery(
                    List.of(), null, null, null, null, null, false, false, Set.of(), null, null, List.of());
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
        EnumSet<CraftingProfession> profs = EnumSet.noneOf(CraftingProfession.class);
        Long minPrice = null;
        Long maxPrice = null;
        List<InlineStatRule> stats = new ArrayList<>();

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
            Matcher mProf = PROF_TOKEN.matcher(part);
            if (mProf.matches()) {
                CraftingProfession p = CraftingProfession.fromToken(mProf.group(1));
                if (p != null) {
                    profs.add(p);
                    continue;
                }
            }
            Matcher mPriceRange = PRICE_RANGE.matcher(part);
            if (mPriceRange.matches()) {
                OptionalLong lo = WynnCurrency.parse(mPriceRange.group(1));
                OptionalLong hi = WynnCurrency.parse(mPriceRange.group(2));
                if (lo.isPresent() || hi.isPresent()) {
                    if (lo.isPresent()) minPrice = lo.getAsLong();
                    if (hi.isPresent()) maxPrice = hi.getAsLong();
                    continue;
                }
            }
            Matcher mPriceGt = PRICE_GT.matcher(part);
            if (mPriceGt.matches()) {
                OptionalLong lo = WynnCurrency.parse(mPriceGt.group(1));
                if (lo.isPresent()) {
                    minPrice = lo.getAsLong();
                    continue;
                }
            }
            Matcher mPriceLt = PRICE_LT.matcher(part);
            if (mPriceLt.matches()) {
                OptionalLong hi = WynnCurrency.parse(mPriceLt.group(1));
                if (hi.isPresent()) {
                    maxPrice = hi.getAsLong();
                    continue;
                }
            }
            Matcher mStat = STAT_TOKEN.matcher(part);
            if (mStat.matches()) {
                String q = mStat.group(1).replace('_', ' ');
                String op = mStat.group(2);
                String numStr = mStat.group(3);
                Integer sMin = null;
                Integer sMax = null;
                if (op != null && numStr != null) {
                    int val = Integer.parseInt(numStr);
                    switch (op) {
                        case ">=" -> sMin = val;
                        case ">" -> sMin = val + 1;
                        case "<=" -> sMax = val;
                        case "<" -> sMax = val - 1;
                        case "=" -> {
                            sMin = val;
                            sMax = val;
                        }
                        default -> {}
                    }
                }
                stats.add(new InlineStatRule(q, sMin, sMax));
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

        return new ItemFilterQuery(
                terms,
                rarity,
                minLv,
                maxLv,
                page,
                stars,
                unid,
                shiny,
                profs.isEmpty() ? Set.of() : Set.copyOf(profs),
                minPrice,
                maxPrice,
                List.copyOf(stats));
    }

    public boolean matches(
            BankItemEntry entry,
            ItemCategory categoryFilter,
            WynnRarity rarityFilter,
            Integer pageFilter,
            int minStarFilter,
            boolean searchLore) {
        return matches(entry, categoryFilter, rarityFilter, pageFilter, minStarFilter, searchLore, null, null);
    }

    public boolean matches(
            BankItemEntry entry,
            ItemCategory categoryFilter,
            WynnRarity rarityFilter,
            Integer pageFilter,
            int minStarFilter,
            boolean searchLore,
            AdvancedFilterState advancedFilter,
            WynnTradeCache priceCache) {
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

        if (!inlineProfessions.isEmpty() && !meta.matchesAnyProfession(inlineProfessions)) {
            return false;
        }

        if (minPrice != null || maxPrice != null) {
            OptionalLong p = priceCache == null ? OptionalLong.empty() : priceCache.lookupUnitPrice(meta);
            if (p.isEmpty()) {
                return false;
            }
            if (minPrice != null && p.getAsLong() < minPrice) {
                return false;
            }
            if (maxPrice != null && p.getAsLong() > maxPrice) {
                return false;
            }
        }

        for (InlineStatRule rule : inlineStats) {
            if (!meta.hasMatchingStat(rule.statQuery(), rule.minValue(), rule.maxValue())) {
                return false;
            }
        }

        if (advancedFilter != null && !advancedFilter.isEmpty() && !advancedFilter.matches(entry, priceCache)) {
            return false;
        }

        for (String term : textTerms) {
            boolean inName = meta.plainNameLower().contains(term);
            boolean inLore = searchLore && meta.lorePlainLower().contains(term);
            boolean inStat = searchLore && meta.findStat(term) != null;
            if (!inName && !inLore && !inStat) {
                return false;
            }
        }
        return true;
    }

    public static Comparator<BankItemEntry> comparator(SortMode mode, boolean descending) {
        return comparator(mode, descending, null, null, false);
    }

    public static Comparator<BankItemEntry> comparator(
            SortMode mode, boolean descending, Predicate<BankItemEntry> isPinned) {
        return comparator(mode, descending, isPinned, null, false);
    }

    /**
     * Comparator that always places pinned items first regardless of sort mode or direction,
     * while sorting pinned items among themselves and unpinned items among themselves using {@code mode}.
     */
    public static Comparator<BankItemEntry> comparator(
            SortMode mode,
            boolean descending,
            Predicate<BankItemEntry> isPinned,
            WynnTradeCache priceCache,
            boolean priceScopeTotalStack) {
        Comparator<BankItemEntry> ordered;
        if (mode == SortMode.PRICE) {
            // Priced items ALWAYS come before unpriced items regardless of asc/desc direction
            ordered = (a, b) -> {
                OptionalLong pa = lookupSortPrice(a, priceCache, priceScopeTotalStack);
                OptionalLong pb = lookupSortPrice(b, priceCache, priceScopeTotalStack);
                if (pa.isPresent() != pb.isPresent()) {
                    return pa.isPresent() ? -1 : 1;
                }
                if (pa.isPresent()) {
                    int cmp = Long.compare(pa.getAsLong(), pb.getAsLong());
                    if (cmp != 0) {
                        return descending ? -cmp : cmp;
                    }
                }
                return a.metadata().plainNameLower().compareTo(b.metadata().plainNameLower());
            };
        } else {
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
                case PRICE -> Comparator.comparing(e -> e.metadata().plainNameLower());
            };
            ordered = descending ? base.reversed() : base;
        }
        if (isPinned == null) {
            return ordered;
        }
        return Comparator.<BankItemEntry>comparingInt(e -> isPinned.test(e) ? 0 : 1).thenComparing(ordered);
    }

    private static OptionalLong lookupSortPrice(
            BankItemEntry entry, WynnTradeCache cache, boolean totalStack) {
        if (cache == null) {
            return OptionalLong.empty();
        }
        return totalStack ? cache.lookupStackPrice(entry) : cache.lookupUnitPrice(entry.metadata());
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
