package com.wynnmestorage.market;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.bank.ComponentStyleUtil;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.ItemMetadata;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * 100% passive, read-only observer for Wynncraft's Trade Market screens.
 * Records observed unit listing prices into config/wynnmestorage/market_prices.json
 * (using the same ClientBaselineStore JSON format as pet-wynntrade) as a fallback
 * whenever pet-wynntrade's client_price_baseline.json is not yet present on disk.
 * Never clicks slots or sends packets.
 */
public final class PassiveMarketPriceRecorder {
    private static final String TM_MAIN_GLYPH = "\uDAFF\uDFE8\uE011";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter UTC_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private static final Pattern PRICE_AFTER_HEADER = Pattern.compile(
            "^\\s*[-•*]?\\s*(?:[✖✔]\\s*)?(?:(?<amount>[\\d,]+)\\s*[x×]\\s*)?(?:[✖✔]\\s*)?(?<price>[\\d,]+)(?![\\d,%]).*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE_INLINE = Pattern.compile(
            "Price\\s*:\\s*(?:[✖✔]\\s*)?(?:(?<amount>[\\d,]+)\\s*[x×]\\s*)?(?:[✖✔]\\s*)?(?<price>[\\d,]+)(?![\\d,%]).*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE_EMERALD_MARKER = Pattern.compile(
            "(?:^|[-•*\\s✖✔])(?:(?<amount>[\\d,]+)\\s*[x×]\\s*)?(?:[✖✔]\\s*)?(?<price>[\\d,]+)\\s*²");

    private static final Map<String, List<Long>> SESSION_SAMPLES = new HashMap<>();
    private static long lastScanMs = 0L;
    private static int lastSnapshotHash = 0;

    private PassiveMarketPriceRecorder() {}

    public static void onClientTickScreen(ContainerScreen screen) {
        if (screen == null) return;
        long now = System.currentTimeMillis();
        if (now - lastScanMs < 400L) {
            return;
        }
        String rawTitle = screen.getTitle().getString();
        String cleanTitle = ComponentStyleUtil.cleanDisplayText(rawTitle).toLowerCase(Locale.ROOT);
        if (!rawTitle.contains(TM_MAIN_GLYPH) && !cleanTitle.contains("trade market")) {
            return;
        }
        lastScanMs = now;

        List<Slot> slots = screen.getMenu().slots;
        int limit = Math.min(45, slots.size());
        int hash = 1;
        for (int i = 0; i < limit; i++) {
            ItemStack st = slots.get(i).getItem();
            hash = 31 * hash + (st.isEmpty() ? 0 : st.getHoverName().getString().hashCode() ^ st.getCount());
        }
        if (hash == lastSnapshotHash) {
            return;
        }
        lastSnapshotHash = hash;

        boolean updatedAny = false;
        for (int i = 0; i < limit; i++) {
            ItemStack st = slots.get(i).getItem();
            if (st.isEmpty()) continue;
            long unitPrice = extractUnitPriceFromLore(st);
            if (unitPrice <= 0L) continue;

            ItemMetadata meta = ItemClassifier.classify(st);
            String norm = WynnTradeCache.normalizeLookupName(meta.plainName());
            if (norm.isEmpty()) continue;
            String tierStr = meta.ingredientTier() > 0 ? String.valueOf(meta.ingredientTier()) : "-";
            String key = WynnTradeCache.makePriceKey(norm, tierStr, meta.shiny() ? 1 : 0);

            List<Long> samples = SESSION_SAMPLES.computeIfAbsent(key, k -> new ArrayList<>());
            if (samples.size() < 40) {
                samples.add(unitPrice);
                updatedAny = true;
            }
        }

        if (updatedAny) {
            flushToDisk();
        }
    }

    public static long extractUnitPriceFromLore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return 0L;
        List<String> lines = new ArrayList<>();
        for (Component c : lore.lines()) {
            String cleaned = ComponentStyleUtil.cleanDisplayText(c.getString());
            if (!cleaned.isEmpty()) {
                lines.add(cleaned);
            }
        }
        return extractUnitPriceFromLines(lines);
    }

    public static long extractUnitPriceFromLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) return 0L;
        boolean afterPriceHeader = false;
        for (String line : lines) {
            Matcher inline = PRICE_INLINE.matcher(line);
            if (inline.find()) {
                long p = parsePositiveLong(inline.group("price"));
                if (p > 0) return p;
            }
            if (line.equalsIgnoreCase("Price:") || line.toLowerCase(Locale.ROOT).startsWith("price:")) {
                afterPriceHeader = true;
                continue;
            }
            if (afterPriceHeader) {
                Matcher after = PRICE_AFTER_HEADER.matcher(line);
                if (after.matches()) {
                    long p = parsePositiveLong(after.group("price"));
                    if (p > 0) return p;
                }
                afterPriceHeader = false;
            }
            Matcher em = PRICE_EMERALD_MARKER.matcher(line);
            if (em.find()) {
                long p = parsePositiveLong(em.group("price"));
                if (p > 0) return p;
            }
        }
        return 0L;
    }

    private static void flushToDisk() {
        Path file = WynnTradeCache.resolveLocalMarketFile();
        if (file == null) return;
        try {
            Map<String, Double> medians = new TreeMap<>();
            if (Files.isRegularFile(file)) {
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    JsonElement el = JsonParser.parseReader(r);
                    if (el.isJsonObject() && el.getAsJsonObject().has("medians")) {
                        JsonObject m = el.getAsJsonObject().getAsJsonObject("medians");
                        for (Map.Entry<String, JsonElement> e : m.entrySet()) {
                            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) {
                                medians.put(e.getKey(), e.getValue().getAsDouble());
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // Start fresh if malformed
                }
            }
            for (Map.Entry<String, List<Long>> e : SESSION_SAMPLES.entrySet()) {
                List<Long> sorted = new ArrayList<>(e.getValue());
                Collections.sort(sorted);
                long med = sorted.get(sorted.size() / 2);
                if (med > 0) {
                    medians.put(e.getKey(), (double) med);
                }
            }
            JsonObject root = new JsonObject();
            root.addProperty("saved_at", UTC_FMT.format(Instant.now()));
            JsonObject medObj = new JsonObject();
            for (Map.Entry<String, Double> e : medians.entrySet()) {
                medObj.addProperty(e.getKey(), e.getValue());
            }
            root.add("medians", medObj);

            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
            WynnTradeCache.get().ensureLoaded(true);
        } catch (Exception ex) {
            WynnMeStorageClient.LOGGER.debug("Failed to save passive market price cache: {}", ex.getMessage());
        }
    }

    private static long parsePositiveLong(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try {
            long v = Long.parseLong(s.replace(",", "").trim());
            return v > 0 ? v : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
