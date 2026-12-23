package com.wynnmestorage.transfer;

import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.model.BankItemEntry;
import com.wynnmestorage.model.SlotRef;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/**
 * Pure planner for compacting (merging) partial stacks of identical items across
 * a multi-page Wynncraft bank to free up storage slots.
 *
 * Strategy:
 *   1. Compute exact freeable slot count per item: partialSlots - ceil(sum / maxStackSize).
 *      Items where freeable == 0 (e.g. 50 + 30 = 80 with maxStack 64) are skipped so no clicks are wasted.
 *   2. Phase 1 (Same-page merges): merge partial stacks on the same page directly (0 buffer slots needed).
 *   3. Phase 2 (Cross-page merges): pull a donor partial stack into 1 empty player inventory buffer slot,
 *      navigate to target partial stack(s), and deposit into them until the buffer is empty.
 */
public final class CompactionPlanner {
    private CompactionPlanner() {}

    public sealed interface Step {
        record SamePageMerge(int page, int donorSlot, int targetSlot, int donorCount, int targetCount, int maxStack, ItemStack template)
                implements Step {}

        record PullToBuffer(int donorPage, int donorSlot, int donorCount, int maxStack, ItemStack template)
                implements Step {}

        record NeedsBufferSlot(int remainingFreeableSlots) implements Step {}

        record Done() implements Step {}
    }

    public record TargetPartial(int page, int slotIndex, int currentCount, int maxStack) {}

    /**
     * Pure calculation of how many bank slots can be freed for a single item type.
     */
    public static int countFreeableSlots(List<SlotRef> locations, int maxStackSize) {
        if (maxStackSize <= 1 || locations == null || locations.size() < 2) {
            return 0;
        }
        int partialCount = 0;
        long partialSum = 0;
        for (SlotRef ref : locations) {
            if (ref.count() > 0 && ref.count() < maxStackSize) {
                partialCount++;
                partialSum += ref.count();
            }
        }
        if (partialCount < 2) {
            return 0;
        }
        int minSlotsNeeded = (int) ((partialSum + maxStackSize - 1) / maxStackSize);
        return Math.max(0, partialCount - minSlotsNeeded);
    }

    /**
     * Counts total storage slots that can be freed across the entire scanned bank.
     */
    public static int totalFreeableSlots(BankIndex index) {
        if (index == null) {
            return 0;
        }
        int total = 0;
        for (BankItemEntry entry : index.buildEntries(true)) {
            int maxStack = entry.representative().getMaxStackSize();
            total += countFreeableSlots(entry.locations(), maxStack);
        }
        return total;
    }

    /**
     * Pure helper for selecting a same-page merge from a list of partial slots of one item.
     * Prefers {@code currentPage} first, then lowest page; merges smallest partial into largest partial on that page.
     */
    public static Optional<SlotRef[]> findSamePagePair(List<SlotRef> locations, int maxStackSize, int currentPage) {
        if (countFreeableSlots(locations, maxStackSize) <= 0) {
            return Optional.empty();
        }
        Map<Integer, List<SlotRef>> byPage = new LinkedHashMap<>();
        for (SlotRef ref : locations) {
            if (ref.count() > 0 && ref.count() < maxStackSize) {
                byPage.computeIfAbsent(ref.page(), k -> new ArrayList<>()).add(ref);
            }
        }

        List<SlotRef> chosenPageList = null;
        if (byPage.containsKey(currentPage) && byPage.get(currentPage).size() >= 2) {
            chosenPageList = byPage.get(currentPage);
        } else {
            for (List<SlotRef> pageList : byPage.values()) {
                if (pageList.size() >= 2) {
                    chosenPageList = pageList;
                    break;
                }
            }
        }
        if (chosenPageList == null) {
            return Optional.empty();
        }

        // Sort ascending by count (smallest = donor, largest = target)
        List<SlotRef> sorted = new ArrayList<>(chosenPageList);
        sorted.sort(Comparator.comparingInt(SlotRef::count).thenComparingInt(SlotRef::slotIndex));
        SlotRef donor = sorted.getFirst();
        SlotRef target = sorted.getLast();
        // If equal counts, keep the earlier slot index as target so items pack toward top-left
        if (donor.count() == target.count() && donor.slotIndex() < target.slotIndex()) {
            SlotRef tmp = donor;
            donor = target;
            target = tmp;
        }
        return Optional.of(new SlotRef[] {donor, target});
    }

