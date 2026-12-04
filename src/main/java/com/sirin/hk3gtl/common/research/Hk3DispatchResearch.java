package com.sirin.hk3gtl.common.research;

import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.sirin.hk3gtl.common.capability.Hk3EnergyTick;
import com.sirin.hk3gtl.common.dispatch.Hk3DispatchEfficiency;
import com.sirin.hk3gtl.common.machine.Hk3WorkableMultiblockMachine;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class Hk3DispatchResearch extends SavedData {
    public static final String SINGLE = "energy_dispatch";
    public static final String MULTIPLE = "energy_dispatch_multiple";
    public static final String HANDOFF = "cross_machine_handoff";
    private static final String BATCH = "hk3gtlDispatchEvidence";
    private final CompoundTag sources;

    private Hk3DispatchResearch(CompoundTag sources) { this.sources = sources; }

    private static Hk3DispatchResearch get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(tag -> new Hk3DispatchResearch(tag.getCompound("Sources")),
                () -> new Hk3DispatchResearch(new CompoundTag()), "hk3gtl_dispatch_evidence");
    }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.put("Sources", sources.copy());
        return tag;
    }

    public static void started(Hk3WorkableMultiblockMachine machine, GTRecipe recipe) {
        recipe.data.remove(BATCH);
        if (!Hk3DispatchEfficiency.applies(machine)) return;
        var team = machine.getResearchTeamUUID();
        if (team == null) return;
        var server = machine.getLevel().getServer();
        var data = Hk3ResearchData.get(server);
        boolean needsHandoff = !data.hasProcessFact(team, HANDOFF);
        if (!needsHandoff && data.hasProcessFact(team, SINGLE) && data.hasProcessFact(team, MULTIPLE)) return;
        var batch = new CompoundTag();
        batch.putUUID("Team", team);
        if (needsHandoff) get(server).matchInput(team, machine, recipe, batch);
        recipe.data = recipe.data.copy();
        recipe.data.put(BATCH, batch);
    }

    public static void paid(Hk3WorkableMultiblockMachine machine, GTRecipe recipe, BigInteger eu, Hk3EnergyTick tick) {
        if (!(recipe.data.get(BATCH) instanceof CompoundTag batch) || batch.contains("PaidEU")
                || eu.signum() <= 0 || !Hk3DispatchEfficiency.applies(machine)) return;
        tick.onCommit(() -> {
            batch.putString("PaidEU", eu.toString());
            machine.markDirty();
        });
    }

    public static void settled(Hk3WorkableMultiblockMachine machine, GTRecipe recipe) {
        if (!(recipe.data.get(BATCH) instanceof CompoundTag batch)) return;
        recipe.data.remove(BATCH);
        if (!batch.contains("PaidEU") || !batch.getUUID("Team").equals(machine.getResearchTeamUUID())) return;
        var produced = materials(machine, recipe, false);
        if (produced.isEmpty()) return;
        var server = machine.getLevel().getServer();
        var data = Hk3ResearchData.get(server);
        var team = batch.getUUID("Team");
        var facility = facility(machine);
        var receipt = Hk3ProcessReceipts.settle(Hk3ProcessReceipts.snapshot(recipe), facility, server.overworld().getGameTime());
        receipt.putUUID("Team", team);
        receipt.putString("Load", facility);
        receipt.getCompound("Inputs").putString("PaidEU", batch.getString("PaidEU"));
        if (!data.hasProcessFact(team, SINGLE)) data.recordProcessFact(team, SINGLE, receipt);
        else if (!data.hasProcessFact(team, MULTIPLE)) {
            var first = data.processFactReceipt(team, SINGLE);
            String firstLoad = first.contains("Load") ? first.getString("Load") : first.getCompound("Inputs").getString("Load");
            if (!firstLoad.equals(facility)) {
                var pair = receipt.copy();
                pair.put("First", first);
                data.recordProcessFact(team, MULTIPLE, pair);
            }
        }
        if (data.hasProcessFact(team, HANDOFF)) return;
        var store = get(server);
        if (batch.contains("Upstream")) {
            receipt.put("Upstream", batch.getCompound("Upstream").copy());
            receipt.putString("Material", batch.getString("Material"));
            receipt.putLong("MatchedAmount", batch.getLong("MatchedAmount"));
            if (data.recordProcessFact(team, HANDOFF, receipt)) {
                store.sources.remove(team.toString());
                store.setDirty();
            }
        } else store.indexOutputs(team, receipt, produced);
    }

    private void matchInput(UUID team, Hk3WorkableMultiblockMachine machine, GTRecipe recipe, CompoundTag batch) {
        var byMaterial = sources.getCompound(team.toString());
        if (byMaterial.isEmpty()) return;
        String facility = facility(machine);
        for (var input : materials(machine, recipe, true)) {
            var candidates = byMaterial.getList(input.key(), Tag.TAG_COMPOUND);
            for (int i = 0; i < candidates.size(); i++) {
                var source = candidates.getCompound(i);
                if (source.getString("Facility").equals(facility) || !source.getCompound("StackTag").equals(input.tag())) continue;
                batch.put("Upstream", source.copy());
                batch.putString("Material", input.key());
                batch.putLong("MatchedAmount", Math.min(source.getLong("Amount"), input.amount()));
                return;
            }
        }
    }

    private void indexOutputs(UUID team, CompoundTag receipt, List<Material> produced) {
        var teamKey = team.toString();
        var byMaterial = sources.getCompound(teamKey);
        var facility = receipt.getString("Facility");
        boolean changed = false;
        for (var output : produced) {
            var candidates = byMaterial.getList(output.key(), Tag.TAG_COMPOUND);
            int previous = -1;
            for (int i = 0; i < candidates.size(); i++)
                if (candidates.getCompound(i).getString("Facility").equals(facility)) { previous = i; break; }
            if (previous >= 0) {
                var existing = candidates.getCompound(previous);
                if (existing.getCompound("StackTag").equals(output.tag()) && existing.getLong("Amount") >= output.amount()) continue;
                candidates.remove(previous);
            }
            var source = new CompoundTag();
            source.putUUID("Batch", receipt.getUUID("Batch"));
            source.putString("Facility", facility);
            source.putString("Recipe", receipt.getString("Recipe"));
            source.putLong("Tick", receipt.getLong("Tick"));
            source.putLong("Amount", output.amount());
            if (!output.tag().isEmpty()) source.put("StackTag", output.tag().copy());
            candidates.add(0, source);
            if (candidates.size() > 2) candidates.remove(2);
            byMaterial.put(output.key(), candidates);
            changed = true;
        }
        if (changed) { sources.put(teamKey, byMaterial); setDirty(); }
    }

    private static String facility(Hk3WorkableMultiblockMachine machine) {
        return machine.getLevel().dimension().location() + "@" + machine.getPos().asLong();
    }

    private record Material(String key, CompoundTag tag, long amount) {
        private Material { if (tag == null) tag = new CompoundTag(); }
    }

    private static List<Material> materials(Hk3WorkableMultiblockMachine machine, GTRecipe recipe, boolean input) {
        var result = new ArrayList<Material>();
        var items = ItemRecipeCapability.CAP;
        if (input || !machine.canVoidRecipeOutputs(items)) {
            for (var entry : input ? recipe.getInputContents(items) : recipe.getOutputContents(items)) {
                if (entry.chance <= 0 || entry.chance != entry.maxChance) continue;
                var stacks = items.of(entry.content).getItems();
                if (stacks.length != 1 || stacks[0].isEmpty()) continue;
                var stack = stacks[0];
                result.add(new Material("item/" + BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getTag(), stack.getCount()));
            }
        }
        var fluids = FluidRecipeCapability.CAP;
        if (input || !machine.canVoidRecipeOutputs(fluids)) {
            for (var entry : input ? recipe.getInputContents(fluids) : recipe.getOutputContents(fluids)) {
                if (entry.chance <= 0 || entry.chance != entry.maxChance) continue;
                var ingredient = fluids.of(entry.content);
                var stacks = ingredient.getStacks();
                if (stacks.length != 1 || ingredient.getAmount() <= 0) continue;
                var stack = stacks[0];
                result.add(new Material("fluid/" + BuiltInRegistries.FLUID.getKey(stack.getFluid()), stack.getTag(), ingredient.getAmount()));
            }
        }
        return result;
    }
}
