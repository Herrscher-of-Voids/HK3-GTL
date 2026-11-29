package com.sirin.hk3gtl.mixin.gtlcore;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.lookup.AbstractMapIngredient;
import com.gregtechceu.gtceu.api.recipe.lookup.Branch;
import com.gregtechceu.gtceu.api.recipe.lookup.GTRecipeLookup;
import com.sirin.hk3gtl.common.recipe.Hk3IngredientTreeSearch;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Predicate;

@Mixin(value = GTRecipeLookup.class, remap = false, priority = 1100)
public abstract class Hk3RecipeTreeFirstMatchMixin {
    @Dynamic("GTL Core 覆盖的首配方查找入口")
    @Redirect(method = "recurseIngredientTreeFindRecipe(Ljava/util/List;Lcom/gregtechceu/gtceu/api/recipe/lookup/Branch;Ljava/util/function/Predicate;IIJ)Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;",
            at = @At(value = "INVOKE", target =
                    "Lorg/gtlcore/gtlcore/api/recipe/IRecipeIterator;diveIngredientTreeFindRecipe(Ljava/util/List;Lcom/gregtechceu/gtceu/api/recipe/lookup/Branch;Ljava/util/function/Predicate;)Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;"), require = 0)
    private GTRecipe hk3gtl$findOnce(List<AbstractMapIngredient> ingredients, Branch root, Predicate<GTRecipe> filter) {
        return Hk3IngredientTreeSearch.find(ingredients, root, filter);
    }
}
