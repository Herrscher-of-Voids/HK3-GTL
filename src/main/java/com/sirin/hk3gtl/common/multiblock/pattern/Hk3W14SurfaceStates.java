package com.sirin.hk3gtl.common.multiblock.pattern;

import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.world.level.block.Block;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class Hk3W14SurfaceStates {
    private static final Int2ObjectMap<Block> LEGACY = readLegacy();

    private Hk3W14SurfaceStates() {}

    public static Int2ObjectMap<Block> legacy() { return LEGACY; }

    private static Int2ObjectMap<Block> readLegacy() {
        var states = new Int2ObjectOpenHashMap<Block>();
        try (var reader = new InputStreamReader(Hk3W14SurfaceStates.class.getResourceAsStream(
                "/data/hk3gtl/structures/w14_legacy_surfaces.json"), StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry -> {
                Block block = Hk3StructureBlocks.require(entry.getKey());
                for (var cell : entry.getValue().getAsJsonArray()) states.put(cell.getAsInt(), block);
            });
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return states;
    }
}
