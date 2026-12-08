package com.sirin.hk3gtl.common.multiblock.loading;

import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.pattern.MultiblockState;
import com.gregtechceu.gtceu.api.pattern.Predicates;
import com.gregtechceu.gtceu.api.pattern.TraceabilityPredicate;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.lowdragmc.lowdraglib.utils.BlockInfo;
import com.sirin.hk3gtl.common.farview.Hk3FarViewData;
import com.sirin.hk3gtl.common.multiblock.build.Hk3BuildPlans;
import com.sirin.hk3gtl.common.multiblock.build.Hk3UniversalTerminalBuilder;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3InterfacePredicates;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3LargeArchitectureShapes;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3NativeWonderPattern;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3StructureBlocks;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3WonderPatternSource;
import com.sirin.hk3gtl.common.multiblock.pattern.Hk3W14SurfaceStates;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.NyliumBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.gtlcore.gtlcore.api.pattern.FixedPatternLayout;
import org.gtlcore.gtlcore.api.pattern.PatternMatchLayout;

import java.util.Arrays;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class Hk3NativeWonderCheck implements AutoCloseable {
    public static final String POSITIONS="hk3gtlNativeWonderPositions";
    public static final String CHUNKS="hk3gtlNativeWonderChunks";
    private static final String NYLIUM_CELLS = "hk3gtlNativeWonderNylium";
    private static final String DIRT_CELLS = "hk3gtlNativeWonderDirt";
    private static final String GRASS_CELLS = "hk3gtlNativeWonderGrass";
    private static final int BATCH=512;
    private static final ConcurrentHashMap<String,Hk3WonderPatternSource.Header> HEADERS=new ConcurrentHashMap<>();
    private final Hk3PatternLoading loading;
    private final Hk3WonderPatternSource source;
    private final Hk3WonderPatternSource.Header header;
    private final TraceabilityPredicate[] materials;
    private final Int2ObjectOpenHashMap<TraceabilityPredicate> legacySurfaces = new Int2ObjectOpenHashMap<>();
    private final TraceabilityPredicate controller;
    private final BlockPos origin;
    private final int xx,xz,zx,zz;
    private final boolean captureFarView,allowGrassSpread;
    private final Hk3WonderPositionSet positions,active;
    private final LongSet soil;
    private final LongOpenHashSet chunks=new LongOpenHashSet(),nylium=new LongOpenHashSet();
    private Hk3WonderPatternSource.Cell next;
    private PatternMatchLayout.Slice slice;
    private final int[] xs=new int[BATCH],ys=new int[BATCH];
    private final TraceabilityPredicate[] predicates=new TraceabilityPredicate[BATCH];
    private int columnX,columnZ;
    private boolean started,dirty;

    Hk3NativeWonderCheck(Hk3PatternLoading loading,Hk3NativeWonderPattern pattern){
        this.loading=loading;source=Hk3WonderPatternSource.open(pattern.role());header=source.header();
        var machine=loading.controller;
        captureFarView=Hk3BuildPlans.captureFarView(machine);
        origin=machine.getPos();
        var rotation=Hk3UniversalTerminalBuilder.rotation(header.facing(),machine.getFrontFacing());
        var axisX=new BlockPos(1,0,0).rotate(rotation);
        var axisZ=new BlockPos(0,0,1).rotate(rotation);
        xx=axisX.getX();xz=axisX.getZ();zx=axisZ.getX();zz=axisZ.getZ();
        var inverse=Hk3UniversalTerminalBuilder.rotation(machine.getFrontFacing(),header.facing());
        positions=new Hk3WonderPositionSet(header,machine.getPos(),rotation,inverse);
        active=new Hk3WonderPositionSet(header,machine.getPos(),rotation,inverse);
        allowGrassSpread="W14".equals(pattern.role());
        soil=allowGrassSpread ? new Hk3WonderPositionSet(header,machine.getPos(),rotation,inverse) : new LongOpenHashSet();
        var ports=Hk3InterfacePredicates.interfaces();
        materials=header.palette().stream().map(Hk3LargeArchitectureShapes::state).map(state->state.rotate(rotation))
                .map(this::states).map(predicate->predicate.or(ports)).toArray(TraceabilityPredicate[]::new);
        if (allowGrassSpread) {
            var perBlock = new HashMap<Block, TraceabilityPredicate>();
            Hk3W14SurfaceStates.legacy().int2ObjectEntrySet().forEach(entry ->
                    legacySurfaces.put(entry.getIntKey(), perBlock.computeIfAbsent(entry.getValue(), block ->
                            (block == Blocks.GRASS_BLOCK ? soilStates(Blocks.DIRT.defaultBlockState())
                                    : decayStates(Blocks.NETHERRACK.defaultBlockState(), block, nylium)).or(ports))));
        }
        controller=Predicates.controller(Predicates.blocks(machine.getDefinition().getBlock()));
        next=source.next();
    }
    public static Hk3NativeWonderCheck current(){return Hk3PatternLoading.currentNative();}
    boolean dirty(){return dirty;}
    public boolean started(){return started;}
    public void initialize(MultiblockState state){
        started=true;state.getMatchContext().set(POSITIONS,positions);state.getMatchContext().set(CHUNKS,chunks);
        state.getMatchContext().set(DIRT_CELLS,soil);
        if (allowGrassSpread) state.getMatchContext().set(GRASS_CELLS,soil);
        state.getMatchContext().set(NYLIUM_CELLS,nylium);
        state.getMatchContext().set("vaBlocks",active);
        state.getMatchContext().set("ioMap",new SparseIoMap());
    }
    public void cache(BlockPos pos,MultiblockState state){
        positions.add(pos.asLong());chunks.add(ChunkPos.asLong(pos.getX()>>4,pos.getZ()>>4));
        if(captureFarView){
            var actual=state.getBlockState();
            if(actual.isAir())Hk3FarViewData.changed(loading.level,pos,actual);
            else Hk3FarViewData.observe(loading.level,pos,actual);
        }
    }
    private static final class SparseIoMap extends Long2ObjectOpenHashMap<IO>{
        @Override public IO put(long pos,IO io){return io==IO.BOTH?null:super.put(pos,io);}
    }
    void changed(BlockPos pos, BlockState state) {
        if (positions.contains(pos) && !acceptsSurfaceChange(loading.controller.getMultiblockState(), pos, state)) dirty = true;
    }
    public static boolean acceptsSurfaceChange(MultiblockState world, BlockPos pos, BlockState state) {
        String key;
        if (state.is(Blocks.DIRT)) key = DIRT_CELLS;
        else if (state.is(Blocks.GRASS_BLOCK)) key = GRASS_CELLS;
        else if (state.is(Blocks.NETHERRACK)) key = NYLIUM_CELLS;
        else return false;
        LongSet cells = world.getMatchContext().get(key);
        return cells != null && cells.contains(pos.asLong());
    }
    public PatternMatchLayout.Slice slice(){return slice;}
    public BlockPos position(int z,int y){
        return new BlockPos(columnX+zx*z,origin.getY()+y,columnZ+zz*z);
    }
    private long chunkAt(int z){
        return ChunkPos.asLong((columnX+zx*z)>>4,(columnZ+zz*z)>>4);
    }
    public boolean match(int[] repetitions,int start,FixedPatternLayout.SliceMatcher matcher,Operation<Boolean> original){
        while(next!=null){
            prepareSlice();
            if(!original.call(repetitions,start,matcher))return false;
        }
        slice=null;
        return true;
    }
    private void prepareSlice(){
        int sourceX=next.x()-header.cx();
        columnX=origin.getX()+xx*sourceX;
        columnZ=origin.getZ()+xz*sourceX;
        long chunk=chunkAt(next.z()-header.cz());
        int count=0;
        do {
            int y=next.y()-header.cy(),z=next.z()-header.cz();
            if(next.x()-header.cx()!=sourceX||chunkAt(z)!=chunk)break;
            xs[count]=z;ys[count]=y;
            var material = materials[next.material()];
            if (!legacySurfaces.isEmpty()) {
                int linear = (next.x() * header.height() + next.y()) * header.depth() + next.z();
                material = legacySurfaces.getOrDefault(linear, material);
            }
            predicates[count++]=sourceX==0&&y==0&&z==0?controller:material;
            next=source.hasNext()?source.next():null;
        }while(next!=null&&count<BATCH);
        slice=count==BATCH?new PatternMatchLayout.Slice(xs,ys,predicates,false)
                :new PatternMatchLayout.Slice(Arrays.copyOf(xs,count),Arrays.copyOf(ys,count),Arrays.copyOf(predicates,count),false);
    }
    private TraceabilityPredicate states(BlockState state){
        if (allowGrassSpread && Hk3StructureBlocks.isGrassSoil(state)) return soilStates(state);
        if (state.is(Blocks.GRASS_BLOCK)) return decayStates(state, Blocks.DIRT, soil);
        if (state.getBlock() instanceof NyliumBlock) return decayStates(state, Blocks.NETHERRACK, nylium);
        if(state.getBlock() instanceof DaylightDetectorBlock){
            BlockState[] levels=new BlockState[16];
            for(int i=0;i<levels.length;i++)levels[i]=state.setValue(DaylightDetectorBlock.POWER,i);
            return Predicates.states(levels);
        }
        return Predicates.states(state);
    }
    private TraceabilityPredicate soilStates(BlockState expected) {
        Block alternative = expected.is(Blocks.DIRT) ? Blocks.GRASS_BLOCK : Blocks.DIRT;
        return surfaceStates(expected, alternative, soil, Hk3StructureBlocks::isGrassSoil);
    }
    private static TraceabilityPredicate decayStates(BlockState expected, Block alternative, LongSet cells) {
        return surfaceStates(expected, alternative, cells, actual -> actual == expected || actual.is(alternative));
    }
    private static TraceabilityPredicate surfaceStates(BlockState expected, Block alternative, LongSet cells,
                                                       Predicate<BlockState> matches) {
        return Predicates.custom(world -> {
            if (!matches.test(world.getBlockState())) return false;
            cells.add(world.getPos().asLong());
            return true;
        }, () -> new BlockInfo[]{BlockInfo.fromBlockState(expected), BlockInfo.fromBlockState(alternative.defaultBlockState())});
    }
    public static BoundingBox bounds(IMultiController controller,Hk3NativeWonderPattern pattern){
        var h=HEADERS.computeIfAbsent(pattern.role(),role->{
            try(var source=Hk3WonderPatternSource.open(role)){return source.header();}
        });
        var rotation=Hk3UniversalTerminalBuilder.rotation(h.facing(),controller.self().getFrontFacing());
        var a=new BlockPos(-h.cx(),-h.cy(),-h.cz()).rotate(rotation).offset(controller.self().getPos());
        var b=new BlockPos(h.width()-1-h.cx(),h.height()-1-h.cy(),h.depth()-1-h.cz()).rotate(rotation).offset(controller.self().getPos());
        return new BoundingBox(Math.min(a.getX(),b.getX()),a.getY(),Math.min(a.getZ(),b.getZ()),Math.max(a.getX(),b.getX()),b.getY(),Math.max(a.getZ(),b.getZ()));
    }
    @Override public void close(){source.close();}
}
