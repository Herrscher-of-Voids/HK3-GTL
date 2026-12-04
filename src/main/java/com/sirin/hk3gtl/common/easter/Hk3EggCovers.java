package com.sirin.hk3gtl.common.easter;
import com.gregtechceu.gtceu.api.cover.CoverBehavior;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;
public final class Hk3EggCovers {
    private static final String[] COVER_KEYS = new String[6];
    private static final String[] COVER_FULL_KEYS = new String[6];
    private static final String[] COVER_TARGET_CHANGED_KEYS = new String[6];
    static {
        for (var d : net.minecraft.core.Direction.values()) {
            String base = "hk3_egg_cover_" + d.getName();
            COVER_KEYS[d.ordinal()] = base;
            COVER_FULL_KEYS[d.ordinal()] = base + "_full";
            COVER_TARGET_CHANGED_KEYS[d.ordinal()] = base + "_target_changed";
        }
    }
    private Hk3EggCovers(){}
    private static String key(CoverBehavior c){return COVER_KEYS[c.attachedSide.ordinal()];}
    private static String fullKey(CoverBehavior c){return COVER_FULL_KEYS[c.attachedSide.ordinal()];}
    private static String targetChangedKey(CoverBehavior c){return COVER_TARGET_CHANGED_KEYS[c.attachedSide.ordinal()];}
    private static String receiptKey(int id){
        return switch (id) {
            case 271 -> "receipt:271";
            case 272 -> "receipt:272";
            case 273 -> "receipt:273";
            case 274 -> "receipt:274";
            case 276 -> "receipt:276";
            case 277 -> "receipt:277";
            case 278 -> "receipt:278";
            case 279 -> "receipt:279";
            default -> "receipt:" + id;
        };
    }
    private static BlockEntity holder(CoverBehavior c){var h=c.coverHolder;if(h.getLevel()==null||h.getLevel().isClientSide)return null;return h.getLevel().getBlockEntity(h.getPos());}
    public static boolean needsReceipt(CoverBehavior c,int id){
        var be=holder(c);if(be==null||!(be.getLevel() instanceof ServerLevel level))return false;
        var tag=be.getPersistentData();String k=key(c);if(!tag.hasUUID(k))return false;
        return Hk3EggProductionData.get(level.getServer()).count(tag.getUUID(k),receiptKey(id))==0;
    }
    public static boolean needsAnyReceipt(CoverBehavior c,int a,int b){
        var be=holder(c);if(be==null||!(be.getLevel() instanceof ServerLevel level))return false;
        var tag=be.getPersistentData();String k=key(c);if(!tag.hasUUID(k))return false;
        var data=Hk3EggProductionData.get(level.getServer());var owner=tag.getUUID(k);
        return data.count(owner,receiptKey(a))==0||data.count(owner,receiptKey(b))==0;
    }
    public static void attached(CoverBehavior c,ServerPlayer p){var be=holder(c);if(be==null)return;be.getPersistentData().putUUID(key(c),p.getUUID());be.getPersistentData().remove(fullKey(c));be.setChanged();}
    public static void target(CoverBehavior c,ServerPlayer p,net.minecraft.world.item.ItemStack item){
        var be=holder(c);var tag=item.getTag();if(be==null||tag==null||!net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).toString().equals("gtmthings:advanced_wireless_item_transfer_cover"))return;
        String dim=tag.getString("dimensionid"),face=tag.getString("facing");if(net.minecraft.resources.ResourceLocation.tryParse(dim)==null||net.minecraft.core.Direction.byName(face)==null)return;
        String target=dim+":"+tag.getInt("x")+":"+tag.getInt("y")+":"+tag.getInt("z")+":"+face,field=key(c)+"_target";var n=be.getPersistentData();
        boolean sameOwner=n.hasUUID(field+"_by")&&n.getUUID(field+"_by").equals(p.getUUID());n.putBoolean(field+"_changed",sameOwner&&n.contains(field)&&!target.equals(n.getString(field)));n.putString(field,target);n.putUUID(field+"_by",p.getUUID());be.setChanged();
    }
    public static void targetDelivered(CoverBehavior c){
        var be=holder(c);if(be==null)return;
        var tag=be.getPersistentData();String tk=targetChangedKey(c);
        if(tag.getBoolean(tk)){delivered(c,279);tag.remove(tk);be.setChanged();}
    }
    public static void delivered(CoverBehavior c,int id){
        var be=holder(c);if(be==null||!(be.getLevel() instanceof ServerLevel level))return;
        var tag=be.getPersistentData();String k=key(c);if(!tag.hasUUID(k))return;
        var owner=tag.getUUID(k);var data=Hk3EggProductionData.get(level.getServer());String rk=receiptKey(id);
        if(data.count(owner,rk)==0)data.produced(owner,rk,1);
    }
    public static void whitelistRejected(CoverBehavior cover){
        var block=holder(cover);
        if(block==null||!(block.getLevel() instanceof ServerLevel level))return;
        var tag=block.getPersistentData();String k=key(cover);if(!tag.hasUUID(k))return;
        var owner=tag.getUUID(k);var data=Hk3EggProductionData.get(level.getServer());
        if(data.count(owner,"receipt:277")==0)data.produced(owner,"receipt:277",1);
    }
    public static void fluidResult(CoverBehavior c,long actual,boolean full){
        var be=holder(c);if(be==null)return;
        var tag=be.getPersistentData();String field=fullKey(c);
        if(actual==0&&full){if(!tag.getBoolean(field)){tag.putBoolean(field,true);be.setChanged();}}
        else if(actual>0&&tag.getBoolean(field)){delivered(c,278);tag.remove(field);be.setChanged();}
    }
    public static long itemCount(com.lowdragmc.lowdraglib.side.item.IItemTransfer inv){if(inv.getSlots()>4096)return -1;long n=0;for(int i=0;i<inv.getSlots();i++)n+=inv.getStackInSlot(i).getCount();return n;}
}
