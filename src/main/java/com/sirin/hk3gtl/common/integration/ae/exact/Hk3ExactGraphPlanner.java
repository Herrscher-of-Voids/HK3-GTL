package com.sirin.hk3gtl.common.integration.ae.exact;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.sirin.hk3gtl.common.integration.ae.exact.Hk3ExactPlanner.*;

/** 独立的守恒图规划：共享多产物、有限路线与可制种、可按库存承担周转损耗的循环。 */
final class Hk3ExactGraphPlanner<K, R> {
    private static final BigInteger ZERO = BigInteger.ZERO;
    private static final BigInteger MATERIAL_SCALE = BigInteger.valueOf(1_000_000);
    private static final int CAPTURE_REPAIR_ATTEMPTS = 8;
    private final Map<K, BigInteger> targets;
    private final Map<K, BigInteger> inventory;
    private final Set<K> infinite;
    private final Function<K, List<Recipe<K, R>>> lookup;
    private final Limits limits;
    private final SearchLimits search;
    private final BooleanSupplier cancelled;
    private final Predicate<DetailedResult<K, R>> acceptance;
    private Map<K, List<Recipe<K, R>>> choices;
    private Set<K> keys;
    private int edges;
    private int attempts;
    private boolean routeNeedsCycle;
    private final Set<R> routeCycleRecipes = new LinkedHashSet<>();
    private boolean allowSeedCraft;
    private Set<K> probabilitySources = Set.of();
    private Set<K> deferredStock = Set.of();
    private Set<K> inferredChoices;
    private Predicate<Result<K, R>> expandShortage = result -> false;
    private Map<K, BigInteger> quotedStock = Map.of();
    private OrderBudget seedRouteBudget;

    static final class Prepared<K, R> {
        private Graph<K, R> graph;
        private Layout<K, R> firstRoute;
        private Set<K> inferredChoices;
    }

    private record Graph<K, R>(Map<K, List<Recipe<K, R>>> choices, Set<K> keys, int edges) {}

    private static final class Halt extends RuntimeException {
        final Status status;
        Halt(Status status, String reason) { super(reason, null, false, false); this.status = status; }
    }
    private static final class Walk<K, R> {
        final R recipe;
        final Iterator<K> inputs;
        final Iterator<R> coupled;
        Iterator<R> alternatives = Collections.emptyIterator();

        Walk(R recipe, Iterator<K> inputs, Iterator<R> coupled) {
            this.recipe = recipe;
            this.inputs = inputs;
            this.coupled = coupled;
        }

        R next(Route<K, R> route) {
            while (!alternatives.hasNext() && inputs.hasNext()) {
                K input = inputs.next();
                var producers = route.otherProducers().get(input);
                if (producers != null) alternatives = producers.iterator();
                R primary = route.producer().get(input);
                if (primary != null) return primary;
            }
            if (alternatives.hasNext()) return alternatives.next();
            return coupled.hasNext() ? coupled.next() : null;
        }
    }
    private record Route<K, R>(Map<R, Recipe<K, R>> recipes, Map<K, R> producer, Map<K, List<R>> otherProducers,
            boolean hasReturns) {
        Walk<K, R> walk(R id, Map<R, List<R>> dependencies) {
            var extra = dependencies.get(id);
            return new Walk<>(id, recipes.get(id).inputs().keySet().iterator(), extra == null ? Collections.emptyIterator() : extra.iterator());
        }
    }
    private record Groups<R>(List<R> order, Map<R, List<R>> cycles, Map<R, List<R>> feedback) {}
    private record Layout<K, R>(Route<K, R> route, Groups<R> groups, List<K> branching) {}
    private static final class Repair<K> {
        final Map<K, Integer> decision;
        final List<K> branches;
        final Map<K, BigInteger> missing;
        int branch, index = 1, limit = 2;

        Repair(Map<K, Integer> decision, List<K> branches, Map<K, BigInteger> missing) {
            this.decision = Map.copyOf(decision);
            this.branches = branches;
            this.missing = missing;
        }
    }
    private record RepairScope<K>(List<K> branches, boolean exhaustive) {}
    private record Loss(BigInteger tail, BigInteger floor) {}
    private record Proof<K, R>(List<R> order, Map<K, BigInteger> seed, DetailedResult<K, R> startup) {}
    private static final class OrderBudget {
        int left;
        OrderBudget(int left) { this.left = left; }
        void take() { if (left == 0) throw budget("循环启动顺序与制种样板的搜索次数已用完"); left--; }
    }

    Hk3ExactGraphPlanner(Map<K, BigInteger> targets, Map<K, BigInteger> inventory,
            Function<K, List<Recipe<K, R>>> lookup, Limits limits, SearchLimits search, BooleanSupplier cancelled,
            Predicate<DetailedResult<K, R>> acceptance) {
        this(targets, inventory, Set.of(), lookup, limits, search, cancelled, acceptance);
    }

    Hk3ExactGraphPlanner(Map<K, BigInteger> targets, Map<K, BigInteger> inventory, Set<K> infinite,
            Function<K, List<Recipe<K, R>>> lookup, Limits limits, SearchLimits search, BooleanSupplier cancelled,
            Predicate<DetailedResult<K, R>> acceptance) {
        this.targets = new LinkedHashMap<>(targets);
        this.inventory = inventory;
        this.infinite = infinite;
        this.lookup = lookup;
        this.limits = limits;
        this.search = search;
        this.cancelled = cancelled;
        this.acceptance = acceptance;
        if (targets.isEmpty()) throw new IllegalArgumentException("至少需要一个新增目标");
        targets.forEach((key, value) -> {
            if (key == null || value == null || value.signum() <= 0) throw new IllegalArgumentException("目标数量必须为正整数");
        });
    }

    DetailedResult<K, R> plan() {
        return plan(null);
    }

    DetailedResult<K, R> plan(Prepared<K, R> prepared) {
        return plan(prepared, true, false, Set.of());
    }

    DetailedResult<K, R> plan(Prepared<K, R> prepared, boolean keepAcyclicSteps, boolean allowSeedCraft, Set<K> probabilitySources) {
        this.probabilitySources = probabilitySources;
        this.allowSeedCraft = allowSeedCraft;
        return search(keepAcyclicSteps, prepared, () -> {
            if (prepared == null) {
                capture();
            } else if (prepared.graph == null) {
                capture();
                choices = Collections.unmodifiableMap(choices);
                keys = Collections.unmodifiableSet(keys);
                prepared.graph = new Graph<>(choices, keys, edges);
            } else {
                choices = prepared.graph.choices();
                keys = prepared.graph.keys();
                edges = prepared.graph.edges();
            }
        });
    }

    DetailedResult<K, R> planCaptured(Map<K, List<Recipe<K, R>>> captured, Iterable<Recipe<K, R>> multiOutput,
            int edgeCount, Set<K> probabilitySources, Set<K> deferredStock, Predicate<Result<K, R>> expandShortage,
            Prepared<K, R> prepared, boolean quoteProbability) {
        this.probabilitySources = probabilitySources;
        this.deferredStock = deferredStock;
        this.expandShortage = expandShortage;
        inferredChoices = prepared.inferredChoices == null ? new HashSet<>() : prepared.inferredChoices;
        allowSeedCraft = true;
        choices = captured;
        keys = captured.keySet();
        edges = edgeCount;
        var plan = search(false, prepared, () -> {
            if (prepared.graph != null) return;
            indexByproducts(multiOutput, new LinkedHashMap<>(), true);
            prepared.inferredChoices = inferredChoices;
            prepared.graph = new Graph<>(choices, keys, edges);
        });
        if (!quoteProbability || !incompleteProbabilityPlan(plan)) return plan;
        var first = plan;
        quotedStock = new LinkedHashMap<>();
        do {
            if (attempts >= search.maxRouteAttempts()) return budgetPreview(plan, "概率前置规划超过路线预算");
            plan.result().missing().forEach((key, amount) -> quotedStock.put(key, stock(key).add(amount)));
            plan = search(false, prepared, () -> {});
        } while (incompleteProbabilityPlan(plan));
        var result = plan.result();
        if (!result.successful() && result.status() != Status.MISSING_INPUT) return plan;
        Map<K, BigInteger> needs = new LinkedHashMap<>();
        boolean completeRoute = result.successful() || !result.leafDemand().isEmpty();
        for (var entry : quotedStock.entrySet()) {
            K key = entry.getKey();
            BigInteger required = completeRoute ? result.stockUsed().getOrDefault(key, ZERO) : entry.getValue();
            add(needs, key, required.subtract(inventory.getOrDefault(key, ZERO)).max(ZERO));
        }
        result.missing().forEach((key, amount) -> add(needs, key, amount));
        if (needs.isEmpty()) return first;
        // 报价只交出缺口。机器实物入网后，主单用真实库存重新规划。
        return new DetailedResult<>(result(Status.MISSING_INPUT, "等待制种与生产原料", Map.of(), Map.of(), Map.of(),
                needs, Map.of(), result.logicalBytes()), List.of(), first.seedRequired(), true, attempts,
                plan.cycleRecipes().isEmpty() ? first.cycleRecipes() : plan.cycleRecipes());
    }

