package com.sirin.hk3gtl.common.recipe;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.lookup.AbstractMapIngredient;
import com.gregtechceu.gtceu.api.recipe.lookup.Branch;
import org.gtlcore.gtlcore.api.recipe.IRecipeIterator;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public final class Hk3IngredientTreeSearch {
    private Hk3IngredientTreeSearch() {}

    public static GTRecipe find(List<AbstractMapIngredient> ingredients, Branch root, Predicate<GTRecipe> accept) {
        return visit(ingredients, root, accept, Collections.newSetFromMap(new IdentityHashMap<>()),
                Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static GTRecipe visit(List<AbstractMapIngredient> ingredients, Branch branch, Predicate<GTRecipe> accept,
            Set<Branch> visited, Set<GTRecipe> checked) {
        // 每一层都接收同一组查询词；共享分枝只需遍历一次。
        if (!visited.add(branch)) return null;
        for (var ingredient : ingredients) {
            var match = IRecipeIterator.determineRootNodes(ingredient, branch).get(ingredient);
            if (match == null) continue;
            GTRecipe found = match.map(recipe -> checked.add(recipe) && accept.test(recipe) ? recipe : null,
                    next -> visit(ingredients, next, accept, visited, checked));
            if (found != null) return found;
        }
        return null;
    }
}
