package com.sirin.hk3gtl.common.recipe.power;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.capability.IEnergyContainer;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.common.data.GTRecipeTypes;
import com.sirin.hk3gtl.common.recipe.Hk3ResearchProcessPlans;
import com.sirin.hk3gtl.common.recipe.Hk3ResearchProcessTypes;
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gtl.enhancedcore.common.recipe.GridEnergyRecipeInput;
import com.hepdd.gtmthings.api.capability.IBindable;
import com.hepdd.gtmthings.utils.TeamUtil;
import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableEnergyContainer;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.hepdd.gtmthings.api.misc.WirelessEnergyManager;
import com.sirin.hk3gtl.common.capability.Hk3GridEnergyRefund;
import com.sirin.hk3gtl.common.capability.Hk3RefundActions;
import com.sirin.hk3gtl.common.capability.Hk3RefundJournal;
import com.sirin.hk3gtl.common.capability.Hk3RefundTarget;
import com.sirin.hk3gtl.common.constants.Hk3Tiers;
import com.sirin.hk3gtl.common.machine.Hk3WorkableMultiblockMachine;
import com.sirin.hk3gtl.common.machine.trait.Hk3PlayerGridEnergyTrait;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 从GT实际配方代理取出可验证的现有能源缓冲仓，不按聚合电压猜测单仓供能。
 */
public final class Hk3PowerPorts {
    private static final ResourceLocation ADD_GRID_INPUT = new ResourceLocation("gtladditions", "wireless_energy_network_input_terminal");
    private static final boolean ENHANCED_LOADED = ModList.get().isLoaded("gtl_enhancedcore");
    private static final IO[] INPUT_IOS = { IO.IN, IO.BOTH };
    private Hk3PowerPorts() {}
    public static Hk3PortPayment.Port of(NotifiableEnergyContainer energy) { return new Buffer(energy); }

    public static List<Hk3PortPayment.Port> of(RecipeLogic logic) {
        var result = new ArrayList<Hk3PortPayment.Port>(4);
        var seen = new ReferenceOpenHashSet<IEnergyContainer>(4);
        HashSet<UUID> gridAccounts = null;
        if (logic.getMachine() instanceof WorkableElectricMultiblockMachine machine) {
            var nativeGrid = NativeAddGrid.find(machine);
            if (nativeGrid != null) {
                result.add(nativeGrid);
                gridAccounts = new HashSet<>(2);
                gridAccounts.add(TeamUtil.getTeamUUID(nativeGrid.owner));
            }
        }
        for (IO io : INPUT_IOS) {
            var handlers = logic.machine.getCapabilitiesProxy().get(io, EURecipeCapability.CAP);
            if (handlers == null) continue;
            for (var handler : handlers) {
                if (!(handler instanceof IEnergyContainer energy) || !seen.add(energy)) continue;
                if (energy instanceof Hk3PlayerGridEnergyTrait grid
                        && grid.getMachine() instanceof Hk3WorkableMultiblockMachine machine && machine.getOwnerUUID() != null)
                    result.add(new PlayerGrid(grid, machine.getOwnerUUID()));
                else if (standard(energy)) result.add(new Buffer((NotifiableEnergyContainer) energy));
                else {
                    var grid = AddonGrid.from(energy, ENHANCED_LOADED);
                    if (grid != null) {
                        if (gridAccounts == null) gridAccounts = new HashSet<>(2);
                        if (gridAccounts.add(TeamUtil.getTeamUUID(grid.owner))) result.add(0, grid);
                    }
                }
            }
        }
        return result;
    }

    public static boolean usesExtendedVoltage(GTRecipeType recipeType) {
        return ExtendedTypes.TYPES.contains(recipeType);
    }

    private static class ExtendedTypes {
        private static final Set<GTRecipeType> TYPES = load();
        private static Set<GTRecipeType> load() {
            var types = new HashSet<>(List.of(GTRecipeTypes.WIREMILL_RECIPES, GTRecipeTypes.BENDER_RECIPES,
                    GTRecipeTypes.COMPRESSOR_RECIPES, GTRecipeTypes.CANNER_RECIPES, GTRecipeTypes.CHEMICAL_RECIPES,
                    GTRecipeTypes.PACKER_RECIPES));
            for (var plan : Hk3ResearchProcessPlans.all())
                if (plan.role().startsWith("GT") && plan.energyTier() > GTValues.MAX)
                    types.add(Hk3ResearchProcessTypes.of(plan));
            return Set.copyOf(types);
        }
    }

    public static int inputTier(WorkableElectricMultiblockMachine machine, int baseTier) {
        if (NativeAddGrid.find(machine) != null) return Math.max(baseTier, Hk3Tiers.CEV);
        long voltage = 0;
        for (IO io : INPUT_IOS) {
            var handlers = machine.getCapabilitiesProxy().get(io, EURecipeCapability.CAP);
            if (handlers == null) continue;
            for (var handler : handlers) {
                if (!(handler instanceof IEnergyContainer energy)) continue;
                voltage = Math.max(voltage, AddonGrid.inputVoltage(energy, ENHANCED_LOADED));
            }
        }
        for (int tier = Hk3Tiers.CEV; tier > Math.max(baseTier, GTValues.MAX); tier--)
            if (voltage >= GTValues.V[tier]) return tier;
        return baseTier;
    }