    private DetailedResult<K, R> search(boolean keepAcyclicSteps, Prepared<K, R> prepared, Runnable prepare) {
        try {
            prepare.run();
            Map<K, Integer> decision = new LinkedHashMap<>();
            int focusLimit = search.maxRouteAttempts();
            if (seedRouteBudget != null) focusLimit = Math.min(focusLimit, seedRouteBudget.left + 1);
            boolean repairing = (inferredChoices != null || seedRouteBudget != null) && focusLimit >= 4;
            Map<Map<K, Integer>, Set<K>> tried = repairing ? new HashMap<>() : Map.of();
            int repairUntil = (attempts + focusLimit) / 2;
            var repairs = new ArrayDeque<Repair<K>>();
            boolean completeRepairs = repairing && inferredChoices != null;
            Set<K> coupled = new HashSet<>(probabilitySources);
            if (completeRepairs) for (var options : choices.values()) for (var option : options) {
                if (option.outputs().size() > 1) coupled.addAll(option.outputs().keySet());
            }
            DetailedResult<K, R> firstMissing = null, firstUnsupported = null, firstBudget = null, firstRejected = null;
            DetailedResult<K, R> expandable = null, last = null;
            int expandAt = Integer.MAX_VALUE;
            while (true) {
                check();
                routeNeedsCycle = false;
                routeCycleRecipes.clear();
                boolean firstRoute = decision.isEmpty() && prepared != null;
                var layout = firstRoute ? prepared.firstRoute : null;
                List<K> branching = layout == null ? new ArrayList<>() : layout.branching();
                Route<K, R> route = null;
                Halt selectionFailure = null;
                try {
                    route = layout == null ? select(decision, branching) : layout.route();
                } catch (Halt failure) {
                    if (failure.status == Status.CANCELLED) throw failure;
                    selectionFailure = failure;
                }
                // 换掉上游样板后，已不再进入的分支不能算作新路线。
                if (!tried.isEmpty() && !decision.isEmpty()) decision.keySet().retainAll(new HashSet<>(branching));
                Set<K> inactive = tried.get(decision);
                if (inactive == null) {
                    if (attempts >= search.maxRouteAttempts()) {
                        if (expandable != null) return withAttempts(expandable);
                        return budgetPreview(firstMissing == null ? last : firstMissing, "候选路线搜索已达上限");
                    }
                    if (seedRouteBudget != null && attempts > 0) seedRouteBudget.take();
                    attempts++;
                    DetailedResult<K, R> result;
                    try {
                        if (selectionFailure != null) throw selectionFailure;
                        var groups = layout == null ? groups(route) : layout.groups();
                        if (firstRoute && layout == null) prepared.firstRoute = new Layout<>(route, groups, branching);
                        result = solve(route, groups, keepAcyclicSteps);
                    } catch (Halt failure) {
                        if (failure.status == Status.CANCELLED) throw failure;
                        result = failed(failure.status, failure.getMessage());
                    }
                    if (result.result().successful()) {
                        boolean accepted = acceptance.test(result);
                        check();
                        if (accepted) return result;
                        result = failed(Status.REJECTED, "库存可行路线均未通过调用方接纳条件");
                    }
                    last = result;
                    var status = result.result().status();
                    var missing = result.result().missing();
                    if (status == Status.MISSING_INPUT) {
                        if (!Collections.disjoint(missing.keySet(), deferredStock)) return result;
                        if (expandable == null && expandShortage.test(result.result())) {
                            if (!repairing) return result;
                            expandable = result;
                            expandAt = attempts + CAPTURE_REPAIR_ATTEMPTS;
                        }
                        // 共同缺口只用于剪枝；确认页需要这条路线扣完库存后的整张缺料单。
                        if ((firstMissing == null || firstMissing.result().leafDemand().isEmpty()) && expandable == null
                                && inferredChoices != null && repairing && !branching.isEmpty()
                                && !result.result().leafDemand().isEmpty()
                                && (hasSharedShortage(prepared.firstRoute, coupled) || hasAlternativeShortage(missing.keySet(), coupled)))
                            return result;
                        if (betterMissing(result, firstMissing)) firstMissing = result;
                    }
                    if (status == Status.BUDGET_EXCEEDED && firstBudget == null) firstBudget = result;
                    if (status == Status.UNSUPPORTED && firstUnsupported == null) firstUnsupported = result;
                    if (status == Status.REJECTED && firstRejected == null) firstRejected = result;
                    inactive = Set.of();
                    if (status == Status.MISSING_INPUT && !result.result().leafDemand().isEmpty()) {
                        inactive = new HashSet<>();
                        var batches = result.result().batches();
                        for (K key : branching) {
                            R producer = route.producer().get(key);
                            if (producer == null || !batches.containsKey(producer)) inactive.add(key);
                        }
                    }
                    if (repairing) {
                        tried.put(Map.copyOf(decision), inactive);
                        boolean ordinary = status == Status.MISSING_INPUT && !result.result().leafDemand().isEmpty()
                                && !result.orderedExecutionRequired();
                        completeRepairs &= ordinary;
                        if ((attempts < repairUntil || completeRepairs && expandable == null)
                                && (status == Status.MISSING_INPUT || !result.cycleRecipes().isEmpty())) {
                            var scope = repairBranches(result, route, branching, decision.keySet(), ordinary && inferredChoices != null, coupled);
                            completeRepairs &= scope.exhaustive();
                            var related = scope.branches();
                            if (!related.isEmpty()) {
                                var parent = repairs.peekFirst();
                                var repair = new Repair<>(decision, related, missing);
                                if (parent == null || improvesMissing(missing, parent.missing)) repairs.addFirst(repair);
                                else repairs.addLast(repair);
                            }
                        }
                    }
                }
                if (repairing) {
                    if (attempts < expandAt && (attempts < repairUntil || completeRepairs && expandable == null)) {
                        var next = nextRepair(repairs, tried);
                        if (next != null) {
                            decision = next;
                            continue;
                        }
                    }
                    if (expandable != null) return withAttempts(expandable);
                    if (completeRepairs) return withAttempts(firstMissing);
                    repairing = false;
                    repairs.clear();
                    decision.clear();
                    continue;
                }
                if (!advance(decision, branching, inactive)) break;
            }
            if (firstBudget != null) return budgetPreview(firstMissing == null ? firstBudget : firstMissing,
                    firstBudget.result().reason());
            var chosen = firstRejected != null ? (firstUnsupported == null ? firstRejected : firstUnsupported)
                    : (firstMissing == null ? firstUnsupported : firstMissing);
            return withAttempts(chosen);
        } catch (Halt failure) { return failed(failure.status, failure.getMessage()); }
    }

