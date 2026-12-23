package com.wynnmestorage.builds;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.util.Loc;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Optional two-way synchronization bridge to Wynntils 5.x {@code LoadoutService},
 * {@code SkillPointModel}, {@code AbilityTreeModel}, {@code AspectModel}, and {@code ItemEncodingModel}.
 * Uses pure reflection (zero hard dependency on Wynntils) with automatic disk JSON fallback
 * ({@code wynntils/storage/*.data.json} and {@code config/wynnmestorage/builds_fallback.json}).
 */
public final class WynntilsBuildSync {
    public enum SyncSource {
        WYNNTILS_LIVE,
        WYNNTILS_FILE,
        LOCAL_FALLBACK
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final WynntilsBuildSync INSTANCE = new WynntilsBuildSync();

    // Reflection cache (lazily resolved once when Wynntils is present)
    private volatile boolean reflectionInitDone = false;
    private volatile boolean wynntilsLiveAvailable = false;

    private Object servicesLoadout;
    private Object modelsItem;
    private Object modelsItemEncoding;
    private Object modelsSkillPoint;
    private Object modelsAbilityTree;
    private Object modelsAspect;
    private Object modelsCharacter;

    private Class<?> clsSavableGear;
    private Class<?> clsSavableSkillPointSet;
    private Class<?> clsItemType;
    private Class<?> clsEncodingSettings;
    private Class<?> clsEncodedByteBuffer;
    private Class<?> clsGearItem;
    private Class<?> clsCraftedGearItem;
    private Class<?> clsFakeItemStack;
    private Class<?> clsItemSourceType;
    private Class<?> clsBuildLoadoutsScreen;

    private final Map<String, ItemStack> decodedPreviewCache = new ConcurrentHashMap<>();
    private final Map<Integer, String> encodedIdentityCache = new ConcurrentHashMap<>();

    private SyncSource lastSyncSource = SyncSource.LOCAL_FALLBACK;
    private String lastSyncFileName = "";
    private List<BuildLoadout> localFallbackBuilds = new ArrayList<>();
    private boolean localFallbackLoaded = false;

    private WynntilsBuildSync() {}

    public static WynntilsBuildSync get() {
        return INSTANCE;
    }

    public SyncSource lastSyncSource() {
        return lastSyncSource;
    }

    public String lastSyncFileName() {
        return lastSyncFileName;
    }

    public boolean isWynntilsLive() {
        ensureReflectionInit();
        return wynntilsLiveAvailable;
    }

    /**
     * Loads all build loadouts from Wynntils live memory (if loaded), otherwise from Wynntils disk storage JSON,
     * otherwise from local fallback builds JSON.
     */
    public List<BuildLoadout> loadAllBuilds() {
        ensureReflectionInit();
        if (wynntilsLiveAvailable) {
            try {
                List<BuildLoadout> live = readFromLiveWynntils();
                lastSyncSource = SyncSource.WYNNTILS_LIVE;
                return sortBuilds(live);
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed reading live Wynntils loadouts, falling back to disk JSON", t);
            }
        }

        // Fallback 1: Wynntils storage/*.data.json on disk
        Optional<Path> storageFile = findWynntilsStorageFile();
        if (storageFile.isPresent()) {
            try {
                String json = Files.readString(storageFile.get(), StandardCharsets.UTF_8);
                List<BuildLoadout> parsed = parseWynntilsDataJson(json);
                lastSyncSource = SyncSource.WYNNTILS_FILE;
                lastSyncFileName = storageFile.get().getFileName().toString();
                return sortBuilds(parsed);
            } catch (Exception e) {
                WynnMeStorageClient.LOGGER.warn("Failed reading Wynntils storage JSON {}", storageFile.get(), e);
            }
        }

        // Fallback 2: local standalone builds file
        lastSyncSource = SyncSource.LOCAL_FALLBACK;
        ensureLocalFallbackLoaded();
        return sortBuilds(new ArrayList<>(localFallbackBuilds));
    }

    private static List<BuildLoadout> sortBuilds(List<BuildLoadout> list) {
        list.sort(Comparator.comparing(BuildLoadout::favorited)
                .reversed()
                .thenComparing(b -> b.name().toLowerCase(Locale.ROOT)));
        return list;
    }

    /**
     * Pure JSON parser for Wynntils {@code <uuid>.data.json} ("service.loadout.loadouts" object).
     * Public & static for clean unit testing against real Wynntils storage files.
     */
    public static List<BuildLoadout> parseWynntilsDataJson(String json) {
        List<BuildLoadout> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        JsonElement rootEl = JsonParser.parseString(json);
        if (!rootEl.isJsonObject()) {
            return out;
        }
        JsonObject root = rootEl.getAsJsonObject();
        JsonObject loadoutsObj = null;
        if (root.has("service.loadout.loadouts") && root.get("service.loadout.loadouts").isJsonObject()) {
            loadoutsObj = root.getAsJsonObject("service.loadout.loadouts");
        } else if (root.has("loadouts") && root.get("loadouts").isJsonObject()) {
            loadoutsObj = root.getAsJsonObject("loadouts");
        }
        if (loadoutsObj == null) {
            return out;
        }

        for (Map.Entry<String, JsonElement> entry : loadoutsObj.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject obj = entry.getValue().getAsJsonObject();
            String name = strOr(obj, "name", entry.getKey());
            String type = strOr(obj, "type", "build");
            boolean favorited = obj.has("favorited") && obj.get("favorited").isJsonPrimitive()
                    && obj.get("favorited").getAsBoolean();

            String classType = "";
            boolean hasAbilityTree = obj.has("abilityTree") && obj.get("abilityTree").isJsonObject();
            if (hasAbilityTree) {
                classType = strOr(obj.getAsJsonObject("abilityTree"), "classType", "");
            }
            boolean hasAspects = obj.has("aspects") && obj.get("aspects").isJsonObject();
            if (classType.isEmpty() && hasAspects) {
                classType = strOr(obj.getAsJsonObject("aspects"), "classType", "");
            }
            boolean hasTomes = obj.has("tomes") && obj.get("tomes").isJsonObject();

            int[] sp = new int[5];
            EnumMap<GearSlot, BuildGearPiece> gear = new EnumMap<>(GearSlot.class);
            boolean hasSp = obj.has("skillPoints") && obj.get("skillPoints").isJsonObject();
            if (hasSp) {
                JsonObject spObj = obj.getAsJsonObject("skillPoints");
                sp[0] = intOr(spObj, "strength", 0);
                sp[1] = intOr(spObj, "dexterity", 0);
                sp[2] = intOr(spObj, "intelligence", 0);
                sp[3] = intOr(spObj, "defence", 0);
                sp[4] = intOr(spObj, "agility", 0);

                if (spObj.has("weapon") && spObj.get("weapon").isJsonObject()) {
                    gear.put(GearSlot.WEAPON, parseGearObj(spObj.getAsJsonObject("weapon")));
                }
                if (spObj.has("armourNames") && spObj.get("armourNames").isJsonArray()) {
                    JsonArray arr = spObj.getAsJsonArray("armourNames");
                    for (int i = 0; i < Math.min(4, arr.size()); i++) {
                        if (arr.get(i).isJsonObject()) {
                            gear.put(GearSlot.ARMOR_SLOTS[i], parseGearObj(arr.get(i).getAsJsonObject()));
                        }
                    }
                }
                if (spObj.has("accessoryNames") && spObj.get("accessoryNames").isJsonArray()) {
                    JsonArray arr = spObj.getAsJsonArray("accessoryNames");
                    for (int i = 0; i < Math.min(4, arr.size()); i++) {
                        if (arr.get(i).isJsonObject()) {
                            gear.put(GearSlot.ACCESSORY_SLOTS[i], parseGearObj(arr.get(i).getAsJsonObject()));
                        }
                    }
                }
            }

            out.add(new BuildLoadout(
                    name, type, favorited, classType, sp, hasSp, hasAbilityTree, hasAspects, hasTomes, gear));
        }
        return out;
    }

    private static BuildGearPiece parseGearObj(JsonObject o) {
        String name = strOr(o, "itemName", "");
        String enc = strOr(o, "encoded", "");
        String type = strOr(o, "itemType", "gear");
        return new BuildGearPiece(name, enc, type);
    }

    /**
     * Encodes a live Minecraft {@link ItemStack} using Wynntils {@code Models.ItemEncoding}
     * (returns empty string if Wynntils isn't loaded or item isn't encodable).
     */
    public String encodeItemStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || GearSlot.isEmptyWynncraftEquipSlot(stack)) {
            return "";
        }
        ensureReflectionInit();
        if (!wynntilsLiveAvailable || modelsItem == null || modelsItemEncoding == null) {
            return "";
        }
        int idHash = System.identityHashCode(stack);
        String cached = encodedIdentityCache.get(idHash);
        if (cached != null) {
            return cached;
        }
        try {
            Method getWynnItem = modelsItem.getClass().getMethod("getWynnItem", ItemStack.class);
            Optional<?> optWynn = (Optional<?>) getWynnItem.invoke(modelsItem, stack);
            if (optWynn == null || optWynn.isEmpty()) {
                encodedIdentityCache.put(idHash, "");
                return "";
            }
            Object wynnItem = optWynn.get();
            Object settings = clsEncodingSettings
                    .getConstructor(boolean.class, boolean.class)
                    .newInstance(true, true);
            Method encodeItem = modelsItemEncoding.getClass()
                    .getMethod("encodeItem", Class.forName("com.wynntils.models.items.WynnItem"), clsEncodingSettings);
            Object errorOr = encodeItem.invoke(modelsItemEncoding, wynnItem, settings);
            Method hasError = errorOr.getClass().getMethod("hasError");
            if (Boolean.TRUE.equals(hasError.invoke(errorOr))) {
                encodedIdentityCache.put(idHash, "");
                return "";
            }
            Object byteBuf = errorOr.getClass().getMethod("getValue").invoke(errorOr);
            String base64 = (String) byteBuf.getClass().getMethod("toBase64String").invoke(byteBuf);
            String res = base64 == null ? "" : base64;
            if (encodedIdentityCache.size() > 2048) {
                encodedIdentityCache.clear();
            }
            encodedIdentityCache.put(idHash, res);
            return res;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Decodes a saved {@link BuildGearPiece} into a preview {@link ItemStack} (using Wynntils {@code FakeItemStack}
     * when available) so missing items still display their real Wynncraft icon and full stats tooltip!
     */
    public ItemStack decodePreviewStack(BuildGearPiece piece) {
        if (piece == null || piece.isEmpty() || !piece.hasEncoded()) {
            return ItemStack.EMPTY;
        }
        String cacheKey = piece.encoded() + "|" + piece.itemName();
        ItemStack cached = decodedPreviewCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        ensureReflectionInit();
        if (!wynntilsLiveAvailable || modelsItemEncoding == null || clsEncodedByteBuffer == null) {
            return ItemStack.EMPTY;
        }
        try {
            Method fromB64 = clsEncodedByteBuffer.getMethod("fromBase64String", String.class);
            Object buf = fromB64.invoke(null, piece.encoded());
            String customName = piece.isCrafted() ? piece.itemName() : null;
            Method decodeItem = modelsItemEncoding.getClass()
                    .getMethod("decodeItem", clsEncodedByteBuffer, String.class);
            Object errorOr = decodeItem.invoke(modelsItemEncoding, buf, customName);
            if (Boolean.TRUE.equals(errorOr.getClass().getMethod("hasError").invoke(errorOr))) {
                decodedPreviewCache.put(cacheKey, ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            Object wynnItem = errorOr.getClass().getMethod("getValue").invoke(errorOr);
            if (clsGearItem != null && clsGearItem.isInstance(wynnItem) && clsFakeItemStack != null) {
                Object sourceEncoded = Enum.valueOf((Class<Enum>) clsItemSourceType, "ENCODED");
                Constructor<?> ctor = clsFakeItemStack.getConstructor(clsGearItem, clsItemSourceType, String.class);
                ItemStack fake = (ItemStack) ctor.newInstance(wynnItem, sourceEncoded, "From loadout");
                decodedPreviewCache.put(cacheKey, fake);
                return fake;
            }
            if (clsCraftedGearItem != null && clsCraftedGearItem.isInstance(wynnItem)) {
                Object gearType = wynnItem.getClass().getMethod("getGearType").invoke(wynnItem);
                Object itemLike = gearType.getClass().getMethod("getDefaultItem").invoke(gearType);
                if (itemLike instanceof net.minecraft.world.level.ItemLike il) {
                    ItemStack stack = new ItemStack(il);
                    decodedPreviewCache.put(cacheKey, stack);
                    return stack;
                }
            }
        } catch (Throwable ignored) {
        }
        decodedPreviewCache.put(cacheKey, ItemStack.EMPTY);
        return ItemStack.EMPTY;
    }

    /**
     * Captures a {@link BuildGearPiece} from a live {@link ItemStack} (including Wynntils Base64 encoding if loaded).
     */
    public BuildGearPiece capturePieceFromStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || GearSlot.isEmptyWynncraftEquipSlot(stack)) {
            return BuildGearPiece.EMPTY;
        }
        String plainName = ItemClassifier.classify(stack).plainName();
        String encoded = encodeItemStack(stack);
        String itemType = detectItemType(stack);
        return new BuildGearPiece(plainName, encoded, itemType);
    }

    private String detectItemType(ItemStack stack) {
        ensureReflectionInit();
        if (!wynntilsLiveAvailable || modelsItem == null || clsCraftedGearItem == null) {
            return "gear";
        }
        try {
            Method getWynnItem = modelsItem.getClass().getMethod("getWynnItem", ItemStack.class);
            Optional<?> opt = (Optional<?>) getWynnItem.invoke(modelsItem, stack);
            if (opt != null && opt.isPresent() && clsCraftedGearItem.isInstance(opt.get())) {
                return "craftedGear";
            }
        } catch (Throwable ignored) {
        }
        return "gear";
    }

    /**
     * Saves the player's currently equipped gear + current skill points into Wynntils under {@code buildName}.
     * Synchronizes immediately into Wynntils's in-memory {@code LoadoutService} (preserving existing
     * ability tree, aspects, tomes, and favorite state if overwriting an existing build).
     */
    public boolean saveCurrentEquippedBuild(String buildName, Player player, int weaponHotbarIndex) {
        if (buildName == null || buildName.isBlank() || player == null) {
            return false;
        }
        String cleanName = buildName.trim();
        ensureReflectionInit();

        // Capture live 9-slot gear directly from player's InventoryMenu
        EnumMap<GearSlot, BuildGearPiece> captured = new EnumMap<>(GearSlot.class);
        InventoryMenu invMenu = player.inventoryMenu;
        for (GearSlot slot : GearSlot.values()) {
            int menuSlot = slot.inventoryMenuSlot(weaponHotbarIndex);
            if (menuSlot >= 0 && menuSlot < invMenu.slots.size()) {
                ItemStack st = invMenu.getSlot(menuSlot).getItem();
                captured.put(slot, capturePieceFromStack(st));
            } else {
                captured.put(slot, BuildGearPiece.EMPTY);
            }
        }

        if (wynntilsLiveAvailable) {
            try {
                // Keep existing skill points if build already exists; otherwise read current assigned SP from Wynntils
                int[] sp = readExistingOrCurrentSkillPoints(cleanName);
                return writeGearToLiveWynntils(cleanName, sp, captured);
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed saving build '{}' to live Wynntils", cleanName, t);
            }
        }

        // Local fallback save
        ensureLocalFallbackLoaded();
        localFallbackBuilds.removeIf(b -> b.name().equalsIgnoreCase(cleanName));
        localFallbackBuilds.add(new BuildLoadout(
                cleanName, "build", false, "", new int[5], true, false, false, false, captured));
        saveLocalFallback();
        return true;
    }

    /**
     * Updates a single gear slot inside an existing build and syncs it straight back to Wynntils!
     */
    public boolean updateBuildGearSlot(BuildLoadout build, GearSlot slot, BuildGearPiece newPiece) {
        if (build == null || slot == null) {
            return false;
        }
        BuildLoadout updated = build.withGearSlot(slot, newPiece);
        ensureReflectionInit();
        if (wynntilsLiveAvailable) {
            try {
                return writeGearToLiveWynntils(updated.name(), updated.skillPoints(), updated.gearCopy());
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed updating slot {} in Wynntils build '{}'", slot, build.name(), t);
            }
        }

        ensureLocalFallbackLoaded();
        boolean replaced = false;
        for (int i = 0; i < localFallbackBuilds.size(); i++) {
            if (localFallbackBuilds.get(i).name().equals(build.name())) {
                localFallbackBuilds.set(i, updated);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            localFallbackBuilds.add(updated);
        }
        saveLocalFallback();
        return true;
    }

    public boolean toggleFavorite(BuildLoadout build) {
        if (build == null) {
            return false;
        }
        ensureReflectionInit();
        if (wynntilsLiveAvailable && servicesLoadout != null) {
            try {
                Method setFav = servicesLoadout.getClass().getMethod("setFavorited", String.class, boolean.class);
                setFav.invoke(servicesLoadout, build.name(), !build.favorited());
                return true;
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed toggling favorite in Wynntils", t);
            }
        }
        ensureLocalFallbackLoaded();
        for (int i = 0; i < localFallbackBuilds.size(); i++) {
            if (localFallbackBuilds.get(i).name().equals(build.name())) {
                localFallbackBuilds.set(i, build.withFavorited(!build.favorited()));
                saveLocalFallback();
                return true;
            }
        }
        return false;
    }

    public boolean deleteBuild(String buildName) {
        if (buildName == null || buildName.isBlank()) {
            return false;
        }
        ensureReflectionInit();
        if (wynntilsLiveAvailable && servicesLoadout != null) {
            try {
                Method del = servicesLoadout.getClass().getMethod("deleteLoadout", String.class);
                del.invoke(servicesLoadout, buildName);
                return true;
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed deleting build '{}' in Wynntils", buildName, t);
            }
        }
        ensureLocalFallbackLoaded();
        boolean removed = localFallbackBuilds.removeIf(b -> b.name().equals(buildName));
        if (removed) {
            saveLocalFallback();
        }
        return removed;
    }

    /**
     * Triggers Wynntils's native Skill Point loader ({@code Models.SkillPoint.loadLoadout}).
     */
    public boolean triggerWynntilsSkillPoints(
            String buildName, Consumer<String> onStatus, Consumer<String> onError, Runnable onSuccess) {
        ensureReflectionInit();
        if (!wynntilsLiveAvailable || modelsSkillPoint == null) {
            if (onError != null) {
                onError.accept(Loc.trOr("wynnmestorage.builds.err.no_wynntils", "Wynntils is not loaded"));
            }
            return false;
        }
        try {
            if (onStatus != null) {
                onStatus.accept(Loc.trOr("wynnmestorage.builds.status.loading_sp", "Wynntils: applying skill points..."));
            }
            Method load = modelsSkillPoint.getClass()
                    .getMethod("loadLoadout", String.class, Consumer.class, Runnable.class);
            load.invoke(
                    modelsSkillPoint,
                    buildName,
                    (Consumer<String>) err -> {
                        if (onError != null) {
                            onError.accept(err);
                        }
                    },
                    (Runnable) () -> {
                        if (onSuccess != null) {
                            onSuccess.run();
                        }
                    });
            return true;
        } catch (Throwable t) {
            WynnMeStorageClient.LOGGER.warn("Failed invoking Models.SkillPoint.loadLoadout", t);
            if (onError != null) {
                onError.accept(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            }
            return false;
        }
    }

    /**
     * Triggers Wynntils's full non-gear build load sequence (Ability Tree -> Aspects -> Skill Points),
     * invoking {@code onComplete} when finished so gear auto-equip can chain smoothly afterward.
     */
    public boolean triggerWynntilsFullBuild(
            BuildLoadout build, Consumer<String> onStatus, Consumer<String> onError, Runnable onComplete) {
        if (build == null) {
            return false;
        }
        ensureReflectionInit();
        if (!wynntilsLiveAvailable) {
            if (onError != null) {
                onError.accept(Loc.trOr("wynnmestorage.builds.err.no_wynntils", "Wynntils is not loaded"));
            }
            return false;
        }
        Runnable stepSkillPoints = () -> {
            if (build.hasSkillPoints() && build.skillPointsSum() > 0) {
                triggerWynntilsSkillPoints(build.name(), onStatus, onError, onComplete);
            } else if (onComplete != null) {
                onComplete.run();
            }
        };

        Runnable stepAspects = () -> {
            if (build.hasAspects() && modelsAspect != null) {
                try {
                    if (onStatus != null) {
                        onStatus.accept(Loc.trOr(
                                "wynnmestorage.builds.status.loading_aspects", "Wynntils: applying aspects..."));
                    }
                    Method m = modelsAspect.getClass()
                            .getMethod(
                                    "loadAspectLoadout",
                                    String.class,
                                    Consumer.class,
                                    Consumer.class,
                                    Consumer.class);
                    m.invoke(
                            modelsAspect,
                            build.name(),
                            (Consumer<String>) s -> {
                                if (onStatus != null) onStatus.accept(s);
                            },
                            (Consumer<String>) err -> {
                                if (onError != null) onError.accept(err);
                            },
                            (Consumer<String>) ok -> stepSkillPoints.run());
                    return;
                } catch (Throwable t) {
                    WynnMeStorageClient.LOGGER.warn("Failed invoking AspectModel.loadAspectLoadout", t);
                }
            }
            stepSkillPoints.run();
        };

        if (build.hasAbilityTree() && modelsAbilityTree != null) {
            try {
                if (onStatus != null) {
                    onStatus.accept(Loc.trOr(
                            "wynnmestorage.builds.status.loading_atree", "Wynntils: applying ability tree..."));
                }
                Method m = modelsAbilityTree.getClass()
                        .getMethod(
                                "loadAbilityTree",
                                String.class,
                                Consumer.class,
                                Consumer.class,
                                Consumer.class);
                m.invoke(
                        modelsAbilityTree,
                        build.name(),
                        (Consumer<String>) s -> {
                            if (onStatus != null) onStatus.accept(s);
                        },
                        (Consumer<String>) err -> {
                            if (onError != null) onError.accept(err);
                        },
                        (Consumer<String>) ok -> stepAspects.run());
                return true;
            } catch (Throwable t) {
                WynnMeStorageClient.LOGGER.warn("Failed invoking AbilityTreeModel.loadAbilityTree", t);
            }
        }
        stepAspects.run();
        return true;
    }

    /**
     * Opens Wynntils's native {@code BuildLoadoutsScreen} directly (if Wynntils is installed).
     */
    public boolean openWynntilsLoadoutsScreen() {
        ensureReflectionInit();
        if (!wynntilsLiveAvailable || clsBuildLoadoutsScreen == null) {
            return false;
        }
        try {
            Method create = clsBuildLoadoutsScreen.getMethod("create");
            Object scr = create.invoke(null);
            if (scr instanceof Screen screen) {
                Minecraft.getInstance().gui.setScreen(screen);
                return true;
            }
        } catch (Throwable t) {
            WynnMeStorageClient.LOGGER.warn("Failed opening Wynntils BuildLoadoutsScreen", t);
        }
        return false;
    }

    /**
     * Reads the currently selected build name from a Wynntils {@code BuildLoadoutsScreen} instance (if open).
     */
    public String getSelectedBuildNameFromWynntilsScreen(Screen screen) {
        if (screen == null) {
            return null;
        }
        ensureReflectionInit();
        if (clsBuildLoadoutsScreen == null || !clsBuildLoadoutsScreen.isInstance(screen)) {
            return null;
        }
        try {
            Object loadout = clsBuildLoadoutsScreen.getMethod("getSelectedLoadout").invoke(screen);
            if (loadout != null) {
                return (String) loadout.getClass().getMethod("name").invoke(loadout);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public boolean isWynntilsBuildLoadoutsScreen(Screen screen) {
        if (screen == null) {
            return false;
        }
        return "com.wynntils.screens.buildloadouts.BuildLoadoutsScreen".equals(screen.getClass().getName());
    }

    // ---- Internal reflection helpers ----

    private synchronized void ensureReflectionInit() {
        if (reflectionInitDone) {
            return;
        }
        reflectionInitDone = true;
        try {
            FabricLoader loader = FabricLoader.getInstance();
            if (loader == null || !loader.isModLoaded("wynntils")) {
                wynntilsLiveAvailable = false;
                return;
            }
        } catch (Throwable ignored) {
            // Headless unit test without FabricLoader
            wynntilsLiveAvailable = false;
            return;
        }

        try {
            Class<?> clsServices = Class.forName("com.wynntils.core.components.Services");
            Class<?> clsModels = Class.forName("com.wynntils.core.components.Models");

            servicesLoadout = getStaticField(clsServices, "loadout");
            modelsItem = getStaticField(clsModels, "Item");
            modelsItemEncoding = getStaticField(clsModels, "ItemEncoding");
            modelsSkillPoint = getStaticField(clsModels, "SkillPoint");
            modelsAbilityTree = getStaticField(clsModels, "AbilityTree");
            modelsAspect = getStaticField(clsModels, "Aspect");
            modelsCharacter = getStaticField(clsModels, "Character");

            clsSavableGear = Class.forName("com.wynntils.models.character.type.SavableGear");
            clsSavableSkillPointSet = Class.forName("com.wynntils.models.character.type.SavableSkillPointSet");
            clsItemType = Class.forName("com.wynntils.models.items.encoding.type.ItemType");
            clsEncodingSettings = Class.forName("com.wynntils.models.items.encoding.type.EncodingSettings");
            clsEncodedByteBuffer = Class.forName("com.wynntils.utils.EncodedByteBuffer");
            clsGearItem = Class.forName("com.wynntils.models.items.items.game.GearItem");
            clsCraftedGearItem = Class.forName("com.wynntils.models.items.items.game.CraftedGearItem");
            clsFakeItemStack = Class.forName("com.wynntils.models.items.FakeItemStack");
            clsItemSourceType = Class.forName("com.wynntils.handlers.tooltip.type.ItemSourceType");
            clsBuildLoadoutsScreen = Class.forName("com.wynntils.screens.buildloadouts.BuildLoadoutsScreen");

            wynntilsLiveAvailable = servicesLoadout != null;
            if (wynntilsLiveAvailable) {
                WynnMeStorageClient.LOGGER.info("Connected to Wynntils LoadoutService for live two-way build sync.");
            }
        } catch (Throwable t) {
            WynnMeStorageClient.LOGGER.warn("Wynntils detected but LoadoutService reflection failed: {}", t.toString());
            wynntilsLiveAvailable = false;
        }
    }

    private static Object getStaticField(Class<?> cls, String name) {
        try {
            Field f = cls.getField(name);
            return f.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<BuildLoadout> readFromLiveWynntils() throws Exception {
        List<BuildLoadout> out = new ArrayList<>();
        Method getLoadouts = servicesLoadout.getClass().getMethod("getLoadouts");
        Map<String, Object> rawMap = (Map<String, Object>) getLoadouts.invoke(servicesLoadout);
        if (rawMap == null || rawMap.isEmpty()) {
            return out;
        }

        for (Map.Entry<String, Object> entry : rawMap.entrySet()) {
            Object loadout = entry.getValue();
            if (loadout == null) {
                continue;
            }
            Class<?> lc = loadout.getClass();
            String name = strObj(lc.getMethod("name").invoke(loadout), entry.getKey());
            Object typeEnum = lc.getMethod("type").invoke(loadout);
            String type = typeEnum == null ? "build" : typeEnum.toString().toLowerCase(Locale.ROOT);
            boolean favorited = Boolean.TRUE.equals(lc.getMethod("favorited").invoke(loadout));
            boolean hasSp = Boolean.TRUE.equals(lc.getMethod("hasSkillPoints").invoke(loadout));
            boolean hasAt = Boolean.TRUE.equals(lc.getMethod("hasAbilityTree").invoke(loadout));
            boolean hasAsp = Boolean.TRUE.equals(lc.getMethod("hasAspects").invoke(loadout));
            boolean hasTomes = Boolean.TRUE.equals(lc.getMethod("hasTomes").invoke(loadout));

            String classType = "";
            Object ctObj = lc.getMethod("getClassType").invoke(loadout);
            if (ctObj != null && !"NONE".equalsIgnoreCase(ctObj.toString())) {
                classType = ctObj.toString().toLowerCase(Locale.ROOT);
            }

            int[] sp = new int[5];
            EnumMap<GearSlot, BuildGearPiece> gear = new EnumMap<>(GearSlot.class);
            Object spObj = lc.getMethod("skillPoints").invoke(loadout);
            if (spObj != null) {
                Class<?> sc = spObj.getClass();
                sp = (int[]) sc.getMethod("getSkillPointsAsArray").invoke(spObj);
                Object weaponObj = sc.getMethod("weapon").invoke(spObj);
                if (weaponObj != null) {
                    gear.put(GearSlot.WEAPON, convertSavableGear(weaponObj));
                }
                List<?> armours = (List<?>) sc.getMethod("armourNames").invoke(spObj);
                if (armours != null) {
                    for (int i = 0; i < Math.min(4, armours.size()); i++) {
                        gear.put(GearSlot.ARMOR_SLOTS[i], convertSavableGear(armours.get(i)));
                    }
                }
                List<?> accs = (List<?>) sc.getMethod("accessoryNames").invoke(spObj);
                if (accs != null) {
                    for (int i = 0; i < Math.min(4, accs.size()); i++) {
                        gear.put(GearSlot.ACCESSORY_SLOTS[i], convertSavableGear(accs.get(i)));
                    }
                }
            }

            out.add(new BuildLoadout(
                    name, type, favorited, classType, sp, hasSp, hasAt, hasAsp, hasTomes, gear));
        }
        return out;
    }

    private static BuildGearPiece convertSavableGear(Object sg) throws Exception {
        if (sg == null) {
            return BuildGearPiece.EMPTY;
        }
        Class<?> c = sg.getClass();
        String name = strObj(c.getMethod("itemName").invoke(sg), "");
        String encoded = strObj(c.getMethod("encoded").invoke(sg), "");
        Object typeObj = c.getMethod("itemType").invoke(sg);
        String type = typeObj == null ? "gear" : typeObj.toString();
        return new BuildGearPiece(name, encoded, type);
    }

    private int[] readExistingOrCurrentSkillPoints(String buildName) {
        try {
            Object existing = servicesLoadout.getClass().getMethod("getSkillPointLoadout", String.class)
                    .invoke(servicesLoadout, buildName);
            if (existing != null) {
                return (int[]) existing.getClass().getMethod("getSkillPointsAsArray").invoke(existing);
            }
            if (modelsSkillPoint != null) {
                Class<?> skillEnum = Class.forName("com.wynntils.models.elements.type.Skill");
                Method getAssigned = modelsSkillPoint.getClass().getMethod("getAssignedSkillPoints", skillEnum);
                String[] names = {"STRENGTH", "DEXTERITY", "INTELLIGENCE", "DEFENCE", "AGILITY"};
                int[] res = new int[5];
                for (int i = 0; i < 5; i++) {
                    Object sk = Enum.valueOf((Class<Enum>) skillEnum, names[i]);
                    res[i] = (Integer) getAssigned.invoke(modelsSkillPoint, sk);
                }
                return res;
            }
        } catch (Throwable ignored) {
        }
        return new int[5];
    }

    private boolean writeGearToLiveWynntils(
            String buildName, int[] sp, Map<GearSlot, BuildGearPiece> gear) throws Exception {
        if (servicesLoadout == null || clsSavableGear == null || clsSavableSkillPointSet == null) {
            return false;
        }
        Object weapon = toWynntilsSavableGear(gear.get(GearSlot.WEAPON), true);
        List<Object> armours = new ArrayList<>(4);
        for (GearSlot s : GearSlot.ARMOR_SLOTS) {
            armours.add(toWynntilsSavableGear(gear.get(s), false));
        }
        List<Object> accessories = new ArrayList<>(4);
        for (GearSlot s : GearSlot.ACCESSORY_SLOTS) {
            accessories.add(toWynntilsSavableGear(gear.get(s), false));
        }

        Constructor<?> spCtor = clsSavableSkillPointSet.getConstructor(
                int[].class, clsSavableGear, List.class, List.class);
        Object newSpSet = spCtor.newInstance(sp, weapon, armours, accessories);

        // Preserve existing tomes if build already exists, else read current tomes from Models.Character
        Object tomes = null;
        Object existingLoadout = servicesLoadout.getClass()
                .getMethod("getLoadout", String.class)
                .invoke(servicesLoadout, buildName);
        if (existingLoadout != null) {
            tomes = existingLoadout.getClass().getMethod("tomes").invoke(existingLoadout);
        }
        if (tomes == null && modelsCharacter != null) {
            try {
                tomes = modelsCharacter.getClass().getMethod("getCurrentTomeSet").invoke(modelsCharacter);
            } catch (Throwable ignored) {
            }
        }

        Class<?> clsSavableTomeSet = Class.forName("com.wynntils.models.character.type.SavableTomeSet");
        Method saveMethod = servicesLoadout.getClass().getMethod(
                "saveSkillPointLoadoutAndTomes", String.class, clsSavableSkillPointSet, clsSavableTomeSet);
        saveMethod.invoke(servicesLoadout, buildName, newSpSet, tomes);
        return true;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object toWynntilsSavableGear(BuildGearPiece piece, boolean nullWhenEmpty) throws Exception {
        if (piece == null || piece.isEmpty()) {
            if (nullWhenEmpty) {
                return null;
            }
            return clsSavableGear.getConstructor().newInstance();
        }
        Object itemTypeEnum = Enum.valueOf(
                (Class<Enum>) clsItemType, piece.isCrafted() ? "CRAFTED_GEAR" : "GEAR");
        Constructor<?> ctor = clsSavableGear.getConstructor(String.class, String.class, clsItemType);
        return ctor.newInstance(piece.encoded(), piece.itemName(), itemTypeEnum);
    }

    // ---- Disk fallback helpers ----

    private Optional<Path> findWynntilsStorageFile() {
        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            Path storageDir = gameDir.resolve("wynntils").resolve("storage");
            if (!Files.isDirectory(storageDir)) {
                return Optional.empty();
            }
            // Prefer exact player UUID file if known
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                String uuidNoDash = mc.player.getUUID().toString().replace("-", "");
                Path exact = storageDir.resolve(uuidNoDash + ".data.json");
                if (Files.isRegularFile(exact)) {
                    return Optional.of(exact);
                }
            }
            // Otherwise newest *.data.json
            try (Stream<Path> stream = Files.list(storageDir)) {
                return stream.filter(p -> p.getFileName().toString().endsWith(".data.json"))
                        .max(Comparator.comparingLong(p -> {
                            try {
                                return Files.getLastModifiedTime(p).toMillis();
                            } catch (IOException e) {
                                return 0L;
                            }
                        }));
            }
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    private void ensureLocalFallbackLoaded() {
        if (localFallbackLoaded) {
            return;
        }
        localFallbackLoaded = true;
        try {
            Path path = localFallbackPath();
            if (Files.isRegularFile(path)) {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                localFallbackBuilds = new ArrayList<>(parseWynntilsDataJson(json));
            }
        } catch (Throwable ignored) {
        }
    }

    private void saveLocalFallback() {
        try {
            JsonObject root = new JsonObject();
            JsonObject map = new JsonObject();
            for (BuildLoadout b : localFallbackBuilds) {
                JsonObject bo = new JsonObject();
                bo.addProperty("name", b.name());
                bo.addProperty("type", b.loadoutType());
                bo.addProperty("favorited", b.favorited());
                JsonObject sp = new JsonObject();
                sp.addProperty("strength", b.skillPoint(0));
                sp.addProperty("dexterity", b.skillPoint(1));
                sp.addProperty("intelligence", b.skillPoint(2));
                sp.addProperty("defence", b.skillPoint(3));
                sp.addProperty("agility", b.skillPoint(4));
                BuildGearPiece w = b.piece(GearSlot.WEAPON);
                if (!w.isEmpty()) {
                    sp.add("weapon", toGearJson(w));
                }
                JsonArray arm = new JsonArray();
                for (GearSlot s : GearSlot.ARMOR_SLOTS) {
                    arm.add(toGearJson(b.piece(s)));
                }
                sp.add("armourNames", arm);
                JsonArray acc = new JsonArray();
                for (GearSlot s : GearSlot.ACCESSORY_SLOTS) {
                    acc.add(toGearJson(b.piece(s)));
                }
                sp.add("accessoryNames", acc);
                bo.add("skillPoints", sp);
                map.add(b.name(), bo);
            }
            root.add("service.loadout.loadouts", map);
            Path path = localFallbackPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            WynnMeStorageClient.LOGGER.warn("Failed saving local fallback builds", e);
        }
    }

    private static JsonObject toGearJson(BuildGearPiece p) {
        JsonObject o = new JsonObject();
        o.addProperty("encoded", p.encoded());
        o.addProperty("itemName", p.itemName());
        o.addProperty("itemType", p.itemType());
        return o;
    }

    private static Path localFallbackPath() {
        return FabricLoader.getInstance()
                .getConfigDir()
                .resolve("wynnmestorage")
                .resolve("builds_fallback.json");
    }

    private static String strOr(JsonObject obj, String key, String def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return def;
        }
        return obj.get(key).getAsString();
    }

    private static int intOr(JsonObject obj, String key, int def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return def;
        }
        try {
            return obj.get(key).getAsInt();
        } catch (Exception e) {
            return def;
        }
    }

    private static String strObj(Object obj, String def) {
        return obj == null ? def : obj.toString();
    }

    /**
     * Convenience map for debug/status display.
     */
    public Map<String, String> diagnosticSummary() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("source", lastSyncSource.name());
        map.put("live", String.valueOf(isWynntilsLive()));
        return map;
    }
}
