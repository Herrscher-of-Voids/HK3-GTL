package com.sirin.hk3gtl.mixin.enhanced;

import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine;
import com.sirin.hk3gtl.common.dispatch.Hk3DispatchEfficiency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.math.BigInteger;

@Pseudo
@Mixin(targets = "com.gtl.enhancedcore.common.machine.galaxy.GalaxyPower", remap = false)
public abstract class Hk3GalaxyDispatchMixin {
    @ModifyVariable(method = {"pay", "withdraw"}, at = @At("HEAD"), argsOnly = true, require = 0)
    private static BigInteger hk3gtl$charge(BigInteger nominal, WorkableElectricMultiblockMachine machine, BigInteger amount) {
        return Hk3DispatchEfficiency.charge(machine, nominal);
    }
}
