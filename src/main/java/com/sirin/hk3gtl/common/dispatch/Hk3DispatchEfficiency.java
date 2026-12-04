package com.sirin.hk3gtl.common.dispatch;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition;
import com.gregtechceu.gtceu.api.machine.multiblock.MultiblockControllerMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.sirin.hk3gtl.common.machine.Hk3WorkableMultiblockMachine;
import com.sirin.hk3gtl.common.overview.Hk3MachineOverviewData;
import com.sirin.hk3gtl.common.overview.Hk3MachineOverviewHooks;
import com.sirin.hk3gtl.common.recipe.power.Hk3RecipePower;
import com.sirin.hk3gtl.common.research.Hk3ResearchTeams;
import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.gtlcore.gtlcore.api.machine.ISteamMachine;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = "hk3gtl")
public final class Hk3DispatchEfficiency {
    private static final Map<MinecraftServer, Map<UUID, Integer>> HUBS = new HashMap<>();

    private Hk3DispatchEfficiency() {}

    public static void update(MinecraftServer server, UUID previous, UUID active) {
        var teams = HUBS.computeIfAbsent(server, ignored -> new HashMap<>());
        if (previous != null) teams.computeIfPresent(previous, (team, count) -> count == 1 ? null : count - 1);
        if (active != null) teams.merge(active, 1, Integer::sum);
        if (teams.isEmpty()) HUBS.remove(server);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        HUBS.remove(event.getServer());
    }

    public static boolean applies(MetaMachine machine) {
        if (!(machine instanceof MultiblockControllerMachine controller) || !controller.isFormed()
                || machine instanceof ISteamMachine || !(machine.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return false;
        var server = level.getServer();
        var teams = HUBS.get(server);
        if (teams == null) return false;
        if (machine instanceof Hk3WorkableMultiblockMachine hk) {
            UUID team = hk.getResearchTeamUUID();
            if (team != null) return teams.containsKey(team);
        }
        if (Hk3MachineOverviewHooks.isPending(machine)) return false;
        var overview = Hk3MachineOverviewData.get(server);
        var entry = overview.entry(level.dimension().location().toString(), machine.getPos().asLong());
        UUID team = entry != null && entry.descriptor().registryId().equals(machine.getDefinition().getId().toString())
                ? entry.team() : ModList.get().isLoaded("ftbchunks") ? Claims.team(level, machine) : null;
        if (team == null && server.isSingleplayer() && !server.isPublished())
            team = Hk3ResearchTeams.scope(server, server.getSingleplayerProfile().getId());
        return team != null && teams.containsKey(team);
    }

    public static BigInteger charge(MetaMachine machine, BigInteger nominal) {
        return nominal.signum() > 0 && applies(machine) ? nominal.add(BigInteger.ONE).shiftRight(1) : nominal;
    }

    public static long charge(MetaMachine machine, long nominal) {
        return nominal > 0 && applies(machine) ? (nominal >>> 1) + (nominal & 1) : nominal;
    }

    public static BigInteger nominalBudget(MetaMachine machine, BigInteger available) {
        return applies(machine) ? available.shiftLeft(1) : available;
    }

    public static BigInteger chargeWireless(BigInteger delta, Object worker) {
        return discountsWireless(worker) ? (delta.signum() < 0
                ? delta.negate().add(BigInteger.ONE).shiftRight(1).negate()
                : delta.add(BigInteger.ONE).shiftRight(1)) : delta;
    }

    public static long chargeWireless(long delta, Object worker) {
        return discountsWireless(worker) ? delta / 2 + delta % 2 : delta;
    }

    private static boolean discountsWireless(Object worker) {
        return worker instanceof RecipeLogic logic && applies(logic.getMachine())
                && (!(logic.getMachine().getDefinition() instanceof MultiblockMachineDefinition definition) || !definition.isGenerator());
    }

    public static BigInteger chargeSupbRemainder(BigInteger remainder, Object worker) {
        RecipeLogic logic = (RecipeLogic) worker;
        if (!applies(logic.getMachine())) return remainder;
        boolean baseOdd = false;
        for (long cost : Hk3RecipePower.amounts(logic.getLastRecipe())) baseOdd ^= (cost & 1) != 0;
        return baseOdd ? remainder.shiftRight(1) : remainder.add(BigInteger.ONE).shiftRight(1);
    }

    private static final class Claims {
        private static UUID team(ServerLevel level, MetaMachine machine) {
            var api = FTBChunksAPI.api();
            if (!api.isManagerLoaded()) return null;
            var claim = api.getManager().getChunk(new ChunkDimPos(level, machine.getPos()));
            if (claim == null) return null;
            var team = claim.getTeamData().getTeam();
            return team.isPlayerTeam() ? team.getId() : team.getTeamId();
        }
    }
}
