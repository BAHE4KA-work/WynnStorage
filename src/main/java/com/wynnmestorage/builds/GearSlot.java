package com.wynnmestorage.builds;

import com.wynnmestorage.bank.ComponentStyleUtil;
import com.wynnmestorage.model.ItemCategory;
import com.wynnmestorage.util.Loc;
import java.util.Locale;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The 9 Wynncraft equipment slots tracked in Wynntils build loadouts:
 * 4 Armor slots, 4 Accessory slots, and 1 Weapon hotbar slot.
 */
public enum GearSlot {
    HELMET(Group.ARMOR, 0, 5, -1, "wynnmestorage.builds.slot.helmet", "Helmet"),
    CHESTPLATE(Group.ARMOR, 1, 6, -1, "wynnmestorage.builds.slot.chestplate", "Chestplate"),
    LEGGINGS(Group.ARMOR, 2, 7, -1, "wynnmestorage.builds.slot.leggings", "Leggings"),
    BOOTS(Group.ARMOR, 3, 8, -1, "wynnmestorage.builds.slot.boots", "Boots"),
    RING_1(Group.ACCESSORY, 0, 9, 54, "wynnmestorage.builds.slot.ring1", "Ring 1"),
    RING_2(Group.ACCESSORY, 1, 10, 55, "wynnmestorage.builds.slot.ring2", "Ring 2"),
    BRACELET(Group.ACCESSORY, 2, 11, 56, "wynnmestorage.builds.slot.bracelet", "Bracelet"),
    NECKLACE(Group.ACCESSORY, 3, 12, 57, "wynnmestorage.builds.slot.necklace", "Necklace"),
    WEAPON(Group.WEAPON, 0, 36, 81, "wynnmestorage.builds.slot.weapon", "Weapon");

    public enum Group {
        ARMOR,
        ACCESSORY,
        WEAPON
    }

    public static final GearSlot[] ARMOR_SLOTS = {HELMET, CHESTPLATE, LEGGINGS, BOOTS};
    public static final GearSlot[] ACCESSORY_SLOTS = {RING_1, RING_2, BRACELET, NECKLACE};

    private final Group group;
    private final int wynntilsGroupIndex;
    private final int baseInventoryMenuSlot;
    private final int baseBankChestSlot;
    private final String locKey;
    private final String fallbackLabel;

    GearSlot(
            Group group,
            int wynntilsGroupIndex,
            int baseInventoryMenuSlot,
            int baseBankChestSlot,
            String locKey,
            String fallbackLabel) {
        this.group = group;
        this.wynntilsGroupIndex = wynntilsGroupIndex;
        this.baseInventoryMenuSlot = baseInventoryMenuSlot;
        this.baseBankChestSlot = baseBankChestSlot;
        this.locKey = locKey;
        this.fallbackLabel = fallbackLabel;
    }

    public Group group() {
        return group;
    }

    public int wynntilsGroupIndex() {
        return wynntilsGroupIndex;
    }

    /**
     * Slot index in player's {@link net.minecraft.world.inventory.InventoryMenu} (containerId = 0).
     * For {@link #WEAPON}, offsets into hotbar slots 36..42 (hotbar 0..6; 7=Compass, 8=Content Book).
     */
    public int inventoryMenuSlot(int weaponHotbarIndex) {
        if (this == WEAPON) {
            return 36 + Math.clamp(weaponHotbarIndex, 0, 6);
        }
        return baseInventoryMenuSlot;
    }

    /**
     * Slot index inside a 6-row Bank {@link net.minecraft.world.inventory.ChestMenu}, or -1 for Armor
     * (armor slots are not exposed inside ChestMenu and require InventoryMenu).
     */
    public int bankChestMenuSlot(int weaponHotbarIndex) {
        if (this == WEAPON) {
            return 81 + Math.clamp(weaponHotbarIndex, 0, 6);
        }
        return baseBankChestSlot;
    }

    public boolean isRing() {
        return this == RING_1 || this == RING_2;
    }

    public String displayName() {
        return Loc.trOr(locKey, fallbackLabel);
    }

    public ItemStack placeholderIconStack() {
        return switch (this) {
            case HELMET -> new ItemStack(Items.IRON_HELMET);
            case CHESTPLATE -> new ItemStack(Items.IRON_CHESTPLATE);
            case LEGGINGS -> new ItemStack(Items.IRON_LEGGINGS);
            case BOOTS -> new ItemStack(Items.IRON_BOOTS);
            case RING_1, RING_2 -> new ItemStack(Items.GOLD_NUGGET);
            case BRACELET -> new ItemStack(Items.IRON_NUGGET);
            case NECKLACE -> new ItemStack(Items.AMETHYST_SHARD);
            case WEAPON -> new ItemStack(Items.IRON_SWORD);
        };
    }

    /**
     * Converts a 0..35 player {@link net.minecraft.world.entity.player.Inventory} index to
     * {@link net.minecraft.world.inventory.InventoryMenu} slot index (9..44).
     */
    public static int playerInvIndexToMenuSlot(int invIndex) {
        if (invIndex >= 0 && invIndex < 9) {
            return 36 + invIndex;
        }
        if (invIndex >= 9 && invIndex < 36) {
            return invIndex;
        }
        return -1;
    }

    /**
     * True for reserved Wynncraft system inventory slots in InventoryMenu
     * (13 = Ingredient Pouch, 43 = Compass, 44 = Content Book).
     */
    public static boolean isProtectedInventoryMenuSlot(int menuSlot) {
        return menuSlot == 13 || menuSlot == 43 || menuSlot == 44;
    }

    /**
     * True if {@code stack} is empty or a Wynncraft empty armor/accessory slot placeholder
     * (e.g. "Ring Slot", "Bracelet Slot", "Necklace Slot", "Helmet Slot", ...).
     */
    public static boolean isEmptyWynncraftEquipSlot(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return true;
        }
        String plain = ComponentStyleUtil.cleanDisplayText(stack.getHoverName().getString()).trim();
        if (plain.isEmpty()) {
            return true;
        }
        String lower = plain.toLowerCase(Locale.ROOT);
        return lower.equals("helmet slot")
                || lower.equals("chestplate slot")
                || lower.equals("leggings slot")
                || lower.equals("boots slot")
                || lower.equals("ring slot")
                || lower.equals("bracelet slot")
                || lower.equals("necklace slot");
    }

    /**
     * Soft compatibility check to avoid matching unrelated consumables/materials to an equipment slot.
     */
    public boolean isCategoryCompatible(ItemCategory category) {
        if (category == null || category == ItemCategory.MISC || category == ItemCategory.ALL) {
            return true;
        }
        return switch (this.group) {
            case ARMOR -> category == ItemCategory.ARMOR;
            case ACCESSORY -> category == ItemCategory.ACCESSORY;
            case WEAPON -> category == ItemCategory.WEAPON;
        };
    }
}
