package com.sirin.hk3gtl.mixin.gtmthings;
import com.hepdd.gtmthings.common.cover.WirelessTransferCover;
import com.gregtechceu.gtceu.api.cover.CoverBehavior;
import com.lowdragmc.lowdraglib.side.item.*;
import com.lowdragmc.lowdraglib.side.fluid.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.core.*;
import com.sirin.hk3gtl.common.easter.*;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=WirelessTransferCover.class,remap=false)
public abstract class Hk3EggWirelessCoverMixin {
    @Inject(method="onAttached",at=@At("RETURN"))private void hk3gtl$attached(ItemStack stack,ServerPlayer p,CallbackInfo ci){Hk3EggCovers.attached((CoverBehavior)(Object)this,p);}
    @Redirect(method="update",at=@At(value="INVOKE",target="Lcom/lowdragmc/lowdraglib/side/item/ItemTransferHelper;exportToTarget(Lcom/lowdragmc/lowdraglib/side/item/IItemTransfer;ILjava/util/function/Predicate;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V"))
    private void hk3gtl$items(IItemTransfer source,int max,Predicate<ItemStack> filter,Level level,BlockPos pos,Direction side){
        var cover=(CoverBehavior)(Object)this;
        if(!Hk3EggCovers.needsReceipt(cover,271)){ItemTransferHelper.exportToTarget(source,max,filter,level,pos,side);return;}
        long before=Hk3EggCovers.itemCount(source);ItemTransferHelper.exportToTarget(source,max,filter,level,pos,side);
        if(before>=0&&Hk3EggCovers.itemCount(source)<before)Hk3EggCovers.delivered(cover,271);
    }
    @Redirect(method="update",at=@At(value="INVOKE",target="Lcom/lowdragmc/lowdraglib/side/fluid/FluidTransferHelper;exportToTarget(Lcom/lowdragmc/lowdraglib/side/fluid/IFluidTransfer;ILjava/util/function/Predicate;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V"))
    private void hk3gtl$fluids(IFluidTransfer source,int max,Predicate<FluidStack> filter,Level level,BlockPos pos,Direction side){
        var cover=(CoverBehavior)(Object)this;
        if(!Hk3EggCovers.needsAnyReceipt(cover,272,278)){FluidTransferHelper.exportToTarget(source,max,filter,level,pos,side);return;}
        Hk3EggFluidCapture.begin(cover,272);
        try{FluidTransferHelper.exportToTarget(source,max,filter,level,pos,side);}finally{Hk3EggFluidCapture.end();}
    }
}
