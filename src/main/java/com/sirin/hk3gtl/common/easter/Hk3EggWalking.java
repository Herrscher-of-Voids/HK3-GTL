package com.sirin.hk3gtl.common.easter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.tags.BlockTags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.sirin.hk3gtl.common.narrative.Hk3NarrativeLog;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
@Mod.EventBusSubscriber(modid="hk3gtl")
public final class Hk3EggWalking {
    private static final class WalkState {
        double x, y, z, snowWalk, rainLeafWalk, desertWalk;
        long tick = Long.MIN_VALUE, desertDay = Long.MIN_VALUE;
        ResourceKey<Level> dim;
    }
    private static final Map<UUID, WalkState> STATES = new ConcurrentHashMap<>();
    private Hk3EggWalking(){}
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        boolean needSnow=!Hk3NarrativeLog.isUnlocked(p,"E-EG-308");
        boolean needRain=!Hk3NarrativeLog.isUnlocked(p,"E-EG-426");
        boolean needDesert=!Hk3NarrativeLog.isUnlocked(p,"E-EG-430");
        if(!needSnow&&!needRain&&!needDesert){STATES.remove(p.getUUID());return;}
        var st=STATES.computeIfAbsent(p.getUUID(),k->new WalkState());
        long now=p.server.overworld().getGameTime();var dim=p.level().dimension();
        double dx=p.getX()-st.x,dy=p.getY()-st.y,dz=p.getZ()-st.z;
        boolean continuous=st.tick==now-1&&st.dim==dim&&(dx*dx+dy*dy+dz*dz)<2.25;
        boolean ground=p.onGround()&&!p.getAbilities().flying&&!p.isPassenger()&&!p.isSwimming()&&!p.isFallFlying();
        double step=continuous&&ground?Math.sqrt(dx*dx+dz*dz):0;
        var pos=p.blockPosition();
        if(needSnow){
            boolean snow=continuous&&ground&&(p.level().getBlockState(pos).is(Blocks.SNOW)||p.level().getBlockState(pos.below()).is(Blocks.SNOW_BLOCK)||p.level().getBlockState(pos.below()).is(Blocks.POWDER_SNOW));
            double snowWalk=snow?st.snowWalk+step:0;st.snowWalk=Math.min(28,snowWalk);if(snowWalk>=28)Hk3EggVanilla.caseEvent(p,308);
        }
        if(needRain){
            if(!continuous||!ground||!p.level().isRaining())st.rainLeafWalk=0;
            else{
                boolean leaves=p.getMainHandItem().getItem() instanceof BlockItem item&&item.getBlock().defaultBlockState().is(BlockTags.LEAVES);
                if(leaves&&p.level().isRainingAt(pos))st.rainLeafWalk=Math.min(10,st.rainLeafWalk+step);
                else if(st.rainLeafWalk>=10&&!p.level().canSeeSky(pos.above())){Hk3EggVanilla.caseEvent(p,426);st.rainLeafWalk=0;}
                else if(!leaves)st.rainLeafWalk=0;
            }
        }
        if(needDesert){
            long day=Math.floorDiv(p.level().getDayTime(),24000);boolean daylight=p.level().isDay();
            if(!continuous||!ground||!daylight||st.desertDay!=day)st.desertWalk=0;
            if(daylight&&ground&&(step>0||st.desertWalk>0)){
                var biome=p.level().getBiome(pos);
                if(biome.is(Biomes.DESERT)){st.desertDay=day;st.desertWalk+=step;}
                else if(continuous&&st.desertWalk>0&&biome.unwrapKey().isPresent()){Hk3EggVanilla.caseEvent(p,430);st.desertWalk=0;}
            }
        }
        st.x=p.getX();st.y=p.getY();st.z=p.getZ();st.tick=now;st.dim=dim;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){STATES.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){STATES.clear();}
}
