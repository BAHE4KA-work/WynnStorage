package com.wynnmestorage.ui;

import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.builds.BuildEquipController;
import com.wynnmestorage.builds.BuildGearMatcher;
import com.wynnmestorage.builds.BuildGearMatcher.BuildMatchReport;
import com.wynnmestorage.builds.BuildGearMatcher.ResolvedSlot;
import com.wynnmestorage.builds.BuildGearMatcher.Status;
import com.wynnmestorage.builds.BuildGearPiece;
import com.wynnmestorage.builds.BuildLoadout;
import com.wynnmestorage.builds.GearSlot;
import com.wynnmestorage.builds.WynntilsBuildSync;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.session.BankSessionManager;
import com.wynnmestorage.ui.WynnIconButton.IconKind;
import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

/**
 * Dedicated Wynncraft-themed Build Auto-Equip interface synchronized two-way with Wynntils LoadoutService.
 * Shows all Wynntils builds, live gear availability across equipped slots / inventory / open bank / cached banks,
 * allows editing/saving build gear straight back to Wynntils, pulling missing pieces from Bank,
 * and equipping builds in either safe Guided Mode or optional Auto Mode.
 */
public final class BuildEquipScreen extends Screen {
    // Wynncraft Bank Palette (matching WynnMeStorageScreen)
    private static final int COL_BACKDROP = 0xB80E0A07;
    private static final int COL_OUTER_FRAME = 0xFF635041;
    private static final int COL_OUTER_HIGHLIGHT = 0xFF8B735E;
    private static final int COL_OUTER_SHADOW = 0xFF3E3026;
    private static final int COL_OUTER_BORDER = 0xFF201812;

    private static final int COL_WELL_BG = 0xFF2D231B;
    private static final int COL_WELL_DARK = 0xFF1A130E;
    private static final int COL_WELL_LIGHT = 0xFF544336;
    private static final int COL_CARD_BG = 0xFF382C22;
    private static final int COL_CARD_SELECTED = 0xFF593F24;
    private static final int COL_CARD_HOVER = 0xFF47372A;

    private static final int COL_SLOT_BG = 0xFF3B2E24;
    private static final int COL_SLOT_INNER = 0xFF261D16;
    private static final int COL_SLOT_BORDER = 0xFF524134;

    private static final int COL_GOLD = 0xFFF0B443;
    private static final int COL_EMERALD = 0xFF55C965;
    private static final int COL_CYAN = 0xFF5BC0F8;
    private static final int COL_TEXT = 0xFFF7EBD5;
    private static final int COL_MUTED = 0xFFC5B197;
    private static final int COL_DIM = 0xFF8E7D6A;
    private static final int COL_ERROR = 0xFFFF6B5B;

    // Wynncraft elemental skill point colors: STR, DEX, INT, DEF, AGI
    private static final int[] SP_COLORS = {0xFF55E06A, 0xFFF2D64B, 0xFF5BC0F8, 0xFFFF6B5B, 0xFFF0F0F5};
    private static final String[] SP_LABELS = {"STR", "DEX", "INT", "DEF", "AGI"};

    private static final int LIST_ROW_H = 34;

    private final Screen parentScreen;
    private final boolean openedFromBank;
    private String selectedBuildName;

    // Layout geometry
    private int panelX, panelY, panelW, panelH;
    private int listX, listY, listW, listH;
    private int detailX, detailY, detailW, detailH;
    private int statusBarY;

    // Widgets
    private EditBox searchBox;
    private WynnIconButton backBtn;
    private WynnIconButton favFilterBtn;
    private WynnIconButton refreshBtn;
    private WynnIconButton newBuildBtn;
    private WynnIconButton openWynntilsBtn;

    private Button btnEquipOrStop;
    private Button btnBankPull;
    private Button btnStashOrUnequip;
    private Button btnWynntilsSp;
    private Button btnWynntilsFull;

    // Save-new-build inline modal state
    private boolean showSaveModal = false;
    private EditBox saveNameBox;
    private int saveModalX, saveModalY, saveModalW, saveModalH;

    // Build data & match reports
    private List<BuildLoadout> allBuilds = List.of();
    private List<BuildLoadout> filteredBuilds = List.of();
    private Map<StorageType, BankIndex> diskCachedBanks = Map.of();
    private BuildMatchReport selectedReport = null;
    private final List<BuildMatchReport> filteredReports = new ArrayList<>();
    private long lastLiveRefreshMs = 0L;

    // Filters & scroll
    private String searchText = "";
    private boolean favoritesOnly = false;
    private int listScrollPx = 0;
    private int listMaxScrollPx = 0;

    // Double-click delete confirmation
    private String pendingDeleteBuildName = null;
    private long pendingDeleteAtMs = 0L;

