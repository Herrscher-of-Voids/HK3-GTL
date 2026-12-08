package com.sirin.hk3gtl.common.machine.energy;

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.gui.GuiTextures;
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib.gui.widget.LabelWidget;
import com.lowdragmc.lowdraglib.gui.widget.SwitchWidget;
import com.lowdragmc.lowdraglib.gui.widget.Widget;
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup;
import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced;
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted;
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder;
import com.sirin.hk3gtl.common.machine.research.Hk3LateIndustrialMachine;
import com.sirin.hk3gtl.common.machine.research.Hk3LiquidProcessMachine;
import com.sirin.hk3gtl.common.recipe.Hk3ResearchProcessPlans;
import com.sirin.hk3gtl.common.recipe.honkai.Hk3ReactorFuels;
import com.sirin.hk3gtl.common.recipe.honkai.Hk3FuelBundlePlans;
import com.sirin.hk3gtl.common.research.Hk3ResearchRecipeRuntime;
import com.sirin.hk3gtl.common.capability.HonkaiWirelessNetwork;
import com.hepdd.gtmthings.data.WirelessEnergySavaedData;
import com.hepdd.gtmthings.api.misc.WirelessEnergyManager;
import com.hepdd.gtmthings.utils.TeamUtil;
import com.mojang.datafixers.util.Pair;
import com.sirin.hk3gtl.common.capability.Hk3EnergyTick;
import com.sirin.hk3gtl.common.capability.Hk3GridEnergyPayment;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import org.gtlcore.gtlcore.config.ConfigHolder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Comparator;
import java.math.BigInteger;
import java.util.UUID;
import java.util.stream.Collectors;

public final class Hk3ReactorMachine extends Hk3LateIndustrialMachine {
    private static final ManagedFieldHolder FIELDS = new ManagedFieldHolder(Hk3ReactorMachine.class, HK3_MANAGED_FIELD_HOLDER);
    private static final Map<String, Hk3ResearchProcessPlans.Plan> PLANS = Hk3ResearchProcessPlans.all().stream()
            .filter(p -> com.sirin.hk3gtl.common.recipe.honkai.Hk3ReactorFuels.reactor(p.role()))
            .collect(Collectors.toUnmodifiableMap(Hk3ResearchProcessPlans.Plan::id, p -> p));
    private static final Map<String, Long> OUTPUT_LIMITS = PLANS.values().stream()
            .collect(Collectors.toUnmodifiableMap(Hk3ResearchProcessPlans.Plan::role,
                    Hk3ResearchProcessPlans.Plan::outputEut, Math::max));
    @Persisted @DescSynced private double heat;
    @Persisted @DescSynced private int heatLimit = 160000;
    @Persisted @DescSynced private int fuelMultiplier = 1;
    @Persisted @DescSynced private double fuelHeatPerTick = Hk3ReactorFuels.RODS.get(0).heatPerTick();
    @Persisted @DescSynced private int rodsPerBatch = 1;
    @Persisted @DescSynced private int activityMultiplier = 1;
    @Persisted @DescSynced private boolean highGradeFuel;
    @Persisted @DescSynced private String loadedFuel = "";
    @Persisted @DescSynced private CompoundTag generationTotals = new CompoundTag();
    @Persisted @DescSynced private boolean useCoreDuration;
    @Persisted @DescSynced private boolean coreMelted;
    private boolean reconcileGeneration;
    private long lastThermalTick;

    public Hk3ReactorMachine(IMachineBlockEntity holder, String role) { super(holder, role); }
    @Override public ManagedFieldHolder getFieldHolder() { return FIELDS; }

    @Override public long getOverclockVoltage() {
        return Math.max(getMaxVoltage(), OUTPUT_LIMITS.get(researchRole()));
    }

    @Override public void onLoad() {
        super.onLoad();
        if (!isRemote()) {
            reconcileGeneration = true;
            lastThermalTick = getOffsetTimer() - 1;
            subscribeServerTick(this::thermalTick);
        }
    }

