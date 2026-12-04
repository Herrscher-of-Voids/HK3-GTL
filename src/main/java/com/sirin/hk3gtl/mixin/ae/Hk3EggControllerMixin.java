package com.sirin.hk3gtl.mixin.ae;
import appeng.blockentity.networking.ControllerBlockEntity;
import appeng.api.networking.IGridNodeListener;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=ControllerBlockEntity.class,remap=false)
public abstract class Hk3EggControllerMixin {
    @Inject(method="onMainNodeStateChanged",at=@At("RETURN"))
    private void hk3gtl$online(IGridNodeListener.State reason,CallbackInfo ci){
        var be=(ControllerBlockEntity)(Object)this;
        if(be.getLevel() instanceof ServerLevel level&&be.getMainNode().isActive()){
            var tag=be.getPersistentData();
            if(tag.hasUUID(com.sirin.hk3gtl.common.easter.Hk3EggProduction.OWNER)){
                var owner=tag.getUUID(com.sirin.hk3gtl.common.easter.Hk3EggProduction.OWNER);
                var data=com.sirin.hk3gtl.common.easter.Hk3EggProductionData.get(level.getServer());
                if(data.count(owner,"receipt:195")==0)data.produced(owner,"receipt:195",1);
            }
        }
    }
}
