package com.sirin.hk3gtl.common.machine.hyperion;

import com.sirin.hk3gtl.common.multiblock.build.Hk3HyperionJumpTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Mod.EventBusSubscriber(modid="hk3gtl")
public final class Hk3HyperionJumpData extends SavedData {
    private static final Map<MinecraftServer,Hk3HyperionJumpData> ACTIVE=new ConcurrentHashMap<>();
    private final Map<UUID,CompoundTag> arrivals=new LinkedHashMap<>();
    private Hk3HyperionJumpTask task;
    private String status="";

    public static Hk3HyperionJumpData get(MinecraftServer server) {
        return ACTIVE.computeIfAbsent(server,s->com.sirin.hk3gtl.common.util.Hk3SavedDataGuard.get(s,
                "hk3gtl_hyperion_jump",Hk3HyperionJumpData::load,Hk3HyperionJumpData::new));
    }
    public String status() {return task==null?status:task.progress();}
    public static boolean locked(ServerLevel level,BlockPos pos) {
        var data=ACTIVE.get(level.getServer());
        return data!=null&&data.task!=null&&data.task.contains(level,pos);
    }
    public static boolean blocksWrite(ServerLevel level,BlockPos pos) {
        var data=ACTIVE.get(level.getServer());
        return data!=null&&data.task!=null&&!data.task.writing()&&data.task.contains(level,pos);
    }
    public static boolean moving(Hk3HyperionMachine ship) {
        var data=ACTIVE.get(ship.getLevel().getServer());
        return data!=null&&data.task!=null&&data.task.isSource(ship);
    }
    public void finish(String text) {task.close();task=null;status=text;setDirty();}
    public void arrival(UUID player,CompoundTag point) {arrivals.put(player,point);setDirty();}
    public void deliver(ServerPlayer player) {
        var point=arrivals.remove(player.getUUID());if(point==null)return;
        var dest=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,new ResourceLocation(point.getString("Dimension"))));
        player.teleportTo(dest,point.getDouble("X"),point.getDouble("Y"),point.getDouble("Z"),point.getFloat("Yaw"),point.getFloat("Pitch"));
        player.setNoGravity(point.getBoolean("NoGravity"));player.fallDistance=0;setDirty();
    }
    @Override public CompoundTag save(CompoundTag tag) {
        tag.putString("Status",status);if(task!=null)tag.put("Task",task.save());
        var rows=new ListTag();arrivals.forEach((id,point)->{var row=point.copy();row.putUUID("Player",id);rows.add(row);});tag.put("Arrivals",rows);return tag;
    }
    public static Hk3HyperionJumpData load(CompoundTag tag) {
        var data=new Hk3HyperionJumpData();data.status=tag.getString("Status");
        if(tag.contains("Task"))data.task=new Hk3HyperionJumpTask(data,tag.getCompound("Task"));
        for(var raw:tag.getList("Arrivals",10)) {var point=(CompoundTag)raw;data.arrivals.put(point.getUUID("Player"),point);}
        return data;
    }
    @SubscribeEvent public static void started(ServerStartedEvent event) {get(event.getServer());}
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        var data=ACTIVE.remove(event.getServer());if(data!=null&&data.task!=null)data.task.close();
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var data=get(event.getServer());if(data.task!=null)data.task.tick(event.getServer());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)get(player.server).deliver(player);
    }
    @SubscribeEvent public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if(event.getLevel() instanceof ServerLevel level&&locked(level,event.getPos()))event.setCanceled(true);
    }
    @SubscribeEvent public static void breakBlock(BlockEvent.BreakEvent event) {
        if(event.getLevel() instanceof ServerLevel level&&locked(level,event.getPos()))event.setCanceled(true);
    }
}
