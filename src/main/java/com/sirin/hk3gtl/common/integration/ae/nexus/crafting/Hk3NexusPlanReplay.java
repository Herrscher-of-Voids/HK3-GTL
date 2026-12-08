package com.sirin.hk3gtl.common.integration.ae.nexus.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.google.gson.stream.JsonWriter;
import com.mojang.logging.LogUtils;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ExactPlanner;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ExactPlanner.Recipe;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

final class Hk3NexusPlanReplay {
    private static final AtomicBoolean WRITING = new AtomicBoolean();

    static void save(AEKey target, BigInteger amount, Map<AEKey, List<Recipe<AEKey, IPatternDetails>>> graph,
            Map<AEKey, BigInteger> stock, Set<AEKey> infinite, Set<AEKey> conditional, Set<AEKey> deferred,
            int edges, Hk3ExactPlanner.Limits limits, Hk3ExactPlanner.SearchLimits search) {
        if (!WRITING.compareAndSet(false, true)) return;
        CompletableFuture.runAsync(() -> {
            var path = FMLPaths.GAMEDIR.get().resolve("logs/hk3gtl-nexus-last-plan.json.gz");
            var tmp = path.resolveSibling(path.getFileName() + ".tmp");
            try {
                var ids = new LinkedHashMap<AEKey, Integer>();
                var recipeIds = new HashMap<IPatternDetails, Integer>();
                var recipes = new ArrayList<Recipe<AEKey, IPatternDetails>>();
                try (var out = new JsonWriter(new BufferedWriter(new OutputStreamWriter(
                        new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8)))) {
                    out.beginObject().name("target").value(index(ids, target)).name("amount").value(amount.toString())
                            .name("edges").value(edges).name("limits").beginObject()
                            .name("maxNodes").value(limits.maxNodes()).name("maxEdges").value(limits.maxEdges())
                            .name("maxRouteAttempts").value(search.maxRouteAttempts()).name("maxOrderAttempts").value(search.maxOrderAttempts())
                            .name("maxSteps").value(search.maxSteps()).endObject().name("graph").beginObject();
                    for (var entry : graph.entrySet()) {
                        out.name(Integer.toString(index(ids, entry.getKey()))).beginArray();
                        for (var recipe : entry.getValue()) out.value(recipeIds.computeIfAbsent(recipe.id(), id -> {
                            recipes.add(recipe);
                            return recipes.size() - 1;
                        }));
                        out.endArray();
                    }
                    out.endObject().name("recipes").beginArray();
                    for (var recipe : recipes) {
                        quantities(out.beginObject().name("in"), ids, recipe.inputs());
                        quantities(out.name("out"), ids, recipe.outputs());
                        quantities(out.name("setup"), ids, recipe.inputBatchSizes());
                        out.name("bytes").value(recipe.logicalBytesPerBatch().toString()).endObject();
                    }
                    out.endArray().name("stock").beginObject();
                    for (var entry : ids.entrySet()) {
                        var count = stock.get(entry.getKey());
                        if (count != null && count.signum() > 0) out.name(entry.getValue().toString()).value(count.toString());
                    }
                    out.endObject();
                    keys(out.name("infinite"), ids, infinite);
                    keys(out.name("conditional"), ids, conditional);
                    keys(out.name("deferred"), ids, deferred);
                    out.name("keys").beginArray();
                    for (var key : ids.keySet()) out.value(key.getType().getId() + "|" + key.getId());
                    out.endArray().endObject();
                }
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LogUtils.getLogger().warn("无法写入天枢订单诊断 {}", path, e);
            } finally {
                WRITING.set(false);
            }
        });
    }

    private static int index(Map<AEKey, Integer> ids, AEKey key) {
        return ids.computeIfAbsent(key, k -> ids.size());
    }

    private static void quantities(JsonWriter out, Map<AEKey, Integer> ids, Map<AEKey, ? extends Number> values) throws IOException {
        out.beginObject();
        for (var entry : values.entrySet()) out.name(Integer.toString(index(ids, entry.getKey()))).value(entry.getValue().toString());
        out.endObject();
    }

    private static void keys(JsonWriter out, Map<AEKey, Integer> ids, Set<AEKey> selected) throws IOException {
        out.beginArray();
        for (var entry : ids.entrySet()) if (selected.contains(entry.getKey())) out.value(entry.getValue());
        out.endArray();
    }
}
