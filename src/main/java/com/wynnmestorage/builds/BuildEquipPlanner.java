package com.wynnmestorage.builds;

import com.wynnmestorage.builds.BuildGearMatcher.BuildMatchReport;
import com.wynnmestorage.builds.BuildGearMatcher.CandidateItem;
import com.wynnmestorage.builds.BuildGearMatcher.ResolvedSlot;
import com.wynnmestorage.builds.BuildGearMatcher.Status;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.item.ItemStack;

/**
 * Pure-Java planner for equipping a {@link BuildLoadout} or unequipping all worn armor/accessories
 * inside {@link net.minecraft.world.inventory.InventoryMenu} (containerId = 0).
 * Orders equip swaps by ascending Skill Point requirements & descending SP bonuses so SP-granting
 * pieces are equipped first, unlocking requirements for downstream pieces.
 */
public final class BuildEquipPlanner {
    public enum StepKind {
        CLICK_SLOT,
        DONE,
        BLOCKED
    }

    public record EquipStep(
            StepKind kind,
            int targetMenuSlot,       // InventoryMenu slot 5..44 to LMB click (or -1)
            GearSlot activeGearSlot,  // Which GearSlot is being equipped/unequipped
            int nextPendingTarget,    // Target slot to place onto after lifting source (-1 if none)
            int nextPendingReturn,    // Source slot to return displaced item into (-1 if none)
            String itemName,
            String reasonKey,
            String fallbackMessage) {}

    private BuildEquipPlanner() {}

