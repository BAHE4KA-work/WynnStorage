package com.wynnmestorage.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.model.BankItemEntry;
import com.wynnmestorage.model.CraftingProfession;
import com.wynnmestorage.model.ItemCategory;
import com.wynnmestorage.model.ItemMetadata;
import com.wynnmestorage.model.ItemStat;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Reads local item catalog & market price caches from pet-wynntrade
 * (item_catalog_cache.json, client_price_baseline.json, and exported *_listings.json)
 * plus Wynn ME Storage's own passive Trade Market price cache (config/wynnmestorage/market_prices.json).
 * Purely local disk IO — never makes external network calls.
 */
public final class WynnTradeCache {
    public static final String DEFAULT_WYNNTRADE_DIR = "D:\\Dev\\Projects\\pet-wynntrade";
    private static final String CATALOG_FILE = "item_catalog_cache.json";
    private static final String BASELINE_FILE = "client_price_baseline.json";
    private static final String LOCAL_MARKET_FILE = "market_prices.json";

    private static final Pattern ROLL_PCT_SUFFIX = Pattern.compile("\\s*\\[\\d+(?:\\.\\d+)?%]\\s*$");
    private static final Pattern REROLL_SUFFIX = Pattern.compile("\\s*\\[\\d+]\\s*$");
    private static final Pattern STAR_SUFFIX = Pattern.compile("\\s*\\[[★☆✪✫✦]+]\\s*$");
    private static final Pattern POWDER_ROMAN =
            Pattern.compile("^(water|fire|thunder|air|earth)\\s+powder\\s+(i{1,3}|iv|vi?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMP_ROMAN =
            Pattern.compile("^corkian\\s+amplifier\\s+(i{1,3}|iv)$", Pattern.CASE_INSENSITIVE);

    public record CatalogEntry(
            int level,
            boolean isCombat,
            String classReq,
            Set<CraftingProfession> professions,
            List<ItemStat> ingredientStats) {}

    private static final WynnTradeCache INSTANCE = new WynnTradeCache();

    private volatile Map<String, CatalogEntry> catalogEntries = Map.of();
    private volatile Map<String, Long> marketUnitPrices = Map.of();
    private volatile String priceSavedAt = "";
    private volatile String activeDirDisplay = "";
    private long lastCatalogMtime = -1L;
    private long lastPriceStamp = -1L;
    private String lastCheckedDir = null;
    private long lastCheckWallMs = 0L;

    public WynnTradeCache() {}

    public static WynnTradeCache get() {
        return INSTANCE;
    }

    public int catalogCount() {
        return catalogEntries.size();
    }

    public int priceCount() {
        return marketUnitPrices.size();
    }

    public String priceSavedAt() {
        return priceSavedAt;
    }

    public String activeDirDisplay() {
        return activeDirDisplay;
    }

    /**
     * Ensures caches are loaded and automatically reloads if any cache file changed on disk.
     * Throttled to at most once every 3 seconds unless {@code force} is true.
     */
    public synchronized void ensureLoaded(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && lastCheckedDir != null && (now - lastCheckWallMs) < 3000L) {
            return;
        }
        lastCheckWallMs = now;

        Path externalDir = resolveExternalDir();
        Path localMarketFile = resolveLocalMarketFile();
        String dirKey = externalDir != null ? externalDir.toAbsolutePath().toString() : "";
        boolean dirChanged = !dirKey.equals(lastCheckedDir);
        lastCheckedDir = dirKey;
        activeDirDisplay = dirKey;

        // 1. Check catalog mtime
        Path catalogPath = externalDir != null ? externalDir.resolve(CATALOG_FILE) : null;
        long catMtime = fileMtime(catalogPath);
        if (force || dirChanged || catMtime != lastCatalogMtime) {
            lastCatalogMtime = catMtime;
            if (catalogPath != null && Files.isRegularFile(catalogPath)) {
                this.catalogEntries = parseCatalogFile(catalogPath);
            } else {
                this.catalogEntries = Map.of();
            }
        }

        // 2. Check market price files combined mtime stamp
        long priceStamp = computePriceStamp(externalDir, localMarketFile);
        if (force || dirChanged || priceStamp != lastPriceStamp) {
            lastPriceStamp = priceStamp;
            reloadPricesFromPaths(externalDir, localMarketFile);
        }
    }

