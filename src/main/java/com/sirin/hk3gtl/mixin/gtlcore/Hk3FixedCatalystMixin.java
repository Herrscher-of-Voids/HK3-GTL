package com.sirin.hk3gtl.mixin.gtlcore;

import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.ingredient.SizedIngredient;
import com.hepdd.gtmthings.common.block.machine.trait.CatalystItemStackHandler;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.sirin.hk3gtl.common.recipe.power.Hk3RecipePower;
import net.minecraft.world.item.crafting.Ingredient;
import org.gtlcore.gtlcore.api.recipe.ingredient.LongIngredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(targets = "org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferRecipeHandlerTraitBase$MEItemInputHandlerBase", remap = false)
public abstract class Hk3FixedCatalystMixin {
    @WrapOperation(method = "prepareMEHandleContents", at = @At(value = "INVOKE", target =
            "Lcom/hepdd/gtmthings/common/block/machine/trait/CatalystItemStackHandler;handleRecipeInner(Lcom/gregtechceu/gtceu/api/capability/recipe/IO;Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;Ljava/util/List;Ljava/lang/String;Z)Ljava/util/List;"))
    private List<Ingredient> hk3gtl$matchSharedCatalysts(CatalystItemStackHandler inventory, IO io, GTRecipe recipe,
            List<Ingredient> contents, String slot, boolean simulate, Operation<List<Ingredient>> original) {
        if (Hk3RecipePower.marked(recipe)) {
            for (var content : recipe.getInputContents(ItemRecipeCapability.CAP)) {
                if (content.chance != 0 || !(content.getContent() instanceof SizedIngredient tool)) continue;
                long amount = tool instanceof LongIngredient longTool ? longTool.getActualAmount() : tool.getAmount();
                long remaining = amount;
                for (int i = 0; i < inventory.getSlots() && remaining > 0; i++) {
                    var stack = inventory.getStackInSlot(i);
                    if (tool.test(stack)) remaining -= stack.getCount();
                }
                if (remaining > 0) continue;
                // Core 会复制待匹配的数量包装，副本与原配方共用内部 Ingredient。
                for (var it = contents.iterator(); it.hasNext();) {
                    if (it.next() instanceof LongIngredient copy && copy.getInner() == tool.getInner()
                            && copy.getActualAmount() == amount) {
                        it.remove();
                        break;
                    }
                }
            }
        }
        return original.call(inventory, io, recipe, contents, slot, simulate);
    }
}
