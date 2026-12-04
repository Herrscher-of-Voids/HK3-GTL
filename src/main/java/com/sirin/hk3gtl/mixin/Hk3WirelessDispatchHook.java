package com.sirin.hk3gtl.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {
        "com.gtladd.gtladditions.api.machine.logic.IWirelessRecipeLogic",
        "com.gtlsupb.gtlsupb.api.machine.logic.IWirelessRecipeLogic"
}, remap = false)
public interface Hk3WirelessDispatchHook {}
