package com.sirin.hk3gtl.common.multiblock.build;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.function.IntToLongFunction;
import java.util.function.IntUnaryOperator;

/** 滑动预加载窗口，缓存当前就绪区块供同区块连续读写。 */
public final class Hk3BuildChunkWindow implements AutoCloseable {
    private static final TicketType<Long> TYPE = TicketType.create("hk3gtl_build_window", Long::compare);
    private static final int MAX_WINDOW = Runtime.getRuntime().availableProcessors() >= 8 ? 16 : 8;
    private final ServerLevel level;
    private final long owner;
    private final LongLinkedOpenHashSet held = new LongLinkedOpenHashSet(MAX_WINDOW * 2);
    private int ahead;
    private long readyTick=Long.MIN_VALUE,readyChunk=Long.MIN_VALUE;
    private LevelChunk currentChunk;
    public Hk3BuildChunkWindow(ServerLevel level, long owner) { this.level=level; this.owner=owner; }

    public boolean ready(int cursor, int size, IntToLongFunction chunkAt, IntUnaryOperator nextChunk) {
        return readyChunk(cursor, size, chunkAt, nextChunk) != null;
    }

    public LevelChunk readyChunk(int cursor, int size, IntToLongFunction chunkAt, IntUnaryOperator nextChunk) {
        long current=chunkAt.applyAsLong(cursor);
        long gameTime=level.getGameTime();
        if(readyTick==gameTime && readyChunk==current && currentChunk!=null)return currentChunk;
        if(!held.contains(current))ahead=nextChunk.applyAsInt(cursor);
        while (!held.isEmpty() && held.firstLong()!=current) {
            remove(held.removeFirstLong());
        }
        add(current);
        ahead=Math.max(ahead,nextChunk.applyAsInt(cursor));
        int window=level.getServer().getAverageTickTime()<35 ? MAX_WINDOW : 8;
        while(ahead<size && held.size()<window) {
            add(chunkAt.applyAsLong(ahead));
            ahead=nextChunk.applyAsInt(ahead);
        }
        LevelChunk chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(current),ChunkPos.getZ(current));
        if(chunk!=null){readyTick=gameTime;readyChunk=current;currentChunk=chunk;}
        else currentChunk=null;
        return chunk;
    }
    public void retainRectangle(int minX, int minZ, int maxX, int maxZ) {
        var it = held.iterator();
        while (it.hasNext()) {
            long chunk = it.nextLong();
            int x = ChunkPos.getX(chunk), z = ChunkPos.getZ(chunk);
            if (x < minX || x > maxX || z < minZ || z > maxZ) {
                remove(chunk);
                it.remove();
            }
        }
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) add(ChunkPos.asLong(x, z));
    }

    private void add(long chunk) {
        if(held.add(chunk)) level.getChunkSource().addRegionTicket(TYPE,new ChunkPos(chunk),0,owner);
    }
    private void remove(long chunk) { level.getChunkSource().removeRegionTicket(TYPE,new ChunkPos(chunk),0,owner); }
    public int size() { return held.size(); }
    @Override public void close() {
        var it = held.iterator();
        while (it.hasNext()) remove(it.nextLong());
        held.clear(); ahead=0; readyTick=Long.MIN_VALUE; readyChunk=Long.MIN_VALUE; currentChunk=null;
    }
}
