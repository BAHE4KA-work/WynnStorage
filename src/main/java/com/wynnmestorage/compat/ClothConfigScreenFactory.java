package com.wynnmestorage.compat;

import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.config.ConfigDraft;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.market.WynnTradeCache;
import com.wynnmestorage.ui.RiskWarningScreen;
import com.wynnmestorage.util.Loc;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;

/**
 * Optional Cloth Config screen factory (only loaded when Cloth Config is present at runtime).
 * Edits a ConfigDraft and shows the 3-second RiskWarningScreen ONLY upon saving/closing
 * if the user newly enabled any server-rule-restricted setting.
 */
public final class ClothConfigScreenFactory {
    private ClothConfigScreenFactory() {}

    public static Screen create(Screen parent) {
        ModConfig cfg = ModConfig.get();
        ConfigDraft draft = ConfigDraft.from(cfg);

        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Loc.comp("wynnmestorage.config.title"));

        ConfigEntryBuilder entries = builder.entryBuilder();

        // Category 1: Safe (Wynncraft-compliant) settings
        ConfigCategory general = builder.getOrCreateCategory(Loc.comp("wynnmestorage.config.cat.safe"));

        general.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.enabled_by_default"),
                        draft.enabledByDefault)
                .setDefaultValue(true)
                .setTooltip(Loc.comp("wynnmestorage.config.enabled_by_default.tip"))
                .setSaveConsumer(val -> draft.enabledByDefault = val)
                .build());

        general.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.cache_enabled"),
                        draft.cacheEnabled)
                .setDefaultValue(true)
                .setTooltip(Loc.comp("wynnmestorage.config.cache_enabled.tip"))
                .setSaveConsumer(val -> draft.cacheEnabled = val)
                .build());

        general.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.search_lore"),
                        draft.searchLore)
                .setDefaultValue(true)
                .setTooltip(Loc.comp("wynnmestorage.config.search_lore.tip"))
                .setSaveConsumer(val -> draft.searchLore = val)
                .build());

        general.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.list_view"),
                        draft.listViewMode)
                .setDefaultValue(false)
                .setTooltip(Loc.comp("wynnmestorage.config.list_view.tip"))
                .setSaveConsumer(val -> draft.listViewMode = val)
                .build());

        general.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.group_items"),
                        draft.groupIdenticalItems)
                .setDefaultValue(true)
                .setTooltip(Loc.comp("wynnmestorage.config.group_items.tip"))
                .setSaveConsumer(val -> draft.groupIdenticalItems = val)
                .build());

        general.addEntry(entries.startStrField(
                        Loc.comp("wynnmestorage.config.wynntrade_dir"),
                        draft.wynnTradeCacheDir)
                .setDefaultValue("")
                .setTooltip(Loc.comp("wynnmestorage.config.wynntrade_dir.tip", WynnTradeCache.DEFAULT_WYNNTRADE_DIR))
                .setSaveConsumer(val -> draft.wynnTradeCacheDir = val == null ? "" : val.trim())
                .build());

        // Category 2: Restricted settings (default OFF; enabling any triggers 3s warning on Save & Quit)
        ConfigCategory restricted = builder.getOrCreateCategory(
                Loc.comp("wynnmestorage.config.cat.restricted").withStyle(ChatFormatting.RED));

        restricted.addEntry(entries.startTextDescription(
                        Loc.comp("wynnmestorage.config.restricted.banner").withStyle(ChatFormatting.GOLD))
                .build());

        restricted.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.auto_clicks"),
                        draft.autoClicks)
                .setDefaultValue(false)
                .setTooltip(Loc.comp("wynnmestorage.config.auto_clicks.tip"))
                .setSaveConsumer(val -> draft.autoClicks = val)
                .build());

        restricted.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.auto_cursor"),
                        draft.guidedAutoMoveCursor)
                .setDefaultValue(false)
                .setTooltip(Loc.comp("wynnmestorage.config.auto_cursor.tip"))
                .setSaveConsumer(val -> draft.guidedAutoMoveCursor = val)
                .build());

        restricted.addEntry(entries.startBooleanToggle(
                        Loc.comp("wynnmestorage.config.auto_scan"),
                        draft.autoScanOnOpen)
                .setDefaultValue(false)
                .setTooltip(Loc.comp("wynnmestorage.config.auto_scan.tip"))
                .setSaveConsumer(val -> draft.autoScanOnOpen = val)
                .build());

        restricted.addEntry(entries.startIntSlider(
                        Loc.comp("wynnmestorage.config.scan_delay"),
                        draft.scanClickDelayMs,
                        80,
                        500)
                .setDefaultValue(160)
                .setSaveConsumer(val -> draft.scanClickDelayMs = val)
                .build());

        restricted.addEntry(entries.startIntSlider(
                        Loc.comp("wynnmestorage.config.action_delay"),
                        draft.actionClickDelayMs,
                        60,
                        400)
                .setDefaultValue(110)
                .setSaveConsumer(val -> draft.actionClickDelayMs = val)
                .build());

        builder.setSavingRunnable(() -> {
            if (draft.hasNewlyEnabledRestricted()) {
                // Save safe edits immediately, defer restricted edits until 3-second warning is confirmed!
                draft.applySafeOnlyTo(cfg);
                cfg.save();
                WynnTradeCache.get().ensureLoaded(true);
                WynnMeStorageClient.scheduleScreenNextTick(new RiskWarningScreen(
                        parent,
                        () -> {
                            draft.applyAllTo(cfg);
                            cfg.save();
                        },
                        () -> {}));
            } else {
                draft.applyAllTo(cfg);
                cfg.save();
                WynnTradeCache.get().ensureLoaded(true);
            }
        });

        return builder.build();
    }
}
