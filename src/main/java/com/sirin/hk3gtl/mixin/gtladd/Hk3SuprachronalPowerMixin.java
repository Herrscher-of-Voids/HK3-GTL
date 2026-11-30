package com.sirin.hk3gtl.mixin.gtladd;

import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.sirin.hk3gtl.common.machine.Hk3RecipeCalculationHelper;
import com.sirin.hk3gtl.common.machine.ParallelData;
import com.sirin.hk3gtl.common.recipe.power.Hk3IsolatedPower;
import com.sirin.hk3gtl.common.recipe.power.Hk3PowerPorts;
import com.sirin.hk3gtl.common.recipe.power.Hk3PowerWork;
import com.sirin.hk3gtl.common.recipe.power.Hk3RecipePower;
import com.sirin.hk3gtl.common.research.Hk3ResearchRecipeRuntime;
import org.gtlcore.gtlcore.api.machine.multiblock.ParallelMachine;
import org.gtlcore.gtlcore.api.machine.trait.ILockRecipe;
import org.gtlcore.gtlcore.api.recipe.IGTRecipe;
import org.gtlcore.gtlcore.api.recipe.IParallelLogic;
import org.gtlcore.gtlcore.api.recipe.RecipeRunnerHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

@Pseudo
@Mixin(targets = "com.gtladd.gtladditions.api.machine.logic.MutableRecipesLogic", remap = false)
public abstract class Hk3SuprachronalPowerMixin extends RecipeLogic implements Hk3PowerWork.Mutable, ILockRecipe {
    @Shadow @Final private BiPredicate<GTRecipe, IRecipeLogicMachine> recipeCheck;
    @Unique private GTRecipe hk3gtl$pooled;

    protected Hk3SuprachronalPowerMixin(IRecipeLogicMachine machine) {
        super(machine);
    }

    @Override
    public boolean hk3gtl$usesFixedMutablePower() {
        return Hk3PowerPorts.usesExtendedVoltage(machine.getRecipeType());
    }