    // 各备选样板都需要的数量才向下累加。副产物、概率供料和未展开的库存均按免费供应估计。
    private boolean hasSharedShortage(Layout<K, R> layout, Set<K> coupled) {
        if (layout == null) return false;
        Map<K, BigInteger> demand = new LinkedHashMap<>(targets);
        for (R id : layout.groups().order()) {
            check();
            if (layout.groups().cycles().containsKey(id)) continue;
            var recipe = layout.route().recipes().get(id);
            if (recipe.outputs().size() != 1) continue;
            K output = recipe.outputs().keySet().iterator().next();
            var needed = demand.remove(output);
            if (needed == null || coupled.contains(output) || deferredStock.contains(output)) continue;
            if (!targets.containsKey(output)) needed = needed.subtract(available(output, needed));
            if (needed.signum() <= 0) continue;
            var options = candidates(output);
            for (K key : recipe.inputs().keySet()) {
                if (key.equals(output) || coupled.contains(key) || infinite.contains(key) || deferredStock.contains(key)) continue;
                BigInteger least = null;
                for (var option : options) {
                    var count = option.inputs().get(key);
                    var batch = option.inputBatchSizes().getOrDefault(key, BigInteger.ONE);
                    if (count == null || batch.signum() == 0) { least = ZERO; break; }
                    // 允许混用不同批量的样板，按单位产出的最低耗料计算下界。
                    var amount = ceil(needed.multiply(count), option.outputs().get(output).multiply(batch));
                    least = least == null ? amount : least.min(amount);
                }
                if (least != null) add(demand, key, least);
            }
        }
        for (var entry : demand.entrySet()) {
            K key = entry.getKey();
            if (!coupled.contains(key) && !deferredStock.contains(key) && candidates(key).isEmpty()
                    && available(key, entry.getValue()).compareTo(entry.getValue()) < 0) return true;
        }
        return false;
    }

    // 把各样板的投入折算成同一种基础材料；副产物、未展开材料与尚未算到的循环依赖按免费供应估计。
    private boolean hasAlternativeShortage(Set<K> shortages, Set<K> coupled) {
        Set<K> seen = new HashSet<>(coupled);
        seen.addAll(deferredStock);
        seen.addAll(infinite);
        var materials = shortages.stream().filter(key -> !seen.contains(key) && candidates(key).isEmpty()).toList();
        if (materials.isEmpty()) return false;

        List<K> order = new ArrayList<>();
        var pending = new ArrayDeque<Map.Entry<K, Iterator<K>>>();
        for (K target : targets.keySet()) {
            if (!seen.add(target)) continue;
            pending.push(costInputs(target));
            while (!pending.isEmpty()) {
                check();
                var frame = pending.peek();
                if (frame.getValue().hasNext()) {
                    K input = frame.getValue().next();
                    if (seen.add(input) && !candidates(input).isEmpty()) pending.push(costInputs(input));
                } else order.add(pending.pop().getKey());
            }
        }
        for (K material : materials) {
            if (!seen.contains(material)) continue;
            Map<K, BigInteger> cost = new HashMap<>();
            cost.put(material, MATERIAL_SCALE);
            var credit = stock(material).multiply(MATERIAL_SCALE);
            for (K output : order) {
                check();
                BigInteger least = null;
                for (var recipe : candidates(output)) {
                    var inputCost = ZERO;
                    for (var input : recipe.inputs().entrySet()) {
                        var price = cost.get(input.getKey());
                        if (price == null) continue;
                        var batch = recipe.inputBatchSizes().getOrDefault(input.getKey(), BigInteger.ONE);
                        if (batch.signum() > 0) inputCost = inputCost.add(price.multiply(input.getValue()).divide(batch));
                    }
                    var unitCost = inputCost.divide(recipe.outputs().get(output));
                    least = least == null ? unitCost : least.min(unitCost);
                    if (least.signum() == 0) break;
                }
                if (least.signum() == 0) continue;
                cost.put(output, least);
                credit = credit.add(stock(output).multiply(least));
            }
            var needed = ZERO;
            for (var target : targets.entrySet())
                needed = needed.add(target.getValue().multiply(cost.getOrDefault(target.getKey(), ZERO)));
            if (needed.compareTo(credit) > 0) return true;
        }
        return false;
    }

    private Map.Entry<K, Iterator<K>> costInputs(K output) {
        return Map.entry(output, candidates(output).stream().flatMap(recipe -> recipe.inputs().keySet().stream()).iterator());
    }

    private boolean improvesMissing(Map<K, BigInteger> missing, Map<K, BigInteger> previous) {
        return !missing.isEmpty() && (previous.isEmpty() || missing.size() < previous.size()
                || !missing.equals(previous) && missing.keySet().equals(previous.keySet())
                && missing.entrySet().stream().allMatch(entry -> entry.getValue().compareTo(previous.get(entry.getKey())) <= 0));
    }

    private DetailedResult<K, R> withAttempts(DetailedResult<K, R> plan) {
        return new DetailedResult<>(plan.result(), plan.execution(), plan.seedRequired(),
                plan.orderedExecutionRequired(), attempts, plan.cycleRecipes());
    }

    private DetailedResult<K, R> budgetPreview(DetailedResult<K, R> preview, String reason) {
        var detail = preview.result();
        return new DetailedResult<>(result(Status.BUDGET_EXCEEDED, reason, detail.batches(), detail.stockUsed(),
                detail.leafDemand(), detail.missing(), detail.surplus(), detail.logicalBytes()),
                List.of(), preview.seedRequired(), preview.orderedExecutionRequired(), attempts, preview.cycleRecipes());
    }

    private boolean incompleteProbabilityPlan(DetailedResult<K, R> plan) {
        return plan.result().status() == Status.MISSING_INPUT && plan.orderedExecutionRequired()
                && plan.result().leafDemand().isEmpty() && probabilityCanSupply(plan)
                && Collections.disjoint(plan.result().missing().keySet(), deferredStock);
    }

    private boolean betterMissing(DetailedResult<K, R> candidate, DetailedResult<K, R> current) {
        if (current == null) return true;
        boolean candidateProbability = probabilityCanSupply(candidate), currentProbability = probabilityCanSupply(current);
        if (candidateProbability != currentProbability) return candidateProbability;
        if (candidate.result().leafDemand().isEmpty() != current.result().leafDemand().isEmpty())
            return !candidate.result().leafDemand().isEmpty();
        boolean hasBatches = !candidate.result().batches().isEmpty();
        if (hasBatches != !current.result().batches().isEmpty()) return hasBatches;
        if (inferredChoices == null) return false;
        var needs = candidate.result().missing();
        var previous = current.result().missing();
        if (needs.size() != previous.size()) return needs.size() < previous.size();
        if (needs.keySet().equals(previous.keySet())) {
            boolean smaller = false, larger = false;
            for (var shortage : needs.entrySet()) {
                int comparison = shortage.getValue().compareTo(previous.get(shortage.getKey()));
                smaller |= comparison < 0;
                larger |= comparison > 0;
                if (smaller && larger) break;
            }
            if (smaller != larger) return smaller;
        }
        return candidate.result().logicalBytes().compareTo(current.result().logicalBytes()) < 0;
    }

    private RepairScope<K> repairBranches(DetailedResult<K, R> failed, Route<K, R> route, List<K> branching,
            Set<K> fixed, boolean ordinary, Set<K> coupled) {
        var branchKeys = new HashSet<>(branching);
        branchKeys.removeAll(fixed);
        var result = failed.result();
        var cycles = new HashSet<>(failed.cycleRecipes());
        Map<K, List<Recipe<K, R>>> consumers = new HashMap<>();
        for (var recipe : route.recipes().values()) {
            if (!result.batches().containsKey(recipe.id()) && !cycles.contains(recipe.id())) continue;
            for (K input : recipe.inputs().keySet()) consumers.computeIfAbsent(input, key -> new ArrayList<>()).add(recipe);
        }
        Set<K> missing = result.missing().keySet();
        boolean exhaustive = false;
        if (ordinary) {
            // 副产物或概率供料可能减少本支及其下层的消耗，不能以这些缺口排除其他路线。
            var uncertain = new HashSet<>(coupled);
            var pending = new ArrayDeque<>(coupled);
            while (!pending.isEmpty()) {
                check();
                R id = route.producer().get(pending.removeFirst());
                if (id == null || !result.batches().containsKey(id)) continue;
                for (K input : route.recipes().get(id).inputs().keySet())
                    if (uncertain.add(input)) pending.addLast(input);
            }
            for (K key : missing) if (!uncertain.contains(key)) {
                missing = Set.of(key);
                exhaustive = true;
                break;
            }
        }
        if (branchKeys.isEmpty()) return new RepairScope<>(List.of(), exhaustive);
        var pending = new ArrayDeque<>(missing);
        var seen = new HashSet<>(missing);
        for (R id : failed.cycleRecipes()) {
            var recipe = route.recipes().get(id);
            for (K output : recipe.outputs().keySet())
                if (recipe.produces(output) && seen.add(output)) pending.addLast(output);
        }
        List<K> related = new ArrayList<>();
        while (!pending.isEmpty()) {
            check();
            K key = pending.removeFirst();
            if (branchKeys.contains(key)) related.add(key);
            for (var recipe : consumers.getOrDefault(key, List.of())) for (K output : recipe.outputs().keySet())
                if (recipe.id().equals(route.producer().get(output)) && seen.add(output)) pending.addLast(output);
        }
        return new RepairScope<>(related, exhaustive);
    }

