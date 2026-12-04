package com.sirin.hk3gtl.common.farview;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/** 精确保存16³个实际方块；局部调色板索引每格两字节，不将薄壁扩大为实心采样块。 */
public final class Hk3FarSection {
    public record Snapshot(int[] palette,short[] cells) {
        public Snapshot {
            if(palette.length<1||palette.length>Hk3FarMesh.COUNT+1||palette[0]!=0||cells.length!=Hk3FarMesh.COUNT)
                throw new IllegalArgumentException("远景分区尺寸或调色板错误");
            for(int state:palette)if(state<0)throw new IllegalArgumentException("远景状态越界");
            for(short cell:cells)if(Short.toUnsignedInt(cell)>=palette.length)throw new IllegalArgumentException("远景调色板索引越界");
        }
        public int state(int index){return palette[Short.toUnsignedInt(cells[index])];}
    }
    private byte[] cells8=new byte[Hk3FarMesh.COUNT];
    private short[] cells16;
    private final IntArrayList palette=new IntArrayList(4);
    private Int2IntOpenHashMap ids;
    public Hk3FarSection(){palette.add(0);}
    private int rawId(int index){return cells16==null?Byte.toUnsignedInt(cells8[index]):Short.toUnsignedInt(cells16[index]);}
    private void putId(int index,int id){
        if(cells16==null){
            if(id<256){cells8[index]=(byte)id;return;}
            cells16=new short[Hk3FarMesh.COUNT];
            for(int i=0;i<Hk3FarMesh.COUNT;i++)cells16[i]=(short)Byte.toUnsignedInt(cells8[i]);
            cells8=null;
        }
        cells16[index]=(short)id;
    }
    public int state(int index){return palette.getInt(rawId(index));}
    public boolean set(int index,int state) {
        if(state<0)throw new IllegalArgumentException("远景状态越界");
        if(state(index)==state)return false;
        int id=state==0||ids==null?0:ids.get(state);
        if(state!=0&&id==0) {
            if(palette.size()>Hk3FarMesh.COUNT){putId(index,0);compact();}
            id=palette.size();palette.add(state);
            if(ids==null)ids=new Int2IntOpenHashMap(4);
            ids.put(state,id);
        }
        putId(index,id);return true;
    }
    private void compact() {
        int[] previous=palette.toIntArray();palette.clear();palette.add(0);
        if(ids==null)ids=new Int2IntOpenHashMap(4);else ids.clear();
        for(int i=0;i<Hk3FarMesh.COUNT;i++) {
            int state=previous[rawId(i)];
            int id=ids.get(state);
            if(state!=0&&id==0){id=palette.size();palette.add(state);ids.put(state,id);}
            putId(i,id);
        }
        if(cells16!=null&&palette.size()<=256){
            cells8=new byte[Hk3FarMesh.COUNT];
            for(int i=0;i<Hk3FarMesh.COUNT;i++)cells8[i]=(byte)cells16[i];
            cells16=null;
        }
    }
    public Snapshot snapshot(){
        short[] copy;
        if(cells16!=null)copy=cells16.clone();
        else{copy=new short[Hk3FarMesh.COUNT];for(int i=0;i<Hk3FarMesh.COUNT;i++)copy[i]=(short)Byte.toUnsignedInt(cells8[i]);}
        return new Snapshot(palette.toIntArray(),copy);
    }
}
