package com.sirin.hk3gtl.common.easter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.phys.*;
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
public final class Hk3EggObservation {
    private static final class ObsState {
        long lastTick = Long.MIN_VALUE;
        long moonRiseStart = Long.MIN_VALUE;
        boolean moonWatched;
        int skyEyeTicks, redGlassTicks, dawnGlassTicks;
    }
    private static final Map<UUID, ObsState> STATES = new ConcurrentHashMap<>();
    private Hk3EggObservation(){}
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        var st=STATES.computeIfAbsent(p.getUUID(),k->new ObsState());
        long now=p.server.overworld().getGameTime();
        if(st.lastTick!=now-1){st.skyEyeTicks=0;st.redGlassTicks=0;st.dawnGlassTicks=0;st.moonRiseStart=Long.MIN_VALUE;st.moonWatched=false;}
        st.lastTick=now;
        boolean night=p.level().isNight();
        if(night&&(!Hk3NarrativeLog.isUnlocked(p,"E-EG-425")||!Hk3NarrativeLog.isUnlocked(p,"E-EG-452"))){
            double angle=p.level().getTimeOfDay(0)*Math.PI*2;double mx=Math.sin(angle),my=-Math.cos(angle);
            boolean aiming=p.level().dimension()==Level.OVERWORLD&&!p.level().isRaining()&&my>0&&p.getLookAngle().dot(new Vec3(mx,my,0))>.985;
            boolean glass=false,visible=aiming;
            if(aiming){var origin=p.getEyePosition();var pos=new BlockPos.MutableBlockPos();for(int i=1;i<=192;i++){double d=i*.5;pos.set(net.minecraft.util.Mth.floor(origin.x+mx*d),net.minecraft.util.Mth.floor(origin.y+my*d),net.minecraft.util.Mth.floor(origin.z));if(pos.getY()>=p.level().getMaxBuildHeight())break;if(!p.level().hasChunkAt(pos)){visible=false;break;}var block=p.level().getBlockState(pos);if(block.is(Blocks.RED_STAINED_GLASS)){glass=true;continue;}if(!block.getCollisionShape(p.level(),pos).isEmpty()){visible=false;break;}}}
            if(visible&&glass)Hk3EggVanilla.caseEvent(p,425);
            long moonDay=Math.floorMod(p.level().getDayTime(),24000);
            if(visible){if(st.moonRiseStart==Long.MIN_VALUE&&moonDay>=12000&&moonDay<=14000)st.moonRiseStart=now;if(st.moonRiseStart!=Long.MIN_VALUE&&now-st.moonRiseStart>=200)st.moonWatched=true;}else st.moonRiseStart=Long.MIN_VALUE;
            if(st.moonWatched&&now%20==0&&Hk3EggRooms.room(p)!=null){Hk3EggVanilla.caseEvent(p,452);st.moonWatched=false;}
        }else{st.moonRiseStart=Long.MIN_VALUE;st.moonWatched=false;}
        if(!Hk3NarrativeLog.isUnlocked(p,"E-EG-424")){
            boolean holdingEye=night&&p.getXRot()<-45&&(p.getMainHandItem().is(Items.ENDER_EYE)||p.getOffhandItem().is(Items.ENDER_EYE))&&p.level().canSeeSky(p.blockPosition().above());
            st.skyEyeTicks=holdingEye?Math.min(60,st.skyEyeTicks+1):0;if(st.skyEyeTicks==60)Hk3EggVanilla.caseEvent(p,424);
        }
        boolean spy=p.isUsingItem()&&p.getUseItem().is(Items.SPYGLASS);
        var hit=spy?sight(p,64):null;
        if(!Hk3NarrativeLog.isUnlocked(p,"E-EG-394")){
            boolean red=hit!=null&&p.level().getBlockState(hit.getBlockPos()).is(Blocks.RED_STAINED_GLASS);
            st.redGlassTicks=red?Math.min(60,st.redGlassTicks+1):0;if(st.redGlassTicks==60)Hk3EggVanilla.caseEvent(p,394);
        }
        if(!Hk3NarrativeLog.isUnlocked(p,"E-EG-401")) {
            boolean valid=Hk3EggScpFacts.dawn(p.level().dimension()==Level.OVERWORLD,p.level().getDayTime(),p.getLookAngle().y)&&Hk3EggDawnSight.visible(p);
            int ticks=Hk3EggScpFacts.nextObservation(st.dawnGlassTicks,true,valid);
            st.dawnGlassTicks=ticks;if(ticks==100)Hk3EggVanilla.caseEvent(p,401);
        }
        if(spy&&hit!=null){
            if(hit.getLocation().distanceToSqr(p.getEyePosition())>=256&&p.level().getBiome(p.blockPosition()).is(BiomeTags.IS_MOUNTAIN))Hk3EggRuntime.state(p).putBoolean("mountainSpied",true);
            if(p.level().getBlockState(hit.getBlockPos()).is(BlockTags.LEAVES)&&p.level().getBiome(p.blockPosition()).is(BiomeTags.IS_JUNGLE))Hk3EggVanilla.caseEvent(p,429);
        }
        if(now%20==0&&p.level().isDay()&&!Hk3NarrativeLog.isUnlocked(p,"E-EG-421"))
            for(var slime:p.level().getEntitiesOfClass(Slime.class,p.getBoundingBox().inflate(32),a->a.isAlive()&&a.getType()==net.minecraft.world.entity.EntityType.SLIME)){
                var to=slime.getEyePosition().subtract(p.getEyePosition());if(to.lengthSqr()>0&&p.getLookAngle().dot(to.normalize())>.8&&p.hasLineOfSight(slime)){Hk3EggVanilla.caseEvent(p,421);break;}
            }
    }
    private static BlockHitResult sight(ServerPlayer p,int distance){
        var from=p.getEyePosition();var to=from.add(p.getLookAngle().scale(distance));
        for(int n=0;n<=distance;n+=4)if(!p.level().hasChunkAt(BlockPos.containing(from.add(p.getLookAngle().scale(n)))))return null;
        var hit=p.level().clip(new ClipContext(from,to,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));return hit.getType()==HitResult.Type.BLOCK?hit:null;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){STATES.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){STATES.clear();}
}
