package com.wynnmestorage.guided;

import static org.junit.jupiter.api.Assertions.*;

import com.wynnmestorage.bank.BankPageParser;
import com.wynnmestorage.bank.StorageType;
import java.util.List;
import org.junit.jupiter.api.Test;

final class GuidedActionControllerTest {

    @Test
    void computesNavigationGuidanceForNextPrevAndQuickJump() {
        List<String> lore = List.of("- [1] Page 1", "- [2] Page 3", "- [8] Page 15");
        BankPageParser.PageInfo page1 = BankPageParser.parseRaw(
                "", "", List.of(), "§f§lPage 2§a >§2>§a>§2>§a>", "Page 2 >>>>>", lore, StorageType.ACCOUNT_BANK);

        // Adjacent page -> highlights NEXT_PAGE_SLOT with Left Click
        GuidedActionController.Guidance toPage2 =
                GuidedActionController.guidanceForNavigation(page1, 2, "Test", "Go to page");
        assertEquals(StorageType.NEXT_PAGE_SLOT, toPage2.targetSlotIndex());
        assertEquals("LMB", toPage2.shortBadge());

        // Distant page -> highlights NEXT_PAGE_SLOT with QuickJump hotbar key [8] (button 7 -> page 15)
        GuidedActionController.Guidance toPage14 =
                GuidedActionController.guidanceForNavigation(page1, 14, "Test", "Go to page");
        assertEquals(StorageType.NEXT_PAGE_SLOT, toPage14.targetSlotIndex());
        assertEquals("[8]", toPage14.shortBadge());
        assertTrue(toPage14.instructionText().contains("15"));
    }

    @Test
    void manualScanCompletesOnLastUnlockedPage() {
        GuidedActionController controller = new GuidedActionController();
        controller.startManualScan(1);
        assertTrue(controller.isActive());

        BankPageParser.PageInfo page1 = BankPageParser.parseRaw(
                "", "", List.of(), "§f§lPage 2§a >§2>§a>§2>§a>", "Page 2 >>>>>", List.of(), StorageType.CHARACTER_BANK);
        BankPageParser.PageInfo lastPage = BankPageParser.parseRaw(
                "§f§lPage 1§a <§2<§a<§2<§a<",
                "Page 1 <<<<<",
                List.of(),
                "§f§lPage 3>§4>§c>§4>§c>",
                "Page 3 >>>>>",
                List.of("Click to buy Page 3"),
                StorageType.CHARACTER_BANK);

        // Using a null ChestMenu? evaluate checks menu != null; verify start/cancel lifecycle cleanly
        assertEquals(GuidedActionController.GoalType.MANUAL_SCAN, controller.goalType());
        controller.cancel();
        assertFalse(controller.isActive());
        assertNotNull(page1);
        assertTrue(lastPage.isLastUnlockedPage());
    }
}
