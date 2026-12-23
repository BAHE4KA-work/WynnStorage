package com.wynnmestorage.transfer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.inventory.ContainerInput;

/**
 * Pure planner that computes the minimum-click container input sequence
 * to transfer an exact {@code amount} of items from {@code sourceSlot} to {@code destSlot}
 * without leaving any items on the cursor or overflowing either slot.
 */
public final class TransferStepPlanner {
    public static final int LEFT_CLICK = 0;
    public static final int RIGHT_CLICK = 1;

    public record ClickAction(int slotIndex, int button, ContainerInput input) {
        public static ClickAction leftPickup(int slot) {
            return new ClickAction(slot, LEFT_CLICK, ContainerInput.PICKUP);
        }

        public static ClickAction rightPickup(int slot) {
            return new ClickAction(slot, RIGHT_CLICK, ContainerInput.PICKUP);
        }

        public static ClickAction quickMove(int slot) {
            return new ClickAction(slot, LEFT_CLICK, ContainerInput.QUICK_MOVE);
        }
    }

    private TransferStepPlanner() {}

    /**
     * Plans the shortest valid click sequence to move {@code amount} items from {@code sourceSlot}
     * (currently containing {@code available} items) into {@code destSlot}
     * (currently containing {@code destCount} items, with {@code maxStackSize - destCount >= amount}).
     *
     * @param allowQuickMove true if a single Shift-Left-Click on sourceSlot is allowed when moving the full stack
     */
    public static List<ClickAction> planTransfer(
            int sourceSlot,
            int available,
            int destSlot,
            int destCount,
            int maxStackSize,
            int amount,
            boolean allowQuickMove) {

        if (amount <= 0 || available <= 0 || sourceSlot == destSlot) {
            return List.of();
        }
        int clampedAmount = Math.min(amount, available);
        int destSpace = Math.max(0, maxStackSize - destCount);
        if (destSpace < clampedAmount) {
            clampedAmount = destSpace;
        }
        if (clampedAmount <= 0) {
            return List.of();
        }

        // Full stack transfer
        if (clampedAmount == available) {
            if (allowQuickMove) {
                return List.of(ClickAction.quickMove(sourceSlot));
            }
            return List.of(ClickAction.leftPickup(sourceSlot), ClickAction.leftPickup(destSlot));
        }

        // Partial stack transfer (1 <= clampedAmount < available)
        List<ClickAction> best = null;

        // Strategy A: Left-pick all -> Right-place `clampedAmount` into dest -> Left-place remainder back to source
        List<ClickAction> stratA = new ArrayList<>(clampedAmount + 2);
        stratA.add(ClickAction.leftPickup(sourceSlot));
        for (int i = 0; i < clampedAmount; i++) {
            stratA.add(ClickAction.rightPickup(destSlot));
        }
        stratA.add(ClickAction.leftPickup(sourceSlot));
        best = stratA;

        // Strategy B: Left-pick all -> Right-place `putBack` into source -> Left-place `clampedAmount` into dest
        int putBack = available - clampedAmount;
        if (putBack + 2 < best.size()) {
            List<ClickAction> stratB = new ArrayList<>(putBack + 2);
            stratB.add(ClickAction.leftPickup(sourceSlot));
            for (int i = 0; i < putBack; i++) {
                stratB.add(ClickAction.rightPickup(sourceSlot));
            }
            stratB.add(ClickAction.leftPickup(destSlot));
            best = stratB;
        }

        // Strategy C: Right-pick half = ceil(available / 2) -> if clampedAmount <= half,
        // Right-place (half - clampedAmount) back to source -> Left-place clampedAmount into dest
        int half = (available + 1) / 2;
        if (clampedAmount <= half) {
            int extra = half - clampedAmount;
            if (extra + 2 < best.size()) {
                List<ClickAction> stratC = new ArrayList<>(extra + 2);
                stratC.add(ClickAction.rightPickup(sourceSlot));
                for (int i = 0; i < extra; i++) {
                    stratC.add(ClickAction.rightPickup(sourceSlot));
                }
                stratC.add(ClickAction.leftPickup(destSlot));
                best = stratC;
            }
        }

        // Strategy D (only when dest is empty): Double-half split!
        // R source (cursor=half, src=avail-half) -> L dest (dst=half) -> R dest (cursor=ceil(half/2), dst=floor(half/2))
        // -> if clampedAmount >= floor(half/2) && clampedAmount < half:
        //    R dest (clampedAmount - floor(half/2)) times -> L source (puts remaining cursor back safely)
        if (destCount == 0 && half >= 2 && maxStackSize >= half) {
            int keptInDest = half / 2; // floor(half / 2)
            if (clampedAmount >= keptInDest && clampedAmount < half) {
                int addToDest = clampedAmount - keptInDest;
                int totalClicks = 4 + addToDest;
                if (totalClicks < best.size()) {
                    List<ClickAction> stratD = new ArrayList<>(totalClicks);
                    stratD.add(ClickAction.rightPickup(sourceSlot));
                    stratD.add(ClickAction.leftPickup(destSlot));
                    stratD.add(ClickAction.rightPickup(destSlot));
                    for (int i = 0; i < addToDest; i++) {
                        stratD.add(ClickAction.rightPickup(destSlot));
                    }
                    stratD.add(ClickAction.leftPickup(sourceSlot));
                    best = stratD;
                }
            }
        }

        // Strategy E (only when dest is empty and clampedAmount > half):
        // R source (cursor=half) -> L dest (dst=half, src=avail-half) ->
        // now move remaining (clampedAmount - half) from source (which has avail-half) to dest (which has half)!
        if (destCount == 0 && clampedAmount > half && (available - half) > 0) {
            int remainingNeeded = clampedAmount - half;
            int remainingInSource = available - half;
            int secondHalf = (remainingInSource + 1) / 2;
            if (remainingNeeded <= secondHalf) {
                int extra2 = secondHalf - remainingNeeded;
                int totalClicks = 2 + 2 + extra2;
                if (totalClicks < best.size()) {
                    List<ClickAction> stratE = new ArrayList<>(totalClicks);
                    stratE.add(ClickAction.rightPickup(sourceSlot));
                    stratE.add(ClickAction.leftPickup(destSlot));
                    stratE.add(ClickAction.rightPickup(sourceSlot));
                    for (int i = 0; i < extra2; i++) {
                        stratE.add(ClickAction.rightPickup(sourceSlot));
                    }
                    stratE.add(ClickAction.leftPickup(destSlot));
                    best = stratE;
                }
            }
        }

        return best;
    }
}
