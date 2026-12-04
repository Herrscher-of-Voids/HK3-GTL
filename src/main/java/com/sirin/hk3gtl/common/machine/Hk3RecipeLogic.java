package com.sirin.hk3gtl.common.machine;

import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilitySupport;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.sirin.hk3gtl.common.research.Hk3RecipeAccess;
import com.sirin.hk3gtl.common.research.Hk3DispatchResearch;
import com.sirin.hk3gtl.common.research.Hk3RecipeEnvironment;
import com.sirin.hk3gtl.common.research.Hk3ResearchHwLoad;
import com.sirin.hk3gtl.common.capability.Hk3EnergyTick;
import com.sirin.hk3gtl.common.capability.Hk3RefundJournal;
import com.sirin.hk3gtl.common.capability.Hk3MaterialTick;
import com.sirin.hk3gtl.common.capability.Hk3DualEnergyCosts;
import com.sirin.hk3gtl.common.capability.HonkaiWirelessNetwork;
import com.sirin.hk3gtl.common.capability.IDualEnergyConsumer;
import com.sirin.hk3gtl.common.easter.Hk3EggEnergy;
import com.sirin.hk3gtl.common.recipe.power.Hk3RecipePower;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import java.math.BigInteger;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public class Hk3RecipeLogic extends RecipeLogic {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final GTRecipe.ActionResult COMMIT_FAILED = GTRecipe.ActionResult.fail(
            () -> Component.translatable("hk3gtl.machine.recipe_commit_failed"));
    private static final GTRecipe.ActionResult PAUSED = GTRecipe.ActionResult.fail(
            () -> Component.translatable("hk3gtl.compat.environment_paused"));
    private static final GTRecipe.ActionResult NO_HONKAI = GTRecipe.ActionResult.fail(
            () -> Component.translatable("hk3gtl.machine.honkai_payment_failed"));
    private static final GTRecipe.ActionResult UNSUPPORTED = GTRecipe.ActionResult.fail(
            () -> Component.translatable("hk3gtl.machine.energy_scope_required"));
    private Hk3EnergyTick energyTick;
    private Hk3ResearchHwLoad hwLoad;
    private final boolean eggAnchor;
    private boolean workingScope;
    private boolean tickHandled;
    private boolean tickSucceeded;
    private long lastFailureLog;
    private int idleTicks;
    private int idleDelay;

    public Hk3RecipeLogic(IRecipeLogicMachine machine) {
        super(machine);
        this.eggAnchor = machine instanceof com.sirin.hk3gtl.common.machine.research.Hk3ResearchProcessMachine process
                && "I35".equals(process.researchRole());
    }

    protected boolean pendingLookup() { return false; }

    @Override public void markLastRecipeDirty() {
        idleDelay = 0;
        idleTicks = 0;
        super.markLastRecipeDirty();
    }

    @Override public void resetRecipeLogic() {
        idleDelay = 0;
        idleTicks = 0;
        super.resetRecipeLogic();
    }

    @Override public void serverTick() {
        if (!isIdle() && !isSuspend() && Hk3ProbabilitySupport.AVAILABLE
                && com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService.retireCompleted(this)) return;
        if (isIdle() && !isSuspend() && lastRecipe == null && !recipeDirty && !pendingLookup()
                && machine.keepSubscribing()) {
            if (getMachine().getOffsetTimer() % 5 != 0) return;
            if (idleDelay > 0 && (idleTicks += 5) < idleDelay) return;
            idleTicks = 0;
            super.serverTick();
            if (isIdle() && lastRecipe == null && !recipeDirty && !pendingLookup())
                idleDelay = idleDelay == 0 ? 20 : Math.min(100, idleDelay * 2);
            else
                idleDelay = 0;
            return;
        }
        idleDelay = 0;
        idleTicks = 0;
        super.serverTick();
    }

    public boolean dispatchProbabilityOrder() {
        boolean handled = Hk3ProbabilitySupport.AVAILABLE
                && com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService.find(this);
        if (handled) { lastFailedMatches = null; lastOriginRecipe = null; }
        return handled;
    }

    @Override public void findAndHandleRecipe() {
        if (!dispatchProbabilityOrder()) super.findAndHandleRecipe();
    }

    @Override public void onRecipeFinish() {
        if (Hk3ProbabilitySupport.AVAILABLE
                && com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService.blocksFinish(this)) {
            setWaiting(Component.literal("专属概率订单完成条件待恢复，原批次令牌保留"));
            return;
        }
        super.onRecipeFinish();
    }

    @Override protected boolean handleRecipeIO(GTRecipe recipe, com.gregtechceu.gtceu.api.capability.recipe.IO io) {
        Boolean special = Hk3ProbabilitySupport.AVAILABLE
                ? com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService.input(this, recipe, io) : null;
        boolean handled = special != null ? special : super.handleRecipeIO(recipe, io);
        if (handled) {
            var load = (Hk3WorkableMultiblockMachine) getMachine();
            if (io == IO.IN) Hk3DispatchResearch.started(load, recipe);
            else if (io == IO.OUT) Hk3DispatchResearch.settled(load, recipe);
        }
        return handled;
    }

    public Hk3EnergyTick getEnergyTick() { return workingScope ? energyTick : null; }

    public void recordEuPayment(UUID payer, BigInteger amount) { hwLoad.grid(payer, amount); }

    public boolean retryPendingRefund() {
        if (workingScope) return true;
        try {
            if (energyTick == null) energyTick = Hk3RefundJournal.resume(getMachine());
            if (energyTick == null) return true;
            if (energyTick.finish(false)) { energyTick = null; return true; }
            reportFailure(energyTick.failure());
        } catch (RuntimeException problem) { reportFailure(problem); }
        setWaiting(Component.translatable("hk3gtl.machine.energy_refund_pending"));
        return false;
    }

    @Override
    public void handleRecipeWorking() {
        if (Hk3ProbabilitySupport.AVAILABLE
                && com.sirin.hk3gtl.common.integration.ae.exact.Hk3ProbabilityOrderService.blocksWork(this)) {
            setWaiting(Component.literal("专属概率订单已暂停，原批次令牌保留"));
            return;
        }
        if (workingScope) throw new IllegalStateException("不允许嵌套运行同一机器");
        if (!(getMachine().getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        if (!retryPendingRefund()) return;
        try { energyTick = Hk3RefundJournal.open(getMachine()); }
        catch (RuntimeException problem) {
            reportFailure(problem);
            setWaiting(Component.translatable("hk3gtl.machine.energy_refund_pending"));
            return;
        }
        workingScope = true;
        if (hwLoad == null) hwLoad = new Hk3ResearchHwLoad((Hk3WorkableMultiblockMachine) getMachine());
        else hwLoad.reset();
        tickHandled = false;
        tickSucceeded = false;
        int before = progress;
        try {
            energyTick.runWork(super::handleRecipeWorking, () -> tickSucceeded && progress == before + 1);
        } catch (RuntimeException problem) {
            reportFailure(problem);
            setWaiting(Component.translatable("hk3gtl.machine.recipe_commit_failed"));
        } finally {
            // 原版GT及指定GTLCore均在IO成功、onWorking通过后恰好推进一次。
            workingScope = false;
            reportFailure(energyTick.failure());
            if (energyTick.settled()) energyTick = null;
            else setWaiting(Component.translatable("hk3gtl.machine.energy_refund_pending"));
        }
    }

    private void reportFailure(RuntimeException problem) {
        if (problem == null) return;
        long now = System.nanoTime();
        if (lastFailureLog != 0 && now - lastFailureLog < 10_000_000_000L) return;
        lastFailureLog = now;
        LOGGER.warn("[HK3GTL] 机器物料或能源结算／退款异常，位置={}", getMachine().getPos(), problem);
    }

    @Override
    public GTRecipe.ActionResult handleTickRecipe(GTRecipe recipe) {
        if (!workingScope || energyTick == null || tickHandled) return UNSUPPORTED;
        tickHandled = true;
        // 未接入工作票据的外部推进器已拒绝；正常路径仍保留只读研究和环境判定。
        try {
            var machine = getMachine();
            if (Hk3RecipeAccess.blocks(recipe, machine)
                    || Hk3RecipeEnvironment.throttlesByGaze(machine)) return PAUSED;
        } catch (RuntimeException unavailable) { return PAUSED; }
        var result = recipe.hasTick() ? recipe.matchTickRecipe((IRecipeLogicMachine) getMachine())
                : Hk3RecipePower.check(recipe, this);
        if (!result.isSuccess()) return result;
        if (getMachine() instanceof IDualEnergyConsumer consumer) {
            BigInteger cost = Hk3DualEnergyCosts.getMergedCost(recipe);
            if (cost == null) cost = BigInteger.valueOf(Hk3DualEnergyCosts.resolve(
                    recipe.id, getMachine().getDefinition().getId().getPath()));
            var owner = consumer.getDualEnergyOwner();
            if (!HonkaiWirelessNetwork.reserve(owner, cost, energyTick)) return NO_HONKAI;
            hwLoad.honkai(owner, cost);
            if (cost.signum() > 0) energyTick.onCommit(() -> Hk3EggEnergy.paid(getMachine(), owner, true));
        }
        boolean grid = Hk3RecipePower.usesPlayerGrid(recipe, this);
        if (grid && !Hk3RecipePower.hasNonEuTick(recipe)) {
            if (!handleTickRecipeIO(recipe, IO.IN)) return COMMIT_FAILED;
        } else if (recipe.hasTick()) {
            if (grid && !Hk3RecipePower.payPlayerGrid(recipe, this)) return COMMIT_FAILED;
            GTRecipe tickRecipe = grid ? Hk3RecipePower.withoutEU(recipe) : recipe;
            result = Hk3MaterialTick.run(energyTick, tickRecipe, this,
                    () -> commitTick(() -> GTRecipe.ActionResult.SUCCESS,
                            () -> handleTickRecipeIO(tickRecipe, IO.IN),
                            () -> handleTickRecipeIO(tickRecipe, IO.OUT)));
        }
        tickSucceeded = result.isSuccess();
        if (tickSucceeded) {
            if (eggAnchor) energyTick.onCommit(() -> Hk3EggEnergy.worked(getMachine()));
            hwLoad.observe(recipe, energyTick);
        }
        return result;
    }

    @Override
    protected boolean handleTickRecipeIO(GTRecipe recipe, IO io) {
        // 只耗 EU 的配方仍经过各机器的每刻输入检查。
        if (io == IO.IN && Hk3RecipePower.usesPlayerGrid(recipe, this) && !Hk3RecipePower.hasNonEuTick(recipe))
            return Hk3RecipePower.payPlayerGrid(recipe, this);
        return super.handleTickRecipeIO(recipe, io);
    }

    /** 不改写原失败原因；失败输入不能执行输出，回调异常不伪装成功。 */
    public static GTRecipe.ActionResult commitTick(Supplier<GTRecipe.ActionResult> simulate,
                                                  BooleanSupplier input, BooleanSupplier output) {
        var result = simulate.get();
        if (!result.isSuccess()) return result;
        if (!input.getAsBoolean() || !output.getAsBoolean()) return COMMIT_FAILED;
        return GTRecipe.ActionResult.SUCCESS;
    }
}
