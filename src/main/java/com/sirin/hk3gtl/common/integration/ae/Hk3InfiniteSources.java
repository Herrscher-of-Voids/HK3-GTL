package com.sirin.hk3gtl.common.integration.ae;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DriveWatcher;
import com.google.common.collect.Iterables;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3NexusStock;
import org.gtlcore.gtlcore.integration.ae2.storage.CircuitInfinityCellInventory;
import org.gtlcore.gtlcore.integration.ae2.throughput.ThroughputStorageView;
import org.gtlcore.gtlcore.mixin.ae2.storage.MEInventoryHandlerDisplayAccessor;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Hk3InfiniteSources {
    public interface Indexed { Set<AEKey> keys(); }

    private Hk3InfiniteSources() {}

    public static Set<AEKey> collect(MEStorage storage, IActionSource source) {
        return Set.copyOf(collect(storage, source, new IdentityHashMap<>()));
    }

    private static Set<AEKey> collect(MEStorage storage, IActionSource source,
                                      Map<MEStorage, Set<AEKey>> visited) {
        if (storage instanceof Indexed indexed) return indexed.keys();
        var known = visited.get(storage);
        if (known != null) return known;
        var keys = new HashSet<AEKey>();
        visited.put(storage, keys);
        if (isInfiniteCell(storage)) {
            keys.addAll(storage.getAvailableStacks().keySet());
            keys.removeIf(key -> storage.extract(key, 1, Actionable.SIMULATE, source) != 1);
        } else {
            for (var child : children(storage))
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
        if (storage instanceof Indexed indexed) return indexed.keys().contains(key);
        if (isInfiniteCell(storage)) return storage.extract(key, 1, Actionable.SIMULATE, source) == 1;
        for (var child : children(storage)) if (contains(child, key, source, visited)) return true;
        return false;
    }

    private static Iterable<MEStorage> children(MEStorage storage) {
        if (storage instanceof Hk3NexusStock.Mounts network) return Iterables.concat(network.hk3gtl$mountedInventories().values());
        if (storage instanceof DriveWatcher drive) return List.of(drive.getCell());
        return storage instanceof ThroughputStorageView view ? view.gtlcore$getChildStorages() : List.of();
    }

    public static boolean isInfiniteCell(MEStorage storage) {
        return storage instanceof CircuitInfinityCellInventory || switch (storage.getClass().getName()) {
            case "appeng.me.cells.CreativeCellInventory",
                 "com.glodblock.github.extendedae.common.inventory.InfinityCellInventory" -> true;
            default -> false;
        };
    }
}
