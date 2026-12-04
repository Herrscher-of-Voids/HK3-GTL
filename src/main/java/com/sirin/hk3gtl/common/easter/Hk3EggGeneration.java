package com.sirin.hk3gtl.common.easter;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.capability.recipe.*;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;
import java.math.BigInteger;
public final class Hk3EggGeneration {
    private static final class Capture {
        final MetaMachine machine;
        long energy;
        Capture(MetaMachine machine) { this.machine = machine; }
    }
    private static final class Window {
        UUID owner;
        final long[] values = new long[20];
        final long[] ticks = new long[20];
        Window(UUID owner) {
            this.owner = owner;
            Arrays.fill(ticks, Long.MIN_VALUE);
        }
    }
    private static final ThreadLocal<ArrayDeque<Capture>> ACTIVE = new ThreadLocal<>();
    private static volatile int ACTIVE_DEPTH;
    private static final Map<BlockEntity, Window> WINDOWS = new WeakHashMap<>();
    private static final BigInteger QCV_WINDOW_THRESHOLD = BigInteger.valueOf(
            com.sirin.hk3gtl.common.constants.Hk3Values.VA_LONG[com.sirin.hk3gtl.common.constants.Hk3Tiers.QCV])
            .multiply(BigInteger.valueOf(20));
    private static final long QCV_WINDOW_LONG = QCV_WINDOW_THRESHOLD.bitLength() <= 63
            ? QCV_WINDOW_THRESHOLD.longValue() : -1L;
    private Hk3EggGeneration(){}
    public static boolean tick(GTRecipe recipe,IO io,IRecipeLogicMachine logic,Map<RecipeCapability<?>,Object2IntMap<?>> cache){
        if (io != IO.OUT || !recipe.tickOutputs.containsKey(EURecipeCapability.CAP))
            return recipe.handleTickRecipeIO(io, logic, cache);
        var cap = new Capture(logic.self());
        var q = ACTIVE.get();
        if (q == null) { q = new ArrayDeque<>(2); ACTIVE.set(q); }
        q.push(cap);
        ACTIVE_DEPTH++;
        try { return recipe.handleTickRecipeIO(io, logic, cache); }
        finally {
            ACTIVE_DEPTH--;
            q.pop();
            if (q.isEmpty()) ACTIVE.remove();
            if (cap.energy > 0) record(cap.machine, cap.energy);
        }
    }
    public static void accepted(long amount){
        if (ACTIVE_DEPTH == 0 || amount <= 0) return;
        var q = ACTIVE.get();
        if (q == null || q.isEmpty()) return;
        var top = q.peek();
        top.energy = Hk3EggProductionData.plus(top.energy, amount);
    }
    private static void record(MetaMachine machine,long amount){
        if(!(machine.getLevel() instanceof ServerLevel level)||!(machine.getHolder() instanceof BlockEntity be)||!level.getServer().isSameThread())return;
        UUID owner;
        if (machine instanceof com.sirin.hk3gtl.common.machine.Hk3WorkableMultiblockMachine own) owner = own.getOwnerUUID();
        else {
            var tag = be.getPersistentData();
            owner = tag.hasUUID(Hk3EggProduction.OWNER) ? tag.getUUID(Hk3EggProduction.OWNER) : null;
        }
        if (owner == null) return;
        var data = Hk3EggProductionData.get(level.getServer());
        boolean need68 = data.count(owner, "receipt:68") == 0;
        boolean need34 = data.count(owner, "receipt:34") == 0;
        if (!need68 && !need34) return;
        if (need68) {
            data.produced(owner, "context:generated_eu", amount);
            if (data.count(owner, "context:generated_eu") >= 1234567890L) data.produced(owner, "receipt:68", 1);
        }
        if (!need34) return;
        long now = level.getServer().overworld().getGameTime();
        var window = WINDOWS.get(be);
        if (window == null || !owner.equals(window.owner)) {
            window = new Window(owner);
            WINDOWS.put(be, window);
        }
        int slot = Math.floorMod(now, 20);
        if (window.ticks[slot] != now) { window.ticks[slot] = now; window.values[slot] = 0; }
        window.values[slot] = Hk3EggProductionData.plus(window.values[slot], amount);
        long sum = 0;
        boolean overflow = false;
        for (int i = 0; i < 20; i++) {
            if (window.ticks[i] <= now && window.ticks[i] > now - 20) {
                long v = window.values[i];
                if (sum > Long.MAX_VALUE - v) { overflow = true; break; }
                sum += v;
            }
        }
        boolean reached;
        if (!overflow && QCV_WINDOW_LONG >= 0) reached = sum >= QCV_WINDOW_LONG;
        else {
            BigInteger total = BigInteger.ZERO;
            for (int i = 0; i < 20; i++)
                if (window.ticks[i] <= now && window.ticks[i] > now - 20)
                    total = total.add(BigInteger.valueOf(window.values[i]));
            reached = total.compareTo(QCV_WINDOW_THRESHOLD) >= 0;
        }
        if (reached) {
            data.produced(owner, "receipt:34", 1);
            WINDOWS.remove(be);
        }
    }
}
