package com.wynnmestorage.guided;

import com.wynnmestorage.bank.BankPageParser;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.SlotRef;
import com.wynnmestorage.transfer.CompactionPlanner;
import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;

/**
 * 100% manual step-by-step assistant for multi-step bank actions.
 * NEVER sends container clicks or automates input — purely inspects the live ChestMenu + BankIndex
 * and computes which single slot the user should click next (and with which button/key).
 */
public final class GuidedActionController {
    public enum GoalType {
        MANUAL_SCAN,
        TAKE,
        DEPOSIT,
        COMPACT,
        TAKE_BATCH,
        DEPOSIT_BATCH
    }

    public enum ActionHint {
        LEFT_CLICK("wynnmestorage.guide.badge.lmb", "LMB", 0xFFF0B443),
        RIGHT_CLICK("wynnmestorage.guide.badge.rmb", "RMB", 0xFF5BC0F8),
        SHIFT_LEFT("wynnmestorage.guide.badge.shift_lmb", "Shift+LMB", 0xFF55C965),
        HOTBAR_KEY("wynnmestorage.guide.badge.key", "Key", 0xFFE68A2E),
        DONE(null, "✓", 0xFF55C965),
        WARNING(null, "!", 0xFFFF6B5B);

        private final String badgeKey;
        private final String fallbackBadge;
        private final int color;

        ActionHint(String badgeKey, String fallbackBadge, int color) {
            this.badgeKey = badgeKey;
            this.fallbackBadge = fallbackBadge;
            this.color = color;
        }

        public String badge() {
            return badgeKey == null ? fallbackBadge : Loc.trOr(badgeKey, fallbackBadge);
        }

        public int color() {
            return color;
        }
    }

    public record Guidance(
            boolean completed,
            boolean isWarning,
            int targetSlotIndex, // 0..89, or -1 if no specific slot highlight
            String shortBadge,   // e.g. "LMB", "RMB ×3", "Shift", "[8]"
            int highlightColor,
            String headerText,
            String instructionText) {}

    private GoalType goalType;
    private boolean active = false;

    // TAKE / DEPOSIT fields
    private ItemStack template = ItemStack.EMPTY;
    private String itemName = "";
    private int requestedAmount = 0; // Integer.MAX_VALUE for All
    private int initialPlayerCount = 0;
    private int preferredPlayerSlot = -1;

    // MANUAL_SCAN fields
    private final Set<Integer> visitedPagesInScan = new HashSet<>();
    private boolean scanNeedsReturnToPage1 = false;

    // COMPACT fields
    private int initialUsedSlots = 0;
    private int compactBufferSlot = -1;
    private ItemStack compactBufferedTemplate = ItemStack.EMPTY;

    // BATCH fields (for build gear withdraw/stash)
    private record BatchItem(ItemStack template, String name, int initialPlayerCount) {}
    private final List<BatchItem> batchRemaining = new ArrayList<>();
    private int batchTotal = 0;
    private int batchDone = 0;

    private Guidance currentGuidance;

    public boolean isActive() {
        return active;
    }

    public GoalType goalType() {
        return goalType;
    }

    public Guidance currentGuidance() {
        return currentGuidance;
    }

    public void cancel() {
        this.active = false;
        this.goalType = null;
        this.currentGuidance = null;
        this.template = ItemStack.EMPTY;
        this.compactBufferSlot = -1;
        this.compactBufferedTemplate = ItemStack.EMPTY;
        this.visitedPagesInScan.clear();
        this.batchRemaining.clear();
        this.batchTotal = 0;
        this.batchDone = 0;
    }

    public void startManualScan(int currentPage) {
        cancel();
        this.active = true;
        this.goalType = GoalType.MANUAL_SCAN;
        this.visitedPagesInScan.clear();
        this.scanNeedsReturnToPage1 = currentPage > 1;
        if (currentPage == 1) {
            this.visitedPagesInScan.add(1);
        }
    }

    public void startTake(ItemStack template, int amount, int currentPlayerCount) {
        cancel();
        if (template == null || template.isEmpty() || amount <= 0) {
            return;
        }
        this.active = true;
        this.goalType = GoalType.TAKE;
        this.template = template.copyWithCount(1);
        this.itemName = ItemClassifier.classify(template).plainName();
        this.requestedAmount = amount;
        this.initialPlayerCount = currentPlayerCount;
    }

    public void startDeposit(ItemStack template, int amount, int preferredPlayerSlot, int currentPlayerCount) {
        cancel();
        if (template == null || template.isEmpty() || amount <= 0) {
            return;
        }
        this.active = true;
        this.goalType = GoalType.DEPOSIT;
        this.template = template.copyWithCount(1);
        this.itemName = ItemClassifier.classify(template).plainName();
        this.requestedAmount = amount;
        this.preferredPlayerSlot = preferredPlayerSlot;
        this.initialPlayerCount = currentPlayerCount;
    }

    public void startCompact(int currentUsedSlots) {
        cancel();
        this.active = true;
        this.goalType = GoalType.COMPACT;
        this.initialUsedSlots = currentUsedSlots;
    }

    public void startTakeBatch(List<ItemStack> items, ChestMenu menu) {
        cancel();
        if (items == null || items.isEmpty() || menu == null) {
            return;
        }
        this.active = true;
        this.goalType = GoalType.TAKE_BATCH;
        for (ItemStack st : items) {
            if (st != null && !st.isEmpty()) {
                ItemStack t = st.copyWithCount(1);
                String name = ItemClassifier.classify(t).plainName();
                int baseline = countMatchingInPlayer(menu, t);
                this.batchRemaining.add(new BatchItem(t, name, baseline));
            }
        }
        this.batchTotal = this.batchRemaining.size();
        this.batchDone = 0;
        if (this.batchTotal == 0) {
            cancel();
        }
    }

