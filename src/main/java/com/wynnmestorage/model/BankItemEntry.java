package com.wynnmestorage.model;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.world.item.ItemStack;

public final class BankItemEntry {
    private final ItemStack representative;
    private final ItemMetadata metadata;
    private final int totalCount;
    private final List<SlotRef> locations;
    private final boolean grouped;

    public BankItemEntry(
            ItemStack representative,
            ItemMetadata metadata,
            int totalCount,
            List<SlotRef> locations,
            boolean grouped) {
        this.representative = representative.copyWithCount(1);
        this.metadata = metadata;
        this.totalCount = totalCount;
        this.locations = Collections.unmodifiableList(locations);
        this.grouped = grouped;
    }

    public ItemStack representative() {
        return representative;
    }

    public ItemMetadata metadata() {
        return metadata;
    }

    public int totalCount() {
        return totalCount;
    }

    public List<SlotRef> locations() {
        return locations;
    }

    public boolean grouped() {
        return grouped;
    }

    /**
     * Deterministic persistent key used for pinning items across sessions (MMB click).
     * Distinguishes items with different rolls/lore while matching identical stackable items.
     */
    public String pinKey() {
        return computePinKey(representative, metadata);
    }

    public static String computePinKey(ItemStack stack, ItemMetadata meta) {
        String itemId = stack == null || stack.isEmpty() ? "" : stack.getItem().toString();
        return itemId
                + "|"
                + meta.plainNameLower()
                + "|"
                + meta.rarity().name()
                + "|"
                + meta.combatLevel()
                + "|"
                + meta.ingredientTier()
                + "|"
                + meta.lorePlainLower().hashCode();
    }

    public int firstPage() {
        return locations.isEmpty() ? 1 : locations.getFirst().page();
    }

    public int firstSlot() {
        return locations.isEmpty() ? 0 : locations.getFirst().slotIndex();
    }

    public boolean isOnPage(int page) {
        for (SlotRef ref : locations) {
            if (ref.page() == page) {
                return true;
            }
        }
        return false;
    }

    public Set<Integer> distinctPages() {
        Set<Integer> pages = new LinkedHashSet<>();
        for (SlotRef ref : locations) {
            pages.add(ref.page());
        }
        return pages;
    }

    public String pagesSummary() {
        Set<Integer> pages = distinctPages();
        if (pages.isEmpty()) {
            return "-";
        }
        if (pages.size() <= 4) {
            return pages.stream().map(String::valueOf).collect(Collectors.joining(", "));
        }
        return pages.stream().limit(3).map(String::valueOf).collect(Collectors.joining(", "))
                + " +"
                + (pages.size() - 3);
    }

    public static String formatCompactCount(int count) {
        if (count >= 1_000_000) {
            return String.format("%.1fM", count / 1_000_000.0);
        }
        if (count >= 10_000) {
            return (count / 1000) + "K";
        }
        if (count >= 1_000) {
            return String.format("%.1fK", count / 1000.0);
        }
        return String.valueOf(count);
    }
}
