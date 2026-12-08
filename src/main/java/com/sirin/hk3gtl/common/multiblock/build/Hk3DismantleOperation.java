package com.sirin.hk3gtl.common.multiblock.build;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.block.ActiveBlock;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.machine.multiblock.MultiblockControllerMachine;
import com.gregtechceu.gtceu.api.pattern.MultiblockState;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3InterfacePredicates;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3StructureBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.ForgeHooks;
import org.gtlcore.gtlcore.common.item.UltimateTerminalBehavior.AutoBuildSetting;

/** 单格拆除事务；掉落按真实方块和实体计算，不使用蓝图物品或包围盒空气。 */
final class Hk3DismantleOperation {
    private final AutoBuildSetting setting;
    private final MultiblockControllerMachine controller;
    private final MultiblockState probe;
    private final ItemStack terminal, tool;
    private boolean removed;

    Hk3DismantleOperation(ServerPlayer player, MultiblockControllerMachine controller, AutoBuildSetting setting) {
        this.setting = setting;
        this.controller = controller;
        probe = new MultiblockState(player.serverLevel(),controller.getPos());
        terminal = player.getMainHandItem();
        tool = terminal.copy();
    }

    boolean matches(Hk3BuildPlan plan, int index, BlockPos pos, BlockState actual,
                    BlockState expected) {
        if (pos.equals(controller.getPos()) || actual.isAir()
                || setting.shouldPreserveDuringDismantle(actual.getBlock())) return false;
        if (actual.hasBlockEntity()) {
            var machine = MetaMachine.getMachine(probe.world,pos);
            if (machine instanceof IMultiController) return false;
            if (machine instanceof IMultiPart part) {
                if (!plan.isMachinePartSlot(plan.x(index),plan.y(index),plan.z(index))
                        || !Hk3InterfacePredicates.isInterface(actual)
                        || setting.isNoHatchMode()
                        || part.getControllers().stream().anyMatch(other -> other != controller)) return false;
            }
        }
        if (Hk3StructureBlocks.matches(actual, expected) || plan.matchesAdditionalSurface(index, actual, expected)
                || expected.getBlock() instanceof ActiveBlock active
                && actual == active.changeActive(expected,!active.isActive(expected))) return true;
        return plan.isMachinePartSlot(plan.x(index),plan.y(index),plan.z(index))
                && Hk3InterfacePredicates.isInterface(actual);
    }

    boolean permitted(ServerPlayer player, BlockPos pos) {
        return permitted(player, pos, player.serverLevel().getBlockState(pos));
    }

    boolean permitted(ServerPlayer player, BlockPos pos, BlockState actual) {
        return !player.isSpectator() && player.getAbilities().mayBuild
                && player.serverLevel().mayInteract(player,pos)
                && player.serverLevel().getWorldBorder().isWithinBounds(pos)
                && player.mayUseItemAt(pos,Direction.UP,player.getMainHandItem())
                && actual.getDestroySpeed(player.serverLevel(),pos) >= 0
                && ForgeHooks.onBlockBreakEvent(player.serverLevel(),player.gameMode.getGameModeForPlayer(),player,pos) != -1;
    }

    boolean remove(ServerPlayer player, BlockPos pos, BlockState actual, LevelChunk chunk, Hk3BuildMaterials materials,
                   java.util.function.BooleanSupplier active) {
        var level = player.serverLevel();
        // 增强版终端在创造和生存均回收真实掉落，包含仓室自己的物品NBT；不凭蓝图生成物品。
        boolean hasBe = actual.hasBlockEntity();
        var entity = hasBe ? (chunk != null ? chunk.getBlockEntity(pos) : level.getBlockEntity(pos)) : null;
        var drops = Block.getDrops(actual,level,pos,entity,player,tool);
        BlockState current = chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos);
        if (!active.getAsBoolean() || current != actual || (hasBe && level.getBlockEntity(pos) != entity)) return false;
        RuntimeException mutationFailure = null;
        int flags = hasBe ? Block.UPDATE_ALL : (Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        try { level.setBlock(pos,Blocks.AIR.defaultBlockState(),flags); }
        catch (RuntimeException failure) { mutationFailure = failure; }
        // 移除回调可在方块已经消失后抛错；已确认的掉落仍须结算，原块仍在则不能发放。
        if (!(chunk != null ? chunk.getBlockState(pos) : level.getBlockState(pos)).isAir()) {
            if (mutationFailure != null) throw mutationFailure;
            return false;
        }
        if (!removed) {
            removed = true;
            if (terminal.hasTag()) terminal.getTag().putBoolean("DismantleMode",false);
        }
        try { materials.deliver(drops); }
        catch (RuntimeException deliveryFailure) {
            if (mutationFailure != null) deliveryFailure.addSuppressed(mutationFailure);
            throw deliveryFailure;
        }
        if (mutationFailure != null) throw mutationFailure;
        return true;
    }
}
