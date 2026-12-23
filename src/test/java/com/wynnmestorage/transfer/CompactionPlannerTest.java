package com.wynnmestorage.transfer;

import static org.junit.jupiter.api.Assertions.*;

import com.wynnmestorage.model.SlotRef;
import com.wynnmestorage.transfer.TransferStepPlanner.ClickAction;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class CompactionPlannerTest {

    @Test
    void computesExactFreeableSlots() {
        // 15 + 23 = 38 <= 64 -> 2 slots -> 1 slot (1 freed!)
        assertEquals(
                1,
                CompactionPlanner.countFreeableSlots(
                        List.of(new SlotRef(1, 0, 15), new SlotRef(3, 5, 23)), 64));

        // 50 + 30 = 80 -> ceil(80/64) = 2 -> 0 freed (no wasted clicks!)
        assertEquals(
                0,
                CompactionPlanner.countFreeableSlots(
                        List.of(new SlotRef(1, 0, 50), new SlotRef(3, 5, 30)), 64));

        // 40 + 40 + 40 = 120 -> ceil(120/64) = 2 -> 3 - 2 = 1 slot freed!
        assertEquals(
                1,
                CompactionPlanner.countFreeableSlots(
                        List.of(new SlotRef(1, 0, 40), new SlotRef(2, 0, 40), new SlotRef(3, 0, 40)), 64));

        // 10 + 10 + 10 + 10 = 40 -> 4 - 1 = 3 slots freed!
        assertEquals(
                3,
                CompactionPlanner.countFreeableSlots(
                        List.of(
                                new SlotRef(1, 0, 10),
                                new SlotRef(1, 5, 10),
                                new SlotRef(2, 0, 10),
                                new SlotRef(4, 2, 10)),
                        64));

        // Full stacks + 1 partial -> 0 freed
        assertEquals(
                0,
                CompactionPlanner.countFreeableSlots(
                        List.of(new SlotRef(1, 0, 64), new SlotRef(1, 1, 64), new SlotRef(2, 0, 12)), 64));

        // Unstackable items (maxStack = 1) -> always 0
        assertEquals(
                0,
                CompactionPlanner.countFreeableSlots(
                        List.of(new SlotRef(1, 0, 1), new SlotRef(1, 1, 1)), 1));
    }

    /**
     * Simulates a full multi-page compaction on a single item type with virtual pages + 1 buffer slot,
     * verifying exact item conservation, empty cursor, empty buffer, and exact freed slots!
     */
    private static void simulateCompaction(List<SlotRef> initialSlots, int maxStack) {
        int[][] bank = new int[10][45]; // pages 1..9, slots 0..44
        int totalBefore = 0;
        int usedBefore = 0;
        for (SlotRef ref : initialSlots) {
            bank[ref.page()][ref.slotIndex()] = ref.count();
            totalBefore += ref.count();
            usedBefore++;
        }

        int expectedFreed = CompactionPlanner.countFreeableSlots(initialSlots, maxStack);
        int bufferCount = 0;
        int currentPage = 1;
        int guard = 0;

        while (guard++ < 100) {
            List<SlotRef> live = collectLive(bank);

            if (bufferCount > 0) {
                Optional<CompactionPlanner.TargetPartial> targetOpt =
                        CompactionPlanner.findBestBufferMergeTarget(live, maxStack, bufferCount, currentPage);
                assertTrue(targetOpt.isPresent(), "Buffer should always find a target partial stack");
                CompactionPlanner.TargetPartial target = targetOpt.get();
                currentPage = target.page();
                int[] res = simulateClicks(
                        bufferCount, bank[currentPage][target.slotIndex()], maxStack,
                        CompactionPlanner.planMergeClicks(99, bufferCount, target.slotIndex(), bank[currentPage][target.slotIndex()], maxStack),
                        99, target.slotIndex());
                bufferCount = res[0];
                bank[currentPage][target.slotIndex()] = res[1];
                continue;
            }

            // Try same-page merge first
            Optional<SlotRef[]> samePage = CompactionPlanner.findSamePagePair(live, maxStack, currentPage);
            if (samePage.isPresent()) {
                SlotRef donor = samePage.get()[0];
                SlotRef target = samePage.get()[1];
                currentPage = donor.page();
                int[] res = simulateClicks(
                        bank[currentPage][donor.slotIndex()],
                        bank[currentPage][target.slotIndex()],
                        maxStack,
                        CompactionPlanner.planMergeClicks(
                                donor.slotIndex(), donor.count(), target.slotIndex(), target.count(), maxStack),
                        donor.slotIndex(),
                        target.slotIndex());
                bank[currentPage][donor.slotIndex()] = res[0];
                bank[currentPage][target.slotIndex()] = res[1];
                continue;
            }

            // Try cross-page pull to buffer
            Optional<SlotRef> donorOpt = CompactionPlanner.findCrossPageDonor(live, maxStack, currentPage);
            if (donorOpt.isEmpty()) {
                break;
            }
            SlotRef donor = donorOpt.get();
            currentPage = donor.page();
            bufferCount = bank[currentPage][donor.slotIndex()];
            bank[currentPage][donor.slotIndex()] = 0;
        }

        assertEquals(0, bufferCount, "Buffer must be empty at end");
        List<SlotRef> finalLive = collectLive(bank);
        int totalAfter = finalLive.stream().mapToInt(SlotRef::count).sum();
        int usedAfter = finalLive.size();

        assertEquals(totalBefore, totalAfter, "Exact item count must be conserved");
        assertEquals(expectedFreed, usedBefore - usedAfter, "Must free exact optimal number of slots");
        assertEquals(0, CompactionPlanner.countFreeableSlots(finalLive, maxStack), "No more freeable slots should remain");
    }

    private static List<SlotRef> collectLive(int[][] bank) {
        List<SlotRef> out = new ArrayList<>();
        for (int p = 1; p < bank.length; p++) {
            for (int s = 0; s < bank[p].length; s++) {
                if (bank[p][s] > 0) {
                    out.add(new SlotRef(p, s, bank[p][s]));
                }
            }
        }
        return out;
    }

    private static int[] simulateClicks(
            int donorInit, int targetInit, int maxStack, List<ClickAction> clicks, int donorSlot, int targetSlot) {
        int donor = donorInit;
        int target = targetInit;
        int cursor = 0;
        for (ClickAction c : clicks) {
            assertEquals(TransferStepPlanner.LEFT_CLICK, c.button());
            boolean isDonor = c.slotIndex() == donorSlot;
            int val = isDonor ? donor : target;
            if (cursor == 0) {
                cursor = val;
                val = 0;
            } else {
                int add = Math.min(cursor, maxStack - val);
                val += add;
                cursor -= add;
            }
            if (isDonor) donor = val;
            else target = val;
        }
        assertEquals(0, cursor, "Cursor must be empty after merge clicks");
        return new int[] {donor, target};
    }

    @Test
    void endToEndCompactionScenarios() {
        // User's exact example: 15 + 23 -> 38 (same page & cross page)
        simulateCompaction(List.of(new SlotRef(1, 0, 15), new SlotRef(1, 8, 23)), 64);
        simulateCompaction(List.of(new SlotRef(1, 0, 15), new SlotRef(5, 12, 23)), 64);

        // Multi-target distribution across 3 pages: 40 + 40 + 40 -> 64 + 56 (1 slot freed!)
        simulateCompaction(
                List.of(new SlotRef(1, 2, 40), new SlotRef(3, 7, 40), new SlotRef(6, 1, 40)), 64);

        // Complex mixed same-page + cross-page compaction across 4 pages
        simulateCompaction(
                List.of(
                        new SlotRef(1, 0, 12),
                        new SlotRef(1, 3, 25),
                        new SlotRef(2, 1, 50),
                        new SlotRef(2, 9, 45),
                        new SlotRef(4, 2, 18),
                        new SlotRef(6, 4, 31)),
                64);

        // Small maxStackSize = 16
        simulateCompaction(
                List.of(new SlotRef(1, 0, 7), new SlotRef(2, 0, 5), new SlotRef(3, 0, 10)), 16);
    }
}