    private void stageEnergyOutput(GTRecipe recipe, int progress, int duration, Hk3EnergyTick tick) {
        UUID owner = getOwnerUUID();
        int nominal = operation(recipe).plan().ticks();
        var euOutput = recipe.getTickOutputContents(EURecipeCapability.CAP).get(0);
        BigInteger amount = BigInteger.valueOf(EURecipeCapability.CAP.of(euOutput.content));
        tick.onCommit(() -> {
            thermalTick();
            if (loadedFuel.isEmpty()) return;
            long now = getOffsetTimer();
            long coolingPeriod = 20L * duration;
            long nominalProgress = (long) nominal * progress;
            long coolingCycles = nominal > duration
                    ? (nominalProgress + nominal) / coolingPeriod - nominalProgress / coolingPeriod
                    : now % 20 == 0 ? 1 : 0;
            if (!applyHeat(now, baseHeatPerTick() * nominal / duration, coolingCycles)) return;

            BigInteger eu = nominal == duration ? amount
                    : tickShare(amount.multiply(BigInteger.valueOf(nominal)), progress, duration);
            UUID account = TeamUtil.getTeamUUID(owner);
            String key = account.toString();
            BigInteger generated = generationTotals.contains(key)
                    ? new BigInteger(generationTotals.getString(key)) : BigInteger.ZERO;
            BigInteger next = generated.add(eu);
            generationTotals.putString(key, next.toString());
            var ledger = (Hk3ReactorGridLedger) WirelessEnergySavaedData.INSTANCE;
            ledger.hk3gtl$creditReactor(getProbabilityIdentity(), account, next);
            WirelessEnergyManager.MachineData.put(Pair.of(owner, this), Hk3GridEnergyPayment.visibleBalance(eu));
            BigInteger honkai = recipe.data.contains(Hk3LiquidProcessMachine.CREDIT, Tag.TAG_STRING)
                    ? new BigInteger(recipe.data.getString(Hk3LiquidProcessMachine.CREDIT))
                    : BigInteger.valueOf(recipe.data.getLong(Hk3LiquidProcessMachine.CREDIT));
            HonkaiWirelessNetwork.insert(owner, tickShare(honkai, progress, duration), false);
            markDirty();
        });
    }

    private static BigInteger tickShare(BigInteger total, int progress, int duration) {
        if (duration == 1) return total;
        BigInteger ticks = BigInteger.valueOf(duration);
        return total.multiply(BigInteger.valueOf(progress + 1)).divide(ticks)
                .subtract(total.multiply(BigInteger.valueOf(progress)).divide(ticks));
    }

    private void reconcileGeneration() {
        var ledger = (Hk3ReactorGridLedger) WirelessEnergySavaedData.INSTANCE;
        for (String account : generationTotals.getAllKeys())
            ledger.hk3gtl$creditReactor(getProbabilityIdentity(), UUID.fromString(account),
                    new BigInteger(generationTotals.getString(account)));
    }

    @Override public boolean beforeWorking(GTRecipe recipe) {
        return !coreMelted && loadedFuel.isEmpty() && heat < operation(recipe).heatLimit() / 10.0
                && super.beforeWorking(recipe);
    }

    private Hk3FuelBundlePlans.Operation operation(GTRecipe recipe) {
        String id = recipe.data.getString(Hk3ResearchRecipeRuntime.PLAN);
        if (id.isEmpty()) id = recipe.data.getList(Hk3ResearchRecipeRuntime.MERGED, Tag.TAG_COMPOUND)
                .getCompound(0).getString(Hk3ResearchRecipeRuntime.PLAN);
        return Hk3FuelBundlePlans.get(id);
    }

    private void loadFuel(GTRecipe recipe) {
        thermalTick();
        lastThermalTick = getOffsetTimer();
        var operation = operation(recipe);
        loadedFuel = operation.plan().inputs().get(0).id();
        fuelMultiplier = operation.bundleSize();
        rodsPerBatch = operation.rodsPerBatch();
        activityMultiplier = operation.activityMultiplier();
        fuelHeatPerTick = operation.heatPerRodTick();
        heatLimit = operation.heatLimit();
        highGradeFuel = operation.highGrade();
        markDirty();
    }

