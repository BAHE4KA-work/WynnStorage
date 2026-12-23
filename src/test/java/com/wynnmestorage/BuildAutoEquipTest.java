package com.wynnmestorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.builds.BuildEquipPlanner;
import com.wynnmestorage.builds.BuildEquipPlanner.EquipStep;
import com.wynnmestorage.builds.BuildEquipPlanner.StepKind;
import com.wynnmestorage.builds.BuildGearMatcher;
import com.wynnmestorage.builds.BuildGearMatcher.BuildMatchReport;
import com.wynnmestorage.builds.BuildGearMatcher.CandidateItem;
import com.wynnmestorage.builds.BuildGearMatcher.Status;
import com.wynnmestorage.builds.BuildGearPiece;
import com.wynnmestorage.builds.BuildLoadout;
import com.wynnmestorage.builds.GearSlot;
import com.wynnmestorage.builds.WynntilsBuildSync;
import com.wynnmestorage.model.ItemCategory;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

class BuildAutoEquipTest {

    private static final String SAMPLE_WYNNTILS_JSON = """
            {
              "service.loadout.loadouts": {
                "Main Attack": {
                  "name": "Main Attack",
                  "type": "build",
                  "skillPoints": {
                    "strength": 33,
                    "dexterity": 18,
                    "intelligence": 17,
                    "defence": 30,
                    "agility": 36,
                    "weapon": null,
                    "armourNames": [
                      { "encoded": "ENC_CAPSTONE", "itemName": "Capstone", "itemType": "gear" },
                      { "encoded": "ENC_SKIEN", "itemName": "Skien's Fatigues", "itemType": "gear" },
                      { "encoded": "ENC_CLOVIS", "itemName": "Clovis Leg Guards", "itemType": "gear" },
                      { "encoded": "ENC_SPURS", "itemName": "Galloping Spurs", "itemType": "gear" }
                    ],
                    "accessoryNames": [
                      { "encoded": "ENC_BRASS_1", "itemName": "Brass Knuckle", "itemType": "gear" },
                      { "encoded": "ENC_BRASS_2", "itemName": "Brass Knuckle", "itemType": "gear" },
                      { "encoded": "ENC_CLOCK", "itemName": "Aberrant Clock", "itemType": "gear" },
                      { "encoded": "ENC_HEXED", "itemName": "Hexed Amulet", "itemType": "gear" }
                    ]
                  },
                  "abilityTree": { "abilities": ["Bash"], "classType": "warrior" },
                  "aspects": { "aspectNames": [], "classType": "warrior" },
                  "favorited": true
                },
                "XP": {
                  "name": "XP",
                  "type": "build",
                  "skillPoints": {
                    "strength": 31,
                    "dexterity": 14,
                    "intelligence": 13,
                    "defence": 31,
                    "agility": 37,
                    "weapon": { "encoded": "ENC_SKYFALL", "itemName": "Skyfall", "itemType": "gear" },
                    "armourNames": [
                      { "encoded": "ENC_VEIL", "itemName": "Scarlet Veil", "itemType": "gear" },
                      { "encoded": "ENC_SKIEN", "itemName": "Skien's Fatigues", "itemType": "gear" },
                      { "encoded": "ENC_PIXELS", "itemName": "Chained Pixels", "itemType": "gear" },
                      { "encoded": "ENC_SPURS", "itemName": "Galloping Spurs", "itemType": "gear" }
                    ],
                    "accessoryNames": [
                      { "encoded": "ENC_TOPAZ", "itemName": "Morph-Topaz", "itemType": "gear" },
                      { "encoded": "ENC_GOBLIN", "itemName": "Goblin-Silver Ring", "itemType": "gear" },
                      { "encoded": "ENC_HANDCUFF", "itemName": "Handcuff", "itemType": "gear" },
                      { "encoded": "ENC_HEXED", "itemName": "Hexed Amulet", "itemType": "gear" }
                    ]
                  },
                  "abilityTree": { "abilities": ["Bash"], "classType": "warrior" },
                  "aspects": null,
                  "favorited": false
                }
              }
            }
            """;

