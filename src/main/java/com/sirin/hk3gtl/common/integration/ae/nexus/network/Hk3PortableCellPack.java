package com.sirin.hk3gtl.common.integration.ae.nexus.network;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.StorageCell;
import appeng.items.tools.powered.PortableCellItem;
import com.sirin.hk3gtl.common.integration.ae.Hk3InfiniteSources;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class Hk3PortableCellPack implements StorageCell, Hk3InfiniteSources.Indexed {
    private final StorageCell contents;
    private final Map<AEItemKey, Set<AEKey>> members = new HashMap<>();
    private final Hk3NexusInfiniteInventory supplies = new Hk3NexusInfiniteInventory();

    public static StorageCell mount(ItemStack stack, StorageCell contents) {
        return contents != null && stack.getItem() instanceof PortableCellItem portable && portable.getKeyType() == AEKeyType.items()
                ? new Hk3PortableCellPack(contents) : contents;
    }

    private Hk3PortableCellPack(StorageCell contents) {
        this.contents = contents;
        for (var entry : contents.getAvailableStacks()) {
            if (entry.getLongValue() > 0 && entry.getKey() instanceof AEItemKey item) addMember(item);
        }
    }

    private void addMember(AEItemKey item) {
        var child = StorageCells.getCellInventory(item.toStack(), null);
        Set<AEKey> keys = child != null && Hk3InfiniteSources.isInfiniteCell(child)
                ? Hk3InfiniteSources.collect(child, IActionSource.empty()) : Set.of();
        members.put(item, keys);
        supplies.add(keys);
    }

    @Override public Set<AEKey> keys() { return supplies.keys(); }

    @Override public void getAvailableStacks(KeyCounter output) {
        contents.getAvailableStacks(output);
        if (!keys().isEmpty()) supplies.getAvailableStacks(output);
    }

    @Override public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        if (keys().contains(key)) return amount;
        long extracted = contents.extract(key, amount, mode, source);
        if (mode == Actionable.MODULATE && extracted > 0 && key instanceof AEItemKey item
                && contents.extract(key, 1, Actionable.SIMULATE, source) == 0) {
            supplies.remove(members.remove(item));
        }
        return extracted;
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        long inserted = contents.insert(key, amount, mode, source);
        if (mode == Actionable.MODULATE && inserted > 0 && key instanceof AEItemKey item && !members.containsKey(item)
                && contents.extract(key, 1, Actionable.SIMULATE, source) > 0) addMember(item);
        return inserted;
    }

    @Override public boolean isPreferredStorageFor(AEKey key, IActionSource source) { return contents.isPreferredStorageFor(key, source); }
    @Override public Component getDescription() { return contents.getDescription(); }
    @Override public CellState getStatus() { return contents.getStatus(); }
    @Override public double getIdleDrain() { return contents.getIdleDrain(); }
    @Override public boolean canFitInsideCell() { return contents.canFitInsideCell(); }
    @Override public void persist() { contents.persist(); }
}
