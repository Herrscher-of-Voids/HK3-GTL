package com.sirin.hk3gtl.common.recipe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** 保留原生树完全漏索引的HK命名空间配方，交回原生候选过滤与执行流程。 */
public final class Hk3RejectedRecipeIndex<R> {
    private final ConcurrentHashMap<String, R> rejected = new ConcurrentHashMap<>();
    private volatile List<R> snapshot = List.of();

    public void record(String id, R recipe, boolean indexed) {
        if (!id.startsWith("hk3gtl:")) return;
        if (indexed) rejected.remove(id);
        else rejected.put(id, recipe);
        snapshot = List.copyOf(rejected.values());
    }

    public void clear() { rejected.clear(); snapshot = List.of(); }

    public boolean isEmpty() { return rejected.isEmpty(); }

    public List<R> appendTo(List<R> existing, Function<R, String> id) {
        List<R> extra = snapshot;
        if (extra.isEmpty()) return existing == null ? List.of() : existing;
        if (existing == null || existing.isEmpty()) return extra;
        List<R> merged = new ArrayList<>(existing.size() + extra.size());
        HashSet<String> seen = new HashSet<>(existing.size() * 2);
        for (R recipe : existing) {
            merged.add(recipe);
            seen.add(id.apply(recipe));
        }
        for (var entry : rejected.entrySet()) {
            if (seen.add(entry.getKey()))
                merged.add(entry.getValue());
        }
        return merged;
    }
}