    /**
     * Plans the exact next single LMB click for equipping all available build items present in InventoryMenu.
     * Re-evaluates live from current slots + cursor so it is self-healing in both Auto and Guided modes.
     */
    public static EquipStep planNextEquipStep(
            BuildLoadout build,
            int weaponHotbarIndex,
            List<CandidateItem> inventoryCandidates,
            Set<Integer> emptyFreeMainSlots,
            Set<Integer> emptyFreeHotbarSlots,
            CandidateItem carriedCursorItem,
            int pendingTargetSlot,
            int pendingReturnSlot,
            Set<GearSlot> skippedSlots) {
        // Build quick lookup by menuSlot
        Map<Integer, CandidateItem> bySlot = new HashMap<>();
        for (CandidateItem c : inventoryCandidates) {
            if (c.sourceKind() == Status.IN_INVENTORY && c.inventoryMenuSlot() >= 0) {
                bySlot.put(c.inventoryMenuSlot(), c);
            }
        }

        // 1. Cursor is holding an item -> place it at its intended target equip slot or return displaced item to inv
        if (carriedCursorItem != null) {
            if (pendingTargetSlot >= 5 && pendingTargetSlot < 45
                    && !GearSlot.isProtectedInventoryMenuSlot(pendingTargetSlot)) {
                GearSlot targetGear = findGearSlotForMenuSlot(pendingTargetSlot, weaponHotbarIndex);
                // Verify cursor actually holds the intended item for pendingTargetSlot
                if (targetGear != null && matchesBuildSlot(build, targetGear, carriedCursorItem)) {
                    // After placing onto pendingTargetSlot, if pendingTargetSlot had a real item, it will end up on cursor
                    // and should be returned to pendingReturnSlot!
                    int returnTo = (pendingReturnSlot >= 9 && pendingReturnSlot < 43
                            && !GearSlot.isProtectedInventoryMenuSlot(pendingReturnSlot))
                            ? pendingReturnSlot
                            : firstFreeSlot(emptyFreeMainSlots, emptyFreeHotbarSlots, weaponHotbarIndex);
                    return new EquipStep(
                            StepKind.CLICK_SLOT,
                            pendingTargetSlot,
                            targetGear,
                            -1,
                            returnTo,
                            carriedCursorItem.plainName(),
                            "wynnmestorage.builds.step.place_equip",
                            "Click " + targetGear.displayName() + " slot to equip " + carriedCursorItem.plainName());
                }
            }

            // Cursor holds a displaced old item (or user picked up something) -> place into return slot or free inv
            int dropSlot = -1;
            if (pendingReturnSlot >= 14
                    && pendingReturnSlot < 36
                    && !bySlot.containsKey(pendingReturnSlot)) {
                dropSlot = pendingReturnSlot;
            } else if (pendingReturnSlot >= 36
                    && pendingReturnSlot <= 42
                    && !bySlot.containsKey(pendingReturnSlot)) {
                dropSlot = pendingReturnSlot;
            } else {
                dropSlot = firstFreeSlot(emptyFreeMainSlots, emptyFreeHotbarSlots, weaponHotbarIndex);
            }
            if (dropSlot == -1) {
                return new EquipStep(
                        StepKind.BLOCKED,
                        -1,
                        null,
                        -1,
                        -1,
                        carriedCursorItem.plainName(),
                        "wynnmestorage.builds.step.inv_full_cursor",
                        "No free inventory slot for " + carriedCursorItem.plainName());
            }
            return new EquipStep(
                    StepKind.CLICK_SLOT,
                    dropSlot,
                    null,
                    -1,
                    -1,
                    carriedCursorItem.plainName(),
                    "wynnmestorage.builds.step.place_old",
                    "Click highlighted inventory slot to store " + carriedCursorItem.plainName());
        }

        // 2. Cursor is empty -> match build slots against current inventory candidates
        BuildMatchReport report = BuildGearMatcher.matchCandidates(build, weaponHotbarIndex, inventoryCandidates);

        List<CandidateMove> moves = new ArrayList<>();
        for (GearSlot slot : GearSlot.values()) {
            if (skippedSlots != null && skippedSlots.contains(slot)) {
                continue;
            }
            ResolvedSlot rs = report.get(slot);
            if (rs == null || rs.status() != Status.IN_INVENTORY) {
                continue;
            }
            int dstSlot = slot.inventoryMenuSlot(weaponHotbarIndex);
            int srcSlot = rs.inventoryMenuSlot();
            if (srcSlot < 0 || srcSlot == dstSlot) {
                continue;
            }
            CandidateItem cand = bySlot.get(srcSlot);
            int spReq = cand == null ? 0 : cand.spReqSum();
            int spBonus = cand == null ? 0 : cand.spBonusSum();
            moves.add(new CandidateMove(slot, srcSlot, dstSlot, rs.target().itemName(), spReq, spBonus));
        }

        if (moves.isEmpty()) {
            return new EquipStep(
                    StepKind.DONE,
                    -1,
                    null,
                    -1,
                    -1,
                    "",
                    "wynnmestorage.builds.step.done",
                    "All available build gear is equipped!");
        }

        // Order: lowest SP requirements first, then highest SP bonuses first, then accessories -> armor -> weapon
        moves.sort(Comparator.comparingInt(CandidateMove::spReqSum)
                .thenComparing(Comparator.comparingInt(CandidateMove::spBonusSum).reversed())
                .thenComparingInt(m -> groupOrder(m.slot().group()))
                .thenComparingInt(m -> m.slot().ordinal()));

        CandidateMove chosen = moves.getFirst();
        return new EquipStep(
                StepKind.CLICK_SLOT,
                chosen.srcSlot(),
                chosen.slot(),
                chosen.dstSlot(),
                chosen.srcSlot(),
                chosen.itemName(),
                "wynnmestorage.builds.step.pick_gear",
                "Pick up " + chosen.itemName() + " for " + chosen.slot().displayName());
    }

