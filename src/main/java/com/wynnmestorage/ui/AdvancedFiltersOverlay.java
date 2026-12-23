package com.wynnmestorage.ui;

import com.wynnmestorage.market.WynnCurrency;
import com.wynnmestorage.market.WynnTradeCache;
import com.wynnmestorage.model.AdvancedFilterState;
import com.wynnmestorage.model.AdvancedFilterState.StatFilterRule;
import com.wynnmestorage.model.CraftingProfession;
import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Wynncraft-themed modal overlay for extended bank filters:
 * - Level range (Combat / Crafting) + quick presets
 * - Ingredient crafting professions (8 multi-select toggle chips)
 * - Market price range from WynnTrade cache (E/EB/LE/STX, per-unit or total stack)
 * - Multi-stat rules (gear stats + ingredient resulting stats) with bank stat dropdown picker
 */
public final class AdvancedFiltersOverlay {
    private static final int COL_BACKDROP = 0xC4120C08;
    private static final int COL_PANEL_BG = 0xFF4F3E31;
    private static final int COL_PANEL_HI = 0xFF8B735E;
    private static final int COL_PANEL_SH = 0xFF3E3026;
    private static final int COL_BORDER = 0xFF201812;
    private static final int COL_CARD_BG = 0xFF33261D;
    private static final int COL_CARD_BORDER = 0xFF5A4738;
    private static final int COL_CHIP_BG = 0xFF564436;
    private static final int COL_CHIP_HOVER = 0xFF6A5544;
    private static final int COL_CHIP_ACTIVE = 0xFF7D5628;
    private static final int COL_GOLD = 0xFFF0B443;
    private static final int COL_EMERALD = 0xFF55C965;
    private static final int COL_TEXT = 0xFFF7EBD5;
    private static final int COL_MUTED = 0xFFC5B197;
    private static final int COL_WARN = 0xFFFF9B6A;

    private record Pill(int x, int y, int w, int h, String label, boolean active, String tooltip, Runnable onClick) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Font font;
    private final AdvancedFilterState state;
    private final Runnable onChanged;
    private final Runnable onReloadCache;
    private final Runnable onClose;

    private int mx, my, mw, mh;
    private int leftCardX, leftCardY, leftCardW, leftCardH;
    private int rightCardX, rightCardY, rightCardW, rightCardH;
    private int statCardX, statCardY, statCardW, statCardH;

    private EditBox minLevelBox;
    private EditBox maxLevelBox;
    private EditBox minPriceBox;
    private EditBox maxPriceBox;
    private final List<EditBox> statQueryBoxes = new ArrayList<>();
    private final List<EditBox> statMinBoxes = new ArrayList<>();
    private final List<EditBox> statMaxBoxes = new ArrayList<>();
    private final List<EditBox> allBoxes = new ArrayList<>();

    private final List<Pill> pills = new ArrayList<>();
    private List<String> availableBankStats = List.of();

    // Stat dropdown picker state
    private int openStatDropdownRow = -1;
    private int dropdownScroll = 0;
    private int ddX, ddY, ddW, ddH;
    private List<String> ddFilteredStats = List.of();

    public AdvancedFiltersOverlay(
            Font font,
            AdvancedFilterState state,
            Runnable onChanged,
            Runnable onReloadCache,
            Runnable onClose) {
        this.font = font;
        this.state = state;
        this.onChanged = onChanged;
        this.onReloadCache = onReloadCache;
        this.onClose = onClose;
    }

    public void setAvailableBankStats(List<String> stats) {
        this.availableBankStats = stats == null ? List.of() : stats;
        refreshDropdownFiltered();
    }

    public void layout(int panelX, int panelY, int panelW, int panelH) {
        this.mw = Math.min(panelW - 10, 424);
        this.mh = Math.min(panelH - 8, 266);
        this.mx = panelX + (panelW - mw) / 2;
        this.my = panelY + (panelH - mh) / 2;

        rebuildControls();
    }

