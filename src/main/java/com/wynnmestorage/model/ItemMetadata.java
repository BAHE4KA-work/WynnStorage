package com.wynnmestorage.model;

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
        boolean protectedUiItem) {}
