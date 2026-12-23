package com.wynnmestorage.config;

/**
 * Editable snapshot of ModConfig settings used by both Cloth Config (Mod Menu)
 * and the built-in fallback Settings overlay.
 * Tracks whether the user newly enabled any server-rule-restricted option during this edit session
 * so the 3-second warning is shown ONCE when closing/saving settings instead of on every toggle.
 */
public final class ConfigDraft {
    // Initial restricted snapshot (before user edits)
    private final boolean initialAutoClicks;
    private final boolean initialAutoCursor;
    private final boolean initialAutoScan;

    // Safe editable fields
    public boolean enabledByDefault;
    public boolean cacheEnabled;
    public boolean searchLore;
    public boolean listViewMode;
    public boolean groupIdenticalItems;
    public String wynnTradeCacheDir;

    // Restricted / server-rule-sensitive editable fields
    public boolean autoClicks; // inverse of ModConfig.manualGuidedMode
    public boolean guidedAutoMoveCursor;
    public boolean autoScanOnOpen;
    public int scanClickDelayMs;
    public int actionClickDelayMs;

    private ConfigDraft(ModConfig cfg) {
        this.initialAutoClicks = !cfg.manualGuidedMode;
        this.initialAutoCursor = cfg.guidedAutoMoveCursor;
        this.initialAutoScan = cfg.autoScanOnOpen;

        this.enabledByDefault = cfg.enabledByDefault;
        this.cacheEnabled = cfg.cacheEnabled;
        this.searchLore = cfg.searchLore;
        this.listViewMode = cfg.listViewMode;
        this.groupIdenticalItems = cfg.groupIdenticalItems;
        this.wynnTradeCacheDir = cfg.wynnTradeCacheDir == null ? "" : cfg.wynnTradeCacheDir;

        this.autoClicks = !cfg.manualGuidedMode;
        this.guidedAutoMoveCursor = cfg.guidedAutoMoveCursor;
        this.autoScanOnOpen = cfg.autoScanOnOpen;
        this.scanClickDelayMs = cfg.scanClickDelayMs;
        this.actionClickDelayMs = cfg.actionClickDelayMs;
    }

    public static ConfigDraft from(ModConfig cfg) {
        return new ConfigDraft(cfg);
    }

    /**
     * Returns true iff the user newly turned ON at least one restricted option
     * that was OFF when the settings screen was opened.
     */
    public boolean hasNewlyEnabledRestricted() {
        boolean effectiveAutoClicks = autoClicks || autoScanOnOpen;
        return (effectiveAutoClicks && !initialAutoClicks)
                || (guidedAutoMoveCursor && !initialAutoCursor)
                || (autoScanOnOpen && !initialAutoScan);
    }

    /**
     * Applies all settings (safe + restricted) to {@code cfg}.
     */
    public void applyAllTo(ModConfig cfg) {
        applySafeFields(cfg);
        boolean effectiveAutoClicks = autoClicks || autoScanOnOpen;
        cfg.manualGuidedMode = !effectiveAutoClicks;
        cfg.guidedAutoMoveCursor = guidedAutoMoveCursor;
        cfg.autoScanOnOpen = autoScanOnOpen;
        cfg.scanClickDelayMs = scanClickDelayMs;
        cfg.actionClickDelayMs = actionClickDelayMs;
        cfg.sanitize();
    }

    /**
     * Applies safe settings AND any restricted settings the user turned OFF,
     * while rejecting any newly enabled restricted settings (used when user clicks Cancel on warning).
     */
    public void applySafeOnlyTo(ModConfig cfg) {
        applySafeFields(cfg);
        // Allow turning OFF restricted modes, but never turn ON newly enabled ones
        boolean safeAutoClicks = initialAutoClicks && autoClicks;
        cfg.manualGuidedMode = !safeAutoClicks;
        cfg.guidedAutoMoveCursor = initialAutoCursor && guidedAutoMoveCursor;
        cfg.autoScanOnOpen = initialAutoScan && autoScanOnOpen && safeAutoClicks;
        cfg.scanClickDelayMs = scanClickDelayMs;
        cfg.actionClickDelayMs = actionClickDelayMs;
        cfg.sanitize();
    }

    private void applySafeFields(ModConfig cfg) {
        cfg.enabledByDefault = enabledByDefault;
        cfg.cacheEnabled = cacheEnabled;
        cfg.searchLore = searchLore;
        cfg.listViewMode = listViewMode;
        cfg.groupIdenticalItems = groupIdenticalItems;
        cfg.wynnTradeCacheDir = wynnTradeCacheDir == null ? "" : wynnTradeCacheDir.trim();
    }
}
