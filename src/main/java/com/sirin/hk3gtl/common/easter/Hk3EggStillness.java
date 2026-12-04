package com.sirin.hk3gtl.common.easter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.pattern.MultiblockWorldSavedData;
import com.sirin.hk3gtl.common.machine.research.Hk3LateIndustrialMachine;
import com.sirin.hk3gtl.common.narrative.Hk3NarrativeLog;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
@Mod.EventBusSubscriber(modid="hk3gtl")
public final class Hk3EggStillness {
    private static final class State {
        double stillX, stillY, stillZ;
        long stillLast = Long.MIN_VALUE;
        int stillTicks;
        BlockPos verifyDevice;
        ResourceKey<Level> verifyDim;
        double verifyX, verifyY, verifyZ;
        long verifyLast = Long.MIN_VALUE;
        int verifyTicks;
        long lastScanTick = Long.MIN_VALUE;
        long lastScanPos = Long.MIN_VALUE;
    }
    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        boolean needStill = !Hk3NarrativeLog.isUnlocked(p, "E-EG-021");
        boolean needVerify = !Hk3NarrativeLog.isUnlocked(p, "E-EG-081");
        if (!needStill && !needVerify) { STATES.remove(p.getUUID()); return; }
        var st = STATES.computeIfAbsent(p.getUUID(), k -> new State());
        long now = p.server.overworld().getGameTime();
        if (needStill) {
            boolean allowed = p.level().dimension() == com.sirin.hk3gtl.common.dimension.Hk3Dimensions.IMAGINARY
                    && p.onGround() && !p.isPassenger();
            double dx = p.getX() - st.stillX, dy = p.getY() - st.stillY, dz = p.getZ() - st.stillZ;
            if (!allowed || st.stillLast != now - 1 || dx * dx + dy * dy + dz * dz >= 1.0) {
                st.stillX = p.getX(); st.stillY = p.getY(); st.stillZ = p.getZ(); st.stillTicks = 0;
            } else {
                int ticks = Math.min(600, st.stillTicks + 1);
                st.stillTicks = ticks;
                if (ticks == 600) Hk3EggVanilla.caseEvent(p, 21);
            }
            st.stillLast = now;
        }
        if (needVerify) verification(p, st, now);
    }

    private static void verification(ServerPlayer p, State st, long now){
        var dim = p.level().dimension();
        BlockPos device = null;
        if (st.verifyDevice != null && st.verifyDim == dim && matchesDevice(p, st.verifyDevice)) {
            device = st.verifyDevice;
        } else {
            long packedPos = p.blockPosition().asLong();
            if (st.lastScanTick == Long.MIN_VALUE || now - st.lastScanTick >= 20 || packedPos != st.lastScanPos) {
                st.lastScanTick = now;
                st.lastScanPos = packedPos;
                device = verificationDevice(p);
            }
        }
        double dx = p.getX() - st.verifyX, dy = p.getY() - st.verifyY, dz = p.getZ() - st.verifyZ;
        if(device==null||st.verifyDim!=dim||!device.equals(st.verifyDevice)||st.verifyLast!=now-1
                ||dx*dx+dy*dy+dz*dz>=1.0){
            st.verifyDevice=device;st.verifyDim=dim;st.verifyX=p.getX();
            st.verifyY=p.getY();st.verifyZ=p.getZ();st.verifyTicks=0;
        }else{
            int ticks=Math.min(1200,st.verifyTicks+1);st.verifyTicks=ticks;
            if(ticks==1200)Hk3EggVanilla.caseEvent(p,81);
        }
        st.verifyLast=now;
    }

    private static boolean matchesDevice(ServerPlayer p, BlockPos controllerPos) {
        var level = p.serverLevel();
        if (!level.hasChunkAt(controllerPos)) return false;
        if (!(MetaMachine.getMachine(level, controllerPos) instanceof Hk3LateIndustrialMachine machine)
                || !machine.researchRole().equals("I43") || !machine.isFormed()
                || machine.getMultiblockState().hasError()) return false;
        double dx = p.getX() - (controllerPos.getX() + 0.5);
        double dy = p.getY() - (controllerPos.getY() + 0.5);
        double dz = p.getZ() - (controllerPos.getZ() + 0.5);
        var front = machine.getFrontFacing();
        return dx * dx + dy * dy + dz * dz <= 64.0 && dx * front.getStepX() + dz * front.getStepZ() > 0;
    }

    private static BlockPos verificationDevice(ServerPlayer p){
        var level=p.serverLevel();var pos=p.blockPosition();var saved=MultiblockWorldSavedData.getOrCreate(level);
        for(int x=(pos.getX()-8)>>4;x<=(pos.getX()+8)>>4;x++)
            for(int z=(pos.getZ()-8)>>4;z<=(pos.getZ()+8)>>4;z++){
                if(!level.hasChunk(x,z))continue;
                for(var state:saved.getControllerInChunk(new ChunkPos(x,z))){
                    if(state.hasError()||!level.hasChunkAt(state.controllerPos))continue;
                    if(matchesDevice(p,state.controllerPos))return state.controllerPos;
                }
            }
        return null;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){STATES.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){STATES.clear();}
}
