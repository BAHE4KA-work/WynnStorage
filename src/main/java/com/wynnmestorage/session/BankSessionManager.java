package com.wynnmestorage.session;

import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.bank.BankPageParser;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.guided.GuidedActionController;
import com.wynnmestorage.guided.GuidedOverlayRenderer;
import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.SlotRef;
import com.wynnmestorage.storage.BankCacheStorage;
import com.wynnmestorage.transfer.CompactionPlanner;
import com.wynnmestorage.transfer.TransferStepPlanner;
import com.wynnmestorage.transfer.TransferStepPlanner.ClickAction;
import com.wynnmestorage.ui.BuildEquipScreen;
import com.wynnmestorage.ui.WynnMeStorageScreen;
import com.wynnmestorage.util.Loc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side controller for the active Wynncraft Account/Character Bank session.
 * Handles screen interception, automatic full-bank page scanning, live snapshot updates,
 * and queued multi-page Take/Deposit/Quick-Stash/Bank-Switch operations.
 */
public final class BankSessionManager {
    private static final long PAGE_TIMEOUT_MS = 1250L;
    private static final long INITIAL_CONTENT_TIMEOUT_MS = 2500L;
    private static final long SET_SLOT_SETTLE_MS = 110L;
    private static final int MAX_RETRIES_PER_PAGE = 2;

    private static final BankSessionManager INSTANCE = new BankSessionManager();

    public enum State {
        IDLE,
        SCANNING,
        EXECUTING_TRANSFER,
        COMPACTING,
        SWITCHING_BANK,
        QUICK_STASHING
    }

    public enum TransferMode {
        TAKE,
        DEPOSIT
    }

    private static final class TransferJob {
        final TransferMode mode;
        final ItemStack template;
        final String displayName;
        final int requested; // Integer.MAX_VALUE for "All"
        final int preferredPlayerSlot; // -1 if any matching player slot
        final boolean freeMainInvOnly; // true for build gear stashing (skip slots 54..58)
        int remaining;
        int transferred;
        int pendingChunkExpected;
        int pendingSourceSlot;
        int pendingSourceCountBefore;
        boolean awaitingSequenceSettle;
        long sequenceFinishedAtMs;

        TransferJob(TransferMode mode, ItemStack template, int requested, int preferredPlayerSlot) {
            this(mode, template, requested, preferredPlayerSlot, false);
        }

        TransferJob(
                TransferMode mode,
                ItemStack template,
                int requested,
                int preferredPlayerSlot,
                boolean freeMainInvOnly) {
            this.mode = mode;
            this.template = template.copyWithCount(1);
            this.displayName = ItemClassifier.classify(template).plainName();
            this.requested = requested;
            this.remaining = requested;
            this.preferredPlayerSlot = preferredPlayerSlot;
            this.freeMainInvOnly = freeMainInvOnly;
        }

        boolean isAll() {
            return requested == Integer.MAX_VALUE;
        }
    }

    private ChestMenu activeMenu;
    private Component originalTitle;
    private StorageType storageType;
    private final BankIndex bankIndex = new BankIndex();
    private final GuidedActionController guidedController = new GuidedActionController();
    private BankPageParser.PageInfo currentPageInfo =
            new BankPageParser.PageInfo(1, false, false, true, java.util.Map.of());

    // Persistent disk cache tracking & guided auto-completion timer
    private long lastSavedCacheRevision = -1L;
    private long lastCacheSaveMs = 0L;
    private long guidedCompletedAtMs = 0L;

    private State state = State.IDLE;
    private boolean receivedInitialContent = false;
    private long sessionOpenedAtMs = 0L;

    // Navigation & scan timing state
    private boolean checkReturnToPage1AfterFirstContent = false;
    private boolean scanReturningToPage1 = false;
    private boolean awaitingPageChange = false;
    private int pageBeforeNavClick = 1;
    private int expectedNavTargetPage = 1;
    private long navClickSentAtMs = 0L;
    private int navRetries = 0;
    private long lastClickTimeMs = 0L;

    // SetSlot-only page update settle tracker
    private boolean pendingSetSlotSettle = false;
    private long lastSetSlotNavMs = 0L;

    private static final class CompactionJob {
        final int maxSteps;
        int stepsExecuted;
        int slotsFreed;
        int activeBufferSlot = -1;
        ItemStack bufferedTemplate = ItemStack.EMPTY;
        int pendingVerifySlot = -1;
        int pendingVerifyCountBefore = 0;
        boolean pendingFreesSlotOnEmpty = false;
        boolean pendingConsumesEmptyBankSlot = false;
        boolean awaitingSequenceSettle = false;
        long sequenceFinishedAtMs = 0L;

        CompactionJob(int initialFreeable) {
            this.maxSteps = Math.max(20, initialFreeable * 8 + 20);
        }
    }

    // Transfer & compaction execution state
    private TransferJob activeJob;
    private final Deque<TransferJob> queuedBatchJobs = new ArrayDeque<>();
    private Runnable batchCompleteCallback = null;
    private int batchTotalCount = 0;
    private int batchCompletedCount = 0;
    private boolean returnToBuildsAfterGuide = false;
    private String guidedReturnBuildName = null;
    private CompactionJob activeCompaction;
    private final Deque<ClickAction> pendingClicks = new ArrayDeque<>();
    private long stateActionStartedAtMs = 0L;

    // UI switching guards (so switching Vanilla <-> ME does not close the server container)
    private boolean switchingUiView = false;
    private boolean preferVanillaForCurrentContainer = false;

    // Status message for UI banner
    private String statusMessage = "";
    private boolean statusIsError = false;

    private BankSessionManager() {}

    public static BankSessionManager get() {
        return INSTANCE;
    }

    public boolean isSessionActive() {
        return activeMenu != null && storageType != null;
    }

    public ChestMenu activeMenu() {
        return activeMenu;
    }

    public Component originalTitle() {
        return originalTitle;
    }

    public StorageType storageType() {
        return storageType;
    }

    public BankIndex bankIndex() {
        return bankIndex;
    }

    public GuidedActionController guidedController() {
        return guidedController;
    }

    public State state() {
        return state;
    }

    public boolean isBusy() {
        return state != State.IDLE;
    }

    public int currentPage() {
        return currentPageInfo.currentPage();
    }

    public BankPageParser.PageInfo currentPageInfo() {
        return currentPageInfo;
    }

    public String statusMessage() {
        return statusMessage;
    }

    public boolean isStatusError() {
        return statusIsError;
    }

    public boolean isSwitchingUiView() {
        return switchingUiView;
    }

    public boolean isAwaitingPageSettle() {
        return awaitingPageChange || pendingSetSlotSettle;
    }

    /**
     * Immediately synchronizes the live ChestMenu page (slots 0..44) into BankIndex
     * when idle/guided so client-predicted manual clicks reflect on the very next frame
     * without waiting for a page change or SetSlot packet.
     */
    public void syncLivePageIfIdle() {
        if (!isSessionActive() || !receivedInitialContent || awaitingPageChange || pendingSetSlotSettle) {
            return;
        }
        if (state != State.IDLE) {
            return;
        }
        refreshPageInfoFromLiveMenu();
        int curPage = currentPageInfo.currentPage();
        bankIndex.updatePageIfChanged(curPage, activeMenu.getItems());
        if (currentPageInfo.isLastUnlockedPage()) {
            bankIndex.setKnownUnlockedPages(curPage);
        }
    }

    /**
     * Called by GuiMixin when Minecraft tries to open a Screen.
     * If it is a Wynncraft Account/Character Bank ContainerScreen, starts/updates the bank session
     * and optionally replaces it with WynnMeStorageScreen.
     */
    public Screen interceptSetScreen(Screen incoming) {
        if (switchingUiView) {
            return incoming;
        }
        if (incoming instanceof ContainerScreen containerScreen) {
            ChestMenu menu = containerScreen.getMenu();
            if (menu.getRowCount() == 6) {
                Optional<StorageType> detected =
                        StorageType.detectFromTitle(containerScreen.getTitle().getString());
                if (detected.isPresent()) {
                    StorageType type = detected.get();
                    boolean isNewSession = activeMenu == null
                            || activeMenu.containerId != menu.containerId
                            || storageType != type;

                    if (isNewSession) {
                        beginSession(menu, containerScreen.getTitle(), type);
                    }

                    if (!preferVanillaForCurrentContainer && ModConfig.get().enabledByDefault) {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc.player != null) {
                            return new WynnMeStorageScreen(
                                    menu, mc.player.getInventory(), containerScreen.getTitle(), type);
                        }
                    }
                    return incoming;
                }
            }
        }

