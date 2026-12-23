package com.wynnmestorage.bank;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class BankPageParserTest {

    @Test
    void detectsAccountAndCharacterBankTitles() {
        assertEquals(
                Optional.of(StorageType.ACCOUNT_BANK),
                StorageType.detectFromTitle("\uDAFF\uDFF0\uE00F\uDAFF\uDF68\uF000"));
        assertEquals(
                Optional.of(StorageType.CHARACTER_BANK),
                StorageType.detectFromTitle("\uDAFF\uDFF0\uE00F\uDAFF\uDF68\uF001"));
        assertEquals(Optional.of(StorageType.ACCOUNT_BANK), StorageType.detectFromTitle("Account Bank"));
        assertEquals(Optional.of(StorageType.CHARACTER_BANK), StorageType.detectFromTitle("§6Character Bank"));
        assertEquals(Optional.empty(), StorageType.detectFromTitle("Loot Chest"));
        assertEquals(Optional.empty(), StorageType.detectFromTitle("Trade Market"));
    }

    @Test
    void parsesFirstPageUnlockedNextAndQuickJumps() {
        List<String> quickJumpLore = List.of(
                "Quick Jump:",
                "- [1] Page 1",
                "- [2] Page 3",
                "- [3] Page 5",
                "- [4] Page 7",
                "- [5] Page 9",
                "- [6] Page 11",
                "- [7] Page 13",
                "- [8] Page 15",
                "- [9] Page 17");

        BankPageParser.PageInfo info = BankPageParser.parseRaw(
                "",
                "",
                List.of(),
                "§f§lPage 2§a >§2>§a>§2>§a>",
                "Page 2 >>>>>",
                quickJumpLore,
                StorageType.ACCOUNT_BANK);

        assertEquals(1, info.currentPage());
        assertFalse(info.hasPrevPage());
        assertTrue(info.hasNextUnlockedPage());
        assertFalse(info.isLastUnlockedPage());
        assertEquals(0, info.quickJumpPageToButton().get(1));
        assertEquals(7, info.quickJumpPageToButton().get(15));
        assertEquals(8, info.quickJumpPageToButton().get(17));
    }

    @Test
    void detectsLockedBuyPageAsLastUnlockedPage() {
        // Red arrows in Wynncraft indicate next page is NOT purchased yet -> MUST NOT click!
        BankPageParser.PageInfo redArrows = BankPageParser.parseRaw(
                "§f§lPage 7§a <§2<§a<§2<§a<",
                "Page 7 <<<<<",
                List.of(),
                "§f§lPage 9>§4>§c>§4>§c>",
                "Page 9 >>>>>",
                List.of("Click to buy Page 9", "Cost: 16 Liquid Emeralds"),
                StorageType.ACCOUNT_BANK);

        assertEquals(8, redArrows.currentPage());
        assertTrue(redArrows.hasPrevPage());
        assertFalse(redArrows.hasNextUnlockedPage());
        assertTrue(redArrows.isLastUnlockedPage());

        // Final page invisible glyph
        BankPageParser.PageInfo finalGlyph = BankPageParser.parseRaw(
                "§f§lPage 20§a <§2<§a<§2<§a<",
                "Page 20 <<<<<",
                List.of("- [1] Page 1"),
                "\uDB3F\uDFFF",
                "\uDB3F\uDFFF",
                List.of(),
                StorageType.ACCOUNT_BANK);

        assertEquals(21, finalGlyph.currentPage());
        assertFalse(finalGlyph.hasNextUnlockedPage());
        assertTrue(finalGlyph.isLastUnlockedPage());
        assertEquals(0, finalGlyph.quickJumpPageToButton().get(1));
    }

    @Test
    void computesOptimalNavigationWithQuickJump() {
        List<String> lore = List.of("- [1] Page 1", "- [2] Page 3", "- [3] Page 5", "- [8] Page 15");
        BankPageParser.PageInfo page1 = BankPageParser.parseRaw(
                "", "", List.of(), "§f§lPage 2§a >§2>§a>§2>§a>", "Page 2 >>>>>", lore, StorageType.ACCOUNT_BANK);

        assertInstanceOf(BankPageParser.NavStep.Arrived.class, BankPageParser.computeNavigationStep(page1, 1));
        assertInstanceOf(BankPageParser.NavStep.ClickNext.class, BankPageParser.computeNavigationStep(page1, 2));

        // 1 -> 14: QuickJump to 15 (btn 7) takes 2 total clicks vs 13 clicks walking
        BankPageParser.NavStep stepTo14 = BankPageParser.computeNavigationStep(page1, 14);
        assertInstanceOf(BankPageParser.NavStep.QuickJump.class, stepTo14);
        BankPageParser.NavStep.QuickJump qj = (BankPageParser.NavStep.QuickJump) stepTo14;
        assertEquals(StorageType.NEXT_PAGE_SLOT, qj.slotIndex());
        assertEquals(7, qj.hotbarButton());
        assertEquals(15, qj.destinationPage());
    }
}
