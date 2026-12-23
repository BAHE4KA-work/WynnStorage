package com.wynnmestorage.builds;

import java.util.EnumMap;
import java.util.Map;

/**
 * Normalized snapshot of a Wynntils build loadout (synchronized with Wynntils {@code LoadoutService}).
 */
public final class BuildLoadout {
    private final String name;
    private final String loadoutType;
    private final boolean favorited;
    private final String classType;
    private final int[] skillPoints; // [STR, DEX, INT, DEF, AGI]
    private final boolean hasSkillPoints;
    private final boolean hasAbilityTree;
    private final boolean hasAspects;
    private final boolean hasTomes;
    private final EnumMap<GearSlot, BuildGearPiece> gear;

    public BuildLoadout(
            String name,
            String loadoutType,
            boolean favorited,
            String classType,
            int[] skillPoints,
            boolean hasSkillPoints,
            boolean hasAbilityTree,
            boolean hasAspects,
            boolean hasTomes,
            Map<GearSlot, BuildGearPiece> gear) {
        this.name = name == null ? "" : name.trim();
        this.loadoutType = loadoutType == null ? "build" : loadoutType.trim();
        this.favorited = favorited;
        this.classType = classType == null ? "" : classType.trim();
        this.skillPoints = new int[5];
        if (skillPoints != null) {
            System.arraycopy(skillPoints, 0, this.skillPoints, 0, Math.min(5, skillPoints.length));
        }
        this.hasSkillPoints = hasSkillPoints;
        this.hasAbilityTree = hasAbilityTree;
        this.hasAspects = hasAspects;
        this.hasTomes = hasTomes;
        this.gear = new EnumMap<>(GearSlot.class);
        for (GearSlot slot : GearSlot.values()) {
            BuildGearPiece p = gear == null ? null : gear.get(slot);
            this.gear.put(slot, p == null ? BuildGearPiece.EMPTY : p);
        }
    }

    public String name() {
        return name;
    }

    public String loadoutType() {
        return loadoutType;
    }

    public boolean favorited() {
        return favorited;
    }

    public String classType() {
        return classType;
    }

    public int[] skillPoints() {
        return skillPoints.clone();
    }

    public int skillPoint(int idx) {
        return (idx >= 0 && idx < 5) ? skillPoints[idx] : 0;
    }

    public int skillPointsSum() {
        return skillPoints[0] + skillPoints[1] + skillPoints[2] + skillPoints[3] + skillPoints[4];
    }

    public boolean hasSkillPoints() {
        return hasSkillPoints;
    }

    public boolean hasAbilityTree() {
        return hasAbilityTree;
    }

    public boolean hasAspects() {
        return hasAspects;
    }

    public boolean hasTomes() {
        return hasTomes;
    }

    public BuildGearPiece piece(GearSlot slot) {
        return gear.getOrDefault(slot, BuildGearPiece.EMPTY);
    }

    public EnumMap<GearSlot, BuildGearPiece> gearCopy() {
        return new EnumMap<>(gear);
    }

    public int gearCount() {
        int count = 0;
        for (BuildGearPiece p : gear.values()) {
            if (p != null && !p.isEmpty()) {
                count++;
            }
        }
        return count;
    }

    public boolean hasAnyGear() {
        return gearCount() > 0;
    }

    public BuildLoadout withGearSlot(GearSlot slot, BuildGearPiece piece) {
        EnumMap<GearSlot, BuildGearPiece> copy = new EnumMap<>(gear);
        copy.put(slot, piece == null ? BuildGearPiece.EMPTY : piece);
        return new BuildLoadout(
                name,
                loadoutType,
                favorited,
                classType,
                skillPoints,
                true,
                hasAbilityTree,
                hasAspects,
                hasTomes,
                copy);
    }

    public BuildLoadout withFavorited(boolean fav) {
        return new BuildLoadout(
                name,
                loadoutType,
                fav,
                classType,
                skillPoints,
                hasSkillPoints,
                hasAbilityTree,
                hasAspects,
                hasTomes,
                gear);
    }
}