    public void startDepositBatch(List<ItemStack> items, ChestMenu menu) {
        cancel();
        if (items == null || items.isEmpty() || menu == null) {
            return;
        }
        this.active = true;
        this.goalType = GoalType.DEPOSIT_BATCH;
        for (ItemStack st : items) {
            if (st != null && !st.isEmpty()) {
                ItemStack t = st.copyWithCount(1);
                String name = ItemClassifier.classify(t).plainName();
                int baseline = countMatchingInFreeMainInv(menu, t);
                if (baseline > 0) {
                    this.batchRemaining.add(new BatchItem(t, name, baseline));
                }
            }
        }
        this.batchTotal = this.batchRemaining.size();
        this.batchDone = 0;
        if (this.batchTotal == 0) {
            cancel();
        }
    }

    /**
     * Recomputes the exact next manual click instruction from the live ChestMenu and BankIndex.
     */
    public Guidance evaluate(
            ChestMenu menu,
            BankIndex bankIndex,
            BankPageParser.PageInfo pageInfo,
            StorageType storageType) {
        if (!active || menu == null || bankIndex == null || pageInfo == null || storageType == null) {
            currentGuidance = null;
            return null;
        }
        currentGuidance = switch (goalType) {
            case MANUAL_SCAN -> evaluateManualScan(bankIndex, pageInfo, storageType);
            case TAKE -> evaluateTake(menu, bankIndex, pageInfo);
            case DEPOSIT -> evaluateDeposit(menu, bankIndex, pageInfo);
            case COMPACT -> evaluateCompact(menu, bankIndex, pageInfo);
            case TAKE_BATCH -> evaluateTakeBatch(menu, bankIndex, pageInfo);
            case DEPOSIT_BATCH -> evaluateDepositBatch(menu, bankIndex, pageInfo);
        };
        return currentGuidance;
    }

