package com.wynnmestorage.model;

import com.wynnmestorage.bank.StorageType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.world.item.ItemStack;

/**
 * In-memory snapshot of all scanned bank pages, providing stack merging/grouping,
 * free/partial slot discovery for deposits, and live incremental updates.
 */
public final class BankIndex {
    private final Map<Integer, List<ItemStack>> pageSnapshots = new TreeMap<>();
    private int knownUnlockedPages = 1;
    private long revision = 0;

    public record TargetBankSlot(int page, int slotIndex, int currentCount, int maxStackSize) {
        public int freeSpace() {
            return Math.max(0, maxStackSize - currentCount);
        }

        public boolean isEmpty() {
            return currentCount == 0;
        }
    }

    public void clear() {
        pageSnapshots.clear();
        knownUnlockedPages = 1;
        revision++;
    }

    public void updatePage(int page, List<ItemStack> rawContainerItems) {
        if (page < 1 || rawContainerItems == null) {
            return;
        }
        List<ItemStack> copy = new ArrayList<>(StorageType.STORAGE_SLOT_COUNT);
        int limit = Math.min(StorageType.STORAGE_SLOT_COUNT, rawContainerItems.size());
        for (int i = 0; i < StorageType.STORAGE_SLOT_COUNT; i++) {
            ItemStack stack = i < limit ? rawContainerItems.get(i) : ItemStack.EMPTY;
            copy.add(stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        }
        pageSnapshots.put(page, copy);
        if (page > knownUnlockedPages) {
            knownUnlockedPages = page;
        }
        revision++;
    }

    /**
     * Syncs the cached snapshot of {@code page} from live container slots only when at least one
     * slot in 0..44 differs in item, components, or count. Keeps client-predicted manual clicks
     * immediately reflected even when the server sends no redundant SetSlot confirmation packets.
     */
    public boolean updatePageIfChanged(int page, List<ItemStack> liveContainerItems) {
        if (page < 1 || liveContainerItems == null) {
            return false;
        }
        List<ItemStack> existing = pageSnapshots.get(page);
        if (existing != null && existing.size() == StorageType.STORAGE_SLOT_COUNT) {
            int limit = Math.min(StorageType.STORAGE_SLOT_COUNT, liveContainerItems.size());
            boolean changed = false;
            for (int i = 0; i < StorageType.STORAGE_SLOT_COUNT; i++) {
                ItemStack prev = existing.get(i);
                ItemStack curr = i < limit ? liveContainerItems.get(i) : ItemStack.EMPTY;
                if (curr == null) curr = ItemStack.EMPTY;
                if (prev == null) prev = ItemStack.EMPTY;
                if (prev.isEmpty() != curr.isEmpty()) {
                    changed = true;
                    break;
                }
                if (!prev.isEmpty()
                        && (prev.getCount() != curr.getCount() || !ItemStack.isSameItemSameComponents(prev, curr))) {
                    changed = true;
                    break;
                }
            }
            if (!changed) {
                return false;
            }
        }
        updatePage(page, liveContainerItems);
        return true;
    }

    public void updateSingleSlot(int page, int slotIndex, ItemStack stack) {
        if (page < 1 || slotIndex < 0 || slotIndex >= StorageType.STORAGE_SLOT_COUNT) {
            return;
        }
        List<ItemStack> slots = pageSnapshots.get(page);
        if (slots == null) {
            return;
        }
        slots.set(slotIndex, stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        revision++;
    }

    public void setKnownUnlockedPages(int count) {
        if (count >= 1) {
            this.knownUnlockedPages = count;
        }
    }

    public int knownUnlockedPages() {
        return knownUnlockedPages;
    }

    public int scannedPageCount() {
        return pageSnapshots.size();
    }

    public boolean hasPage(int page) {
        return pageSnapshots.containsKey(page);
    }

    public long revision() {
        return revision;
    }

    public int totalUsedSlots() {
        int used = 0;
        for (List<ItemStack> slots : pageSnapshots.values()) {
            for (ItemStack stack : slots) {
                if (stack != null && !stack.isEmpty()) {
                    used++;
                }
            }
        }
        return used;
    }

    public int totalCapacitySlots() {
        return Math.max(knownUnlockedPages, pageSnapshots.size()) * StorageType.STORAGE_SLOT_COUNT;
    }

    public int totalItemCount() {
        int sum = 0;
        for (List<ItemStack> slots : pageSnapshots.values()) {
            for (ItemStack stack : slots) {
                if (stack != null && !stack.isEmpty()) {
                    sum += stack.getCount();
                }
            }
        }
        return sum;
    }

    public List<Integer> scannedPages() {
        return new ArrayList<>(pageSnapshots.keySet());
    }

    public Map<Integer, List<ItemStack>> snapshotPagesCopy() {
        Map<Integer, List<ItemStack>> copy = new TreeMap<>();
        for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
            List<ItemStack> slotCopies = new ArrayList<>(entry.getValue().size());
            for (ItemStack s : entry.getValue()) {
                slotCopies.add(s == null || s.isEmpty() ? ItemStack.EMPTY : s.copy());
            }
            copy.put(entry.getKey(), slotCopies);
        }
        return copy;
    }

    public void loadCachedPages(Map<Integer, List<ItemStack>> cachedPages, int knownPages) {
        pageSnapshots.clear();
        if (cachedPages != null) {
            for (Map.Entry<Integer, List<ItemStack>> entry : cachedPages.entrySet()) {
                if (entry.getKey() >= 1 && entry.getValue() != null) {
                    updatePage(entry.getKey(), entry.getValue());
                }
            }
        }
        this.knownUnlockedPages = Math.max(knownPages, Math.max(1, this.knownUnlockedPages));
        revision++;
    }

    /**
     * Builds the unified ME list of items across all scanned pages.
     * When groupIdentical is true, identical stacks (same item + same DataComponents) are merged
     * into a single entry with summed total count and all source (page, slot, count) locations.
     */
    public List<BankItemEntry> buildEntries(boolean groupIdentical) {
        if (pageSnapshots.isEmpty()) {
            return List.of();
        }
        if (!groupIdentical) {
            List<BankItemEntry> flat = new ArrayList<>();
            for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
                int page = entry.getKey();
                List<ItemStack> slots = entry.getValue();
                for (int slot = 0; slot < slots.size(); slot++) {
                    ItemStack stack = slots.get(slot);
                    if (stack == null || stack.isEmpty()) {
                        continue;
                    }
                    flat.add(new BankItemEntry(
                            stack,
                            ItemClassifier.classify(stack),
                            stack.getCount(),
                            List.of(new SlotRef(page, slot, stack.getCount())),
                            false));
                }
            }
            return flat;
        }

        // Grouping by exact ItemStack.isSameItemSameComponents (bucketed by Item + hoverName for O(1) lookup)
        Map<String, List<MutableGroup>> buckets = new TreeMap<>();
        List<MutableGroup> orderedGroups = new ArrayList<>();

        for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
            int page = entry.getKey();
            List<ItemStack> slots = entry.getValue();
            for (int slot = 0; slot < slots.size(); slot++) {
                ItemStack stack = slots.get(slot);
                if (stack == null || stack.isEmpty()) {
                    continue;
                }
                String bucketKey = stack.getItem().toString() + "|" + stack.getHoverName().getString();
                List<MutableGroup> candidates = buckets.computeIfAbsent(bucketKey, k -> new ArrayList<>());
                MutableGroup matched = null;
                for (MutableGroup g : candidates) {
                    if (ItemStack.isSameItemSameComponents(g.representative, stack)) {
                        matched = g;
                        break;
                    }
                }
                if (matched == null) {
                    matched = new MutableGroup(stack.copyWithCount(1), ItemClassifier.classify(stack));
                    candidates.add(matched);
                    orderedGroups.add(matched);
                }
                matched.totalCount += stack.getCount();
                matched.locations.add(new SlotRef(page, slot, stack.getCount()));
            }
        }