    /**
     * Direct loader for unit tests or custom cache paths (no FabricLoader/ModConfig dependency).
     */
    public synchronized void loadFromDirectory(Path externalDir, Path localMarketFile) {
        this.activeDirDisplay = externalDir != null ? externalDir.toString() : "";
        Path catalogPath = externalDir != null ? externalDir.resolve(CATALOG_FILE) : null;
        this.catalogEntries = (catalogPath != null && Files.isRegularFile(catalogPath))
                ? parseCatalogFile(catalogPath)
                : Map.of();
        reloadPricesFromPaths(externalDir, localMarketFile);
        this.lastCatalogMtime = fileMtime(catalogPath);
        this.lastPriceStamp = computePriceStamp(externalDir, localMarketFile);
        this.lastCheckedDir = this.activeDirDisplay;
        this.lastCheckWallMs = System.currentTimeMillis();
    }

    /**
     * Looks up catalog metadata (level, crafting professions, ingredient resulting stats)
     * by plain item name.
     */
    public CatalogEntry lookupCatalog(String plainName) {
        if (plainName == null || plainName.isBlank() || catalogEntries.isEmpty()) {
            return null;
        }
        String norm = normalizeLookupName(plainName);
        CatalogEntry exact = catalogEntries.get(norm);
        if (exact != null) {
            return exact;
        }
        // Try without trailing roman numerals or tier markers if needed
        return null;
    }

    /**
     * Looks up the cached market unit price (in Emeralds) for an item.
     * Built-in exact values are returned for Emeralds / Emerald Blocks / Liquid Emeralds.
     */
    public OptionalLong lookupUnitPrice(ItemMetadata meta) {
        if (meta == null || meta.plainNameLower().isEmpty()) {
            return OptionalLong.empty();
        }
        String lower = meta.plainNameLower();
        if (lower.equals("emerald")) {
            return OptionalLong.of(1L);
        }
        if (lower.equals("emerald block")) {
            return OptionalLong.of(WynnCurrency.EMERALDS_PER_EB);
        }
        if (lower.equals("liquid emerald")) {
            return OptionalLong.of(WynnCurrency.EMERALDS_PER_LE);
        }
        if (marketUnitPrices.isEmpty()) {
            return OptionalLong.empty();
        }

        String norm = normalizeLookupName(meta.plainName());
        Integer tier = meta.ingredientTier() > 0 ? meta.ingredientTier() : null;

        // Normalize powders ("water powder iv" -> name="water powder", tier=4)
        Matcher pm = POWDER_ROMAN.matcher(norm);
        if (pm.matches()) {
            norm = pm.group(1).toLowerCase(Locale.ROOT) + " powder";
            tier = parseRoman(pm.group(2));
        } else {
            Matcher am = AMP_ROMAN.matcher(norm);
            if (am.matches()) {
                norm = "corkian amplifier";
                tier = parseRoman(am.group(1));
            }
        }

        int shinyFlag = meta.shiny() ? 1 : 0;
        String tierStr = tier != null ? String.valueOf(tier) : "-";

        // Priority lookup order matching pet-wynntrade ClientBaselineStore keys
        Long p = marketUnitPrices.get(makePriceKey(norm, tierStr, shinyFlag));
        if (p != null && p > 0) return OptionalLong.of(p);

        if (!"-".equals(tierStr)) {
            p = marketUnitPrices.get(makePriceKey(norm, "-", shinyFlag));
            if (p != null && p > 0) return OptionalLong.of(p);
        }
        if (shinyFlag == 1) {
            p = marketUnitPrices.get(makePriceKey(norm, tierStr, 0));
            if (p != null && p > 0) return OptionalLong.of(p);
            if (!"-".equals(tierStr)) {
                p = marketUnitPrices.get(makePriceKey(norm, "-", 0));
                if (p != null && p > 0) return OptionalLong.of(p);
            }
        }
        // Fallback: if item has no tier parsed (e.g. generic lookup), match any bare name entry
        p = marketUnitPrices.get(norm);
        if (p != null && p > 0) return OptionalLong.of(p);

        return OptionalLong.empty();
    }