    @Override protected RecipeLogic createRecipeLogic(Object... args) {
        return new ProcessLogic(this) {
            @Override protected long getMaxParallel() { return 1; }
            @Override protected Set<GTRecipe> lookupRecipeSet() {
                return super.lookupRecipeSet().stream().sorted(Comparator.comparing(
                        (GTRecipe recipe) -> operation(recipe).plan().fluidInputs().isEmpty()))
                        .collect(Collectors.toCollection(LinkedHashSet::new));
            }
            @Override protected void doDamping() {}
            @Override public void findAndHandleRecipe() {
                if (!loadedFuel.isEmpty()) return;
                lastFailedMatches = null;
                lastRecipe = null;
                lastOriginRecipe = null;
                var recipe = getRecipe();
                if (recipe != null) setupRecipe(recipe);
                recipeDirty = pendingLookup();
            }
            @Override public void setupRecipe(GTRecipe recipe) {
                int nominal = operation(recipe).plan().ticks();
                var batch = recipe.copy();
                // Core 在序列化时跳过发电配方，运行工时由本批次单独保存。
                batch.duration = useCoreDuration ? (int) Math.max(1,
                        Math.abs(nominal * ConfigHolder.INSTANCE.content.durationMultiplier)) : nominal;
                super.setupRecipe(batch);
            }
            @Override protected boolean handleTickRecipeIO(GTRecipe recipe, IO io) {
                if (io != IO.OUT) return super.handleTickRecipeIO(recipe, io);
                if (!allowed(recipe)) return false;
                stageEnergyOutput(recipe, progress, duration, getEnergyTick());
                return true;
            }
            @Override protected boolean handleRecipeIO(GTRecipe recipe, IO io) {
                boolean committed = super.handleRecipeIO(recipe, io);
                if (committed && io == IO.IN) loadFuel(recipe);
                return committed;
            }
            @Override public void resetRecipeLogic() {
                if (loadedFuel.isEmpty()) {
                    super.resetRecipeLogic();
                    if (coreMelted) super.setWorkingEnabled(false);
                } else {
                    setWaiting(Component.literal("堆芯已装料，结构恢复后继续燃烧"));
                    updateTickSubscription();
                }
            }
            @Override public void interruptRecipe() {
                if (loadedFuel.isEmpty()) super.interruptRecipe();
                else setWaiting(Component.literal("堆芯保持装料状态，等待工况恢复"));
            }
            @Override public void setWorkingEnabled(boolean enabled) {
                if (enabled && coreMelted) {
                    if (heat >= heatLimit / 10.0) return;
                    coreMelted = false;
                    Hk3ReactorMachine.this.markDirty();
                }
                super.setWorkingEnabled(enabled);
            }
        };
    }

    @Override protected void onRequiredProcessOutput(GTRecipe recipe) {
        super.onRequiredProcessOutput(recipe);
        loadedFuel = "";
        markDirty();
    }

    private double baseHeatPerTick() {
        return fuelHeatPerTick * fuelMultiplier * rodsPerBatch * activityMultiplier;
    }

    private void thermalTick() {
        if (reconcileGeneration) {
            reconcileGeneration();
            reconcileGeneration = false;
        }
        // 已成功工作的 tick 当场产热，其余 tick 在下一刻补算。
        long previousTick = getOffsetTimer() - 1;
        if (lastThermalTick < previousTick) {
            double passiveCooling = coreMelted ? Math.max(2, heatLimit / 1200.0) : 2;
            applyHeat(previousTick, loadedFuel.isEmpty() ? -passiveCooling : baseHeatPerTick(),
                    previousTick % 20 == 0 ? 1 : 0);
        }
    }