    private Map<K, Integer> nextRepair(ArrayDeque<Repair<K>> repairs, Map<Map<K, Integer>, Set<K>> tried) {
        while (!repairs.isEmpty()) {
            check();
            var repair = repairs.peek();
            if (repair.index == repair.limit) {
                repairs.pop();
                continue;
            }
            K key = repair.branches.get(repair.branch++);
            int index = repair.index;
            int count = pathCount(key, candidates(key).size());
            repair.limit = Math.max(repair.limit, count);
            if (repair.branch == repair.branches.size()) {
                repair.branch = 0;
                repair.index++;
            }
            if (index >= count) continue;
            var next = new LinkedHashMap<>(repair.decision);
            next.put(key, index);
            if (!tried.containsKey(next)) return next;
        }
        return null;
    }

    private boolean probabilityCanSupply(DetailedResult<K, R> plan) {
        return !probabilitySources.isEmpty() && !plan.result().missing().isEmpty()
                && probabilitySources.containsAll(plan.result().missing().keySet());
    }

    private void capture() {
        choices = new LinkedHashMap<>();
        keys = new HashSet<>();
        Map<R, Recipe<K, R>> definitions = new LinkedHashMap<>();
        Map<K, Set<R>> indexedIds = new LinkedHashMap<>();
        ArrayDeque<K> pending = new ArrayDeque<>(targets.keySet());
        Set<K> queued = new HashSet<>(targets.keySet());
        while (!pending.isEmpty()) {
            check();
            K key = pending.removeFirst();
            keys.add(key);
            var found = lookup.apply(key);
            if (found == null) throw unsupported("配方来源无效");
            if (found.size() > limits.maxNodes()) throw budget("单资源候选数量超过图预算");
            if (keys.size() > limits.maxNodes()) throw budget("目标闭包资源数超过图预算");
            if (found.isEmpty()) continue;
            List<Recipe<K, R>> candidates = new ArrayList<>(found.size());
            Set<R> candidateIds = found.size() == 1 ? null : new HashSet<>();
            choices.put(key, candidates);
            if (candidateIds != null) indexedIds.put(key, candidateIds);
            for (var recipe : found) {
                check();
                if (!recipe.outputs().containsKey(key)) throw unsupported("配方未产出对应需求");
                if (!recipe.produces(key)) continue;
                var old = definitions.putIfAbsent(recipe.id(), recipe);
                if (old != null && !old.equals(recipe)) throw unsupported("同一配方身份对应了不同定义");
                if (candidateIds == null || candidateIds.add(recipe.id())) candidates.add(recipe);
                if (old != null) continue;
                if (definitions.size() > limits.maxNodes()) throw budget("候选样板数量超过图预算");
                int added = recipe.inputs().size() + recipe.outputs().size();
                if (added > limits.maxEdges() - edges) throw budget("候选输入输出边超过图预算");
                edges += added;
                keys.addAll(recipe.inputs().keySet());
                keys.addAll(recipe.outputs().keySet());
                if (keys.size() > limits.maxNodes()) throw budget("目标闭包资源数超过图预算");
                for (K input : recipe.inputs().keySet()) if (queued.add(input)) pending.addLast(input);
            }
        }
        indexByproducts(definitions.values(), indexedIds, false);
    }

    // 部分 AE 索引只登记主产物；保留原候选顺序，再补副产物。
    private void indexByproducts(Iterable<Recipe<K, R>> recipes, Map<K, Set<R>> indexedIds, boolean captured) {
        for (var recipe : recipes) {
            check();
            if (recipe.outputs().size() == 1) continue;
            for (K output : recipe.outputs().keySet()) {
                if (!recipe.produces(output)) continue;
                var candidates = choices.get(output);
                if (captured && candidates == null) continue;
                if (candidates == null || candidates.isEmpty()) {
                    List<Recipe<K, R>> first = new ArrayList<>(1);
                    first.add(recipe);
                    choices.put(output, first);
                    if (captured) inferredChoices.add(output);
                    if (!captured && keys.size() > limits.maxNodes()) throw budget("目标闭包资源数超过图预算");
                    continue;
                }
                if (candidates.get(0).id().equals(recipe.id())) continue;
                var ids = indexedIds.computeIfAbsent(output, key -> {
                    Set<R> known = new HashSet<>();
                    for (var candidate : candidates) known.add(candidate.id());
                    return known;
                });
                if (ids.add(recipe.id())) candidates.add(recipe);
            }
        }
    }

    private List<Recipe<K, R>> candidates(K key) {
        return seedRouteBudget == null ? choices.getOrDefault(key, List.of()) : choices.computeIfAbsent(key, lookup);
    }

    private boolean hasIndexedRoute(K key) {
        return inferredChoices != null && !inferredChoices.contains(key)
                && !choices.getOrDefault(key, List.of()).isEmpty();
    }

    private Route<K, R> select(Map<K, Integer> decision, List<K> branching) {
        Map<R, Recipe<K, R>> selected = new LinkedHashMap<>();
        Map<K, R> producer = new LinkedHashMap<>();
        Map<K, List<R>> otherProducers = new java.util.HashMap<>();
        boolean hasReturns = false;
        Set<K> queued = new HashSet<>(targets.keySet());
        ArrayDeque<K> pending = new ArrayDeque<>(targets.keySet());
        while (!pending.isEmpty()) {
            check();
            K key = pending.removeFirst();
            if (infinite.contains(key) && !targets.containsKey(key)) continue;
            R incumbent = producer.get(key);
            if (incumbent != null && !hasIndexedRoute(key)) continue;
            var candidates = candidates(key);
            if (candidates.isEmpty()) continue;
            int paths = pathCount(key, candidates.size());
            if (paths > 1) branching.add(key);
            int index = decision.getOrDefault(key, 0);
            if (index == candidates.size()) continue;
            var recipe = candidates.get(index);
            if (incumbent != null) producer.put(key, recipe.id());
            if (selected.putIfAbsent(recipe.id(), recipe) != null) continue;
            for (K output : recipe.outputs().keySet()) {
                if (!recipe.produces(output)) {
                    hasReturns = true;
                    continue;
                }
                if (deferredStock.contains(output) && !recipe.inputs().containsKey(output)) continue;
                R previous = producer.putIfAbsent(output, recipe.id());
                if (previous != null && !previous.equals(recipe.id()) && !hasIndexedRoute(output))
                    otherProducers.computeIfAbsent(output, k -> new ArrayList<>()).add(recipe.id());
            }
            for (K input : recipe.inputs().keySet()) if (queued.add(input)) pending.addLast(input);
        }
        for (K target : targets.keySet()) if (!producer.containsKey(target)) throw unsupported("新增目标没有生产路线");
        return new Route<>(selected, producer, otherProducers, hasReturns);
    }

    private int pathCount(K key, int recipes) {
        // 另一路从库存取料，缺口只能由已确认的概率机器实际补齐。
        return probabilitySources.contains(key) && !targets.containsKey(key) ? recipes + 1 : recipes;
    }

    private boolean advance(Map<K, Integer> decision, List<K> branching, Set<K> inactive) {
        for (int index = branching.size() - 1; index >= 0; index--) {
            K key = branching.get(index);
            var candidates = choices.get(key);
            int next = decision.getOrDefault(key, 0) + 1;
            // 没有开工的单产物样板，换成另一张单产物样板也不会补上当前缺口。
            if (inactive.contains(key)
                    && candidates.stream().allMatch(recipe -> recipe.outputs().size() == 1)) continue;
            if (next < pathCount(key, candidates.size())) {
                decision.put(key, next);
                Set<K> prefix = new HashSet<>(branching.subList(0, index + 1));
                decision.keySet().removeIf(previous -> !prefix.contains(previous));
                return true;
            }
            decision.remove(key);
        }
        return false;
    }

