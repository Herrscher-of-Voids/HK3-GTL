package com.sirin.hk3gtl.common.integration.ae.nexus.crafting;

import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ExactScaledPattern;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilitySupport;
import org.gtlcore.gtlcore.common.data.GTLItems;
import org.gtlcore.gtlcore.common.item.VirtualIngredientBehavior;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachineBase;
import org.gtlcore.gtlcore.integration.ae2.AEUtils;
import org.gtlcore.gtlcore.integration.ae2.crafting.CraftingPatternAutoExpand;
import org.gtlcore.gtlcore.integration.ae2.crafting.IPatternProviderAutoExpand;
import org.gtlcore.gtlcore.integration.ae2.graph.GraphDispatchContext;
import org.gtlcore.gtlcore.integration.ae2.graph.GraphDispatchPreflight;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class Hk3NexusDispatch {
    private final Hk3NexusRecipe recipe;
    private final Map<AEKey, Long> unit = new LinkedHashMap<>();
    final boolean processing, feedback, hasSetup;
    final long wireLimit;
    final BigInteger wideLimit;

    Hk3NexusDispatch(Hk3NexusRecipe recipe) {
        this.recipe = recipe;
        processing = recipe.pattern.supportsPushInputsToExternalInventory();
        feedback = !Collections.disjoint(recipe.inputs.keySet(), recipe.outputs.keySet());
        hasSetup = processing && recipe.inputs.keySet().stream().anyMatch(Hk3NexusDispatch::setup);
        BigInteger cap = Hk3NexusLedger.LONG_MAX, wide = Hk3NexusWideBatch.MAX;
        for (var entry : recipe.inputs.entrySet()) {
            unit.put(entry.getKey(), Hk3NexusLedger.project(entry.getValue()));
            cap = cap.min(Hk3NexusLedger.LONG_MAX.divide(entry.getValue()));
            if (!hasSetup || !setup(entry.getKey())) wide = wide.min(Hk3NexusWideBatch.MAX.divide(entry.getValue()));
        }
        for (var amount : recipe.outputs.values()) cap = cap.min(Hk3NexusLedger.LONG_MAX.divide(amount));
        // 缩放样板仍包含已从确定产量中排除的概率副产物。
        for (var output : recipe.pattern.getOutputs()) cap = cap.min(BigInteger.valueOf(Long.MAX_VALUE / output.amount()));
        wideLimit = feedback ? BigInteger.ONE : wide;
        wireLimit = feedback ? Math.min(1L, cap.longValueExact()) : cap.longValueExact();
    }

    static boolean template(AEKey key) {
        return key instanceof AEItemKey item && GTLItems.VIRTUAL_INGREDIENT.isIn(item.getReadOnlyStack())
                && VirtualIngredientBehavior.isMarked(item.getReadOnlyStack())
                && !VirtualIngredientBehavior.canonicalStack(item.getReadOnlyStack()).isEmpty();
    }

    static boolean setup(AEKey key) { return AEUtils.isIntegratedCircuit(key) || template(key); }

    record Offer(ICraftingProvider provider, long operations, boolean expanded, boolean bufferTemplates) {
        Offer sized(long count) { return count == operations ? this : new Offer(provider, count, expanded, bufferTemplates); }
        boolean reusable(AEKey key) { return bufferTemplates && template(key); }
        boolean fixed(AEKey key) { return expanded && (AEUtils.isIntegratedCircuit(key) || reusable(key)); }
        long copies(AEKey key, long count) { return fixed(key) ? 1 : count; }
    }

    Offer offer(ICraftingProvider provider, long requested) {
        var pattern = recipe.pattern;
        boolean expanded = CraftingPatternAutoExpand.canAutoExpand(processing, provider);
        long smart = processing && requested > 1 ? Hk3ExactScaledPattern.providerLimit(provider, pattern, requested) : 0;
        boolean scaledPattern = smart > 0 && (!expanded || !hasSetup);
        long limit = smart > 0 ? smart : expanded ? requested : Math.min(requested, 1L);
        long accepted = GraphDispatchContext.call(unit, limit, () -> {
            if (!GraphDispatchContext.allowed(provider, pattern)) return 0L;
            long cap = expanded && provider instanceof IPatternProviderAutoExpand sizing
                    ? Math.min(limit, sizing.gtlcore$getMaxPatternOperations(pattern, limit)) : limit;
            if (cap == 1 && scaledPattern && provider instanceof PatternProviderLogic) cap = limit;
            return cap > 0 ? GraphDispatchContext.capacity(provider, pattern, cap) : 0L;
        });
        return new Offer(provider, accepted, expanded && !scaledPattern, expanded && !feedback && provider instanceof MEPatternBufferPartMachineBase);
    }

    boolean acceptsOutputs(ICraftingProvider provider) {
        return !Hk3ProbabilitySupport.AVAILABLE || Collections.disjoint(recipe.outputs.keySet(),
                Hk3ProbabilityOrderService.rolledOutputs(provider, recipe.pattern));
    }

    BigInteger pushWide(ICraftingProvider provider, BigInteger ready, BigInteger remaining, Map<AEKey, BigInteger> held) {
        var groups = Hk3NexusRecipe.copy(recipe.grouped);
        var batch = new Hk3NexusWideBatch(this, groups, recipe.inputs, held, ready, remaining);
        return batch.push(() -> GraphDispatchContext.call(unit, Hk3NexusLedger.project(ready), () ->
                GraphDispatchContext.allowed(provider, recipe.pattern) && provider.pushPattern(recipe.pattern, groups)));
    }

    Map<AEKey, BigInteger> plannedSetup(Hk3NexusCrafting.ProviderTurn turn, BigInteger requested) {
        for (var provider : turn.wide) if (acceptsOutputs(provider) && GraphDispatchContext.call(unit, 1L,
                () -> GraphDispatchContext.allowed(provider, recipe.pattern))) {
            Map<AEKey, BigInteger> sizes = new LinkedHashMap<>();
            unit.keySet().forEach(key -> {
                if (template(key)) sizes.put(key, BigInteger.ZERO);
                else if (AEUtils.isIntegratedCircuit(key)) sizes.put(key, requested.min(wideLimit));
            });
            return sizes;
        }
        Offer best = null;
        for (var provider : turn.regular) {
            if (!acceptsOutputs(provider)) continue;
            var candidate = offer(provider, Math.min(wireLimit, Hk3NexusLedger.project(requested)));
            if (!candidate.expanded() || candidate.operations() <= 0) continue;
            if (best == null || candidate.operations() > best.operations()
                    || candidate.operations() == best.operations() && provider instanceof MEPatternBufferPartMachineBase) best = candidate;
        }
        if (best == null) return Map.of();
        Map<AEKey, BigInteger> sizes = new LinkedHashMap<>();
        for (var key : unit.keySet()) {
            if (best.reusable(key)) sizes.put(key, BigInteger.ZERO);
            else if (best.fixed(key) && best.operations() > 1) sizes.put(key, BigInteger.valueOf(best.operations()));
        }
        return sizes;
    }

    long stocked(Offer offer, Map<AEKey, BigInteger> held) {
        long count = offer.operations();
        for (var entry : recipe.inputs.entrySet()) {
            var stock = held.getOrDefault(entry.getKey(), BigInteger.ZERO);
            if (stock.compareTo(entry.getValue()) < 0) return 0;
            if (!offer.fixed(entry.getKey())) count = Math.min(count, Hk3NexusLedger.project(stock.divide(entry.getValue())));
        }
        return count;
    }

    boolean hasCircuitsForTail(BigInteger count, BigInteger bestBatch, BigInteger remaining, Map<AEKey, BigInteger> held, boolean expanded) {
        if (!hasSetup || bestBatch.compareTo(BigInteger.ONE) <= 0 || expanded && count.equals(bestBatch) || count.equals(remaining)) return true;
        var later = remaining.subtract(count).subtract(BigInteger.ONE).divide(bestBatch).add(BigInteger.ONE);
        for (var entry : recipe.inputs.entrySet()) {
            var key = entry.getKey();
            if (AEUtils.isIntegratedCircuit(key) && held.getOrDefault(key, BigInteger.ZERO).compareTo(
                    entry.getValue().multiply(later.add(expanded ? BigInteger.ONE : count))) < 0) return false;
        }
        return true;
    }

    boolean push(Offer offer, long count, Map<AEKey, BigInteger> held) {
        var provider = offer.provider();
        var pattern = offer.expanded() ? recipe.pattern : Hk3ExactScaledPattern.forDispatch(recipe.pattern, count);
        var groups = new KeyCounter[recipe.grouped.length];
        for (int i = 0; i < groups.length; i++) {
            var group = groups[i] = new KeyCounter();
            for (var entry : recipe.grouped[i]) group.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), offer.copies(entry.getKey(), count)));
        }
        // EAEP 的缩放样板本身已代表整批；Core 的原样板通过上下文传递实际份数。
        boolean accepted = offer.expanded() || count == 1 && provider instanceof GraphDispatchPreflight
                ? GraphDispatchContext.call(unit, count, () -> provider.pushPattern(pattern, groups))
                : provider.pushPattern(pattern, groups);
        if (accepted) recipe.inputs.forEach((key, amount) -> {
            if (!offer.reusable(key)) Hk3NexusLedger.add(held, key, amount.multiply(BigInteger.valueOf(-offer.copies(key, count))));
        });
        return accepted;
    }
}