    public void rebuildControls() {
        EditBox previouslyFocused = getFocusedBox();
        int focusedIndex = previouslyFocused != null ? allBoxes.indexOf(previouslyFocused) : -1;

        pills.clear();
        allBoxes.clear();
        statQueryBoxes.clear();
        statMinBoxes.clear();
        statMaxBoxes.clear();

        if (state.statRules.isEmpty()) {
            state.statRules.add(new StatFilterRule());
        }

        // Header buttons: Reset All + Done
        int doneW = 54;
        int resetW = 56;
        pills.add(new Pill(
                mx + mw - 8 - doneW,
                my + 5,
                doneW,
                14,
                Loc.trOr("wynnmestorage.adv.done", "Done"),
                true,
                null,
                onClose));
        pills.add(new Pill(
                mx + mw - 12 - doneW - resetW,
                my + 5,
                resetW,
                14,
                Loc.trOr("wynnmestorage.adv.reset", "Reset"),
                false,
                Loc.trOr("wynnmestorage.adv.reset.tip", "Clear all extended filters"),
                () -> {
                    state.reset();
                    openStatDropdownRow = -1;
                    rebuildControls();
                    onChanged.run();
                }));

        int pad = 7;
        int topSectionY = my + 23;
        int topSectionH = 116;
        int colGap = 6;
        leftCardW = (mw - pad * 2 - colGap) * 53 / 100;
        rightCardW = mw - pad * 2 - colGap - leftCardW;
        leftCardX = mx + pad;
        leftCardY = topSectionY;
        leftCardH = topSectionH;
        rightCardX = leftCardX + leftCardW + colGap;
        rightCardY = topSectionY;
        rightCardH = topSectionH;

        // --- LEFT CARD: Level Range (top half) + Market Price (bottom half) ---
        int lx = leftCardX + 5;
        int lw = leftCardW - 10;
        int fromLblW = Math.max(16, font.width(Loc.trOr("wynnmestorage.adv.from_short", "Min")) + 3);
        int toLblW = Math.max(16, font.width(Loc.trOr("wynnmestorage.adv.to_short", "Max")) + 3);

        int lvInputY = leftCardY + 13;
        int boxW = Math.max(36, (lw - fromLblW - toLblW - 6) / 2);
        minLevelBox = makeBox(lx + fromLblW, lvInputY, boxW, 13, state.minLevelText, "1", 4, val -> {
            String clean = val.replaceAll("[^0-9]", "");
            if (!clean.equals(val)) {
                minLevelBox.setValue(clean);
                return;
            }
            state.minLevelText = clean;
            onChanged.run();
        });
        maxLevelBox = makeBox(lx + fromLblW + boxW + 4 + toLblW, lvInputY, boxW, 13, state.maxLevelText, "120", 4, val -> {
            String clean = val.replaceAll("[^0-9]", "");
            if (!clean.equals(val)) {
                maxLevelBox.setValue(clean);
                return;
            }
            state.maxLevelText = clean;
            onChanged.run();
        });

        // Level quick presets
        int lvPresY = lvInputY + 16;
        String[][] lvPresets = {
            {Loc.trOr("wynnmestorage.common.all", "All"), "", ""},
            {"1-60", "1", "60"},
            {"60-80", "60", "80"},
            {"80-100", "80", "100"},
            {"100+", "100", ""}
        };
        int px = lx;
        int presGap = 2;
        int presW = (lw - presGap * (lvPresets.length - 1)) / lvPresets.length;
        for (int i = 0; i < lvPresets.length; i++) {
            String lbl = lvPresets[i][0];
            String lo = lvPresets[i][1];
            String hi = lvPresets[i][2];
            int w = (i == lvPresets.length - 1) ? (lx + lw - px) : presW;
            boolean act = state.minLevelText.equals(lo) && state.maxLevelText.equals(hi);
            pills.add(new Pill(px, lvPresY, w, 12, lbl, act, null, () -> {
                state.minLevelText = lo;
                state.maxLevelText = hi;
                minLevelBox.setValue(lo);
                maxLevelBox.setValue(hi);
                rebuildControls();
                onChanged.run();
            }));
            px += w + presGap;
        }

        // Price Reload button in Market Price header
        int priceHeaderY = leftCardY + 49;
        pills.add(new Pill(
                leftCardX + leftCardW - 18,
                priceHeaderY - 1,
                14,
                12,
                "↻",
                false,
                Loc.trOr("wynnmestorage.adv.price.reload_tip", "Reload WynnTrade cache from disk"),
                () -> {
                    onReloadCache.run();
                    rebuildControls();
                }));

        int prInputY = priceHeaderY + 13;
        minPriceBox = makeBox(lx + fromLblW, prInputY, boxW, 13, state.minPriceText, "1eb", 16, val -> {
            state.minPriceText = val;
            onChanged.run();
        });
        maxPriceBox = makeBox(lx + fromLblW + boxW + 4 + toLblW, prInputY, boxW, 13, state.maxPriceText, "1stx", 16, val -> {
            state.maxPriceText = val;
            onChanged.run();
        });

        // Price scope toggle + Only Priced toggle
        int prOptY = prInputY + 16;
        int halfW = (lw - 3) / 2;
        pills.add(new Pill(
                lx,
                prOptY,
                halfW,
                12,
                state.priceScopeTotalStack
                        ? Loc.trOr("wynnmestorage.adv.price.scope_stack", "Scope: Stack")
                        : Loc.trOr("wynnmestorage.adv.price.scope_unit", "Scope: 1 pc"),
                state.priceScopeTotalStack,
                Loc.trOr("wynnmestorage.adv.price.scope_tip", "Compare price per 1 item or total stack value"),
                () -> {
                    state.priceScopeTotalStack = !state.priceScopeTotalStack;
                    rebuildControls();
                    onChanged.run();
                }));
        pills.add(new Pill(
                lx + halfW + 3,
                prOptY,
                lw - halfW - 3,
                12,
                Loc.trOr("wynnmestorage.adv.price.only_priced", "Only priced"),
                state.onlyWithMarketPrice,
                Loc.trOr("wynnmestorage.adv.price.only_priced_tip", "Hide items without a cached market price"),
                () -> {
                    state.onlyWithMarketPrice = !state.onlyWithMarketPrice;
                    rebuildControls();
                    onChanged.run();
                }));

        // Price quick presets
        int prPresY = prOptY + 15;
        String[][] prPresets = {
            {Loc.trOr("wynnmestorage.common.all", "All"), "", ""},
            {"≥1EB", "1eb", ""},
            {"≥1LE", "1le", ""},
            {"≥16LE", "16le", ""},
            {"≥1STX", "1stx", ""}
        };
        int ppx = lx;
        int prPresW = (lw - presGap * (prPresets.length - 1)) / prPresets.length;
        for (int i = 0; i < prPresets.length; i++) {
            String lbl = prPresets[i][0];
            String lo = prPresets[i][1];
            String hi = prPresets[i][2];
            int w = (i == prPresets.length - 1) ? (lx + lw - ppx) : prPresW;
            boolean act = state.minPriceText.equalsIgnoreCase(lo) && state.maxPriceText.equalsIgnoreCase(hi);
            pills.add(new Pill(ppx, prPresY, w, 12, lbl, act, null, () -> {
                state.minPriceText = lo;
                state.maxPriceText = hi;
                minPriceBox.setValue(lo);
                maxPriceBox.setValue(hi);
                rebuildControls();
                onChanged.run();
            }));
            ppx += w + presGap;
        }

        // --- RIGHT CARD: 8 Ingredient Crafting Professions (2 columns x 4 rows) ---
        int rx = rightCardX + 5;
        int rw = rightCardW - 10;
        if (!state.professions.isEmpty()) {
            pills.add(new Pill(
                    rightCardX + rightCardW - 38,
                    rightCardY + 3,
                    33,
                    11,
                    Loc.trOr("wynnmestorage.adv.clear_short", "Clear"),
                    false,
                    null,
                    () -> {
                        state.professions.clear();
                        rebuildControls();
                        onChanged.run();
                    }));
        }

        CraftingProfession[] profs = CraftingProfession.values();
        int pColW = (rw - 4) / 2;
        int pRowH = 18;
        int pStartY = rightCardY + 16;
        for (int i = 0; i < profs.length; i++) {
            CraftingProfession prof = profs[i];
            int col = i % 2;
            int row = i / 2;
            int cx = rx + col * (pColW + 4);
            int cy = pStartY + row * (pRowH + 3);
            int cw = col == 1 ? (rx + rw - cx) : pColW;
            boolean active = state.professions.contains(prof);
            pills.add(new Pill(
                    cx,
                    cy,
                    cw,
                    pRowH,
                    prof.label(),
                    active,
                    Loc.trOr("wynnmestorage.adv.prof.tip", "Show ingredients usable in %s", prof.label()),
                    () -> {
                        if (state.professions.contains(prof)) {
                            state.professions.remove(prof);
                        } else {
                            state.professions.add(prof);
                        }
                        rebuildControls();
                        onChanged.run();
                    }));
        }

        // --- BOTTOM CARD: Multi-Stat Rules (gear stats + ingredient resulting stats) ---
        statCardX = mx + pad;
        statCardY = topSectionY + topSectionH + 5;
        statCardW = mw - pad * 2;
        statCardH = Math.max(76, my + mh - statCardY - 6);

        int addBtnW = 48;
        int logicBtnW = 62;
        if (state.statRules.size() < AdvancedFilterState.MAX_STAT_RULES) {
            pills.add(new Pill(
                    statCardX + statCardW - 5 - addBtnW,
                    statCardY + 3,
                    addBtnW,
                    12,
                    Loc.trOr("wynnmestorage.adv.stat.add", "+ Stat"),
                    true,
                    null,
                    () -> {
                        if (state.statRules.size() < AdvancedFilterState.MAX_STAT_RULES) {
                            state.statRules.add(new StatFilterRule());
                            rebuildControls();
                        }
                    }));
        }
        pills.add(new Pill(
                statCardX + statCardW - 9 - addBtnW - logicBtnW,
                statCardY + 3,
                logicBtnW,
                12,
                state.statMatchAll
                        ? Loc.trOr("wynnmestorage.adv.stat.logic_and", "Logic: AND")
                        : Loc.trOr("wynnmestorage.adv.stat.logic_or", "Logic: OR"),
                !state.statMatchAll,
                Loc.trOr("wynnmestorage.adv.stat.logic_tip", "AND = item must match all stats; OR = match any stat"),
                () -> {
                    state.statMatchAll = !state.statMatchAll;
                    rebuildControls();
                    onChanged.run();
                }));

        int rowStartY = statCardY + 19;
        int rowStep = 19;
        int maxRows = Math.min(state.statRules.size(), Math.max(1, (statCardH - 22) / rowStep));
        int sx = statCardX + 5;
        int sw = statCardW - 10;
        int pickW = 14;
        int numW = 40;
        int delW = 14;
        int statFromGap = fromLblW + 3;
        int statToGap = toLblW + 3;
        int statBoxW = Math.max(80, sw - pickW - 2 - statFromGap - numW - statToGap - numW - 4 - delW - 2);

        for (int i = 0; i < maxRows; i++) {
            final int rowIdx = i;
            StatFilterRule rule = state.statRules.get(i);
            int ry = rowStartY + i * rowStep;

            EditBox qBox = makeBox(
                    sx,
                    ry,
                    statBoxW,
                    14,
                    rule.statQuery,
                    Loc.trOr("wynnmestorage.adv.stat.hint", "Walk Speed, Spell Damage, Durability..."),
                    48,
                    val -> {
                        rule.statQuery = val;
                        if (openStatDropdownRow == rowIdx) {
                            dropdownScroll = 0;
                            refreshDropdownFiltered();
                        }
                        onChanged.run();
                    });
            statQueryBoxes.add(qBox);

            int pickX = sx + statBoxW + 2;
            pills.add(new Pill(
                    pickX,
                    ry,
                    pickW,
                    14,
                    "▾",
                    openStatDropdownRow == rowIdx,
                    Loc.trOr("wynnmestorage.adv.stat.pick_tip", "Pick from stats found in your bank"),
                    () -> {
                        if (openStatDropdownRow == rowIdx) {
                            openStatDropdownRow = -1;
                        } else {
                            openStatDropdownRow = rowIdx;
                            dropdownScroll = 0;
                            refreshDropdownFiltered();
                        }
                        rebuildControls();
                    }));

            int minX = pickX + pickW + statFromGap;
            EditBox minB = makeBox(minX, ry, numW, 14, rule.minText, Loc.trOr("wynnmestorage.adv.from_short", "Min"), 8, val -> {
                String clean = sanitizeSignedInt(val);
                if (!clean.equals(val)) {
                    statMinBoxes.get(rowIdx).setValue(clean);
                    return;
                }
                rule.minText = clean;
                onChanged.run();
            });
            statMinBoxes.add(minB);

            int maxX = minX + numW + statToGap;
            EditBox maxB = makeBox(maxX, ry, numW, 14, rule.maxText, Loc.trOr("wynnmestorage.adv.to_short", "Max"), 8, val -> {
                String clean = sanitizeSignedInt(val);
                if (!clean.equals(val)) {
                    statMaxBoxes.get(rowIdx).setValue(clean);
                    return;
                }
                rule.maxText = clean;
                onChanged.run();
            });
            statMaxBoxes.add(maxB);

            int delX = sx + sw - delW;
            pills.add(new Pill(
                    delX,
                    ry,
                    delW,
                    14,
                    "×",
                    false,
                    null,
                    () -> {
                        if (state.statRules.size() > 1) {
                            state.statRules.remove(rowIdx);
                        } else {
                            rule.statQuery = "";
                            rule.minText = "";
                            rule.maxText = "";
                        }
                        if (openStatDropdownRow == rowIdx) {
                            openStatDropdownRow = -1;
                        } else if (openStatDropdownRow > rowIdx) {
                            openStatDropdownRow--;
                        }
                        rebuildControls();
                        onChanged.run();
                    }));
        }

        if (focusedIndex >= 0 && focusedIndex < allBoxes.size()) {
            allBoxes.get(focusedIndex).setFocused(true);
        }
        updateDropdownBounds();
    }

