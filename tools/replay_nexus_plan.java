import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;
import com.google.gson.*;
import com.sirin.hk3gtl.common.integration.ae.exact.Hk3ExactPlanner;

/** 离线读取天枢诊断文件，只计算订单，不连接 Minecraft。 */
class ReplayNexusPlan {
    static <V> Map<Integer, V> map(JsonObject data, Function<JsonElement, V> read) {
        var result = new LinkedHashMap<Integer, V>();
        data.entrySet().forEach(entry -> result.put(Integer.valueOf(entry.getKey()), read.apply(entry.getValue())));
        return result;
    }

    static List<Integer> ids(JsonElement array) {
        var ids = new ArrayList<Integer>();
        array.getAsJsonArray().forEach(id -> ids.add(id.getAsInt()));
        return ids;
    }

    public static void main(String[] args) throws IOException {
        JsonObject data;
        try (var in = new InputStreamReader(new GZIPInputStream(Files.newInputStream(Path.of(args[0]))), StandardCharsets.UTF_8)) {
            data = JsonParser.parseReader(in).getAsJsonObject();
        }
        var recipes = new ArrayList<Hk3ExactPlanner.Recipe<Integer, Integer>>();
        for (var row : data.getAsJsonArray("recipes")) {
            var r = row.getAsJsonObject();
            recipes.add(new Hk3ExactPlanner.Recipe<>(recipes.size(), map(r.getAsJsonObject("in"), JsonElement::getAsBigInteger),
                    map(r.getAsJsonObject("out"), JsonElement::getAsBigInteger), r.has("bytes") ? r.get("bytes").getAsBigInteger() : BigInteger.ONE,
                    map(r.getAsJsonObject("setup"), JsonElement::getAsBigInteger)));
        }
        var graph = map(data.getAsJsonObject("graph"), row -> ids(row).stream().map(recipes::get).toList());
        var settings = data.getAsJsonObject("limits");
        var limits = settings == null ? new Hk3ExactPlanner.Limits(32_768, 262_144)
                : new Hk3ExactPlanner.Limits(settings.get("maxNodes").getAsInt(), settings.get("maxEdges").getAsInt());
        var search = settings == null ? new Hk3ExactPlanner.SearchLimits(2048, 16, 32_768) : new Hk3ExactPlanner.SearchLimits(
                settings.get("maxRouteAttempts").getAsInt(), settings.get("maxOrderAttempts").getAsInt(), settings.get("maxSteps").getAsInt());
        var plan = Hk3ExactPlanner.capturedNexus(data.get("target").getAsInt(), map(data.getAsJsonObject("stock"), JsonElement::getAsBigInteger),
                Set.copyOf(ids(data.get("infinite"))), graph, List.of(), data.get("edges").getAsInt(),
                limits, search,
                Set.copyOf(ids(data.get("conditional"))), Set.copyOf(ids(data.get("deferred"))), result -> false, () -> false)
                .solve(data.get("amount").getAsBigInteger(), true);
        var result = plan.result();
        System.out.printf("%s: %s; attempts=%d, patterns=%d, bytes=%s%n", result.status(), result.reason(), plan.routeAttempts(), result.batches().size(), result.logicalBytes());
        var names = data.getAsJsonArray("keys");
        result.missing().forEach((key, amount) -> System.out.printf("%s x %s%n", names.get(key).getAsString(), amount));
    }
}
