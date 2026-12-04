package com.sirin.hk3gtl.mixin;

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IRecipeCapabilityHolder;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.content.Content;
import com.sirin.hk3gtl.common.recipe.power.Hk3RecipePower;
import org.gtlcore.gtlcore.api.recipe.RecipeResult;
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * HK无线配方及高阶工况按精确费用检查供电，其余每刻输入沿用GT匹配器。
 */
@Mixin(value = GTRecipe.class, remap = false)
public abstract class Hk3PowerRecipeMixin {
    @Inject(method = "matchTickRecipe", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$matchPower(IRecipeCapabilityHolder holder, CallbackInfoReturnable<GTRecipe.ActionResult> result) {
        GTRecipe recipe = (GTRecipe) (Object) this;
        boolean marked = Hk3RecipePower.marked(recipe);
        boolean wireless = holder instanceof IRecipeLogicMachine machine
                && Hk3RecipePower.usesPlayerGrid(recipe, machine.getRecipeLogic());
        if (!marked && !wireless) return;
        if (!(holder instanceof IRecipeLogicMachine machine)) {
            result.setReturnValue(GTRecipe.ActionResult.FAIL_NO_REASON);
            return;
        }
        var check = hk3gtl$matchFixedInput(recipe, machine);
        result.setReturnValue(check.isSuccess() ? recipe.matchRecipeContents(IO.OUT, machine, recipe.tickOutputs, true) : check);
    }

    // GTL Core 调用内容匹配器筛选候选配方，不经过 matchTickRecipe。
    @Inject(method = "matchRecipeContents", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$matchPowerDuringLookup(IO io, IRecipeCapabilityHolder holder,
                                             Map<RecipeCapability<?>, List<Content>> contents, boolean tick,
                                             CallbackInfoReturnable<GTRecipe.ActionResult> result) {
        GTRecipe recipe = (GTRecipe) (Object) this;
        if (!(holder instanceof IRecipeLogicMachine machine)) return;
        if (tick) {
            if (io == IO.IN && contents == recipe.tickInputs
                    && (Hk3RecipePower.marked(recipe) || Hk3RecipePower.usesPlayerGrid(recipe, machine.getRecipeLogic())))
                result.setReturnValue(hk3gtl$matchFixedInput(recipe, machine));
            return;
        }
        if (!(machine instanceof WorkableElectricMultiblockMachine)
                || (!Hk3RecipePower.marked(recipe) && !Hk3RecipePower.usesGtlSpsIo(recipe, machine))) return;
        if (io == IO.IN && contents == recipe.inputs) {
            result.setReturnValue(RecipeRunnerHelper.matchRecipeInput(machine, recipe)
                    ? GTRecipe.ActionResult.SUCCESS : GTRecipe.ActionResult.fail(RecipeResult.FAIL_INPUT::reason));
        } else if (io == IO.OUT && contents == recipe.outputs) {
            result.setReturnValue(RecipeRunnerHelper.matchRecipeOutput(machine, recipe)
                    ? GTRecipe.ActionResult.SUCCESS : GTRecipe.ActionResult.fail(RecipeResult.FAIL_OUTPUT::reason));
        }
    }

    @Unique
    private static GTRecipe.ActionResult hk3gtl$matchFixedInput(GTRecipe recipe, IRecipeLogicMachine machine) {
        var check = Hk3RecipePower.check(recipe, machine.getRecipeLogic());
        if (!check.isSuccess()) return check;
        if (recipe.tickInputs.isEmpty() || (recipe.tickInputs.size() == 1 && recipe.tickInputs.containsKey(EURecipeCapability.CAP)))
            return GTRecipe.ActionResult.SUCCESS;
        var otherInputs = new HashMap<>(recipe.tickInputs);
        otherInputs.remove(EURecipeCapability.CAP);
        return recipe.matchRecipeContents(IO.IN, machine, otherInputs, true);
    }
}
