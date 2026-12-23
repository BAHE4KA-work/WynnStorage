package com.wynnmestorage.builds;

import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.model.BankIndex;
import com.wynnmestorage.model.ItemCategory;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.ItemMetadata;
import com.wynnmestorage.model.ItemStat;
import com.wynnmestorage.storage.BankCacheStorage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Matches all 9 slots of a {@link BuildLoadout} against the player's currently equipped slots,
 * player inventory, open bank, and persistent Account/Character bank caches.
 * Prefers exact Wynntils Base64 encoding matches (handling duplicate item names like 2x Brass Knuckle)
 * and falls back cleanly to normalized name + category matching.
 */
public final class BuildGearMatcher {
    public enum Status {
        EMPTY_TARGET,
        EQUIPPED,
        IN_INVENTORY,
        IN_OPEN_BANK,
        IN_CACHED_BANK,
        MISSING
    }

    public record ResolvedSlot(
            GearSlot slot,
            BuildGearPiece target,
            Status status,
            boolean exactMatch,
            int inventoryMenuSlot, // 5..44 when EQUIPPED or IN_INVENTORY, else -1
            StorageType bankType,  // non-null when IN_OPEN_BANK or IN_CACHED_BANK
            int bankPage,          // >= 1 when in bank, else -1
            int bankSlot,          // 0..44 when in bank, else -1
            ItemStack matchedStack) {
        public boolean isReadyInPlayer() {
            return status == Status.EQUIPPED || status == Status.IN_INVENTORY;
        }

        public boolean needsBankPull() {
            return status == Status.IN_OPEN_BANK || status == Status.IN_CACHED_BANK;
        }
    }

    public record BuildMatchReport(
            BuildLoadout build,
            EnumMap<GearSlot, ResolvedSlot> slots,
            int totalTargeted,
            int equippedCount,
            int inInventoryCount,
            int inOpenBankCount,
            int inCachedBankCount,
            int missingCount) {
        public ResolvedSlot get(GearSlot slot) {
            return slots.get(slot);
        }

        public int readyCount() {
            return equippedCount + inInventoryCount;
        }
    }

    /**
     * Lightweight pure-Java item descriptor for deterministic testing without Minecraft registries.
     */
    public record CandidateItem(
            String physicalKey,
            Status sourceKind,
            int inventoryMenuSlot,
            StorageType bankType,
            int bankPage,
            int bankSlot,
            String plainName,
            String encoded,
            ItemCategory category,
            int spReqSum,
            int spBonusSum,
            ItemStack liveStack) {
        public String normalizedName() {
            return BuildGearPiece.normalizeName(plainName);
        }
    }

    private BuildGearMatcher() {}

    /**
     * Evaluates a build against live player inventory, currently open bank (if any), and disk-cached banks.
     */
    public static BuildMatchReport matchLive(
            BuildLoadout build,
            Player player,
            int weaponHotbarIndex,
            StorageType openBankType,
            BankIndex openBankIndex,
            Map<StorageType, BankIndex> cachedBanks) {
        List<CandidateItem> candidates = collectLiveCandidates(
                player, weaponHotbarIndex, openBankType, openBankIndex, cachedBanks,
                WynntilsBuildSync.get()::encodeItemStack);
        return matchCandidates(build, weaponHotbarIndex, candidates);
    }

    /**
     * Loads cached Account & Character bank indices from disk for offline / outside-bank inspection.
     */
    public static Map<StorageType, BankIndex> loadDiskCachedBanks(RegistryAccess registryAccess) {
        Map<StorageType, BankIndex> map = new EnumMap<>(StorageType.class);
        if (registryAccess == null) {
            return map;
        }
        for (StorageType type : StorageType.values()) {
            BankCacheStorage.LoadedCache loaded = BankCacheStorage.load(type, registryAccess);
            if (loaded != null && loaded.pages() != null && !loaded.pages().isEmpty()) {
                BankIndex idx = new BankIndex();
                idx.loadCachedPages(loaded.pages(), loaded.knownUnlockedPages());
                map.put(type, idx);
            }
        }
        return map;
    }