    public OptionalLong lookupStackPrice(BankItemEntry entry) {
        if (entry == null) {
            return OptionalLong.empty();
        }
        OptionalLong unit = lookupUnitPrice(entry.metadata());
        if (unit.isEmpty()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(unit.getAsLong() * Math.max(1, entry.totalCount()));
    }

    public static String makePriceKey(String normalizedName, String tierOrDash, int shinyFlag) {
        return normalizedName.trim().toLowerCase(Locale.ROOT) + "|" + tierOrDash + "|" + shinyFlag;
    }

    public static String normalizeLookupName(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.regionMatches(true, 0, "unidentified ", 0, "unidentified ".length())) {
            s = s.substring("unidentified ".length()).trim();
        }
        if (s.regionMatches(true, 0, "shiny ", 0, "shiny ".length())) {
            s = s.substring("shiny ".length()).trim();
        }
        if (s.startsWith("✦")) {
            s = s.substring(1).trim();
        }
        s = ROLL_PCT_SUFFIX.matcher(s).replaceFirst("").trim();
        s = REROLL_SUFFIX.matcher(s).replaceFirst("").trim();
        s = STAR_SUFFIX.matcher(s).replaceFirst("").trim();
        return s.toLowerCase(Locale.ROOT);
    }

    private void reloadPricesFromPaths(Path externalDir, Path localMarketFile) {
        Map<String, Long> merged = new HashMap<>();
        String saved = "";

        // 1. Load local passive Trade Market cache first (lower priority than pet-wynntrade)
        if (localMarketFile != null && Files.isRegularFile(localMarketFile)) {
            String s = loadBaselineOrMapInto(localMarketFile, merged);
            if (!s.isEmpty()) saved = s;
        }

        // 2. Load exported listings & price caches from pet-wynntrade directory
        if (externalDir != null && Files.isDirectory(externalDir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(externalDir, "*.json")) {
                List<Path> jsonFiles = new ArrayList<>();
                for (Path p : ds) {
                    String fn = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (fn.equals(CATALOG_FILE) || fn.equals(BASELINE_FILE)) {
                        continue;
                    }
                    if (fn.contains("listing") || fn.contains("price") || fn.contains("market") || fn.contains("baseline")) {
                        jsonFiles.add(p);
                    }
                }
                Collections.sort(jsonFiles);
                for (Path p : jsonFiles) {
                    loadListingsOrPriceFileInto(p, merged);
                }
            } catch (IOException ignored) {
                // Non-fatal
            }

            // 3. Load pet-wynntrade's authoritative client_price_baseline.json last (highest priority)
            Path baseline = externalDir.resolve(BASELINE_FILE);
            if (Files.isRegularFile(baseline)) {
                String s = loadBaselineOrMapInto(baseline, merged);
                if (!s.isEmpty()) saved = s;
            }
        }

        this.marketUnitPrices = Collections.unmodifiableMap(merged);
        this.priceSavedAt = saved;
    }

