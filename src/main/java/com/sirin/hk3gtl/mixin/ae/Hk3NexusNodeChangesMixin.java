package com.sirin.hk3gtl.mixin.ae;

import appeng.me.GridNode;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3NexusGrid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GridNode.class, remap = false)
public abstract class Hk3NexusNodeChangesMixin {
    @Inject(method = {"setOwningPlayerId", "removeConnection"}, at = @At("RETURN"))
    private void hk3gtl$nexusRefresh(CallbackInfo ci) {
        Hk3NexusGrid.nodeChanged((GridNode) (Object) this);
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void hk3gtl$nexusForget(CallbackInfo ci) {
        Hk3NexusGrid.nodeDestroyed((GridNode) (Object) this);
    }
}
