package com.sirin.hk3gtl.common.integration.ae.nexus.network;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.sirin.hk3gtl.common.integration.ae.Hk3InfiniteSources;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.network.chat.Component;
import org.gtlcore.gtlcore.integration.ae2.storage.TerminalDisplayRead;
import org.gtlcore.gtlcore.integration.ae2.storage.TerminalSourceIndex;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

public final class Hk3NexusInfiniteInventory implements MEStorage, Hk3InfiniteSources.Indexed {
    private final Object2IntOpenHashMap<AEKey> copies = new Object2IntOpenHashMap<>();
    private final Set<AEKey> keys = Collections.unmodifiableSet(copies.keySet());
    private final KeyCounter advertised = new KeyCounter();
    private TerminalSourceIndex display;

    @Override public Set<AEKey> keys() { return keys; }

    void add(Set<AEKey> sources) {
        for (var key : sources) if (copies.addTo(key, 1) == 0) {
            advertised.set(key, Long.MAX_VALUE);
            if (display != null) display.set(key, Long.MAX_VALUE, null);
        }
    }

    void remove(Set<AEKey> sources) {
        for (var key : sources) if (copies.addTo(key, -1) == 1) {
            copies.removeInt(key);
            advertised.remove(key);
            if (display != null) display.set(key, 0, null);
        }
    }

    void clear() { copies.clear(); advertised.clear(); display = null; }

    @Override public void getAvailableStacks(KeyCounter output) {
        if (TerminalDisplayRead.tracks(output)) {
            if (display == null) {
                display = new TerminalSourceIndex();
                for (var key : keys) display.set(key, Long.MAX_VALUE, null);
            }
            TerminalDisplayRead.append(output, advertised, Map.of(), display);
        } else {
            for (var key : keys) output.set(key, Long.MAX_VALUE);
        }
    }
    @Override public boolean isPreferredStorageFor(AEKey key, IActionSource source) { return keys.contains(key); }
    @Override public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        return keys.contains(key) ? amount : 0;
    }
    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return keys.contains(key) ? amount : 0;
    }
    @Override public Component getDescription() { return Component.translatable("block.hk3gtl.ae_nexus"); }
}
