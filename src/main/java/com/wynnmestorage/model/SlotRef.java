package com.wynnmestorage.model;

public record SlotRef(int page, int slotIndex, int count) implements Comparable<SlotRef> {
    @Override
    public int compareTo(SlotRef other) {
        int cmp = Integer.compare(this.page, other.page);
        if (cmp != 0) {
            return cmp;
        }
        return Integer.compare(this.slotIndex, other.slotIndex);
    }
}
