package com.wynnmestorage.transfer;

import static org.junit.jupiter.api.Assertions.*;

import com.wynnmestorage.transfer.TransferStepPlanner.ClickAction;
import java.util.List;
import net.minecraft.world.inventory.ContainerInput;
import org.junit.jupiter.api.Test;

final class TransferStepPlannerTest {

    /**
     * Faithfully simulates Minecraft PICKUP left/right clicks between two compatible slots + cursor.
     */
    private static void simulateAndAssert(int available, int amount, int destCount, int maxStack) {
        final int srcSlot = 10;
        final int dstSlot = 60;

        List<ClickAction> actions = TransferStepPlanner.planTransfer(
                srcSlot, available, dstSlot, destCount, maxStack, amount, false);

        assertFalse(actions.isEmpty(), "Expected non-empty actions for avail=" + available + ", amt=" + amount);

        int src = available;
        int dst = destCount;
        int cursor = 0;

        for (ClickAction action : actions) {
            assertEquals(ContainerInput.PICKUP, action.input(), "Non-quickMove plan should use PICKUP");
            boolean isSrc = action.slotIndex() == srcSlot;
            boolean isDst = action.slotIndex() == dstSlot;
            assertTrue(isSrc || isDst, "Unexpected slot " + action.slotIndex());

            int slotCount = isSrc ? src : dst;

            if (action.button() == TransferStepPlanner.LEFT_CLICK) {
                if (cursor == 0) {
                    // Pick up entire slot
                    cursor = slotCount;
                    slotCount = 0;
                } else {
                    // Merge cursor into slot up to maxStack
                    int canPlace = Math.min(cursor, maxStack - slotCount);
                    slotCount += canPlace;
                    cursor -= canPlace;
                }
            } else if (action.button() == TransferStepPlanner.RIGHT_CLICK) {
                if (cursor == 0) {
                    // Pick up ceil(slotCount / 2)
                    int take = (slotCount + 1) / 2;
                    cursor = take;
                    slotCount -= take;
                } else {
                    // Place 1 item into slot
                    assertTrue(slotCount < maxStack, "Slot overflow on right-click place!");
                    slotCount += 1;
                    cursor -= 1;
                }
            } else {
                fail("Unexpected button " + action.button());
            }

            assertTrue(slotCount >= 0 && slotCount <= maxStack, "Invalid slot count: " + slotCount);
            assertTrue(cursor >= 0 && cursor <= maxStack, "Invalid cursor count: " + cursor);

            if (isSrc) {
                src = slotCount;
            } else {
                dst = slotCount;
            }
        }

        assertEquals(0, cursor, "Cursor must be empty after transfer (avail=" + available + ", amt=" + amount + ", dst=" + destCount + ")");
        assertEquals(available - amount, src, "Source final count mismatch");
        assertEquals(destCount + amount, dst, "Dest final count mismatch");
    }

    @Test
    void exhaustivelyVerifiesAllPartialTransfersUpTo64() {
        // Test all combinations into empty slot (1..64)
        for (int avail = 1; avail <= 64; avail++) {
            for (int amt = 1; amt <= avail; amt++) {
                simulateAndAssert(avail, amt, 0, 64);
            }
        }
        // Test representative partial destination counts across full range
        int[] destSamples = {1, 5, 16, 31, 32, 48, 63};
        for (int dest : destSamples) {
            for (int avail = 1; avail <= 64; avail++) {
                int maxAmt = Math.min(avail, 64 - dest);
                for (int amt = 1; amt <= maxAmt; amt++) {
                    simulateAndAssert(avail, amt, dest, 64);
                }
            }
        }
        // Test small maxStackSize = 16 (e.g., pearls/bottles/etc.) and 1 (unstackable gear)
        for (int avail = 1; avail <= 16; avail++) {
            for (int amt = 1; amt <= avail; amt++) {
                simulateAndAssert(avail, amt, 0, 16);
            }
        }
        simulateAndAssert(1, 1, 0, 1);
    }

    @Test
    void verifiesOptimalClickCounts() {
        // Full stack with quickMove -> 1 click
        assertEquals(1, TransferStepPlanner.planTransfer(0, 64, 54, 0, 64, 64, true).size());
        // Half stack (32 of 64) -> 2 clicks (Right-pick, Left-place)
        assertEquals(2, TransferStepPlanner.planTransfer(0, 64, 54, 0, 64, 32, false).size());
        // Quarter stack (16 of 64 into empty) -> 4 clicks (double-half split)
        assertEquals(4, TransferStepPlanner.planTransfer(0, 64, 54, 0, 64, 16, false).size());
        // 3/4 stack (48 of 64 into empty) -> 4 clicks (Strategy E)
        assertEquals(4, TransferStepPlanner.planTransfer(0, 64, 54, 0, 64, 48, false).size());
        // Single item (1 of 64) -> 3 clicks (L-pick, R-place 1, L-putback)
        assertEquals(3, TransferStepPlanner.planTransfer(0, 64, 54, 0, 64, 1, false).size());
    }
}