    // 内置无线端口可使用账户全部余额，退款仍回到付款时的账户。
    private static final class PlayerGrid implements Hk3PortPayment.Port {
        private final Hk3PlayerGridEnergyTrait energy;
        private final UUID owner;
        private Hk3GridEnergyRefund source;
        private PlayerGrid(Hk3PlayerGridEnergyTrait energy, UUID owner) { this.energy = energy; this.owner = owner; }
        @Override public BigInteger available() { return WirelessEnergyManager.getUserEU(owner).max(BigInteger.ZERO); }
        @Override public BigInteger power() { return available(); }
        @Override public BigInteger change(BigInteger delta) {
            source = Hk3GridEnergyRefund.capture(energy.getMachine().getLevel().getServer(), owner);
            return WirelessEnergyManager.addEUToGlobalEnergyMap(owner, delta, energy.getMachine()) ? delta : BigInteger.ZERO;
        }
        @Override public Hk3RefundJournal.Action refund(BigInteger applied) { return Hk3RefundActions.grid(source, applied); }
    }

    public static boolean hasNativeAddGrid(WorkableElectricMultiblockMachine machine) {
        return NativeAddGrid.find(machine) != null;
    }

    private static final class NativeAddGrid implements Hk3PortPayment.Port {
        private final MetaMachine source;
        private final UUID owner;
        private Hk3GridEnergyRefund refundSource;

        private NativeAddGrid(MetaMachine source, UUID owner) {
            this.source = source;
            this.owner = owner;
        }

        // 新版 Add 将无线处理器交给控制器，不放入 EU 配方能力表。
        private static final ClassValue<Method> HANDLER = new ClassValue<>() {
            @Override protected Method computeValue(Class<?> type) {
                try { return type.getMethod("getWirelessNetworkEnergyHandler"); }
                catch (NoSuchMethodException absent) { return null; }
            }
        };
        private static final ClassValue<Method> UUID_GETTER = new ClassValue<>() {
            @Override protected Method computeValue(Class<?> type) {
                try { return type.getMethod("getUuid"); }
                catch (NoSuchMethodException absent) { return null; }
            }
        };

        private static NativeAddGrid find(WorkableElectricMultiblockMachine machine) {
            var getter = HANDLER.get(machine.getClass());
            if (getter == null) return null;
            try {
                if (!(getter.invoke(machine) instanceof MachineTrait handler)) return null;
                MetaMachine source = handler.getMachine();
                UUID owner;
                if (ADD_GRID_INPUT.equals(source.getDefinition().getId()) && machine.getParts().contains(source))
                    owner = ((IBindable) source).getUUID();
                else if (source == machine) {
                    var uuidGetter = UUID_GETTER.get(source.getClass());
                    if (uuidGetter == null) return null;
                    owner = (UUID) uuidGetter.invoke(source);
                }
                else return null;
                return owner == null ? null : new NativeAddGrid(source, owner);
            } catch (ReflectiveOperationException incompatible) { return null; }
        }

        @Override public BigInteger available() { return WirelessEnergyManager.getUserEU(owner).max(BigInteger.ZERO); }
        @Override public BigInteger power() { return available(); }
        @Override public BigInteger change(BigInteger delta) {
            refundSource = Hk3GridEnergyRefund.capture(source.getLevel().getServer(), owner);
            return WirelessEnergyManager.addEUToGlobalEnergyMap(owner, delta, source) ? delta : BigInteger.ZERO;
        }
        @Override public Hk3RefundJournal.Action refund(BigInteger applied) {
            return Hk3RefundActions.grid(refundSource, applied);
        }
    }

    private static final class AddonGrid implements Hk3PortPayment.Port {
        private final IEnergyContainer energy;
        private final boolean enhanced;
        private final MinecraftServer server;
        private final UUID owner;
        private Hk3GridEnergyRefund source;

        private AddonGrid(IEnergyContainer energy, boolean enhanced, MinecraftServer server, UUID owner) {
            this.energy = energy;
            this.enhanced = enhanced;
            this.server = server;
            this.owner = owner;
        }

        private static boolean nativeTerminal(MachineTrait trait) {
            return ADD_GRID_INPUT.equals(trait.getMachine().getDefinition().getId());
        }

        private static long inputVoltage(IEnergyContainer energy, boolean enhanced) {
            if (enhanced && EnhancedGrid.unbounded(energy)) return EnhancedGrid.connected(energy) ? Long.MAX_VALUE : 0;
            if (energy instanceof MachineTrait trait && nativeTerminal(trait)
                    && ((IBindable) trait.getMachine()).getUUID() == null) return 0;
            return energy.getInputAmperage() > 0 ? energy.getInputVoltage() : 0;
        }