    @Test
    void parsesWynntilsBuildLoadoutsJsonAccurately() {
        List<BuildLoadout> builds = WynntilsBuildSync.parseWynntilsDataJson(SAMPLE_WYNNTILS_JSON);
        assertEquals(2, builds.size());

        BuildLoadout mainAtk = builds.stream()
                .filter(b -> b.name().equals("Main Attack"))
                .findFirst()
                .orElseThrow();
        assertTrue(mainAtk.favorited());
        assertEquals("warrior", mainAtk.classType());
        assertEquals(33, mainAtk.skillPoint(0));
        assertEquals(36, mainAtk.skillPoint(4));
        assertEquals(8, mainAtk.gearCount());
        assertTrue(mainAtk.piece(GearSlot.WEAPON).isEmpty());
        assertEquals("Capstone", mainAtk.piece(GearSlot.HELMET).itemName());
        assertEquals("ENC_BRASS_1", mainAtk.piece(GearSlot.RING_1).encoded());
        assertEquals("ENC_BRASS_2", mainAtk.piece(GearSlot.RING_2).encoded());

        BuildLoadout xp = builds.stream()
                .filter(b -> b.name().equals("XP"))
                .findFirst()
                .orElseThrow();
        assertFalse(xp.favorited());
        assertEquals(9, xp.gearCount());
        assertEquals("Skyfall", xp.piece(GearSlot.WEAPON).itemName());
    }

    @Test
    void matchesDuplicateRingsByExactEncodingAndTreatsSwappedWornRingsAsEquipped() {
        BuildLoadout mainAtk = WynntilsBuildSync.parseWynntilsDataJson(SAMPLE_WYNNTILS_JSON).stream()
                .filter(b -> b.name().equals("Main Attack"))
                .findFirst()
                .orElseThrow();

        // Player is wearing Brass Knuckle #2 in RING_1 (slot 9) and Brass Knuckle #1 in RING_2 (slot 10),
        // Capstone in inventory slot 15, Skien's Fatigues in open bank pg 2, Galloping Spurs in cached Char Bank pg 1
        List<CandidateItem> candidates = List.of(
                invCand(9, "Brass Knuckle", "ENC_BRASS_2", ItemCategory.ACCESSORY, 0, 0),
                invCand(10, "Brass Knuckle", "ENC_BRASS_1", ItemCategory.ACCESSORY, 0, 0),
                invCand(15, "Capstone", "ENC_CAPSTONE", ItemCategory.ARMOR, 30, 0),
                bankCand(Status.IN_OPEN_BANK, StorageType.ACCOUNT_BANK, 2, 4, "Skien's Fatigues", "ENC_SKIEN", ItemCategory.ARMOR),
                bankCand(Status.IN_CACHED_BANK, StorageType.CHARACTER_BANK, 1, 7, "Galloping Spurs", "ENC_SPURS", ItemCategory.ARMOR));

        BuildMatchReport report = BuildGearMatcher.matchCandidates(mainAtk, 0, candidates);

        // Both rings recognized as ALREADY EQUIPPED (no pointless ring swap!) with distinct physical slots
        assertEquals(Status.EQUIPPED, report.get(GearSlot.RING_1).status());
        assertEquals(Status.EQUIPPED, report.get(GearSlot.RING_2).status());
        assertTrue(report.get(GearSlot.RING_1).exactMatch());
        assertTrue(report.get(GearSlot.RING_2).exactMatch());
        assertNotEquals(
                report.get(GearSlot.RING_1).inventoryMenuSlot(),
                report.get(GearSlot.RING_2).inventoryMenuSlot());

        assertEquals(Status.IN_INVENTORY, report.get(GearSlot.HELMET).status());
        assertEquals(15, report.get(GearSlot.HELMET).inventoryMenuSlot());
        assertEquals(Status.IN_OPEN_BANK, report.get(GearSlot.CHESTPLATE).status());
        assertEquals(2, report.get(GearSlot.CHESTPLATE).bankPage());
        assertEquals(Status.IN_CACHED_BANK, report.get(GearSlot.BOOTS).status());
        assertEquals(StorageType.CHARACTER_BANK, report.get(GearSlot.BOOTS).bankType());
        assertEquals(Status.MISSING, report.get(GearSlot.LEGGINGS).status());
        assertEquals(Status.EMPTY_TARGET, report.get(GearSlot.WEAPON).status());
    }

