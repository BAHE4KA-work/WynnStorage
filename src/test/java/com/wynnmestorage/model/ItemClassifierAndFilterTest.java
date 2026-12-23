package com.wynnmestorage.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

final class ItemClassifierAndFilterTest {

    @Test
    void classifiesWynncraft21ItemsAccurately() {
        // Modern Wynncraft 2.1 Mythic Weapon with emblem + "Combat Level" + "DPS"
        ItemMetadata mythicWand = ItemClassifier.classifyRaw(
                "\uDAFC\uDC00Warp\uDAFC\uDC00",
                0xAA00AA,
                ItemClassifier.EMBLEM_WAND,
                -1,
                false,
                "mythic",
                List.of("1,240 DPS", "Very Fast (3.1 hits/s)", "Combat Level 99"));
        assertEquals("Warp", mythicWand.plainName());
        assertEquals(WynnRarity.MYTHIC, mythicWand.rarity());
        assertEquals(ItemCategory.WEAPON, mythicWand.category());
        assertEquals(99, mythicWand.combatLevel());
        assertFalse(mythicWand.protectedUiItem());

        // Prefix-style Combat Level ("53 Combat Level") from live Wynncraft 2.1 NBT cache
        ItemMetadata prefixCombat = ItemClassifier.classifyRaw(
                "Olux's Prized Wand",
                0x55FFFF,
                ItemClassifier.EMBLEM_WAND,
                -1,
                false,
                "legendary",
                List.of("53 Combat Level"));
        assertEquals(53, prefixCombat.combatLevel());

        // Regression test: Fabled Helmet with Fire Damage % bonus MUST be ARMOR, never WEAPON!
        ItemMetadata fabledHelmet = ItemClassifier.classifyRaw(
                "\uDAFC\uDC00Brainwash\uDAFC\uDC00",
                0xFF5555,
                ItemClassifier.EMBLEM_HELMET,
                -1,
                false,
                "fabled",
                List.of("+2500 Health", "+18% Fire Damage", "+15% Earth Damage", "Combat Level 92"));
        assertEquals(ItemCategory.ARMOR, fabledHelmet.category());
        assertEquals(WynnRarity.FABLED, fabledHelmet.rarity());
        assertEquals(92, fabledHelmet.combatLevel());

        // Regression test: Helmet WITHOUT emblem but with "+2500 Health" and elemental damage bonus MUST still be ARMOR!
        ItemMetadata fallbackHelmet = ItemClassifier.classifyRaw(
                "Aries",
                0x55FFFF,
                List.of("+2800 Health", "+22% Earth Damage", "Combat Level 92"));
        assertEquals(ItemCategory.ARMOR, fallbackHelmet.category());
        assertEquals(WynnRarity.LEGENDARY, fallbackHelmet.rarity());

        // Live Wynncraft 2.1 Ingredient format: number BEFORE "Crafting Level" ("14 Crafting Level"!)
        ItemMetadata liveIngredient = ItemClassifier.classifyRaw(
                "\uDAFC\uDC00Zombie Eye\uDAFC\uDC00",
                ItemClassifier.COLOR_INGREDIENT,
                (char) 0,
                1,
                false,
                "",
                List.of("14 Crafting Level", "Can be used in recipes for Cooking"));
        assertEquals("Zombie Eye", liveIngredient.plainName());
        assertEquals(ItemCategory.INGREDIENT, liveIngredient.category());
        assertEquals(1, liveIngredient.ingredientTier());
        assertEquals(14, liveIngredient.combatLevel());
        assertEquals(WynnRarity.NORMAL, liveIngredient.rarity());

        // Suffix-style Ingredient ("Crafting Level 100") also supported
        ItemMetadata modernIngredient = ItemClassifier.classifyRaw(
                "\uDAFC\uDC00Borange Fluff\uDAFC\uDC00",
                ItemClassifier.COLOR_INGREDIENT,
                (char) 0,
                3,
                false,
                "",
                List.of("Crafting Level 100", "+25% Walk Speed"));
        assertEquals("Borange Fluff", modernIngredient.plainName());
        assertEquals(ItemCategory.INGREDIENT, modernIngredient.category());
        assertEquals(3, modernIngredient.ingredientTier());
        assertEquals(100, modernIngredient.combatLevel());

        // Modern Wynncraft 2.1 Material (#3CB0E6 name color + Mining Level 40)
        ItemMetadata modernMaterial = ItemClassifier.classifyRaw(
                "\uDAFC\uDC00Gold Ingot\uDAFC\uDC00",
                ItemClassifier.COLOR_MATERIAL,
                (char) 0,
                2,
                false,
                "",
                List.of("Mining Level 40"));
        assertEquals(ItemCategory.MATERIAL, modernMaterial.category());
        assertEquals(2, modernMaterial.ingredientTier());
        assertEquals(40, modernMaterial.combatLevel());

        // Unidentified Ring with Level Range
        ItemMetadata unidRing = ItemClassifier.classifyRaw(
                "Unidentified Ring",
                0x55FFFF,
                (char) 0,
                -1,
                true,
                "legendary",
                List.of("96-100 Level Range"));
        assertEquals(ItemCategory.ACCESSORY, unidRing.category());
        assertEquals(WynnRarity.LEGENDARY, unidRing.rarity());
        assertEquals(96, unidRing.combatLevel());
        assertTrue(unidRing.unidentified());

        // Powder & Emerald & Scroll & Protected UI item
        ItemMetadata powder = ItemClassifier.classifyRaw(
                "Fire Powder VI", 0xFF5555, List.of("Take this to a Powder Master"));
        assertEquals(ItemCategory.POWDER, powder.category());

        ItemMetadata emerald = ItemClassifier.classifyRaw(
                "Liquid Emerald", 0x55FF55, List.of("Worth 4096 Emeralds"));
        assertEquals(ItemCategory.EMERALD, emerald.category());

        ItemMetadata scroll = ItemClassifier.classifyRaw(
                "Detlas Teleportation Scroll [3/3]",
                ItemClassifier.COLOR_TELEPORT_SCROLL,
                (char) 0,
                -1,
                false,
                "",
                List.of("Teleports you to Detlas"));
        assertEquals(ItemCategory.CONSUMABLE, scroll.category());

        ItemMetadata compass = ItemClassifier.classifyRaw(
                "Character Info", 0xFFAA00, List.of("View your skills and stats"));
        assertTrue(compass.protectedUiItem());
    }

    @Test
    void parsesAdvancedSearchQueries() {
        ItemFilterQuery q = ItemFilterQuery.parse("@mythic $lv:95-105 p:3 warp");
        assertNotNull(q);

        ItemFilterQuery qStars = ItemFilterQuery.parse("t:3 fluff");
        assertNotNull(qStars);
    }
}