    // Interactive rects for right panel
    private record SlotCardRect(GearSlot slot, int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record MiniChip(int x, int y, int w, int h, String label, int accent, boolean active, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<SlotCardRect> slotCardRects = new ArrayList<>();
    private final List<MiniChip> hotbarChips = new ArrayList<>();
    private final List<MiniChip> headerActionChips = new ArrayList<>();

    public BuildEquipScreen(Screen parentScreen, String preselectedBuildName) {
        this(parentScreen, preselectedBuildName, false);
    }

    public BuildEquipScreen(Screen parentScreen, String preselectedBuildName, boolean openedFromBank) {
        super(Loc.comp("wynnmestorage.builds.title"));
        this.parentScreen = parentScreen;
        this.selectedBuildName = preselectedBuildName;
        this.openedFromBank = openedFromBank;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();

        panelW = Math.min(Math.max(460, this.width - 20), 584);
        if (panelW > this.width - 8) {
            panelW = this.width - 8;
        }
        panelH = Math.min(Math.max(264, this.height - 16), 352);
        if (panelH > this.height - 8) {
            panelH = this.height - 8;
        }
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int pad = 7;
        int topY = panelY + 6;
        int topH = 18;

        // Top toolbar
        int backW = openedFromBank ? 56 : 22;
        int favW = 20;
        int refW = 20;
        int newW = 74;
        int wynnW = 58;
        int rightW = favW + 2 + refW + 2 + newW + 2 + wynnW;
        int searchW = Math.max(80, panelW - pad * 2 - backW - 4 - rightW - 4);

        int cx = panelX + pad;
        backBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                backW,
                topH,
                openedFromBank ? Loc.comp("wynnmestorage.builds.btn.back_bank") : Component.empty(),
                openedFromBank ? IconKind.ITEM : IconKind.CLEAR,
                openedFromBank ? new ItemStack(Items.ENDER_CHEST) : ItemStack.EMPTY,
                b -> onClose(),
                Tooltip.create(Loc.comp(openedFromBank
                        ? "wynnmestorage.builds.tip.back_bank"
                        : "wynnmestorage.builds.tip.close"))));
        cx += backW + 4;

        String prevSearch = searchBox != null ? searchBox.getValue() : searchText;
        searchBox = addRenderableWidget(new EditBox(
                this.font, cx, topY, searchW, topH, Loc.comp("wynnmestorage.builds.search.title")));
        searchBox.setMaxLength(64);
        searchBox.setHint(Loc.comp("wynnmestorage.builds.search.hint").withStyle(ChatFormatting.GRAY));
        searchBox.setValue(prevSearch);
        searchBox.setResponder(val -> {
            this.searchText = val;
            this.listScrollPx = 0;
            rebuildFilteredList();
        });
        cx += searchW + 4;

        favFilterBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                favW,
                topH,
                Component.literal("★"),
                IconKind.NONE,
                ItemStack.EMPTY,
                b -> {
                    this.favoritesOnly = !this.favoritesOnly;
                    this.listScrollPx = 0;
                    rebuildFilteredList();
                },
                Tooltip.create(Loc.comp("wynnmestorage.builds.tip.fav_filter"))));
        cx += favW + 2;

        refreshBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                refW,
                topH,
                Component.empty(),
                IconKind.SYNC,
                ItemStack.EMPTY,
                b -> reloadAllData(true),
                Tooltip.create(Loc.comp("wynnmestorage.builds.tip.refresh"))));
        cx += refW + 2;

        newBuildBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                newW,
                topH,
                Loc.comp("wynnmestorage.builds.btn.save_new"),
                IconKind.BUILDS,
                ItemStack.EMPTY,
                b -> openSaveNewModal(),
                Tooltip.create(Loc.comp("wynnmestorage.builds.tip.save_new"))));
        cx += newW + 2;

        openWynntilsBtn = addRenderableWidget(new WynnIconButton(
                cx,
                topY,
                wynnW,
                topH,
                Component.literal("Wynntils"),
                IconKind.NONE,
                ItemStack.EMPTY,
                b -> {
                    if (!WynntilsBuildSync.get().openWynntilsLoadoutsScreen()) {
                        BuildEquipController.get()
                                .setStatus(
                                        Loc.trOr("wynnmestorage.builds.err.no_wynntils", "Wynntils is not loaded"),
                                        true);
                    }
                },
                Tooltip.create(Loc.comp("wynnmestorage.builds.tip.open_wynntils"))));
        openWynntilsBtn.active = WynntilsBuildSync.get().isWynntilsLive();

        // Two-column body geometry
        int bodyY = panelY + 29;
        statusBarY = panelY + panelH - 17;
        int bodyH = statusBarY - bodyY - 4;

        listW = Math.min(168, Math.max(134, panelW / 3 - 10));
        listX = panelX + pad;
        listY = bodyY;
        listH = bodyH;

        detailX = listX + listW + 6;
        detailY = bodyY;
        detailW = panelX + panelW - pad - detailX;
        detailH = bodyH;

        // Bottom action dock buttons inside right detail column
        int dockPad = 5;
        int btnH = 18;
        int row2Y = detailY + detailH - dockPad - btnH;
        int row1Y = row2Y - btnH - 3;
        int innerX = detailX + dockPad;
        int innerW = detailW - dockPad * 2;

        int r1BtnW = (innerW - 6) / 3;
        btnEquipOrStop = addRenderableWidget(Button.builder(
                        Loc.comp("wynnmestorage.builds.btn.equip"), b -> onPressEquipOrStop())
                .bounds(innerX, row1Y, r1BtnW, btnH)
                .build());
        btnBankPull = addRenderableWidget(Button.builder(
                        Loc.comp("wynnmestorage.builds.btn.bank_pull", 0), b -> onPressBankPull())
                .bounds(innerX + r1BtnW + 3, row1Y, r1BtnW, btnH)
                .build());
        btnStashOrUnequip = addRenderableWidget(Button.builder(
                        Loc.comp("wynnmestorage.builds.btn.unequip"), b -> onPressStashOrUnequip())
                .bounds(innerX + (r1BtnW + 3) * 2, row1Y, innerW - (r1BtnW + 3) * 2, btnH)
                .build());

        int r2BtnW = (innerW - 3) / 2;
        btnWynntilsSp = addRenderableWidget(Button.builder(
                        Loc.comp("wynnmestorage.builds.btn.wynntils_sp"), b -> onPressWynntilsSp())
                .bounds(innerX, row2Y, r2BtnW, btnH)
                .build());
        btnWynntilsFull = addRenderableWidget(Button.builder(
                        Loc.comp("wynnmestorage.builds.btn.wynntils_full"), b -> onPressWynntilsFull())
                .bounds(innerX + r2BtnW + 3, row2Y, innerW - r2BtnW - 3, btnH)
                .build());

        // Hidden EditBox for Save-New-Build modal
        saveModalW = 240;
        saveModalH = 88;
        saveModalX = (this.width - saveModalW) / 2;
        saveModalY = (this.height - saveModalH) / 2;
        saveNameBox = new EditBox(
                this.font,
                saveModalX + 12,
                saveModalY + 34,
                saveModalW - 24,
                18,
                Loc.comp("wynnmestorage.builds.modal.name_label"));
        saveNameBox.setMaxLength(36);
        saveNameBox.setHint(Loc.comp("wynnmestorage.builds.modal.name_hint").withStyle(ChatFormatting.GRAY));

        computeSlotCardLayout(row1Y - 5);
        reloadAllData(true);
    }

    private void computeSlotCardLayout(int slotsBottomY) {
        slotCardRects.clear();
        hotbarChips.clear();

        int pad = 5;
        int innerX = detailX + pad;
        int innerW = detailW - pad * 2;
        int headerBottomY = detailY + 38;
        int availH = Math.max(96, slotsBottomY - headerBottomY);

        int weaponRowH = 24;
        int gridTopY = headerBottomY + weaponRowH + 4;
        int gridAvailH = Math.max(72, slotsBottomY - gridTopY);
        int gapY = 3;
        int cardH = Math.clamp((gridAvailH - gapY * 3) / 4, 18, 28);
        int gapX = 4;
        int colW = (innerW - gapX) / 2;

        // Top row: Weapon card (left ~56%) + Hotbar slot 1..7 selector (right)
        int hotbarAreaW = 112;
        int weaponW = Math.max(90, innerW - hotbarAreaW - 4);
        slotCardRects.add(new SlotCardRect(GearSlot.WEAPON, innerX, headerBottomY, weaponW, weaponRowH));

        int hbStartX = innerX + weaponW + 6;
        int chipW = 14;
        int chipH = 14;
        int chipY = headerBottomY + weaponRowH - chipH;
        int curHotbar = ModConfig.get().buildWeaponHotbarSlot;
        for (int i = 0; i < 7; i++) {
            final int hbIdx = i;
            hotbarChips.add(new MiniChip(
                    hbStartX + i * (chipW + 1),
                    chipY,
                    chipW,
                    chipH,
                    String.valueOf(i + 1),
                    COL_GOLD,
                    curHotbar == i,
                    () -> {
                        ModConfig cfg = ModConfig.get();
                        cfg.buildWeaponHotbarSlot = hbIdx;
                        cfg.save();
                        computeSlotCardLayout(slotsBottomY);
                        refreshMatchReports();
                    }));
        }

        // Left column: Armor (Helmet, Chestplate, Leggings, Boots)
        for (int i = 0; i < 4; i++) {
            slotCardRects.add(new SlotCardRect(
                    GearSlot.ARMOR_SLOTS[i], innerX, gridTopY + i * (cardH + gapY), colW, cardH));
        }

        // Right column: Accessories (Ring 1, Ring 2, Bracelet, Necklace)
        for (int i = 0; i < 4; i++) {
            slotCardRects.add(new SlotCardRect(
                    GearSlot.ACCESSORY_SLOTS[i], innerX + colW + gapX, gridTopY + i * (cardH + gapY), colW, cardH));
        }
    }

    private void reloadAllData(boolean reloadDiskBanks) {
        Minecraft mc = Minecraft.getInstance();
        if (reloadDiskBanks && mc.level != null) {
            diskCachedBanks = BuildGearMatcher.loadDiskCachedBanks(mc.level.registryAccess());
        }
        allBuilds = WynntilsBuildSync.get().loadAllBuilds();
        rebuildFilteredList();
        refreshMatchReports();
        lastLiveRefreshMs = System.currentTimeMillis();
    }

    private void rebuildFilteredList() {
        String q = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        List<BuildLoadout> list = new ArrayList<>();
        for (BuildLoadout b : allBuilds) {
            if (favoritesOnly && !b.favorited()) {
                continue;
            }
            if (!q.isEmpty() && !matchesSearch(b, q)) {
                continue;
            }
            list.add(b);
        }
        filteredBuilds = list;
        int totalH = filteredBuilds.size() * LIST_ROW_H;
        listMaxScrollPx = Math.max(0, totalH - (listH - 18));
        listScrollPx = Math.clamp(listScrollPx, 0, listMaxScrollPx);

        // Keep selection valid
        if (selectedBuildName == null || filteredBuilds.stream().noneMatch(b -> b.name().equals(selectedBuildName))) {
            if (!filteredBuilds.isEmpty()) {
                selectedBuildName = filteredBuilds.getFirst().name();
            } else if (!allBuilds.isEmpty()) {
                selectedBuildName = allBuilds.getFirst().name();
            } else {
                selectedBuildName = null;
            }
        }
        refreshMatchReports();
    }

    private static boolean matchesSearch(BuildLoadout b, String q) {
        if (b.name().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if (b.classType().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        for (GearSlot s : GearSlot.values()) {
            if (b.piece(s).itemName().toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    private void refreshMatchReports() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        int weaponHb = ModConfig.get().buildWeaponHotbarSlot;
        BankSessionManager bankMgr = BankSessionManager.get();
        StorageType openBankType = bankMgr.isSessionActive() ? bankMgr.storageType() : null;
        BankIndex openBankIndex = bankMgr.isSessionActive() ? bankMgr.bankIndex() : null;

        filteredReports.clear();
        selectedReport = null;
        for (BuildLoadout b : filteredBuilds) {
            BuildMatchReport rep = BuildGearMatcher.matchLive(
                    b, player, weaponHb, openBankType, openBankIndex, diskCachedBanks);
            filteredReports.add(rep);
            if (b.name().equals(selectedBuildName)) {
                selectedReport = rep;
            }
        }
        if (selectedReport == null && selectedBuildName != null) {
            for (BuildLoadout b : allBuilds) {
                if (b.name().equals(selectedBuildName)) {
                    selectedReport = BuildGearMatcher.matchLive(
                            b, player, weaponHb, openBankType, openBankIndex, diskCachedBanks);
                    break;
                }
            }
        }
        rebuildHeaderActionChips();
        updateActionButtons();
    }

    private void rebuildHeaderActionChips() {
        headerActionChips.clear();
        if (selectedReport == null) {
            return;
        }
        BuildLoadout b = selectedReport.build();
        int y = detailY + 6;
        int h = 14;
        int right = detailX + detailW - 5;

        // Delete button (2-click confirm)
        boolean confirmingDel = b.name().equals(pendingDeleteBuildName)
                && System.currentTimeMillis() - pendingDeleteAtMs < 4000L;
        String delLabel = confirmingDel ? Loc.trOr("wynnmestorage.builds.btn.delete_confirm", "Sure?") : "✕";
        int delW = Math.max(16, this.font.width(delLabel) + 8);
        right -= delW;
        headerActionChips.add(new MiniChip(
                right,
                y,
                delW,
                h,
                delLabel,
                COL_ERROR,
                confirmingDel,
                () -> {
                    long now = System.currentTimeMillis();
                    if (b.name().equals(pendingDeleteBuildName) && now - pendingDeleteAtMs < 4000L) {
                        pendingDeleteBuildName = null;
                        if (WynntilsBuildSync.get().deleteBuild(b.name())) {
                            BuildEquipController.get()
                                    .setStatus(
                                            Loc.trOr("wynnmestorage.builds.status.deleted", "Deleted build: %s", b.name()),
                                            false);
                            reloadAllData(false);
                        }
                    } else {
                        pendingDeleteBuildName = b.name();
                        pendingDeleteAtMs = now;
                        rebuildHeaderActionChips();
                    }
                }));

        // Update gear from currently equipped
        String updLabel = Loc.trOr("wynnmestorage.builds.btn.update_gear", "Update");
        int updW = this.font.width(updLabel) + 8;
        right -= updW + 3;
        headerActionChips.add(new MiniChip(
                right,
                y,
                updW,
                h,
                updLabel,
                COL_EMERALD,
                false,
                () -> {
                    Player p = Minecraft.getInstance().player;
                    if (p != null
                            && WynntilsBuildSync.get()
                                    .saveCurrentEquippedBuild(b.name(), p, ModConfig.get().buildWeaponHotbarSlot)) {
                        BuildEquipController.get()
                                .setStatus(
                                        Loc.trOr(
                                                "wynnmestorage.builds.status.updated",
                                                "Synced current gear to Wynntils: %s",
                                                b.name()),
                                        false);
                        reloadAllData(false);
                    }
                }));

        // Favorite star toggle
        int starW = 16;
        right -= starW + 3;
        headerActionChips.add(new MiniChip(
                right,
                y,
                starW,
                h,
                b.favorited() ? "★" : "☆",
                COL_GOLD,
                b.favorited(),
                () -> {
                    WynntilsBuildSync.get().toggleFavorite(b);
                    reloadAllData(false);
                }));
    }

    private void updateActionButtons() {
        BuildEquipController ctrl = BuildEquipController.get();
        BankSessionManager bankMgr = BankSessionManager.get();
        boolean anyBusy = ctrl.isBusy() || bankMgr.isBusy();
        boolean hasBuild = selectedReport != null;
        boolean manual = ModConfig.get().manualGuidedMode;
        boolean atBank = bankMgr.isSessionActive();

        // 1. Equip / Stop button
        if (anyBusy) {
            btnEquipOrStop.setMessage(Loc.comp("wynnmestorage.ui.button.stop"));
            btnEquipOrStop.active = true;
            btnEquipOrStop.setTooltip(Tooltip.create(Loc.comp("wynnmestorage.builds.tip.stop")));
        } else {
            int inInv = hasBuild ? selectedReport.inInventoryCount() : 0;
            btnEquipOrStop.setMessage(Loc.comp(
                    manual ? "wynnmestorage.builds.btn.equip_guide" : "wynnmestorage.builds.btn.equip",
                    inInv));
            btnEquipOrStop.active = hasBuild && inInv > 0;
            btnEquipOrStop.setTooltip(Tooltip.create(Loc.comp(
                    manual ? "wynnmestorage.builds.tip.equip_guide" : "wynnmestorage.builds.tip.equip")));
        }

        // 2. Bank pull button
        int openBankCnt = hasBuild ? selectedReport.inOpenBankCount() : 0;
        int cachedBankCnt = hasBuild ? selectedReport.inCachedBankCount() : 0;
        if (atBank && openBankCnt > 0) {
            btnBankPull.setMessage(Loc.comp("wynnmestorage.builds.btn.bank_pull", openBankCnt));
            btnBankPull.active = !anyBusy;
            btnBankPull.setTooltip(Tooltip.create(Loc.comp("wynnmestorage.builds.tip.bank_pull")));
        } else if (atBank && cachedBankCnt > 0) {
            btnBankPull.setMessage(Loc.comp("wynnmestorage.builds.btn.other_bank", cachedBankCnt));
            btnBankPull.active = !anyBusy;
            btnBankPull.setTooltip(Tooltip.create(Loc.comp(
                    "wynnmestorage.builds.tip.other_bank", bankMgr.storageType().opposite().displayName())));
        } else {
            btnBankPull.setMessage(Loc.comp("wynnmestorage.builds.btn.bank_pull", openBankCnt + cachedBankCnt));
            btnBankPull.active = false;
            btnBankPull.setTooltip(Tooltip.create(Loc.comp(
                    atBank ? "wynnmestorage.builds.tip.bank_none" : "wynnmestorage.builds.tip.open_bank_needed")));
        }

        // 3. Stash old gear (when at bank & old gear in inv) OR Unequip current gear
        Player player = Minecraft.getInstance().player;
        List<ItemStack> stashable = (atBank && hasBuild)
                ? BuildGearMatcher.findStashableOldGearInInventory(player, selectedReport)
                : List.of();
        if (atBank && !stashable.isEmpty()) {
            btnStashOrUnequip.setMessage(Loc.comp("wynnmestorage.builds.btn.stash_old", stashable.size()));
            btnStashOrUnequip.active = !anyBusy;
            btnStashOrUnequip.setTooltip(Tooltip.create(Loc.comp("wynnmestorage.builds.tip.stash_old")));
        } else {
            btnStashOrUnequip.setMessage(Loc.comp(
                    manual ? "wynnmestorage.builds.btn.unequip_guide" : "wynnmestorage.builds.btn.unequip"));
            btnStashOrUnequip.active = !anyBusy && player != null && hasAnyWornArmorOrAccessory(player);
            btnStashOrUnequip.setTooltip(Tooltip.create(Loc.comp("wynnmestorage.builds.tip.unequip")));
        }

        // 4 & 5. Wynntils Skill Points & Full Build Sync buttons
        boolean wynnLive = WynntilsBuildSync.get().isWynntilsLive();
        boolean hasSp = hasBuild && selectedReport.build().hasSkillPoints() && selectedReport.build().skillPointsSum() > 0;
        btnWynntilsSp.active = !anyBusy && wynnLive && hasSp;
        btnWynntilsSp.setTooltip(Tooltip.create(Loc.comp(
                wynnLive ? "wynnmestorage.builds.tip.wynntils_sp" : "wynnmestorage.builds.err.no_wynntils")));

        btnWynntilsFull.active = !anyBusy && wynnLive && hasBuild;
        btnWynntilsFull.setTooltip(Tooltip.create(Loc.comp(
                wynnLive ? "wynnmestorage.builds.tip.wynntils_full" : "wynnmestorage.builds.err.no_wynntils")));
    }

    private static boolean hasAnyWornArmorOrAccessory(Player player) {
        if (player == null || player.inventoryMenu == null) {
            return false;
        }
        InventoryMenu menu = player.inventoryMenu;
        for (int s = 5; s <= 12 && s < menu.slots.size(); s++) {
            if (!GearSlot.isEmptyWynncraftEquipSlot(menu.getSlot(s).getItem())) {
                return true;
            }
        }
        return false;
    }

    // ---- Button Handlers ----

    private void onPressEquipOrStop() {
        BuildEquipController ctrl = BuildEquipController.get();
        BankSessionManager bankMgr = BankSessionManager.get();
        if (ctrl.isBusy() || bankMgr.isBusy()) {
            ctrl.cancel(Loc.trOr("wynnmestorage.status.stopped_user", "Operation stopped by user"));
            bankMgr.cancelActiveOperation(Loc.trOr("wynnmestorage.status.stopped_user", "Operation stopped by user"));
            updateActionButtons();
            return;
        }
        if (selectedReport == null) {
            return;
        }
        BuildLoadout target = selectedReport.build();
        Minecraft mc = Minecraft.getInstance();

        // If bank container is still open, close it cleanly first so Armor slots (InventoryMenu) are editable!
        if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
            mc.player.closeContainer();
            WynnMeStorageClient.scheduleScreenNextTick(new BuildEquipScreen(null, target.name(), false));
            mc.execute(() -> BuildEquipController.get().startEquip(target, true, null));
            return;
        }
        ctrl.startEquip(target, true, this::refreshMatchReports);
    }

    private void onPressBankPull() {
        if (selectedReport == null) {
            return;
        }
        BankSessionManager bankMgr = BankSessionManager.get();
        if (!bankMgr.isSessionActive()) {
            return;
        }
        if (selectedReport.inOpenBankCount() > 0) {
            List<ItemStack> toPull = new ArrayList<>();
            for (GearSlot s : GearSlot.values()) {
                ResolvedSlot rs = selectedReport.get(s);
                if (rs != null && rs.status() == Status.IN_OPEN_BANK && rs.matchedStack() != null && !rs.matchedStack().isEmpty()) {
                    toPull.add(rs.matchedStack().copyWithCount(1));
                }
            }
            if (!toPull.isEmpty()) {
                bankMgr.requestTakeBatch(toPull, selectedReport.build().name(), this::refreshMatchReports);
            }
        } else if (selectedReport.inCachedBankCount() > 0) {
            // Switch to opposite bank (Account <-> Character) to access cached pieces
            bankMgr.requestToggleBankType();
        }
    }

    private void onPressStashOrUnequip() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            return;
        }
        BankSessionManager bankMgr = BankSessionManager.get();
        if (bankMgr.isSessionActive() && selectedReport != null) {
            List<ItemStack> stashable = BuildGearMatcher.findStashableOldGearInInventory(player, selectedReport);
            if (!stashable.isEmpty()) {
                bankMgr.requestDepositBatch(stashable, selectedReport.build().name(), this::refreshMatchReports);
                return;
            }
        }
        // Unequip worn armor & accessories (close bank first if open)
        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            mc.player.closeContainer();
            String retName = selectedBuildName;
            WynnMeStorageClient.scheduleScreenNextTick(new BuildEquipScreen(null, retName, false));
            mc.execute(() -> BuildEquipController.get().startUnequip(true, retName, null));
            return;
        }
        BuildEquipController.get().startUnequip(true, selectedBuildName, this::refreshMatchReports);
    }

    private void onPressWynntilsSp() {
        if (selectedReport == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
            mc.player.closeContainer();
        }
        WynntilsBuildSync.get()
                .triggerWynntilsSkillPoints(
                        selectedReport.build().name(),
                        msg -> BuildEquipController.get().setStatus(msg, false),
                        err -> BuildEquipController.get()
                                .setStatus(Loc.trOr("wynnmestorage.builds.status.wynntils_err", "Wynntils: %s", err), true),
                        () -> BuildEquipController.get()
                                .setStatus(
                                        Loc.trOr("wynnmestorage.builds.status.sp_done", "Wynntils skill points applied!"),
                                        false));
    }

    private void onPressWynntilsFull() {
        if (selectedReport == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
            mc.player.closeContainer();
        }
        BuildEquipController.get().startFullSyncedSwitch(selectedReport.build(), false);
    }

    private void openSaveNewModal() {
        showSaveModal = true;
        saveNameBox.setValue("");
        saveNameBox.setFocused(true);
        setFocused(saveNameBox);
    }

    private void confirmSaveNewModal() {
        String name = saveNameBox.getValue().trim();
        if (name.isEmpty()) {
            return;
        }
        Player p = Minecraft.getInstance().player;
        if (p != null
                && WynntilsBuildSync.get()
                        .saveCurrentEquippedBuild(name, p, ModConfig.get().buildWeaponHotbarSlot)) {
            selectedBuildName = name;
            showSaveModal = false;
            BuildEquipController.get()
                    .setStatus(Loc.trOr("wynnmestorage.builds.status.saved_new", "Saved build to Wynntils: %s", name), false);
            reloadAllData(false);
        }
    }

    // ---- Rendering ----

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX();
        int mouseY = g.mouseY();
        long now = System.currentTimeMillis();
        if (now - lastLiveRefreshMs >= 300L) {
            refreshMatchReports();
            lastLiveRefreshMs = now;
        }

        // Backdrop
        g.fill(0, 0, this.width, this.height, COL_BACKDROP);

        // Outer Wynncraft wooden frame
        drawWoodFrame(g, panelX, panelY, panelW, panelH);

        // Left column well (Builds list)
        drawRecessedWell(g, listX, listY, listW, listH);
        renderBuildsList(g, mouseX, mouseY);

        // Right column well (Selected build inspector)
        drawRecessedWell(g, detailX, detailY, detailW, detailH);
        renderSelectedBuildDetail(g, mouseX, mouseY);

        // Render standard buttons & searchBox
        super.extractRenderState(g);

        // Sync badge & status strip at bottom
        renderStatusStrip(g);

        // Save-New-Build modal overlay on top if open
        if (showSaveModal) {
            renderSaveModal(g, mouseX, mouseY);
        } else {
            renderHoveredSlotTooltip(g, mouseX, mouseY);
        }
    }

    private void renderBuildsList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        // List header with Wynntils sync badge
        WynntilsBuildSync.SyncSource src = WynntilsBuildSync.get().lastSyncSource();
        String badge = switch (src) {
            case WYNNTILS_LIVE -> Loc.trOr("wynnmestorage.builds.sync.live", "Wynntils ✓ (%s)", allBuilds.size());
            case WYNNTILS_FILE -> Loc.trOr("wynnmestorage.builds.sync.file", "Wynntils JSON (%s)", allBuilds.size());
            case LOCAL_FALLBACK -> Loc.trOr("wynnmestorage.builds.sync.local", "Local (%s)", allBuilds.size());
        };
        int badgeCol = src == WynntilsBuildSync.SyncSource.WYNNTILS_LIVE ? COL_EMERALD : COL_GOLD;
        g.fill(listX + 1, listY + 1, listX + listW - 1, listY + 16, 0xFF231B14);
        g.text(this.font, this.font.plainSubstrByWidth(badge, listW - 8), listX + 5, listY + 5, badgeCol, true);

        int contentY = listY + 17;
        int contentH = listH - 18;
        if (filteredReports.isEmpty()) {
            String empty = Loc.trOr("wynnmestorage.builds.empty", "No builds found");
            g.text(
                    this.font,
                    empty,
                    listX + (listW - this.font.width(empty)) / 2,
                    contentY + contentH / 2 - 4,
                    COL_DIM,
                    false);
            return;
        }

        g.enableScissor(listX + 1, contentY, listX + listW - 1, contentY + contentH);
        int scrollbarSpace = listMaxScrollPx > 0 ? 6 : 2;
        int rowW = listW - 4 - scrollbarSpace;

        for (int i = 0; i < filteredReports.size(); i++) {
            BuildMatchReport rep = filteredReports.get(i);
            BuildLoadout b = rep.build();
            int ry = contentY + 2 + i * LIST_ROW_H - listScrollPx;
            if (ry + LIST_ROW_H < contentY || ry > contentY + contentH) {
                continue;
            }
            int rx = listX + 2;
            int rh = LIST_ROW_H - 3;
            boolean selected = b.name().equals(selectedBuildName);
            boolean hovered = !showSaveModal
                    && mouseX >= rx && mouseX < rx + rowW
                    && mouseY >= Math.max(ry, contentY) && mouseY < Math.min(ry + rh, contentY + contentH);

            int bg = selected ? COL_CARD_SELECTED : (hovered ? COL_CARD_HOVER : COL_CARD_BG);
            g.fill(rx, ry, rx + rowW, ry + rh, bg);
            g.outline(rx, ry, rowW, rh, selected ? COL_GOLD : COL_SLOT_BORDER);

            // Row 1: star + build name + class pill
            String star = b.favorited() ? "★ " : "";
            int nameX = rx + 4;
            if (b.favorited()) {
                g.text(this.font, "★", nameX, ry + 4, COL_GOLD, true);
                nameX += this.font.width(star);
            }
            String clsShort = shortClass(b.classType());
            int clsW = clsShort.isEmpty() ? 0 : this.font.width(clsShort) + 6;
            int maxNameW = Math.max(24, rowW - (nameX - rx) - clsW - 4);
            String nameClip = this.font.plainSubstrByWidth(b.name(), maxNameW);
            g.text(this.font, nameClip, nameX, ry + 4, selected ? COL_GOLD : COL_TEXT, true);

            if (!clsShort.isEmpty()) {
                int cx = rx + rowW - clsW - 2;
                g.fill(cx, ry + 3, cx + clsW, ry + 13, 0xFF261D16);
                g.text(this.font, clsShort, cx + 3, ry + 4, COL_MUTED, false);
            }

            // Row 2: readiness summary + SP total
            String readyTxt;
            int readyCol;
            if (rep.totalTargeted() == 0) {
                readyTxt = Loc.trOr("wynnmestorage.builds.list.no_gear", "No gear");
                readyCol = COL_DIM;
            } else if (rep.equippedCount() == rep.totalTargeted()) {
                readyTxt = "✓ " + rep.equippedCount() + "/" + rep.totalTargeted();
                readyCol = COL_EMERALD;
            } else if (rep.readyCount() == rep.totalTargeted()) {
                readyTxt = rep.equippedCount() + "+" + rep.inInventoryCount() + "/" + rep.totalTargeted();
                readyCol = COL_GOLD;
            } else if (rep.inOpenBankCount() + rep.inCachedBankCount() > 0) {
                readyTxt = rep.readyCount() + "/" + rep.totalTargeted() + " (+"
                        + (rep.inOpenBankCount() + rep.inCachedBankCount()) + "B)";
                readyCol = COL_CYAN;
            } else {
                readyTxt = rep.readyCount() + "/" + rep.totalTargeted() + " (-" + rep.missingCount() + ")";
                readyCol = COL_ERROR;
            }
            g.text(this.font, readyTxt, rx + 4, ry + 18, readyCol, false);

            if (b.skillPointsSum() > 0) {
                String spStr = b.skillPointsSum() + " SP";
                g.text(this.font, spStr, rx + rowW - this.font.width(spStr) - 4, ry + 18, COL_DIM, false);
            }
        }
        g.disableScissor();

        // Scrollbar
        if (listMaxScrollPx > 0) {
            int trackX = listX + listW - 5;
            int trackY = contentY + 2;
            int trackH = contentH - 4;
            g.fill(trackX, trackY, trackX + 3, trackY + trackH, 0xFF1A130E);
            int thumbH = Math.max(16, trackH * contentH / (contentH + listMaxScrollPx));
            int thumbY = trackY + (int) ((long) listScrollPx * (trackH - thumbH) / listMaxScrollPx);
            g.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, COL_GOLD);
        }
    }

    private void renderSelectedBuildDetail(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (selectedReport == null) {
            String hint = Loc.trOr(
                    "wynnmestorage.builds.select_hint",
                    "Select a Wynntils build or click '+ Save' to capture your current gear");
            g.text(
                    this.font,
                    this.font.plainSubstrByWidth(hint, detailW - 16),
                    detailX + 8,
                    detailY + 20,
                    COL_MUTED,
                    false);
            return;
        }

        BuildLoadout b = selectedReport.build();
        int pad = 6;

        // Header line 1: Build name + header action chips
        int chipsLeft = headerActionChips.isEmpty()
                ? detailX + detailW - pad
                : headerActionChips.getLast().x() - 6;
        int maxTitleW = Math.max(40, chipsLeft - (detailX + pad));
        String title = this.font.plainSubstrByWidth(b.name(), maxTitleW);
        g.text(this.font, title, detailX + pad, detailY + 8, COL_GOLD, true);

        for (MiniChip chip : headerActionChips) {
            renderMiniChip(g, chip, mouseX, mouseY);
        }

        // Header line 2: Elemental Skill Points pills + class tag
        int spX = detailX + pad;
        int spY = detailY + 23;
        for (int i = 0; i < 5; i++) {
            String tok = SP_LABELS[i] + " " + b.skillPoint(i);
            int tw = this.font.width(tok) + 6;
            g.fill(spX, spY, spX + tw, spY + 11, 0xFF211812);
            g.outline(spX, spY, tw, 11, 0xFF47372A);
            g.text(this.font, tok, spX + 3, spY + 2, SP_COLORS[i], false);
            spX += tw + 3;
        }
        if (!b.classType().isEmpty()) {
            String clsCap = capitalize(b.classType());
            int cw = this.font.width(clsCap);
            if (spX + cw + 4 < detailX + detailW - pad) {
                g.text(this.font, clsCap, detailX + detailW - pad - cw, spY + 2, COL_MUTED, false);
            }
        }

        // Hotbar selector label above 1..7 chips
        if (!hotbarChips.isEmpty()) {
            MiniChip firstHb = hotbarChips.getFirst();
            String hbLbl = Loc.trOr("wynnmestorage.builds.weapon_hotbar", "Hotbar slot:");
            g.text(this.font, hbLbl, firstHb.x(), firstHb.y() - 9, COL_MUTED, false);
            for (MiniChip chip : hotbarChips) {
                renderMiniChip(g, chip, mouseX, mouseY);
            }
        }

        // Render all 9 equipment slot cards
        for (SlotCardRect card : slotCardRects) {
            ResolvedSlot rs = selectedReport.get(card.slot());
            renderGearSlotCard(g, card, rs, mouseX, mouseY);
        }
    }

    private void renderGearSlotCard(
            GuiGraphicsExtractor g, SlotCardRect card, ResolvedSlot rs, int mouseX, int mouseY) {
        boolean hovered = !showSaveModal && card.contains(mouseX, mouseY);
        int stripeCol = statusColor(rs == null ? Status.EMPTY_TARGET : rs.status());

        g.fill(card.x(), card.y(), card.x() + card.w(), card.y() + card.h(), hovered ? COL_CARD_HOVER : COL_SLOT_BG);
        g.outline(card.x(), card.y(), card.w(), card.h(), hovered ? COL_GOLD : COL_SLOT_BORDER);
        // Left status accent stripe
        g.fill(card.x() + 1, card.y() + 1, card.x() + 3, card.y() + card.h() - 1, stripeCol);

        // Icon box
        int iconBox = Math.min(18, card.h() - 2);
        int ix = card.x() + 5;
        int iy = card.y() + (card.h() - iconBox) / 2;
        g.fill(ix, iy, ix + iconBox, iy + iconBox, COL_SLOT_INNER);
        g.outline(ix, iy, iconBox, iconBox, 0xFF47372A);

        ItemStack renderStack = resolveDisplayStack(card.slot(), rs);
        if (!renderStack.isEmpty()) {
            float scale = (iconBox - 2) / 16.0f;
            g.pose().pushMatrix();
            g.pose().translate(ix + 1, iy + 1);
            g.pose().scale(scale, scale);
            g.item(renderStack, 0, 0);
            g.pose().popMatrix();
        }

        // Text lines inside card
        int tx = ix + iconBox + 4;
        int availW = Math.max(20, card.x() + card.w() - tx - 3);
        String badge = shortStatusBadge(rs);
        int badgeW = badge.isEmpty() ? 0 : this.font.width(badge) + 4;

        String nameText;
        int nameCol;
        if (rs == null || rs.status() == Status.EMPTY_TARGET) {
            nameText = card.slot().displayName() + " — " + Loc.trOr("wynnmestorage.builds.slot.empty", "Empty");
            nameCol = COL_DIM;
        } else {
            nameText = rs.target().itemName();
            nameCol = rs.status() == Status.MISSING ? 0xFFE5A097 : COL_TEXT;
        }

        if (card.h() >= 22) {
            String line1 = this.font.plainSubstrByWidth(nameText, availW);
            g.text(this.font, line1, tx, card.y() + 3, nameCol, true);
            String subLeft = this.font.plainSubstrByWidth(card.slot().displayName(), Math.max(12, availW - badgeW));
            g.text(this.font, subLeft, tx, card.y() + card.h() - 10, COL_DIM, false);
            if (!badge.isEmpty()) {
                g.text(this.font, badge, card.x() + card.w() - this.font.width(badge) - 3, card.y() + card.h() - 10, stripeCol, false);
            }
        } else {
            String line1 = this.font.plainSubstrByWidth(nameText, Math.max(12, availW - badgeW));
            g.text(this.font, line1, tx, card.y() + (card.h() - 8) / 2, nameCol, true);
            if (!badge.isEmpty()) {
                g.text(this.font, badge, card.x() + card.w() - this.font.width(badge) - 3, card.y() + (card.h() - 8) / 2, stripeCol, false);
            }
        }
    }

    private ItemStack resolveDisplayStack(GearSlot slot, ResolvedSlot rs) {
        if (rs == null || rs.status() == Status.EMPTY_TARGET) {
            return slot.placeholderIconStack();
        }
        if (rs.matchedStack() != null && !rs.matchedStack().isEmpty()) {
            return rs.matchedStack();
        }
        ItemStack decoded = WynntilsBuildSync.get().decodePreviewStack(rs.target());
        if (!decoded.isEmpty()) {
            return decoded;
        }
        return slot.placeholderIconStack();
    }

    private void renderHoveredSlotTooltip(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (selectedReport == null) {
            return;
        }
        for (SlotCardRect card : slotCardRects) {
            if (!card.contains(mouseX, mouseY)) {
                continue;
            }
            ResolvedSlot rs = selectedReport.get(card.slot());
            List<Component> lines = new ArrayList<>();
            ItemStack st = resolveDisplayStack(card.slot(), rs);
            if (rs != null && rs.status() != Status.EMPTY_TARGET && !st.isEmpty() && !st.is(card.slot().placeholderIconStack().getItem())) {
                Minecraft mc = Minecraft.getInstance();
                lines.addAll(st.getTooltipLines(
                        Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL));
            } else if (rs != null && rs.status() != Status.EMPTY_TARGET) {
                lines.add(Component.literal(rs.target().itemName()).withStyle(ChatFormatting.GOLD));
            } else {
                lines.add(Component.literal(card.slot().displayName()).withStyle(ChatFormatting.GRAY));
            }

            lines.add(Component.empty());
            lines.add(buildLocationTooltipLine(rs));
            if (rs != null && rs.status() != Status.EMPTY_TARGET && rs.exactMatch()) {
                lines.add(Loc.comp("wynnmestorage.builds.tip.exact_roll").withStyle(ChatFormatting.DARK_GREEN));
            }
            lines.add(Loc.comp("wynnmestorage.builds.tip.slot_edit").withStyle(ChatFormatting.DARK_GRAY));

            g.setTooltipForNextFrame(
                    this.font,
                    lines.stream().map(Component::getVisualOrderText).toList(),
                    mouseX,
                    mouseY);
            return;
        }
    }

    private Component buildLocationTooltipLine(ResolvedSlot rs) {
        if (rs == null || rs.status() == Status.EMPTY_TARGET) {
            return Loc.comp("wynnmestorage.builds.loc.empty").withStyle(ChatFormatting.GRAY);
        }
        return switch (rs.status()) {
            case EQUIPPED -> Loc.comp("wynnmestorage.builds.loc.equipped").withStyle(ChatFormatting.GREEN);
            case IN_INVENTORY -> Loc.comp("wynnmestorage.builds.loc.inventory").withStyle(ChatFormatting.YELLOW);
            case IN_OPEN_BANK -> Loc.comp(
                            "wynnmestorage.builds.loc.open_bank", rs.bankType().displayName(), rs.bankPage())
                    .withStyle(ChatFormatting.AQUA);
            case IN_CACHED_BANK -> Loc.comp(
                            "wynnmestorage.builds.loc.cached_bank", rs.bankType().displayName(), rs.bankPage())
                    .withStyle(ChatFormatting.AQUA);
            case MISSING -> Loc.comp("wynnmestorage.builds.loc.missing").withStyle(ChatFormatting.RED);
            default -> Component.empty();
        };
    }

    private void renderStatusStrip(GuiGraphicsExtractor g) {
        int x = panelX + 7;
        int w = panelW - 14;
        g.fill(x, statusBarY, x + w, statusBarY + 12, 0xFF211812);
        g.outline(x, statusBarY, w, 12, 0xFF47372A);

        boolean manual = ModConfig.get().manualGuidedMode;
        String modeTag = manual
                ? Loc.trOr("wynnmestorage.builds.mode.safe", "[Safe Guide]")
                : Loc.trOr("wynnmestorage.builds.mode.auto", "[Auto Mode]");
        int modeCol = manual ? COL_EMERALD : COL_GOLD;
        g.text(this.font, modeTag, x + 4, statusBarY + 2, modeCol, false);

        BuildEquipController ctrl = BuildEquipController.get();
        BankSessionManager bankMgr = BankSessionManager.get();
        String msg;
        boolean err;
        if (bankMgr.isBusy() || (!ctrl.isActive() && ctrl.statusMessage().isEmpty() && !bankMgr.statusMessage().isEmpty())) {
            msg = bankMgr.statusMessage();
            err = bankMgr.isStatusError();
        } else {
            msg = ctrl.statusMessage();
            err = ctrl.isStatusError();
        }
        if (msg.isEmpty()) {
            msg = Loc.trOr("wynnmestorage.builds.status.idle_hint", "Synced with Wynntils • Click slot to edit");
            err = false;
        }
        int msgX = x + 8 + this.font.width(modeTag);
        String clipped = this.font.plainSubstrByWidth(msg, Math.max(20, x + w - msgX - 4));
        g.text(this.font, clipped, msgX, statusBarY + 2, err ? COL_ERROR : COL_MUTED, false);
    }

    private void renderSaveModal(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.nextStratum();
        g.fill(0, 0, this.width, this.height, 0x99000000);
        drawWoodFrame(g, saveModalX, saveModalY, saveModalW, saveModalH);

        String title = Loc.trOr("wynnmestorage.builds.modal.title", "Save Current Gear to Wynntils");
        g.text(
                this.font,
                this.font.plainSubstrByWidth(title, saveModalW - 16),
                saveModalX + 10,
                saveModalY + 10,
                COL_GOLD,
                true);
        String sub = Loc.trOr("wynnmestorage.builds.modal.sub", "Build name (Armor + Accessories + Weapon):");
        g.text(
                this.font,
                this.font.plainSubstrByWidth(sub, saveModalW - 20),
                saveModalX + 10,
                saveModalY + 22,
                COL_MUTED,
                false);

        saveNameBox.extractRenderState(g);

        int btnW = 96;
        int btnH = 18;
        int by = saveModalY + saveModalH - btnH - 8;
        int okX = saveModalX + 12;
        int cancelX = saveModalX + saveModalW - btnW - 12;

        boolean okHov = mouseX >= okX && mouseX < okX + btnW && mouseY >= by && mouseY < by + btnH;
        boolean canSave = !saveNameBox.getValue().trim().isEmpty();
        g.fill(okX, by, okX + btnW, by + btnH, canSave ? (okHov ? 0xFF3E7847 : 0xFF2E5C35) : 0xFF3A312A);
        g.outline(okX, by, btnW, btnH, canSave ? COL_EMERALD : COL_SLOT_BORDER);
        String okLbl = Loc.trOr("wynnmestorage.builds.modal.save", "Save");
        g.text(this.font, okLbl, okX + (btnW - this.font.width(okLbl)) / 2, by + 5, canSave ? COL_TEXT : COL_DIM, true);

        boolean cancelHov = mouseX >= cancelX && mouseX < cancelX + btnW && mouseY >= by && mouseY < by + btnH;
        g.fill(cancelX, by, cancelX + btnW, by + btnH, cancelHov ? COL_CARD_HOVER : COL_CARD_BG);
        g.outline(cancelX, by, btnW, btnH, COL_SLOT_BORDER);
        String cancelLbl = Loc.trOr("wynnmestorage.common.cancel", "Cancel");
        g.text(this.font, cancelLbl, cancelX + (btnW - this.font.width(cancelLbl)) / 2, by + 5, COL_TEXT, true);
    }

    private void renderMiniChip(GuiGraphicsExtractor g, MiniChip chip, int mouseX, int mouseY) {
        boolean hov = !showSaveModal && chip.contains(mouseX, mouseY);
        int bg = chip.active() ? 0xFF6B4C25 : (hov ? COL_CARD_HOVER : COL_CARD_BG);
        g.fill(chip.x(), chip.y(), chip.x() + chip.w(), chip.y() + chip.h(), bg);
        g.outline(chip.x(), chip.y(), chip.w(), chip.h(), chip.active() || hov ? chip.accent() : COL_SLOT_BORDER);
        int tx = chip.x() + (chip.w() - this.font.width(chip.label())) / 2;
        int ty = chip.y() + (chip.h() - 8) / 2;
        g.text(this.font, chip.label(), tx, ty, chip.active() ? chip.accent() : COL_TEXT, true);
    }

    // ---- Input Handling ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        double mx = event.x();
        double my = event.y();
        int button = event.button();

        if (showSaveModal) {
            if (saveNameBox.mouseClicked(event, isDoubleClick)) {
                saveNameBox.setFocused(true);
                setFocused(saveNameBox);
                return true;
            }
            int btnW = 96;
            int btnH = 18;
            int by = saveModalY + saveModalH - btnH - 8;
            int okX = saveModalX + 12;
            int cancelX = saveModalX + saveModalW - btnW - 12;
            if (mx >= okX && mx < okX + btnW && my >= by && my < by + btnH) {
                confirmSaveNewModal();
                return true;
            }
            if (mx >= cancelX && mx < cancelX + btnW && my >= by && my < by + btnH) {
                showSaveModal = false;
                return true;
            }
            if (mx < saveModalX || mx > saveModalX + saveModalW || my < saveModalY || my > saveModalY + saveModalH) {
                showSaveModal = false;
                return true;
            }
            return true;
        }

        // Standard widgets first
        if (super.mouseClicked(event, isDoubleClick)) {
            return true;
        }

        // Left build list click
        int contentY = listY + 17;
        int contentH = listH - 18;
        if (mx >= listX && mx < listX + listW && my >= contentY && my < contentY + contentH) {
            int relY = (int) (my - contentY - 2 + listScrollPx);
            int idx = relY / LIST_ROW_H;
            if (idx >= 0 && idx < filteredReports.size()) {
                BuildLoadout clicked = filteredReports.get(idx).build();
                // Click star corner to toggle favorite quickly
                if (button == 0 && mx < listX + 18) {
                    WynntilsBuildSync.get().toggleFavorite(clicked);
                    reloadAllData(false);
                    return true;
                }
                selectedBuildName = clicked.name();
                pendingDeleteBuildName = null;
                refreshMatchReports();
                return true;
            }
        }

        // Header action chips & hotbar chips
        if (button == 0) {
            for (MiniChip chip : headerActionChips) {
                if (chip.contains(mx, my)) {
                    chip.action().run();
                    return true;
                }
            }
            for (MiniChip chip : hotbarChips) {
                if (chip.contains(mx, my)) {
                    chip.action().run();
                    return true;
                }
            }
        }

        // Equipment slot cards: LMB = bind currently worn item in this slot, RMB = clear slot
        if (selectedReport != null) {
            for (SlotCardRect card : slotCardRects) {
                if (card.contains(mx, my)) {
                    if (button == 0) {
                        assignCurrentlyWornToSlot(selectedReport.build(), card.slot());
                        return true;
                    } else if (button == 1) {
                        WynntilsBuildSync.get().updateBuildGearSlot(selectedReport.build(), card.slot(), BuildGearPiece.EMPTY);
                        BuildEquipController.get()
                                .setStatus(
                                        Loc.trOr("wynnmestorage.builds.status.slot_cleared", "Cleared slot: %s", card.slot().displayName()),
                                        false);
                        reloadAllData(false);
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private void assignCurrentlyWornToSlot(BuildLoadout build, GearSlot slot) {
        Player p = Minecraft.getInstance().player;
        if (p == null || p.inventoryMenu == null) {
            return;
        }
        int menuSlot = slot.inventoryMenuSlot(ModConfig.get().buildWeaponHotbarSlot);
        if (menuSlot < 0 || menuSlot >= p.inventoryMenu.slots.size()) {
            return;
        }
        ItemStack worn = p.inventoryMenu.getSlot(menuSlot).getItem();
        BuildGearPiece captured = WynntilsBuildSync.get().capturePieceFromStack(worn);
        if (captured.isEmpty()) {
            BuildEquipController.get()
                    .setStatus(
                            Loc.trOr("wynnmestorage.builds.status.slot_worn_empty", "Nothing equipped in %s", slot.displayName()),
                            true);
            return;
        }
        if (WynntilsBuildSync.get().updateBuildGearSlot(build, slot, captured)) {
            BuildEquipController.get()
                    .setStatus(
                            Loc.trOr(
                                    "wynnmestorage.builds.status.slot_assigned",
                                    "Updated %s → %s (synced to Wynntils)",
                                    slot.displayName(),
                                    captured.itemName()),
                            false);
            reloadAllData(false);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (showSaveModal) {
            return true;
        }
        if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
            listScrollPx = Math.clamp(listScrollPx - (int) (scrollY * 22), 0, listMaxScrollPx);
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (showSaveModal) {
            if (event.isEscape()) {
                showSaveModal = false;
                return true;
            }
            if (event.key() == 257 || event.key() == 335) { // Enter / KP Enter
                confirmSaveNewModal();
                return true;
            }
            if (saveNameBox.keyPressed(event)) {
                return true;
            }
            return true;
        }
        if (event.isEscape()) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (showSaveModal) {
            return saveNameBox.charTyped(event);
        }
        return super.charTyped(event);
    }

    @Override
    public void onClose() {
        if (openedFromBank && BankSessionManager.get().isSessionActive()) {
            BankSessionManager.get().returnToMeFromBuilds();
            return;
        }
        Minecraft.getInstance().gui.setScreen(parentScreen);
    }

    // ---- Visual Helpers ----

    private static int statusColor(Status s) {
        return switch (s) {
            case EQUIPPED -> COL_EMERALD;
            case IN_INVENTORY -> COL_GOLD;
            case IN_OPEN_BANK, IN_CACHED_BANK -> COL_CYAN;
            case MISSING -> COL_ERROR;
            case EMPTY_TARGET -> COL_DIM;
        };
    }

    private static String shortStatusBadge(ResolvedSlot rs) {
        if (rs == null || rs.status() == Status.EMPTY_TARGET) {
            return "";
        }
        return switch (rs.status()) {
            case EQUIPPED -> "✓";
            case IN_INVENTORY -> Loc.trOr("wynnmestorage.builds.badge.inv", "Inv");
            case IN_OPEN_BANK -> Loc.trOr("wynnmestorage.builds.badge.bank_page", "B p.%s", rs.bankPage());
            case IN_CACHED_BANK -> Loc.trOr(
                    "wynnmestorage.builds.badge.cached_page",
                    "%s p.%s",
                    rs.bankType() == StorageType.ACCOUNT_BANK ? "AB" : "CB",
                    rs.bankPage());
            case MISSING -> Loc.trOr("wynnmestorage.builds.badge.missing", "Miss");
            default -> "";
        };
    }

    private static String shortClass(String cls) {
        if (cls == null || cls.isBlank()) {
            return "";
        }
        return switch (cls.toLowerCase(Locale.ROOT)) {
            case "warrior", "knight" -> "WAR";
            case "mage", "darkwizard" -> "MAG";
            case "archer", "hunter" -> "ARC";
            case "assassin", "ninja" -> "ASS";
            case "shaman", "skyseer" -> "SHA";
            default -> cls.substring(0, Math.min(3, cls.length())).toUpperCase(Locale.ROOT);
        };
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    private static void drawWoodFrame(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, COL_OUTER_FRAME);
        g.horizontalLine(x, x + w - 1, y, COL_OUTER_HIGHLIGHT);
        g.verticalLine(x, y, y + h - 1, COL_OUTER_HIGHLIGHT);
        g.horizontalLine(x, x + w - 1, y + h - 1, COL_OUTER_SHADOW);
        g.verticalLine(x + w - 1, y, y + h - 1, COL_OUTER_SHADOW);
        g.outline(x - 1, y - 1, w + 2, h + 2, COL_OUTER_BORDER);
    }

    private static void drawRecessedWell(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, COL_WELL_BG);
        g.horizontalLine(x, x + w - 1, y, COL_WELL_DARK);
        g.verticalLine(x, y, y + h - 1, COL_WELL_DARK);
        g.horizontalLine(x, x + w - 1, y + h - 1, COL_WELL_LIGHT);
        g.verticalLine(x + w - 1, y, y + h - 1, COL_WELL_LIGHT);
    }
}
