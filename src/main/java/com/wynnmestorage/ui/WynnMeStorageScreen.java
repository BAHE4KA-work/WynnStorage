package com.wynnmestorage.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.config.ConfigDraft;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.market.WynnCurrency;
import com.wynnmestorage.market.WynnTradeCache;
import com.wynnmestorage.model.AdvancedFilterState;
import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.model.BankItemEntry;
import com.wynnmestorage.model.ItemCategory;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.ItemFilterQuery;
import com.wynnmestorage.model.ItemMetadata;
import com.wynnmestorage.model.ItemStat;
import com.wynnmestorage.model.SlotRef;
import com.wynnmestorage.model.WynnRarity;
import com.wynnmestorage.session.BankSessionManager;
import com.wynnmestorage.transfer.CompactionPlanner;
import com.wynnmestorage.ui.WynnIconButton.IconKind;
import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Unified AE2/ME-style storage interface styled in Wynncraft's warm wood,
 * walnut, parchment, brass-gold, and emerald bank aesthetic.
 */
public final class WynnMeStorageScreen extends Screen implements MenuAccess<ChestMenu> {
    private static final String RULE_WARNING_FALLBACK = RiskWarningScreen.WARNING_TEXT_FALLBACK;
    private static final long WARNING_LOCK_MS = 3000L;

    // Wynncraft Bank Palette
    private static final int COL_BACKDROP = 0xB80E0A07;
    private static final int COL_OUTER_FRAME = 0xFF635041;
    private static final int COL_OUTER_HIGHLIGHT = 0xFF8B735E;
    private static final int COL_OUTER_SHADOW = 0xFF3E3026;
    private static final int COL_OUTER_BORDER = 0xFF201812;

    private static final int COL_WELL_BG = 0xFF2D231B;
    private static final int COL_WELL_DARK = 0xFF1A130E;
    private static final int COL_WELL_LIGHT = 0xFF544336;
    private static final int COL_DOCK_BG = 0xFF47382D;
    private static final int COL_INV_BG = 0xFF4B3B2E;
    private static final int COL_CARD_BG = 0xFF2A2019;

    private static final int COL_SLOT_BG = 0xFF3B2E24;
    private static final int COL_SLOT_INNER = 0xFF2A2018;
    private static final int COL_SLOT_BORDER = 0xFF524134;
    private static final int COL_SLOT_HOVER = 0x3DFFE9BA;

    private static final int COL_CHIP_BG = 0xFF564436;
    private static final int COL_CHIP_HOVER = 0xFF6A5544;
    private static final int COL_CHIP_ACTIVE = 0xFF7D5628;
    private static final int COL_CHIP_DANGER = 0xFF6E2D28;
    private static final int COL_CHIP_HI = 0xFF7B6450;
    private static final int COL_CHIP_SH = 0xFF372B22;

    private static final int COL_GOLD = 0xFFF0B443;
    private static final int COL_GOLD_SOFT = 0x40E8A438;
    private static final int COL_PIN_GOLD = 0xFFFFD43B;
    private static final int COL_EMERALD = 0xFF55C965;
    private static final int COL_TEXT = 0xFFF7EBD5;
    private static final int COL_MUTED = 0xFFC5B197;
    private static final int COL_ERROR = 0xFFFF6B5B;
    private static final int COL_OK = 0xFF7AE582;

    private static final int TILE_SIZE = 20;
    private static final int LIST_ROW_H = 20;
    private static final int INV_SLOT_SIZE = 18;
    private static final int SCROLLBAR_W = 6;

    private static final ItemStack ICON_ACCOUNT_BANK = new ItemStack(Items.ENDER_CHEST);
    private static final ItemStack ICON_CHAR_BANK = new ItemStack(Items.CHEST);

    // Filter & category icons
    private static final ItemStack ICON_CAT_ALL = new ItemStack(Items.CHEST);
    private static final ItemStack ICON_CAT_WEAPON = new ItemStack(Items.IRON_SWORD);
    private static final ItemStack ICON_CAT_ARMOR = new ItemStack(Items.IRON_CHESTPLATE);
    private static final ItemStack ICON_CAT_INGREDIENT = new ItemStack(Items.SLIME_BALL);
    private static final ItemStack ICON_CAT_MATERIAL = new ItemStack(Items.IRON_INGOT);
    private static final ItemStack ICON_CAT_CONSUMABLE = new ItemStack(Items.POTION);
    private static final ItemStack ICON_CAT_POWDER = new ItemStack(Items.GLOWSTONE_DUST);
    private static final ItemStack ICON_CAT_EMERALD = new ItemStack(Items.EMERALD);
    private static final ItemStack ICON_CAT_MISC = new ItemStack(Items.BOOK);
    private static final ItemStack ICON_FILTER_PAGE = new ItemStack(Items.PAPER);

    private final ChestMenu menu;
    private final Inventory playerInventory;
    private final StorageType initialStorageType;

    // Layout rects
    private int panelX, panelY, panelW, panelH;
    private int catBarY, filterBarY;
    private int gridX, gridY, gridW, gridH;
    private int invPanelX, invPanelY, invPanelW, invPanelH;
    private int invSlotsX, invMainY, invHotbarY;
    private int dockX, dockY, dockW, dockH;

    // Standard MC widgets + Icon buttons
    private EditBox searchBox;
    private EditBox amountBox;
    private WynnIconButton bankSwitchBtn;
    private WynnIconButton clearSearchBtn;
    private WynnIconButton viewModeBtn;
    private WynnIconButton syncStopBtn;
    private WynnIconButton compactBtn;
    private WynnIconButton quickStashBtn;
    private WynnIconButton buildsBtn;
    private WynnIconButton vanillaBtn;
    private WynnIconButton settingsBtn;

    private WynnIconButton btnTakeX;
    private WynnIconButton btnTakeAll;
    private WynnIconButton btnDepositX;
    private WynnIconButton btnDepositAll;

    // Filter / view state (extended filters persist across manual guide trips & bank reopenings in session)
    private static final AdvancedFilterState PERSISTENT_ADV_FILTER = new AdvancedFilterState();
    private String searchText = "";
    private ItemCategory selectedCategory = ItemCategory.ALL;
    private WynnRarity selectedRarity = null;
    private Integer selectedPage = null;
    private int minStarFilter = 0;

    // Advanced filters modal
    private boolean showAdvancedFilters = false;
    private AdvancedFiltersOverlay advancedFiltersOverlay;
    private List<String> cachedBankStatNames = List.of();

    // Settings (fallback when Mod Menu + Cloth Config are absent) & close-time 3-second warning modal
    private boolean showSettingsOverlay = false;
    private ConfigDraft settingsDraft = null;
    private boolean showRiskWarningModal = false;
    private long riskWarningOpenedAtMs = 0L;
    private Runnable pendingRiskyConfirm = null;
    private Runnable pendingRiskyCancel = null;

    // Cached filtered entries
    private long lastBuiltRevision = -1;
    private boolean filterDirty = true;
    private List<BankItemEntry> filteredEntries = List.of();
    private int totalUnfilteredEntries = 0;
    private int cachedFreeableSlots = 0;

    // Scroll state
    private int scrollPixels = 0;
    private int maxScrollPixels = 0;
    private boolean draggingScrollbar = false;

    // Selection state
    private ItemStack selectedTemplate = ItemStack.EMPTY;
    private int selectedPreferredPlayerSlot = -1;
    private long lastItemClickTimeMs = 0L;
    private ItemStack lastClickedItem = ItemStack.EMPTY;

    private enum ChipIconKind {
        NONE,
        ITEM,
        RING,
        GEM,
        STAR,
        MERGE,
        SORT_DESC,
        SORT_ASC,
        FILTER
    }

    private record RectChip(
            int x,
            int y,
            int w,
            int h,
            String label,
            ChipIconKind iconKind,
            ItemStack itemIcon,
            int iconColor,
            String tooltip,
            boolean active,
            boolean danger,
            Runnable onLeft,
            Runnable onRight) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<RectChip> categoryChips = new ArrayList<>();
    private final List<RectChip> filterChips = new ArrayList<>();
    private final List<RectChip> quickAmountChips = new ArrayList<>();
    private final List<RectChip> settingsChips = new ArrayList<>();

    public WynnMeStorageScreen(ChestMenu menu, Inventory playerInventory, Component title, StorageType storageType) {
        super(title);
        this.menu = menu;
        this.playerInventory = playerInventory;
        this.initialStorageType = storageType;
    }

    @Override
    public ChestMenu getMenu() {
        return menu;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();

        panelW = Math.min(Math.max(440, this.width - 20), 568);
        if (panelW > this.width - 8) {
            panelW = this.width - 8;
        }
        panelH = Math.min(Math.max(250, this.height - 16), 344);
        if (panelH > this.height - 8) {
            panelH = this.height - 8;
        }
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int pad = 7;
        int topY = panelY + 6;
        int topH = 18;

        // Top toolbar with crisp icon buttons (hide gear button when Mod Menu + Cloth Config handle settings)
        boolean externalSettings = ModConfig.useExternalModMenuSettings();
        int bankBtnW = 72;
        int viewBtnW = 24;
        int syncBtnW = 54;
        int compactBtnW = 46;
        int stashBtnW = 22;
        int buildsBtnW = 22;
        int vanillaBtnW = 22;
        int gearBtnW = externalSettings ? 0 : 20;
        int clearBtnW = 16;
        int rightGroupW = clearBtnW + 2 + viewBtnW + 2 + syncBtnW + 2 + compactBtnW + 2 + stashBtnW + 2 + buildsBtnW
                + 2 + vanillaBtnW + (externalSettings ? 0 : 2 + gearBtnW);
        int searchW = Math.max(76, panelW - pad * 2 - bankBtnW - 4 - rightGroupW - 2);

        int cx = panelX + pad;
        StorageType curType = currentStorageType();
        bankSwitchBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                bankBtnW,
                topH,
                Loc.comp(curType == StorageType.ACCOUNT_BANK
                        ? "wynnmestorage.bank.short.account"
                        : "wynnmestorage.bank.short.character"),
                IconKind.ITEM,
                curType == StorageType.ACCOUNT_BANK ? ICON_ACCOUNT_BANK : ICON_CHAR_BANK,
                b -> BankSessionManager.get().requestToggleBankType(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.switch_bank"))));
        cx += bankBtnW + 4;

        String prevSearch = searchBox != null ? searchBox.getValue() : searchText;
        searchBox = addRenderableWidget(new EditBox(
                this.font, cx, topY, searchW, topH, Loc.comp("wynnmestorage.ui.search.title")));
        searchBox.setMaxLength(100);
        searchBox.setHint(Loc.comp("wynnmestorage.ui.search.hint").withStyle(ChatFormatting.GRAY));
        searchBox.setValue(prevSearch);
        searchBox.setResponder(val -> {
            this.searchText = val;
            this.filterDirty = true;
            this.scrollPixels = 0;
        });
        cx += searchW + 2;

        clearSearchBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                clearBtnW,
                topH,
                Component.empty(),
                IconKind.CLEAR,
                ItemStack.EMPTY,
                b -> {
                    searchBox.setValue("");
                    this.searchText = "";
                    this.filterDirty = true;
                },
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.clear_search"))));
        cx += clearBtnW + 2;

        boolean isList = ModConfig.get().listViewMode;
        viewModeBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                viewBtnW,
                topH,
                Component.empty(),
                isList ? IconKind.LIST : IconKind.GRID,
                ItemStack.EMPTY,
                b -> {
                    ModConfig cfg = ModConfig.get();
                    cfg.listViewMode = !cfg.listViewMode;
                    cfg.save();
                    viewModeBtn.setIcon(cfg.listViewMode ? IconKind.LIST : IconKind.GRID);
                    viewModeBtn.setTooltip(Tooltip.create(Loc.comp(
                            cfg.listViewMode
                                    ? "wynnmestorage.ui.tooltip.view_list"
                                    : "wynnmestorage.ui.tooltip.view_tiles")));
                    scrollPixels = 0;
                },
                Tooltip.create(Loc.comp(
                        isList ? "wynnmestorage.ui.tooltip.view_list" : "wynnmestorage.ui.tooltip.view_tiles"))));
        cx += viewBtnW + 2;

        syncStopBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                syncBtnW,
                topH,
                Loc.comp(ModConfig.get().manualGuidedMode
                        ? "wynnmestorage.ui.button.guide"
                        : "wynnmestorage.ui.button.sync"),
                IconKind.SYNC,
                ItemStack.EMPTY,
                b -> {
                    BankSessionManager mgr = BankSessionManager.get();
                    if (mgr.isBusy()) {
                        mgr.cancelActiveOperation(
                                Loc.trOr("wynnmestorage.status.stopped_user", "Operation stopped by user"));
                    } else {
                        mgr.requestResync();
                    }
                },
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.sync"))));
        cx += syncBtnW + 2;

        compactBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                compactBtnW,
                topH,
                Loc.comp("wynnmestorage.ui.button.compact"),
                IconKind.COMPACT,
                ItemStack.EMPTY,
                b -> BankSessionManager.get().requestCompactBank(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.compact"))));
        cx += compactBtnW + 2;

        quickStashBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                stashBtnW,
                topH,
                Component.empty(),
                IconKind.QUICK_STASH,
                ItemStack.EMPTY,
                b -> BankSessionManager.get().requestQuickStash(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.quick_stash"))));
        cx += stashBtnW + 2;

        buildsBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                buildsBtnW,
                topH,
                Component.empty(),
                IconKind.BUILDS,
                ItemStack.EMPTY,
                b -> BankSessionManager.get().openBuildsFromBank(null),
                Tooltip.create(Loc.comp("wynnmestorage.builds.tip.open_from_bank"))));
        cx += buildsBtnW + 2;

        vanillaBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                vanillaBtnW,
                topH,
                Component.empty(),
                IconKind.VANILLA,
                ItemStack.EMPTY,
                b -> BankSessionManager.get().switchToVanillaScreen(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.vanilla"))));
        cx += vanillaBtnW + 2;

        if (!externalSettings) {
            settingsBtn = addRenderableWidget(new WynnIconButton(
                    cx,
                    topY,
                    gearBtnW,
                    topH,
                    Component.empty(),
                    IconKind.GEAR,
                    ItemStack.EMPTY,
                    b -> {
                        if (showSettingsOverlay) {
                            attemptCloseSettingsOverlay();
                        } else {
                            showRiskWarningModal = false;
                            pendingRiskyConfirm = null;
                            pendingRiskyCancel = null;
                            settingsDraft = ConfigDraft.from(ModConfig.get());
                            showSettingsOverlay = true;
                            rebuildSettingsChips();
                        }
                    },
                    Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.settings"))));
        } else {
            settingsBtn = null;
        }

        // Filter strip coordinates
        catBarY = panelY + 27;
        filterBarY = panelY + 44;

        // Body geometry
        int bodyY = panelY + 63;
        int bodyH = panelH - 70;

        dockW = Math.min(146, Math.max(124, panelW / 3 - 20));
        int leftW = panelW - pad * 2 - dockW - 6;

        invPanelH = 88;
        invPanelX = panelX + pad;
        invPanelW = leftW;
        invPanelY = bodyY + bodyH - invPanelH;

        int invGridW = 9 * INV_SLOT_SIZE;
        invSlotsX = invPanelX + (invPanelW - invGridW) / 2;
        invMainY = invPanelY + 12;
        invHotbarY = invMainY + 3 * INV_SLOT_SIZE + 3;

        gridX = panelX + pad;
        gridY = bodyY;
        gridW = leftW;
        gridH = Math.max(60, bodyH - invPanelH - 4);

        dockX = gridX + gridW + 6;
        dockY = bodyY;
        dockH = bodyH;

        // Right Action Dock widgets
        int dx = dockX + 5;
        int dw = dockW - 10;
        int amountY = dockY + 51;
        int labelW = 14;

        String prevAmount = amountBox != null ? amountBox.getValue() : "1";
        amountBox = addRenderableWidget(new EditBox(
                this.font, dx + labelW, amountY, dw - labelW, 14, Loc.comp("wynnmestorage.ui.amount.title")));
        amountBox.setMaxLength(6);
        amountBox.setValue(prevAmount);
        amountBox.setResponder(val -> {
            String digits = val.replaceAll("[^0-9]", "");
            if (!digits.equals(val)) {
                amountBox.setValue(digits);
            }
        });

        int chipsY = amountY + 16;
        int actionBtnStartY = chipsY + 28;
        int btnH = dockH >= 210 ? 17 : 14;
        int btnGap = 2;

        btnTakeX = addRenderableWidget(new WynnIconButton(
                dx,
                actionBtnStartY,
                dw,
                btnH,
                Loc.comp("wynnmestorage.ui.button.take_x", "X"),
                IconKind.TAKE_X,
                ItemStack.EMPTY,
                b -> executeTakeX(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.take_x"))));

        btnTakeAll = addRenderableWidget(new WynnIconButton(
                dx,
                actionBtnStartY + (btnH + btnGap),
                dw,
                btnH,
                Loc.comp("wynnmestorage.ui.button.take_all"),
                IconKind.TAKE_ALL,
                ItemStack.EMPTY,
                b -> executeTakeAll(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.take_all"))));

        btnDepositX = addRenderableWidget(new WynnIconButton(
                dx,
                actionBtnStartY + (btnH + btnGap) * 2,
                dw,
                btnH,
                Loc.comp("wynnmestorage.ui.button.deposit_x", "X"),
                IconKind.DEPOSIT_X,
                ItemStack.EMPTY,
                b -> executeDepositX(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.deposit_x"))));

        btnDepositAll = addRenderableWidget(new WynnIconButton(
                dx,
                actionBtnStartY + (btnH + btnGap) * 3,
                dw,
                btnH,
                Loc.comp("wynnmestorage.ui.button.deposit_all"),
                IconKind.DEPOSIT_ALL,
                ItemStack.EMPTY,
                b -> executeDepositAll(),
                Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.deposit_all"))));

        rebuildCategoryChips();
        rebuildFilterChips();
        rebuildQuickAmountChips(dx, chipsY, dw);
        rebuildSettingsChips();

        WynnTradeCache.get().ensureLoaded(false);
        advancedFiltersOverlay = new AdvancedFiltersOverlay(
                this.font,
                PERSISTENT_ADV_FILTER,
                () -> {
                    this.filterDirty = true;
                    this.scrollPixels = 0;
                    rebuildFilterChips();
                },
                () -> {
                    WynnTradeCache.get().ensureLoaded(true);
                    this.lastBuiltRevision = -1;
                    this.filterDirty = true;
                    rebuildFilterChips();
                },
                () -> {
                    this.showAdvancedFilters = false;
                    rebuildFilterChips();
                });
        advancedFiltersOverlay.layout(panelX, panelY, panelW, panelH);
        advancedFiltersOverlay.setAvailableBankStats(cachedBankStatNames);

        this.filterDirty = true;
    }

    private StorageType currentStorageType() {
        StorageType st = BankSessionManager.get().storageType();
        return st != null ? st : initialStorageType;
    }

    private static String shortCategoryLabel(ItemCategory cat) {
        return cat.shortLabel();
    }

    private static ItemStack categoryItemIcon(ItemCategory cat) {
        return switch (cat) {
            case ALL -> ICON_CAT_ALL;
            case WEAPON -> ICON_CAT_WEAPON;
            case ARMOR -> ICON_CAT_ARMOR;
            case ACCESSORY -> ItemStack.EMPTY;
            case INGREDIENT -> ICON_CAT_INGREDIENT;
            case MATERIAL -> ICON_CAT_MATERIAL;
            case CONSUMABLE -> ICON_CAT_CONSUMABLE;
            case POWDER -> ICON_CAT_POWDER;
            case EMERALD -> ICON_CAT_EMERALD;
            case MISC -> ICON_CAT_MISC;
        };
    }

    private static ChipIconKind categoryIconKind(ItemCategory cat) {
        return cat == ItemCategory.ACCESSORY ? ChipIconKind.RING : ChipIconKind.ITEM;
    }

    private void rebuildCategoryChips() {
        categoryChips.clear();
        int pad = 7;
        int availW = panelW - pad * 2;
        ItemCategory[] cats = ItemCategory.values();
        int gap = 2;
        int totalGaps = gap * (cats.length - 1);
        int iconSlotW = 11; // 9-10px icon + 1-2px gap

        // Decide whether full labels + icons fit, else short labels + icons
        int fullTotal = 0;
        for (ItemCategory cat : cats) {
            fullTotal += font.width(cat.label()) + iconSlotW + 4;
        }
        boolean useShortLabels = (fullTotal + totalGaps) > availW;

        String[] labels = new String[cats.length];
        int[] contentWidths = new int[cats.length];
        int totalContentW = 0;
        for (int i = 0; i < cats.length; i++) {
            labels[i] = useShortLabels ? shortCategoryLabel(cats[i]) : cats[i].label();
            contentWidths[i] = font.width(labels[i]) + iconSlotW + 3;
            totalContentW += contentWidths[i];
        }

        int spare = Math.max(0, availW - totalGaps - totalContentW);
        int extraPerChip = spare / cats.length;
        int remainder = spare % cats.length;

        int x = panelX + pad;
        for (int i = 0; i < cats.length; i++) {
            ItemCategory cat = cats[i];
            int w;
            if (totalContentW + totalGaps <= availW) {
                w = contentWidths[i] + extraPerChip + (i < remainder ? 1 : 0);
            } else {
                w = Math.max(18, (int) Math.floor((double) contentWidths[i] * (availW - totalGaps) / totalContentW));
            }
            if (i == cats.length - 1) {
                w = Math.max(18, panelX + panelW - pad - x);
            }
            categoryChips.add(new RectChip(
                    x,
                    catBarY,
                    w,
                    14,
                    labels[i],
                    categoryIconKind(cat),
                    categoryItemIcon(cat),
                    COL_GOLD,
                    Loc.trOr("wynnmestorage.filter.category.tooltip", "Category: %s (RMB to reset)", cat.label()),
                    selectedCategory == cat,
                    false,
                    () -> {
                        selectedCategory = cat;
                        filterDirty = true;
                        scrollPixels = 0;
                        rebuildCategoryChips();
                    },
                    () -> {
                        selectedCategory = ItemCategory.ALL;
                        filterDirty = true;
                        scrollPixels = 0;
                        rebuildCategoryChips();
                    }));
            x += w + gap;
        }
    }

    private void rebuildFilterChips() {
        filterChips.clear();
        int x = panelX + 7;
        int y = filterBarY;
        int h = 15;
        ModConfig cfg = ModConfig.get();
        String allTxt = Loc.trOr("wynnmestorage.common.all", "All");

        String rarityLabel = Loc.trOr(
                "wynnmestorage.filter.rarity",
                "Rarity: %s",
                selectedRarity == null ? allTxt : selectedRarity.label());
        int rarityW = Math.max(66, font.width(rarityLabel) + 18);
        int rarityColor = selectedRarity != null ? selectedRarity.textColor() : COL_GOLD;
        filterChips.add(new RectChip(
                x,
                y,
                rarityW,
                h,
                rarityLabel,
                ChipIconKind.GEM,
                ItemStack.EMPTY,
                rarityColor,
                Loc.trOr("wynnmestorage.filter.rarity.tooltip", "Filter by rarity (LMB to cycle, RMB to reset)"),
                selectedRarity != null,
                false,
                this::cycleRarity,
                () -> {
                    selectedRarity = null;
                    filterDirty = true;
                    scrollPixels = 0;
                    rebuildFilterChips();
                }));
        x += rarityW + 3;

        String starLabel = minStarFilter == 0 ? allTxt : minStarFilter + "+";
        int starW = Math.max(36, font.width(starLabel) + 18);
        int starCol = minStarFilter == 0 ? COL_GOLD : tierColor(minStarFilter);
        filterChips.add(new RectChip(
                x,
                y,
                starW,
                h,
                starLabel,
                ChipIconKind.STAR,
                ItemStack.EMPTY,
                starCol,
                Loc.trOr("wynnmestorage.filter.star.tooltip", "Filter by tier stars (LMB to cycle, RMB to reset)"),
                minStarFilter > 0,
                false,
                () -> {
                    minStarFilter = (minStarFilter + 1) % 4;
                    filterDirty = true;
                    scrollPixels = 0;
                    rebuildFilterChips();
                },
                () -> {
                    minStarFilter = 0;
                    filterDirty = true;
                    scrollPixels = 0;
                    rebuildFilterChips();
                }));
        x += starW + 3;

        String pageLabel = Loc.trOr(
                "wynnmestorage.filter.page",
                "Page: %s",
                selectedPage == null ? allTxt : String.valueOf(selectedPage));
        int pageW = Math.max(54, font.width(pageLabel) + 18);
        filterChips.add(new RectChip(
                x,
                y,
                pageW,
                h,
                pageLabel,
                ChipIconKind.ITEM,
                ICON_FILTER_PAGE,
                COL_GOLD,
                Loc.trOr("wynnmestorage.filter.page.tooltip", "Filter by bank page (LMB next, RMB all)"),
                selectedPage != null,
                false,
                this::cyclePageFilter,
                () -> {
                    selectedPage = null;
                    filterDirty = true;
                    scrollPixels = 0;
                    rebuildFilterChips();
                }));
        x += pageW + 3;

        String onOff = cfg.groupIdenticalItems
                ? Loc.trOr("wynnmestorage.common.on", "ON")
                : Loc.trOr("wynnmestorage.common.off", "OFF");
        String groupLabel = Loc.trOr("wynnmestorage.filter.group", "Merge: %s", onOff);
        int groupW = Math.max(66, font.width(groupLabel) + 18);
        filterChips.add(new RectChip(
                x,
                y,
                groupW,
                h,
                groupLabel,
                ChipIconKind.MERGE,
                ItemStack.EMPTY,
                cfg.groupIdenticalItems ? COL_EMERALD : COL_MUTED,
                Loc.trOr(
                        "wynnmestorage.filter.group.tooltip",
                        "Merge identical stacks across all pages into one cell"),
                cfg.groupIdenticalItems,
                false,
                () -> {
                    cfg.groupIdenticalItems = !cfg.groupIdenticalItems;
                    cfg.save();
                    filterDirty = true;
                    scrollPixels = 0;
                    rebuildFilterChips();
                },
                null));
        x += groupW + 3;

        String sortLabel = Loc.trOr("wynnmestorage.filter.sort", "Sort: %s", cfg.sortMode.label());
        int sortW = Math.max(68, font.width(sortLabel) + 18);
        String sortDir = cfg.sortDescending
                ? Loc.trOr("wynnmestorage.filter.sort.desc", "descending")
                : Loc.trOr("wynnmestorage.filter.sort.asc", "ascending");
        filterChips.add(new RectChip(
                x,
                y,
                sortW,
                h,
                sortLabel,
                cfg.sortDescending ? ChipIconKind.SORT_DESC : ChipIconKind.SORT_ASC,
                ItemStack.EMPTY,
                COL_GOLD,
                Loc.trOr("wynnmestorage.filter.sort.tooltip", "Sort: LMB to change mode, RMB to flip order (%s)", sortDir),
                true,
                false,
                () -> {
                    cfg.sortMode = cfg.sortMode.next();
                    cfg.save();
                    filterDirty = true;
                    rebuildFilterChips();
                },
                () -> {
                    cfg.sortDescending = !cfg.sortDescending;
                    cfg.save();
                    filterDirty = true;
                    rebuildFilterChips();
                }));
        x += sortW + 3;

        int advCount = PERSISTENT_ADV_FILTER.activeFilterCount();
        String advLabel = advCount > 0
                ? Loc.trOr("wynnmestorage.filter.advanced_count", "Filters (%s)", advCount)
                : Loc.trOr("wynnmestorage.filter.advanced", "Filters");
        int advW = Math.max(58, font.width(advLabel) + 18);
        int maxRight = panelX + panelW - 58;
        if (x + advW > maxRight) {
            advW = Math.max(46, maxRight - x);
        }
        filterChips.add(new RectChip(
                x,
                y,
                advW,
                h,
                advLabel,
                ChipIconKind.FILTER,
                ItemStack.EMPTY,
                advCount > 0 ? COL_EMERALD : COL_GOLD,
                Loc.trOr(
                        "wynnmestorage.filter.advanced.tooltip",
                        "Extended filters: stats, level, ingredient professions & WynnTrade market price (RMB to reset)"),
                advCount > 0 || showAdvancedFilters,
                false,
                () -> {
                    WynnTradeCache.get().ensureLoaded(false);
                    showSettingsOverlay = false;
                    showRiskWarningModal = false;
                    showAdvancedFilters = !showAdvancedFilters;
                    if (showAdvancedFilters && advancedFiltersOverlay != null) {
                        if (searchBox != null) searchBox.setFocused(false);
                        if (amountBox != null) amountBox.setFocused(false);
                        advancedFiltersOverlay.setAvailableBankStats(cachedBankStatNames);
                        advancedFiltersOverlay.layout(panelX, panelY, panelW, panelH);
                    }
                    rebuildFilterChips();
                },
                () -> {
                    if (!PERSISTENT_ADV_FILTER.isEmpty()) {
                        PERSISTENT_ADV_FILTER.reset();
                        filterDirty = true;
                        scrollPixels = 0;
                        if (advancedFiltersOverlay != null) {
                            advancedFiltersOverlay.rebuildControls();
                        }
                        rebuildFilterChips();
                    }
                }));
    }

    private void rebuildQuickAmountChips(int startX, int startY, int totalW) {
        quickAmountChips.clear();
        int gap = 2;
        int w4 = (totalW - gap * 3) / 4;
        int h = 12;

        quickAmountChips.add(new RectChip(startX, startY, w4, h, "1", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> setAmountValue(1), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap), startY, w4, h, "16", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> setAmountValue(16), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap) * 2, startY, w4, h, "64", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> setAmountValue(64), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap) * 3, startY, w4, h, Loc.trOr("wynnmestorage.ui.amount.max", "Max"), ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, this::setAmountToMax, null));

        int y2 = startY + h + 2;
        quickAmountChips.add(new RectChip(startX, y2, w4, h, "-16", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> adjustAmount(-16), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap), y2, w4, h, "-1", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> adjustAmount(-1), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap) * 2, y2, w4, h, "+1", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> adjustAmount(1), null));
        quickAmountChips.add(new RectChip(startX + (w4 + gap) * 3, y2, w4, h, "+16", ChipIconKind.NONE, ItemStack.EMPTY, 0, null, false, false, () -> adjustAmount(16), null));
    }

    private void attemptCloseSettingsOverlay() {
        showSettingsOverlay = false;
        if (settingsDraft == null) {
            return;
        }
        ModConfig cfg = ModConfig.get();
        ConfigDraft draft = settingsDraft;
        settingsDraft = null;

        if (draft.hasNewlyEnabledRestricted()) {
            this.pendingRiskyConfirm = () -> {
                draft.applyAllTo(cfg);
                cfg.save();
                filterDirty = true;
            };
            this.pendingRiskyCancel = () -> {
                draft.applySafeOnlyTo(cfg);
                cfg.save();
                filterDirty = true;
            };
            this.riskWarningOpenedAtMs = System.currentTimeMillis();
            this.showRiskWarningModal = true;
        } else {
            draft.applyAllTo(cfg);
            cfg.save();
            filterDirty = true;
        }
    }

    private void rebuildSettingsChips() {
        settingsChips.clear();
        if (settingsDraft == null) {
            settingsDraft = ConfigDraft.from(ModConfig.get());
        }
        ConfigDraft draft = settingsDraft;
        boolean autoActionsEnabled = draft.autoClicks || draft.autoScanOnOpen;
        int sw = 248;
        int sh = autoActionsEnabled ? 216 : 178;
        int sx = panelX + (panelW - sw) / 2;
        int sy = panelY + (panelH - sh) / 2;
        int innerX = sx + 10;
        int innerW = sw - 20;

        String onTxt = Loc.trOr("wynnmestorage.common.on", "ON");
        String offTxt = Loc.trOr("wynnmestorage.common.off", "OFF");
        String riskyTxt = Loc.trOr("wynnmestorage.config.state.risky", "ON [!]");
        String safeTxt = Loc.trOr("wynnmestorage.config.state.safe", "OFF (Safe)");

        int y = sy + 24;
        // --- Safe settings ---
        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.enabled_by_default.short", "ME on bank open: %s", draft.enabledByDefault ? onTxt : offTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                draft.enabledByDefault,
                false,
                () -> {
                    draft.enabledByDefault = !draft.enabledByDefault;
                    rebuildSettingsChips();
                },
                null));
        y += 19;

        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.cache_enabled.short", "Disk cache: %s", draft.cacheEnabled ? onTxt : offTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                draft.cacheEnabled,
                false,
                () -> {
                    draft.cacheEnabled = !draft.cacheEnabled;
                    rebuildSettingsChips();
                },
                null));
        y += 19;

        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.search_lore.short", "Search lore: %s", draft.searchLore ? onTxt : offTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                draft.searchLore,
                false,
                () -> {
                    draft.searchLore = !draft.searchLore;
                    rebuildSettingsChips();
                },
                null));
        y += 29;

        // --- Restricted settings (edited freely in draft; warning shown ONCE upon closing if newly enabled!) ---
        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.auto_clicks.short", "Auto-clicks vs guide: %s", autoActionsEnabled ? riskyTxt : safeTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                autoActionsEnabled,
                autoActionsEnabled,
                () -> {
                    if (autoActionsEnabled) {
                        draft.autoClicks = false;
                        draft.autoScanOnOpen = false;
                    } else {
                        draft.autoClicks = true;
                    }
                    rebuildSettingsChips();
                },
                null));
        y += 19;

        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.auto_cursor.short", "Guide auto-cursor: %s", draft.guidedAutoMoveCursor ? riskyTxt : safeTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                draft.guidedAutoMoveCursor,
                draft.guidedAutoMoveCursor,
                () -> {
                    draft.guidedAutoMoveCursor = !draft.guidedAutoMoveCursor;
                    rebuildSettingsChips();
                },
                null));
        y += 19;

        settingsChips.add(new RectChip(
                innerX,
                y,
                innerW,
                16,
                Loc.trOr("wynnmestorage.config.auto_scan.short", "Auto-scan on open: %s", draft.autoScanOnOpen ? riskyTxt : safeTxt),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                draft.autoScanOnOpen,
                draft.autoScanOnOpen,
                () -> {
                    draft.autoScanOnOpen = !draft.autoScanOnOpen;
                    if (draft.autoScanOnOpen) {
                        draft.autoClicks = true;
                    }
                    rebuildSettingsChips();
                },
                null));
        y += 19;

        if (autoActionsEnabled) {
            settingsChips.add(new RectChip(
                    innerX,
                    y,
                    innerW,
                    16,
                    Loc.trOr("wynnmestorage.config.scan_delay.short", "Scan delay: %s ms (LMB +20 / RMB -20)", draft.scanClickDelayMs),
                    ChipIconKind.NONE,
                    ItemStack.EMPTY,
                    0,
                    null,
                    false,
                    false,
                    () -> {
                        draft.scanClickDelayMs = Math.min(500, draft.scanClickDelayMs + 20);
                        rebuildSettingsChips();
                    },
                    () -> {
                        draft.scanClickDelayMs = Math.max(80, draft.scanClickDelayMs - 20);
                        rebuildSettingsChips();
                    }));
            y += 19;

            settingsChips.add(new RectChip(
                    innerX,
                    y,
                    innerW,
                    16,
                    Loc.trOr("wynnmestorage.config.action_delay.short", "Click delay: %s ms (LMB +10 / RMB -10)", draft.actionClickDelayMs),
                    ChipIconKind.NONE,
                    ItemStack.EMPTY,
                    0,
                    null,
                    false,
                    false,
                    () -> {
                        draft.actionClickDelayMs = Math.min(400, draft.actionClickDelayMs + 10);
                        rebuildSettingsChips();
                    },
                    () -> {
                        draft.actionClickDelayMs = Math.max(60, draft.actionClickDelayMs - 10);
                        rebuildSettingsChips();
                    }));
            y += 19;
        }

        settingsChips.add(new RectChip(
                innerX + innerW / 2 - 44,
                y + 4,
                88,
                16,
                Loc.trOr("wynnmestorage.config.save", "Save"),
                ChipIconKind.NONE,
                ItemStack.EMPTY,
                0,
                null,
                true,
                false,
                this::attemptCloseSettingsOverlay,
                null));
    }

    private void cycleRarity() {
        WynnRarity[] all = WynnRarity.values();
        if (selectedRarity == null) {
            selectedRarity = all[0];
        } else {
            int nextIdx = selectedRarity.ordinal() + 1;
            selectedRarity = nextIdx >= all.length ? null : all[nextIdx];
        }
        filterDirty = true;
        scrollPixels = 0;
        rebuildFilterChips();
    }

    private void cyclePageFilter() {
        List<Integer> pages = BankSessionManager.get().bankIndex().scannedPages();
        if (pages.isEmpty()) {
            selectedPage = null;
        } else if (selectedPage == null) {
            selectedPage = pages.getFirst();
        } else {
            int idx = pages.indexOf(selectedPage);
            if (idx == -1 || idx + 1 >= pages.size()) {
                selectedPage = null;
            } else {
                selectedPage = pages.get(idx + 1);
            }
        }
        filterDirty = true;
        scrollPixels = 0;
        rebuildFilterChips();
    }

    private int parsedAmount() {
        if (amountBox == null) {
            return 1;
        }
        String raw = amountBox.getValue().trim();
        if (raw.isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(raw));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void setAmountValue(int val) {
        if (amountBox != null) {
            amountBox.setValue(String.valueOf(Math.max(1, val)));
        }
    }

    private void adjustAmount(int delta) {
        int cur = parsedAmount();
        setAmountValue(Math.max(1, cur + delta));
    }

    private void setAmountToMax() {
        if (selectedTemplate.isEmpty()) {
            setAmountValue(64);
            return;
        }
        BankSessionManager mgr = BankSessionManager.get();
        int inBank = mgr.bankIndex().countMatchingInBank(selectedTemplate);
        int inInv = mgr.countMatchingInPlayerInventory(selectedTemplate);
        int best = Math.max(inBank, inInv);
        setAmountValue(best > 0 ? best : selectedTemplate.getMaxStackSize());
    }

    private void executeTakeX() {
        int x = parsedAmount();
        if (!selectedTemplate.isEmpty() && x > 0) {
            BankSessionManager.get().requestTake(selectedTemplate, x);
        }
    }

    private void executeTakeAll() {
        if (!selectedTemplate.isEmpty()) {
            BankSessionManager.get().requestTake(selectedTemplate, Integer.MAX_VALUE);
        }
    }

    private void executeDepositX() {
        int x = parsedAmount();
        if (!selectedTemplate.isEmpty() && x > 0) {
            BankSessionManager.get().requestDeposit(selectedTemplate, x, selectedPreferredPlayerSlot);
        }
    }

    private void executeDepositAll() {
        if (!selectedTemplate.isEmpty()) {
            BankSessionManager.get().requestDeposit(selectedTemplate, Integer.MAX_VALUE, selectedPreferredPlayerSlot);
        }
    }

    private void refreshEntriesIfNeeded() {
        BankIndex index = BankSessionManager.get().bankIndex();
        if (!filterDirty && lastBuiltRevision == index.revision()) {
            return;
        }
        boolean revChanged = lastBuiltRevision != index.revision();
        lastBuiltRevision = index.revision();
        filterDirty = false;

        ModConfig cfg = ModConfig.get();
        WynnTradeCache tradeCache = WynnTradeCache.get();
        tradeCache.ensureLoaded(false);

        List<BankItemEntry> all = index.buildEntries(cfg.groupIdenticalItems);
        totalUnfilteredEntries = all.size();
        if (revChanged) {
            cachedFreeableSlots = CompactionPlanner.totalFreeableSlots(index);
            Set<String> statSet = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (BankItemEntry e : all) {
                for (ItemStat st : e.metadata().stats()) {
                    if (!st.displayName().isEmpty()) {
                        statSet.add(st.displayName());
                    }
                }
            }
            cachedBankStatNames = List.copyOf(statSet);
            if (advancedFiltersOverlay != null) {
                advancedFiltersOverlay.setAvailableBankStats(cachedBankStatNames);
            }
        }

        ItemFilterQuery query = ItemFilterQuery.parse(searchText);
        List<BankItemEntry> matched = new ArrayList<>();
        for (BankItemEntry entry : all) {
            if (query.matches(
                    entry,
                    selectedCategory,
                    selectedRarity,
                    selectedPage,
                    minStarFilter,
                    cfg.searchLore,
                    PERSISTENT_ADV_FILTER,
                    tradeCache)) {
                matched.add(entry);
            }
        }
        // Pinned items ALWAYS sort to the front regardless of sort mode or direction (never bypassing filters!)
        matched.sort(ItemFilterQuery.comparator(
                cfg.sortMode,
                cfg.sortDescending,
                e -> cfg.isPinned(e.pinKey()),
                tradeCache,
                PERSISTENT_ADV_FILTER.priceScopeTotalStack));
        this.filteredEntries = matched;
        updateScrollBounds();
    }

    private int tileCols() {
        int innerW = gridW - SCROLLBAR_W - 6;
        return Math.max(1, innerW / TILE_SIZE);
    }

    private void updateScrollBounds() {
        int contentH;
        if (ModConfig.get().listViewMode) {
            contentH = filteredEntries.size() * LIST_ROW_H + 4;
        } else {
            int cols = tileCols();
            int rows = (filteredEntries.size() + cols - 1) / cols;
            contentH = rows * TILE_SIZE + 4;
        }
        int viewH = gridH - 4;
        maxScrollPixels = Math.max(0, contentH - viewH);
        scrollPixels = Math.clamp(scrollPixels, 0, maxScrollPixels);
    }

    @Override
    public void tick() {
        super.tick();
        BankSessionManager mgr = BankSessionManager.get();
        ModConfig cfg = ModConfig.get();

        if (bankSwitchBtn != null) {
            StorageType st = currentStorageType();
            bankSwitchBtn.setMessage(Loc.comp(
                    st == StorageType.ACCOUNT_BANK
                            ? "wynnmestorage.bank.short.account"
                            : "wynnmestorage.bank.short.character"));
            bankSwitchBtn.setItemIcon(st == StorageType.ACCOUNT_BANK ? ICON_ACCOUNT_BANK : ICON_CHAR_BANK);
            bankSwitchBtn.active = !mgr.isBusy();
        }
        if (syncStopBtn != null) {
            if (mgr.isBusy()) {
                syncStopBtn.setIcon(IconKind.STOP);
                syncStopBtn.setMessage(Loc.comp("wynnmestorage.ui.button.stop"));
                syncStopBtn.setTooltip(Tooltip.create(Loc.comp("wynnmestorage.ui.tooltip.stop")));
            } else {
                syncStopBtn.setIcon(IconKind.SYNC);
                syncStopBtn.setMessage(Loc.comp(
                        cfg.manualGuidedMode ? "wynnmestorage.ui.button.guide" : "wynnmestorage.ui.button.sync"));
                syncStopBtn.setTooltip(Tooltip.create(Loc.comp(
                        cfg.manualGuidedMode
                                ? "wynnmestorage.ui.tooltip.sync_guide"
                                : "wynnmestorage.ui.tooltip.sync_auto")));
            }
        }
        if (compactBtn != null) {
            compactBtn.active = !mgr.isBusy() && cachedFreeableSlots > 0;
            compactBtn.setMessage(cachedFreeableSlots > 0
                    ? Component.literal("+" + cachedFreeableSlots)
                    : Loc.comp("wynnmestorage.ui.button.compact"));
            String modeNote = cfg.manualGuidedMode
                    ? Loc.trOr(
                            "wynnmestorage.ui.tooltip.compact_note_guide",
                            "(Manual guide: highlights slots step by step)")
                    : Loc.trOr(
                            "wynnmestorage.ui.tooltip.compact_note_auto",
                            "(Cross-page merges need 1 empty inventory slot)");
            compactBtn.setTooltip(Tooltip.create(
                    cachedFreeableSlots > 0
                            ? Loc.comp("wynnmestorage.ui.tooltip.compact_freeable", cachedFreeableSlots, modeNote)
                            : Loc.comp("wynnmestorage.ui.tooltip.compact_already")));
        }
        if (quickStashBtn != null) {
            quickStashBtn.active = !mgr.isBusy();
        }

        int bankCount = selectedTemplate.isEmpty() ? 0 : mgr.bankIndex().countMatchingInBank(selectedTemplate);
        int invCount = selectedTemplate.isEmpty() ? 0 : mgr.countMatchingInPlayerInventory(selectedTemplate);
        int x = parsedAmount();
        boolean idle = !mgr.isBusy();

        if (btnTakeX != null) {
            btnTakeX.active = idle && bankCount > 0 && x > 0;
            btnTakeX.setMessage(Loc.comp(
                    "wynnmestorage.ui.button.take_x",
                    x > 0 ? String.valueOf(Math.min(x, Math.max(1, bankCount))) : "X"));
        }
        if (btnTakeAll != null) {
            btnTakeAll.active = idle && bankCount > 0;
            btnTakeAll.setMessage(bankCount > 0
                    ? Loc.comp("wynnmestorage.ui.button.take_all_count", BankItemEntry.formatCompactCount(bankCount))
                    : Loc.comp("wynnmestorage.ui.button.take_all"));
        }
        if (btnDepositX != null) {
            btnDepositX.active = idle && invCount > 0 && x > 0;
            btnDepositX.setMessage(Loc.comp(
                    "wynnmestorage.ui.button.deposit_x",
                    x > 0 ? String.valueOf(Math.min(x, Math.max(1, invCount))) : "X"));
        }
        if (btnDepositAll != null) {
            btnDepositAll.active = idle && invCount > 0;
            btnDepositAll.setMessage(invCount > 0
                    ? Loc.comp("wynnmestorage.ui.button.deposit_all_count", BankItemEntry.formatCompactCount(invCount))
                    : Loc.comp("wynnmestorage.ui.button.deposit_all"));
        }
    }

    private void drawBeveledWoodPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int hi, int sh) {
        g.fill(x, y, x + w, y + h, fill);
        g.outline(x, y, w, h, COL_OUTER_BORDER);
        if (w > 4 && h > 4) {
            g.horizontalLine(x + 1, x + w - 2, y + 1, hi);
            g.verticalLine(x + 1, y + 1, y + h - 2, hi);
            g.horizontalLine(x + 1, x + w - 2, y + h - 2, sh);
            g.verticalLine(x + w - 2, y + 1, y + h - 2, sh);
        }
    }

    private void drawRecessedWell(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill) {
        g.fill(x, y, x + w, y + h, fill);
        g.horizontalLine(x, x + w - 1, y, COL_WELL_DARK);
        g.verticalLine(x, y, y + h - 1, COL_WELL_DARK);
        g.horizontalLine(x, x + w - 1, y + h - 1, COL_WELL_LIGHT);
        g.verticalLine(x + w - 1, y, y + h - 1, COL_WELL_LIGHT);
    }

    /** Draws a crisp 5x5 golden pushpin mark in the top-right corner of pinned items. */
    private static void drawPinMark(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x + 1, y, x + 5, y + 2, COL_PIN_GOLD);
        g.fill(x + 2, y + 2, x + 4, y + 3, 0xFFE6A23C);
        g.fill(x + 2, y + 3, x + 3, y + 5, 0xFFF7EBD5);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        g.fill(0, 0, this.width, this.height, COL_BACKDROP);
        drawBeveledWoodPanel(g, panelX, panelY, panelW, panelH, COL_OUTER_FRAME, COL_OUTER_HIGHLIGHT, COL_OUTER_SHADOW);

        g.fill(panelX + 2, panelY + 2, panelX + panelW - 2, panelY + 26, 0xFF4B3B2E);
        g.horizontalLine(panelX + 2, panelX + panelW - 3, panelY + 25, 0xFF2B2018);

        drawRecessedWell(g, gridX, gridY, gridW, gridH, COL_WELL_BG);
        drawBeveledWoodPanel(g, invPanelX, invPanelY, invPanelW, invPanelH, COL_INV_BG, 0xFF6B5644, 0xFF33271E);
        drawBeveledWoodPanel(g, dockX, dockY, dockW, dockH, COL_DOCK_BG, 0xFF695342, 0xFF31251C);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        refreshEntriesIfNeeded();

        int mouseX = g.mouseX();
        int mouseY = g.mouseY();
        BankSessionManager mgr = BankSessionManager.get();

        String hoveredChipTip = renderChips(g, categoryChips, mouseX, mouseY);
        String filterTip = renderChips(g, filterChips, mouseX, mouseY);
        if (filterTip != null) {
            hoveredChipTip = filterTip;
        }

        String countText = filteredEntries.size() + "/" + totalUnfilteredEntries;
        int countW = font.width(countText);
        g.text(font, countText, panelX + panelW - 9 - countW, filterBarY + 4, COL_TEXT, true);

        BankItemEntry hoveredBankEntry = renderMeViewport(g, mouseX, mouseY);

        if (mgr.isBusy()) {
            renderBusyBanner(g, mgr);
        }

        ItemStack hoveredInvStack = renderPlayerInventory(g, mouseX, mouseY);
        renderActionDock(g, mgr, mouseX, mouseY);

        // Standard widgets + WynnIconButtons
        super.extractRenderState(g);

        // Modals (Advanced Filters, Settings & 3-second Risk Warning Modal) on upper strata
        if (showAdvancedFilters || showSettingsOverlay || showRiskWarningModal) {
            g.nextStratum();
            if (showAdvancedFilters && advancedFiltersOverlay != null) {
                advancedFiltersOverlay.render(g, panelX, panelY, panelW, panelH, mouseX, mouseY);
            } else if (showSettingsOverlay) {
                renderSettingsOverlay(g, mouseX, mouseY);
            }
            if (showRiskWarningModal) {
                g.nextStratum();
                renderRiskWarningModal(g, mouseX, mouseY);
            }
            return;
        }

        if (hoveredBankEntry != null) {
            renderBankItemTooltip(g, hoveredBankEntry, mouseX, mouseY);
        } else if (hoveredInvStack != null && !hoveredInvStack.isEmpty()) {
            renderInventoryItemTooltip(g, hoveredInvStack, mouseX, mouseY);
        } else if (hoveredChipTip != null) {
            g.setTooltipForNextFrame(this.font, Component.literal(hoveredChipTip), mouseX, mouseY);
        }
    }

    private String renderChips(GuiGraphicsExtractor g, List<RectChip> chips, int mouseX, int mouseY) {
        boolean modalOpen = showAdvancedFilters || showSettingsOverlay || showRiskWarningModal;
        String hoveredTip = null;
        for (RectChip chip : chips) {
            boolean hover = !modalOpen && chip.contains(mouseX, mouseY);
            if (hover && chip.tooltip != null) {
                hoveredTip = chip.tooltip;
            }
            int bg = chip.danger
                    ? COL_CHIP_DANGER
                    : (chip.active ? COL_CHIP_ACTIVE : (hover ? COL_CHIP_HOVER : COL_CHIP_BG));
            g.fill(chip.x, chip.y, chip.x + chip.w, chip.y + chip.h, bg);
            if (chip.danger) {
                g.outline(chip.x, chip.y, chip.w, chip.h, COL_ERROR);
            } else if (chip.active) {
                g.outline(chip.x, chip.y, chip.w, chip.h, COL_GOLD);
            } else {
                g.outline(chip.x, chip.y, chip.w, chip.h, COL_OUTER_BORDER);
                if (chip.w > 3 && chip.h > 3) {
                    g.horizontalLine(chip.x + 1, chip.x + chip.w - 2, chip.y + 1, hover ? 0xFF8C725B : COL_CHIP_HI);
                    g.horizontalLine(chip.x + 1, chip.x + chip.w - 2, chip.y + chip.h - 2, COL_CHIP_SH);
                }
            }

            boolean hasIcon = chip.iconKind != ChipIconKind.NONE
                    && (chip.iconKind != ChipIconKind.ITEM || !chip.itemIcon.isEmpty());
            int iconSize = chip.iconKind == ChipIconKind.ITEM ? 10 : 8;
            int iconGap = hasIcon ? 2 : 0;
            int availTextW = Math.max(0, chip.w - 4 - (hasIcon ? iconSize + iconGap : 0));
            String clipped = availTextW >= 6 ? font.plainSubstrByWidth(chip.label, availTextW) : "";
            int textW = clipped.isEmpty() ? 0 : font.width(clipped);
            int totalContentW = (hasIcon ? iconSize : 0) + (hasIcon && !clipped.isEmpty() ? iconGap : 0) + textW;

            int startX = chip.x + (chip.w - totalContentW) / 2;
            int centerY = chip.y + chip.h / 2;

            if (hasIcon) {
                drawChipIcon(g, chip, startX, centerY - iconSize / 2, iconSize);
                startX += iconSize + iconGap;
            }

            if (!clipped.isEmpty()) {
                int textColor = chip.danger ? 0xFFFFD6D1 : (chip.active ? 0xFFFFF4D6 : (hover ? 0xFFFFFFFF : COL_TEXT));
                g.text(font, clipped, startX, centerY - font.lineHeight / 2 + 1, textColor, true);
            }
        }
        return hoveredTip;
    }

    private static void drawChipIcon(GuiGraphicsExtractor g, RectChip chip, int x, int y, int size) {
        if (chip.iconKind == ChipIconKind.ITEM && !chip.itemIcon.isEmpty()) {
            float scale = size / 16.0f;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(scale, scale);
            g.item(chip.itemIcon, 0, 0);
            g.pose().popMatrix();
            return;
        }
        int col = chip.iconColor != 0 ? chip.iconColor : COL_GOLD;
        switch (chip.iconKind) {
            case RING -> {
                // Crisp golden ring with cyan jewel at top
                g.horizontalLine(x + 2, x + 5, y + 1, 0xFF55FFFF);
                g.fill(x + 3, y, x + 5, y + 2, 0xFF55FFFF);
                g.verticalLine(x + 1, y + 2, y + 5, 0xFFF2B84B);
                g.verticalLine(x + 6, y + 2, y + 5, 0xFFF2B84B);
                g.horizontalLine(x + 2, x + 5, y + 6, 0xFFF2B84B);
                g.horizontalLine(x + 2, x + 5, y + 7, 0xFFC48A2B);
            }
            case GEM -> {
                // Faceted rarity gem diamond
                g.horizontalLine(x + 3, x + 4, y, col);
                g.horizontalLine(x + 2, x + 5, y + 1, col);
                g.horizontalLine(x + 1, x + 6, y + 2, col);
                g.horizontalLine(x + 1, x + 6, y + 3, col);
                g.horizontalLine(x + 2, x + 5, y + 4, col);
                g.horizontalLine(x + 3, x + 4, y + 5, col);
                g.fill(x + 3, y + 6, x + 5, y + 7, col);
                g.fill(x + 2, y + 2, x + 4, y + 3, 0x88FFFFFF);
            }
            case STAR -> {
                // Crisp 8x8 4/5-point star
                g.verticalLine(x + 3, y, y + 7, col);
                g.verticalLine(x + 4, y + 1, y + 6, col);
                g.horizontalLine(x, x + 7, y + 3, col);
                g.horizontalLine(x + 1, x + 6, y + 4, col);
                g.fill(x + 2, y + 2, x + 6, y + 6, col);
                g.fill(x + 1, y + 6, x + 3, y + 7, col);
                g.fill(x + 5, y + 6, x + 7, y + 7, col);
            }
            case MERGE -> {
                // Two stacked squares (merged when active, slightly offset)
                g.outline(x, y, 5, 5, COL_GOLD);
                g.fill(x + 1, y + 1, x + 4, y + 4, 0x66F0B443);
                g.outline(x + 3, y + 3, 5, 5, col);
                g.fill(x + 4, y + 4, x + 7, y + 7, col);
            }
            case SORT_DESC -> {
                // 3 horizontal bars: long -> medium -> short
                g.fill(x, y + 1, x + 8, y + 2, col);
                g.fill(x, y + 3, x + 6, y + 4, COL_TEXT);
                g.fill(x, y + 5, x + 4, y + 6, COL_MUTED);
            }
            case SORT_ASC -> {
                // 3 horizontal bars: short -> medium -> long
                g.fill(x, y + 1, x + 4, y + 2, COL_MUTED);
                g.fill(x, y + 3, x + 6, y + 4, COL_TEXT);
                g.fill(x, y + 5, x + 8, y + 6, col);
            }
            case FILTER -> {
                // Crisp 8x8 funnel filter icon
                g.fill(x, y, x + 8, y + 2, col);
                g.fill(x + 1, y + 2, x + 7, y + 3, col);
                g.fill(x + 2, y + 3, x + 6, y + 4, COL_TEXT);
                g.fill(x + 3, y + 4, x + 5, y + 8, col);
            }
            default -> {}
        }
    }

    private BankItemEntry renderMeViewport(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int innerLeft = gridX + 2;
        int innerTop = gridY + 2;
        int innerRight = gridX + gridW - SCROLLBAR_W - 3;
        int innerBottom = gridY + gridH - 2;
        boolean modalOpen = showAdvancedFilters || showSettingsOverlay || showRiskWarningModal;
        boolean inViewport = !modalOpen
                && mouseX >= innerLeft
                && mouseX < innerRight
                && mouseY >= innerTop
                && mouseY < innerBottom;

        ModConfig cfg = ModConfig.get();
        BankItemEntry hovered = null;

        g.enableScissor(innerLeft, innerTop, innerRight, innerBottom);
        if (filteredEntries.isEmpty()) {
            String emptyMsg = BankSessionManager.get().state() == BankSessionManager.State.SCANNING
                    ? Loc.trOr("wynnmestorage.ui.empty.scanning", "Scanning storage pages...")
                    : (totalUnfilteredEntries == 0
                            ? Loc.trOr("wynnmestorage.ui.empty.nosync", "Storage is empty or not synced yet")
                            : Loc.trOr("wynnmestorage.ui.empty.filtered", "No items match the current filter"));
            int mw = font.width(emptyMsg);
            g.text(
                    font,
                    emptyMsg,
                    innerLeft + (innerRight - innerLeft - mw) / 2,
                    innerTop + (innerBottom - innerTop) / 2 - 4,
                    COL_MUTED,
                    true);
        } else if (cfg.listViewMode) {
            int rowW = innerRight - innerLeft;
            int firstIdx = Math.max(0, scrollPixels / LIST_ROW_H);
            int visibleRows = (innerBottom - innerTop) / LIST_ROW_H + 2;
            int lastIdx = Math.min(filteredEntries.size(), firstIdx + visibleRows);

            for (int i = firstIdx; i < lastIdx; i++) {
                BankItemEntry entry = filteredEntries.get(i);
                int ry = innerTop + i * LIST_ROW_H - scrollPixels;
                boolean selected = isSelected(entry.representative());
                boolean pinned = cfg.isPinned(entry.pinKey());
                boolean hover = inViewport && mouseY >= ry && mouseY < ry + LIST_ROW_H;
                if (hover) {
                    hovered = entry;
                }

                int rowBg = selected
                        ? COL_GOLD_SOFT
                        : (pinned ? 0xFF473724 : (i % 2 == 0 ? 0xFF362B22 : 0xFF3E3127));
                g.fill(innerLeft, ry, innerLeft + rowW, ry + LIST_ROW_H - 1, rowBg);
                if (hover) {
                    g.fill(innerLeft, ry, innerLeft + rowW, ry + LIST_ROW_H - 1, 0x26FFE8B6);
                }
                if (selected) {
                    g.outline(innerLeft, ry, rowW, LIST_ROW_H - 1, COL_GOLD);
                } else if (pinned) {
                    g.outline(innerLeft, ry, rowW, LIST_ROW_H - 1, 0x88F0B443);
                }

                ItemMetadata meta = entry.metadata();
                int accentBarColor = pinned
                        ? COL_PIN_GOLD
                        : (meta.category() == ItemCategory.INGREDIENT
                                ? 0xFF55C965
                                : (meta.category() == ItemCategory.MATERIAL ? 0xFF5BC0F8 : meta.rarity().textColor()));
                g.fill(innerLeft, ry, innerLeft + 2, ry + LIST_ROW_H - 1, accentBarColor);

                g.item(entry.representative(), innerLeft + 4, ry + 1);
                if (pinned) {
                    drawPinMark(g, innerLeft + 16, ry + 2);
                }

                String qtyStr = "×" + entry.totalCount();
                int qtyW = font.width(qtyStr);
                g.text(font, qtyStr, innerLeft + rowW - qtyW - 4, ry + 6, selected ? COL_GOLD : COL_TEXT, true);

                String pgStr = "P" + entry.pagesSummary();
                int pgW = font.width(pgStr);
                int pgX = innerLeft + rowW - qtyW - pgW - 10;
                if (pgX > innerLeft + 90) {
                    g.text(font, pgStr, pgX, ry + 6, COL_MUTED, false);
                }

                // Show BOTH stars & level if present (e.g. ingredients now show Lv.14 + ★★!)
                StringBuilder tagBuilder = new StringBuilder();
                if (meta.combatLevel() > 0) {
                    tagBuilder.append("Lv.").append(meta.combatLevel());
                }
                if (meta.ingredientTier() > 0) {
                    if (!tagBuilder.isEmpty()) tagBuilder.append(' ');
                    tagBuilder.append("★".repeat(meta.ingredientTier()));
                }
                String metaTag = tagBuilder.toString();
                int tagW = metaTag.isEmpty() ? 0 : font.width(metaTag) + 6;
                int nameRightLimit = (pgX > innerLeft + 90 ? pgX : innerLeft + rowW - qtyW - 6) - tagW - 4;
                if (!metaTag.isEmpty() && nameRightLimit > innerLeft + 75) {
                    int tagColor = meta.ingredientTier() > 0 ? tierColor(meta.ingredientTier()) : 0xFFE8C87A;
                    g.text(font, metaTag, nameRightLimit + 2, ry + 6, tagColor, true);
                }

                int maxNameW = Math.max(30, nameRightLimit - (innerLeft + 24));
                String displayName = font.plainSubstrByWidth(meta.plainName(), maxNameW);
                int nameCol = meta.category() == ItemCategory.INGREDIENT
                        ? 0xFF7BE87B
                        : (meta.category() == ItemCategory.MATERIAL ? 0xFF7AD2F8 : meta.rarity().textColor());
                g.text(font, displayName, innerLeft + 24, ry + 6, nameCol, true);
            }
        } else {
            // Tile / Grid mode
            int cols = tileCols();
            int firstRow = Math.max(0, scrollPixels / TILE_SIZE);
            int visibleRows = (innerBottom - innerTop) / TILE_SIZE + 2;
            int totalRows = (filteredEntries.size() + cols - 1) / cols;
            int lastRow = Math.min(totalRows, firstRow + visibleRows);

            for (int r = firstRow; r < lastRow; r++) {
                int ty = innerTop + r * TILE_SIZE - scrollPixels;
                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    if (idx >= filteredEntries.size()) {
                        break;
                    }
                    BankItemEntry entry = filteredEntries.get(idx);
                    int tx = innerLeft + c * TILE_SIZE;
                    ItemMetadata meta = entry.metadata();

                    boolean selected = isSelected(entry.representative());
                    boolean pinned = cfg.isPinned(entry.pinKey());
                    boolean hover = inViewport
                            && mouseX >= tx
                            && mouseX < tx + TILE_SIZE - 1
                            && mouseY >= ty
                            && mouseY < ty + TILE_SIZE - 1;
                    if (hover) {
                        hovered = entry;
                    }

                    g.fill(tx, ty, tx + TILE_SIZE - 1, ty + TILE_SIZE - 1, pinned ? 0xFF5A4523 : COL_SLOT_BG);
                    g.fill(tx + 1, ty + 1, tx + TILE_SIZE - 2, ty + TILE_SIZE - 2, COL_SLOT_INNER);

                    if (meta.rarity() != WynnRarity.NORMAL) {
                        g.fill(tx + 1, ty + 1, tx + TILE_SIZE - 2, ty + TILE_SIZE - 2, meta.rarity().slotGlowColor());
                    } else if (pinned) {
                        g.fill(tx + 1, ty + 1, tx + TILE_SIZE - 2, ty + TILE_SIZE - 2, 0x26FFD43B);
                    }

                    g.item(entry.representative(), tx + 2, ty + 2);
                    g.itemDecorations(font, entry.representative(), tx + 2, ty + 2, "");

                    if (entry.totalCount() > 1) {
                        drawCompactItemCount(
                                g,
                                BankItemEntry.formatCompactCount(entry.totalCount()),
                                tx + TILE_SIZE - 2,
                                ty + TILE_SIZE - 2);
                    }

                    // Tier pip in top-left for starred ingredients/materials
                    if (meta.ingredientTier() > 0) {
                        g.fill(tx + 2, ty + 2, tx + 5, ty + 5, tierColor(meta.ingredientTier()));
                    }

                    // Golden pushpin in top-right for pinned items
                    if (pinned) {
                        drawPinMark(g, tx + TILE_SIZE - 7, ty + 2);
                    }

                    if (hover) {
                        g.fill(tx + 1, ty + 1, tx + TILE_SIZE - 2, ty + TILE_SIZE - 2, COL_SLOT_HOVER);
                    }
                    if (selected) {
                        g.outline(tx, ty, TILE_SIZE - 1, TILE_SIZE - 1, COL_GOLD);
                    } else if (pinned) {
                        g.outline(tx, ty, TILE_SIZE - 1, TILE_SIZE - 1, 0x99FFD43B);
                    }
                }
            }
        }
        g.disableScissor();

        // Scrollbar
        int sbX = gridX + gridW - SCROLLBAR_W - 1;
        int sbY = gridY + 2;
        int sbH = gridH - 4;
        g.fill(sbX, sbY, sbX + SCROLLBAR_W, sbY + sbH, 0xFF1F1711);
        if (maxScrollPixels > 0) {
            int thumbH = Math.max(16, (int) ((double) sbH * sbH / (sbH + maxScrollPixels)));
            int thumbY = sbY + (int) ((double) (sbH - thumbH) * scrollPixels / maxScrollPixels);
            g.fill(sbX + 1, thumbY, sbX + SCROLLBAR_W - 1, thumbY + thumbH, draggingScrollbar ? COL_GOLD : 0xFF8C7258);
        }

        return hovered;
    }

    private static int tierColor(int tier) {
        return switch (tier) {
            case 3 -> 0xFF47E6E6;
            case 2 -> 0xFFE647E6;
            default -> 0xFFE6E647;
        };
    }

    private void drawCompactItemCount(GuiGraphicsExtractor g, String text, int rightX, int bottomY) {
        float scale = text.length() >= 4 ? 0.55f : 0.65f;
        int tw = font.width(text);
        g.pose().pushMatrix();
        g.pose().translate(rightX - tw * scale, bottomY - font.lineHeight * scale);
        g.pose().scale(scale, scale);
        g.text(font, text, 0, 0, 0xFFFFFFFF, true);
        g.pose().popMatrix();
    }

    private void renderBusyBanner(GuiGraphicsExtractor g, BankSessionManager mgr) {
        int bx = gridX + 2;
        int by = gridY + gridH - 16;
        int bw = gridW - SCROLLBAR_W - 4;
        g.fill(bx, by, bx + bw, by + 14, 0xEE2B2017);
        g.horizontalLine(bx, bx + bw - 1, by, COL_GOLD);
        String msg = font.plainSubstrByWidth(mgr.statusMessage(), bw - 8);
        g.text(font, msg, bx + 4, by + 3, 0xFFFFD875, true);
    }

    private ItemStack renderPlayerInventory(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.text(font, Loc.trOr("wynnmestorage.ui.inventory.title", "Inventory"), invPanelX + 5, invPanelY + 3, COL_TEXT, true);
        String hint = Loc.trOr("wynnmestorage.ui.inventory.hint", "LMB: select | Shift: deposit all | RMB: 1");
        int hw = font.width(hint);
        if (invPanelW - hw - 12 > 60) {
            g.text(font, hint, invPanelX + invPanelW - hw - 5, invPanelY + 3, COL_MUTED, false);
        }

        boolean modalOpen = showAdvancedFilters || showSettingsOverlay || showRiskWarningModal;
        ItemStack hovered = null;
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            int local = slot - StorageType.PLAYER_INV_START;
            int col = local % 9;
            int sx = invSlotsX + col * INV_SLOT_SIZE;
            int sy = local < 27 ? invMainY + (local / 9) * INV_SLOT_SIZE : invHotbarY;

            ItemStack stack = menu.getSlot(slot).getItem();
            boolean hover = !modalOpen
                    && mouseX >= sx
                    && mouseX < sx + INV_SLOT_SIZE - 1
                    && mouseY >= sy
                    && mouseY < sy + INV_SLOT_SIZE - 1;
            boolean matchesSelection = !stack.isEmpty() && isSelected(stack);

            g.fill(sx, sy, sx + INV_SLOT_SIZE - 1, sy + INV_SLOT_SIZE - 1, matchesSelection ? 0xFF5A4022 : COL_SLOT_INNER);
            if (!stack.isEmpty()) {
                g.item(stack, sx + 1, sy + 1);
                g.itemDecorations(font, stack, sx + 1, sy + 1);
            }
            if (matchesSelection) {
                g.outline(sx, sy, INV_SLOT_SIZE - 1, INV_SLOT_SIZE - 1, COL_GOLD);
            } else {
                g.outline(sx, sy, INV_SLOT_SIZE - 1, INV_SLOT_SIZE - 1, COL_SLOT_BORDER);
            }
            if (hover) {
                g.fill(sx + 1, sy + 1, sx + INV_SLOT_SIZE - 2, sy + INV_SLOT_SIZE - 2, COL_SLOT_HOVER);
                hovered = stack;
            }
        }
        return hovered;
    }

    private void renderActionDock(GuiGraphicsExtractor g, BankSessionManager mgr, int mouseX, int mouseY) {
        int dx = dockX + 5;
        int dw = dockW - 10;

        int cardY = dockY + 4;
        int cardH = 44;
        g.fill(dx, cardY, dx + dw, cardY + cardH, COL_CARD_BG);
        g.outline(dx, cardY, dw, cardH, selectedTemplate.isEmpty() ? COL_SLOT_BORDER : COL_GOLD);

        if (selectedTemplate.isEmpty()) {
            g.text(font, Loc.trOr("wynnmestorage.ui.dock.select_line1", "Select an item"), dx + 6, cardY + 11, COL_MUTED, false);
            g.text(font, Loc.trOr("wynnmestorage.ui.dock.select_line2", "in bank or inv."), dx + 6, cardY + 23, COL_MUTED, false);
        } else {
            ItemMetadata meta = ItemClassifier.classify(selectedTemplate);
            g.fill(dx + 3, cardY + 3, dx + 21, cardY + 21, COL_SLOT_INNER);
            if (meta.rarity() != WynnRarity.NORMAL) {
                g.fill(dx + 4, cardY + 4, dx + 20, cardY + 20, meta.rarity().slotGlowColor());
            }
            g.item(selectedTemplate, dx + 4, cardY + 4);

            String nameClip = font.plainSubstrByWidth(meta.plainName(), dw - 26);
            int nameCol = meta.category() == ItemCategory.INGREDIENT
                    ? 0xFF7BE87B
                    : (meta.category() == ItemCategory.MATERIAL ? 0xFF7AD2F8 : meta.rarity().textColor());
            g.text(font, nameClip, dx + 24, cardY + 3, nameCol, true);

            String subTag = meta.category().label()
                    + (meta.ingredientTier() > 0 ? " " + "★".repeat(meta.ingredientTier()) : "")
                    + (meta.combatLevel() > 0 ? " Lv." + meta.combatLevel() : "");
            g.text(font, font.plainSubstrByWidth(subTag, dw - 26), dx + 24, cardY + 13, COL_MUTED, false);

            int inBank = mgr.bankIndex().countMatchingInBank(selectedTemplate);
            int inInv = mgr.countMatchingInPlayerInventory(selectedTemplate);
            String bankStr = Loc.trOr("wynnmestorage.ui.dock.bank_count", "Bank:%s", BankItemEntry.formatCompactCount(inBank));
            String invStr = Loc.trOr("wynnmestorage.ui.dock.inv_count", "Inv:%s", BankItemEntry.formatCompactCount(inInv));
            g.text(font, bankStr, dx + 4, cardY + 24, inBank > 0 ? COL_EMERALD : COL_MUTED, false);
            int invW = font.width(invStr);
            g.text(font, invStr, dx + dw - invW - 4, cardY + 24, inInv > 0 ? COL_GOLD : COL_MUTED, false);

            List<SlotRef> locs = mgr.bankIndex().findMatchingLocations(selectedTemplate);
            OptionalLong unitPrice = WynnTradeCache.get().lookupUnitPrice(meta);
            if (!locs.isEmpty()) {
                BankItemEntry tmp = new BankItemEntry(selectedTemplate, meta, inBank, locs, true);
                String pricePart = unitPrice.isPresent() ? " • " + WynnCurrency.formatCompact(unitPrice.getAsLong()) : "";
                String pg = font.plainSubstrByWidth(
                        Loc.trOr("wynnmestorage.ui.dock.pages", "Pg: %s", tmp.pagesSummary()) + pricePart, dw - 8);
                g.text(font, pg, dx + 4, cardY + 34, unitPrice.isPresent() ? COL_GOLD : COL_MUTED, false);
            } else if (unitPrice.isPresent()) {
                String pr = font.plainSubstrByWidth(WynnCurrency.formatCompact(unitPrice.getAsLong()), dw - 8);
                g.text(font, pr, dx + 4, cardY + 34, COL_GOLD, false);
            }
        }

        g.text(font, "X:", dx + 2, dockY + 54, COL_TEXT, true);
        renderChips(g, quickAmountChips, mouseX, mouseY);

        int capBarY = dockY + dockH - 13;
        BankIndex index = mgr.bankIndex();
        int used = index.totalUsedSlots();
        int cap = Math.max(1, index.totalCapacitySlots());
        float fillRatio = Math.min(1.0f, (float) used / cap);

        g.fill(dx, capBarY, dx + dw, capBarY + 10, 0xFF1F1711);
        g.outline(dx, capBarY, dw, 10, COL_OUTER_BORDER);
        int fillW = (int) ((dw - 2) * fillRatio);
        int barCol = fillRatio > 0.9f ? COL_ERROR : (fillRatio > 0.75f ? 0xFFE39E32 : COL_EMERALD);
        if (fillW > 0) {
            g.fill(dx + 1, capBarY + 1, dx + 1 + fillW, capBarY + 9, barCol);
        }
        String capStr = Loc.trOr("wynnmestorage.ui.dock.capacity", "%s/%s (%s pg.)", used, cap, index.scannedPageCount());
        int cw = font.width(capStr);
        g.text(font, capStr, dx + (dw - cw) / 2, capBarY + 1, 0xFFFFFFFF, true);

        String status = mgr.statusMessage();
        if (status != null && !status.isEmpty()) {
            int maxLines = dockH >= 205 ? 2 : 1;
            List<String> lines = maxLines == 2 ? wrapTwoLines(status, dw) : List.of(font.plainSubstrByWidth(status, dw));
            int statusY = capBarY - lines.size() * 10 - 2;
            int color = mgr.isStatusError() ? COL_ERROR : COL_OK;
            for (int i = 0; i < lines.size(); i++) {
                g.text(font, lines.get(i), dx, statusY + i * 10, color, true);
            }
        }
    }

    private void renderSettingsOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xC4120C08);
        boolean autoActionsEnabled = settingsDraft != null
                ? (settingsDraft.autoClicks || settingsDraft.autoScanOnOpen)
                : !ModConfig.get().manualGuidedMode;
        int sw = 248;
        int sh = autoActionsEnabled ? 216 : 178;
        int sx = panelX + (panelW - sw) / 2;
        int sy = panelY + (panelH - sh) / 2;

        drawBeveledWoodPanel(g, sx, sy, sw, sh, 0xFF4F3E31, COL_OUTER_HIGHLIGHT, COL_OUTER_SHADOW);
        g.outline(sx, sy, sw, sh, COL_GOLD);
        String title = Loc.trOr("wynnmestorage.config.title", "Wynn ME Storage Settings");
        g.text(font, title, sx + (sw - font.width(title)) / 2, sy + 8, COL_GOLD, true);

        // Divider header above restricted settings
        int divY = sy + 82;
        g.horizontalLine(sx + 10, sx + sw - 11, divY - 2, 0xFF7D3A33);
        String warnSec = Loc.trOr("wynnmestorage.config.restricted.section", "⚠ Modes outside server rules:");
        g.text(font, warnSec, sx + 10, divY + 1, 0xFFFF9B8C, true);

        for (RectChip chip : settingsChips) {
            boolean hover = !showRiskWarningModal && chip.contains(mouseX, mouseY);
            int bg = chip.danger
                    ? (hover ? 0xFF873932 : COL_CHIP_DANGER)
                    : (chip.active ? COL_CHIP_ACTIVE : (hover ? COL_CHIP_HOVER : COL_CHIP_BG));
            g.fill(chip.x, chip.y, chip.x + chip.w, chip.y + chip.h, bg);
            int border = chip.danger ? COL_ERROR : (chip.active ? COL_GOLD : COL_OUTER_BORDER);
            g.outline(chip.x, chip.y, chip.w, chip.h, border);
            String text = font.plainSubstrByWidth(chip.label, chip.w - 6);
            int textCol = chip.danger ? 0xFFFFD8D2 : COL_TEXT;
            g.text(font, text, chip.x + (chip.w - font.width(text)) / 2, chip.y + 4, textCol, true);
        }
    }

    private int[] riskWarningBounds() {
        int mw = Math.min(panelW - 16, 296);
        String warnText = Loc.trOr("wynnmestorage.warning.body", RULE_WARNING_FALLBACK);
        int lines = wrapTextWords(warnText, mw - 22).size();
        int mh = Math.max(116, 27 + lines * 11 + 36);
        int mx = panelX + (panelW - mw) / 2;
        int my = panelY + (panelH - mh) / 2;
        return new int[] {mx, my, mw, mh};
    }

    private int[] riskCancelBtnBounds(int[] mb) {
        int btnW = (mb[2] - 28) / 2;
        return new int[] {mb[0] + 10, mb[1] + mb[3] - 26, btnW, 18};
    }

    private int[] riskConfirmBtnBounds(int[] mb) {
        int btnW = (mb[2] - 28) / 2;
        return new int[] {mb[0] + mb[2] - 10 - btnW, mb[1] + mb[3] - 26, btnW, 18};
    }

    private void renderRiskWarningModal(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xCC0D0706);

        int[] mb = riskWarningBounds();
        int mx = mb[0], my = mb[1], mw = mb[2], mh = mb[3];

        drawBeveledWoodPanel(g, mx, my, mw, mh, 0xFF3E221E, 0xFF7D443B, 0xFF261210);
        g.outline(mx, my, mw, mh, COL_ERROR);

        String header = Loc.trOr("wynnmestorage.warning.header", "⚠ WARNING");
        g.text(font, header, mx + (mw - font.width(header)) / 2, my + 9, COL_ERROR, true);
        g.horizontalLine(mx + 10, mx + mw - 11, my + 21, 0xFF7D3A33);

        // Word-wrapped exact warning text
        String warnText = Loc.trOr("wynnmestorage.warning.body", RULE_WARNING_FALLBACK);
        List<String> wrapped = wrapTextWords(warnText, mw - 22);
        int ty = my + 27;
        for (String line : wrapped) {
            g.text(font, line, mx + 11, ty, COL_TEXT, true);
            ty += 11;
        }

        // Cancel button (immediately active)
        int[] cancelR = riskCancelBtnBounds(mb);
        boolean hoverCancel = insideRect(mouseX, mouseY, cancelR);
        g.fill(cancelR[0], cancelR[1], cancelR[0] + cancelR[2], cancelR[1] + cancelR[3], hoverCancel ? 0xFF6A5544 : COL_CHIP_BG);
        g.outline(cancelR[0], cancelR[1], cancelR[2], cancelR[3], COL_GOLD);
        String cancelTxt = Loc.trOr("wynnmestorage.warning.cancel", "Cancel");
        g.text(font, cancelTxt, cancelR[0] + (cancelR[2] - font.width(cancelTxt)) / 2, cancelR[1] + 5, COL_TEXT, true);

        // Confirm button (locked for 3 full seconds with countdown + progress bar)
        long elapsed = System.currentTimeMillis() - riskWarningOpenedAtMs;
        long remainingMs = Math.max(0L, WARNING_LOCK_MS - elapsed);
        boolean unlocked = remainingMs == 0L;

        int[] confR = riskConfirmBtnBounds(mb);
        boolean hoverConf = unlocked && insideRect(mouseX, mouseY, confR);
        int confBg = !unlocked ? 0xFF2E2220 : (hoverConf ? 0xFF9C382F : 0xFF7A2B24);
        int confBorder = unlocked ? COL_ERROR : 0xFF5A4340;
        g.fill(confR[0], confR[1], confR[0] + confR[2], confR[1] + confR[3], confBg);
        g.outline(confR[0], confR[1], confR[2], confR[3], confBorder);

        // Countdown progress bar along bottom of confirm button
        if (!unlocked) {
            float prog = Math.clamp((float) elapsed / WARNING_LOCK_MS, 0.0f, 1.0f);
            int barW = (int) ((confR[2] - 2) * prog);
            if (barW > 0) {
                g.fill(confR[0] + 1, confR[1] + confR[3] - 3, confR[0] + 1 + barW, confR[1] + confR[3] - 1, COL_GOLD);
            }
        }

        String confTxt = unlocked
                ? Loc.trOr("wynnmestorage.warning.confirm", "Confirm")
                : Loc.trOr("wynnmestorage.warning.confirm_wait", "Confirm (%ss)", (remainingMs + 999L) / 1000L);
        int confTextCol = unlocked ? 0xFFFFFFFF : 0xFF9A8480;
        g.text(font, confTxt, confR[0] + (confR[2] - font.width(confTxt)) / 2, confR[1] + 5, confTextCol, true);
    }

    private void renderBankItemTooltip(GuiGraphicsExtractor g, BankItemEntry entry, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(this.minecraft, entry.representative()));
        lines.add(Component.literal("────────────────────").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Loc.comp("wynnmestorage.tooltip.in_bank")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(entry.totalCount())).withStyle(ChatFormatting.GREEN))
                .append(Loc.comp("wynnmestorage.tooltip.pages_paren", entry.pagesSummary())
                        .withStyle(ChatFormatting.DARK_GRAY)));
        int inInv = BankSessionManager.get().countMatchingInPlayerInventory(entry.representative());
        if (inInv > 0) {
            lines.add(Loc.comp("wynnmestorage.tooltip.in_inv")
                    .withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(String.valueOf(inInv)).withStyle(ChatFormatting.GOLD)));
        }
        String profs = entry.metadata().professionsSummary();
        if (!profs.isEmpty()) {
            lines.add(Loc.comp("wynnmestorage.tooltip.professions")
                    .withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(profs).withStyle(ChatFormatting.AQUA)));
        }
        OptionalLong unitPrice = WynnTradeCache.get().lookupUnitPrice(entry.metadata());
        if (unitPrice.isPresent()) {
            long up = unitPrice.getAsLong();
            String priceText = WynnCurrency.formatCompact(up);
            if (entry.totalCount() > 1) {
                long stackPrice = up * entry.totalCount();
                lines.add(Loc.comp("wynnmestorage.tooltip.market_price")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(priceText).withStyle(ChatFormatting.YELLOW))
                        .append(Loc.comp("wynnmestorage.tooltip.market_stack", WynnCurrency.formatCompact(stackPrice))
                                .withStyle(ChatFormatting.GOLD)));
            } else {
                lines.add(Loc.comp("wynnmestorage.tooltip.market_price")
                        .withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(priceText).withStyle(ChatFormatting.YELLOW)));
            }
        }
        boolean pinned = ModConfig.get().isPinned(entry.pinKey());
        lines.add(Loc.comp(pinned ? "wynnmestorage.tooltip.pinned" : "wynnmestorage.tooltip.pin_hint")
                .withStyle(pinned ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        lines.add(Loc.comp("wynnmestorage.tooltip.bank_actions")
                .withStyle(ChatFormatting.YELLOW));
        g.setTooltipForNextFrame(this.font, lines, entry.representative().getTooltipImage(), mouseX, mouseY);
    }

    private void renderInventoryItemTooltip(GuiGraphicsExtractor g, ItemStack stack, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(this.minecraft, stack));
        lines.add(Component.literal("────────────────────").withStyle(ChatFormatting.DARK_GRAY));
        int inBank = BankSessionManager.get().bankIndex().countMatchingInBank(stack);
        lines.add(Loc.comp("wynnmestorage.tooltip.in_bank")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(inBank)).withStyle(ChatFormatting.GREEN)));
        ItemMetadata invMeta = ItemClassifier.classify(stack);
        OptionalLong unitPrice = WynnTradeCache.get().lookupUnitPrice(invMeta);
        if (unitPrice.isPresent()) {
            long up = unitPrice.getAsLong();
            lines.add(Loc.comp("wynnmestorage.tooltip.market_price")
                    .withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(WynnCurrency.formatCompact(up)).withStyle(ChatFormatting.YELLOW)));
        }
        lines.add(Loc.comp("wynnmestorage.tooltip.inv_actions")
                .withStyle(ChatFormatting.GOLD));
        g.setTooltipForNextFrame(this.font, lines, stack.getTooltipImage(), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        double mx = event.x();
        double my = event.y();
        boolean left = event.isLeftMouse();
        boolean right = event.isRightMouse();
        boolean middle = event.isMiddleMouse();
        boolean shift = event.hasShiftDown();

        // 1. Risky setting 3-second warning modal takes highest priority
        if (showRiskWarningModal) {
            if (left) {
                int[] mb = riskWarningBounds();
                if (insideRect(mx, my, riskCancelBtnBounds(mb))) {
                    Runnable cancelAct = pendingRiskyCancel;
                    showRiskWarningModal = false;
                    pendingRiskyConfirm = null;
                    pendingRiskyCancel = null;
                    if (cancelAct != null) {
                        cancelAct.run();
                    }
                    return true;
                }
                if (insideRect(mx, my, riskConfirmBtnBounds(mb))) {
                    if (System.currentTimeMillis() - riskWarningOpenedAtMs >= WARNING_LOCK_MS) {
                        Runnable confirmAct = pendingRiskyConfirm;
                        showRiskWarningModal = false;
                        pendingRiskyConfirm = null;
                        pendingRiskyCancel = null;
                        if (confirmAct != null) {
                            confirmAct.run();
                        }
                    }
                    return true;
                }
            }
            return true;
        }

        // 2. Advanced Filters modal overlay
        if (showAdvancedFilters && advancedFiltersOverlay != null) {
            return advancedFiltersOverlay.mouseClicked(event, isDoubleClick);
        }

        // 3. Settings overlay (edits draft; closing checks once whether restricted options were added)
        if (showSettingsOverlay) {
            for (RectChip chip : settingsChips) {
                if (chip.contains(mx, my)) {
                    if (left && chip.onLeft != null) {
                        chip.onLeft.run();
                        return true;
                    }
                    if (right && chip.onRight != null) {
                        chip.onRight.run();
                        return true;
                    }
                }
            }
            attemptCloseSettingsOverlay();
            return true;
        }

        if (super.mouseClicked(event, isDoubleClick)) {
            return true;
        }

        if (searchBox != null && !searchBox.isMouseOver(mx, my)) {
            searchBox.setFocused(false);
        }
        if (amountBox != null && !amountBox.isMouseOver(mx, my)) {
            amountBox.setFocused(false);
        }

        if (handleChipClick(categoryChips, mx, my, left, right)) {
            return true;
        }
        if (handleChipClick(filterChips, mx, my, left, right)) {
            return true;
        }
        if (handleChipClick(quickAmountChips, mx, my, left, right)) {
            return true;
        }

        int sbX = gridX + gridW - SCROLLBAR_W - 2;
        if (left && maxScrollPixels > 0 && mx >= sbX && mx <= gridX + gridW && my >= gridY && my <= gridY + gridH) {
            draggingScrollbar = true;
            updateScrollFromMouseY(my);
            return true;
        }

        BankItemEntry clickedEntry = hitTestMeViewport(mx, my);
        if (clickedEntry != null) {
            // MMB (Middle Click) pins/unpins item to always stay on top under any sort
            if (middle) {
                ModConfig.get().togglePinned(clickedEntry.pinKey());
                this.filterDirty = true;
                return true;
            }
            selectItem(clickedEntry.representative(), -1);
            if (shift && left) {
                BankSessionManager.get().requestTake(clickedEntry.representative(), Integer.MAX_VALUE);
            } else if (right) {
                BankSessionManager.get().requestTake(clickedEntry.representative(), 1);
            } else if (left) {
                long now = System.currentTimeMillis();
                boolean doubleTap = isDoubleClick
                        || (now - lastItemClickTimeMs < 320L
                                && !lastClickedItem.isEmpty()
                                && ItemStack.isSameItemSameComponents(lastClickedItem, clickedEntry.representative()));
                lastItemClickTimeMs = now;
                lastClickedItem = clickedEntry.representative().copyWithCount(1);
                if (doubleTap) {
                    int stackAmt = Math.min(clickedEntry.totalCount(), clickedEntry.representative().getMaxStackSize());
                    BankSessionManager.get().requestTake(clickedEntry.representative(), stackAmt);
                }
            }
            return true;
        }

        int clickedInvSlot = hitTestPlayerInventory(mx, my);
        if (clickedInvSlot != -1) {
            ItemStack stack = menu.getSlot(clickedInvSlot).getItem();
            if (!stack.isEmpty()) {
                selectItem(stack, clickedInvSlot);
                if (shift && left) {
                    BankSessionManager.get().requestDeposit(stack, Integer.MAX_VALUE, clickedInvSlot);
                } else if (right) {
                    BankSessionManager.get().requestDeposit(stack, 1, clickedInvSlot);
                }
            }
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar) {
            updateScrollFromMouseY(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (showAdvancedFilters && advancedFiltersOverlay != null) {
            return advancedFiltersOverlay.mouseScrolled(mouseX, mouseY, scrollY);
        }
        if (showSettingsOverlay || showRiskWarningModal) {
            return true;
        }
        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            int step = ModConfig.get().listViewMode ? LIST_ROW_H * 2 : TILE_SIZE * 2;
            scrollPixels = Math.clamp(scrollPixels - (int) Math.round(scrollY * step), 0, maxScrollPixels);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            if (showRiskWarningModal) {
                Runnable cancelAct = pendingRiskyCancel;
                showRiskWarningModal = false;
                pendingRiskyConfirm = null;
                pendingRiskyCancel = null;
                if (cancelAct != null) {
                    cancelAct.run();
                }
                return true;
            }
            if (showAdvancedFilters && advancedFiltersOverlay != null) {
                return advancedFiltersOverlay.keyPressed(event);
            }
            if (showSettingsOverlay) {
                attemptCloseSettingsOverlay();
                return true;
            }
            if (searchBox != null && searchBox.isFocused()) {
                searchBox.setFocused(false);
                return true;
            }
            if (amountBox != null && amountBox.isFocused()) {
                amountBox.setFocused(false);
                return true;
            }
            onClose();
            return true;
        }

        if (showAdvancedFilters && advancedFiltersOverlay != null) {
            return advancedFiltersOverlay.keyPressed(event);
        }
        if (showRiskWarningModal || showSettingsOverlay) {
            return true;
        }

        if (event.hasControlDown() && event.key() == InputConstants.KEY_F && searchBox != null) {
            this.setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }

        boolean typingInBox = (searchBox != null && searchBox.isFocused()) || (amountBox != null && amountBox.isFocused());
        if (typingInBox) {
            return super.keyPressed(event);
        }

        if (event.key() == InputConstants.KEY_SLASH && searchBox != null) {
            this.setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }

        if (this.minecraft != null && this.minecraft.options.keyInventory.matches(event)) {
            onClose();
            return true;
        }

        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (!BankSessionManager.get().isSwitchingUiView()) {
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.closeContainer();
            }
            BankSessionManager.get().onScreenClosedByUser();
        }
        super.onClose();
    }

    private void selectItem(ItemStack stack, int preferredPlayerSlot) {
        this.selectedTemplate = stack.copyWithCount(1);
        this.selectedPreferredPlayerSlot = preferredPlayerSlot;
        if (amountBox != null && parsedAmount() <= 0) {
            amountBox.setValue("1");
        }
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (showAdvancedFilters && advancedFiltersOverlay != null) {
            return advancedFiltersOverlay.charTyped(event);
        }
        return super.charTyped(event);
    }

    private boolean isSelected(ItemStack stack) {
        return !selectedTemplate.isEmpty()
                && stack != null
                && !stack.isEmpty()
                && ItemStack.isSameItemSameComponents(selectedTemplate, stack);
    }

    private boolean handleChipClick(List<RectChip> chips, double mx, double my, boolean left, boolean right) {
        for (RectChip chip : chips) {
            if (chip.contains(mx, my)) {
                if (left && chip.onLeft != null) {
                    chip.onLeft.run();
                    return true;
                }
                if (right && chip.onRight != null) {
                    chip.onRight.run();
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean insideRect(double x, double y, int[] rect) {
        return x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[3];
    }

    private void updateScrollFromMouseY(double my) {
        int sbY = gridY + 2;
        int sbH = Math.max(1, gridH - 4);
        double ratio = Math.clamp((my - sbY) / sbH, 0.0, 1.0);
        scrollPixels = (int) Math.round(ratio * maxScrollPixels);
    }

    private BankItemEntry hitTestMeViewport(double mx, double my) {
        int innerLeft = gridX + 2;
        int innerTop = gridY + 2;
        int innerRight = gridX + gridW - SCROLLBAR_W - 3;
        int innerBottom = gridY + gridH - 2;
        if (mx < innerLeft || mx >= innerRight || my < innerTop || my >= innerBottom) {
            return null;
        }
        int relY = (int) (my - innerTop) + scrollPixels;
        if (ModConfig.get().listViewMode) {
            int idx = relY / LIST_ROW_H;
            return (idx >= 0 && idx < filteredEntries.size()) ? filteredEntries.get(idx) : null;
        } else {
            int col = (int) (mx - innerLeft) / TILE_SIZE;
            int cols = tileCols();
            if (col < 0 || col >= cols) {
                return null;
            }
            int row = relY / TILE_SIZE;
            int idx = row * cols + col;
            return (idx >= 0 && idx < filteredEntries.size()) ? filteredEntries.get(idx) : null;
        }
    }

    private int hitTestPlayerInventory(double mx, double my) {
        int end = Math.min(StorageType.PLAYER_INV_END, menu.slots.size());
        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            int local = slot - StorageType.PLAYER_INV_START;
            int col = local % 9;
            int sx = invSlotsX + col * INV_SLOT_SIZE;
            int sy = local < 27 ? invMainY + (local / 9) * INV_SLOT_SIZE : invHotbarY;
            if (mx >= sx && mx < sx + INV_SLOT_SIZE && my >= sy && my < sy + INV_SLOT_SIZE) {
                return slot;
            }
        }
        return -1;
    }

    private List<String> wrapTwoLines(String text, int maxWidth) {
        String first = font.plainSubstrByWidth(text, maxWidth);
        if (first.length() >= text.length()) {
            return List.of(first);
        }
        String rest = text.substring(first.length()).trim();
        String second = font.plainSubstrByWidth(rest, maxWidth);
        return List.of(first, second);
    }

    private List<String> wrapTextWords(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String word : words) {
            String cand = cur.isEmpty() ? word : cur + " " + word;
            if (font.width(cand) <= maxWidth) {
                cur.setLength(0);
                cur.append(cand);
            } else {
                if (!cur.isEmpty()) {
                    lines.add(cur.toString());
                }
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (!cur.isEmpty()) {
            lines.add(cur.toString());
        }
        return lines;
    }
}