    private Guidance evaluateManualScan(
            BankIndex bankIndex, BankPageParser.PageInfo pageInfo, StorageType storageType) {
        int curPage = pageInfo.currentPage();
        if (curPage == 1) {
            scanNeedsReturnToPage1 = false;
        }
        if (!scanNeedsReturnToPage1) {
            visitedPagesInScan.add(curPage);
        }

        String header = Loc.trOr(
                "wynnmestorage.guide.scan.header", "Manual sync  |  Visited pages: %s", visitedPagesInScan.size());

        if (scanNeedsReturnToPage1 && curPage > 1) {
            return guidanceForNavigation(
                    pageInfo, 1, header, Loc.trOr("wynnmestorage.guide.scan.return_p1", "Return to page 1"));
        }

        if (!pageInfo.hasNextUnlockedPage()
                || pageInfo.isLastUnlockedPage()
                || curPage >= storageType.maxPages()) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.scan.done",
                            "Done! All %s pages saved to cache.",
                            bankIndex.scannedPageCount()));
        }

        return new Guidance(
                false,
                false,
                StorageType.NEXT_PAGE_SLOT,
                ActionHint.LEFT_CLICK.badge(),
                ActionHint.LEFT_CLICK.color(),
                header,
                Loc.trOr(
                        "wynnmestorage.guide.scan.next",
                        "Left-click the 'Next Page' arrow (pg. %s → %s)",
                        curPage,
                        curPage + 1));
    }

    private Guidance evaluateTake(ChestMenu menu, BankIndex bankIndex, BankPageParser.PageInfo pageInfo) {
        int curPlayerCount = countMatchingInPlayer(menu, template);
        int gained = Math.max(0, curPlayerCount - initialPlayerCount);
        boolean isAll = requestedAmount == Integer.MAX_VALUE;
        int remaining = isAll ? bankIndex.countMatchingInBank(template) : Math.max(0, requestedAmount - gained);

        String goalStr = isAll ? Loc.trOr("wynnmestorage.common.all_lower", "all") : String.valueOf(requestedAmount);
        String header = isAll
                ? Loc.trOr("wynnmestorage.guide.take.header", "Take %s × %s  |  Taken: %s", goalStr, itemName, gained)
                : Loc.trOr(
                        "wynnmestorage.guide.take.header_of",
                        "Take %s × %s  |  Taken: %s/%s",
                        goalStr,
                        itemName,
                        gained,
                        requestedAmount);

        ItemStack carried = menu.getCarried();
        int curPage = pageInfo.currentPage();

        // Handle item currently on cursor first so cursor is never stranded
        if (!carried.isEmpty()) {
            if (!ItemStack.isSameItemSameComponents(carried, template)) {
                return new Guidance(
                        false,
                        true,
                        -1,
                        ActionHint.WARNING.badge(),
                        ActionHint.WARNING.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.cursor_foreign",
                                "Place the unrelated item on your cursor into an empty slot"));
            }
            int carriedCount = carried.getCount();
            int maxStack = carried.getMaxStackSize();
            int neededNow = isAll ? carriedCount : Math.max(0, requestedAmount - gained);

            if (neededNow <= 0) {
                int returnSlot = findBankReturnSlotOnCurrentPage(menu, template, maxStack);
                return new Guidance(
                        false,
                        false,
                        returnSlot,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.LEFT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.take.return_rest",
                                "Return remaining %s to bank (LMB on highlighted slot)",
                                carriedCount));
            }

            int destPlayerSlot = findBestPlayerDestSlot(menu, template, maxStack, Math.min(neededNow, carriedCount));
            if (destPlayerSlot == -1) {
                int returnSlot = findBankReturnSlotOnCurrentPage(menu, template, maxStack);
                return new Guidance(
                        false,
                        true,
                        returnSlot,
                        ActionHint.WARNING.badge(),
                        ActionHint.WARNING.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.take.inv_full_return",
                                "Inventory full! Return %s to bank (LMB)",
                                carriedCount));
            }

            int destSpace = maxStack - slotCount(menu, destPlayerSlot);
            if (carriedCount <= neededNow && carriedCount <= destSpace) {
                return new Guidance(
                        false,
                        false,
                        destPlayerSlot,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.SHIFT_LEFT.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.take.place_inv",
                                "Left-click the inventory slot to place %s",
                                carriedCount));
            }

            // Need to split carried stack: either right-click place `toGive` into player OR right-click putBack into bank
            int toGive = Math.min(neededNow, destSpace);
            int putBack = carriedCount - toGive;
            int returnBankSlot = findBankReturnSlotOnCurrentPage(menu, template, maxStack);

            if (returnBankSlot != -1 && putBack > 0 && putBack < toGive && carriedCount <= maxStack) {
                return new Guidance(
                        false,
                        false,
                        returnBankSlot,
                        Loc.trOr("wynnmestorage.guide.badge.rmb_n", "RMB ×%s", putBack),
                        ActionHint.RIGHT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.take.return_extra",
                                "Right-click (%s×) the bank slot to return %s extra",
                                putBack,
                                putBack));
            }

            return new Guidance(
                    false,
                    false,
                    destPlayerSlot,
                    Loc.trOr("wynnmestorage.guide.badge.rmb_n", "RMB ×%s", toGive),
                    ActionHint.RIGHT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.take.place_rmb",
                            "Right-click (%s×) the inventory slot to place %s",
                            toGive,
                            toGive));
        }

        // Cursor is empty
        if (!isAll && remaining <= 0) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.take.done", "Done! Took %s × %s", gained, itemName));
        }

        List<SlotRef> locs = bankIndex.findMatchingLocations(template);
        if (locs.isEmpty()) {
            return new Guidance(
                    true,
                    gained == 0,
                    -1,
                    ActionHint.DONE.badge(),
                    gained > 0 ? ActionHint.DONE.color() : ActionHint.WARNING.color(),
                    header,
                    gained > 0
                            ? Loc.trOr("wynnmestorage.guide.take.done", "Done! Took %s × %s", gained, itemName)
                            : Loc.trOr("wynnmestorage.guide.take.not_found", "Item not found in cache/bank"));
        }

        SlotRef chosen = chooseBestBankTakeSlot(locs, curPage, isAll ? Integer.MAX_VALUE : remaining);
        if (chosen.page() != curPage) {
            return guidanceForNavigation(
                    pageInfo,
                    chosen.page(),
                    header,
                    Loc.trOr("wynnmestorage.guide.goto_page", "Go to page %s", chosen.page()));
        }

        ItemStack liveSource = menu.getSlot(chosen.slotIndex()).getItem();
        if (liveSource.isEmpty() || !ItemStack.isSameItemSameComponents(liveSource, template)) {
            return new Guidance(
                    false,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.slot_changed", "Slot on page %s changed — cache updated", curPage));
        }

        int maxStack = liveSource.getMaxStackSize();
        int totalInvRoom = computePlayerRoom(menu, template, maxStack);
        if (totalInvRoom <= 0) {
            return new Guidance(
                    true,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.take.inv_full", "Inventory full! Took %s × %s", gained, itemName));
        }

        int avail = liveSource.getCount();
        int desired = isAll ? avail : Math.min(remaining, avail);

        if (desired == avail && totalInvRoom >= avail) {
            return new Guidance(
                    false,
                    false,
                    chosen.slotIndex(),
                    ActionHint.SHIFT_LEFT.badge(),
                    ActionHint.SHIFT_LEFT.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.take.shift_stack",
                            "Shift + LMB on highlighted slot to take full stack (%s)",
                            avail));
        }

        int half = (avail + 1) / 2;
        if (desired <= half && (half - desired) < desired) {
            return new Guidance(
                    false,
                    false,
                    chosen.slotIndex(),
                    ActionHint.RIGHT_CLICK.badge(),
                    ActionHint.RIGHT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.take.rmb_half",
                            "Right-click highlighted slot to take half (%s)",
                            half));
        }

        return new Guidance(
                false,
                false,
                chosen.slotIndex(),
                ActionHint.LEFT_CLICK.badge(),
                ActionHint.LEFT_CLICK.color(),
                header,
                Loc.trOr(
                        "wynnmestorage.guide.take.lmb_split",
                        "Left-click highlighted slot to pick up stack (%s) to split",
                        avail));
    }

    private Guidance evaluateDeposit(ChestMenu menu, BankIndex bankIndex, BankPageParser.PageInfo pageInfo) {
        int curPlayerCount = countMatchingInPlayer(menu, template);
        int deposited = Math.max(0, initialPlayerCount - curPlayerCount);
        boolean isAll = requestedAmount == Integer.MAX_VALUE;
        int remaining = isAll ? curPlayerCount : Math.max(0, requestedAmount - deposited);

        String goalStr = isAll ? Loc.trOr("wynnmestorage.common.all_lower", "all") : String.valueOf(requestedAmount);
        String header = isAll
                ? Loc.trOr(
                        "wynnmestorage.guide.deposit.header",
                        "Deposit %s × %s  |  Deposited: %s",
                        goalStr,
                        itemName,
                        deposited)
                : Loc.trOr(
                        "wynnmestorage.guide.deposit.header_of",
                        "Deposit %s × %s  |  Deposited: %s/%s",
                        goalStr,
                        itemName,
                        deposited,
                        requestedAmount);

        ItemStack carried = menu.getCarried();
        int curPage = pageInfo.currentPage();

        if (!carried.isEmpty()) {
            if (!ItemStack.isSameItemSameComponents(carried, template)) {
                return new Guidance(
                        false,
                        true,
                        -1,
                        ActionHint.WARNING.badge(),
                        ActionHint.WARNING.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.cursor_foreign",
                                "Place the unrelated item on your cursor into an empty slot"));
            }
            int carriedCount = carried.getCount();
            int maxStack = carried.getMaxStackSize();
            // Note: items lifted from player onto cursor lowered curPlayerCount by carriedCount!
            int actualDepositedSoFar = Math.max(0, initialPlayerCount - (curPlayerCount + carriedCount));
            int neededNow = isAll ? carriedCount : Math.max(0, requestedAmount - actualDepositedSoFar);

            if (neededNow <= 0) {
                int returnPlayerSlot = findBestPlayerDestSlot(menu, template, maxStack, carriedCount);
                return new Guidance(
                        false,
                        false,
                        returnPlayerSlot,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.LEFT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.deposit.return_rest",
                                "Return remaining %s to inventory (LMB)",
                                carriedCount));
            }

            Optional<BankIndex.TargetBankSlot> bankTargetOpt = findBestDepositSlotOnCurrentPage(menu, template, maxStack);
            if (bankTargetOpt.isEmpty()) {
                int returnPlayerSlot = findBestPlayerDestSlot(menu, template, maxStack, carriedCount);
                return new Guidance(
                        false,
                        true,
                        returnPlayerSlot,
                        ActionHint.WARNING.badge(),
                        ActionHint.WARNING.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.deposit.page_full",
                                "No space on this page — return stack to inventory (LMB) first"));
            }

            BankIndex.TargetBankSlot dest = bankTargetOpt.get();
            int toPlace = Math.min(neededNow, Math.min(carriedCount, dest.freeSpace()));
            if (toPlace == carriedCount) {
                return new Guidance(
                        false,
                        false,
                        dest.slotIndex(),
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.SHIFT_LEFT.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.deposit.place_bank",
                                "Left-click the bank slot to deposit %s",
                                carriedCount));
            }
            return new Guidance(
                    false,
                    false,
                    dest.slotIndex(),
                    Loc.trOr("wynnmestorage.guide.badge.rmb_n", "RMB ×%s", toPlace),
                    ActionHint.RIGHT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.deposit.place_bank_rmb",
                            "Right-click (%s×) the bank slot to deposit %s",
                            toPlace,
                            toPlace));
        }

        // Cursor is empty
        if (!isAll && remaining <= 0) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.deposit.done", "Done! Deposited %s × %s", deposited, itemName));
        }

        int playerSlot = findBestPlayerSourceSlot(menu, template, preferredPlayerSlot);
        if (playerSlot == -1) {
            return new Guidance(
                    true,
                    deposited == 0,
                    -1,
                    ActionHint.DONE.badge(),
                    deposited > 0 ? ActionHint.DONE.color() : ActionHint.WARNING.color(),
                    header,
                    deposited > 0
                            ? Loc.trOr("wynnmestorage.guide.deposit.done", "Done! Deposited %s × %s", deposited, itemName)
                            : Loc.trOr("wynnmestorage.guide.deposit.none_inv", "No matching items in inventory"));
        }

        Optional<BankIndex.TargetBankSlot> targetOpt = bankIndex.findBestDepositSlot(template, curPage);
        if (targetOpt.isEmpty()) {
            return new Guidance(
                    true,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.deposit.bank_full", "Storage full! Deposited %s × %s", deposited, itemName));
        }

        BankIndex.TargetBankSlot target = targetOpt.get();
        if (target.page() != curPage) {
            return guidanceForNavigation(
                    pageInfo,
                    target.page(),
                    header,
                    Loc.trOr("wynnmestorage.guide.deposit.goto_page", "Go to page %s to deposit", target.page()));
        }

        ItemStack srcStack = menu.getSlot(playerSlot).getItem();
        int avail = srcStack.getCount();
        int desired = isAll ? avail : Math.min(remaining, Math.min(avail, target.freeSpace()));

        int half = (avail + 1) / 2;
        if (desired < avail && desired <= half && (half - desired) < desired) {
            return new Guidance(
                    false,
                    false,
                    playerSlot,
                    ActionHint.RIGHT_CLICK.badge(),
                    ActionHint.RIGHT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.deposit.rmb_half",
                            "Right-click inventory slot to take half (%s)",
                            half));
        }

        return new Guidance(
                false,
                false,
                playerSlot,
                ActionHint.LEFT_CLICK.badge(),
                ActionHint.LEFT_CLICK.color(),
                header,
                Loc.trOr(
                        "wynnmestorage.guide.deposit.lmb_pickup",
                        "Left-click inventory slot to pick up stack (%s) to deposit",
                        avail));
    }

    private Guidance evaluateCompact(ChestMenu menu, BankIndex bankIndex, BankPageParser.PageInfo pageInfo) {
        int freed = Math.max(0, initialUsedSlots - bankIndex.totalUsedSlots());
        int curPage = pageInfo.currentPage();
        String header = Loc.trOr("wynnmestorage.guide.compact.header", "Manual stack compaction  |  Freed: %s", freed);

        ItemStack carried = menu.getCarried();

        // 1. Cursor holds an item -> guide user to merge it into a partial stack on current page, or into buffer slot
        if (!carried.isEmpty()) {
            int maxStack = carried.getMaxStackSize();
            // Look for matching partial stack on current page
            int samePagePartial = findBankPartialOnCurrentPage(menu, carried, maxStack);
            if (samePagePartial != -1) {
                return new Guidance(
                        false,
                        false,
                        samePagePartial,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.SHIFT_LEFT.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.compact.merge_slot",
                                "Left-click highlighted slot to merge stack"));
            }
            // If carrying a cross-page donor, direct into the chosen empty player buffer slot
            if (compactBufferSlot >= StorageType.PLAYER_INV_START
                    && compactBufferSlot < Math.min(StorageType.PLAYER_INV_END, menu.slots.size())) {
                ItemStack bufStack = menu.getSlot(compactBufferSlot).getItem();
                if (bufStack.isEmpty() || ItemStack.isSameItemSameComponents(bufStack, carried)) {
                    compactBufferedTemplate = carried.copyWithCount(1);
                    return new Guidance(
                            false,
                            false,
                            compactBufferSlot,
                            ActionHint.LEFT_CLICK.badge(),
                            ActionHint.LEFT_CLICK.color(),
                            header,
                            Loc.trOr(
                                    "wynnmestorage.guide.compact.buffer_put",
                                    "Left-click inventory buffer slot (for cross-page transfer)"));
                }
            }
            // Fallback: return cursor item to any empty bank slot on current page
            int emptyBank = findEmptyBankSlotOnCurrentPage(menu);
            return new Guidance(
                    false,
                    false,
                    emptyBank,
                    ActionHint.LEFT_CLICK.badge(),
                    ActionHint.LEFT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.compact.cursor_return",
                            "Place remaining cursor stack into highlighted slot (LMB)"));
        }

        // 2. Cursor is empty -> check if our player buffer slot holds a cross-page donor stack
        if (compactBufferSlot != -1 && compactBufferSlot < menu.slots.size()) {
            ItemStack liveBuf = menu.getSlot(compactBufferSlot).getItem();
            if (liveBuf.isEmpty() || !ItemStack.isSameItemSameComponents(liveBuf, compactBufferedTemplate)) {
                compactBufferSlot = -1;
                compactBufferedTemplate = ItemStack.EMPTY;
            } else {
                int maxStack = liveBuf.getMaxStackSize();
                Optional<CompactionPlanner.TargetPartial> targetOpt = CompactionPlanner.findBestBufferMergeTarget(
                        bankIndex.findMatchingLocations(compactBufferedTemplate), maxStack, liveBuf.getCount(), curPage);
                if (targetOpt.isPresent()) {
                    CompactionPlanner.TargetPartial target = targetOpt.get();
                    if (target.page() != curPage) {
                        return guidanceForNavigation(
                                pageInfo,
                                target.page(),
                                header,
                                Loc.trOr(
                                        "wynnmestorage.guide.compact.goto_merge",
                                        "Go to page %s to merge",
                                        target.page()));
                    }
                    return new Guidance(
                            false,
                            false,
                            compactBufferSlot,
                            ActionHint.LEFT_CLICK.badge(),
                            ActionHint.LEFT_CLICK.color(),
                            header,
                            Loc.trOr(
                                    "wynnmestorage.guide.compact.buffer_pick",
                                    "Left-click inventory buffer slot to pick up stack (%s)",
                                    liveBuf.getCount()));
                }
                // Fallback: return buffered item to an empty bank slot
                Optional<BankIndex.TargetBankSlot> fallback = bankIndex.findBestDepositSlot(compactBufferedTemplate, curPage);
                if (fallback.isPresent() && fallback.get().page() != curPage) {
                    return guidanceForNavigation(
                            pageInfo,
                            fallback.get().page(),
                            header,
                            Loc.trOr(
                                    "wynnmestorage.guide.compact.return_page",
                                    "Return stack to page %s",
                                    fallback.get().page()));
                }
                return new Guidance(
                        false,
                        false,
                        compactBufferSlot,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.LEFT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.compact.buffer_return",
                                "Pick up stack from buffer (LMB) to return to storage"));
            }
        }

        // 3. Cursor empty & buffer empty -> ask CompactionPlanner for next optimal merge!
        int emptyPlayerSlot = findEmptyPlayerSlot(menu);
        CompactionPlanner.Step step = CompactionPlanner.planNextStep(bankIndex, curPage, emptyPlayerSlot != -1);

        return switch (step) {
            case CompactionPlanner.Step.Done() -> new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    freed > 0
                            ? Loc.trOr("wynnmestorage.guide.compact.done", "Done! Slots freed: %s", freed)
                            : Loc.trOr(
                                    "wynnmestorage.guide.compact.already",
                                    "All stacks in storage are already maximally merged"));
            case CompactionPlanner.Step.NeedsBufferSlot(int rem) -> new Guidance(
                    true,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.compact.need_slot",
                            "Free 1 inventory slot for %s more cross-page merges",
                            rem));
            case CompactionPlanner.Step.SamePageMerge m -> {
                if (m.page() != curPage) {
                    yield guidanceForNavigation(
                            pageInfo,
                            m.page(),
                            header,
                            Loc.trOr("wynnmestorage.guide.goto_page", "Go to page %s", m.page()));
                }
                // Live slot verification: never direct user to an empty slot
                ItemStack liveDonor = menu.getSlot(m.donorSlot()).getItem();
                ItemStack liveTarget = menu.getSlot(m.targetSlot()).getItem();
                if (liveDonor.isEmpty() || liveTarget.isEmpty()) {
                    bankIndex.updatePage(curPage, menu.getItems());
                    yield evaluateCompact(menu, bankIndex, pageInfo);
                }
                yield new Guidance(
                        false,
                        false,
                        m.donorSlot(),
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.LEFT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.compact.pick_merge",
                                "Left-click to pick up %s for merging",
                                liveDonor.getCount()));
            }
            case CompactionPlanner.Step.PullToBuffer pull -> {
                if (pull.donorPage() != curPage) {
                    yield guidanceForNavigation(
                            pageInfo,
                            pull.donorPage(),
                            header,
                            Loc.trOr("wynnmestorage.guide.goto_page", "Go to page %s", pull.donorPage()));
                }
                ItemStack liveDonor = menu.getSlot(pull.donorSlot()).getItem();
                if (liveDonor.isEmpty()) {
                    bankIndex.updatePage(curPage, menu.getItems());
                    yield evaluateCompact(menu, bankIndex, pageInfo);
                }
                compactBufferSlot = emptyPlayerSlot;
                compactBufferedTemplate = liveDonor.copyWithCount(1);
                yield new Guidance(
                        false,
                        false,
                        pull.donorSlot(),
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.LEFT_CLICK.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.compact.pick_move",
                                "Left-click to pick up %s for cross-page transfer",
                                liveDonor.getCount()));
            }
        };
    }

    private Guidance evaluateTakeBatch(ChestMenu menu, BankIndex bankIndex, BankPageParser.PageInfo pageInfo) {
        int curPage = pageInfo.currentPage();
        // Prune items already moved into player inventory (or missing from bank)
        List<BatchItem> stillNeeded = new ArrayList<>();
        for (BatchItem b : batchRemaining) {
            int nowPlayer = countMatchingInPlayer(menu, b.template());
            if (nowPlayer > b.initialPlayerCount()) {
                batchDone++;
                continue;
            }
            if (bankIndex.findMatchingLocations(b.template()).isEmpty()
                    && (menu.getCarried().isEmpty()
                            || !ItemStack.isSameItemSameComponents(menu.getCarried(), b.template()))) {
                continue;
            }
            stillNeeded.add(b);
        }
        batchRemaining.clear();
        batchRemaining.addAll(stillNeeded);

        String header = Loc.trOr(
                "wynnmestorage.builds.guide.take_batch_header",
                "Build gear from bank  |  Taken: %s/%s",
                batchDone,
                batchTotal);

        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            int dest = findBestPlayerDestSlot(menu, carried, carried.getMaxStackSize(), carried.getCount());
            if (dest != -1) {
                return new Guidance(
                        false,
                        false,
                        dest,
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.SHIFT_LEFT.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.take.place_inv",
                                "Left-click the inventory slot to place %s",
                                carried.getCount()));
            }
            return new Guidance(
                    false,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.cursor_foreign",
                            "Place the unrelated item on your cursor into an empty slot"));
        }

        if (batchRemaining.isEmpty()) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr("wynnmestorage.builds.guide.take_batch_done", "Done! Pulled %s build items.", batchDone));
        }

        // Prefer an item already sitting on curPage so user finishes the current page before flipping!
        BatchItem chosenItem = batchRemaining.getFirst();
        SlotRef chosenSlot = null;
        for (BatchItem cand : batchRemaining) {
            List<SlotRef> locs = bankIndex.findMatchingLocations(cand.template());
            for (SlotRef ref : locs) {
                if (ref.page() == curPage) {
                    chosenItem = cand;
                    chosenSlot = ref;
                    break;
                }
            }
            if (chosenSlot != null) {
                break;
            }
            if (chosenSlot == null && !locs.isEmpty()) {
                chosenItem = cand;
                chosenSlot = locs.getFirst();
            }
        }
        if (chosenSlot == null) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr("wynnmestorage.builds.guide.take_batch_done", "Done! Pulled %s build items.", batchDone));
        }

        if (chosenSlot.page() != curPage) {
            return guidanceForNavigation(
                    pageInfo,
                    chosenSlot.page(),
                    header,
                    Loc.trOr("wynnmestorage.guide.goto_page", "Go to page %s", chosenSlot.page()));
        }

        int room = computePlayerRoom(menu, chosenItem.template(), 1);
        if (room <= 0) {
            return new Guidance(
                    true,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.take.inv_full", "Inventory full! Took %s × %s", batchDone, chosenItem.name()));
        }

        return new Guidance(
                false,
                false,
                chosenSlot.slotIndex(),
                ActionHint.SHIFT_LEFT.badge(),
                ActionHint.SHIFT_LEFT.color(),
                header,
                Loc.trOr(
                        "wynnmestorage.builds.guide.take_batch_item",
                        "Shift + LMB on %s to take into inventory",
                        chosenItem.name()));
    }

    private Guidance evaluateDepositBatch(ChestMenu menu, BankIndex bankIndex, BankPageParser.PageInfo pageInfo) {
        int curPage = pageInfo.currentPage();
        List<BatchItem> stillNeeded = new ArrayList<>();
        ItemStack carried = menu.getCarried();
        for (BatchItem b : batchRemaining) {
            int nowInv = countMatchingInFreeMainInv(menu, b.template());
            boolean onCursor = !carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, b.template());
            if (!onCursor && nowInv < b.initialPlayerCount()) {
                batchDone++;
                continue;
            }
            if (!onCursor && nowInv <= 0) {
                continue;
            }
            stillNeeded.add(b);
        }
        batchRemaining.clear();
        batchRemaining.addAll(stillNeeded);

        String header = Loc.trOr(
                "wynnmestorage.builds.guide.deposit_batch_header",
                "Stash old gear  |  Deposited: %s/%s",
                batchDone,
                batchTotal);

        if (!carried.isEmpty()) {
            Optional<BankIndex.TargetBankSlot> bankTarget =
                    findBestDepositSlotOnCurrentPage(menu, carried, carried.getMaxStackSize());
            if (bankTarget.isPresent()) {
                return new Guidance(
                        false,
                        false,
                        bankTarget.get().slotIndex(),
                        ActionHint.LEFT_CLICK.badge(),
                        ActionHint.SHIFT_LEFT.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.deposit.place_bank",
                                "Left-click the bank slot to deposit %s",
                                carried.getCount()));
            }
            return new Guidance(
                    false,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.deposit.page_full",
                            "No space on this page — return stack to inventory (LMB) first"));
        }

        if (batchRemaining.isEmpty()) {
            return new Guidance(
                    true,
                    false,
                    -1,
                    ActionHint.DONE.badge(),
                    ActionHint.DONE.color(),
                    header,
                    Loc.trOr("wynnmestorage.builds.guide.deposit_batch_done", "Done! Stashed %s old items.", batchDone));
        }

        BatchItem next = batchRemaining.getFirst();
        Optional<BankIndex.TargetBankSlot> targetOpt = bankIndex.findBestDepositSlot(next.template(), curPage);
        if (targetOpt.isEmpty()) {
            return new Guidance(
                    true,
                    true,
                    -1,
                    ActionHint.WARNING.badge(),
                    ActionHint.WARNING.color(),
                    header,
                    Loc.trOr("wynnmestorage.guide.deposit.bank_full", "Storage full! Deposited %s × %s", batchDone, next.name()));
        }
        if (targetOpt.get().page() != curPage) {
            return guidanceForNavigation(
                    pageInfo,
                    targetOpt.get().page(),
                    header,
                    Loc.trOr("wynnmestorage.guide.deposit.goto_page", "Go to page %s to deposit", targetOpt.get().page()));
        }

        int srcSlot = findFreeMainInvSourceSlot(menu, next.template());
        if (srcSlot == -1) {
            batchRemaining.removeFirst();
            return evaluateDepositBatch(menu, bankIndex, pageInfo);
        }
        return new Guidance(
                false,
                false,
                srcSlot,
                ActionHint.LEFT_CLICK.badge(),
                ActionHint.LEFT_CLICK.color(),
                header,
                Loc.trOr(
                        "wynnmestorage.builds.guide.deposit_batch_item",
                        "Left-click %s in inventory to stash into bank",
                        next.name()));
    }

    private static int countMatchingInFreeMainInv(ChestMenu menu, ItemStack template) {
        int total = 0;
        int start = StorageType.PLAYER_INV_START + 5; // skip 54..57 accessories + 58 ingredient pouch
        int end = Math.min(StorageType.PLAYER_INV_START + 27, menu.slots.size());
        for (int s = start; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (!st.isEmpty()
                    && ItemStack.isSameItemSameComponents(st, template)
                    && !ItemClassifier.classify(st).protectedUiItem()) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static int findFreeMainInvSourceSlot(ChestMenu menu, ItemStack template) {
        int start = StorageType.PLAYER_INV_START + 5;
        int end = Math.min(StorageType.PLAYER_INV_START + 27, menu.slots.size());
        for (int s = start; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (!st.isEmpty()
                    && ItemStack.isSameItemSameComponents(st, template)
                    && !ItemClassifier.classify(st).protectedUiItem()) {
                return s;
            }
        }
        return -1;
    }

    public static Guidance guidanceForNavigation(
            BankPageParser.PageInfo pageInfo, int targetPage, String header, String prefix) {
        BankPageParser.NavStep step = BankPageParser.computeNavigationStep(pageInfo, targetPage);
        return switch (step) {
            case BankPageParser.NavStep.Arrived() -> new Guidance(
                    false, false, -1, "", ActionHint.LEFT_CLICK.color(), header, prefix);
            case BankPageParser.NavStep.ClickNext() -> new Guidance(
                    false,
                    false,
                    StorageType.NEXT_PAGE_SLOT,
                    ActionHint.LEFT_CLICK.badge(),
                    ActionHint.LEFT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.nav.next",
                            "%s: left-click [Next Pg] (pg. %s → %s)",
                            prefix,
                            pageInfo.currentPage(),
                            pageInfo.currentPage() + 1));
            case BankPageParser.NavStep.ClickPrev() -> new Guidance(
                    false,
                    false,
                    StorageType.PREV_PAGE_SLOT,
                    ActionHint.LEFT_CLICK.badge(),
                    ActionHint.LEFT_CLICK.color(),
                    header,
                    Loc.trOr(
                            "wynnmestorage.guide.nav.prev",
                            "%s: left-click [Prev Pg] (pg. %s → %s)",
                            prefix,
                            pageInfo.currentPage(),
                            pageInfo.currentPage() - 1));
            case BankPageParser.NavStep.QuickJump(int slotIndex, int hotbarButton, int destinationPage) -> {
                int keyNum = hotbarButton + 1;
                yield new Guidance(
                        false,
                        false,
                        slotIndex,
                        "[" + keyNum + "]",
                        ActionHint.HOTBAR_KEY.color(),
                        header,
                        Loc.trOr(
                                "wynnmestorage.guide.nav.quickjump",
                                "%s: hover arrow and press key [%s] (jump → pg. %s)",
                                prefix,
                                keyNum,
                                destinationPage));
            }
        };
    }

    private static SlotRef chooseBestBankTakeSlot(List<SlotRef> locations, int currentPage, int remaining) {
        List<SlotRef> samePage = locations.stream().filter(s -> s.page() == currentPage).toList();
        List<SlotRef> pool = samePage.isEmpty() ? locations : samePage;
        if (remaining != Integer.MAX_VALUE) {
            return pool.stream()
                    .min(Comparator.comparingInt((SlotRef s) -> s.count() == remaining ? 0 : (s.count() > remaining ? 1 : 2))
                            .thenComparingInt(s -> Math.abs(s.count() - remaining))
                            .thenComparingInt(SlotRef::page)
                            .thenComparingInt(SlotRef::slotIndex))
                    .orElse(pool.getFirst());
        }
        return pool.getFirst();
    }

    private static int countMatchingInPlayer(ChestMenu menu, ItemStack template) {
        int total = 0;
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        for (int s = StorageType.PLAYER_INV_START; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (!st.isEmpty()
                    && ItemStack.isSameItemSameComponents(st, template)
                    && !ItemClassifier.classify(st).protectedUiItem()) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static int computePlayerRoom(ChestMenu menu, ItemStack template, int maxStack) {
        int total = 0;
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        for (int s = StorageType.PLAYER_INV_START; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                total += maxStack;
            } else if (ItemStack.isSameItemSameComponents(st, template) && st.getCount() < maxStack) {
                total += (maxStack - st.getCount());
            }
        }
        return total;
    }

    private static int findBestPlayerDestSlot(ChestMenu menu, ItemStack template, int maxStack, int desired) {
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        int firstEmpty = -1;
        int largestPartial = -1;
        int largestSpace = 0;
        for (int s = StorageType.PLAYER_INV_START; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                if (firstEmpty == -1) firstEmpty = s;
            } else if (ItemStack.isSameItemSameComponents(st, template) && st.getCount() < maxStack) {
                int space = maxStack - st.getCount();
                if (space >= desired) {
                    return s;
                }
                if (space > largestSpace) {
                    largestSpace = space;
                    largestPartial = s;
                }
            }
        }
        return firstEmpty != -1 ? firstEmpty : largestPartial;
    }

    private static int findBestPlayerSourceSlot(ChestMenu menu, ItemStack template, int preferredSlot) {
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        if (preferredSlot >= StorageType.PLAYER_INV_START && preferredSlot < end) {
            ItemStack st = menu.getSlot(preferredSlot).getItem();
            if (!st.isEmpty()
                    && ItemStack.isSameItemSameComponents(st, template)
                    && !ItemClassifier.classify(st).protectedUiItem()) {
                return preferredSlot;
            }
        }
        int best = -1;
        int bestCount = Integer.MAX_VALUE;
        for (int s = StorageType.PLAYER_INV_START; s < end; s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (!st.isEmpty()
                    && ItemStack.isSameItemSameComponents(st, template)
                    && !ItemClassifier.classify(st).protectedUiItem()) {
                if (st.getCount() < bestCount) {
                    bestCount = st.getCount();
                    best = s;
                }
            }
        }
        return best;
    }

    private static int findEmptyPlayerSlot(ChestMenu menu) {
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        for (int s = StorageType.PLAYER_INV_START; s < end; s++) {
            if (menu.getSlot(s).getItem().isEmpty()) {
                return s;
            }
        }
        return -1;
    }

    private static int findBankReturnSlotOnCurrentPage(ChestMenu menu, ItemStack template, int maxStack) {
        int firstEmpty = -1;
        for (int s = 0; s < StorageType.STORAGE_SLOT_COUNT && s < menu.slots.size(); s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                if (firstEmpty == -1) firstEmpty = s;
            } else if (ItemStack.isSameItemSameComponents(st, template) && st.getCount() < maxStack) {
                return s;
            }
        }
        return firstEmpty;
    }

    private static int findBankPartialOnCurrentPage(ChestMenu menu, ItemStack template, int maxStack) {
        for (int s = 0; s < StorageType.STORAGE_SLOT_COUNT && s < menu.slots.size(); s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (!st.isEmpty() && st.getCount() < maxStack && ItemStack.isSameItemSameComponents(st, template)) {
                return s;
            }
        }
        return -1;
    }

    private static int findEmptyBankSlotOnCurrentPage(ChestMenu menu) {
        for (int s = 0; s < StorageType.STORAGE_SLOT_COUNT && s < menu.slots.size(); s++) {
            if (menu.getSlot(s).getItem().isEmpty()) {
                return s;
            }
        }
        return -1;
    }

    private static Optional<BankIndex.TargetBankSlot> findBestDepositSlotOnCurrentPage(
            ChestMenu menu, ItemStack template, int maxStack) {
        int firstEmpty = -1;
        for (int s = 0; s < StorageType.STORAGE_SLOT_COUNT && s < menu.slots.size(); s++) {
            ItemStack st = menu.getSlot(s).getItem();
            if (st.isEmpty()) {
                if (firstEmpty == -1) firstEmpty = s;
            } else if (st.getCount() < maxStack && ItemStack.isSameItemSameComponents(st, template)) {
                return Optional.of(new BankIndex.TargetBankSlot(0, s, st.getCount(), maxStack));
            }
        }
        if (firstEmpty != -1) {
            return Optional.of(new BankIndex.TargetBankSlot(0, firstEmpty, 0, maxStack));
        }
        return Optional.empty();
    }

    private static int slotCount(ChestMenu menu, int slot) {
        if (slot < 0 || slot >= menu.slots.size()) {
            return 0;
        }
        ItemStack st = menu.getSlot(slot).getItem();
        return st.isEmpty() ? 0 : st.getCount();
    }
}