    private DetailedResult<K, R> solve(Route<K, R> route, Groups<R> groups, boolean keepAcyclicSteps) {
        boolean hasCycles = !groups.cycles().isEmpty();
        if (hasCycles && targets.size() == 1) {
            var target = targets.entrySet().iterator().next();
            var recipe = route.recipes().get(route.producer().get(target.getKey()));
            if (Collections.disjoint(recipe.inputs().keySet(), recipe.outputs().keySet())) {
                var count = ceil(target.getValue(), recipe.outputs().get(target.getKey()));
                if (recipe.inputs().entrySet().stream().allMatch(input -> {
                    var needed = recipe.inputNeeded(input, count, false);
                    return available(input.getKey(), needed).equals(needed);
                })) {
                    Map<K, R> producer = new java.util.HashMap<>();
                    recipe.outputs().keySet().forEach(key -> producer.put(key, recipe.id()));
                    var direct = new Route<>(Map.of(recipe.id(), recipe), producer, Map.of(), false);
                    return solve(direct, new Groups<>(List.of(recipe.id()), Map.of(), Map.of()), keepAcyclicSteps);
                }
            }
        }
        if (seedRouteBudget != null && hasCycles) throw unsupported("制种路线包含循环");
        boolean keepSteps = keepAcyclicSteps || hasCycles || route.hasReturns();
        Map<K, BigInteger> demand = new LinkedHashMap<>(targets), stock = new LinkedHashMap<>();
        Map<K, BigInteger> templates = new LinkedHashMap<>();
        Map<K, BigInteger> seeds = new LinkedHashMap<>(), surplus = new LinkedHashMap<>();
        Map<R, BigInteger> batches = new LinkedHashMap<>();
        List<Step<R>> execution = keepSteps ? new ArrayList<>() : List.of();
        BigInteger bytes = ZERO;
        int certificateSize = 0;
        boolean ordered = false;
        for (R id : groups.order()) {
            check();
            List<R> group = hasCycles ? groups.cycles().get(id) : null;
            boolean cyclic = group != null;
            var selected = route.recipes().get(id);
            Map<K, BigInteger> net = cyclic ? new LinkedHashMap<>() : selected.outputs();
            Set<K> outputs = cyclic ? new LinkedHashSet<>() : net.keySet();
            if (cyclic) {
                Set<K> inputs = new HashSet<>();
                for (R member : group) {
                    var recipe = route.recipes().get(member);
                    inputs.addAll(recipe.inputs().keySet());
                    for (K key : recipe.outputs().keySet()) if (recipe.produces(key)) outputs.add(key);
                }
                if (inferredChoices != null || !route.otherProducers().isEmpty()) {
                    Set<R> members = new HashSet<>(group);
                    outputs.removeIf(key -> !members.contains(route.producer().get(key))
                            && (!inputs.contains(key) || hasIndexedRoute(key) || deferredStock.contains(key)));
                }
                for (R member : group) {
                    var recipe = route.recipes().get(member);
                    recipe.outputs().forEach((key, count) -> {
                        if (outputs.contains(key)) net.merge(key, count, BigInteger::add);
                    });
                    for (var input : recipe.inputs().entrySet()) {
                        if (outputs.contains(input.getKey()))
                            net.merge(input.getKey(), input.getValue().negate(), BigInteger::add);
                    }
                }
            }
            BigInteger rounds = ZERO;
            boolean productionNeeded = false;
            for (K key : outputs) {
                if (!cyclic && !id.equals(route.producer().get(key))) continue;
                BigInteger needed = demand.get(key);
                if (needed == null) continue;
                BigInteger used = targets.containsKey(key) ? ZERO : available(key, needed);
                if (used.signum() > 0) stock.put(key, used);
                if (needed.compareTo(used) > 0) {
                    productionNeeded = true;
                    if (!cyclic) rounds = rounds.max(ceil(needed.subtract(used), net.get(key)));
                }
            }
            if (!productionNeeded) {
                for (K key : outputs) if (cyclic || id.equals(route.producer().get(key))) demand.remove(key);
                continue;
            }
            List<R> order = group;
            List<Step<R>> starts = List.of();
            Map<K, BigInteger> made = Map.of();
            Map<K, Loss> losses = Map.of();
            if (cyclic) {
                for (R member : group) {
                    var feedback = groups.feedback().get(member);
                    if (feedback != null) routeCycleRecipes.addAll(feedback);
                }
                Map<K, BigInteger> minimum = new LinkedHashMap<>();
                routeNeedsCycle = true;
                for (K key : outputs) minimum.put(key, demand.getOrDefault(key, ZERO)
                        .compareTo(stock.getOrDefault(key, ZERO)) > 0 ? BigInteger.ONE : ZERO);
                boolean rebalance = outputs.stream().anyMatch(key -> net.get(key).compareTo(minimum.get(key)) < 0)
                        && !canFundLosses(group, net, minimum, demand, stock);
                var orderBudget = new OrderBudget(search.maxOrderAttempts() - 1);
                Proof<K, R> proof;
                Map<K, BigInteger> required;
                while (true) {
                    if (rebalance) group = balance(group, route, net, outputs, minimum, search.maxSteps() - certificateSize);
                    if (net.values().stream().anyMatch(amount -> amount.signum() < 0)) {
                        rounds = requiredRounds(net, demand, stock, made);
                        if (rounds.signum() == 0) {
                            Map<K, BigInteger> shortfall = new LinkedHashMap<>();
                            for (K key : outputs) add(shortfall, key, demand.getOrDefault(key, ZERO).subtract(stock.getOrDefault(key, ZERO)));
                            return missingCycle("循环不能补充自身净消耗的周转料",
                                    batches, stock, shortfall, surplus, bytes, Map.of());
                        }
                        losses = losses(net, demand, rounds);
                    } else losses = Map.of();
                    required = requiredStock(group, route.recipes(), outputs, losses);
                    boolean stockOnly = !rebalance && group.size() > 1 && !coversLosses(losses.keySet(), required);
                    proof = prove(group, route, outputs, losses, required, orderBudget, stockOnly);
                    if (proof != null || !stockOnly) break;
                    rebalance = true;
                }
                if (proof == null) {
                    return missingCycle(losses.isEmpty() ? "循环缺少启动种子" : "循环周转料不足",
                            batches, stock, missingSeed(required), surplus, bytes, required);
                }
                if (proof.startup() != null) {
                    var startup = proof.startup().result();
                    if (!startup.successful()) return missingCycle("制种样板缺少概率原料",
                            batches, stock, startup.missing(), surplus, bytes, proof.seed());
                    starts = proof.startup().execution();
                    made = missingSeed(proof.seed());
                    for (var extra : startup.surplus().entrySet()) {
                        if (outputs.contains(extra.getKey())) add(made, extra.getKey(), extra.getValue());
                        else add(surplus, extra.getKey(), extra.getValue());
                    }
                    startup.batches().forEach((part, count) -> add(batches, part, count));
                    startup.stockUsed().forEach((key, count) -> add(demand, key, count));
                    bytes = bytes.add(startup.logicalBytes());
                }
                for (var seed : proof.seed().entrySet()) {
                    K key = seed.getKey();
                    BigInteger fromStock = seed.getValue().subtract(made.getOrDefault(key, ZERO)).max(ZERO);
                    if (fromStock.signum() > 0) {
                        stock.merge(key, fromStock, BigInteger::max);
                        seeds.merge(key, fromStock, BigInteger::add);
                    }
                }
                order = proof.order();
                ordered = true;
                if (losses.isEmpty()) rounds = requiredRounds(net, demand, stock, made);
            }
            if (rounds.signum() <= 0 && starts.isEmpty()) throw unsupported("执行单元没有可证明的新增需求");
            int parts = cyclic ? group.size() : 1;
            certificateSize += (rounds.signum() > 0 ? parts : 0) + starts.size();
            if (certificateSize > search.maxSteps()) throw budget("压缩执行程序超过样板条目预算");
            if (keepSteps) {
                if (rounds.signum() > 0) execution.add(new Step<>(cyclic ? order : List.of(id), rounds));
                for (int i = starts.size() - 1; i >= 0; i--) execution.add(starts.get(i));
            }
            var returns = route.hasReturns() && rounds.signum() > 0
                    ? carryReturns(cyclic ? order : List.of(id), route, cyclic ? outputs : Set.of(), rounds, demand, surplus) : Set.<K>of();
            if (!returns.isEmpty()) ordered = true;
            if (rounds.signum() > 0) for (int part = 0; part < parts; part++) {
                R member = cyclic ? group.get(part) : id;
                var recipe = route.recipes().get(member);
                batches.merge(member, rounds, BigInteger::add);
                bytes = bytes.add(recipe.logicalBytesPerBatch().multiply(rounds));
                for (var input : recipe.inputs().entrySet())
                    if ((!cyclic || !outputs.contains(input.getKey())) && !returns.contains(input.getKey()))
                        recipe.addDemand(demand, templates, input, rounds, cyclic);
                if (route.otherProducers().isEmpty() && (inferredChoices == null || recipe.outputs().size() == 1)) continue;
                for (var output : recipe.outputs().entrySet()) {
                    K key = output.getKey();
                    if (returns.contains(key) || (cyclic ? outputs.contains(key) : id.equals(route.producer().get(key)))) continue;
                    var produced = output.getValue().multiply(rounds);
                    // 副产物的余量不替代独立生产路线或现有库存。
                    if (hasIndexedRoute(key) || deferredStock.contains(key)) {
                        add(surplus, key, produced);
                        continue;
                    }
                    var used = produced.min(demand.getOrDefault(key, ZERO));
                    if (used.signum() > 0) demand.compute(key, (k, needed) -> needed.equals(used) ? null : needed.subtract(used));
                    add(surplus, key, produced.subtract(used));
                }
            }
            for (K key : outputs) {
                if (!cyclic && !id.equals(route.producer().get(key))) continue;
                var needed = demand.remove(key);
                add(surplus, key, stock.getOrDefault(key, ZERO).add(made.getOrDefault(key, ZERO)).add(net.get(key).multiply(rounds))
                        .subtract(needed == null ? ZERO : needed));
            }
        }
        Map<K, BigInteger> missing = new LinkedHashMap<>();
        for (var entry : demand.entrySet()) {
            check();
            BigInteger used = available(entry.getKey(), entry.getValue());
            add(stock, entry.getKey(), used);
            add(missing, entry.getKey(), entry.getValue().subtract(used));
        }
        if (keepSteps) Collections.reverse(execution);
        return new DetailedResult<>(result(missing.isEmpty() ? Status.SUCCESS : Status.MISSING_INPUT,
                missing.isEmpty() ? "守恒规划与压缩执行顺序已证明" : ROUTE_SHORTAGE,
                batches, stock, demand, missing, surplus, bytes), execution, seeds, ordered, attempts,
                List.copyOf(routeCycleRecipes));
    }