    private static Map<String, CatalogEntry> parseCatalogFile(Path catalogPath) {
        Map<String, CatalogEntry> map = new HashMap<>();
        try (Reader reader = Files.newBufferedReader(catalogPath, StandardCharsets.UTF_8)) {
            JsonElement rootEl = JsonParser.parseReader(reader);
            if (!rootEl.isJsonObject()) return map;
            JsonObject root = rootEl.getAsJsonObject();
            JsonObject entries = root.getAsJsonObject("entries");
            if (entries == null) return map;

            for (Map.Entry<String, JsonElement> e : entries.entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject obj = e.getValue().getAsJsonObject();
                int level = getInt(obj, "level", 0);
                boolean isCombat = obj.has("is_combat") && obj.get("is_combat").getAsBoolean();
                String classReq = getString(obj, "class_req", "");

                EnumSet<CraftingProfession> profs = EnumSet.noneOf(CraftingProfession.class);
                List<ItemStat> ingStats = new ArrayList<>();

                if (obj.has("ingredient") && obj.get("ingredient").isJsonObject()) {
                    JsonObject ing = obj.getAsJsonObject("ingredient");
                    if (ing.has("skills") && ing.get("skills").isJsonArray()) {
                        for (JsonElement sk : ing.getAsJsonArray("skills")) {
                            CraftingProfession prof = CraftingProfession.fromToken(sk.getAsString());
                            if (prof != null) {
                                profs.add(prof);
                            }
                        }
                    }
                    if (ing.has("stats") && ing.get("stats").isJsonArray()) {
                        for (JsonElement stEl : ing.getAsJsonArray("stats")) {
                            if (!stEl.isJsonObject()) continue;
                            JsonObject st = stEl.getAsJsonObject();
                            String display = getString(st, "display_name", "");
                            String api = getString(st, "api_name", "");
                            String unit = getString(st, "unit", "RAW");
                            int min = getInt(st, "min", 0);
                            int max = getInt(st, "max", 0);
                            if (!display.isEmpty() || !api.isEmpty()) {
                                ingStats.add(ItemStat.of(
                                        display.isEmpty() ? api : display, api, min, max, unit));
                            }
                        }
                    }
                    addModifierStat(ingStats, "Durability", "durability", getInt(ing, "durability_modifier", 0), "RAW");
                    addModifierStat(ingStats, "Duration", "duration", getInt(ing, "duration", 0), "SECONDS");
                    addModifierStat(ingStats, "Charges", "charges", getInt(ing, "charges", 0), "RAW");
                    addModifierStat(ingStats, "Min. Strength", "strengthRequirement", getInt(ing, "strength_req", 0), "RAW");
                    addModifierStat(ingStats, "Min. Dexterity", "dexterityRequirement", getInt(ing, "dexterity_req", 0), "RAW");
                    addModifierStat(ingStats, "Min. Intelligence", "intelligenceRequirement", getInt(ing, "intelligence_req", 0), "RAW");
                    addModifierStat(ingStats, "Min. Defence", "defenceRequirement", getInt(ing, "defence_req", 0), "RAW");
                    addModifierStat(ingStats, "Min. Agility", "agilityRequirement", getInt(ing, "agility_req", 0), "RAW");

                    if (ing.has("pos_modifiers") && ing.get("pos_modifiers").isJsonObject()) {
                        JsonObject pm = ing.getAsJsonObject("pos_modifiers");
                        addModifierStat(ingStats, "Pos Left", "posLeft", getInt(pm, "left", 0), "PERCENT");
                        addModifierStat(ingStats, "Pos Right", "posRight", getInt(pm, "right", 0), "PERCENT");
                        addModifierStat(ingStats, "Pos Above", "posAbove", getInt(pm, "above", 0), "PERCENT");
                        addModifierStat(ingStats, "Pos Under", "posUnder", getInt(pm, "under", 0), "PERCENT");
                        addModifierStat(ingStats, "Pos Touching", "posTouching", getInt(pm, "touching", 0), "PERCENT");
                        addModifierStat(ingStats, "Pos Not Touching", "posNotTouching", getInt(pm, "not_touching", 0), "PERCENT");
                    }
                }

                map.put(
                        e.getKey().trim().toLowerCase(Locale.ROOT),
                        new CatalogEntry(
                                level,
                                isCombat,
                                classReq,
                                profs.isEmpty() ? Set.of() : Collections.unmodifiableSet(profs),
                                ingStats.isEmpty() ? List.of() : Collections.unmodifiableList(ingStats)));
            }
        } catch (Exception ex) {
            WynnMeStorageClient.LOGGER.warn("Failed to parse WynnTrade catalog cache {}: {}", catalogPath, ex.getMessage());
        }
        return Collections.unmodifiableMap(map);
    }

    private static void addModifierStat(List<ItemStat> target, String display, String api, int val, String unit) {
        if (val != 0) {
            target.add(ItemStat.of(display, api, val, val, unit));
        }
    }

