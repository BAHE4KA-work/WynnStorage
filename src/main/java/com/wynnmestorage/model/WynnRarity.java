package com.wynnmestorage.model;

public enum WynnRarity {
    MYTHIC("Mythic", 7, 0xFFAA00AA, 0x55AA00AA),
    FABLED("Fabled", 6, 0xFFFF5555, 0x55FF5555),
    LEGENDARY("Legendary", 5, 0xFF55FFFF, 0x5555FFFF),
    RARE("Rare", 4, 0xFFFF55FF, 0x55FF55FF),
    UNIQUE("Unique", 3, 0xFFFFFF55, 0x55FFFF55),
    CRAFTED("Crafted", 2, 0xFF00AAAA, 0x5500AAAA),
    SET("Set", 1, 0xFF55FF55, 0x5555FF55),
    NORMAL("Normal", 0, 0xFFE0E0E0, 0x22FFFFFF);

    private final String label;
    private final int rank;
    private final int textColor;
    private final int slotGlowColor;

    WynnRarity(String label, int rank, int textColor, int slotGlowColor) {
        this.label = label;
        this.rank = rank;
        this.textColor = textColor;
        this.slotGlowColor = slotGlowColor;
    }

    public String label() {
        return label;
    }

    public int rank() {
        return rank;
    }

    public int textColor() {
        return textColor;
    }

    public int slotGlowColor() {
        return slotGlowColor;
    }

    public static WynnRarity fromRgb(int rgb) {
        return switch (rgb & 0xFFFFFF) {
            case 0xAA00AA -> MYTHIC;
            case 0xFF5555 -> FABLED;
            case 0x55FFFF -> LEGENDARY;
            case 0xFF55FF -> RARE;
            case 0xFFFF55 -> UNIQUE;
            case 0x00AAAA -> CRAFTED;
            case 0x55FF55 -> SET;
            default -> NORMAL;
        };
    }
}