    private Set<K> carryReturns(List<R> order, Route<K, R> route, Set<K> internal, BigInteger rounds,
            Map<K, BigInteger> demand, Map<K, BigInteger> surplus) {
        Map<K, BigInteger> balance = new LinkedHashMap<>();
        for (R id : order) {
            var recipe = route.recipes().get(id);
            for (K key : recipe.outputs().keySet())
                if (!internal.contains(key) && !recipe.produces(key)) balance.putIfAbsent(key, ZERO);
        }
        if (balance.isEmpty()) return Set.of();
        Map<K, BigInteger> seed = new LinkedHashMap<>();
        for (R id : order) {
            var recipe = route.recipes().get(id);
            recipe.inputs().forEach((key, amount) -> {
                if (balance.containsKey(key)) {
                    var remaining = balance.merge(key, amount.negate(), BigInteger::add);
                    seed.merge(key, remaining.negate(), BigInteger::max);
                }
            });
            recipe.outputs().forEach((key, amount) -> {
                if (balance.containsKey(key)) balance.merge(key, amount, BigInteger::add);
            });
        }
        // 周转件只需满足批内最大投入及最后一批前的累计损耗。
        balance.forEach((key, gain) -> {
            var loss = gain.negate();
            var required = seed.get(key).max(ZERO).add(loss.max(ZERO).multiply(rounds.subtract(BigInteger.ONE)));
            var netDemand = demand.getOrDefault(key, ZERO).add(loss.multiply(rounds));
            var supplied = netDemand.max(required);
            demand.put(key, supplied);
            add(surplus, key, supplied.subtract(netDemand));
        });
        return balance.keySet();
    }

    private DetailedResult<K, R> missingCycle(String reason, Map<R, BigInteger> batches, Map<K, BigInteger> stock,
            Map<K, BigInteger> missing, Map<K, BigInteger> surplus, BigInteger bytes, Map<K, BigInteger> seed) {
        return new DetailedResult<>(result(Status.MISSING_INPUT, reason, batches, stock, Map.of(), missing, surplus, bytes),
                List.of(), seed, true, attempts, List.copyOf(routeCycleRecipes));
    }

    private BigInteger requiredRounds(Map<K, BigInteger> net, Map<K, BigInteger> demand,
            Map<K, BigInteger> stock, Map<K, BigInteger> made) {
        BigInteger rounds = ZERO;
        for (var output : net.entrySet()) {
            K key = output.getKey();
            BigInteger gain = output.getValue();
            if (gain.signum() < 0 && !targets.containsKey(key)) continue;
            BigInteger deficit = demand.getOrDefault(key, ZERO).subtract(made.getOrDefault(key, ZERO));
            if (!targets.containsKey(key)) deficit = deficit.subtract(stock.getOrDefault(key, ZERO));
            if (deficit.signum() <= 0) continue;
            if (gain.signum() <= 0) throw unsupported("循环对此需求没有正净产出，不能用回流抵扣新增量");
            rounds = rounds.max(ceil(deficit, gain));
        }
        return rounds;
    }

    private Map<K, Loss> losses(Map<K, BigInteger> net, Map<K, BigInteger> demand, BigInteger rounds) {
        Map<K, Loss> losses = new LinkedHashMap<>();
        net.forEach((key, gain) -> {
            if (gain.signum() < 0) {
                BigInteger consumed = gain.negate().multiply(rounds);
                losses.put(key, new Loss(consumed.add(gain), demand.getOrDefault(key, ZERO).add(consumed)));
            }
        });
        return losses;
    }

    private Map<K, BigInteger> missingSeed(Map<K, BigInteger> required) {
        Map<K, BigInteger> missing = new LinkedHashMap<>();
        required.forEach((key, count) -> add(missing, key, count.subtract(available(key, count))));
        return missing;
    }

    private DetailedResult<K, R> seedPlan(Map<K, BigInteger> missing, Route<K, R> route, Set<K> internal, OrderBudget budget) {
        var startup = new Hk3ExactGraphPlanner<>(missing, inventory, infinite, key ->
                choices.getOrDefault(key, List.of()).stream().filter(recipe -> !route.recipes().containsKey(recipe.id())
                        && (recipe.outputs().size() == 1 || recipe.outputs().keySet().stream()
                                .noneMatch(output -> route.producer().containsKey(output) && !internal.contains(output)))
                        && Collections.disjoint(recipe.inputs().keySet(), route.producer().keySet())).toList(),
                limits, search, cancelled, result -> true);
        startup.probabilitySources = probabilitySources;
        startup.quotedStock = quotedStock;
        startup.seedRouteBudget = budget;
        startup.choices = new java.util.HashMap<>();
        startup.keys = keys;
        startup.edges = edges;
        var plan = startup.search(true, null, () -> {});
        var status = plan.result().status();
        if (status == Status.CANCELLED || status == Status.BUDGET_EXCEEDED) throw new Halt(status, plan.result().reason());
        return plan.result().successful() || status == Status.MISSING_INPUT && probabilityCanSupply(plan) ? plan : null;
    }

    private boolean canFundLosses(List<R> group, Map<K, BigInteger> net, Map<K, BigInteger> minimum,
            Map<K, BigInteger> demand, Map<K, BigInteger> stock) {
        if (!allowSeedCraft) return false;
        for (var output : net.entrySet()) {
            var gain = output.getValue();
            if (gain.compareTo(minimum.get(output.getKey())) < 0
                    && (gain.signum() >= 0 || targets.containsKey(output.getKey()))) return false;
        }
        if (group.size() == 1) return true;
        BigInteger rounds = requiredRounds(net, demand, stock, Map.of());
        if (rounds.signum() == 0) return false;
        // 净消耗与样板顺序无关；每轮先投哪一份周转料由 prove 选择。
        for (var output : net.entrySet()) if (output.getValue().signum() < 0) {
            K key = output.getKey();
            var floor = demand.getOrDefault(key, ZERO).subtract(output.getValue().multiply(rounds));
            if (available(key, floor).compareTo(floor) < 0) return false;
        }
        return true;
    }

