package com.sirin.hk3gtl.common.multiblock.build;

/**
 * 依据服务器最近平均tick耗时计算本次W01搭建主线程限额，不改TPS或方块行为。
 */
final class Hk3W01BuildBudget {
    static final int BUILD_STEPS = 131072;
    static final int PREPARATION_STEPS = 131072;
    private Hk3W01BuildBudget() {}

    static long nanos(float averageTickMillis) {
        if (!Float.isFinite(averageTickMillis) || averageTickMillis < 0) return 4_000_000L;
        double availableMillis = Math.max(2.0, Math.min(12.0, 40.0 - averageTickMillis));
        return (long) (availableMillis * 1_000_000L);
    }

    static long nanos(float serverMillis,float frameMillis) {
        long clientLimit=frameMillis>40?1_000_000L:frameMillis>25?3_000_000L:frameMillis>16.7?6_000_000L:12_000_000L;
        return Math.min(nanos(serverMillis),clientLimit);
    }

    static long nanosTurbo(float serverMillis, float frameMillis) {
        long serverLimit = (!Float.isFinite(serverMillis) || serverMillis < 0)
                ? 12_000_000L
                : (long) (Math.max(8.0, Math.min(28.0, 45.0 - serverMillis)) * 1_000_000L);
        long clientLimit = frameMillis > 40 ? 6_000_000L : frameMillis > 25 ? 12_000_000L : frameMillis > 16.7 ? 20_000_000L : 28_000_000L;
        return Math.min(serverLimit, clientLimit);
    }

    static int placementLimit(float frameMillis) {
        return frameMillis > 40 ? 4096 : frameMillis > 25 ? 8192 : frameMillis > 16.7 ? 16384 : 65536;
    }
}
