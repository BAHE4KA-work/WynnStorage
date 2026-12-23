package com.wynnmestorage.model;

import com.wynnmestorage.market.WynnCurrency;
import com.wynnmestorage.market.WynnTradeCache;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.OptionalLong;

/**
 * Mutable UI filter state for extended bank filters:
 * - Level range (Combat Level for gear / Crafting Level for ingredients)
 * - Ingredient crafting professions (multi-select OR)
 * - Market price range from WynnTrade cache (E / EB / LE / STX, per-unit or total stack)
 * - Multi-stat rules (existing gear stats OR resulting ingredient craft stats, AND / OR logic)
 */
public final class AdvancedFilterState {
    public static final int MAX_STAT_RULES = 4;

    public static final class StatFilterRule {
        public String statQuery = "";
        public String minText = "";
        public String maxText = "";

        public StatFilterRule() {}

        public StatFilterRule(String statQuery, String minText, String maxText) {
            this.statQuery = statQuery == null ? "" : statQuery;
            this.minText = minText == null ? "" : minText;
            this.maxText = maxText == null ? "" : maxText;
        }

        public boolean isActive() {
            return statQuery != null && !statQuery.isBlank();
        }

        public Integer parsedMin() {
            return parseSignedInt(minText);
        }

        public Integer parsedMax() {
            return parseSignedInt(maxText);
        }
    }

    public String minLevelText = "";
    public String maxLevelText = "";
    public final EnumSet<CraftingProfession> professions = EnumSet.noneOf(CraftingProfession.class);
    public String minPriceText = "";
    public String maxPriceText = "";
    public boolean priceScopeTotalStack = false;
    public boolean onlyWithMarketPrice = false;
    public boolean statMatchAll = true;
    public final List<StatFilterRule> statRules = new ArrayList<>();

    public AdvancedFilterState() {
        // Start with 1 empty stat row ready for instant typing in the UI
        statRules.add(new StatFilterRule());
    }

    public void reset() {
        minLevelText = "";
        maxLevelText = "";
        professions.clear();
        minPriceText = "";
        maxPriceText = "";
        priceScopeTotalStack = false;
        onlyWithMarketPrice = false;
        statMatchAll = true;
        statRules.clear();
        statRules.add(new StatFilterRule());
    }

    public int activeFilterCount() {
        int count = 0;
        if (parsedMinLevel() != null || parsedMaxLevel() != null) {
            count++;
        }
        if (!professions.isEmpty()) {
            count++;
        }
        if (parsedMinPrice().isPresent() || parsedMaxPrice().isPresent() || onlyWithMarketPrice) {
            count++;
        }
        for (StatFilterRule rule : statRules) {
            if (rule.isActive()) {
                count++;
            }
        }
        return count;
    }

    public boolean isEmpty() {
        return activeFilterCount() == 0;
    }

    public Integer parsedMinLevel() {
        return parseUnsignedInt(minLevelText);
    }

    public Integer parsedMaxLevel() {
        return parseUnsignedInt(maxLevelText);
    }

    public OptionalLong parsedMinPrice() {
        return WynnCurrency.parse(minPriceText);
    }

    public OptionalLong parsedMaxPrice() {
        return WynnCurrency.parse(maxPriceText);
    }

    public boolean matches(BankItemEntry entry, WynnTradeCache priceCache) {
        ItemMetadata meta = entry.metadata();

        // 1. Level range (Combat Level / Crafting Level)
        Integer minLv = parsedMinLevel();
        Integer maxLv = parsedMaxLevel();
        if (minLv != null && meta.combatLevel() < minLv) {
            return false;
        }
        if (maxLv != null && (meta.combatLevel() == 0 || meta.combatLevel() > maxLv)) {
            return false;
        }

        // 2. Ingredient crafting professions (multi-select OR)
        if (!professions.isEmpty() && !meta.matchesAnyProfession(professions)) {
            return false;
        }

        // 3. Market price range from WynnTrade cache
        OptionalLong minP = parsedMinPrice();
        OptionalLong maxP = parsedMaxPrice();
        if (onlyWithMarketPrice || minP.isPresent() || maxP.isPresent()) {
            OptionalLong price = priceCache == null
                    ? OptionalLong.empty()
                    : (priceScopeTotalStack ? priceCache.lookupStackPrice(entry) : priceCache.lookupUnitPrice(meta));
            if (price.isEmpty()) {
                return false;
            }
            long p = price.getAsLong();
            if (minP.isPresent() && p < minP.getAsLong()) {
                return false;
            }
            if (maxP.isPresent() && p > maxP.getAsLong()) {
                return false;
            }
        }

        // 4. Multi-stat rules (existing gear stats OR resulting ingredient stats)
        List<StatFilterRule> activeRules = new ArrayList<>();
        for (StatFilterRule r : statRules) {
            if (r.isActive()) {
                activeRules.add(r);
            }
        }
        if (!activeRules.isEmpty()) {
            int matched = 0;
            for (StatFilterRule rule : activeRules) {
                if (meta.hasMatchingStat(rule.statQuery, rule.parsedMin(), rule.parsedMax())) {
                    matched++;
                }
            }
            if (statMatchAll) {
                if (matched < activeRules.size()) {
                    return false;
                }
            } else {
                if (matched == 0) {
                    return false;
                }
            }
        }

        return true;
    }

    private static Integer parseUnsignedInt(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            int v = Integer.parseInt(raw.trim());
            return v >= 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseSignedInt(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Integer.parseInt(raw.trim().replace("+", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
