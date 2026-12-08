package com.sirin.hk3gtl.common.recipe;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.glodblock.github.extendedae.common.EPPItemAndBlock;
import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.data.recipe.builder.GTRecipeBuilder;
import com.lowdragmc.lowdraglib.side.fluid.FluidStack;
import com.sirin.hk3gtl.common.material.Hk3Materials;
import com.sirin.hk3gtl.common.registration.Hk3IndustrialContent;
import com.sirin.hk3gtl.common.registration.Hk3IndustrialFluids;
import com.sirin.hk3gtl.common.research.Hk3ResearchRequirementPolicy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.recipes.FinishedRecipe;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

public final class Hk3SingularityRecipes {
    public static final String RESEARCH = "RN-SIR";
    private static final ResourceLocation TYPE = new ResourceLocation("gtl_enhancedcore", "infinity_singularity");
    private static final ResourceLocation COMPRESSOR = new ResourceLocation("gtl_enhancedcore", "infinity_singularity_compressor");
    private static final ResourceLocation CELL = new ResourceLocation("expatternprovider", "infinity_cell");

    private Hk3SingularityRecipes() {}

    public static boolean available() {
        return BuiltInRegistries.RECIPE_TYPE.containsKey(TYPE) && BuiltInRegistries.ITEM.containsKey(CELL);
    }

    public static boolean isCompressor(MetaMachine machine) {
        return COMPRESSOR.equals(machine.getDefinition().getId());
    }

    public static void register(Consumer<FinishedRecipe> provider) {
        if (!available()) return;
        var type = (GTRecipeType) BuiltInRegistries.RECIPE_TYPE.get(TYPE);
        item(type, "circuit_encapsulation_part", 1_000_000, provider);
        item(type, "nano_joint_isolation_membrane", 1_000_000, provider);
        item(type, "ceramic_feedthrough_array", 100_000, provider);
        item(type, "soulium_data_substrate", 100_000, provider);
        item(type, "dielectric_edge_sealing_strip", 100_000, provider);
        fluid(type, Hk3Materials.LIQUID_HONKAI_ENERGY.getFluid(1_000_000_000), provider);
        fluid(type, Hk3IndustrialFluids.materials().get("circuit_growth_medium").getFluid(100_000_000), provider);
    }

    private static void item(GTRecipeType type, String id, int count, Consumer<FinishedRecipe> provider) {
        var item = Hk3IndustrialContent.items().get(id).get();
        recipe(type, AEItemKey.of(item)).inputItems(item, count).save(provider);
    }

    private static void fluid(GTRecipeType type, FluidStack stack, Consumer<FinishedRecipe> provider) {
        recipe(type, AEFluidKey.of(stack.getFluid(), stack.getTag())).inputFluids(stack).save(provider);
    }

    private static GTRecipeBuilder recipe(GTRecipeType type, AEKey material) {
        var cell = EPPItemAndBlock.INFINITY_CELL.getRecordCell(material);
        var research = new ListTag();
        research.add(StringTag.valueOf(RESEARCH));
        return type.recipeBuilder(new ResourceLocation("hk3gtl", "infinite_cell/" + material.getId().getPath()))
                .EUt(GTValues.V[11] * 2650).duration(24_000).outputItems(cell)
                .addData(Hk3ResearchRequirementPolicy.METADATA_KEY, research);
    }
}