    private boolean coversLosses(Set<K> keys, Map<K, BigInteger> required) {
        for (K key : keys) if (available(key, required.get(key)).compareTo(required.get(key)) < 0) return false;
        return true;
    }

    private boolean closedRingCannotGrow(List<R> group, Route<K, R> route, Set<K> internal) {
        if (group.size() != internal.size()) return false;
        BigInteger inputs = BigInteger.ONE, outputs = BigInteger.ONE;
        for (R id : group) {
            check();
            var recipe = route.recipes().get(id);
            if (recipe.inputs().size() != 1 || recipe.outputs().size() != 1
                    || !internal.containsAll(recipe.inputs().keySet()) || !internal.containsAll(recipe.outputs().keySet()))
                return false;
            inputs = inputs.multiply(recipe.inputs().values().iterator().next());
            outputs = outputs.multiply(recipe.outputs().values().iterator().next());
        }
        return outputs.compareTo(inputs) <= 0;
    }

    /** 按短缺资源选择正净产出样板增配，展开规模服从现有程序预算。 */
    private List<R> balance(List<R> group, Route<K, R> route, Map<K, BigInteger> net,
            Set<K> internal, Map<K, BigInteger> minimum, int budget) {
        if (closedRingCannotGrow(group, route, internal)) throw unsupported("所选循环无法增加目标库存");
        Map<R, Integer> weights = new LinkedHashMap<>();
        record Producer<R>(R id, BigInteger gain) {}
        Map<K, Producer<R>> producers = new java.util.HashMap<>();
        for (R id : group) {
            weights.put(id, 1);
            var recipe = route.recipes().get(id);
            for (var output : recipe.outputs().entrySet()) {
                K key = output.getKey();
                BigInteger gain = output.getValue().subtract(recipe.inputs().getOrDefault(key, ZERO));
                var best = producers.get(key);
                if (gain.signum() > 0 && (best == null || gain.compareTo(best.gain()) > 0))
                    producers.put(key, new Producer<>(id, gain));
            }
        }
        int size = group.size();
        ArrayDeque<K> deficits = new ArrayDeque<>();
        Set<K> queued = new HashSet<>();
        net.forEach((key, amount) -> {
            if (amount.compareTo(minimum.getOrDefault(key, ZERO)) < 0) { deficits.add(key); queued.add(key); }
        });
        while (!deficits.isEmpty()) {
            check();
            K key = deficits.removeFirst();
            queued.remove(key);
            BigInteger deficit = minimum.getOrDefault(key, ZERO).subtract(net.get(key));
            if (deficit.signum() <= 0) continue;
            var best = producers.get(key);
            if (best == null && allowSeedCraft && net.get(key).signum() < 0 && !targets.containsKey(key)) continue;
            if (best == null) throw unsupported("所选执行组没有能补足短缺资源的正净产出样板");
            R id = best.id();
            var recipe = route.recipes().get(id);
            BigInteger added = ceil(deficit, best.gain());
            if (added.compareTo(BigInteger.valueOf(budget - size)) > 0)
                throw budget("循环整数配比搜索达到程序预算，未断言不存在可行配比");
            int count = added.intValueExact();
            size += count;
            weights.merge(id, count, Integer::sum);
            recipe.outputs().forEach((resource, amount) -> {
                if (internal.contains(resource)) net.merge(resource, amount.multiply(added), BigInteger::add);
            });
            for (var input : recipe.inputs().entrySet()) if (internal.contains(input.getKey())) {
                BigInteger amount = net.merge(input.getKey(), input.getValue().multiply(added).negate(), BigInteger::add);
                if (amount.compareTo(minimum.getOrDefault(input.getKey(), ZERO)) < 0 && queued.add(input.getKey()))
                    deficits.addLast(input.getKey());
            }
        }
        List<R> expanded = new ArrayList<>(size);
        weights.forEach((id, count) -> { for (int i = 0; i < count; i++) expanded.add(id); });
        return expanded;
    }

    /** 净损耗资源按最后一轮的前缀验证，其余资源按首轮验证。 */
    private Proof<K, R> prove(List<R> group, Route<K, R> route, Set<K> internal, Map<K, Loss> losses,
            Map<K, BigInteger> required, OrderBudget budget, boolean stockOnly) {
        if (required.entrySet().stream().allMatch(seed -> available(seed.getKey(), seed.getValue()).equals(seed.getValue())))
            return new Proof<>(group, required, null);
        if (group.size() == 1) {
            if (!allowSeedCraft) return null;
            var startup = seedPlan(missingSeed(required), route, internal, budget);
            return startup == null ? null : new Proof<>(group, required, startup);
        }
        Map<R, Integer> counts = new LinkedHashMap<>();
        group.forEach(id -> counts.merge(id, 1, Integer::sum));
        var candidates = counts.keySet().stream().map(route.recipes()::get).toList();
        int[] left = counts.values().stream().mapToInt(Integer::intValue).toArray();
        int length = group.size(), size = candidates.size();
        int[] next = new int[length], path = new int[length];
        boolean[] tried = new boolean[length];
        Map<K, BigInteger> balance = new java.util.HashMap<>();
        internal.forEach(key -> balance.put(key, stock(key)));
        record Raised<K>(K key, BigInteger before) {}
        record SeedChange<K>(int depth, List<Raised<K>> keys) {}
        Map<K, BigInteger> extra = new LinkedHashMap<>();
        losses.forEach((key, loss) -> {
            if (infinite.contains(key)) return;
            BigInteger have = balance.get(key);
            balance.put(key, have.subtract(loss.tail()));
            add(extra, key, loss.floor().subtract(have).max(ZERO));
        });
        var changes = new ArrayDeque<SeedChange<K>>();
        var order = new ArrayList<R>(length);
        var triedSeeds = new HashSet<Map<K, BigInteger>>();
        int reserve = stockOnly ? (budget.left + 1) / 2 : 0;
        Proof<K, R> awaitingSupply = null;
        while (true) {
            check();
            int depth = order.size();
            if (depth == length) {
                if (extra.isEmpty()) return new Proof<>(order, requiredStock(order, route.recipes(), internal, losses), null);
                if (!stockOnly && triedSeeds.add(Map.copyOf(extra))) {
                    var startup = seedPlan(extra, route, internal, budget);
                    if (startup != null && startup.result().successful())
                        return new Proof<>(order, requiredStock(order, route.recipes(), internal, losses), startup);
                    if (startup != null && awaitingSupply == null)
                        awaitingSupply = new Proof<>(List.of(), requiredStock(order, route.recipes(), internal, losses), startup);
                }
            }
            int end = allowSeedCraft && !stockOnly ? size * 2 : size;
            while (depth < length && next[depth] < end) {
                int slot = next[depth]++;
                boolean craft = slot >= size;
                int index = craft ? slot - size : slot;
                if (left[index] == 0) continue;
                var recipe = candidates.get(index);
                boolean needsSeed = !ready(recipe, internal, balance, extra);
                if (needsSeed != craft) continue;
                if (tried[depth]) {
                    if (stockOnly && budget.left == reserve) return null;
                    budget.take();
                }
                tried[depth] = true;
                if (craft) {
                    var raised = new ArrayList<Raised<K>>();
                    for (var input : recipe.inputs().entrySet()) {
                        K key = input.getKey();
                        if (!internal.contains(key) || infinite.contains(key)) continue;
                        BigInteger shortage = input.getValue().subtract(balance.getOrDefault(key, ZERO));
                        var before = extra.getOrDefault(key, ZERO);
                        if (shortage.compareTo(before) > 0) {
                            raised.add(new Raised<>(key, before));
                            extra.put(key, shortage);
                        }
                    }
                    changes.push(new SeedChange<>(depth, raised));
                }
                path[depth] = index;
                left[index]--;
                applyRoundStep(recipe, internal, balance, true);
                order.add(recipe.id());
                break;
            }
            if (order.size() > depth) continue;
            if (depth == 0) return awaitingSupply;
            if (depth < length) {
                next[depth] = 0;
                tried[depth] = false;
            }
            int parent = depth - 1, index = path[parent];
            order.remove(parent);
            left[index]++;
            applyRoundStep(candidates.get(index), internal, balance, false);
            if (!changes.isEmpty() && changes.peek().depth() == parent) for (var change : changes.pop().keys()) {
                if (change.before().signum() == 0) extra.remove(change.key());
                else extra.put(change.key(), change.before());
            }
        }
    }

