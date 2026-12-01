package com.sirin.hk3gtl.common.integration.ae;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import org.gtlcore.gtlcore.integration.ae2.storage.CircuitInfinityCellInventory;
import org.gtlcore.gtlcore.integration.ae2.throughput.ThroughputStorageView;
import org.gtlcore.gtlcore.mixin.ae2.storage.MEInventoryHandlerDisplayAccessor;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class Hk3InfiniteSources {
    private Hk3InfiniteSources() {}

    public static Set<AEKey> collect(MEStorage storage, IActionSource source) {
        return Set.copyOf(collect(storage, source, new IdentityHashMap<>()));
    }

    private static Set<AEKey> collect(MEStorage storage, IActionSource source,
                                      Map<MEStorage, Set<AEKey>> visited) {
        var known = visited.get(storage);
        if (known != null) return known;
        var keys = new HashSet<AEKey>();
        visited.put(storage, keys);
        if (isInfiniteCell(storage)) {
            keys.addAll(storage.getAvailableStacks().keySet());
            keys.removeIf(key -> storage.extract(key, 1, Actionable.SIMULATE, source) != 1);
        } else if (storage instanceof ThroughputStorageView view) {
            for (var child : view.gtlcore$getChildStorages())
                keys.addAll(collect(child, source, visited));
        }
        if (storage instanceof MEInventoryHandlerDisplayAccessor filter) {
            if (!filter.gtlcore$allowsDisplayExtraction()) keys.clear();
            else if (filter.gtlcore$filtersDisplayExtraction() || filter.gtlcore$filtersDisplayContents())
                keys.removeIf(key -> !filter.gtlcore$canDisplay(key));
        }
        return keys;
    }

    public static boolean contains(MEStorage storage, AEKey key, IActionSource source) {
        return contains(storage, key, source, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static boolean contains(MEStorage storage, AEKey key, IActionSource source, Set<MEStorage> visited) {
        if (!visited.add(storage)) return false;
        if (storage instanceof MEInventoryHandlerDisplayAccessor filter
                && (!filter.gtlcore$allowsDisplayExtraction()
                || (filter.gtlcore$filtersDisplayExtraction() || filter.gtlcore$filtersDisplayContents())
                && !filter.gtlcore$canDisplay(key))) return false;
        if (isInfiniteCell(storage)) return storage.extract(key, 1, Actionable.SIMULATE, source) == 1;
        if (storage instanceof ThroughputStorageView view)
            for (var child : view.gtlcore$getChildStorages())
                if (contains(child, key, source, visited)) return true;
        return false;
    }

    private static boolean isInfiniteCell(MEStorage storage) {
        return storage instanceof CircuitInfinityCellInventory || switch (storage.getClass().getName()) {
            case "appeng.me.cells.CreativeCellInventory",
                 "com.glodblock.github.extendedae.common.inventory.InfinityCellInventory" -> true;
            default -> false;
        };
    }
}
