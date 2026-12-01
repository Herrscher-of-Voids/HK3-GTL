package com.sirin.hk3gtl.common.gaze;

import appeng.api.stacks.KeyCounter;
import appeng.menu.me.common.MEStorageMenu;
import net.minecraft.server.level.ServerPlayer;
import org.gtlcore.gtlcore.integration.ae2.WirelessTerminalGridResolver;
import org.jetbrains.annotations.Nullable;

public final class Hk3GazeAeInventory {
    private Hk3GazeAeInventory() {}

    @Nullable
    public static KeyCounter get(ServerPlayer player) {
        if (player.containerMenu instanceof MEStorageMenu menu && menu.isValidMenu() && menu.stillValid(player)) {
            var node = menu.getNetworkNode();
            if (node != null && node.isActive()) return node.getGrid().getStorageService().getCachedInventory();
        }
        if (player.tickCount % 100 != 0) return null;
        var grid = WirelessTerminalGridResolver.find(player, player.serverLevel());
        return grid == null ? null : grid.getStorageService().getCachedInventory();
    }
}
