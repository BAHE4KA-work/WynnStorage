package com.wynnmestorage.model;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record ItemMetadata(
        String plainName,
        String plainNameLower,
        String lorePlainLower,
        ItemCategory category,
        WynnRarity rarity,
        int combatLevel,
        int ingredientTier,
        boolean unidentified,
        boolean shiny,
        boolean protectedUiItem,
        List<ItemStat> stats,
        Set<CraftingProfession> professions) {

    public ItemMetadata {
        stats = stats == null ? List.of() : List.copyOf(stats);
        professions = professions == null ? Set.of() : Set.copyOf(professions);
    }

    /** Convenience constructor for legacy callers without stats/professions. */
    public ItemMetadata(
            String plainName,
            String plainNameLower,
            String lorePlainLower,
            ItemCategory category,
            WynnRarity rarity,
            int combatLevel,
            int ingredientTier,
            boolean unidentified,
            boolean shiny,
            boolean protectedUiItem) {
        this(
                plainName,
                plainNameLower,
                lorePlainLower,
                category,
                rarity,
                combatLevel,
                ingredientTier,
                unidentified,
                shiny,
                protectedUiItem,
                List.of(),
                Set.of());
    }

    public boolean hasProfession(CraftingProfession profession) {
        return profession != null && professions.contains(profession);
    }

    public boolean matchesAnyProfession(Set<CraftingProfession> wanted) {
        if (wanted == null || wanted.isEmpty()) {
            return true;
        }
        for (CraftingProfession p : wanted) {
            if (professions.contains(p)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasMatchingStat(String statQuery, Integer minVal, Integer maxVal) {
        if (statQuery == null || statQuery.isBlank()) {
            return true;
        }
        for (ItemStat st : stats) {
            if (st.matchesQuery(statQuery) && st.matchesRange(minVal, maxVal)) {
                return true;
            }
        }
        return false;
    }

    public ItemStat findStat(String statQuery) {
        if (statQuery == null || statQuery.isBlank()) {
            return null;
        }
        for (ItemStat st : stats) {
            if (st.matchesQuery(statQuery)) {
                return st;
            }
        }
        return null;
    }

    public String professionsSummary() {
        if (professions.isEmpty()) {
            return "";
        }
        return professions.stream()
                .sorted()
                .map(CraftingProfession::label)
                .collect(Collectors.joining(", "));
    }
}
