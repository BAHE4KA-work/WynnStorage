package com.wynnmestorage.bank;

import com.wynnmestorage.util.Loc;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public enum StorageType {
    ACCOUNT_BANK(
            "\uDAFF\uDFF0\uE00F\uDAFF\uDF68\uF000",
            "account bank",
            "wynnmestorage.bank.account",
            "Account Bank",
            21,
            List.of(1, 3, 5, 7, 9, 11, 13, 15, 17)),
    CHARACTER_BANK(
            "\uDAFF\uDFF0\uE00F\uDAFF\uDF68\uF001",
            "character bank",
            "wynnmestorage.bank.character",
            "Character Bank",
            12,
            List.of(1, 3, 5, 7, 9, 11));

    public static final int STORAGE_SLOT_COUNT = 45;
    public static final int CONTAINER_SLOT_COUNT = 54;
    public static final int QUICK_STASH_SLOT = 46;
    public static final int TOGGLE_BANK_TYPE_SLOT = 47;
    public static final int PREV_PAGE_SLOT = 51;
    public static final int NEXT_PAGE_SLOT = 52;
    public static final int PLAYER_INV_START = 54;
    public static final int PLAYER_INV_END = 90;

    private final String wynnGlyphTitle;
    private final String fallbackSubstring;
    private final String translationKey;
    private final String fallbackName;
    private final int maxPages;
    private final List<Integer> quickJumpDestinations;

    StorageType(
            String wynnGlyphTitle,
            String fallbackSubstring,
            String translationKey,
            String fallbackName,
            int maxPages,
            List<Integer> quickJumpDestinations) {
        this.wynnGlyphTitle = wynnGlyphTitle;
        this.fallbackSubstring = fallbackSubstring;
        this.translationKey = translationKey;
        this.fallbackName = fallbackName;
        this.maxPages = maxPages;
        this.quickJumpDestinations = quickJumpDestinations;
    }

    public String displayName() {
        return Loc.trOr(translationKey, fallbackName);
    }

    public int maxPages() {
        return maxPages;
    }

    public List<Integer> quickJumpDestinations() {
        return quickJumpDestinations;
    }

    public StorageType opposite() {
        return this == ACCOUNT_BANK ? CHARACTER_BANK : ACCOUNT_BANK;
    }

    public static Optional<StorageType> detectFromTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.isEmpty()) {
            return Optional.empty();
        }
        String stripped = ComponentStyleUtil.stripFormatting(rawTitle);
        String lower = stripped.toLowerCase(Locale.ROOT);
        for (StorageType type : values()) {
            if (rawTitle.equals(type.wynnGlyphTitle)
                    || stripped.equals(type.wynnGlyphTitle)
                    || rawTitle.contains(type.wynnGlyphTitle)
                    || lower.contains(type.fallbackSubstring)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
