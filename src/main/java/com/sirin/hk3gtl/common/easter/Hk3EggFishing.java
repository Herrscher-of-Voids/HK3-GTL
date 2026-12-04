package com.sirin.hk3gtl.common.easter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.Items;
import net.minecraft.tags.BiomeTags;
import net.minecraftforge.event.entity.player.ItemFishedEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
@Mod.EventBusSubscriber(modid="hk3gtl")
public final class Hk3EggFishing {
    private static final ThreadLocal<Map<FishingHook,ItemFishedEvent>> ACTIVE=new ThreadLocal<>();
    private static volatile int ACTIVE_DEPTH;
    private Hk3EggFishing(){}
    public static void begin(FishingHook hook){
        var map=ACTIVE.get();if(map==null){map=new HashMap<>(2);ACTIVE.set(map);}
        map.put(hook,null);ACTIVE_DEPTH++;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)public static void caught(ItemFishedEvent e){
        if(ACTIVE_DEPTH==0)return;
        var map=ACTIVE.get();if(map!=null&&map.containsKey(e.getHookEntity()))map.put(e.getHookEntity(),e);
    }
    public static void end(FishingHook hook){
        var map=ACTIVE.get();if(map==null)return;
        var event=map.remove(hook);ACTIVE_DEPTH--;if(map.isEmpty())ACTIVE.remove();
        if(event==null||event.isCanceled()||event.getDrops().stream().allMatch(s->s.isEmpty())||!(hook.getPlayerOwner() instanceof ServerPlayer p))return;
        if(Hk3EggVanilla.increment(p,"fishingSuccesses",13)>=13)Hk3EggVanilla.caseEvent(p,293);
        Hk3EggRuntime.state(p).putBoolean("fishedAndReeled",true);
        if(p.isInWater()&&p.getY()<p.level().getSeaLevel()-30)Hk3EggVanilla.caseEvent(p,428);
        if(p.level().getBiome(hook.blockPosition()).is(BiomeTags.IS_OCEAN)&&event.getDrops().stream().anyMatch(s->s.is(Items.COD)||s.is(Items.SALMON)||s.is(Items.PUFFERFISH)||s.is(Items.TROPICAL_FISH)))Hk3EggVanilla.caseEvent(p,434);
    }
}