    /**
     * Pure helper for selecting the best donor partial stack to pull into the player inventory buffer
     * for cross-page merging.
     * Prefers a donor that fits completely into another page's partial stack (and prefers currentPage to save jumps),
     * otherwise picks the smallest partial stack on the highest page (for multi-target distribution like 40+40+40).
     */
    public static Optional<SlotRef> findCrossPageDonor(List<SlotRef> locations, int maxStackSize, int currentPage) {
        if (countFreeableSlots(locations, maxStackSize) <= 0) {
            return Optional.empty();
        }
        List<SlotRef> partials = new ArrayList<>();
        for (SlotRef ref : locations) {
            if (ref.count() > 0 && ref.count() < maxStackSize) {
                partials.add(ref);
            }
        }
        if (partials.size() < 2) {
            return Optional.empty();
        }

        // First look for a donor that fits completely into at least one OTHER partial slot (donor + target <= maxStack)
        SlotRef bestDirectDonor = null;
        for (SlotRef donor : partials) {
            boolean fitsSomewhere = false;
            for (SlotRef target : partials) {
                if (target.page() == donor.page() && target.slotIndex() == donor.slotIndex()) {
                    continue;
                }
                if (donor.count() + target.count() <= maxStackSize) {
                    fitsSomewhere = true;
                    break;
                }
            }
            if (!fitsSomewhere) {
                continue;
            }
            if (bestDirectDonor == null) {
                bestDirectDonor = donor;
            } else {
                // Prefer donor already on currentPage (0 jumps to pull!), else higher page, else smaller count
                boolean donorIsCurrent = donor.page() == currentPage;
                boolean bestIsCurrent = bestDirectDonor.page() == currentPage;
                if (donorIsCurrent && !bestIsCurrent) {
                    bestDirectDonor = donor;
                } else if (donorIsCurrent == bestIsCurrent) {
                    if (donor.page() > bestDirectDonor.page()
                            || (donor.page() == bestDirectDonor.page() && donor.count() < bestDirectDonor.count())) {
                        bestDirectDonor = donor;
                    }
                }
            }
        }
        if (bestDirectDonor != null) {
            return Optional.of(bestDirectDonor);
        }

        // Multi-target distribution (e.g. 40 + 40 + 40 across 3 pages):
        // Pull smallest stack on currentPage if available, otherwise smallest stack on highest page
        return partials.stream()
                .min(Comparator.comparingInt((SlotRef s) -> s.page() == currentPage ? 0 : 1)
                        .thenComparingInt(SlotRef::count)
                        .thenComparing(Comparator.comparingInt(SlotRef::page).reversed()))
                .stream()
                .findFirst();
    }

    /**
     * Finds the best existing partial stack in the bank to merge {@code bufferCount} items into.
     * Prefers an exact/complete fit on currentPage, then complete fit on lowest page, then lowest page partial stack.
     */
    public static Optional<TargetPartial> findBestBufferMergeTarget(
            List<SlotRef> bankLocations, int maxStackSize, int bufferCount, int currentPage) {
        if (maxStackSize <= 1 || bankLocations == null || bankLocations.isEmpty() || bufferCount <= 0) {
            return Optional.empty();
        }
        List<SlotRef> partials = new ArrayList<>();
        for (SlotRef ref : bankLocations) {
            if (ref.count() > 0 && ref.count() < maxStackSize) {
                partials.add(ref);
            }
        }
        if (partials.isEmpty()) {
            return Optional.empty();
        }

        SlotRef chosen = partials.stream()
                .min(Comparator.comparingInt((SlotRef s) -> (s.count() + bufferCount <= maxStackSize) ? 0 : 1)
                        .thenComparingInt(s -> s.page() == currentPage ? 0 : 1)
                        .thenComparingInt(SlotRef::page)
                        .thenComparingInt(SlotRef::slotIndex))
                .orElse(partials.getFirst());

        return Optional.of(new TargetPartial(chosen.page(), chosen.slotIndex(), chosen.count(), maxStackSize));
    }