    private EditBox makeBox(
            int x,
            int y,
            int w,
            int h,
            String value,
            String hint,
            int maxLen,
            java.util.function.Consumer<String> responder) {
        EditBox box = new EditBox(font, x, y, w, h, Component.empty());
        box.setMaxLength(maxLen);
        if (hint != null && !hint.isEmpty()) {
            box.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY));
        }
        box.setValue(value == null ? "" : value);
        box.setResponder(responder);
        allBoxes.add(box);
        return box;
    }

    private void refreshDropdownFiltered() {
        if (openStatDropdownRow < 0 || openStatDropdownRow >= state.statRules.size()) {
            ddFilteredStats = List.of();
            return;
        }
        String q = state.statRules.get(openStatDropdownRow).statQuery.trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String st : availableBankStats) {
            if (q.isEmpty() || st.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(st);
            }
        }
        ddFilteredStats = out;
        int maxScroll = Math.max(0, ddFilteredStats.size() - 7);
        dropdownScroll = Math.clamp(dropdownScroll, 0, maxScroll);
        updateDropdownBounds();
    }

    private void updateDropdownBounds() {
        if (openStatDropdownRow < 0 || openStatDropdownRow >= statQueryBoxes.size()) {
            ddW = 0;
            ddH = 0;
            return;
        }
        EditBox anchor = statQueryBoxes.get(openStatDropdownRow);
        ddW = anchor.getWidth() + 16;
        int rows = Math.max(1, Math.min(7, ddFilteredStats.size()));
        ddH = rows * 13 + 4;
        ddX = anchor.getX();
        // Open upward above the row so it stays inside the modal cleanly
        ddY = Math.max(my + 22, anchor.getY() - ddH - 2);
    }

    public void render(GuiGraphicsExtractor g, int panelX, int panelY, int panelW, int panelH, int mouseX, int mouseY) {
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, COL_BACKDROP);

        // Main walnut modal panel
        g.fill(mx, my, mx + mw, my + mh, COL_PANEL_BG);
        g.outline(mx, my, mw, mh, COL_GOLD);
        g.outline(mx - 1, my - 1, mw + 2, mh + 2, COL_BORDER);
        g.horizontalLine(mx + 1, mx + mw - 2, my + 1, COL_PANEL_HI);
        g.verticalLine(mx + 1, my + 1, my + mh - 2, COL_PANEL_HI);
        g.horizontalLine(mx + 1, mx + mw - 2, my + mh - 2, COL_PANEL_SH);
        g.verticalLine(mx + mw - 2, my + 1, my + mh - 2, COL_PANEL_SH);

        int activeCnt = state.activeFilterCount();
        String title = activeCnt > 0
                ? Loc.trOr("wynnmestorage.adv.title_count", "Advanced Filters (%s)", activeCnt)
                : Loc.trOr("wynnmestorage.adv.title", "Advanced Filters");
        g.text(font, title, mx + 9, my + 8, COL_GOLD, true);

        // Cards
        drawCard(g, leftCardX, leftCardY, leftCardW, leftCardH);
        drawCard(g, rightCardX, rightCardY, rightCardW, rightCardH);
        drawCard(g, statCardX, statCardY, statCardW, statCardH);

        // Left Card labels: Level + Price
        int lx = leftCardX + 5;
        g.text(font, Loc.trOr("wynnmestorage.adv.level.header", "Level (Combat / Crafting)"), lx, leftCardY + 3, COL_GOLD, true);
        String fromLbl = Loc.trOr("wynnmestorage.adv.from_short", "Min");
        String toLbl = Loc.trOr("wynnmestorage.adv.to_short", "Max");
        int fromW = font.width(fromLbl);
        int toW = font.width(toLbl);
        g.text(font, fromLbl, minLevelBox.getX() - fromW - 2, minLevelBox.getY() + 3, COL_MUTED, false);
        g.text(font, toLbl, maxLevelBox.getX() - toW - 2, maxLevelBox.getY() + 3, COL_MUTED, false);

        g.horizontalLine(leftCardX + 4, leftCardX + leftCardW - 5, leftCardY + 45, COL_CARD_BORDER);

        WynnTradeCache cache = WynnTradeCache.get();
        int priceCnt = cache.priceCount();
        String priceHdr = Loc.trOr("wynnmestorage.adv.price.header", "Market Price");
        g.text(font, priceHdr, lx, leftCardY + 49, COL_GOLD, true);
        String priceBadge = priceCnt > 0
                ? Loc.trOr("wynnmestorage.adv.price.badge_ok", "%s prices", priceCnt)
                : Loc.trOr("wynnmestorage.adv.price.badge_empty", "0 prices");
        int badgeCol = priceCnt > 0 ? COL_EMERALD : COL_WARN;
        g.text(font, priceBadge, leftCardX + leftCardW - 22 - font.width(priceBadge), leftCardY + 49, badgeCol, false);

        g.text(font, fromLbl, minPriceBox.getX() - fromW - 2, minPriceBox.getY() + 3, COL_MUTED, false);
        g.text(font, toLbl, maxPriceBox.getX() - toW - 2, maxPriceBox.getY() + 3, COL_MUTED, false);

        // Right Card labels: Ingredient Professions + Catalog status
        g.text(font, Loc.trOr("wynnmestorage.adv.prof.header", "Ingredient Professions"), rightCardX + 5, rightCardY + 4, COL_GOLD, true);
        int catCnt = cache.catalogCount();
        String catTxt = catCnt > 0
                ? Loc.trOr("wynnmestorage.adv.catalog_loaded", "WynnTrade catalog: %s items", catCnt)
                : Loc.trOr("wynnmestorage.adv.catalog_none", "Lore parser only (no catalog)");
        g.text(
                font,
                font.plainSubstrByWidth(catTxt, rightCardW - 10),
                rightCardX + 5,
                rightCardY + rightCardH - 11,
                catCnt > 0 ? COL_EMERALD : COL_MUTED,
                false);

        // Bottom Card labels: Stats
        g.text(
                font,
                Loc.trOr("wynnmestorage.adv.stat.header", "Stats (Gear & Ingredient Craft Results)"),
                statCardX + 5,
                statCardY + 5,
                COL_GOLD,
                true);
        for (int i = 0; i < statMinBoxes.size(); i++) {
            EditBox minB = statMinBoxes.get(i);
            EditBox maxB = statMaxBoxes.get(i);
            g.text(font, fromLbl, minB.getX() - fromW - 2, minB.getY() + 3, COL_MUTED, false);
            g.text(font, toLbl, maxB.getX() - toW - 2, maxB.getY() + 3, COL_MUTED, false);
        }

        // Render Pills
        String hoveredTip = null;
        boolean ddOpen = openStatDropdownRow >= 0 && ddW > 0;
        for (Pill pill : pills) {
            boolean hover = !ddOpen && pill.contains(mouseX, mouseY);
            if (hover && pill.tooltip != null) {
                hoveredTip = pill.tooltip;
            }
            int bg = pill.active ? COL_CHIP_ACTIVE : (hover ? COL_CHIP_HOVER : COL_CHIP_BG);
            g.fill(pill.x, pill.y, pill.x + pill.w, pill.y + pill.h, bg);
            g.outline(pill.x, pill.y, pill.w, pill.h, pill.active ? COL_GOLD : COL_BORDER);
            String clipped = font.plainSubstrByWidth(pill.label, pill.w - 4);
            int tx = pill.x + (pill.w - font.width(clipped)) / 2;
            int ty = pill.y + (pill.h - font.lineHeight) / 2 + 1;
            g.text(font, clipped, tx, ty, pill.active ? 0xFFFFF4D6 : COL_TEXT, true);
        }

        // Render EditBoxes
        for (EditBox box : allBoxes) {
            box.extractRenderState(g);
        }

        // Live price parse feedback tooltip if user hovers price inputs
        if (!ddOpen && (minPriceBox.isMouseOver(mouseX, mouseY) || maxPriceBox.isMouseOver(mouseX, mouseY))) {
            OptionalLong lo = state.parsedMinPrice();
            OptionalLong hi = state.parsedMaxPrice();
            String loStr = lo.isPresent() ? WynnCurrency.formatCompact(lo.getAsLong()) : "—";
            String hiStr = hi.isPresent() ? WynnCurrency.formatCompact(hi.getAsLong()) : "—";
            hoveredTip = Loc.trOr("wynnmestorage.adv.price.hint_tip", "Units: E, EB, LE, STX, k, m (%s .. %s)", loStr, hiStr);
        }

        // Render Stat Picker Dropdown on top stratum if open
        if (ddOpen) {
            g.nextStratum();
            g.fill(ddX, ddY, ddX + ddW, ddY + ddH, 0xF5241A13);
            g.outline(ddX, ddY, ddW, ddH, COL_GOLD);
            g.outline(ddX - 1, ddY - 1, ddW + 2, ddH + 2, COL_BORDER);

            if (ddFilteredStats.isEmpty()) {
                String empty = Loc.trOr("wynnmestorage.adv.stat.none_found", "No stats in bank");
                g.text(font, font.plainSubstrByWidth(empty, ddW - 8), ddX + 4, ddY + 4, COL_MUTED, false);
            } else {
                int visible = Math.min(7, ddFilteredStats.size());
                for (int i = 0; i < visible; i++) {
                    int idx = dropdownScroll + i;
                    if (idx >= ddFilteredStats.size()) break;
                    String st = ddFilteredStats.get(idx);
                    int ry = ddY + 2 + i * 13;
                    boolean hov = mouseX >= ddX + 1 && mouseX < ddX + ddW - 1 && mouseY >= ry && mouseY < ry + 13;
                    if (hov) {
                        g.fill(ddX + 1, ry, ddX + ddW - 1, ry + 13, 0xFF6B4C25);
                    }
                    g.text(font, font.plainSubstrByWidth(st, ddW - 8), ddX + 4, ry + 2, hov ? 0xFFFFFFFF : COL_TEXT, true);
                }
            }
            return;
        }

        if (hoveredTip != null) {
            g.setTooltipForNextFrame(font, Component.literal(hoveredTip), mouseX, mouseY);
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        boolean left = event.isLeftMouse();

        // 1. Stat dropdown captures click first when open
        if (openStatDropdownRow >= 0 && ddW > 0) {
            if (mouseX >= ddX && mouseX < ddX + ddW && mouseY >= ddY && mouseY < ddY + ddH) {
                if (left && !ddFilteredStats.isEmpty()) {
                    int row = (int) ((mouseY - (ddY + 2)) / 13);
                    int idx = dropdownScroll + row;
                    if (idx >= 0 && idx < ddFilteredStats.size() && openStatDropdownRow < state.statRules.size()) {
                        String chosen = ddFilteredStats.get(idx);
                        state.statRules.get(openStatDropdownRow).statQuery = chosen;
                        if (openStatDropdownRow < statQueryBoxes.size()) {
                            statQueryBoxes.get(openStatDropdownRow).setValue(chosen);
                        }
                        openStatDropdownRow = -1;
                        rebuildControls();
                        onChanged.run();
                    }
                }
                return true;
            }
            openStatDropdownRow = -1;
            rebuildControls();
        }

        // 2. Click outside modal closes it
        if (mouseX < mx || mouseX >= mx + mw || mouseY < my || mouseY >= my + mh) {
            onClose.run();
            return true;
        }

        // 3. EditBoxes focus & cursor handling
        EditBox clickedBox = null;
        for (EditBox box : allBoxes) {
            if (box.isMouseOver(mouseX, mouseY)) {
                clickedBox = box;
                break;
            }
        }
        for (EditBox box : allBoxes) {
            box.setFocused(box == clickedBox);
        }
        if (clickedBox != null) {
            clickedBox.mouseClicked(event, isDoubleClick);
            return true;
        }

        // 4. Pills
        if (left) {
            for (Pill pill : pills) {
                if (pill.contains(mouseX, mouseY)) {
                    if (pill.onClick != null) {
                        pill.onClick.run();
                    }
                    return true;
                }
            }
        }
        return true;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (openStatDropdownRow >= 0 && ddW > 0
                && mouseX >= ddX && mouseX < ddX + ddW && mouseY >= ddY && mouseY < ddY + ddH) {
            int maxScroll = Math.max(0, ddFilteredStats.size() - 7);
            dropdownScroll = Math.clamp(dropdownScroll - (int) Math.signum(scrollY), 0, maxScroll);
            return true;
        }
        return true;
    }

    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            if (openStatDropdownRow >= 0) {
                openStatDropdownRow = -1;
                rebuildControls();
                return true;
            }
            onClose.run();
            return true;
        }
        EditBox focused = getFocusedBox();
        if (focused != null) {
            return focused.keyPressed(event);
        }
        return true;
    }

    public boolean charTyped(CharacterEvent event) {
        EditBox focused = getFocusedBox();
        if (focused != null) {
            return focused.charTyped(event);
        }
        return false;
    }

    private EditBox getFocusedBox() {
        for (EditBox box : allBoxes) {
            if (box.isFocused()) {
                return box;
            }
        }
        return null;
    }

    private static void drawCard(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, COL_CARD_BG);
        g.outline(x, y, w, h, COL_CARD_BORDER);
    }

    private static String sanitizeSignedInt(String val) {
        if (val == null || val.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < val.length(); i++) {
            char c = val.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if ((c == '-' || c == '+') && sb.isEmpty()) {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
