package com.wynnmestorage.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class ConfigDraftTest {

    private static ModConfig safeConfig() {
        ModConfig cfg = new ModConfig();
        cfg.manualGuidedMode = true;
        cfg.guidedAutoMoveCursor = false;
        cfg.autoScanOnOpen = false;
        return cfg;
    }

    @Test
    void doesNotTriggerWarningForSafeEditsOrTurningOffRestricted() {
        ModConfig cfg = safeConfig();
        ConfigDraft draft = ConfigDraft.from(cfg);
        draft.searchLore = false;
        draft.cacheEnabled = false;
        assertFalse(draft.hasNewlyEnabledRestricted());

        // Already enabled restricted setting kept ON while editing safe setting -> no new restricted added
        cfg.manualGuidedMode = false;
        ConfigDraft draftKeep = ConfigDraft.from(cfg);
        draftKeep.listViewMode = true;
        assertFalse(draftKeep.hasNewlyEnabledRestricted());

        // Turning OFF restricted setting -> no warning
        draftKeep.autoClicks = false;
        assertFalse(draftKeep.hasNewlyEnabledRestricted());
    }

    @Test
    void triggersWarningOnceOnClosingWhenAnyRestrictedEnabledAndRevertsOnCancel() {
        ModConfig cfg = safeConfig();
        ConfigDraft draft = ConfigDraft.from(cfg);

        // User changes a safe option AND turns on two restricted options
        draft.searchLore = false;
        draft.autoClicks = true;
        draft.guidedAutoMoveCursor = true;
        assertTrue(draft.hasNewlyEnabledRestricted());

        // If user clicks Cancel on warning: safe edit is kept, newly added restricted options stay OFF
        draft.applySafeOnlyTo(cfg);
        assertFalse(cfg.searchLore);
        assertTrue(cfg.manualGuidedMode);
        assertFalse(cfg.guidedAutoMoveCursor);
        assertFalse(cfg.autoScanOnOpen);

        // If user clicks Confirm after 3s: all edits apply
        draft.applyAllTo(cfg);
        assertFalse(cfg.searchLore);
        assertFalse(cfg.manualGuidedMode);
        assertTrue(cfg.guidedAutoMoveCursor);
    }

    @Test
    void enablingAutoScanImpliesAutoClicksAndTriggersWarning() {
        ModConfig cfg = safeConfig();
        ConfigDraft draft = ConfigDraft.from(cfg);
        draft.autoScanOnOpen = true;
        assertTrue(draft.hasNewlyEnabledRestricted());

        draft.applyAllTo(cfg);
        assertTrue(cfg.autoScanOnOpen);
        assertFalse(cfg.manualGuidedMode);
    }
}
