package com.sirin.hk3gtl.mixin.gtlcore;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import org.gtlcore.gtlcore.integration.ae2.graph.ByproductPatternIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

@Mixin(value = ByproductPatternIndex.class, remap = false)
public interface Hk3RegisteredPatternAccess {
    @Accessor("outputs")
    Map<AEKey, List<IPatternDetails>> hk3gtl$secondaryOutputs();
}
