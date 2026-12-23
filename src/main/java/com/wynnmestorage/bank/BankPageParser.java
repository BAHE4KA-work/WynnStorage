package com.wynnmestorage.bank;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Parses Wynncraft personal bank page navigation buttons (slots 51 & 52)
 * and computes optimal page navigation steps using Quick Jump + Next/Prev.
 */
public final class BankPageParser {
    private static final String FINAL_PAGE_GLYPH = "\uDB3F\uDFFF";
    private static final Pattern NEXT_PAGE_STYLED =
            Pattern.compile(".*Page\\s+(\\d+).*§a\\s*>§2>§a>§2>§a>.*");
    private static final Pattern PREV_PAGE_STYLED =
            Pattern.compile(".*Page\\s+(\\d+).*§a\\s*<§2<§a<§2<§a<.*");
    private static final Pattern NEXT_PAGE_PLAIN =
            Pattern.compile(".*Page\\s+(\\d+)\\s*>+.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern PREV_PAGE_PLAIN =
            Pattern.compile(".*Page\\s+(\\d+)\\s*<+.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUICK_JUMP_LORE =
            Pattern.compile(".*Page\\s+(\\d+).*", Pattern.CASE_INSENSITIVE);

    private static final String LOCKED_ARROWS_MARKER = ">§4>§c>§4>§c>";
    private static final String ALT_LOCKED_ARROWS_MARKER = "§c>§4>§c>";

    private BankPageParser() {}

    public record PageInfo(
            int currentPage,
            boolean hasPrevPage,
            boolean hasNextUnlockedPage,
            boolean isLastUnlockedPage,
            Map<Integer, Integer> quickJumpPageToButton) {

        public PageInfo {
            quickJumpPageToButton = Collections.unmodifiableMap(new HashMap<>(quickJumpPageToButton));
        }
    }

    public sealed interface NavStep {
        record Arrived() implements NavStep {}

        record ClickNext() implements NavStep {}

        record ClickPrev() implements NavStep {}

        record QuickJump(int slotIndex, int hotbarButton, int destinationPage) implements NavStep {}
    }

    public static PageInfo parse(ItemStack prevStack, ItemStack nextStack, StorageType storageType) {
        String prevLegacy = prevStack == null || prevStack.isEmpty()
                ? ""
                : ComponentStyleUtil.toLegacyString(prevStack.getHoverName());
        String prevPlain = prevStack == null || prevStack.isEmpty()
                ? ""
                : ComponentStyleUtil.stripFormatting(prevStack.getHoverName().getString());
        List<String> prevLore = extractPlainLore(prevStack);

        String nextLegacy = nextStack == null || nextStack.isEmpty()
                ? ""
                : ComponentStyleUtil.toLegacyString(nextStack.getHoverName());
        String nextPlain = nextStack == null || nextStack.isEmpty()
                ? ""
                : ComponentStyleUtil.stripFormatting(nextStack.getHoverName().getString());
        List<String> nextLore = extractPlainLore(nextStack);

        return parseRaw(prevLegacy, prevPlain, prevLore, nextLegacy, nextPlain, nextLore, storageType);
    }

    public static PageInfo parseRaw(
            String prevLegacy,
            String prevPlain,
            List<String> prevLore,
            String nextLegacy,
            String nextPlain,
            List<String> nextLore,
            StorageType storageType) {

        int currentPage = -1;
        boolean hasPrev = false;
        boolean hasNextUnlocked = false;
        boolean isLastUnlocked = false;

        // Parse Previous Page (slot 51)
        int prevPageTarget = extractPageNumber(prevLegacy, prevPlain, PREV_PAGE_STYLED, PREV_PAGE_PLAIN);
        if (prevPageTarget >= 1) {
            currentPage = prevPageTarget + 1;
            hasPrev = true;
        }

        // Parse Next Page (slot 52) — carefully distinguish unlocked next page from Buy/Locked/Final placeholder!
        boolean nextIsEmpty = nextPlain == null || nextPlain.isBlank();
        boolean nextIsLockedOrFinal = nextIsEmpty || isLockedOrFinalNextButton(nextLegacy, nextPlain, nextLore);

        if (nextIsLockedOrFinal) {
            hasNextUnlocked = false;
            isLastUnlocked = true;
            // Even when locked (e.g. "Page 9 >>>>>"), try to infer currentPage if prev wasn't parsed
            if (currentPage == -1 && !nextIsEmpty) {
                int lockedNextNum = extractPageNumber(nextLegacy, nextPlain, NEXT_PAGE_STYLED, NEXT_PAGE_PLAIN);
                if (lockedNextNum >= 2) {
                    currentPage = lockedNextNum - 1;
                }
            }
        } else {
            int nextPageTarget = extractPageNumber(nextLegacy, nextPlain, NEXT_PAGE_STYLED, NEXT_PAGE_PLAIN);
            if (nextPageTarget >= 2) {
                if (currentPage == -1) {
                    currentPage = nextPageTarget - 1;
                }
                hasNextUnlocked = true;
                isLastUnlocked = false;
            } else {
                // Unknown non-page item in slot 52: never click blindly
                hasNextUnlocked = false;
                isLastUnlocked = true;
            }
        }

        if (currentPage < 1) {
            currentPage = 1;
        }
        if (storageType != null && currentPage >= storageType.maxPages()) {
            hasNextUnlocked = false;
            isLastUnlocked = true;
        }

        // Parse Quick Jump hotbar destinations from next button lore (or prev button lore on last page)
        Map<Integer, Integer> quickJumpMap = new HashMap<>();
        if (storageType != null) {
            List<String> sourceLore = hasNextUnlocked ? nextLore : prevLore;
            parseQuickJumpLore(sourceLore, storageType.quickJumpDestinations(), quickJumpMap);
        }

        return new PageInfo(currentPage, hasPrev, hasNextUnlocked, isLastUnlocked, quickJumpMap);
    }

    public static boolean isLockedOrFinalNextButton(String legacyName, String plainName, List<String> plainLore) {
        if (plainName == null || plainName.isBlank()) {
            return true;
        }
        if (plainName.equals(FINAL_PAGE_GLYPH) || plainName.contains(FINAL_PAGE_GLYPH)) {
            return true;
        }
        if (legacyName != null
                && (legacyName.contains(LOCKED_ARROWS_MARKER) || legacyName.contains(ALT_LOCKED_ARROWS_MARKER))) {
            return true;
        }
        String lowerName = plainName.toLowerCase(Locale.ROOT);
        if (lowerName.contains("unlock") || lowerName.contains("buy") || lowerName.contains("locked")) {
            return true;
        }
        if (plainLore != null) {
            for (String line : plainLore) {
                if (line == null) continue;
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.contains("click to buy")
                        || lower.contains("unlock page")
                        || lower.contains("buy page")
                        || lower.contains("purchase")
                        || lower.contains("not unlocked")
                        || lower.contains("locked page")
                        || (lower.contains("cost") && lower.contains("emerald"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int extractPageNumber(
            String legacyName, String plainName, Pattern styledPattern, Pattern plainPattern) {
        if (legacyName != null && !legacyName.isEmpty()) {
            Matcher m = styledPattern.matcher(legacyName);
            if (m.matches()) {
                return safeParseInt(m.group(1), -1);
            }
        }
        if (plainName != null && !plainName.isEmpty()) {
            Matcher m = plainPattern.matcher(plainName);
            if (m.matches()) {
                return safeParseInt(m.group(1), -1);
            }
        }
        return -1;
    }

    private static void parseQuickJumpLore(
            List<String> loreLines, List<Integer> expectedDestinations, Map<Integer, Integer> outMap) {
        if (loreLines == null || loreLines.isEmpty() || expectedDestinations == null) {
            return;
        }
        for (String line : loreLines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (!trimmed.startsWith("-") && !trimmed.contains("Page ")) {
                continue;
            }
            Matcher m = QUICK_JUMP_LORE.matcher(trimmed);
            if (m.matches()) {
                int pageNum = safeParseInt(m.group(1), -1);
                int idx = expectedDestinations.indexOf(pageNum);
                if (idx >= 0 && idx <= 8) {
                    outMap.put(pageNum, idx);
                }
            }
        }
    }

    /**
     * Computes the single best next click to move from currentPage towards targetPage.
     * Uses Wynncraft Quick Jump (hotbar key SWAP on slot 52 or 51) whenever it strictly reduces steps.
     */
    public static NavStep computeNavigationStep(PageInfo info, int targetPage) {
        int current = info.currentPage();
        if (current == targetPage) {
            return new NavStep.Arrived();
        }
        int directDistance = Math.abs(targetPage - current);
        if (directDistance == 1) {
            if (targetPage > current && info.hasNextUnlockedPage()) {
                return new NavStep.ClickNext();
            }
            if (targetPage < current && info.hasPrevPage()) {
                return new NavStep.ClickPrev();
            }
            return new NavStep.Arrived();
        }

        // Check if a Quick Jump destination is strictly faster than walking 1-by-1
        int quickJumpSlot = info.hasNextUnlockedPage()
                ? StorageType.NEXT_PAGE_SLOT
                : (info.hasPrevPage() ? StorageType.PREV_PAGE_SLOT : -1);

        if (quickJumpSlot != -1 && !info.quickJumpPageToButton().isEmpty()) {
            int bestPage = -1;
            int bestButton = -1;
            int bestTotalCost = directDistance; // Must beat directDistance (cost = 1 jump + |target - jumpPage|)

            for (Map.Entry<Integer, Integer> entry : info.quickJumpPageToButton().entrySet()) {
                int jumpPage = entry.getKey();
                int button = entry.getValue();
                if (jumpPage == current) {
                    continue;
                }
                int cost = 1 + Math.abs(targetPage - jumpPage);
                if (cost < bestTotalCost) {
                    bestTotalCost = cost;
                    bestPage = jumpPage;
                    bestButton = button;
                }
            }

            if (bestPage != -1) {
                return new NavStep.QuickJump(quickJumpSlot, bestButton, bestPage);
            }
        }

        if (targetPage > current && info.hasNextUnlockedPage()) {
            return new NavStep.ClickNext();
        }
        if (targetPage < current && info.hasPrevPage()) {
            return new NavStep.ClickPrev();
        }
        return new NavStep.Arrived();
    }

    private static List<String> extractPlainLore(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) {
            return List.of();
        }
        return lore.lines().stream()
                .map(c -> ComponentStyleUtil.stripFormatting(c.getString()))
                .toList();
    }

    private static int safeParseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