    /**
     * Plans the next single LMB click to unequip all worn armor & accessories (slots 5..12) into free main inventory (14..35).
     */
    public static EquipStep planNextUnequipStep(
            List<CandidateItem> inventoryCandidates,
            Set<Integer> emptyFreeMainSlots,
            CandidateItem carriedCursorItem) {
        Map<Integer, CandidateItem> bySlot = new HashMap<>();
        for (CandidateItem c : inventoryCandidates) {
            if (c.sourceKind() == Status.IN_INVENTORY && c.inventoryMenuSlot() >= 0) {
                bySlot.put(c.inventoryMenuSlot(), c);
            }
        }

        if (carriedCursorItem != null) {
            int freeSlot = firstFreeMainOnly(emptyFreeMainSlots);
            if (freeSlot == -1) {
                return new EquipStep(
                        StepKind.BLOCKED,
                        -1,
                        null,
                        -1,
                        -1,
                        carriedCursorItem.plainName(),
                        "wynnmestorage.builds.step.inv_full_unequip",
                        "Inventory full — free a slot to put down " + carriedCursorItem.plainName());
            }
            return new EquipStep(
                    StepKind.CLICK_SLOT,
                    freeSlot,
                    null,
                    -1,
                    -1,
                    carriedCursorItem.plainName(),
                    "wynnmestorage.builds.step.place_old",
                    "Click highlighted inventory slot to store " + carriedCursorItem.plainName());
        }

        int freeSlot = firstFreeMainOnly(emptyFreeMainSlots);
        // Unequip armor & accessories (slots 5..12)
        for (GearSlot slot : GearSlot.values()) {
            if (slot == GearSlot.WEAPON) {
                continue;
            }
            int menuSlot = slot.inventoryMenuSlot(0);
            CandidateItem worn = bySlot.get(menuSlot);
            if (worn != null) {
                if (freeSlot == -1) {
                    return new EquipStep(
                            StepKind.BLOCKED,
                            -1,
                            slot,
                            -1,
                            -1,
                            worn.plainName(),
                            "wynnmestorage.builds.step.inv_full_unequip",
                            "Inventory full — cannot unequip " + worn.plainName());
                }
                return new EquipStep(
                        StepKind.CLICK_SLOT,
                        menuSlot,
                        slot,
                        -1,
                        freeSlot,
                        worn.plainName(),
                        "wynnmestorage.builds.step.unequip_pick",
                        "Click " + slot.displayName() + " to unequip " + worn.plainName());
            }
        }

        return new EquipStep(
                StepKind.DONE,
                -1,
                null,
                -1,
                -1,
                "",
                "wynnmestorage.builds.step.unequip_done",
                "All armor and accessories unequipped!");
    }

    private record CandidateMove(
            GearSlot slot, int srcSlot, int dstSlot, String itemName, int spReqSum, int spBonusSum) {}

    private static int groupOrder(GearSlot.Group group) {
        return switch (group) {
            case ACCESSORY -> 0;
            case ARMOR -> 1;
            case WEAPON -> 2;
        };
    }

    private static GearSlot findGearSlotForMenuSlot(int menuSlot, int weaponHotbarIndex) {
        for (GearSlot s : GearSlot.values()) {
            if (s.inventoryMenuSlot(weaponHotbarIndex) == menuSlot) {
                return s;
            }
        }
        return null;
    }

    private static boolean matchesBuildSlot(BuildLoadout build, GearSlot slot, CandidateItem item) {
        if (build == null || slot == null || item == null) {
            return false;
        }
        BuildGearPiece target = build.piece(slot);
        if (target == null || target.isEmpty()) {
            return false;
        }
        if (target.hasEncoded() && !item.encoded().isEmpty() && target.encoded().equals(item.encoded())) {
            return true;
        }
        return !target.normalizedName().isEmpty()
                && target.normalizedName().equals(item.normalizedName())
                && slot.isCategoryCompatible(item.category());
    }

    private static int firstFreeMainOnly(Set<Integer> emptyMain) {
        if (emptyMain == null || emptyMain.isEmpty()) {
            return -1;
        }
        int best = Integer.MAX_VALUE;
        for (int s : emptyMain) {
            if (s >= 14 && s < 36 && s < best) {
                best = s;
            }
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    private static int firstFreeSlot(
            Set<Integer> emptyMain, Set<Integer> emptyHotbar, int weaponHotbarIndex) {
        int main = firstFreeMainOnly(emptyMain);
        if (main != -1) {
            return main;
        }
        if (emptyHotbar != null) {
            int weaponSlot = 36 + Math.clamp(weaponHotbarIndex, 0, 6);
            int best = Integer.MAX_VALUE;
            for (int s : emptyHotbar) {
                if (s >= 36 && s <= 42 && s != weaponSlot && s < best) {
                    best = s;
                }
            }
            if (best != Integer.MAX_VALUE) {
                return best;
            }
        }
        return -1;
    }

    /**
     * Helper to gather empty free main/hotbar slot sets from a live {@link net.minecraft.world.inventory.InventoryMenu}.
     */
    public static void collectEmptySlots(
            net.minecraft.world.inventory.InventoryMenu menu,
            Set<Integer> emptyMainOut,
            Set<Integer> emptyHotbarOut) {
        emptyMainOut.clear();
        emptyHotbarOut.clear();
        if (menu == null) {
            return;
        }
        for (int s = 14; s < Math.min(36, menu.slots.size()); s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                emptyMainOut.add(s);
            }
        }
        for (int s = 36; s <= Math.min(42, menu.slots.size() - 1); s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                emptyHotbarOut.add(s);
            }
        }
    }

    public static Set<Integer> emptySet() {
        return new HashSet<>();
    }
}
