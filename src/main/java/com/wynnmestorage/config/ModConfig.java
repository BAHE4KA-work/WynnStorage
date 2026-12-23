package com.wynnmestorage.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.model.SortMode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

public final class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "wynnmestorage.json";

    private static ModConfig instance;

    // Safe defaults (100% Wynncraft rule-compliant out of the box)
    public boolean enabledByDefault = true;
    public boolean cacheEnabled = true;
    public boolean searchLore = true;
    public String wynnTradeCacheDir = ""; // Blank = auto-detect D:\Dev\Projects\pet-wynntrade if present

    // Restricted / server-rule-sensitive toggles (ALL default to safe values!)
    public boolean manualGuidedMode = true;       // true = 100% manual guide (safe); false = auto-clicks (restricted)
    public boolean guidedAutoMoveCursor = false;  // false = highlight only (safe); true = auto-move cursor (restricted)
    public boolean autoScanOnOpen = false;        // false = use passive cache (safe); true = auto-scan pages (restricted)

    public int scanClickDelayMs = 160;
    public int actionClickDelayMs = 110;
    public boolean listViewMode = false;
    public boolean groupIdenticalItems = true;
    public SortMode sortMode = SortMode.COUNT;
    public boolean sortDescending = true;
    public int buildWeaponHotbarSlot = 0; // 0..6 (hotbar slots 1..7; 7=Compass, 8=Content Book)

    // Persistent MMB-pinned item keys (always sorted to the top, orthogonal to filtering)
    public Set<String> pinnedItems = new LinkedHashSet<>();

    public static ModConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    /**
     * Settings are hosted in Mod Menu + Cloth Config when both optional mods are loaded;
     * otherwise the built-in settings overlay remains accessible via the gear button in the bank UI.
     */
    public static boolean useExternalModMenuSettings() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            return loader != null
                    && loader.isModLoaded("modmenu")
                    && (loader.isModLoaded("cloth-config") || loader.isModLoaded("cloth-config2"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static ModConfig load() {
        Path path = getConfigPath();
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                ModConfig loaded = GSON.fromJson(json, ModConfig.class);
                if (loaded != null) {
                    loaded.sanitize();
                    return loaded;
                }
            } catch (Exception e) {
                WynnMeStorageClient.LOGGER.warn("Failed to read config {}, using defaults", path, e);
            }
        }
        ModConfig defaults = new ModConfig();
        defaults.save();
        return defaults;
    }

    public boolean isPinned(String pinKey) {
        return pinKey != null && pinnedItems != null && pinnedItems.contains(pinKey);
    }

    public boolean togglePinned(String pinKey) {
        if (pinKey == null || pinKey.isEmpty()) {
            return false;
        }
        if (pinnedItems == null) {
            pinnedItems = new LinkedHashSet<>();
        }
        boolean nowPinned;
        if (pinnedItems.contains(pinKey)) {
            pinnedItems.remove(pinKey);
            nowPinned = false;
        } else {
            pinnedItems.add(pinKey);
            nowPinned = true;
        }
        save();
        return nowPinned;
    }

    public void sanitize() {
        scanClickDelayMs = Math.clamp(scanClickDelayMs, 60, 1000);
        actionClickDelayMs = Math.clamp(actionClickDelayMs, 50, 800);
        buildWeaponHotbarSlot = Math.clamp(buildWeaponHotbarSlot, 0, 6);
        if (sortMode == null) {
            sortMode = SortMode.COUNT;
        }
        if (pinnedItems == null) {
            pinnedItems = new LinkedHashSet<>();
        }
        if (wynnTradeCacheDir == null) {
            wynnTradeCacheDir = "";
        }
    }

    public void save() {
        sanitize();
        Path path = getConfigPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            WynnMeStorageClient.LOGGER.warn("Failed to save config {}", path, e);
        }
    }

    private static Path getConfigPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }
}
