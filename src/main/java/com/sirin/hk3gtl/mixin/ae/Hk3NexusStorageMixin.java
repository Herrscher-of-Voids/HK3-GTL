package com.sirin.hk3gtl.mixin.ae;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3NexusGrid;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3NexusInfiniteInventory;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3PortableCellPack;
import org.gtlcore.gtlcore.integration.ae2.storage.TerminalDisplayRead;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = NetworkStorage.class, remap = false)
public abstract class Hk3NexusStorageMixin {
    @WrapOperation(method = "getAvailableStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/MEStorage;getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V"))
    private void hk3gtl$saturateNetworkStock(MEStorage inventory, KeyCounter output, Operation<Void> original,
                                             @Share("stockBuffer") LocalRef<KeyCounter> buffer) {
        if (inventory instanceof Hk3NexusInfiniteInventory || TerminalDisplayRead.tracks(output)) {
            original.call(inventory, output);
            return;
        }
        var stacks = buffer.get();
        if (stacks == null) {
            var cell = inventory instanceof DriveWatcher drive ? drive.getCell() : inventory;
            if (!(cell instanceof Hk3PortableCellPack pack && !pack.keys().isEmpty())
                    && !Hk3NexusGrid.contains((MEStorage) (Object) this)) {
                original.call(inventory, output);
                return;
            }
            buffer.set(stacks = new KeyCounter());
        } else stacks.clear();
        original.call(inventory, stacks);
        for (var entry : stacks) {
            var key = entry.getKey();
            long amount = entry.getLongValue(), current = output.get(key);
            output.set(key, current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount);
        }
    }
}
