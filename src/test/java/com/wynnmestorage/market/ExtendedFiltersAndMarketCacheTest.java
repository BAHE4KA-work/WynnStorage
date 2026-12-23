package com.wynnmestorage.market;

import static org.junit.jupiter.api.Assertions.*;

import com.wynnmestorage.model.AdvancedFilterState;
import com.wynnmestorage.model.AdvancedFilterState.StatFilterRule;
import com.wynnmestorage.model.BankItemEntry;
import com.wynnmestorage.model.CraftingProfession;
import com.wynnmestorage.model.ItemCategory;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.ItemFilterQuery;
import com.wynnmestorage.model.ItemMetadata;
import com.wynnmestorage.model.ItemStat;
import com.wynnmestorage.model.SlotRef;
import com.wynnmestorage.model.SortMode;
import com.wynnmestorage.model.WynnRarity;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ExtendedFiltersAndMarketCacheTest {

    @Test
    void parsesAndFormatsWynncraftCurrencies() {
        assertEquals(OptionalLong.empty(), WynnCurrency.parse(""));
        assertEquals(OptionalLong.of(500_000L), WynnCurrency.parse("500 000"));
        assertEquals(OptionalLong.of(4_096L), WynnCurrency.parse("1le"));
        assertEquals(OptionalLong.of(393_216L), WynnCurrency.parse("1.5 stx"));
        assertEquals(
                OptionalLong.of(262_144L + 2 * 4_096L + 3 * 64L + 4L),
                WynnCurrency.parse("1stx 2le 3eb 4e"));
        assertEquals(OptionalLong.of(2_500L), WynnCurrency.parse("2.5k"));
        assertEquals(OptionalLong.of(2 * 262_144L + 10 * 4_096L), WynnCurrency.parse("2 стх 10 ле"));
        assertEquals(OptionalLong.empty(), WynnCurrency.parse("10xyz"));

        assertEquals("1.00 STX", WynnCurrency.formatCompact(262_144L));
        assertEquals("1.00 LE", WynnCurrency.formatCompact(4_096L));
        assertEquals("45.0 EB", WynnCurrency.formatCompact(45 * 64L));
        assertEquals("34 E", WynnCurrency.formatCompact(34L));
    }

    @Test
    void parsesWynncraft21GearAndIngredientStatsAndProfessions() {
        // Live Wynncraft 2.1 gear tooltip format ("StatName+Val")
        ItemMetadata gear = ItemClassifier.classifyRaw(
                "Living Slime",
                0x55FFFF,
                ItemClassifier.EMBLEM_LEGGINGS,
                -1,
                false,
                "legendary",
                List.of(
                        "+0 Health",
                        "Combat Level53",
                        "Dexterity+4",
                        "Combat Experience+6%",
                        "Life Steal+46/3s",
                        "Poison+20/3s",
                        "Health Regen-13%",
                        "Thunder Damage+5%"));

        assertEquals(53, gear.combatLevel());
        assertTrue(gear.hasMatchingStat("life steal", 40, 50));
        assertTrue(gear.hasMatchingStat("ls", 46, null));
        assertTrue(gear.hasMatchingStat("xp", 5, 10));
        assertTrue(gear.hasMatchingStat("health regen", -20, -10));
        assertFalse(gear.hasMatchingStat("health regen", 0, null));
        assertTrue(gear.hasMatchingStat("thunder damage", 5, null));
        assertNull(gear.findStat("walk speed"));

        // Live Wynncraft 2.1 ingredient tooltip format (with professions + crafting stats)
        ItemMetadata ing = ItemClassifier.classifyRaw(
                "Glowing Tree Sap",
                ItemClassifier.COLOR_INGREDIENT,
                (char) 0,
                3,
                false,
                "",
                List.of(
                        "14 Crafting Level",
                        "Can be used in recipes for",
                        "Jeweling",
                        "Durability-66",
                        "Min. Dexterity+5",
                        "Spell Damage+5",
                        "Thunder Damage+3% to +5%"));

        assertEquals(ItemCategory.INGREDIENT, ing.category());
        assertEquals(14, ing.combatLevel());
        assertTrue(ing.hasProfession(CraftingProfession.JEWELING));
        assertFalse(ing.hasProfession(CraftingProfession.COOKING));
        assertTrue(ing.hasMatchingStat("durability", -80, -50));
        assertTrue(ing.hasMatchingStat("прочность", -70, -60));
        assertTrue(ing.hasMatchingStat("thunder damage", 4, 6));
        assertTrue(ing.hasMatchingStat("sd", 5, null));
    }

    @Test
    void loadsWynnTradeCatalogAndPriceBaselineAndFiltersCorrectly(@TempDir Path tempDir) throws Exception {
        // 1. Write sample item_catalog_cache.json (pet-wynntrade v3 schema)
        String catalogJson = """
                {
                  "version": 3,
                  "fetched_at_unix": 1797882680,
                  "entries": {
                    "radiant seeds": {
                      "level": 74,
                      "is_combat": false,
                      "ingredient": {
                        "skills": ["armouring", "tailoring"],
                        "stats": [
                          {"api_name": "gatherXpBonus", "display_name": "Gathering XP Bonus", "unit": "PERCENT", "min": 3, "max": 4},
                          {"api_name": "thunderDamage", "display_name": "Thunder Damage", "unit": "PERCENT", "min": 8, "max": 10}
                        ],
                        "durability_modifier": -86,
                        "strength_req": 0, "dexterity_req": 12, "intelligence_req": 0, "defence_req": 0, "agility_req": 0,
                        "duration": 0, "charges": 0,
                        "pos_modifiers": {"left": 0, "right": 0, "above": 0, "under": 0, "touching": 15, "not_touching": 0}
                      }
                    }
                  }
                }
                """;
        Files.writeString(tempDir.resolve("item_catalog_cache.json"), catalogJson, StandardCharsets.UTF_8);

        // 2. Write sample client_price_baseline.json (pet-wynntrade ClientBaselineStore schema)
        String baselineJson = """
                {
                  "saved_at": "2026-12-23 18:00 UTC",
                  "medians": {
                    "radiant seeds|2|0": 8192.0,
                    "warp|-|0": 1048576.0,
                    "water powder|6|0": 4096.0
                  }
                }
                """;
        Files.writeString(tempDir.resolve("client_price_baseline.json"), baselineJson, StandardCharsets.UTF_8);

        // 3. Write exported listings JSON to verify median fallback calculation
        String listingsJson = """
                [
                  {"name": "Decay Core", "tier": 3, "shiny": false, "listing_price": 1000, "amount": 1},
                  {"name": "Decay Core", "tier": 3, "shiny": false, "listing_price": 3000, "amount": 1},
                  {"name": "Decay Core", "tier": 3, "shiny": false, "listing_price": 2000, "amount": 1}
                ]
                """;
        Files.writeString(tempDir.resolve("wynntrade_client_listings.json"), listingsJson, StandardCharsets.UTF_8);

        WynnTradeCache cache = new WynnTradeCache();
        cache.loadFromDirectory(tempDir, null);

        assertEquals(1, cache.catalogCount());
        assertEquals(4, cache.priceCount());

        WynnTradeCache.CatalogEntry catEntry = cache.lookupCatalog("Radiant Seeds");
        assertNotNull(catEntry);
        assertEquals(74, catEntry.level());
        assertTrue(catEntry.professions().contains(CraftingProfession.ARMOURING));
        assertTrue(catEntry.professions().contains(CraftingProfession.TAILORING));

        // Classify Radiant Seeds enriched with catalog
        ItemMetadata seedsMeta = ItemClassifier.classifyRaw(
                "Radiant Seeds",
                ItemClassifier.COLOR_INGREDIENT,
                (char) 0,
                2,
                false,
                "",
                List.of("74 Crafting Level"),
                catEntry);

        assertEquals(OptionalLong.of(8_192L), cache.lookupUnitPrice(seedsMeta));
        assertTrue(seedsMeta.hasProfession(CraftingProfession.ARMOURING));
        assertTrue(seedsMeta.hasMatchingStat("thunder damage", 9, 12));
        assertTrue(seedsMeta.hasMatchingStat("touching", 10, null));
        assertTrue(seedsMeta.hasMatchingStat("durability", -100, -80));

        // Powder Roman numeral normalization ("Water Powder VI" -> "water powder|6|0")
        ItemMetadata powderMeta = ItemClassifier.classifyRaw("Water Powder VI", 0x55FFFF, List.of("Powder Master"));
        assertEquals(OptionalLong.of(4_096L), cache.lookupUnitPrice(powderMeta));

        // Exported listings median calculation (median of 1000, 2000, 3000 = 2000)
        ItemMetadata decayMeta = ItemClassifier.classifyRaw(
                "Decay Core", ItemClassifier.COLOR_INGREDIENT, (char) 0, 3, false, "", List.of("80 Crafting Level"));
        assertEquals(OptionalLong.of(2_000L), cache.lookupUnitPrice(decayMeta));

        // Built-in Liquid Emerald exact price
        ItemMetadata leMeta = ItemClassifier.classifyRaw("Liquid Emerald", 0x55FF55, List.of());
        assertEquals(OptionalLong.of(4_096L), cache.lookupUnitPrice(leMeta));

        // Test AdvancedFilterState + inline queries + SortMode.PRICE
        BankItemEntry seedsEntry = new BankItemEntry(ItemStack.EMPTY, seedsMeta, 10, List.of(new SlotRef(1, 0, 10)), true);
        BankItemEntry decayEntry = new BankItemEntry(ItemStack.EMPTY, decayMeta, 5, List.of(new SlotRef(1, 1, 5)), true);
        ItemMetadata warpMeta = ItemClassifier.classifyRaw(
                "Warp", 0xAA00AA, ItemClassifier.EMBLEM_WAND, -1, false, "mythic",
                List.of("Combat Level 99", "Walk Speed+160%", "Mana Regen-15/5s"));
        BankItemEntry warpEntry = new BankItemEntry(ItemStack.EMPTY, warpMeta, 1, List.of(new SlotRef(2, 0, 1)), true);

        // Filter by profession + stat + price
        AdvancedFilterState adv = new AdvancedFilterState();
        adv.minLevelText = "70";
        adv.maxLevelText = "80";
        adv.professions.add(CraftingProfession.ARMOURING);
        adv.minPriceText = "1le";
        adv.maxPriceText = "5le";
        adv.statRules.clear();
        adv.statRules.add(new StatFilterRule("thunder damage", "8", ""));
        adv.statRules.add(new StatFilterRule("touching", "10", ""));
        adv.statMatchAll = true;

        ItemFilterQuery emptyQ = ItemFilterQuery.parse("");
        assertTrue(emptyQ.matches(seedsEntry, ItemCategory.ALL, null, null, 0, true, adv, cache));
        assertFalse(emptyQ.matches(decayEntry, ItemCategory.ALL, null, null, 0, true, adv, cache));
        assertFalse(emptyQ.matches(warpEntry, ItemCategory.ALL, null, null, 0, true, adv, cache));

        // Inline tokens: $prof:armouring $price>=2le $stat:thunder_damage>=9
        ItemFilterQuery inlineQ = ItemFilterQuery.parse("$prof:armouring $price>=2le $stat:thunder_damage>=9");
        assertTrue(inlineQ.matches(seedsEntry, ItemCategory.ALL, null, null, 0, true, null, cache));
        assertFalse(inlineQ.matches(warpEntry, ItemCategory.ALL, null, null, 0, true, null, cache));

        // Price sorting descending: Warp (1,048,576) > Radiant Seeds (8,192) > Decay Core (2,000)
        List<BankItemEntry> list = new ArrayList<>(List.of(decayEntry, seedsEntry, warpEntry));
        list.sort(ItemFilterQuery.comparator(SortMode.PRICE, true, null, cache, false));
        assertEquals("Warp", list.get(0).metadata().plainName());
        assertEquals("Radiant Seeds", list.get(1).metadata().plainName());
        assertEquals("Decay Core", list.get(2).metadata().plainName());
    }

    @Test
    void extractsUnitPriceFromTradeMarketLore() {
        assertEquals(
                1_250L,
                PassiveMarketPriceRecorder.extractUnitPriceFromLines(
                        List.of("Crafting Ingredient", "Price:", " - 16 x 1,250²")));
        assertEquals(
                48_000L,
                PassiveMarketPriceRecorder.extractUnitPriceFromLines(
                        List.of("Price: ✔ 48,000²")));
    }
}
