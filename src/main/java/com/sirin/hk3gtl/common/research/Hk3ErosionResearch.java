package com.sirin.hk3gtl.common.research;

/** 实体模块只加速获批正式课题，不改实验、槽位或研究点。 */
public final class Hk3ErosionResearch {
    public static final int MAX_MODULES = 3;
    private Hk3ErosionResearch() {}

    public static boolean allowed(int lab, boolean researched) {
        return researched && lab >= 2 && lab <= 5;
    }

    public static int eligibleModules(int lab, boolean researched, int installed, boolean enabled,
                                      String topic, boolean wonder) {
        if (!allowed(lab, researched) || installed == 0 || !enabled || topic == null
                || Hk3LabExperimentRules.get(topic) != null || Hk3ResearchCatalog.bundled().get(topic) == null) return 0;
        return wonder ? 1 : installed;
    }
}