    public static List<CandidateItem> collectLiveCandidates(
            Player player,
            int weaponHotbarIndex,
            StorageType openBankType,
            BankIndex openBankIndex,
            Map<StorageType, BankIndex> cachedBanks,
            Function<ItemStack, String> encoder) {
        List<CandidateItem> out = new ArrayList<>();
        if (player != null && player.inventoryMenu != null) {
            InventoryMenu menu = player.inventoryMenu;
            // Scan slots 5..44 (5..8 armor, 9..12 accessories, 14..35 main inv, 36..42 hotbar)
            for (int slotIdx = 5; slotIdx < Math.min(45, menu.slots.size()); slotIdx++) {
                if (GearSlot.isProtectedInventoryMenuSlot(slotIdx)) {
                    continue;
                }
                ItemStack st = menu.getSlot(slotIdx).getItem();
                if (GearSlot.isEmptyWynncraftEquipSlot(st)) {
                    continue;
                }
                ItemMetadata meta = ItemClassifier.classify(st);
                if (meta.protectedUiItem()) {
                    continue;
                }
                String enc = encoder == null ? "" : encoder.apply(st);
                out.add(new CandidateItem(
                        "inv:" + slotIdx,
                        Status.IN_INVENTORY,
                        slotIdx,
                        null,
                        -1,
                        -1,
                        meta.plainName(),
                        enc == null ? "" : enc,
                        meta.category(),
                        computeSpRequirementSum(meta),
                        computeSpBonusSum(meta),
                        st));
            }
        }

        // Open bank (highest bank priority)
        if (openBankType != null && openBankIndex != null) {
            addBankCandidates(out, openBankType, openBankIndex, Status.IN_OPEN_BANK, encoder);
        }

        // Cached banks (Account + Character, skipping openBankType which was already added live)
        if (cachedBanks != null) {
            for (StorageType type : StorageType.values()) {
                if (type == openBankType) {
                    continue;
                }
                BankIndex idx = cachedBanks.get(type);
                if (idx != null) {
                    addBankCandidates(out, type, idx, Status.IN_CACHED_BANK, encoder);
                }
            }
        }
        return out;
    }

    private static void addBankCandidates(
            List<CandidateItem> out,
            StorageType bankType,
            BankIndex index,
            Status status,
            Function<ItemStack, String> encoder) {
        for (Map.Entry<Integer, List<ItemStack>> pageEntry : index.snapshotPagesCopy().entrySet()) {
            int page = pageEntry.getKey();
            List<ItemStack> slots = pageEntry.getValue();
            for (int slotIdx = 0; slotIdx < slots.size(); slotIdx++) {
                ItemStack st = slots.get(slotIdx);
                if (st == null || st.isEmpty()) {
                    continue;
                }
                ItemMetadata meta = ItemClassifier.classify(st);
                if (meta.protectedUiItem()) {
                    continue;
                }
                String enc = encoder == null ? "" : encoder.apply(st);
                out.add(new CandidateItem(
                        "bank:" + bankType.name() + ":" + page + ":" + slotIdx,
                        status,
                        -1,
                        bankType,
                        page,
                        slotIdx,
                        meta.plainName(),
                        enc == null ? "" : enc,
                        meta.category(),
                        computeSpRequirementSum(meta),
                        computeSpBonusSum(meta),
                        st));
            }
        }
    }

