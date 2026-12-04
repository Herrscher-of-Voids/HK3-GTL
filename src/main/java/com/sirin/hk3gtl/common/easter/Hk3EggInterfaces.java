package com.sirin.hk3gtl.common.easter;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.multiblock.part.MultiblockPartMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.sirin.hk3gtl.common.capability.Hk3MaterialTick;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Map;
import java.util.WeakHashMap;

public final class Hk3EggInterfaces {
    private static final String[] KEYS = {
            "context:interface:item_in",
            "context:interface:item_out",
            "context:interface:fluid_in",
            "context:interface:fluid_out",
            "context:interface:eu"
    };
    private static final Map<BlockEntity, Integer> DONE_BLOCKS = new WeakHashMap<>();
    private Hk3EggInterfaces() {}

    public static void clearCache() {
        DONE_BLOCKS.clear();
    }

    private static int index(String kind) {
        return switch (kind) {
            case "item_in" -> 0;
            case "item_out" -> 1;
            case "fluid_in" -> 2;
            case "fluid_out" -> 3;
            case "eu" -> 4;
            default -> -1;
        };
    }

    public static boolean watches(MetaMachine machine,String kind){
        if(!(machine instanceof MultiblockPartMachine)||!(machine.getLevel() instanceof ServerLevel level))return false;
        int idx = index(kind);
        var block=(BlockEntity)machine.getHolder();
        if (idx >= 0) {
            Integer done = DONE_BLOCKS.get(block);
            if (done != null && (done & (1 << idx)) != 0) return false;
        }
        var tag = block.getPersistentData();
        if (!tag.hasUUID(Hk3EggProduction.OWNER)) return false;
        String key = idx >= 0 ? KEYS[idx] : "context:interface:" + kind;
        if (Hk3EggProductionData.get(level.getServer()).count(tag.getUUID(Hk3EggProduction.OWNER), key) == 0) return true;
        if (idx >= 0) DONE_BLOCKS.merge(block, 1 << idx, (a, b) -> a | b);
        return false;
    }

    public static void transferred(MetaMachine machine,GTRecipe recipe,String kind){
        Hk3MaterialTick.committed(recipe,()->transferred(machine,kind));
    }

    public static void transferred(MetaMachine machine,String kind){
        if(!(machine instanceof MultiblockPartMachine)||!(machine.getLevel() instanceof ServerLevel level))return;
        int idx = index(kind);
        var block=(BlockEntity)machine.getHolder();
        if (idx >= 0) {
            Integer done = DONE_BLOCKS.get(block);
            if (done != null && (done & (1 << idx)) != 0) return;
        }
        var tag = block.getPersistentData();
        if(!tag.hasUUID(Hk3EggProduction.OWNER))return;
        var owner=tag.getUUID(Hk3EggProduction.OWNER);
        var data=Hk3EggProductionData.get(level.getServer());
        String key = idx >= 0 ? KEYS[idx] : "context:interface:" + kind;
        if(data.count(owner,key)>0){
            if (idx >= 0) DONE_BLOCKS.merge(block, 1 << idx, (a, b) -> a | b);
            return;
        }
        data.produced(owner,key,1);
        if (idx >= 0) DONE_BLOCKS.merge(block, 1 << idx, (a, b) -> a | b);
        for (String k : KEYS) if (data.count(owner, k) == 0) return;
        data.produced(owner,"receipt:48",1);
    }
}