    @Test
    void equipPlannerEquipsSpGrantingPiecesFirstAndSwapsOccupiedSlotsCleanly() {
        EnumMap<GearSlot, BuildGearPiece> gear = new EnumMap<>(GearSlot.class);
        gear.put(GearSlot.HELMET, new BuildGearPiece("Scarlet Veil", "ENC_VEIL", "gear"));
        gear.put(GearSlot.RING_1, new BuildGearPiece("Morph-Topaz", "ENC_TOPAZ", "gear"));
        gear.put(GearSlot.WEAPON, new BuildGearPiece("Skyfall", "ENC_SKYFALL", "gear"));
        BuildLoadout build = new BuildLoadout(
                "XP", "build", false, "warrior", new int[] {31, 14, 13, 31, 37}, true, false, false, false, gear);

        // Simulate live InventoryMenu slot map:
        // Slot 5 (Helmet) wears Old Helmet; Slot 14 holds Scarlet Veil (high SP req 50);
        // Slot 15 holds Morph-Topaz (0 SP req, +15 SP bonus!); Slot 16 holds Skyfall (25 SP req);
        // Slot 36 (Hotbar 1) holds Old Spear.
        Map<Integer, CandidateItem> slots = new HashMap<>();
        slots.put(5, invCand(5, "Old Helmet", "ENC_OLD_H", ItemCategory.ARMOR, 0, 0));
        slots.put(14, invCand(14, "Scarlet Veil", "ENC_VEIL", ItemCategory.ARMOR, 50, 0));
        slots.put(15, invCand(15, "Morph-Topaz", "ENC_TOPAZ", ItemCategory.ACCESSORY, 0, 15));
        slots.put(16, invCand(16, "Skyfall", "ENC_SKYFALL", ItemCategory.WEAPON, 25, 0));
        slots.put(36, invCand(36, "Old Spear", "ENC_OLD_W", ItemCategory.WEAPON, 0, 0));

        CandidateItem carried = null;
        int pendingTarget = -1;
        int pendingReturn = -1;
        List<GearSlot> equippedOrder = new ArrayList<>();

        for (int iter = 0; iter < 25; iter++) {
            Set<Integer> emptyMain = new HashSet<>();
            Set<Integer> emptyHotbar = new HashSet<>();
            for (int s = 14; s < 36; s++) {
                if (!slots.containsKey(s)) emptyMain.add(s);
            }
            for (int s = 36; s <= 42; s++) {
                if (!slots.containsKey(s)) emptyHotbar.add(s);
            }
            EquipStep step = BuildEquipPlanner.planNextEquipStep(
                    build,
                    0,
                    new ArrayList<>(slots.values()),
                    emptyMain,
                    emptyHotbar,
                    carried,
                    pendingTarget,
                    pendingReturn,
                    Set.of());
            if (step.kind() == StepKind.DONE) {
                break;
            }
            assertEquals(StepKind.CLICK_SLOT, step.kind(), "Unexpected blocked step: " + step.fallbackMessage());
            int clickSlot = step.targetMenuSlot();
            if (carried == null) {
                pendingTarget = step.nextPendingTarget();
                pendingReturn = step.nextPendingReturn();
                carried = slots.remove(clickSlot);
            } else {
                if (step.activeGearSlot() != null) {
                    equippedOrder.add(step.activeGearSlot());
                }
                CandidateItem displaced = slots.remove(clickSlot);
                slots.put(clickSlot, withSlot(carried, clickSlot));
                carried = displaced;
                pendingTarget = -1;
                if (step.nextPendingReturn() != -1) {
                    pendingReturn = step.nextPendingReturn();
                }
            }
        }

        assertEquals(null, carried, "Cursor must be empty after equip sequence");
        assertEquals("Morph-Topaz", slots.get(9).plainName());
        assertEquals("Skyfall", slots.get(36).plainName());
        assertEquals("Scarlet Veil", slots.get(5).plainName());
        // SP-granting Morph-Topaz (0 req, +15 SP) MUST be equipped before Skyfall (25 req) and Scarlet Veil (50 req)!
        assertEquals(List.of(GearSlot.RING_1, GearSlot.WEAPON, GearSlot.HELMET), equippedOrder);
    }