    /**
     * Plans the next compaction action across the whole bank when the buffer slot is currently empty.
     */
    public static Step planNextStep(BankIndex index, int currentPage, boolean hasEmptyBufferSlot) {
        List<BankItemEntry> entries = index.buildEntries(true);
        int totalFreeable = 0;

        // Pass 1: Same-page merges on currentPage first (zero jumps!)
        for (BankItemEntry entry : entries) {
            int maxStack = entry.representative().getMaxStackSize();
            int freeable = countFreeableSlots(entry.locations(), maxStack);
            if (freeable <= 0) continue;
            totalFreeable += freeable;

            Optional<SlotRef[]> pair = findSamePagePair(entry.locations(), maxStack, currentPage);
            if (pair.isPresent() && pair.get()[0].page() == currentPage) {
                SlotRef donor = pair.get()[0];
                SlotRef target = pair.get()[1];
                return new Step.SamePageMerge(
                        donor.page(),
                        donor.slotIndex(),
                        target.slotIndex(),
                        donor.count(),
                        target.count(),
                        maxStack,
                        entry.representative());
            }
        }

        if (totalFreeable == 0) {
            return new Step.Done();
        }

        // Pass 2: Same-page merges on any other page (pick lowest page to scan sequentially)
        Step.SamePageMerge bestOtherPageMerge = null;
        for (BankItemEntry entry : entries) {
            int maxStack = entry.representative().getMaxStackSize();
            Optional<SlotRef[]> pair = findSamePagePair(entry.locations(), maxStack, currentPage);
            if (pair.isPresent()) {
                SlotRef donor = pair.get()[0];
                SlotRef target = pair.get()[1];
                if (bestOtherPageMerge == null || donor.page() < bestOtherPageMerge.page()) {
                    bestOtherPageMerge = new Step.SamePageMerge(
                            donor.page(),
                            donor.slotIndex(),
                            target.slotIndex(),
                            donor.count(),
                            target.count(),
                            maxStack,
                            entry.representative());
                }
            }
        }
        if (bestOtherPageMerge != null) {
            return bestOtherPageMerge;
        }

        // Pass 3: Cross-page merges via 1 empty player inventory buffer slot
        if (!hasEmptyBufferSlot) {
            return new Step.NeedsBufferSlot(totalFreeable);
        }

        Step.PullToBuffer bestPull = null;
        for (BankItemEntry entry : entries) {
            int maxStack = entry.representative().getMaxStackSize();
            Optional<SlotRef> donorOpt = findCrossPageDonor(entry.locations(), maxStack, currentPage);
            if (donorOpt.isPresent()) {
                SlotRef donor = donorOpt.get();
                Step.PullToBuffer cand = new Step.PullToBuffer(
                        donor.page(), donor.slotIndex(), donor.count(), maxStack, entry.representative());
                if (bestPull == null) {
                    bestPull = cand;
                } else {
                    boolean candCurrent = cand.donorPage() == currentPage;
                    boolean bestCurrent = bestPull.donorPage() == currentPage;
                    if (candCurrent && !bestCurrent) {
                        bestPull = cand;
                    } else if (candCurrent == bestCurrent && cand.donorPage() > bestPull.donorPage()) {
                        bestPull = cand;
                    }
                }
            }
        }

        return bestPull != null ? bestPull : new Step.Done();
    }

    /**
     * Plans the exact click sequence for merging {@code donorSlot} into {@code targetSlot}
     * on the currently open container (works for both same-page bank->bank and buffer->bank).
     * Guarantees an empty cursor after completion even on stack overflow.
     */
    public static List<TransferStepPlanner.ClickAction> planMergeClicks(
            int donorSlot, int donorCount, int targetSlot, int targetCount, int maxStackSize) {
        if (donorCount <= 0 || targetCount >= maxStackSize || donorSlot == targetSlot) {
            return List.of();
        }
        List<TransferStepPlanner.ClickAction> clicks = new ArrayList<>(3);
        clicks.add(TransferStepPlanner.ClickAction.leftPickup(donorSlot));
        clicks.add(TransferStepPlanner.ClickAction.leftPickup(targetSlot));
        if (donorCount + targetCount > maxStackSize) {
            // Put overflow remainder back into donorSlot so cursor is guaranteed empty
            clicks.add(TransferStepPlanner.ClickAction.leftPickup(donorSlot));
        }
        return clicks;
    }
}
