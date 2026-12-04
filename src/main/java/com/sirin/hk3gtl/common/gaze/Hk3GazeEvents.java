package com.sirin.hk3gtl.common.gaze;

import com.google.common.base.Suppliers;
import com.sirin.hk3gtl.common.constants.Hk3Constants;
import com.sirin.hk3gtl.common.research.Hk3ResearchData;
import com.sirin.hk3gtl.common.research.Hk3ResearchTeams;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * 注视状态每秒刷新及本人只读诊断入口。
 */
@Mod.EventBusSubscriber(modid = Hk3Constants.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Hk3GazeEvents {
    private Hk3GazeEvents() {}
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 0) return;
        var server = event.getServer();
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        // 本轮 HUD 共用团队最高值；首次发送时读账本，沿用单次发送的异常处理。
        Supplier<ToIntFunction<UUID>> teamGaze = Suppliers.memoize(() -> {
            Hk3ResearchTeams.refresh(server);
            var research = Hk3ResearchData.get(server);
            var maximum = new HashMap<UUID,Integer>();
            for (var p : players) maximum.merge(research.scope(p.getUUID()), Hk3GazeManager.getEffectiveGaze(p), Integer::max);
            return id -> maximum.get(research.scope(id));
        });
        for (var p : players) Hk3GazeManager.syncToClient(p, () -> teamGaze.get().applyAsInt(p.getUUID()));
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hk3gaze")
                .then(Commands.literal("status").executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    int team = (int) Hk3ResearchTeams.gaze(player.server, Hk3ResearchTeams.scope(player.server, player.getUUID()));
                    player.sendSystemMessage(Component.literal("注视度：个人 " + Hk3GazeManager.getGaze(player)
                            + "，有效 " + Hk3GazeManager.getEffectiveGaze(player) + "，在线团队最高 " + team
                            + "，缓冲" + (Hk3GazeManager.isBufferActive(player) ? "生效" : "未生效")
                            + "。S01免压；其他研究设施在本队 FTB 认领区块内可获得稳定锚保护。"));
                    return 1;
                }))
                .then(Commands.literal("sources").executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    var list = Hk3GazeJournal.recent(player.getPersistentData());
                    if (list.isEmpty()) player.sendSystemMessage(Component.literal("暂无来源记录。"));
                    for (int i = Math.max(0, list.size() - 10); i < list.size(); i++) {
                        var row = list.getCompound(i);
                        player.sendSystemMessage(Component.literal(row.getString("Source") + "：" + row.getInt("Before")
                                + " → " + row.getInt("After") + "（世界刻 " + row.getLong("Tick") + "）"));
                    }
                    return 1;
                })));
    }
}