    @Test
    void unequipPlannerMovesAllWornArmorAndAccessoriesToFreeMainInvOnly() {
        Map<Integer, CandidateItem> slots = new HashMap<>();
        slots.put(5, invCand(5, "Capstone", "ENC_CAP", ItemCategory.ARMOR, 0, 0));
        slots.put(9, invCand(9, "Brass Knuckle", "ENC_BRASS", ItemCategory.ACCESSORY, 0, 0));
        slots.put(12, invCand(12, "Hexed Amulet", "ENC_HEX", ItemCategory.ACCESSORY, 0, 0));

        CandidateItem carried = null;
        for (int iter = 0; iter < 15; iter++) {
            Set<Integer> emptyMain = new HashSet<>();
            for (int s = 14; s < 36; s++) {
                if (!slots.containsKey(s)) emptyMain.add(s);
            }
            EquipStep step = BuildEquipPlanner.planNextUnequipStep(
                    new ArrayList<>(slots.values()), emptyMain, carried);
            if (step.kind() == StepKind.DONE) {
                break;
            }
            assertEquals(StepKind.CLICK_SLOT, step.kind());
            int clickSlot = step.targetMenuSlot();
            // Must never touch Ingredient Pouch (13) or Compass/Book (43/44)
            assertFalse(GearSlot.isProtectedInventoryMenuSlot(clickSlot));
            if (carried == null) {
                carried = slots.remove(clickSlot);
            } else {
                assertTrue(clickSlot >= 14 && clickSlot < 36, "Must place unequipped gear in free main inv 14..35");
                slots.put(clickSlot, withSlot(carried, clickSlot));
                carried = null;
            }
        }

        assertEquals(null, carried);
        assertFalse(slots.containsKey(5));
        assertFalse(slots.containsKey(9));
        assertFalse(slots.containsKey(12));
        assertEquals(3, slots.size());
    }

    private static CandidateItem invCand(
            int menuSlot, String name, String encoded, ItemCategory cat, int spReq, int spBonus) {
        return new CandidateItem(
                "inv:" + menuSlot, Status.IN_INVENTORY, menuSlot, null, -1, -1, name, encoded, cat, spReq, spBonus, null);
    }

    private static CandidateItem bankCand(
            Status status, StorageType bankType, int page, int bankSlot, String name, String encoded, ItemCategory cat) {
        return new CandidateItem(
                "bank:" + bankType.name() + ":" + page + ":" + bankSlot,
                status,
                -1,
                bankType,
                page,
                bankSlot,
                name,
                encoded,
                cat,
                0,
                0,
                null);
    }

    private static CandidateItem withSlot(CandidateItem c, int newSlot) {
        return new CandidateItem(
                "inv:" + newSlot,
                Status.IN_INVENTORY,
                newSlot,
                null,
                -1,
                -1,
                c.plainName(),
                c.encoded(),
                c.category(),
                c.spReqSum(),
                c.spBonusSum(),
                c.liveStack());
    }
}
