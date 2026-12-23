package com.wynnmestorage.model;

import com.wynnmestorage.util.Loc;

public enum ItemCategory {
    ALL("wynnmestorage.category.all", "wynnmestorage.category.short.all", "All", "All"),
    WEAPON("wynnmestorage.category.weapon", "wynnmestorage.category.short.weapon", "Weapons", "Weap"),
    ARMOR("wynnmestorage.category.armor", "wynnmestorage.category.short.armor", "Armor", "Armr"),
    ACCESSORY("wynnmestorage.category.accessory", "wynnmestorage.category.short.accessory", "Access.", "Accs"),
    INGREDIENT("wynnmestorage.category.ingredient", "wynnmestorage.category.short.ingredient", "Ingred.", "Ingr"),
    MATERIAL("wynnmestorage.category.material", "wynnmestorage.category.short.material", "Mater.", "Mat"),
    CONSUMABLE("wynnmestorage.category.consumable", "wynnmestorage.category.short.consumable", "Consum.", "Cons"),
    POWDER("wynnmestorage.category.powder", "wynnmestorage.category.short.powder", "Powders", "Pwdr"),
    EMERALD("wynnmestorage.category.emerald", "wynnmestorage.category.short.emerald", "Emeralds", "Emrl"),
    MISC("wynnmestorage.category.misc", "wynnmestorage.category.short.misc", "Misc", "Misc");

    private final String translationKey;
    private final String shortTranslationKey;
    private final String fallbackLabel;
    private final String fallbackShortLabel;

    ItemCategory(String translationKey, String shortTranslationKey, String fallbackLabel, String fallbackShortLabel) {
        this.translationKey = translationKey;
        this.shortTranslationKey = shortTranslationKey;
        this.fallbackLabel = fallbackLabel;
        this.fallbackShortLabel = fallbackShortLabel;
    }

    public String label() {
        return Loc.trOr(translationKey, fallbackLabel);
    }

    public String shortLabel() {
        return Loc.trOr(shortTranslationKey, fallbackShortLabel);
    }
}