    private static String loadBaselineOrMapInto(Path file, Map<String, Long> out) {
        String savedAt = "";
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement el = JsonParser.parseReader(reader);
            if (!el.isJsonObject()) return savedAt;
            JsonObject obj = el.getAsJsonObject();
            savedAt = getString(obj, "saved_at", "");
            JsonObject medians = obj.has("medians") && obj.get("medians").isJsonObject()
                    ? obj.getAsJsonObject("medians")
                    : (obj.has("prices") && obj.get("prices").isJsonObject() ? obj.getAsJsonObject("prices") : obj);
            for (Map.Entry<String, JsonElement> e : medians.entrySet()) {
                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) {
                    long price = Math.round(e.getValue().getAsDouble());
                    if (price > 0) {
                        out.put(e.getKey().trim().toLowerCase(Locale.ROOT), price);
                    }
                }
            }
        } catch (Exception ex) {
            WynnMeStorageClient.LOGGER.warn("Failed to read price baseline {}: {}", file, ex.getMessage());
        }
        return savedAt;
    }

    private static void loadListingsOrPriceFileInto(Path file, Map<String, Long> out) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement el = JsonParser.parseReader(reader);
            if (el.isJsonObject()) {
                loadBaselineOrMapInto(file, out);
                return;
            }
            if (!el.isJsonArray()) return;
            JsonArray arr = el.getAsJsonArray();
            Map<String, List<Long>> grouped = new HashMap<>();
            for (JsonElement itemEl : arr) {
                if (!itemEl.isJsonObject()) continue;
                JsonObject obj = itemEl.getAsJsonObject();
                String name = getString(obj, "name", "");
                long listingPrice = getLong(obj, "listing_price", 0L);
                if (name.isEmpty() || listingPrice <= 0L) continue;
                String tierStr = (obj.has("tier") && !obj.get("tier").isJsonNull())
                        ? String.valueOf(getInt(obj, "tier", 0))
                        : "-";
                if ("0".equals(tierStr)) tierStr = "-";
                int shiny = (obj.has("shiny") && obj.get("shiny").isJsonPrimitive() && obj.get("shiny").getAsBoolean()) ? 1 : 0;
                String key = makePriceKey(normalizeLookupName(name), tierStr, shiny);
                grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(listingPrice);
            }
            for (Map.Entry<String, List<Long>> e : grouped.entrySet()) {
                List<Long> vals = e.getValue();
                Collections.sort(vals);
                long median = vals.get(vals.size() / 2);
                if (median > 0) {
                    out.put(e.getKey(), median);
                }
            }
        } catch (Exception ex) {
            WynnMeStorageClient.LOGGER.warn("Failed to parse market listings file {}: {}", file, ex.getMessage());
        }
    }

    private static Path resolveExternalDir() {
        try {
            ModConfig cfg = ModConfig.get();
            String configured = cfg != null && cfg.wynnTradeCacheDir != null ? cfg.wynnTradeCacheDir.trim() : "";
            if (!configured.isEmpty()) {
                Path p = Path.of(configured);
                if (Files.isDirectory(p)) {
                    return p;
                }
            }
        } catch (Throwable ignored) {
            // Headless unit test without FabricLoader
        }
        Path def = Path.of(DEFAULT_WYNNTRADE_DIR);
        return Files.isDirectory(def) ? def : null;
    }

    public static Path resolveLocalMarketFile() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            if (loader != null) {
                return loader.getConfigDir().resolve(WynnMeStorageClient.MOD_ID).resolve(LOCAL_MARKET_FILE);
            }
        } catch (Throwable ignored) {
            // Headless unit test
        }
        return null;
    }

    private static long computePriceStamp(Path externalDir, Path localMarketFile) {
        long stamp = fileMtime(localMarketFile);
        if (externalDir != null && Files.isDirectory(externalDir)) {
            stamp = stamp * 31 + fileMtime(externalDir.resolve(BASELINE_FILE));
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(externalDir, "*.json")) {
                for (Path p : ds) {
                    String fn = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!fn.equals(CATALOG_FILE) && (fn.contains("listing") || fn.contains("price") || fn.contains("market"))) {
                        stamp = stamp * 31 + fileMtime(p);
                    }
                }
            } catch (IOException ignored) {
                // Ignore
            }
        }
        return stamp;
    }

    private static long fileMtime(Path p) {
        if (p == null || !Files.isRegularFile(p)) return -1L;
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return -1L;
        }
    }

    private static int getInt(JsonObject o, String k, int def) {
        if (o == null || !o.has(k) || o.get(k).isJsonNull()) return def;
        try {
            return o.get(k).getAsInt();
        } catch (Exception e) {
            return def;
        }
    }

    private static long getLong(JsonObject o, String k, long def) {
        if (o == null || !o.has(k) || o.get(k).isJsonNull()) return def;
        try {
            return o.get(k).getAsLong();
        } catch (Exception e) {
            return def;
        }
    }

    private static String getString(JsonObject o, String k, String def) {
        if (o == null || !o.has(k) || o.get(k).isJsonNull()) return def;
        try {
            return o.get(k).getAsString();
        } catch (Exception e) {
            return def;
        }
    }

    private static int parseRoman(String r) {
        return switch (r.toUpperCase(Locale.ROOT)) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            case "IV" -> 4;
            case "V" -> 5;
            case "VI" -> 6;
            default -> 0;
        };
    }
}