    @Inject(method = "handleRecipeWorking", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$workFixed(CallbackInfo callback) {
        if (hk3gtl$usesFixedMutablePower() && Hk3RecipePower.marked(lastRecipe)) {
            super.handleRecipeWorking();
            callback.cancel();
        }
    }

    @Inject(method = "onRecipeFinish", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$finishFixed(CallbackInfo callback) {
        if (hk3gtl$usesFixedMutablePower() && Hk3RecipePower.marked(lastRecipe)) {
            markLastRecipeDirty();
            lastOriginRecipe = null;
            super.onRecipeFinish();
            callback.cancel();
        }
    }

    @Override
    protected boolean handleRecipeIO(GTRecipe recipe, IO io) {
        if (hk3gtl$usesFixedMutablePower() && Hk3RecipePower.marked(recipe)) {
            if (io != IO.IN) return RecipeRunnerHelper.handleRecipeOutput(machine, recipe);
            if (!RecipeRunnerHelper.handleRecipeInput(machine, recipe)) return false;
            if (isMultipleRecipeMode() && !isLock()) hk3gtl$pooled = hk3gtl$findFixed(recipe);
            return true;
        }
        return super.handleRecipeIO(recipe, io);
    }

    @Inject(method = "setupRecipe", at = @At("RETURN"), require = 1)
    private void hk3gtl$useCommittedPool(GTRecipe recipe, CallbackInfo callback) {
        if (hk3gtl$pooled != null) {
            lastRecipe = hk3gtl$pooled;
            hk3gtl$pooled = null;
        }
    }

    @Shadow public abstract boolean isMultipleRecipeMode();
    @Shadow public abstract int getMultipleThreads();

    @Inject(method = "findAndHandleRecipe", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$findSingleFixed(CallbackInfo callback) {
        if (isMultipleRecipeMode()) return;
        GTRecipe fixed = hk3gtl$findFixed(null);
        if (fixed != null) {
            lastRecipe = null;
            setupRecipe(fixed);
            callback.cancel();
        }
    }

    @Inject(method = "getRecipe", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$findFixedBeforePooling(CallbackInfoReturnable<GTRecipe> callback) {
        GTRecipe fixed = hk3gtl$findFixed(null);
        if (fixed != null) callback.setReturnValue(fixed);
    }

    @Unique
    private GTRecipe hk3gtl$findFixed(GTRecipe first) {
        if (!hk3gtl$usesFixedMutablePower() || !machine.hasProxies()) return null;
        GTRecipe locked = isLock() ? getLockRecipe() : null;
        var recipes = locked == null
                ? machine.getRecipeType().getLookup().getRecipeIterator(machine, Hk3RecipePower::marked)
                : List.of(locked).iterator();
        long capacity = ((ParallelMachine) machine).getMaxParallel();
        if (isMultipleRecipeMode()) capacity *= getMultipleThreads();
        var origins = new ArrayList<GTRecipe>();
        var scaled = new ArrayList<GTRecipe>();
        GTRecipe batch = first;
        long reserved = 0;
        if (first != null) {
            origins.add(lastOriginRecipe);
            scaled.add(first);
            reserved = IGTRecipe.of(first).getRealParallels();
        }
        while (reserved < capacity && recipes.hasNext()) {
            GTRecipe recipe = recipes.next();
            if (first != null && recipe.id.equals(origins.get(0).id)) continue;
            if (!Hk3RecipePower.marked(recipe) || recipeCheck != null && !recipeCheck.test(recipe, machine)) continue;
            GTRecipe fixed = machine.doModifyRecipe(recipe.copy(), ocParams, ocResult);
            if (fixed == null || batch != null && batch.duration != fixed.duration
                    || !RecipeRunnerHelper.matchRecipeInputNocache(machine, fixed)) continue;
            long power = Hk3IsolatedPower.parallel(this, fixed, capacity - reserved);
            long limit = Math.min(power, Math.max(1, IParallelLogic.getMaxParallel(machine, fixed, power)));
            origins.add(recipe);
            GTRecipe next = hk3gtl$fitFixed(fixed, limit, origins, scaled);
            if (next == null) {
                origins.remove(origins.size() - 1);
                continue;
            }
            GTRecipe single = scaled.get(scaled.size() - 1);
            if (first == null) {
                RecipeRunnerHelper.matchRecipeInput(machine, single);
                if (isLock()) setLockRecipe(recipe);
                lastOriginRecipe = recipe;
                return single;
            }
            // ME 样板仓按槽取料；每份配方保留自己的输入匹配。
            if (!RecipeRunnerHelper.handleRecipeInputNocache(machine, single)) {
                scaled.remove(scaled.size() - 1);
                origins.remove(origins.size() - 1);
                continue;
            }
            batch = next;
            reserved += IGTRecipe.of(single).getRealParallels();
        }
        return batch == first ? null : batch;
    }

    @Unique
    private GTRecipe hk3gtl$fitFixed(GTRecipe recipe, long limit, List<GTRecipe> origins, ArrayList<GTRecipe> scaled) {
        GTRecipe best = null;
        GTRecipe bestSingle = null;
        long low = 1;
        long high = limit;
        while (low <= high) {
            long parallel = best == null && high == limit ? limit : low + (high - low) / 2;
            GTRecipe single = Hk3IsolatedPower.scale(recipe, parallel);
            scaled.add(single);
            GTRecipe candidate = single;
            if (scaled.size() > 1) {
                long[] parallels = scaled.stream().mapToLong(r -> IGTRecipe.of(r).getRealParallels()).toArray();
                candidate = Hk3RecipeCalculationHelper.buildNormalRecipe(
                        new ParallelData(origins, parallels, false, scaled), recipe.recipeType);
            }
            scaled.remove(scaled.size() - 1);
            if (candidate != null && RecipeRunnerHelper.matchRecipeInputNocache(machine, single)
                    && RecipeRunnerHelper.matchRecipeOutput(machine, candidate)
                    && candidate.checkConditions(this).isSuccess() && candidate.matchTickRecipe(machine).isSuccess()) {
                best = candidate;
                bestSingle = single;
                low = parallel + 1;
            } else high = parallel - 1;
        }
        if (best == null) return null;
        scaled.add(bestSingle);
        if (scaled.size() > 1) {
            long total = 0;
            for (GTRecipe member : scaled) {
                Hk3ResearchRecipeRuntime.mergeReceipt(best, member);
                total += IGTRecipe.of(member).getRealParallels();
            }
            IGTRecipe.of(best).setRealParallels(total);
        }
        return best;
    }

    @Inject(method = "checkRecipe", at = @At("HEAD"), cancellable = true, require = 1)
    private void hk3gtl$excludeFixedFromPooling(GTRecipe recipe, CallbackInfoReturnable<Boolean> callback) {
        if (hk3gtl$usesFixedMutablePower() && Hk3RecipePower.marked(recipe)) callback.setReturnValue(false);
    }
}
