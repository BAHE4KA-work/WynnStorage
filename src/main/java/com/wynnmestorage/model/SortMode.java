package com.wynnmestorage.model;

import com.wynnmestorage.util.Loc;

public enum SortMode {
    COUNT("wynnmestorage.sort.count", "Count"),
    NAME("wynnmestorage.sort.name", "Name"),
    RARITY("wynnmestorage.sort.rarity", "Rarity"),
    LEVEL("wynnmestorage.sort.level", "Level"),
    PRICE("wynnmestorage.sort.price", "Price"),
    PAGE("wynnmestorage.sort.page", "Page");

    private final String translationKey;
    private final String fallbackLabel;

    SortMode(String translationKey, String fallbackLabel) {
        this.translationKey = translationKey;
        this.fallbackLabel = fallbackLabel;
    }

    public String label() {
        return Loc.trOr(translationKey, fallbackLabel);
    }

    public SortMode next() {
        SortMode[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }
}
