package com.sirin.hk3gtl.mixin.ae;

import appeng.me.ManagedGridNode;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3NexusGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ManagedGridNode.class, remap = false)
public abstract class Hk3NexusNodeReadyMixin {
    @Inject(method = "create", at = @At("RETURN"))
    private void hk3gtl$nexusDiscover(Level level, BlockPos pos, CallbackInfo ci) {
        if (level instanceof ServerLevel) Hk3NexusGrid.nodeReady(((ManagedGridNode) (Object) this).getNode(), pos);
    }
}