        private static AddonGrid from(IEnergyContainer energy, boolean enhanced) {
            if (!(energy instanceof MachineTrait trait) || !(trait.getMachine() instanceof IBindable terminal)) return null;
            UUID owner = terminal.getUUID();
            if (owner == null) return null;
            boolean bridge = enhanced && EnhancedGrid.unbounded(energy);
            if (bridge ? !EnhancedGrid.connected(energy) : !nativeTerminal(trait) || energy.getInputAmperage() <= 0) return null;
            return new AddonGrid(energy, bridge, trait.getMachine().getLevel().getServer(), owner);
        }

        @Override public BigInteger available() {
            return enhanced ? EnhancedGrid.available(energy) : WirelessEnergyManager.getUserEU(owner).max(BigInteger.ZERO);
        }
        @Override public BigInteger power() { return enhanced ? available() : BigInteger.valueOf(Long.MAX_VALUE); }
        @Override public BigInteger change(BigInteger delta) {
            source = Hk3GridEnergyRefund.capture(server, owner);
            return enhanced ? EnhancedGrid.change(energy, delta) : BigInteger.valueOf(energy.changeEnergy(delta.longValueExact()));
        }
        @Override public Hk3RefundJournal.Action refund(BigInteger applied) { return Hk3RefundActions.grid(source, applied); }
    }

    private static final class EnhancedGrid {
        private static boolean unbounded(IEnergyContainer energy) {
            return energy instanceof GridEnergyRecipeInput input && input.gridEnergyUnboundedPower();
        }
        private static boolean connected(IEnergyContainer energy) { return ((GridEnergyRecipeInput) energy).gridEnergyConnected(); }
        private static BigInteger available(IEnergyContainer energy) { return ((GridEnergyRecipeInput) energy).gridEnergyAvailable(); }
        private static BigInteger change(IEnergyContainer energy, BigInteger delta) {
            return ((GridEnergyRecipeInput) energy).gridEnergyTransfer(delta) ? delta : BigInteger.ZERO;
        }
    }

    private static boolean standard(IEnergyContainer energy) {
        try {
            return energy.getInputVoltage() > 0 && energy.getInputAmperage() > 0
                    && energy.getClass().getMethod("changeEnergy", long.class).getDeclaringClass() == NotifiableEnergyContainer.class
                    && energy.getClass().getMethod("getEnergyStored").getDeclaringClass() == NotifiableEnergyContainer.class;
        } catch (ReflectiveOperationException unsupported) { return false; }
    }
    public static Hk3PortPayment.Port restore(MinecraftServer server, CompoundTag address) {
        var target = new Hk3RefundTarget(server, address.copy());
        // 延迟取仓，区块尚未加载也保留整个原始退款栈。
        return new Hk3PortPayment.Port() {
            private Hk3PortPayment.Port resolve() {
                if (!(target.trait() instanceof NotifiableEnergyContainer energy) || !standard(energy))
                    throw new IllegalStateException("原能源仓不再支持安全退款");
                var buffer = new Buffer(energy);
                buffer.target = target;
                return buffer;
            }
            @Override public BigInteger available() { return resolve().available(); }
            @Override public BigInteger power() { return resolve().power(); }
            @Override public BigInteger change(BigInteger delta) { return resolve().change(delta); }
            @Override public CompoundTag refundTarget() { return address.copy(); }
        };
    }

    private static final class Buffer implements Hk3PortPayment.Port {
        private final NotifiableEnergyContainer energy;
        private Hk3RefundTarget target;
        private Buffer(NotifiableEnergyContainer energy) { this.energy = energy; }
        @Override public CompoundTag refundTarget() { return target == null ? null : target.address().copy(); }
        @Override public BigInteger available() { return BigInteger.valueOf(energy.getEnergyStored()).max(BigInteger.ZERO); }
        @Override public BigInteger power() {
            return BigInteger.valueOf(energy.getInputVoltage()).multiply(BigInteger.valueOf(energy.getInputAmperage()));
        }
        @Override public BigInteger change(BigInteger delta) {
            if (target == null) target = Hk3RefundTarget.capture(energy);
            if (target.trait() != energy) throw new IllegalStateException("能源仓已卸载或替换，保留退款");
            return changeObserved(energy, delta, () -> energy.getMachine().getHolder().getSelf().setChanged());
        }
    }

    static BigInteger changeObserved(IEnergyContainer energy, BigInteger delta, Runnable markDirty) {
        long before = energy.getEnergyStored();
        try {
            long reported;
            try { reported = energy.changeEnergy(delta.longValueExact()); }
            finally { markDirty.run(); }
            BigInteger actual = BigInteger.valueOf(energy.getEnergyStored()).subtract(BigInteger.valueOf(before));
            if (!actual.equals(BigInteger.valueOf(reported)))
                throw new Hk3PortPayment.ChangeFailure(actual, new IllegalStateException("能源仓回执与实际余额不一致"));
            return actual;
        } catch (RuntimeException failure) {
            BigInteger actual = BigInteger.valueOf(energy.getEnergyStored()).subtract(BigInteger.valueOf(before));
            throw new Hk3PortPayment.ChangeFailure(actual, failure);
        }
    }
}