    /**
     * Pure-Java core matching algorithm (100% deterministic and unit-testable).
     */
    public static BuildMatchReport matchCandidates(
            BuildLoadout build, int weaponHotbarIndex, List<CandidateItem> candidates) {
        EnumMap<GearSlot, ResolvedSlot> resolved = new EnumMap<>(GearSlot.class);
        Set<String> consumed = new HashSet<>();

        // Initialize empty targets first
        for (GearSlot slot : GearSlot.values()) {
            BuildGearPiece target = build == null ? BuildGearPiece.EMPTY : build.piece(slot);
            if (target == null || target.isEmpty()) {
                resolved.put(
                        slot,
                        new ResolvedSlot(slot, BuildGearPiece.EMPTY, Status.EMPTY_TARGET, false, -1, null, -1, -1, null));
            }
        }

        // Pass 1: Already equipped in exact target slot (or either ring slot for rings) — EXACT encoded match
        for (GearSlot slot : GearSlot.values()) {
            if (resolved.containsKey(slot)) {
                continue;
            }
            BuildGearPiece target = build.piece(slot);
            if (!target.hasEncoded()) {
                continue;
            }
            CandidateItem worn = findWornCandidate(slot, weaponHotbarIndex, target, true, candidates, consumed);
            if (worn != null) {
                consumed.add(worn.physicalKey());
                resolved.put(
                        slot,
                        new ResolvedSlot(
                                slot, target, Status.EQUIPPED, true, worn.inventoryMenuSlot(), null, -1, -1, worn.liveStack()));
            }
        }

        // Pass 2: Already equipped in exact target slot (or either ring slot) — NAME match
        for (GearSlot slot : GearSlot.values()) {
            if (resolved.containsKey(slot)) {
                continue;
            }
            BuildGearPiece target = build.piece(slot);
            CandidateItem worn = findWornCandidate(slot, weaponHotbarIndex, target, false, candidates, consumed);
            if (worn != null) {
                consumed.add(worn.physicalKey());
                resolved.put(
                        slot,
                        new ResolvedSlot(
                                slot, target, Status.EQUIPPED, false, worn.inventoryMenuSlot(), null, -1, -1, worn.liveStack()));
            }
        }

        // Pass 3: Elsewhere (Inventory -> Open Bank -> Cached Bank) — EXACT encoded match
        for (GearSlot slot : GearSlot.values()) {
            if (resolved.containsKey(slot)) {
                continue;
            }
            BuildGearPiece target = build.piece(slot);
            if (!target.hasEncoded()) {
                continue;
            }
            CandidateItem found = findBestExternalCandidate(slot, target, true, candidates, consumed);
            if (found != null) {
                consumed.add(found.physicalKey());
                resolved.put(slot, toResolved(slot, target, found, true));
            }
        }

        // Pass 4: Elsewhere (Inventory -> Open Bank -> Cached Bank) — NAME + category match
        for (GearSlot slot : GearSlot.values()) {
            if (resolved.containsKey(slot)) {
                continue;
            }
            BuildGearPiece target = build.piece(slot);
            CandidateItem found = findBestExternalCandidate(slot, target, false, candidates, consumed);
            if (found != null) {
                consumed.add(found.physicalKey());
                resolved.put(slot, toResolved(slot, target, found, false));
            } else {
                resolved.put(
                        slot,
                        new ResolvedSlot(slot, target, Status.MISSING, false, -1, null, -1, -1, null));
            }
        }

        int total = 0, eq = 0, inv = 0, openB = 0, cacheB = 0, miss = 0;
        for (ResolvedSlot rs : resolved.values()) {
            if (rs.status() == Status.EMPTY_TARGET) {
                continue;
            }
            total++;
            switch (rs.status()) {
                case EQUIPPED -> eq++;
                case IN_INVENTORY -> inv++;
                case IN_OPEN_BANK -> openB++;
                case IN_CACHED_BANK -> cacheB++;
                case MISSING -> miss++;
                default -> {}
            }
        }
        return new BuildMatchReport(build, resolved, total, eq, inv, openB, cacheB, miss);
    }

    private static CandidateItem findWornCandidate(
            GearSlot slot,
            int weaponHotbarIndex,
            BuildGearPiece target,
            boolean exactEncoded,
            List<CandidateItem> candidates,
            Set<String> consumed) {
        int primaryMenuSlot = slot.inventoryMenuSlot(weaponHotbarIndex);
        CandidateItem altRingMatch = null;
        for (CandidateItem c : candidates) {
            if (c.sourceKind() != Status.IN_INVENTORY || consumed.contains(c.physicalKey())) {
                continue;
            }
            boolean isPrimarySlot = c.inventoryMenuSlot() == primaryMenuSlot;
            boolean isOtherRingSlot = slot.isRing()
                    && (c.inventoryMenuSlot() == GearSlot.RING_1.inventoryMenuSlot(weaponHotbarIndex)
                            || c.inventoryMenuSlot() == GearSlot.RING_2.inventoryMenuSlot(weaponHotbarIndex));
            if (!isPrimarySlot && !isOtherRingSlot) {
                continue;
            }
            if (!matchesPiece(c, slot, target, exactEncoded)) {
                continue;
            }
            if (isPrimarySlot) {
                return c;
            }
            if (altRingMatch == null) {
                altRingMatch = c;
            }
        }
        return altRingMatch;
    }

    private static CandidateItem findBestExternalCandidate(
            GearSlot slot,
            BuildGearPiece target,
            boolean exactEncoded,
            List<CandidateItem> candidates,
            Set<String> consumed) {
        CandidateItem best = null;
        int bestPriority = Integer.MAX_VALUE;
        for (CandidateItem c : candidates) {
            if (consumed.contains(c.physicalKey())) {
                continue;
            }
            if (!matchesPiece(c, slot, target, exactEncoded)) {
                continue;
            }
            int prio = sourcePriority(c.sourceKind());
            if (prio < bestPriority) {
                bestPriority = prio;
                best = c;
            }
        }
        return best;
    }

