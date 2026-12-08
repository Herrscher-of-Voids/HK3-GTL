package com.sirin.hk3gtl.mixin.gtladd;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.sirin.hk3gtl.common.integration.ae.nexus.crafting.Hk3NexusWideBatch;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import org.gtlcore.gtlcore.utils.datastructure.Int128;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Pseudo
@Mixin(targets = "com.gtladd.gtladditions.common.machine.multiblock.part.MESuperPatternBufferPartMachine$SuperPatternBufferInternalSlot", remap = false)
abstract class Hk3SuperPatternSlotMixin implements Hk3NexusWideBatch.Slot {
    @Shadow public abstract Object2ObjectOpenHashMap<AEKey, Int128> wideInputs();
    @Shadow private boolean storesQuantity(AEKey key) { throw new AssertionError(); }
    @Shadow private void commitAmounts(Map<AEKey, Int128> amounts) {}

    @Inject(method = "pushPattern", at = @At("HEAD"), cancellable = true)
    private void hk3gtl$receiveBatch(KeyCounter[] groups, CallbackInfo ci) {
        var batch = Hk3NexusWideBatch.matching(groups);
        if (batch == null) return;
        batch.receive(this, wideInputs(), this::storesQuantity, this::commitAmounts);
        ci.cancel();
    }
}
