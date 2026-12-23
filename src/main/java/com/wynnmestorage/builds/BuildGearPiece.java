package com.wynnmestorage.builds;

import java.util.Locale;

/**
 * Represents one saved Wynncraft equipment piece inside a Wynntils build loadout.
 * {@code encoded} holds Wynntils's Base64 item encoding (exact roll/powders/identifications),
 * allowing exact disambiguation when a build uses two items with the same name (e.g. 2x Brass Knuckle).
 */
public record BuildGearPiece(String itemName, String encoded, String itemType) {
    public static final BuildGearPiece EMPTY = new BuildGearPiece("", "", "gear");

    public BuildGearPiece {
        itemName = itemName == null ? "" : itemName.trim();
        encoded = encoded == null ? "" : encoded.trim();
        itemType = (itemType == null || itemType.isBlank()) ? "gear" : itemType.trim();
    }

    public boolean isEmpty() {
        return itemName.isEmpty() && encoded.isEmpty();
    }

    public boolean hasEncoded() {
        return !encoded.isEmpty();
    }

    public boolean isCrafted() {
        String lower = itemType.toLowerCase(Locale.ROOT);
        return lower.contains("crafted");
    }

    public String normalizedName() {
        return normalizeName(itemName);
    }

    public static String normalizeName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        // Strip leading/trailing whitespace, Wynncraft shiny/craft markers, and collapse spaces
        String cleaned = raw.replace('\u2B21', ' ') // ⬡ shiny marker
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
        return cleaned;
    }
}
