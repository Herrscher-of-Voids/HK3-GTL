package com.sirin.hk3gtl.common.multiblock.pattern;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NyliumBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

public final class Hk3StructureBlocks {
    private static final Set<Block> FULL_COPPER_VARIANTS = Set.of(
            Blocks.COPPER_BLOCK, Blocks.EXPOSED_COPPER, Blocks.WEATHERED_COPPER, Blocks.OXIDIZED_COPPER,
            Blocks.WAXED_COPPER_BLOCK, Blocks.WAXED_EXPOSED_COPPER, Blocks.WAXED_WEATHERED_COPPER, Blocks.WAXED_OXIDIZED_COPPER);

    private Hk3StructureBlocks() {}

    public static boolean matches(BlockState actual, BlockState expected) {
        return actual == expected || expected.is(Blocks.COPPER_BLOCK) && isFullCopper(actual)
                || expected.is(Blocks.GRASS_BLOCK) && actual.is(Blocks.DIRT)
                || expected.getBlock() instanceof NyliumBlock && actual.is(Blocks.NETHERRACK);
    }

    public static boolean isGrassSoil(BlockState state) {
        return state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK);
    }

    public static boolean isFullCopper(BlockState state) {
        return FULL_COPPER_VARIANTS.contains(state.getBlock());
    }

    public static Block require(String name) {
        ResourceLocation id = new ResourceLocation(name);
        if (!BuiltInRegistries.BLOCK.containsKey(id)) {
            throw new IllegalStateException("Missing approved structure material: " + id);
        }
        return BuiltInRegistries.BLOCK.get(id);
    }
}
