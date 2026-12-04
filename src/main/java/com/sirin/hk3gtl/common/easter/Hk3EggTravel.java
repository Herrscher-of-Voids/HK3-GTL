package com.sirin.hk3gtl.common.easter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.tags.*;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.sirin.hk3gtl.common.narrative.Hk3NarrativeLog;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
@Mod.EventBusSubscriber(modid="hk3gtl")
public final class Hk3EggTravel {
    private static final class TravelState {
        double x, y, z, stairsDrop, ladderStart, forestWalk;
        long tick = Long.MIN_VALUE;
        ResourceKey<Level> dim;
        int ladderX, ladderZ;
        boolean hasLadder, ladderFar, caveJourney;
    }
    private static final Map<UUID, TravelState> STATES = new ConcurrentHashMap<>();
    private Hk3EggTravel(){}
    public static boolean home(ServerPlayer p,int radius){var at=p.getRespawnPosition();return at!=null&&p.getRespawnDimension().equals(p.level().dimension())&&p.position().distanceToSqr(Vec3.atCenterOf(at))<=radius*radius;}
    public static boolean platform(ServerPlayer p,BlockPos at,boolean own){
        if(at.getY()<p.level().getSeaLevel()+80)return false;var memory=Hk3EggBuildMemory.get(p.serverLevel());
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var pos=at.offset(x,0,z);if(!p.level().hasChunkAt(pos)||!p.level().getBlockState(pos).isFaceSturdy(p.level(),pos,Direction.UP)||(!p.level().getBlockState(pos.above()).getCollisionShape(p.level(),pos.above()).isEmpty()&&!(own&&x==0&&z==0&&p.level().getBlockState(pos.above()).is(Blocks.CHEST)))||(own&&!memory.owns(p,pos)))return false;
        }return true;
    }
    public static void placed(ServerPlayer p,BlockPos pos,net.minecraft.world.level.block.state.BlockState block){
        if(block.is(Blocks.CHEST)&&platform(p,pos.below(),true))Hk3EggVanilla.caseEvent(p,427);
    }
    public static void note(ServerPlayer p,String body){if(Hk3EggRuntime.state(p).getBoolean("returnedCave")&&body.contains("Terraria"))Hk3EggVanilla.caseEvent(p,459);}
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        boolean needStairs=!Hk3NarrativeLog.isUnlocked(p,"E-EG-393");
        boolean needLadder=!Hk3NarrativeLog.isUnlocked(p,"E-EG-438");
        boolean needCave=!Hk3NarrativeLog.isUnlocked(p,"E-EG-309")||!Hk3NarrativeLog.isUnlocked(p,"E-EG-459");
        boolean needForest=!Hk3NarrativeLog.isUnlocked(p,"E-EG-415");
        boolean needSword=!Hk3NarrativeLog.isUnlocked(p,"E-EG-458");
        if(!needStairs&&!needLadder&&!needCave&&!needForest&&!needSword){STATES.remove(p.getUUID());return;}
        var st=STATES.computeIfAbsent(p.getUUID(),k->new TravelState());
        long now=p.server.overworld().getGameTime();var dim=p.level().dimension();
        double dx=p.getX()-st.x,dy=p.getY()-st.y,dz=p.getZ()-st.z;
        boolean continuous=st.tick==now-1&&st.dim==dim&&(dx*dx+dy*dy+dz*dz)<2.25;
        boolean ground=p.onGround()&&!p.getAbilities().flying&&!p.isPassenger()&&!p.isFallFlying();
        double step=continuous&&ground?Math.sqrt(dx*dx+dz*dz):0;
        if(!continuous){st.forestWalk=0;st.caveJourney=false;st.stairsDrop=0;st.hasLadder=false;}
        var feet=p.blockPosition();
        if(needStairs){
            boolean stair=continuous&&ground&&dy<=.01&&(p.level().getBlockState(feet).getBlock() instanceof StairBlock||p.level().getBlockState(feet.below()).getBlock() instanceof StairBlock);
            double down=stair?st.stairsDrop+Math.max(0,-dy):0;st.stairsDrop=Math.min(30,down);if(down>=30)Hk3EggVanilla.caseEvent(p,393);
        }
        if(needLadder){
            boolean ladder=continuous&&p.onClimbable()&&!p.getAbilities().flying&&!p.isPassenger()&&p.level().getBlockState(feet).is(Blocks.LADDER);
            if(ladder){
                if(!st.hasLadder){st.hasLadder=true;st.ladderStart=p.getY();st.ladderX=feet.getX();st.ladderZ=feet.getZ();st.ladderFar=false;}
                if(st.ladderX!=feet.getX()||st.ladderZ!=feet.getZ())st.hasLadder=false;
                else{double origin=st.ladderStart,distance=Math.abs(p.getY()-origin);
                    if(distance>=19&&!st.ladderFar){boolean valid=true;var m=new BlockPos.MutableBlockPos(feet.getX(),0,feet.getZ());for(int y=(int)Math.floor(Math.min(origin,p.getY()));y<=(int)Math.floor(Math.max(origin,p.getY()));y++)if(!p.level().getBlockState(m.setY(y)).is(Blocks.LADDER)){valid=false;break;}if(valid)st.ladderFar=true;}
                    if(st.ladderFar&&distance<1){Hk3EggVanilla.caseEvent(p,438);st.hasLadder=false;}
                }
            }else if(st.hasLadder&&Math.abs(p.getY()-st.ladderStart)<1&&st.ladderFar&&continuous){Hk3EggVanilla.caseEvent(p,438);st.hasLadder=false;}
            else st.hasLadder=false;
        }
        if(dim==Level.OVERWORLD&&continuous){
            if(needCave&&ground){
                int sea=p.level().getSeaLevel();
                if(feet.getY()<sea-8&&!p.level().canSeeSky(feet))st.caveJourney=true;
                if(st.caveJourney&&feet.getY()>=sea-4&&p.level().canSeeSky(feet)){
                    Hk3EggRuntime.state(p).putBoolean("returnedCave",true);st.caveJourney=false;
                    if(Hk3EggVanilla.count(p,"minecraft:torch")==29)Hk3EggVanilla.caseEvent(p,309);
                }
            }
            if(needForest){
                if(p.level().isDay())st.forestWalk=0;
                else if(ground){
                    if(step>0&&st.forestWalk<50&&p.level().getBiome(feet).is(BiomeTags.IS_FOREST))st.forestWalk=Math.min(50,st.forestWalk+step);
                    if(st.forestWalk>=50&&home(p,4)&&p.isAlive()){Hk3EggVanilla.caseEvent(p,415);st.forestWalk=0;}
                }
            }
        }
        if(needSword&&now%20==0&&ground&&p.getMainHandItem().getItem() instanceof SwordItem&&p.getXRot()<-45&&p.level().canSeeSky(feet.above())&&platform(p,feet.below(),false))Hk3EggVanilla.caseEvent(p,458);
        st.x=p.getX();st.y=p.getY();st.z=p.getZ();st.tick=now;st.dim=dim;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){if(e.getEntity() instanceof ServerPlayer p)reset(p);}
    @SubscribeEvent public static void death(LivingDeathEvent e){if(e.getEntity() instanceof ServerPlayer p)reset(p);}
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){STATES.clear();}
    private static void reset(ServerPlayer p){STATES.remove(p.getUUID());var s=Hk3EggRuntime.state(p);for(String k:new String[]{"travelTick","forestWalk","caveJourney","stairsDrop","ladderStart"})s.remove(k);}
}
