package com.sirin.hk3gtl.mixin.enhanced.iv;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

import java.util.List;
import java.util.Map;

@Pseudo
@Mixin(targets = "com.gtl.enhancedcore.common.recipe.iv.IvBuffers", remap = false)
public abstract class Hk3IvPatternAdmissionMixin {
    @ModifyExpressionValue(method = "push(Lorg/gtlcore/gtlcore/common/machine/multiblock/part/ae/MEPatternBufferPartMachine;Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=MATCH_RECIPE")),
            at = @At(value = "INVOKE", target = "Ljava/util/List;size()I", ordinal = 0))
    private static int hk3gtl$preferExactPattern(int count, @Local(name = "matches") List<GTRecipe> matches,
                                                 @Local(name = "scales") Map<GTRecipe, Long> scales) {
        if (count < 2) return count;
        GTRecipe exact = null;
        for (var recipe : matches) {
            if (scales.get(recipe) != 1L) continue;
            if (exact != null) return count;
            exact = recipe;
        }
        if (exact == null || !exact.id.getNamespace().equals("hk3gtl")) return count;
        matches.clear();
        matches.add(exact);
        return 1;
    }
}
