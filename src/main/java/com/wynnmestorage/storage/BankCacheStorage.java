package com.wynnmestorage.storage;

import com.mojang.serialization.DataResult;
import com.wynnmestorage.WynnMeStorageClient;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.model.BankIndex;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * Persists scanned/visited bank page snapshots to compressed NBT files under
 * config/wynnmestorage/ so all previously seen pages load immediately when reopening the bank.
 */
public final class BankCacheStorage {
    private static final int CACHE_FORMAT_VERSION = 1;

    private BankCacheStorage() {}

    public record LoadedCache(Map<Integer, List<ItemStack>> pages, int knownUnlockedPages, long savedAtMs) {}

    public static void save(StorageType storageType, BankIndex index, RegistryAccess registryAccess) {
        if (storageType == null || index == null || registryAccess == null || index.scannedPageCount() == 0) {
            return;
        }
        try {
            var ops = registryAccess.createSerializationContext(NbtOps.INSTANCE);
            CompoundTag root = new CompoundTag();
            root.putInt("version", CACHE_FORMAT_VERSION);
            root.putInt("knownUnlockedPages", index.knownUnlockedPages());
            root.putLong("savedAtMs", System.currentTimeMillis());

            ListTag pagesTag = new ListTag();
            for (Map.Entry<Integer, List<ItemStack>> pageEntry : index.snapshotPagesCopy().entrySet()) {
                CompoundTag pageTag = new CompoundTag();
                pageTag.putInt("page", pageEntry.getKey());
                ListTag slotsTag = new ListTag();
                List<ItemStack> slots = pageEntry.getValue();
                for (int slot = 0; slot < slots.size(); slot++) {
                    ItemStack stack = slots.get(slot);
                    if (stack == null || stack.isEmpty()) {
                        continue;
                    }
                    DataResult<Tag> encoded = ItemStack.CODEC.encodeStart(ops, stack);
                    Tag itemTag = encoded.result().orElse(null);
                    if (itemTag instanceof CompoundTag itemCompound) {
                        CompoundTag entryTag = new CompoundTag();
                        entryTag.putInt("slot", slot);
                        entryTag.put("item", itemCompound);
                        slotsTag.add(entryTag);
                    }
                }
                pageTag.put("slots", slotsTag);
                pagesTag.add(pageTag);
            }
            root.put("pages", pagesTag);

            Path file = cachePath(storageType);
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(root, file);
        } catch (IOException | RuntimeException e) {
            WynnMeStorageClient.LOGGER.warn("Failed to save bank cache for {}", storageType, e);
        }
    }

    public static LoadedCache load(StorageType storageType, RegistryAccess registryAccess) {
        if (storageType == null || registryAccess == null) {
            return null;
        }
        Path file = cachePath(storageType);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (root.getIntOr("version", 0) != CACHE_FORMAT_VERSION) {
                return null;
            }
            var ops = registryAccess.createSerializationContext(NbtOps.INSTANCE);
            int knownPages = Math.max(1, root.getIntOr("knownUnlockedPages", 1));
            long savedAt = root.getLongOr("savedAtMs", 0L);

            Map<Integer, List<ItemStack>> pages = new TreeMap<>();
            ListTag pagesTag = root.getListOrEmpty("pages");
            for (int i = 0; i < pagesTag.size(); i++) {
                CompoundTag pageTag = pagesTag.getCompoundOrEmpty(i);
                int pageNum = pageTag.getIntOr("page", 0);
                if (pageNum < 1) {
                    continue;
                }
                List<ItemStack> slots = new ArrayList<>(StorageType.STORAGE_SLOT_COUNT);
                for (int s = 0; s < StorageType.STORAGE_SLOT_COUNT; s++) {
                    slots.add(ItemStack.EMPTY);
                }
                ListTag slotsTag = pageTag.getListOrEmpty("slots");
                for (int j = 0; j < slotsTag.size(); j++) {
                    CompoundTag entryTag = slotsTag.getCompoundOrEmpty(j);
                    int slotIdx = entryTag.getIntOr("slot", -1);
                    if (slotIdx < 0 || slotIdx >= StorageType.STORAGE_SLOT_COUNT) {
                        continue;
                    }
                    CompoundTag itemTag = entryTag.getCompoundOrEmpty("item");
                    if (itemTag.isEmpty()) {
                        continue;
                    }
                    ItemStack decoded = ItemStack.CODEC.parse(ops, itemTag).result().orElse(ItemStack.EMPTY);
                    if (!decoded.isEmpty()) {
                        slots.set(slotIdx, decoded);
                    }
                }
                pages.put(pageNum, slots);
            }
            if (pages.isEmpty()) {
                return null;
            }
            return new LoadedCache(pages, knownPages, savedAt);
        } catch (IOException | RuntimeException e) {
            WynnMeStorageClient.LOGGER.warn("Failed to load bank cache for {}", storageType, e);
            return null;
        }
    }

    private static Path cachePath(StorageType storageType) {
        return FabricLoader.getInstance()
                .getConfigDir()
                .resolve("wynnmestorage")
                .resolve("cache_" + storageType.name().toLowerCase(Locale.ROOT) + ".nbt");
    }
}