    private static int sourcePriority(Status status) {
        return switch (status) {
            case IN_INVENTORY -> 0;
            case IN_OPEN_BANK -> 1;
            case IN_CACHED_BANK -> 2;
            default -> 99;
        };
    }

    private static boolean matchesPiece(
            CandidateItem c, GearSlot slot, BuildGearPiece target, boolean exactEncoded) {
        if (exactEncoded) {
            return target.hasEncoded() && !c.encoded().isEmpty() && target.encoded().equals(c.encoded());
        }
        if (target.normalizedName().isEmpty()) {
            return false;
        }
        if (!target.normalizedName().equals(c.normalizedName())) {
            return false;
        }
        return slot.isCategoryCompatible(c.category());
    }

    private static ResolvedSlot toResolved(
            GearSlot slot, BuildGearPiece target, CandidateItem c, boolean exact) {
        return new ResolvedSlot(
                slot,
                target,
                c.sourceKind(),
                exact,
                c.inventoryMenuSlot(),
                c.bankType(),
                c.bankPage(),
                c.bankSlot(),
                c.liveStack());
    }

    /**
     * Computes sum of minimum Skill Point requirements (`Min. Strength`, etc.) from item stats.
     */
    public static int computeSpRequirementSum(ItemMetadata meta) {
        if (meta == null || meta.stats() == null) {
            return 0;
        }
        int sum = 0;
        for (ItemStat s : meta.stats()) {
            String key = s.normalizedName().replace(".", "").replace('_', ' ').trim();
            if (key.startsWith("min strength")
                    || key.startsWith("min dexterity")
                    || key.startsWith("min intelligence")
                    || key.startsWith("min defence")
                    || key.startsWith("min defense")
                    || key.startsWith("min agility")) {
                sum += Math.max(0, s.maxValue());
            }
        }
        return sum;
    }

    /**
     * Computes sum of positive Skill Point bonuses granted by an item (`Strength+10`, etc.).
     */
    public static int computeSpBonusSum(ItemMetadata meta) {
        if (meta == null || meta.stats() == null) {
            return 0;
        }
        int sum = 0;
        for (ItemStat s : meta.stats()) {
            String key = s.normalizedName().replace(".", "").replace('_', ' ').trim();
            if (key.equals("strength")
                    || key.equals("dexterity")
                    || key.equals("intelligence")
                    || key.equals("defence")
                    || key.equals("defense")
                    || key.equals("agility")) {
                sum += Math.max(0, s.minValue());
            }
        }
        return sum;
    }

    /**
     * Collects gear items sitting in non-equipped inventory slots (14..35) that are NOT part of {@code report}
     * (i.e. old gear after swapping builds, ready to be stashed back into an open Bank!).
     */
    public static List<ItemStack> findStashableOldGearInInventory(
            Player player, BuildMatchReport report) {
        List<ItemStack> out = new ArrayList<>();
        if (player == null || player.inventoryMenu == null) {
            return out;
        }
        Set<Integer> keepMenuSlots = new HashSet<>();
        if (report != null) {
            for (ResolvedSlot rs : report.slots().values()) {
                if (rs.inventoryMenuSlot() >= 0) {
                    keepMenuSlots.add(rs.inventoryMenuSlot());
                }
            }
        }
        InventoryMenu menu = player.inventoryMenu;
        // Main free inventory 14..35 only (never stash hotbar weapons/tools or equipped slots)
        for (int slotIdx = 14; slotIdx < Math.min(36, menu.slots.size()); slotIdx++) {
            if (keepMenuSlots.contains(slotIdx)) {
                continue;
            }
            ItemStack st = menu.getSlot(slotIdx).getItem();
            if (GearSlot.isEmptyWynncraftEquipSlot(st)) {
                continue;
            }
            ItemMetadata meta = ItemClassifier.classify(st);
            if (meta.protectedUiItem()) {
                continue;
            }
            if (meta.category() == ItemCategory.ARMOR || meta.category() == ItemCategory.ACCESSORY) {
                out.add(st.copyWithCount(1));
            }
        }
        return out;
    }

    /**
     * Formats a concise summary of where missing items in a build live (for tooltips/status).
     */
    public static Map<StorageType, Integer> countBankNeedsByStorage(BuildMatchReport report) {
        Map<StorageType, Integer> counts = new LinkedHashMap<>();
        if (report == null) {
            return counts;
        }
        for (ResolvedSlot rs : report.slots().values()) {
            if (rs.needsBankPull() && rs.bankType() != null) {
                counts.merge(rs.bankType(), 1, Integer::sum);
            }
        }
        return counts;
    }
}
