package com.sirin.hk3gtl.common.multiblock.build;

import com.sirin.hk3gtl.common.multiblock.pattern.Hk3StructureBlocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class Hk3BuildState {
    private Hk3BuildState() {}
    public static boolean matches(Hk3BuildPlan plan, int index, BlockState actual, BlockState expected) {
        return matches(actual, expected) || plan.matchesAdditionalSurface(index, actual, expected);
    }
    public static boolean matches(BlockState actual, BlockState expected) {
        if (Hk3StructureBlocks.matches(actual, expected)) return true;
        return actual.getBlock() == expected.getBlock() && actual.getBlock() instanceof DaylightDetectorBlock
                && actual.setValue(DaylightDetectorBlock.POWER, expected.getValue(DaylightDetectorBlock.POWER)) == expected;
    }
}