    private boolean applyHeat(long now, double change, long coolingCycles) {
        lastThermalTick = now;
        double previous = heat;
        heat = Math.max(0, heat + change);
        if (isFormed() && coolingCycles > 0 && heat > 0)
            heat -= Hk3ReactorCooling.cool(this, highGradeFuel, heat, rodsPerBatch, activityMultiplier, coolingCycles);
        if (!loadedFuel.isEmpty() && heat >= heatLimit) {
            meltDown();
            return false;
        }
        if (heat != previous) markDirty();
        return true;
    }

    private void meltDown() {
        var damaged = new ResourceLocation("hk3gtl", "broken_" + loadedFuel.substring("hk3gtl:".length()));
        loadedFuel = "";
        coreMelted = true;
        heat = heatLimit;
        var logic = getRecipeLogic();
        logic.interruptRecipe();
        logic.resetRecipeLogic();
        Containers.dropItemStack(getLevel(), getPos().getX(), getPos().getY() + 1, getPos().getZ(),
                new ItemStack(BuiltInRegistries.ITEM.get(damaged), rodsPerBatch));
        markDirty();
    }

    @Override public Widget createUIWidget() {
        var display = super.createUIWidget();
        int bottom = display.getSizeHeight();
        var panel = new WidgetGroup(0, 0, display.getSizeWidth(), bottom + 32);
        panel.setBackground(GuiTextures.BACKGROUND_INVERSE);
        panel.addWidget(display);
        var toggle = new SwitchWidget(5, bottom, 16, 16, (click, value) -> {
            if (!click.isRemote) {
                useCoreDuration = value;
                markDirty();
            }
        }).setTexture(new GuiTextureGroup(GuiTextures.BUTTON, new TextTexture("×")),
                new GuiTextureGroup(GuiTextures.BUTTON, new TextTexture("✓"))).setSupplier(() -> useCoreDuration);
        var detail = Component.translatable("hk3gtl.machine.reactor.core_duration_detail");
        toggle.setHoverTooltips(detail);
        panel.addWidget(toggle);
        panel.addWidget(new LabelWidget(26, bottom + 4, "hk3gtl.machine.reactor.core_duration"));
        var warning = new LabelWidget(5, bottom + 20, "hk3gtl.machine.reactor.heat_warning").setTextColor(0xFFFFAA00);
        warning.setHoverTooltips(detail);
        panel.addWidget(warning);
        return panel;
    }

    @Override public void addDisplayText(List<Component> lines) {
        super.addDisplayText(lines);
        if (coreMelted) lines.add(0, Component.translatable("hk3gtl.machine.reactor.melted").withStyle(ChatFormatting.RED));
        lines.add(Component.translatable("hk3gtl.machine.reactor.heat", heat, heatLimit));
        lines.add(Component.translatable("hk3gtl.machine.reactor.bundle", fuelMultiplier));
        lines.add(Component.translatable("hk3gtl.tooltip.reactor_fuel.heat", fuelHeatPerTick,
                baseHeatPerTick()));
        lines.add(Component.literal("堆芯组数：" + rodsPerBatch + "，活性倍率：" + activityMultiplier));
        lines.add(Component.translatable("hk3gtl.tooltip.reactor_fuel." + (highGradeFuel ? "high" : "low")));
        for (var coolant : Hk3ReactorCooling.Coolant.values()) {
            if (highGradeFuel && coolant != Hk3ReactorCooling.Coolant.INDUSTRIAL) continue;
            int capacity = coolant.capacityPerCycle() * rodsPerBatch * 16 * activityMultiplier;
            int maximumFluid = (int) Math.ceil((double) capacity / coolant.heatPerMb());
            lines.add(Component.translatable("hk3gtl.machine.reactor.cooling_rate",
                    Component.translatable("hk3gtl.machine.reactor.coolant." + coolant.id()),
                    coolant.heatPerMb(), capacity, maximumFluid));
        }
        BigInteger generated = generationTotals.getAllKeys().stream()
                .map(key -> new BigInteger(generationTotals.getString(key))).reduce(BigInteger.ZERO, BigInteger::add);
        lines.add(Component.literal("累计发电：" + generated + " EU"));
        lines.add(Component.translatable("hk3gtl.machine.reactor.cooling"));
    }
}
