package com.sirin.hk3gtl.mixin.gtlcore;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.lookup.AbstractMapIngredient;
import com.gregtechceu.gtceu.api.recipe.lookup.Branch;
import com.gregtechceu.gtceu.api.recipe.lookup.RecipeIterator;
import com.sirin.hk3gtl.common.recipe.Hk3IngredientTreeSearch;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

@Mixin(value = RecipeIterator.class, remap = false, priority = 1100)
public abstract class Hk3RecipeTreeCollectionMixin {
    @Dynamic("GTL Core 的批量配方查找入口")
    @Redirect(method = "gtlCore$findNextRecipeSet", at = @At(value = "INVOKE", target =
            "Lorg/gtlcore/gtlcore/api/recipe/IRecipeIterator;diveIngredientTreeFindRecipeCollection(Ljava/util/List;Lcom/gregtechceu/gtceu/api/recipe/lookup/Branch;Ljava/util/function/Predicate;Ljava/util/Set;)Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;"), require = 0)
    private GTRecipe hk3gtl$collectOnce(List<AbstractMapIngredient> ingredients, Branch root,
            Predicate<GTRecipe> filter, Set<GTRecipe> recipes) {
        return Hk3IngredientTreeSearch.find(ingredients, root, recipe -> {
            if (filter.test(recipe)) recipes.add(recipe);
            return false;
        });
    }
}
