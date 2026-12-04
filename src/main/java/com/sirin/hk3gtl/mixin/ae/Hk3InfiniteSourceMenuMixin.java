package com.sirin.hk3gtl.mixin.ae;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.menu.me.common.MEStorageMenu;
import com.sirin.hk3gtl.common.integration.ae.Hk3InfiniteSourceMenu;
import com.sirin.hk3gtl.common.integration.ae.Hk3InfiniteSources;
import com.sirin.hk3gtl.common.network.Hk3InfiniteSourcesPacket;
import com.sirin.hk3gtl.common.network.Hk3Network;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import org.gtlcore.gtlcore.integration.ae2.throughput.ThroughputStorageView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Set;

@Mixin(value = MEStorageMenu.class, remap = false)
public abstract class Hk3InfiniteSourceMenuMixin implements Hk3InfiniteSourceMenu {
    @Unique private Set<AEKey> hk3gtl$infiniteSources = Set.of();
    @Shadow @Final protected MEStorage storage;
    @Unique private long hk3gtl$nextSync;
    @Unique private long hk3gtl$topology;

    @Override
    public Set<AEKey> hk3gtl$infiniteSources() {
        return hk3gtl$infiniteSources;
    }

    @Override
    public void hk3gtl$setInfiniteSources(Set<AEKey> keys) {
        hk3gtl$infiniteSources = keys;
    }

    @Inject(method = "broadcastChanges", remap = true, at = @At("TAIL"))
    private void hk3gtl$syncInfiniteSources(CallbackInfo ci) {
        var menu = (MEStorageMenu) (Object) this;
        if (!(menu.getPlayer() instanceof ServerPlayer player) || player.containerMenu != menu || storage == null) return;
        long tick = player.level().getGameTime();
        long topology = storage instanceof ThroughputStorageView view ? view.gtlcore$getTopologyVersion() : 0;
        if (topology == hk3gtl$topology && tick < hk3gtl$nextSync) return;
        hk3gtl$nextSync = tick + 10;
        hk3gtl$topology = topology;
        var keys = new HashSet<>(Hk3InfiniteSources.collect(storage, menu.getActionSource()));
        keys.removeIf(key -> !menu.isKeyVisible(key));
        if (keys.equals(hk3gtl$infiniteSources)) return;
        hk3gtl$infiniteSources = Set.copyOf(keys);
        Hk3Network.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new Hk3InfiniteSourcesPacket(menu.containerId, hk3gtl$infiniteSources));
    }
}
