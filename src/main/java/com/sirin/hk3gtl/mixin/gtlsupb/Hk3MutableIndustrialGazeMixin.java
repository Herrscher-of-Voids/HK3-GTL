package com.sirin.hk3gtl.mixin.gtlsupb;

import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.sirin.hk3gtl.common.dispatch.Hk3DispatchEfficiency;
import com.sirin.hk3gtl.common.research.Hk3RecipeEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.math.BigInteger;

@Pseudo
@Mixin(targets = "com.gtlsupb.gtlsupb.api.machine.logic.MutableRecipesLogic", remap = false)
public abstract class Hk3MutableIndustrialGazeMixin {
    @ModifyExpressionValue(method = "buildFinalWirelessRecipe", at = @At(value = "INVOKE", target =
            "Lcom/gtlsupb/gtlsupb/api/machine/trait/IWirelessNetworkEnergyHandler;getMaxAvailableEnergy()Ljava/math/BigInteger;"), require = 0)
    private BigInteger hk3gtl$dispatchBudget(BigInteger available) {
        return Hk3DispatchEfficiency.nominalBudget(((RecipeLogic) (Object) this).getMachine(), available);
    }

    // 旧版覆盖工作循环；4.8.1 继承 GTCEu 的工作循环。
    @Inject(method = {"handleRecipeWorking", "handleMultipleRecipeWorking"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void hk3gtl$multipleWorking(CallbackInfo callback) {
        if (Hk3RecipeEnvironment.throttlesByGaze(((RecipeLogic) (Object) this).getMachine()))
            callback.cancel();
    }

    @Inject(method = "tickConcurrentBatch", at = @At("HEAD"), cancellable = true, require = 0)
    private void hk3gtl$concurrentWorking(CallbackInfoReturnable<Boolean> callback) {
        if (Hk3RecipeEnvironment.throttlesByGaze(((RecipeLogic) (Object) this).getMachine()))
            callback.setReturnValue(false);
    }
}
