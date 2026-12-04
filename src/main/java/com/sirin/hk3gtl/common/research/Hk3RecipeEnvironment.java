package com.sirin.hk3gtl.common.research;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.sirin.hk3gtl.common.gaze.Hk3GazeManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class Hk3RecipeEnvironment {
    private static MinecraftServer cachedServer;
    private static long cachedTick = Long.MIN_VALUE;
    private static boolean anyHighGaze;

    private Hk3RecipeEnvironment() {}

    private static boolean hasHighGaze(MinecraftServer server) {
        long tick = server.overworld().getGameTime();
        if (cachedServer == server && cachedTick == tick) return anyHighGaze;
        boolean found = false;
        for (var p : server.getPlayerList().getPlayers()) {
            if (Hk3GazeManager.getEffectiveGaze(p) >= 200) { found = true; break; }
        }
        cachedServer = server;
        cachedTick = tick;
        anyHighGaze = found;
        return found;
    }

    public static boolean throttlesByGaze(MetaMachine machine) {
        var level = machine.getLevel(); var pos = machine.getPos();
        if (!(level instanceof ServerLevel serverLevel) || pos == null) return false;
        if (serverLevel.players().isEmpty() || !hasHighGaze(serverLevel.getServer())) return false;
        var nearest = level.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 64, false);
        if (!(nearest instanceof ServerPlayer player)) return false;
        double gaze = Hk3ResearchTeams.gaze(player.server,
                Hk3ResearchTeams.scope(player.server, player.getUUID()));
        return Hk3IndustrialGazeSchedule.throttles(gaze, level.getGameTime(), pos.asLong());
    }
}