        List<BankItemEntry> result = new ArrayList<>(orderedGroups.size());
        for (MutableGroup g : orderedGroups) {
            Collections.sort(g.locations);
            result.add(new BankItemEntry(g.representative, g.metadata, g.totalCount, g.locations, true));
        }
        return result;
    }

    /**
     * Finds all bank locations currently holding an item matching {@code template}.
     */
    public List<SlotRef> findMatchingLocations(ItemStack template) {
        if (template == null || template.isEmpty()) {
            return List.of();
        }
        List<SlotRef> found = new ArrayList<>();
        for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
            int page = entry.getKey();
            List<ItemStack> slots = entry.getValue();
            for (int slot = 0; slot < slots.size(); slot++) {
                ItemStack stack = slots.get(slot);
                if (stack != null && !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, template)) {
                    found.add(new SlotRef(page, slot, stack.getCount()));
                }
            }
        }
        found.sort(Comparator.naturalOrder());
        return found;
    }

    public int countMatchingInBank(ItemStack template) {
        int total = 0;
        for (SlotRef ref : findMatchingLocations(template)) {
            total += ref.count();
        }
        return total;
    }

    /**
     * Finds the best bank slot to deposit {@code template}:
     * 1. Existing partial stack of the same item (preferring currentPage first)
     * 2. Empty slot on a page that already contains the same item (keeps items organized)
     * 3. Empty slot on currentPage
     * 4. First empty slot on any scanned page
     */
    public Optional<TargetBankSlot> findBestDepositSlot(ItemStack template, int currentPage) {
        if (template == null || template.isEmpty()) {
            return Optional.empty();
        }
        int maxStack = template.getMaxStackSize();

        // 1. Existing partial stack (prefer current page, then lowest page)
        if (maxStack > 1) {
            TargetBankSlot bestPartial = null;
            for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
                int page = entry.getKey();
                List<ItemStack> slots = entry.getValue();
                for (int slot = 0; slot < slots.size(); slot++) {
                    ItemStack stack = slots.get(slot);
                    if (stack != null
                            && !stack.isEmpty()
                            && stack.getCount() < maxStack
                            && ItemStack.isSameItemSameComponents(stack, template)) {
                        TargetBankSlot candidate = new TargetBankSlot(page, slot, stack.getCount(), maxStack);
                        if (page == currentPage) {
                            return Optional.of(candidate);
                        }
                        if (bestPartial == null) {
                            bestPartial = candidate;
                        }
                    }
                }
            }
            if (bestPartial != null) {
                return Optional.of(bestPartial);
            }
        }

        // 2. Empty slot on a page that already contains this item
        for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
            int page = entry.getKey();
            List<ItemStack> slots = entry.getValue();
            boolean pageHasItem = false;
            int firstEmpty = -1;
            for (int slot = 0; slot < slots.size(); slot++) {
                ItemStack stack = slots.get(slot);
                if (stack == null || stack.isEmpty()) {
                    if (firstEmpty == -1) {
                        firstEmpty = slot;
                    }
                } else if (ItemStack.isSameItemSameComponents(stack, template)) {
                    pageHasItem = true;
                }
            }
            if (pageHasItem && firstEmpty != -1) {
                return Optional.of(new TargetBankSlot(page, firstEmpty, 0, maxStack));
            }
        }

        // 3. Empty slot on currentPage
        List<ItemStack> currentSlots = pageSnapshots.get(currentPage);
        if (currentSlots != null) {
            for (int slot = 0; slot < currentSlots.size(); slot++) {
                ItemStack stack = currentSlots.get(slot);
                if (stack == null || stack.isEmpty()) {
                    return Optional.of(new TargetBankSlot(currentPage, slot, 0, maxStack));
                }
            }
        }

        // 4. First empty slot on any scanned page
        for (Map.Entry<Integer, List<ItemStack>> entry : pageSnapshots.entrySet()) {
            int page = entry.getKey();
            List<ItemStack> slots = entry.getValue();
            for (int slot = 0; slot < slots.size(); slot++) {
                ItemStack stack = slots.get(slot);
                if (stack == null || stack.isEmpty()) {
                    return Optional.of(new TargetBankSlot(page, slot, 0, maxStack));
                }
            }
        }

        return Optional.empty();
    }

    private static final class MutableGroup {
        final ItemStack representative;
        final ItemMetadata metadata;
        int totalCount;
        final List<SlotRef> locations = new ArrayList<>();

        MutableGroup(ItemStack representative, ItemMetadata metadata) {
            this.representative = representative;
            this.metadata = metadata;
        }
    }
}
