package com.sirin.hk3gtl.mixin;

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.IRecipeCapabilityHolder;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.recipe.content.Content;
import com.sirin.hk3gtl.common.dispatch.Hk3DispatchEfficiency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Mixin(targets = "com.gregtechceu.gtceu.api.recipe.RecipeRunner", remap = false)
public abstract class Hk3DispatchRecipeRunnerMixin {
    @Shadow @Final private IO io;
    @Shadow @Final private IRecipeCapabilityHolder holder;

    @ModifyVariable(method = "handle", at = @At("HEAD"), argsOnly = true)
    private Map.Entry<RecipeCapability<?>, List<Content>> hk3gtl$discountEu(Map.Entry<RecipeCapability<?>, List<Content>> entry) {
        if (io != IO.IN || entry.getKey() != EURecipeCapability.CAP || !(holder instanceof MetaMachine machine)
                || !Hk3DispatchEfficiency.applies(machine)) return entry;
        var discounted = new ArrayList<Content>(entry.getValue().size());
        boolean oddTotal = false;
        for (Content content : entry.getValue()) {
            long value = EURecipeCapability.CAP.of(content.content);
            boolean odd = (value & 1) != 0;
            long charged = value > 0 ? (value >>> 1) + (odd && !oddTotal ? 1 : 0) : value;
            if (value > 0 && odd) oddTotal = !oddTotal;
            if (charged != 0 || value == 0)
                discounted.add(new Content(charged, content.chance, content.maxChance, content.tierChanceBoost, content.slotName, content.uiName));
        }
        return Map.entry(entry.getKey(), discounted);
    }
}