    private boolean ready(Recipe<K, R> recipe, Set<K> internal, Map<K, BigInteger> balance, Map<K, BigInteger> extra) {
        for (var input : recipe.inputs().entrySet()) {
            K key = input.getKey();
            if (!internal.contains(key) || infinite.contains(key)) continue;
            BigInteger have = balance.getOrDefault(key, ZERO);
            if (have.compareTo(input.getValue()) < 0 && have.add(extra.getOrDefault(key, ZERO)).compareTo(input.getValue()) < 0)
                return false;
        }
        return true;
    }

    private void applyRoundStep(Recipe<K, R> recipe, Set<K> internal, Map<K, BigInteger> balance, boolean forward) {
        recipe.inputs().forEach((key, count) -> { if (internal.contains(key)) balance.merge(key, forward ? count.negate() : count, BigInteger::add); });
        recipe.outputs().forEach((key, count) -> balance.merge(key, forward ? count : count.negate(), BigInteger::add));
    }

    private Map<K, BigInteger> requiredStock(List<R> order, Map<R, Recipe<K, R>> recipes, Set<K> internal, Map<K, Loss> losses) {
        Map<K, BigInteger> balance = new LinkedHashMap<>(), seed = new LinkedHashMap<>();
        for (R id : order) {
            check();
            var recipe = recipes.get(id);
            for (var input : recipe.inputs().entrySet()) if (internal.contains(input.getKey())) {
                BigInteger required = input.getValue().subtract(balance.getOrDefault(input.getKey(), ZERO));
                if (required.signum() > 0) seed.merge(input.getKey(), required, BigInteger::max);
                balance.merge(input.getKey(), input.getValue().negate(), BigInteger::add);
            }
            recipe.outputs().forEach((key, count) -> balance.merge(key, count, BigInteger::add));
        }
        losses.forEach((key, loss) -> seed.put(key, seed.getOrDefault(key, ZERO).add(loss.tail()).max(loss.floor())));
        return seed;
    }

    private Groups<R> groups(Route<K, R> route) {
        var actual = groups(route, Map.of());
        if (actual.cycles().isEmpty() || route.otherProducers().isEmpty()) return actual;
        // 只联合核算回流实际消耗的共享物料。
        Set<K> feedback = new HashSet<>();
        for (var group : actual.cycles().values()) {
            Set<R> members = new HashSet<>(group);
            for (R id : group) for (K input : route.recipes().get(id).inputs().keySet()) {
                var producers = route.otherProducers().get(input);
                if (producers != null && (members.contains(route.producer().get(input))
                        || producers.stream().anyMatch(members::contains))) feedback.add(input);
            }
        }
        if (feedback.isEmpty()) return actual;
        Map<R, List<R>> dependencies = new java.util.HashMap<>();
        for (K key : feedback) {
            R primary = route.producer().get(key);
            var producers = route.otherProducers().get(key);
            dependencies.computeIfAbsent(primary, k -> new ArrayList<>()).addAll(producers);
            for (R id : producers) dependencies.computeIfAbsent(id, k -> new ArrayList<>()).add(primary);
        }
        var coupled = groups(route, dependencies);
        return new Groups<>(coupled.order(), coupled.cycles(), actual.feedback());
    }

    private boolean selfProducing(Recipe<K, R> recipe) {
        return recipe.inputs().keySet().stream().anyMatch(recipe::produces);
    }

    private Groups<R> groups(Route<K, R> route, Map<R, List<R>> dependencies) {
        if (route.recipes().size() == 1) {
            var recipe = route.recipes().values().iterator().next();
            var order = List.of(recipe.id());
            Map<R, List<R>> cycles = selfProducing(recipe) ? Map.of(recipe.id(), order) : Map.of();
            return new Groups<>(order, cycles, cycles);
        }
        // Gabow 双栈遍历：根栈中的下标分隔尚未归组的样板，回边只合并这些分界。
        var position = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<R>(route.recipes().size());
        position.defaultReturnValue(-2);
        var open = new ArrayList<R>();
        int[] roots = new int[route.recipes().size()];
        int depth = 0, visits = 0;
        List<R> finish = new ArrayList<>(route.recipes().size());
        ArrayDeque<Walk<K, R>> stack = new ArrayDeque<>();
        Map<R, List<R>> cycles = new java.util.HashMap<>(), memberGroups = new java.util.HashMap<>();
        for (R id : route.recipes().keySet()) {
            if (position.containsKey(id)) continue;
            position.put(id, open.size()); roots[depth++] = open.size(); open.add(id);
            stack.push(route.walk(id, dependencies));
            while (!stack.isEmpty()) {
                if ((visits++ & 63) == 0) check();
                var frame = stack.peek();
                R next = frame.next(route);
                if (next != null) {
                    int seen = position.putIfAbsent(next, open.size());
                    if (seen == -2) {
                        roots[depth++] = open.size(); open.add(next); stack.push(route.walk(next, dependencies));
                    } else if (seen >= 0) while (roots[depth - 1] > seen) depth--;
                    continue;
                }
                stack.pop();
                R root = frame.recipe;
                int first = roots[depth - 1];
                if (position.getInt(root) != first) continue;
                depth--;
                finish.add(root);
                if (open.size() - first > 1) {
                    var ordered = new ArrayList<R>(open.size() - first);
                    cycles.put(root, ordered);
                    while (open.size() > first) {
                        R member = open.remove(open.size() - 1);
                        position.put(member, -1); memberGroups.put(member, ordered);
                    }
                } else {
                    open.remove(open.size() - 1); position.put(root, -1);
                    var recipe = route.recipes().get(root);
                    if (selfProducing(recipe)) cycles.put(root, List.of(root));
                }
            }
        }
        // 沿选路时的样板顺序填回各组，保留原先的制种顺序。
        if (!memberGroups.isEmpty()) for (R id : route.recipes().keySet()) {
            var group = memberGroups.get(id);
            if (group != null) group.add(id);
        }
        Collections.reverse(finish);
        return new Groups<>(finish, cycles, cycles);
    }

    private Result<K, R> result(Status status, String reason, Map<R, BigInteger> batches,
            Map<K, BigInteger> stock, Map<K, BigInteger> leaf, Map<K, BigInteger> missing,
            Map<K, BigInteger> surplus, BigInteger bytes) {
        return new Result<>(status, reason, batches, stock, leaf, missing, surplus, bytes, keys.size(), edges);
    }
    private DetailedResult<K, R> failed(Status status, String reason) {
        return new DetailedResult<>(result(status, reason, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), ZERO),
                List.of(), Map.of(), routeNeedsCycle, attempts,
                List.copyOf(routeCycleRecipes));
    }
    private void check() {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) throw new Halt(Status.CANCELLED, "规划已取消");
    }
    private BigInteger stock(K key) {
        var quoted = quotedStock.get(key);
        return quoted == null ? inventory.getOrDefault(key, ZERO) : quoted;
    }
    private BigInteger available(K key, BigInteger needed) {
        return infinite.contains(key) ? needed : stock(key).min(needed);
    }
    private static Halt unsupported(String message) { return new Halt(Status.UNSUPPORTED, message); }
    private static Halt budget(String message) { return new Halt(Status.BUDGET_EXCEEDED, message); }
    private static BigInteger ceil(BigInteger amount, BigInteger perBatch) {
        return BigInteger.ONE.equals(perBatch) ? amount : amount.subtract(BigInteger.ONE).divide(perBatch).add(BigInteger.ONE);
    }
    private static <K> void add(Map<K, BigInteger> map, K key, BigInteger amount) {
        if (amount.signum() < 0) throw new IllegalStateException("守恒规划产生了负余量");
        if (amount.signum() > 0) map.merge(key, amount, BigInteger::add);
    }
}
