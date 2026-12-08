package com.sirin.hk3gtl.common.integration.ae.nexus.crafting;

import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.gtl.enhancedcore.common.recipe.iv.IvBuffers;
import org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachine;
import com.lowdragmc.lowdraglib.syncdata.IContentChangeAware;
import net.minecraftforge.fml.ModList;
import org.gtlcore.gtlcore.integration.ae2.AEUtils;
import org.gtlcore.gtlcore.utils.datastructure.Int128;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class Hk3NexusWideBatch {
    public interface Slot extends IContentChangeAware { void add(AEKey key, long amount); }

    static final BigInteger MAX = Int128.MAX_VALUE.toBigInteger();
    private static final ThreadLocal<Hk3NexusWideBatch> CURRENT = new ThreadLocal<>();
    private final Hk3NexusDispatch dispatch;
    private final KeyCounter[] groups;
    private final Map<AEKey, BigInteger> inputs, held;
    private final BigInteger ready, remaining;
    private BigInteger accepted = BigInteger.ZERO;

    Hk3NexusWideBatch(Hk3NexusDispatch dispatch, KeyCounter[] groups, Map<AEKey, BigInteger> inputs,
            Map<AEKey, BigInteger> held, BigInteger ready, BigInteger remaining) {
        this.dispatch = dispatch;
        this.groups = groups;
        this.inputs = inputs;
        this.held = held;
        this.ready = ready;
        this.remaining = remaining;
    }

    static boolean supports(ICraftingProvider provider) {
        if (!(provider instanceof MEPatternBufferPartMachine buffer)) return false;
        Object[] slots = buffer.getInternalInventory();
        return slots.length > 0 && slots[0] instanceof Slot
                && !(ModList.get().isLoaded("gtl_enhancedcore") && IvBuffers.isolated(buffer));
    }

    public static Hk3NexusWideBatch matching(KeyCounter[] groups) {
        var batch = CURRENT.get();
        return batch != null && batch.groups == groups ? batch : null;
    }

    BigInteger push(BooleanSupplier nativePush) {
        var previous = CURRENT.get();
        CURRENT.set(this);
        try {
            if (!nativePush.getAsBoolean() || accepted.signum() == 0) return BigInteger.ZERO;
            inputs.forEach((key, unit) -> {
                if (!reusable(key)) Hk3NexusLedger.add(held, key, quantity(key, unit, accepted).negate());
            });
            return accepted;
        } finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }

    private boolean reusable(AEKey key) { return !dispatch.feedback && Hk3NexusDispatch.template(key); }
    private boolean fixed(AEKey key) { return AEUtils.isIntegratedCircuit(key) || reusable(key); }
    private BigInteger quantity(AEKey key, BigInteger unit, BigInteger runs) { return fixed(key) ? unit : unit.multiply(runs); }

    public void receive(Slot slot, Map<AEKey, Int128> stored, Predicate<AEKey> storesQuantity,
            Consumer<Map<AEKey, Int128>> commit) {
        BigInteger count = ready;
        Map<AEKey, BigInteger> previous = new LinkedHashMap<>();
        for (var entry : inputs.entrySet()) {
            var key = entry.getKey();
            if (!storesQuantity.test(key)) continue;
            var current = stored.get(key);
            var amount = current == null ? BigInteger.ZERO : current.toBigInteger();
            previous.put(key, amount);
            var room = MAX.subtract(amount);
            if (room.compareTo(entry.getValue()) < 0) return;
            if (!fixed(key)) count = count.min(room.divide(entry.getValue()));
        }
        if (!dispatch.hasCircuitsForTail(count, dispatch.wideLimit, remaining, held, true)) return;
        Map<AEKey, Int128> updated = new LinkedHashMap<>();
        for (var entry : inputs.entrySet()) {
            var key = entry.getKey();
            var amount = previous.get(key);
            if (amount == null) slot.add(key, 1L); // 虚拟模板只设置样板槽的配置。
            else updated.put(key, Int128.fromBigInteger(amount.add(quantity(key, entry.getValue(), count))));
        }
        commit.accept(updated);
        accepted = count;
        slot.getOnContentsChanged().run();
    }
}