        // Opening any unrelated screen (or null) ends our session tracking if container was closed
        if (incoming == null
                || (!(incoming instanceof WynnMeStorageScreen) && !(incoming instanceof BuildEquipScreen))) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || activeMenu == null || mc.player.containerMenu != activeMenu) {
                resetSession();
            }
        }
        return incoming;
    }

    private void beginSession(ChestMenu menu, Component title, StorageType type) {
        this.activeMenu = menu;
        this.originalTitle = title;
        this.storageType = type;
        this.preferVanillaForCurrentContainer = false;
        this.bankIndex.clear();
        this.guidedController.cancel();
        this.receivedInitialContent = false;
        this.sessionOpenedAtMs = System.currentTimeMillis();
        this.pendingClicks.clear();
        this.activeJob = null;
        this.queuedBatchJobs.clear();
        this.batchCompleteCallback = null;
        this.batchTotalCount = 0;
        this.batchCompletedCount = 0;
        this.returnToBuildsAfterGuide = false;
        this.guidedReturnBuildName = null;
        this.activeCompaction = null;
        this.awaitingPageChange = false;
        this.pendingSetSlotSettle = false;
        this.navRetries = 0;

        // Restore persistent disk cache for this bank type immediately
        int cachedPagesLoaded = 0;
        Minecraft mc = Minecraft.getInstance();
        if (ModConfig.get().cacheEnabled && mc.level != null) {
            BankCacheStorage.LoadedCache cached = BankCacheStorage.load(type, mc.level.registryAccess());
            if (cached != null) {
                this.bankIndex.loadCachedPages(cached.pages(), cached.knownUnlockedPages());
                this.lastSavedCacheRevision = this.bankIndex.revision();
                cachedPagesLoaded = this.bankIndex.scannedPageCount();
            }
        }

        refreshPageInfoFromLiveMenu();

        if (!ModConfig.get().manualGuidedMode && ModConfig.get().autoScanOnOpen) {
            startFullScanInternal(true);
        } else {
            this.state = State.IDLE;
            if (cachedPagesLoaded > 0) {
                setStatus(
                        ModConfig.get().manualGuidedMode
                                ? Loc.trOr(
                                        "wynnmestorage.status.cache_loaded_guide",
                                        "Cache: %s pg. • Manual guide",
                                        cachedPagesLoaded)
                                : Loc.trOr("wynnmestorage.status.cache_loaded", "Cache: %s pg.", cachedPagesLoaded),
                        false);
            } else {
                setStatus(
                        ModConfig.get().manualGuidedMode
                                ? Loc.trOr(
                                        "wynnmestorage.status.ready_guide",
                                        "%s (click Guide to walk pages)",
                                        type.displayName())
                                : Loc.trOr(
                                        "wynnmestorage.status.ready_sync",
                                        "%s (click Sync to scan)",
                                        type.displayName()),
                        false);
            }
        }
    }

    public void switchToVanillaScreen() {
        switchToVanillaScreen(true);
    }

    private void switchToVanillaScreen(boolean cancelGuide) {
        Minecraft mc = Minecraft.getInstance();
        if (!isSessionActive() || mc.player == null) {
            return;
        }
        if (cancelGuide) {
            guidedController.cancel();
            cancelActiveOperation(Loc.trOr("wynnmestorage.status.switched_vanilla", "Switched to standard interface"));
        } else {
            cancelActiveOperation(null);
        }
        preferVanillaForCurrentContainer = true;
        switchingUiView = true;
        try {
            mc.gui.setScreen(new ContainerScreen(activeMenu, mc.player.getInventory(), originalTitle));
        } finally {
            switchingUiView = false;
        }
    }

    public void switchToMeScreen(ContainerScreen vanillaScreen) {
        Minecraft mc = Minecraft.getInstance();
        if (vanillaScreen == null || mc.player == null) {
            return;
        }
        if (guidedController.isActive()) {
            GuidedActionController.Guidance g = guidedController.currentGuidance();
            if (g != null && g.completed()) {
                setStatus(g.instructionText(), g.isWarning());
            }
            guidedController.cancel();
        }
        saveCacheNowIfDirty();
        ChestMenu menu = vanillaScreen.getMenu();
        Optional<StorageType> detected = StorageType.detectFromTitle(vanillaScreen.getTitle().getString());
        if (detected.isEmpty()) {
            return;
        }
        if (activeMenu == null || activeMenu.containerId != menu.containerId || storageType != detected.get()) {
            beginSession(menu, vanillaScreen.getTitle(), detected.get());
            // Already open in vanilla, so slots are already populated
            this.receivedInitialContent = true;
            refreshPageInfoFromLiveMenu();
            this.bankIndex.updatePage(currentPageInfo.currentPage(), menu.getItems());
        } else {
            this.receivedInitialContent = true;
            refreshPageInfoFromLiveMenu();
            this.bankIndex.updatePage(currentPageInfo.currentPage(), menu.getItems());
        }

        preferVanillaForCurrentContainer = false;
        switchingUiView = true;
        try {
            mc.gui.setScreen(new WynnMeStorageScreen(
                    activeMenu, mc.player.getInventory(), originalTitle, storageType));
        } finally {
            switchingUiView = false;
        }
    }

    /**
     * Opens the dedicated Build Auto-Equip screen while keeping the active Bank container session open.
     */
    public void openBuildsFromBank(String preselectedBuildName) {
        Minecraft mc = Minecraft.getInstance();
        if (!isSessionActive() || mc.player == null) {
            mc.gui.setScreen(new BuildEquipScreen(null, preselectedBuildName));
            return;
        }
        saveCacheNowIfDirty();
        switchingUiView = true;
        try {
            mc.gui.setScreen(new BuildEquipScreen(null, preselectedBuildName, true));
        } finally {
            switchingUiView = false;
        }
    }

    /**
     * Returns from BuildEquipScreen back to WynnMeStorageScreen without closing the open Bank container.
     */
    public void returnToMeFromBuilds() {
        Minecraft mc = Minecraft.getInstance();
        if (!isSessionActive() || mc.player == null) {
            mc.gui.setScreen(null);
            return;
        }
        preferVanillaForCurrentContainer = false;
        switchingUiView = true;
        try {
            mc.gui.setScreen(new WynnMeStorageScreen(
                    activeMenu, mc.player.getInventory(), originalTitle, storageType));
        } finally {
            switchingUiView = false;
        }
    }

    /**
     * Withdraws a batch of build gear items (1 each) from the currently open Bank into player inventory.
     * Respects safe Guided Mode by default and executes sequentially in Auto Mode.
     */
    public void requestTakeBatch(List<ItemStack> templates, String returnBuildName, Runnable onAutoComplete) {
        if (!isSessionActive() || templates == null || templates.isEmpty()) {
            return;
        }
        List<ItemStack> clean = new ArrayList<>();
        for (ItemStack s : templates) {
            if (s != null && !s.isEmpty()) {
                clean.add(s.copyWithCount(1));
            }
        }
        if (clean.isEmpty()) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            guidedCompletedAtMs = 0L;
            returnToBuildsAfterGuide = true;
            guidedReturnBuildName = returnBuildName;
            guidedController.startTakeBatch(clean, activeMenu);
            switchToVanillaScreen(false);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait_stop", "Wait for current operation to finish or click Stop"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        this.queuedBatchJobs.clear();
        for (ItemStack item : clean) {
            this.queuedBatchJobs.addLast(new TransferJob(TransferMode.TAKE, item, 1, -1, false));
        }
        this.batchTotalCount = clean.size();
        this.batchCompletedCount = 0;
        this.batchCompleteCallback = onAutoComplete;
        this.activeJob = this.queuedBatchJobs.pollFirst();
        this.pendingClicks.clear();
        this.awaitingPageChange = false;
        this.navRetries = 0;
        this.state = State.EXECUTING_TRANSFER;
        setStatus(
                Loc.trOr(
                        "wynnmestorage.builds.status.bank_pulling",
                        "Pulling build gear from bank (1/%s): %s...",
                        batchTotalCount,
                        activeJob.displayName),
                false);
    }

    /**
     * Stashes a batch of replaced gear items from free main inventory (slots 59..80) back into the open Bank.
     */
    public void requestDepositBatch(List<ItemStack> templates, String returnBuildName, Runnable onAutoComplete) {
        if (!isSessionActive() || templates == null || templates.isEmpty()) {
            return;
        }
        List<ItemStack> clean = new ArrayList<>();
        for (ItemStack s : templates) {
            if (s != null && !s.isEmpty() && !ItemClassifier.classify(s).protectedUiItem()) {
                clean.add(s.copyWithCount(1));
            }
        }
        if (clean.isEmpty()) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            guidedCompletedAtMs = 0L;
            returnToBuildsAfterGuide = true;
            guidedReturnBuildName = returnBuildName;
            guidedController.startDepositBatch(clean, activeMenu);
            switchToVanillaScreen(false);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait_stop", "Wait for current operation to finish or click Stop"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        this.queuedBatchJobs.clear();
        for (ItemStack item : clean) {
            this.queuedBatchJobs.addLast(new TransferJob(TransferMode.DEPOSIT, item, 1, -1, true));
        }
        this.batchTotalCount = clean.size();
        this.batchCompletedCount = 0;
        this.batchCompleteCallback = onAutoComplete;
        this.activeJob = this.queuedBatchJobs.pollFirst();
        this.pendingClicks.clear();
        this.awaitingPageChange = false;
        this.navRetries = 0;
        this.state = State.EXECUTING_TRANSFER;
        setStatus(
                Loc.trOr(
                        "wynnmestorage.builds.status.bank_stashing",
                        "Stashing old gear into bank (1/%s): %s...",
                        batchTotalCount,
                        activeJob.displayName),
                false);
    }

    public void requestResync() {
        if (!isSessionActive()) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            refreshPageInfoFromLiveMenu();
            bankIndex.updatePage(currentPageInfo.currentPage(), activeMenu.getItems());
            guidedCompletedAtMs = 0L;
            guidedController.startManualScan(currentPageInfo.currentPage());
            switchToVanillaScreen(false);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        startFullScanInternal(false);
    }

    private void startFullScanInternal(boolean waitingInitialPacket) {
        this.pendingClicks.clear();
        this.activeJob = null;
        this.activeCompaction = null;
        this.awaitingPageChange = false;
        this.pendingSetSlotSettle = false;
        this.navRetries = 0;
        this.bankIndex.clear();
        this.state = State.SCANNING;
        if (!waitingInitialPacket) {
            this.receivedInitialContent = true;
            refreshPageInfoFromLiveMenu();
            this.checkReturnToPage1AfterFirstContent = false;
            this.scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        } else {
            this.checkReturnToPage1AfterFirstContent = true;
            this.scanReturningToPage1 = false;
        }
        setStatus(Loc.trOr("wynnmestorage.status.syncing", "Syncing pages..."), false);
    }

    public void cancelActiveOperation(String reason) {
        boolean hadBuffer = activeCompaction != null && activeCompaction.activeBufferSlot != -1;
        this.pendingClicks.clear();
        this.activeJob = null;
        this.queuedBatchJobs.clear();
        this.batchCompleteCallback = null;
        this.batchTotalCount = 0;
        this.batchCompletedCount = 0;
        this.activeCompaction = null;
        this.awaitingPageChange = false;
        this.pendingSetSlotSettle = false;
        this.state = State.IDLE;
        if (reason != null && !reason.isEmpty()) {
            setStatus(
                    hadBuffer
                            ? Loc.trOr("wynnmestorage.status.stopped_buffer", "%s (stack left in inventory)", reason)
                            : reason,
                    false);
        }
    }

    public void requestCompactBank() {
        if (!isSessionActive()) {
            return;
        }
        int freeable = CompactionPlanner.totalFreeableSlots(bankIndex);
        if (freeable <= 0) {
            setStatus(Loc.trOr("wynnmestorage.status.compact_already", "All stacks are already maximally merged"), false);
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            guidedCompletedAtMs = 0L;
            guidedController.startCompact(bankIndex.totalUsedSlots());
            switchToVanillaScreen(false);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait_stop", "Wait for current operation to finish or click Stop"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        this.pendingClicks.clear();
        this.activeJob = null;
        this.activeCompaction = new CompactionJob(freeable);
        this.awaitingPageChange = false;
        this.navRetries = 0;
        this.state = State.COMPACTING;
        setStatus(Loc.trOr("wynnmestorage.status.compact_start", "Compacting stacks (can free %s slots)...", freeable), false);
    }

    public void requestTake(ItemStack template, int amount) {
        if (!isSessionActive() || template == null || template.isEmpty() || amount <= 0) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            guidedCompletedAtMs = 0L;
            guidedController.startTake(template, amount, countMatchingInPlayerInventory(template));
            switchToVanillaScreen(false);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait_stop", "Wait for current operation to finish or click Stop"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        this.activeJob = new TransferJob(TransferMode.TAKE, template, amount, -1);
        this.pendingClicks.clear();
        this.awaitingPageChange = false;
        this.navRetries = 0;
        this.state = State.EXECUTING_TRANSFER;
        String label = amount == Integer.MAX_VALUE
                ? Loc.trOr("wynnmestorage.common.all_lower", "all")
                : String.valueOf(amount);
        setStatus(Loc.trOr("wynnmestorage.status.taking_start", "Taking (%s): %s...", label, activeJob.displayName), false);
    }

    public void requestDeposit(ItemStack template, int amount, int preferredPlayerSlot) {
        if (!isSessionActive() || template == null || template.isEmpty() || amount <= 0) {
            return;
        }
        if (ItemClassifier.classify(template).protectedUiItem()) {
            setStatus(Loc.trOr("wynnmestorage.status.protected_item", "This Wynncraft system item cannot be deposited"), true);
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            guidedCompletedAtMs = 0L;
            guidedController.startDeposit(
                    template, amount, preferredPlayerSlot, countMatchingInPlayerInventory(template));
            switchToVanillaScreen(false);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait_stop", "Wait for current operation to finish or click Stop"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        this.activeJob = new TransferJob(TransferMode.DEPOSIT, template, amount, preferredPlayerSlot);
        this.pendingClicks.clear();
        this.awaitingPageChange = false;
        this.navRetries = 0;
        this.state = State.EXECUTING_TRANSFER;
        String label = amount == Integer.MAX_VALUE
                ? Loc.trOr("wynnmestorage.common.all_lower", "all")
                : String.valueOf(amount);
        setStatus(Loc.trOr("wynnmestorage.status.depositing_start", "Depositing (%s): %s...", label, activeJob.displayName), false);
    }

    public void requestQuickStash() {
        Minecraft mc = Minecraft.getInstance();
        if (!isSessionActive() || mc.gameMode == null || mc.player == null) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.quick_stash_manual",
                            "In manual mode, click Quick Stash in the standard bank UI"),
                    false);
            switchToVanillaScreen(true);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait", "Wait for current operation to finish"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        mc.gameMode.handleContainerInput(
                activeMenu.containerId,
                StorageType.QUICK_STASH_SLOT,
                0,
                ContainerInput.PICKUP,
                mc.player);
        this.lastClickTimeMs = System.currentTimeMillis();
        this.stateActionStartedAtMs = this.lastClickTimeMs;
        this.state = State.QUICK_STASHING;
        setStatus(Loc.trOr("wynnmestorage.status.quick_stash_running", "Quick Stash..."), false);
    }

    public void requestToggleBankType() {
        Minecraft mc = Minecraft.getInstance();
        if (!isSessionActive() || mc.gameMode == null || mc.player == null) {
            return;
        }
        if (ModConfig.get().manualGuidedMode) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.switch_bank_manual",
                            "In manual mode, switch bank using the bottom chest button"),
                    false);
            switchToVanillaScreen(true);
            return;
        }
        if (isBusy()) {
            setStatus(Loc.trOr("wynnmestorage.status.busy_wait", "Wait for current operation to finish"), true);
            return;
        }
        if (!ensureEmptyCursor()) {
            return;
        }
        mc.gameMode.handleContainerInput(
                activeMenu.containerId,
                StorageType.TOGGLE_BANK_TYPE_SLOT,
                0,
                ContainerInput.PICKUP,
                mc.player);
        this.lastClickTimeMs = System.currentTimeMillis();
        this.stateActionStartedAtMs = this.lastClickTimeMs;
        this.state = State.SWITCHING_BANK;
        setStatus(
                Loc.trOr("wynnmestorage.status.switch_bank_running", "Switching to %s...", storageType.opposite().displayName()),
                false);
    }

    public void onContainerContent(ClientboundContainerSetContentPacket packet) {
        if (!isSessionActive() || packet.containerId() != activeMenu.containerId) {
            return;
        }
        long now = System.currentTimeMillis();
        this.receivedInitialContent = true;
        this.pendingSetSlotSettle = false;

        int prevPage = currentPageInfo.currentPage();
        refreshPageInfoFromLiveMenu();
        int newPage = currentPageInfo.currentPage();

        // If switching bank in-place (without a new OpenScreen packet)
        if (state == State.SWITCHING_BANK) {
            this.storageType = this.storageType.opposite();
            refreshPageInfoFromLiveMenu();
            startFullScanInternal(false);
            return;
        }

        if (state == State.QUICK_STASHING) {
            this.bankIndex.updatePage(newPage, activeMenu.getItems());
            startFullScanInternal(false);
            return;
        }

        // Snapshot current page (unless we're mid-transition waiting for another page to arrive and this is still old)
        if (!awaitingPageChange || newPage != pageBeforeNavClick || newPage == expectedNavTargetPage) {
            this.bankIndex.updatePage(newPage, activeMenu.getItems());
            if (currentPageInfo.isLastUnlockedPage()) {
                this.bankIndex.setKnownUnlockedPages(newPage);
            }
            if (awaitingPageChange && (newPage == expectedNavTargetPage || newPage != pageBeforeNavClick)) {
                this.awaitingPageChange = false;
                this.navRetries = 0;
            }
        }
        if (prevPage != newPage) {
            this.lastClickTimeMs = Math.max(this.lastClickTimeMs, now - ModConfig.get().scanClickDelayMs / 2);
        }
    }

    public void onContainerSetSlot(ClientboundContainerSetSlotPacket packet) {
        if (!isSessionActive() || packet.getContainerId() != activeMenu.containerId) {
            return;
        }
        int slot = packet.getSlot();
        long now = System.currentTimeMillis();

        if (slot == StorageType.PREV_PAGE_SLOT || slot == StorageType.NEXT_PAGE_SLOT) {
            refreshPageInfoFromLiveMenu();
            this.pendingSetSlotSettle = true;
            this.lastSetSlotNavMs = now;
            return;
        }

        if (slot >= 0 && slot < StorageType.STORAGE_SLOT_COUNT) {
            if (pendingSetSlotSettle) {
                // Extend settle window slightly while item slots stream in
                this.lastSetSlotNavMs = now;
            } else if (!awaitingPageChange && state == State.IDLE) {
                this.bankIndex.updateSingleSlot(currentPageInfo.currentPage(), slot, packet.getItem());
            }
        }
    }

    public void onContainerClose(ClientboundContainerClosePacket packet) {
        if (activeMenu != null && packet.getContainerId() == activeMenu.containerId) {
            resetSession();
        }
    }

    public void onScreenClosedByUser() {
        if (!switchingUiView) {
            resetSession();
        }
    }

    private void resetSession() {
        saveCacheNowIfDirty();
        this.guidedController.cancel();
        this.activeMenu = null;
        this.originalTitle = null;
        this.storageType = null;
        this.state = State.IDLE;
        this.activeJob = null;
        this.queuedBatchJobs.clear();
        this.batchCompleteCallback = null;
        this.batchTotalCount = 0;
        this.batchCompletedCount = 0;
        this.returnToBuildsAfterGuide = false;
        this.guidedReturnBuildName = null;
        this.activeCompaction = null;
        this.pendingClicks.clear();
        this.awaitingPageChange = false;
        this.pendingSetSlotSettle = false;
        this.preferVanillaForCurrentContainer = false;
    }

    public void saveCacheNowIfDirty() {
        if (!ModConfig.get().cacheEnabled || storageType == null || bankIndex.scannedPageCount() == 0) {
            return;
        }
        if (bankIndex.revision() == lastSavedCacheRevision) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            BankCacheStorage.save(storageType, bankIndex, mc.level.registryAccess());
            lastSavedCacheRevision = bankIndex.revision();
            lastCacheSaveMs = System.currentTimeMillis();
        }
    }

    public void onClientTick(Minecraft mc) {
        if (!isSessionActive()) {
            return;
        }
        if (mc.player == null || mc.gameMode == null || mc.player.containerMenu != activeMenu) {
            resetSession();
            return;
        }

        long now = System.currentTimeMillis();

        // Settle SetSlot-only page updates (e.g. full inventory / quick jump where server skips SetContent)
        if (pendingSetSlotSettle && now - lastSetSlotNavMs >= SET_SLOT_SETTLE_MS) {
            pendingSetSlotSettle = false;
            receivedInitialContent = true;
            refreshPageInfoFromLiveMenu();
            if (checkReturnToPage1AfterFirstContent) {
            checkReturnToPage1AfterFirstContent = false;
            refreshPageInfoFromLiveMenu();
            scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        }

        int curPage = currentPageInfo.currentPage();
            bankIndex.updatePage(curPage, activeMenu.getItems());
            if (awaitingPageChange && (curPage == expectedNavTargetPage || curPage != pageBeforeNavClick)) {
                awaitingPageChange = false;
                navRetries = 0;
            }
        }

        // Sync client-predicted manual slot edits immediately while idle/guided
        syncLivePageIfIdle();

        // Auto-complete active manual guide when the sequence finishes cleanly
        if (guidedController.isActive() && mc.gui.screen() instanceof ContainerScreen cs) {
            GuidedActionController.Guidance g =
                    guidedController.evaluate(cs.getMenu(), bankIndex, currentPageInfo, storageType);
            if (g != null && g.completed()) {
                if (guidedCompletedAtMs == 0L) {
                    guidedCompletedAtMs = now;
                    saveCacheNowIfDirty();
                    GuidedOverlayRenderer.resetCursorState();
                } else if (now - guidedCompletedAtMs >= 450L) {
                    String doneMsg = g.instructionText();
                    boolean warn = g.isWarning();
                    boolean goBuilds = returnToBuildsAfterGuide;
                    String buildName = guidedReturnBuildName;
                    returnToBuildsAfterGuide = false;
                    guidedReturnBuildName = null;
                    guidedCompletedAtMs = 0L;
                    guidedController.cancel();
                    GuidedOverlayRenderer.resetCursorState();
                    setStatus(doneMsg, warn);
                    if (goBuilds) {
                        openBuildsFromBank(buildName);
                    } else {
                        switchToMeScreen(cs);
                    }
                    return;
                }
            } else {
                guidedCompletedAtMs = 0L;
            }
        } else {
            guidedCompletedAtMs = 0L;
        }

        // Periodic debounced save of passive/active bank cache to disk
        if (ModConfig.get().cacheEnabled
                && bankIndex.revision() != lastSavedCacheRevision
                && now - lastCacheSaveMs >= 1500L) {
            saveCacheNowIfDirty();
        }

        // In manual guided mode, never run automated tick tasks
        if (ModConfig.get().manualGuidedMode) {
            if (state != State.IDLE) {
                state = State.IDLE;
            }
            return;
        }

        switch (state) {
            case IDLE -> {
                // Nothing scheduled
            }
            case SCANNING -> tickScanning(mc, now);
            case EXECUTING_TRANSFER -> tickTransfer(mc, now);
            case COMPACTING -> tickCompacting(mc, now);
            case QUICK_STASHING -> {
                if (now - stateActionStartedAtMs >= 500L) {
                    startFullScanInternal(false);
                }
            }
            case SWITCHING_BANK -> {
                if (now - stateActionStartedAtMs >= 2000L) {
                    setStatus(
                            Loc.trOr("wynnmestorage.status.switch_bank_timeout", "Failed to switch storage (no server response)"),
                            true);
                    state = State.IDLE;
                }
            }
        }
    }

    private void tickScanning(Minecraft mc, long now) {
        if (!receivedInitialContent) {
            if (now - sessionOpenedAtMs >= INITIAL_CONTENT_TIMEOUT_MS) {
                receivedInitialContent = true;
                refreshPageInfoFromLiveMenu();
            } else {
                return;
            }
        }

        if (checkReturnToPage1AfterFirstContent) {
            checkReturnToPage1AfterFirstContent = false;
            refreshPageInfoFromLiveMenu();
            scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        }

        int curPage = currentPageInfo.currentPage();

        // Wait for pending navigation click to settle
        if (awaitingPageChange) {
            if (now - navClickSentAtMs < PAGE_TIMEOUT_MS) {
                return;
            }
            if (navRetries < MAX_RETRIES_PER_PAGE) {
                navRetries++;
                sendNavigationClick(mc, now, expectedNavTargetPage);
                return;
            }
            // Server stopped advancing — treat current page as the last unlocked page
            awaitingPageChange = false;
            bankIndex.updatePage(curPage, activeMenu.getItems());
            bankIndex.setKnownUnlockedPages(curPage);
            state = State.IDLE;
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.sync_done_partial",
                            "Sync finished: %s pg., %s slots",
                            bankIndex.scannedPageCount(),
                            bankIndex.totalUsedSlots()),
                    false);
            return;
        }

        // Phase 1: if started on page > 1, navigate back to page 1 first
        if (scanReturningToPage1) {
            if (curPage <= 1) {
                scanReturningToPage1 = false;
            } else {
                if (now - lastClickTimeMs < ModConfig.get().scanClickDelayMs) {
                    return;
                }
                setStatus(
                        Loc.trOr("wynnmestorage.status.sync_returning_p1", "Returning to page 1 (currently pg. %s)...", curPage),
                        false);
                sendNavigationClick(mc, now, 1);
                return;
            }
        }

        // Phase 2: record current page and advance forward until last unlocked page
        bankIndex.updatePage(curPage, activeMenu.getItems());

        if (!currentPageInfo.hasNextUnlockedPage()
                || currentPageInfo.isLastUnlockedPage()
                || curPage >= storageType.maxPages()) {
            bankIndex.setKnownUnlockedPages(curPage);
            state = State.IDLE;
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.sync_done",
                            "Done: %s pg., %s/%s slots",
                            bankIndex.scannedPageCount(),
                            bankIndex.totalUsedSlots(),
                            bankIndex.totalCapacitySlots()),
                    false);
            return;
        }

        if (now - lastClickTimeMs < ModConfig.get().scanClickDelayMs) {
            return;
        }

        int nextPage = curPage + 1;
        setStatus(
                Loc.trOr(
                        "wynnmestorage.status.scanning_page",
                        "Scanning: pg. %s → %s (%s items)",
                        curPage,
                        nextPage,
                        bankIndex.totalItemCount()),
                false);
        sendNavigationClick(mc, now, nextPage);
    }

    private void tickTransfer(Minecraft mc, long now) {
        if (activeJob == null) {
            state = State.IDLE;
            return;
        }

        int actionDelay = ModConfig.get().actionClickDelayMs;

        // 1. Drain queued low-level click actions (for partial stack split / explicit place)
        if (!pendingClicks.isEmpty()) {
            if (now - lastClickTimeMs < actionDelay) {
                return;
            }
            ClickAction next = pendingClicks.pollFirst();
            mc.gameMode.handleContainerInput(
                    activeMenu.containerId, next.slotIndex(), next.button(), next.input(), mc.player);
            lastClickTimeMs = now;
            if (pendingClicks.isEmpty()) {
                activeJob.awaitingSequenceSettle = true;
                activeJob.sequenceFinishedAtMs = now;
            }
            return;
        }

        // 2. Brief settle after a click sequence completes so live menu reflects final counts
        if (activeJob.awaitingSequenceSettle) {
            if (now - activeJob.sequenceFinishedAtMs < Math.max(actionDelay, 90)) {
                return;
            }
            activeJob.awaitingSequenceSettle = false;
            int afterCount = countSlotMatching(activeJob.pendingSourceSlot, activeJob.template);
            int actualMoved = Math.max(0, activeJob.pendingSourceCountBefore - afterCount);
            if (actualMoved == 0) {
                // Fallback if server lagged or slot did not move
                bankIndex.updatePage(currentPageInfo.currentPage(), activeMenu.getItems());
                finishTransferJob(
                        activeJob.transferred > 0
                                ? Loc.trOr(
                                        "wynnmestorage.status.transfer_partial",
                                        "Partially done: %s × %s",
                                        activeJob.transferred,
                                        activeJob.displayName)
                                : Loc.trOr(
                                        "wynnmestorage.status.transfer_rejected",
                                        "Failed to move item (server rejected click)"),
                        activeJob.transferred == 0);
                return;
            }
            activeJob.transferred += actualMoved;
            if (!activeJob.isAll()) {
                activeJob.remaining = Math.max(0, activeJob.remaining - actualMoved);
            }
            bankIndex.updatePage(currentPageInfo.currentPage(), activeMenu.getItems());

            if (!activeJob.isAll() && activeJob.remaining <= 0) {
                String doneMsg = activeJob.mode == TransferMode.TAKE
                        ? Loc.trOr(
                                "wynnmestorage.status.transfer_took",
                                "Took %s × %s",
                                activeJob.transferred,
                                activeJob.displayName)
                        : Loc.trOr(
                                "wynnmestorage.status.transfer_deposited",
                                "Deposited %s × %s",
                                activeJob.transferred,
                                activeJob.displayName);
                finishTransferJob(doneMsg, false);
                return;
            }
        }

        // 3. Wait for page navigation if moving between pages
        if (awaitingPageChange) {
            if (now - navClickSentAtMs < PAGE_TIMEOUT_MS) {
                return;
            }
            if (navRetries < MAX_RETRIES_PER_PAGE) {
                navRetries++;
                sendNavigationClick(mc, now, expectedNavTargetPage);
                return;
            }
            finishTransferJob(
                    Loc.trOr("wynnmestorage.status.nav_timeout", "Timed out navigating to page %s", expectedNavTargetPage),
                    true);
            return;
        }

        // 4. Cursor safety check before starting next chunk
        if (!activeMenu.getCarried().isEmpty()) {
            finishTransferJob(
                    Loc.trOr("wynnmestorage.status.cursor_stopped", "Operation stopped: item on cursor"), true);
            return;
        }

        if (now - lastClickTimeMs < actionDelay) {
            return;
        }

        if (activeJob.mode == TransferMode.TAKE) {
            planNextTakeChunk(mc, now);
        } else {
            planNextDepositChunk(mc, now);
        }
    }

    private void planNextTakeChunk(Minecraft mc, long now) {
        List<SlotRef> locations = bankIndex.findMatchingLocations(activeJob.template);
        if (locations.isEmpty()) {
            String msg = activeJob.transferred > 0
                    ? Loc.trOr(
                            "wynnmestorage.status.transfer_took",
                            "Took %s × %s",
                            activeJob.transferred,
                            activeJob.displayName)
                    : Loc.trOr("wynnmestorage.status.item_not_found", "Item not found in storage");
            finishTransferJob(msg, activeJob.transferred == 0);
            return;
        }

        if (checkReturnToPage1AfterFirstContent) {
            checkReturnToPage1AfterFirstContent = false;
            refreshPageInfoFromLiveMenu();
            scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        }

        int curPage = currentPageInfo.currentPage();
        SlotRef chosen = chooseBestTakeLocation(locations, curPage, activeJob.remaining);

        if (chosen.page() != curPage) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.take_goto_page",
                            "Going to pg. %s (taken %s)...",
                            chosen.page(),
                            activeJob.transferred),
                    false);
            sendNavigationClick(mc, now, chosen.page());
            return;
        }

        // Re-verify live slot on current page
        ItemStack liveSource = activeMenu.getSlot(chosen.slotIndex()).getItem();
        if (liveSource.isEmpty() || !ItemStack.isSameItemSameComponents(liveSource, activeJob.template)) {
            bankIndex.updatePage(curPage, activeMenu.getItems());
            return;
        }

        int maxStack = liveSource.getMaxStackSize();
        int totalInvRoom = computePlayerInventorySpace(activeJob.template, maxStack);
        if (totalInvRoom <= 0) {
            finishTransferJob(
                    Loc.trOr(
                            "wynnmestorage.status.take_inv_full",
                            "Inventory full! Took %s × %s",
                            activeJob.transferred,
                            activeJob.displayName),
                    true);
            return;
        }

        int available = liveSource.getCount();
        int desired = activeJob.isAll() ? available : Math.min(activeJob.remaining, available);

        // Full stack take -> single QUICK_MOVE (1 click, fills partial player stacks + empty slots automatically)
        if (desired == available && totalInvRoom >= available) {
            enqueueTransferClicks(
                    chosen.slotIndex(),
                    available,
                    desired,
                    List.of(ClickAction.quickMove(chosen.slotIndex())));
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.take_progress",
                            "Taking %s (%s)...",
                            activeJob.displayName,
                            activeJob.transferred + desired),
                    false);
            return;
        }

        // Partial take (or limited inventory space): pick best single player slot
        PlayerSlotTarget dest = findBestPlayerDestinationSlot(activeJob.template, maxStack, desired);
        if (dest == null) {
            finishTransferJob(
                    Loc.trOr(
                            "wynnmestorage.status.take_inv_full",
                            "Inventory full! Took %s × %s",
                            activeJob.transferred,
                            activeJob.displayName),
                    true);
            return;
        }

        int chunk = Math.min(desired, dest.freeSpace());
        List<ClickAction> clicks = TransferStepPlanner.planTransfer(
                chosen.slotIndex(), available, dest.slotIndex(), dest.currentCount(), maxStack, chunk, false);

        if (clicks.isEmpty()) {
            finishTransferJob(Loc.trOr("wynnmestorage.status.take_plan_failed", "Failed to plan item withdrawal"), true);
            return;
        }
        enqueueTransferClicks(chosen.slotIndex(), available, chunk, clicks);
        setStatus(
                activeJob.isAll()
                        ? Loc.trOr(
                                "wynnmestorage.status.take_progress",
                                "Taking %s (%s)...",
                                activeJob.displayName,
                                activeJob.transferred + chunk)
                        : Loc.trOr(
                                "wynnmestorage.status.take_progress_of",
                                "Taking %s (%s/%s)...",
                                activeJob.displayName,
                                activeJob.transferred + chunk,
                                activeJob.requested),
                false);
    }

    private void planNextDepositChunk(Minecraft mc, long now) {
        int playerSlot = findBestPlayerSourceSlot(
                activeJob.template, activeJob.preferredPlayerSlot, activeJob.freeMainInvOnly);
        if (playerSlot == -1) {
            String msg = activeJob.transferred > 0
                    ? Loc.trOr(
                            "wynnmestorage.status.transfer_deposited",
                            "Deposited %s × %s",
                            activeJob.transferred,
                            activeJob.displayName)
                    : Loc.trOr("wynnmestorage.status.deposit_none_inv", "No matching items in inventory");
            finishTransferJob(msg, activeJob.transferred == 0);
            return;
        }

        ItemStack livePlayerStack = activeMenu.getSlot(playerSlot).getItem();
        int available = livePlayerStack.getCount();
        int maxStack = livePlayerStack.getMaxStackSize();

        if (checkReturnToPage1AfterFirstContent) {
            checkReturnToPage1AfterFirstContent = false;
            refreshPageInfoFromLiveMenu();
            scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        }

        int curPage = currentPageInfo.currentPage();
        Optional<BankIndex.TargetBankSlot> targetOpt = bankIndex.findBestDepositSlot(activeJob.template, curPage);
        if (targetOpt.isEmpty()) {
            finishTransferJob(
                    Loc.trOr(
                            "wynnmestorage.status.deposit_bank_full",
                            "Storage full! Deposited %s × %s",
                            activeJob.transferred,
                            activeJob.displayName),
                    true);
            return;
        }

        BankIndex.TargetBankSlot target = targetOpt.get();
        if (target.page() != curPage) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.status.deposit_goto_page",
                            "Going to pg. %s to deposit (deposited %s)...",
                            target.page(),
                            activeJob.transferred),
                    false);
            sendNavigationClick(mc, now, target.page());
            return;
        }

        // Re-verify live bank slot
        ItemStack liveBankDest = activeMenu.getSlot(target.slotIndex()).getItem();
        boolean validDest = liveBankDest.isEmpty()
                || (ItemStack.isSameItemSameComponents(liveBankDest, activeJob.template)
                        && liveBankDest.getCount() < maxStack);
        if (!validDest) {
            bankIndex.updatePage(curPage, activeMenu.getItems());
            return;
        }

        int destCount = liveBankDest.isEmpty() ? 0 : liveBankDest.getCount();
        int destSpace = maxStack - destCount;
        int desired = activeJob.isAll() ? available : Math.min(activeJob.remaining, available);
        int chunk = Math.min(desired, destSpace);

        // Always use explicit PICKUP placement into slot 0..44 so items never accidentally touch control row 45..53
        List<ClickAction> clicks = TransferStepPlanner.planTransfer(
                playerSlot, available, target.slotIndex(), destCount, maxStack, chunk, false);

        if (clicks.isEmpty()) {
            finishTransferJob(Loc.trOr("wynnmestorage.status.deposit_plan_failed", "Failed to plan item deposit"), true);
            return;
        }
        enqueueTransferClicks(playerSlot, available, chunk, clicks);
        setStatus(
                activeJob.isAll()
                        ? Loc.trOr(
                                "wynnmestorage.status.deposit_progress",
                                "Depositing %s (%s)...",
                                activeJob.displayName,
                                activeJob.transferred + chunk)
                        : Loc.trOr(
                                "wynnmestorage.status.deposit_progress_of",
                                "Depositing %s (%s/%s)...",
                                activeJob.displayName,
                                activeJob.transferred + chunk,
                                activeJob.requested),
                false);
    }

    private void enqueueTransferClicks(int sourceSlot, int sourceCountBefore, int expectedMove, List<ClickAction> clicks) {
        activeJob.pendingSourceSlot = sourceSlot;
        activeJob.pendingSourceCountBefore = sourceCountBefore;
        activeJob.pendingChunkExpected = expectedMove;
        activeJob.awaitingSequenceSettle = false;
        pendingClicks.clear();
        pendingClicks.addAll(clicks);
    }

    private void finishTransferJob(String message, boolean error) {
        this.pendingClicks.clear();
        TransferJob finished = this.activeJob;
        this.activeJob = null;
        this.awaitingPageChange = false;

        if (!queuedBatchJobs.isEmpty() && (!error || (finished != null && finished.transferred == 0))) {
            batchCompletedCount++;
            this.activeJob = queuedBatchJobs.pollFirst();
            this.navRetries = 0;
            this.state = State.EXECUTING_TRANSFER;
            int stepNum = Math.min(batchTotalCount, batchCompletedCount + 1);
            String msgKey = activeJob.mode == TransferMode.TAKE
                    ? "wynnmestorage.builds.status.bank_pulling"
                    : "wynnmestorage.builds.status.bank_stashing";
            String fallback = activeJob.mode == TransferMode.TAKE
                    ? "Pulling build gear from bank (%s/%s): %s..."
                    : "Stashing old gear into bank (%s/%s): %s...";
            setStatus(Loc.trOr(msgKey, fallback, stepNum, batchTotalCount, activeJob.displayName), false);
            return;
        }

        boolean wasBatch = batchTotalCount > 0;
        int totalDone = batchCompletedCount + (error ? 0 : 1);
        int totalPlanned = batchTotalCount;
        Runnable cb = batchCompleteCallback;
        queuedBatchJobs.clear();
        batchCompleteCallback = null;
        batchTotalCount = 0;
        batchCompletedCount = 0;

        this.state = State.IDLE;
        if (wasBatch && !error) {
            setStatus(
                    Loc.trOr("wynnmestorage.builds.status.bank_batch_done", "Bank batch finished (%s/%s)", totalDone, totalPlanned),
                    false);
        } else {
            setStatus(message, error);
        }
        if (cb != null) {
            cb.run();
        }
    }

    private void finishCompactionJob(String message, boolean error) {
        this.pendingClicks.clear();
        this.activeCompaction = null;
        this.awaitingPageChange = false;
        this.state = State.IDLE;
        setStatus(message, error);
    }

    private void tickCompacting(Minecraft mc, long now) {
        if (activeCompaction == null) {
            state = State.IDLE;
            return;
        }

        int actionDelay = ModConfig.get().actionClickDelayMs;

        // 1. Drain queued low-level click actions
        if (!pendingClicks.isEmpty()) {
            if (now - lastClickTimeMs < actionDelay) {
                return;
            }
            ClickAction next = pendingClicks.pollFirst();
            mc.gameMode.handleContainerInput(
                    activeMenu.containerId, next.slotIndex(), next.button(), next.input(), mc.player);
            lastClickTimeMs = now;
            if (pendingClicks.isEmpty()) {
                activeCompaction.awaitingSequenceSettle = true;
                activeCompaction.sequenceFinishedAtMs = now;
            }
            return;
        }

        // 2. Settle after a merge sequence completes
        if (activeCompaction.awaitingSequenceSettle) {
            if (now - activeCompaction.sequenceFinishedAtMs < Math.max(actionDelay, 95)) {
                return;
            }
            activeCompaction.awaitingSequenceSettle = false;
            int curPage = currentPageInfo.currentPage();
            bankIndex.updatePage(curPage, activeMenu.getItems());

            int verifySlot = activeCompaction.pendingVerifySlot;
            if (verifySlot >= 0 && verifySlot < activeMenu.slots.size()) {
                ItemStack afterStack = activeMenu.getSlot(verifySlot).getItem();
                int afterCount = afterStack.isEmpty() ? 0 : afterStack.getCount();
                if (afterCount == activeCompaction.pendingVerifyCountBefore) {
                    finishCompactionJob(
                            Loc.trOr(
                                    "wynnmestorage.status.compact_rejected",
                                    "Compaction stopped: server rejected click (freed: %s)",
                                    activeCompaction.slotsFreed),
                            true);
                    return;
                }
                if (activeCompaction.pendingFreesSlotOnEmpty && afterCount == 0) {
                    activeCompaction.slotsFreed++;
                }
                if (activeCompaction.pendingConsumesEmptyBankSlot && afterCount == 0) {
                    activeCompaction.slotsFreed = Math.max(0, activeCompaction.slotsFreed - 1);
                }
            }

            if (activeCompaction.activeBufferSlot != -1) {
                ItemStack buf = activeMenu.getSlot(activeCompaction.activeBufferSlot).getItem();
                if (buf.isEmpty()) {
                    activeCompaction.activeBufferSlot = -1;
                    activeCompaction.bufferedTemplate = ItemStack.EMPTY;
                }
            }
            activeCompaction.stepsExecuted++;
        }

        // 3. Wait for page navigation
        if (awaitingPageChange) {
            if (now - navClickSentAtMs < PAGE_TIMEOUT_MS) {
                return;
            }
            if (navRetries < MAX_RETRIES_PER_PAGE) {
                navRetries++;
                sendNavigationClick(mc, now, expectedNavTargetPage);
                return;
            }
            finishCompactionJob(
                    Loc.trOr(
                            "wynnmestorage.status.compact_timeout",
                            "Timed out navigating to pg. %s (freed: %s)",
                            expectedNavTargetPage,
                            activeCompaction.slotsFreed),
                    true);
            return;
        }

        // 4. Cursor & step cap safety checks
        if (!activeMenu.getCarried().isEmpty()) {
            finishCompactionJob(
                    Loc.trOr("wynnmestorage.status.compact_cursor", "Compaction stopped: item on cursor"), true);
            return;
        }
        if (activeCompaction.stepsExecuted >= activeCompaction.maxSteps) {
            finishCompactionJob(
                    Loc.trOr(
                            "wynnmestorage.status.compact_step_limit",
                            "Compaction finished (step limit). Slots freed: %s",
                            activeCompaction.slotsFreed),
                    false);
            return;
        }
        if (now - lastClickTimeMs < actionDelay) {
            return;
        }

        int curPage = currentPageInfo.currentPage();

        // 5. If carrying a cross-page donor stack in player inventory buffer, deposit it into target partial stack(s)
        if (activeCompaction.activeBufferSlot != -1) {
            ItemStack liveBuf = activeMenu.getSlot(activeCompaction.activeBufferSlot).getItem();
            if (liveBuf.isEmpty()) {
                activeCompaction.activeBufferSlot = -1;
                activeCompaction.bufferedTemplate = ItemStack.EMPTY;
            } else {
                int maxStack = liveBuf.getMaxStackSize();
                Optional<CompactionPlanner.TargetPartial> targetOpt = CompactionPlanner.findBestBufferMergeTarget(
                        bankIndex.findMatchingLocations(activeCompaction.bufferedTemplate),
                        maxStack,
                        liveBuf.getCount(),
                        curPage);

                if (targetOpt.isPresent()) {
                    CompactionPlanner.TargetPartial target = targetOpt.get();
                    if (target.page() != curPage) {
                        setStatus(
                                Loc.trOr(
                                        "wynnmestorage.status.compact_page",
                                        "Compacting: pg. %s (freed: %s)...",
                                        target.page(),
                                        activeCompaction.slotsFreed),
                                false);
                        sendNavigationClick(mc, now, target.page());
                        return;
                    }
                    ItemStack liveTarget = activeMenu.getSlot(target.slotIndex()).getItem();
                    if (liveTarget.isEmpty()
                            || !ItemStack.isSameItemSameComponents(liveTarget, activeCompaction.bufferedTemplate)
                            || liveTarget.getCount() >= maxStack) {
                        bankIndex.updatePage(curPage, activeMenu.getItems());
                        return;
                    }
                    List<ClickAction> clicks = CompactionPlanner.planMergeClicks(
                            activeCompaction.activeBufferSlot,
                            liveBuf.getCount(),
                            target.slotIndex(),
                            liveTarget.getCount(),
                            maxStack);
                    enqueueCompactionClicks(activeCompaction.activeBufferSlot, liveBuf.getCount(), false, false, clicks);
                    setStatus(
                            Loc.trOr(
                                    "wynnmestorage.status.compact_merging",
                                    "Merging stack on pg. %s (freed: %s)...",
                                    curPage,
                                    activeCompaction.slotsFreed),
                            false);
                    return;
                }

                // Defensive fallback: return buffered item to an empty bank slot
                Optional<BankIndex.TargetBankSlot> fallbackSlot =
                        bankIndex.findBestDepositSlot(activeCompaction.bufferedTemplate, curPage);
                if (fallbackSlot.isEmpty()) {
                    finishCompactionJob(
                            Loc.trOr("wynnmestorage.status.compact_bank_full", "Bank full: 1 stack left in your inventory"),
                            true);
                    return;
                }
                BankIndex.TargetBankSlot fb = fallbackSlot.get();
                if (fb.page() != curPage) {
                    sendNavigationClick(mc, now, fb.page());
                    return;
                }
                ItemStack liveFb = activeMenu.getSlot(fb.slotIndex()).getItem();
                if (!liveFb.isEmpty()
                        && (!ItemStack.isSameItemSameComponents(liveFb, activeCompaction.bufferedTemplate)
                                || liveFb.getCount() >= maxStack)) {
                    bankIndex.updatePage(curPage, activeMenu.getItems());
                    return;
                }
                int destCount = liveFb.isEmpty() ? 0 : liveFb.getCount();
                List<ClickAction> clicks = CompactionPlanner.planMergeClicks(
                        activeCompaction.activeBufferSlot,
                        liveBuf.getCount(),
                        fb.slotIndex(),
                        destCount,
                        maxStack);
                enqueueCompactionClicks(
                        activeCompaction.activeBufferSlot, liveBuf.getCount(), false, liveFb.isEmpty(), clicks);
                return;
            }
        }

        // 6. Buffer is empty -> plan next compaction step (same-page first, then cross-page via buffer)
        int emptyPlayerSlot = findEmptyPlayerSlot();
        CompactionPlanner.Step step =
                CompactionPlanner.planNextStep(bankIndex, curPage, emptyPlayerSlot != -1);

        switch (step) {
            case CompactionPlanner.Step.Done() -> {
                String msg = activeCompaction.slotsFreed > 0
                        ? Loc.trOr("wynnmestorage.status.compact_done", "Done! Slots freed: %s", activeCompaction.slotsFreed)
                        : Loc.trOr("wynnmestorage.status.compact_already", "All stacks are already maximally merged");
                finishCompactionJob(msg, false);
            }
            case CompactionPlanner.Step.NeedsBufferSlot(int rem) -> finishCompactionJob(
                    Loc.trOr(
                            "wynnmestorage.status.compact_need_slot",
                            "Free 1 inventory slot for %s cross-page merges (freed: %s)",
                            rem,
                            activeCompaction.slotsFreed),
                    true);
            case CompactionPlanner.Step.SamePageMerge m -> {
                if (m.page() != curPage) {
                    setStatus(
                            Loc.trOr(
                                    "wynnmestorage.status.compact_page",
                                    "Compacting: pg. %s (freed: %s)...",
                                    m.page(),
                                    activeCompaction.slotsFreed),
                            false);
                    sendNavigationClick(mc, now, m.page());
                    return;
                }
                ItemStack liveDonor = activeMenu.getSlot(m.donorSlot()).getItem();
                ItemStack liveTarget = activeMenu.getSlot(m.targetSlot()).getItem();
                if (liveDonor.isEmpty()
                        || liveTarget.isEmpty()
                        || !ItemStack.isSameItemSameComponents(liveDonor, m.template())
                        || !ItemStack.isSameItemSameComponents(liveTarget, m.template())
                        || liveTarget.getCount() >= m.maxStack()) {
                    bankIndex.updatePage(curPage, activeMenu.getItems());
                    return;
                }
                List<ClickAction> clicks = CompactionPlanner.planMergeClicks(
                        m.donorSlot(), liveDonor.getCount(), m.targetSlot(), liveTarget.getCount(), m.maxStack());
                enqueueCompactionClicks(m.donorSlot(), liveDonor.getCount(), true, false, clicks);
                setStatus(
                        Loc.trOr(
                                "wynnmestorage.status.compact_page_merge",
                                "Merging on pg. %s (freed: %s)...",
                                curPage,
                                activeCompaction.slotsFreed),
                        false);
            }
            case CompactionPlanner.Step.PullToBuffer pull -> {
                if (pull.donorPage() != curPage) {
                    setStatus(
                            Loc.trOr(
                                    "wynnmestorage.status.compact_page",
                                    "Compacting: pg. %s (freed: %s)...",
                                    pull.donorPage(),
                                    activeCompaction.slotsFreed),
                            false);
                    sendNavigationClick(mc, now, pull.donorPage());
                    return;
                }
                ItemStack liveDonor = activeMenu.getSlot(pull.donorSlot()).getItem();
                ItemStack liveBuf = activeMenu.getSlot(emptyPlayerSlot).getItem();
                if (liveDonor.isEmpty()
                        || !liveBuf.isEmpty()
                        || !ItemStack.isSameItemSameComponents(liveDonor, pull.template())) {
                    bankIndex.updatePage(curPage, activeMenu.getItems());
                    return;
                }
                activeCompaction.activeBufferSlot = emptyPlayerSlot;
                activeCompaction.bufferedTemplate = liveDonor.copyWithCount(1);
                List<ClickAction> clicks = List.of(
                        ClickAction.leftPickup(pull.donorSlot()),
                        ClickAction.leftPickup(emptyPlayerSlot));
                enqueueCompactionClicks(pull.donorSlot(), liveDonor.getCount(), true, false, clicks);
                setStatus(
                        Loc.trOr(
                                "wynnmestorage.status.compact_page_pull",
                                "Moving stack from pg. %s (freed: %s)...",
                                curPage,
                                activeCompaction.slotsFreed),
                        false);
            }
        }
    }

    private void enqueueCompactionClicks(
            int verifySlot,
            int verifyCountBefore,
            boolean freesSlotOnEmpty,
            boolean consumesEmptyBankSlot,
            List<ClickAction> clicks) {
        activeCompaction.pendingVerifySlot = verifySlot;
        activeCompaction.pendingVerifyCountBefore = verifyCountBefore;
        activeCompaction.pendingFreesSlotOnEmpty = freesSlotOnEmpty;
        activeCompaction.pendingConsumesEmptyBankSlot = consumesEmptyBankSlot;
        activeCompaction.awaitingSequenceSettle = false;
        pendingClicks.clear();
        pendingClicks.addAll(clicks);
    }

    private int findEmptyPlayerSlot() {
        if (activeMenu == null) {
            return -1;
        }
        int end = Math.min(StorageType.PLAYER_INV_END, activeMenu.slots.size());
        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            if (activeMenu.getSlot(slot).getItem().isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private void sendNavigationClick(Minecraft mc, long now, int targetPage) {
        BankPageParser.NavStep step = BankPageParser.computeNavigationStep(currentPageInfo, targetPage);
        if (checkReturnToPage1AfterFirstContent) {
            checkReturnToPage1AfterFirstContent = false;
            refreshPageInfoFromLiveMenu();
            scanReturningToPage1 = currentPageInfo.currentPage() > 1;
        }

        int curPage = currentPageInfo.currentPage();
        switch (step) {
            case BankPageParser.NavStep.Arrived() -> {
                awaitingPageChange = false;
            }
            case BankPageParser.NavStep.ClickNext() -> {
                pageBeforeNavClick = curPage;
                expectedNavTargetPage = curPage + 1;
                awaitingPageChange = true;
                navClickSentAtMs = now;
                lastClickTimeMs = now;
                mc.gameMode.handleContainerInput(
                        activeMenu.containerId, StorageType.NEXT_PAGE_SLOT, 0, ContainerInput.PICKUP, mc.player);
            }
            case BankPageParser.NavStep.ClickPrev() -> {
                pageBeforeNavClick = curPage;
                expectedNavTargetPage = Math.max(1, curPage - 1);
                awaitingPageChange = true;
                navClickSentAtMs = now;
                lastClickTimeMs = now;
                mc.gameMode.handleContainerInput(
                        activeMenu.containerId, StorageType.PREV_PAGE_SLOT, 0, ContainerInput.PICKUP, mc.player);
            }
            case BankPageParser.NavStep.QuickJump(int slotIndex, int hotbarButton, int destinationPage) -> {
                pageBeforeNavClick = curPage;
                expectedNavTargetPage = destinationPage;
                awaitingPageChange = true;
                navClickSentAtMs = now;
                lastClickTimeMs = now;
                mc.gameMode.handleContainerInput(
                        activeMenu.containerId, slotIndex, hotbarButton, ContainerInput.SWAP, mc.player);
            }
        }
    }

    private SlotRef chooseBestTakeLocation(List<SlotRef> locations, int currentPage, int remaining) {
        // 1. Prefer slots already on currentPage to avoid page jumps
        List<SlotRef> samePage = locations.stream().filter(s -> s.page() == currentPage).toList();
        List<SlotRef> pool = samePage.isEmpty() ? locations : samePage;

        if (remaining != Integer.MAX_VALUE) {
            // Prefer exact match, then smallest stack >= remaining, then largest available
            return pool.stream()
                    .min(Comparator.comparingInt((SlotRef s) -> s.count() == remaining ? 0 : (s.count() > remaining ? 1 : 2))
                            .thenComparingInt(s -> Math.abs(s.count() - remaining))
                            .thenComparingInt(SlotRef::page)
                            .thenComparingInt(SlotRef::slotIndex))
                    .orElse(pool.getFirst());
        }
        return pool.getFirst();
    }

    public int countMatchingInPlayerInventory(ItemStack template) {
        if (!isSessionActive() || template == null || template.isEmpty()) {
            return 0;
        }
        int total = 0;
        int end = Math.min(StorageType.PLAYER_INV_END, activeMenu.slots.size());
        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            ItemStack stack = activeMenu.getSlot(slot).getItem();
            if (!stack.isEmpty()
                    && ItemStack.isSameItemSameComponents(stack, template)
                    && !ItemClassifier.classify(stack).protectedUiItem()) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private int findBestPlayerSourceSlot(ItemStack template, int preferredSlot, boolean freeMainInvOnly) {
        int start = freeMainInvOnly ? StorageType.PLAYER_INV_START + 5 : StorageType.PLAYER_INV_START;
        int end = freeMainInvOnly
                ? Math.min(StorageType.PLAYER_INV_START + 27, activeMenu.slots.size())
                : Math.min(StorageType.PLAYER_INV_END, activeMenu.slots.size());
        if (preferredSlot >= start && preferredSlot < end) {
            ItemStack pref = activeMenu.getSlot(preferredSlot).getItem();
            if (!pref.isEmpty()
                    && ItemStack.isSameItemSameComponents(pref, template)
                    && !ItemClassifier.classify(pref).protectedUiItem()) {
                return preferredSlot;
            }
        }
        int bestSlot = -1;
        int bestCount = Integer.MAX_VALUE;
        for (int slot = start; slot < end; slot++) {
            ItemStack stack = activeMenu.getSlot(slot).getItem();
            if (!stack.isEmpty()
                    && ItemStack.isSameItemSameComponents(stack, template)
                    && !ItemClassifier.classify(stack).protectedUiItem()) {
                if (stack.getCount() < bestCount) {
                    bestCount = stack.getCount();
                    bestSlot = slot;
                }
            }
        }
        return bestSlot;
    }

    private record PlayerSlotTarget(int slotIndex, int currentCount, int freeSpace) {}

    private int computePlayerInventorySpace(ItemStack template, int maxStack) {
        int total = 0;
        int end = Math.min(StorageType.PLAYER_INV_END, activeMenu.slots.size());
        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            ItemStack stack = activeMenu.getSlot(slot).getItem();
            if (stack.isEmpty()) {
                total += maxStack;
            } else if (ItemStack.isSameItemSameComponents(stack, template) && stack.getCount() < maxStack) {
                total += (maxStack - stack.getCount());
            }
        }
        return total;
    }

    private PlayerSlotTarget findBestPlayerDestinationSlot(ItemStack template, int maxStack, int desired) {
        int end = Math.min(StorageType.PLAYER_INV_END, activeMenu.slots.size());
        PlayerSlotTarget bestPartialEnough = null;
        PlayerSlotTarget firstEmpty = null;
        PlayerSlotTarget largestPartial = null;

        for (int slot = StorageType.PLAYER_INV_START; slot < end; slot++) {
            ItemStack stack = activeMenu.getSlot(slot).getItem();
            if (stack.isEmpty()) {
                if (firstEmpty == null) {
                    firstEmpty = new PlayerSlotTarget(slot, 0, maxStack);
                }
            } else if (ItemStack.isSameItemSameComponents(stack, template) && stack.getCount() < maxStack) {
                int space = maxStack - stack.getCount();
                PlayerSlotTarget cand = new PlayerSlotTarget(slot, stack.getCount(), space);
                if (space >= desired && bestPartialEnough == null) {
                    bestPartialEnough = cand;
                }
                if (largestPartial == null || space > largestPartial.freeSpace()) {
                    largestPartial = cand;
                }
            }
        }

        if (bestPartialEnough != null) {
            return bestPartialEnough;
        }
        if (firstEmpty != null) {
            return firstEmpty;
        }
        return largestPartial;
    }

    private int countSlotMatching(int slotIndex, ItemStack template) {
        if (activeMenu == null || slotIndex < 0 || slotIndex >= activeMenu.slots.size()) {
            return 0;
        }
        ItemStack stack = activeMenu.getSlot(slotIndex).getItem();
        if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, template)) {
            return 0;
        }
        return stack.getCount();
    }

    private boolean ensureEmptyCursor() {
        if (activeMenu != null && !activeMenu.getCarried().isEmpty()) {
            setStatus(Loc.trOr("wynnmestorage.status.clear_cursor", "Clear the item on your cursor first!"), true);
            return false;
        }
        return true;
    }

    private void refreshPageInfoFromLiveMenu() {
        if (activeMenu == null || activeMenu.slots.size() <= StorageType.NEXT_PAGE_SLOT) {
            return;
        }
        ItemStack prev = activeMenu.getSlot(StorageType.PREV_PAGE_SLOT).getItem();
        ItemStack next = activeMenu.getSlot(StorageType.NEXT_PAGE_SLOT).getItem();
        this.currentPageInfo = BankPageParser.parse(prev, next, storageType);
    }

    private void setStatus(String message, boolean isError) {
        this.statusMessage = message == null ? "" : message;
        this.statusIsError = isError;
        if (isError) {
            WynnMeStorageClient.LOGGER.debug("WynnME status (err): {}", this.statusMessage);
        }
    }
}
