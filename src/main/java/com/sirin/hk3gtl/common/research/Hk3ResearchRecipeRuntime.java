package com.sirin.hk3gtl.common.research;

import com.sirin.hk3gtl.common.recipe.*;
import com.sirin.hk3gtl.common.config.Hk3ResearchSettings;
import com.sirin.hk3gtl.common.machine.research.*;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.common.data.GTRecipeTypes;
import com.sirin.hk3gtl.common.easter.Hk3EggProduction;
import com.sirin.hk3gtl.common.integration.Hk3QuestEvents;
import com.sirin.hk3gtl.common.machine.Hk3WorkableMultiblockMachine;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;

public final class Hk3ResearchRecipeRuntime {
    public static final String PLAN="hk3gtlExecutionPlan", MERGED="hk3gtlExecutionPlans";
    private static final String CIRCUIT_ANALYSIS="industrial_circuit_sample_analysis_";
    private static final Set<String> LIQUID_ROLES=Set.of("I02","I03","I04","I05","I06","I07","I17","NETWORK_INJECTION");
    private static final String[] CROSS_DOMAIN_FACTS={"wonder_W09","wonder_W11","wonder_W13","wonder_W14"};
    private static final Map<String,Hk3ResearchProcessPlans.Plan> PLANS=index();
    private Hk3ResearchRecipeRuntime() {}
    private static Map<String,Hk3ResearchProcessPlans.Plan> index(){
        Map<String,Hk3ResearchProcessPlans.Plan> map=new LinkedHashMap<>();
        Hk3ResearchProcessPlans.all().forEach(p->map.put(p.id(),p));return Map.copyOf(map);
    }
    public static CompoundTag snapshot(GTRecipe recipe){
        var out=Hk3ProcessReceipts.snapshot(recipe);out.putString(PLAN,recipe.data.getString(PLAN));return out;
    }
    public static void mergeReceipt(GTRecipe batch, GTRecipe executed) {
        if (!executed.data.contains(PLAN, Tag.TAG_STRING)) return;
        var receipts = batch.data.getList(MERGED, Tag.TAG_COMPOUND);
        receipts.add(snapshot(executed));
        batch.data.put(MERGED, receipts);
    }

    public static Set<String> requiredProcessFacts(GTRecipe recipe) {
        var plan = PLANS.get(recipe.data.getString(PLAN));
        if (plan == null) return Set.of();
        var facts = new LinkedHashSet<>(plan.requiredFacts());
        var experiment = executionContract(recipe);
        if (experiment != null) facts.addAll(experiment.facts());
        return facts;
    }

    public static Hk3ResearchExecutionContracts.Contract executionContract(GTRecipe recipe) {
        var plan = PLANS.get(recipe.data.getString(PLAN));
        return plan == null ? null : Hk3ResearchExecutionContracts.get(plan.experiment());
    }

    public static Component processFactLabel(String fact) {
        return Component.translatableWithFallback("hk3gtl.research.process_fact." + fact, fact);
    }

    public static boolean allowed(MetaMachine machine,GTRecipe recipe){
        if(recipe.data.contains(MERGED)){
            if(!recipe.data.contains(MERGED,Tag.TAG_LIST))return false;
            var entries=recipe.data.getList(MERGED,Tag.TAG_COMPOUND);
            if(entries.size()!=((ListTag)recipe.data.get(MERGED)).size())return false;
            if(entries.isEmpty()&&(!recipe.data.getString(PLAN).isBlank()||knownRecipe(recipe)))return false;
            for(var raw:entries){
                var entry=(CompoundTag)raw;var p=PLANS.get(entry.getString(PLAN));
                if(!allowed(machine,p,entry.getString("Recipe")))return false;
            }
            return true;
        }
        String id=recipe.data.getString(PLAN);
        if(id.isBlank()){
            String path=recipe.id.getPath();String name=path.substring(path.lastIndexOf('/')+1);
            return !PLANS.containsKey(name);
        }
        var p=PLANS.get(id);
        return allowed(machine,p,executedType(p,recipe.id));
    }
    private static boolean knownRecipe(GTRecipe recipe){
        String path=recipe.id.getPath();return PLANS.containsKey(path.substring(path.lastIndexOf('/')+1));
    }
    private static GTRecipeType executedType(Hk3ResearchProcessPlans.Plan plan,net.minecraft.resources.ResourceLocation id){
        if(plan==null)return null;
        String ns=id.getNamespace();
        if(!ns.equals("hk3gtl")&&!ns.equals("gtceu"))return null;
        String path=id.getPath();
        var type=Hk3ResearchProcessTypes.of(plan);
        if(matchesPath(type,plan.id(),path))return type;
        var large=GTRecipeTypes.LARGE_CHEMICAL_RECIPES;
        return type==GTRecipeTypes.CHEMICAL_RECIPES&&matchesPath(large,plan.id(),path)?large:null;
    }
    private static boolean matchesPath(GTRecipeType type,String id,String path){
        String prefix=type.registryName.getPath();
        int len=prefix.length();
        return path.length()==len+1+id.length()&&path.charAt(len)=='/'&&path.startsWith(prefix)&&path.endsWith(id);
    }
    private static GTRecipeType executedType(Hk3ResearchProcessPlans.Plan plan,String recipe){
        if(plan==null)return null;
        var type=Hk3ResearchProcessTypes.of(plan);
        if(matches(type,plan.id(),recipe))return type;
        // GTCEu 将普通化学配方复制到大型化学反应釜。
        var large=GTRecipeTypes.LARGE_CHEMICAL_RECIPES;
        return type==GTRecipeTypes.CHEMICAL_RECIPES && matches(large,plan.id(),recipe) ? large : null;
    }
    private static boolean matches(GTRecipeType type,String id,String recipe){
        String path=type.registryName.getPath()+"/"+id;
        return recipe.equals("hk3gtl:"+path)||recipe.equals("gtceu:"+path);
    }
    private static boolean hasRecipeType(GTRecipeType[] types,GTRecipeType target){
        for(var t:types)if(t==target)return true;
        return false;
    }
    private record Source(UUID owner,UUID team) {}
    private static Source source(MetaMachine machine){
        if(machine instanceof Hk3WorkableMultiblockMachine owned)return new Source(owned.getOwnerUUID(),owned.getResearchTeamUUID());
        if(!(machine.getHolder() instanceof BlockEntity holder)||!holder.getPersistentData().hasUUID(Hk3EggProduction.OWNER))return null;
        var owner=holder.getPersistentData().getUUID(Hk3EggProduction.OWNER);
        return new Source(owner,Hk3ResearchTeams.scope(machine.getLevel().getServer(),owner));
    }
    private static boolean allowed(MetaMachine machine,Hk3ResearchProcessPlans.Plan p,String recipe){
        return allowed(machine,p,executedType(p,recipe));
    }
    private static boolean allowed(MetaMachine machine,Hk3ResearchProcessPlans.Plan p,GTRecipeType type){
        if(type==null||!Hk3IndustrialExtensionPolicy.permits(p.role(),p.provisional())
                ||machine.getLevel()==null||machine.getLevel().getServer()==null)return false;
        // 必须实际注册对应类型；切换界面当前模式不能改变固定工艺身份。
        if(!hasRecipeType(machine.getDefinition().getRecipeTypes(),type))return false;
        if (p.role().equals("GTL_SUPRACHRONAL_ASSEMBLY_LINE") && p.id().startsWith("approved_")
                && p.requirements().isEmpty() && p.requiredFacts().isEmpty() && p.facts().isEmpty()
                && p.experiment().isBlank() && p.inputHw() == 0) return true;
        var source=source(machine);
        if(source==null||source.owner()==null||source.team()==null)
            return !Hk3ResearchSettings.enabled() && p.role().startsWith("GT") && p.inputHw()==0
                    && p.requiredFacts().isEmpty() && p.experiment().isBlank();
        var data=Hk3ResearchData.get(machine.getLevel().getServer());var scope=source.team();
        if(machine instanceof Hk3LiquidProcessMachine){
            if(machine instanceof Hk3HonkaiAbsorptionMachine){
                if(!Hk3IndustrialProcessRoles.acceptsCollectionRole(p.role(),machine.getDefinition().getRecipeTypes().length))return false;
            }else if(machine instanceof Hk3ResearchProcessMachine process){if(!p.role().equals(process.researchRole()))return false;}
            else if(!LIQUID_ROLES.contains(p.role()))return false;
            if(machine instanceof Hk3SpectrumAnalysisMachine && !p.role().equals("I02"))return false;
            if(!Hk3ResearchExecutionContracts.permitsMachine(data,scope,p.role(),data.hasReviewPermission(scope,2)))return false;
        }else if(!p.role().startsWith("GT"))return false;
        for(var r:p.requirements())if(!data.permits(scope,r))return false;
        for(var fact:p.requiredFacts())if(!data.hasProcessFact(scope,fact))return false;
        if(!Hk3ResearchEvidenceAnalysis.ready(data,scope,p.id()))return false;
        if(p.id().startsWith(CIRCUIT_ANALYSIS)&&!data.hasCircuitTechnology(scope,p.id().substring(CIRCUIT_ANALYSIS.length())))return false;
        if(p.id().equals("wonder_cross_domain_validation")){
            for(var fact:CROSS_DOMAIN_FACTS)if(!data.hasProcessFact(scope,fact))return false;
        }
        // 加强观测读取真实会面许可；基础QOM校准不能代替，资格/场景尚未接入时保持关闭。
        if(p.id().equals("industrial_enhanced_beacon_signal")&&!data.hasProcessFact(scope,"cocoon_authorization"))return false;
        return !Hk3ResearchSettings.enabled()||p.experiment().isBlank()||Hk3ResearchExecutionContracts.ready(data,scope,Hk3ResearchExecutionContracts.get(p.experiment()));
    }
    public static void isolatedSettled(MetaMachine machine, GTRecipe recipe) {
        if (recipe.data.contains(MERGED)) {
            if (!allowed(machine, recipe)) return;
            for (var raw : recipe.data.getList(MERGED, Tag.TAG_COMPOUND)) {
                var batch = (CompoundTag) raw;
                if (PLANS.get(batch.getString(PLAN)).chancedOutputs().isEmpty()) settled(machine, batch);
            }
        } else {
            var plan = PLANS.get(recipe.data.getString(PLAN));
            if (plan != null && plan.chancedOutputs().isEmpty()) settled(machine, recipe);
        }
    }

    public static void settled(MetaMachine machine,GTRecipe recipe){
        if(!allowed(machine,recipe))return;
        if(recipe.data.contains(MERGED)){
            for(var raw:recipe.data.getList(MERGED,10))settled(machine,(CompoundTag)raw);
        }else if(!recipe.data.getString(PLAN).isBlank())settled(machine,snapshot(recipe));
    }
    private static void settled(MetaMachine machine,CompoundTag snapshot){
        var p=PLANS.get(snapshot.getString(PLAN));if(p==null)return;
        var source = source(machine);
        if (source == null) return;
        var level=machine.getLevel();var data=Hk3ResearchData.get(level.getServer());var scope=source.team();
        var receipt=Hk3ProcessReceipts.settle(snapshot,level.dimension().location()+"@"+machine.getPos(),level.getGameTime());
        if(!Hk3ResearchBatchProofs.valid(receipt))return;
        receipt.putUUID("Team",scope);receipt.putString("MachineRole",p.role());
        receipt.putString("Controller",machine.getDefinition().getId().toString());
        Hk3ResearchEvidenceAnalysis.settled(data,scope,p.id(),receipt);
        if (p.id().startsWith(CIRCUIT_ANALYSIS) && data.recordCircuitAnalysis(scope, p.id().substring(CIRCUIT_ANALYSIS.length()))) {
            Hk3ResearchTeams.online(level.getServer(), scope).forEach(Hk3ResearchManager::syncClientResearchState);
        }
        boolean accepted=false;
        for(String fact:p.facts()){
            boolean engineering=fact.startsWith("wonder_W")||fact.equals("hyperion_engineering")||fact.equals("wonder_application");
            boolean recorded=engineering?data.recordEngineeringFact(scope,fact,receipt):data.recordProcessFact(scope,fact,receipt);
            accepted|=recorded;
            if(recorded&&engineering){
                String role=fact.equals("hyperion_engineering")?"H01":fact.substring("wonder_".length());
                com.sirin.hk3gtl.common.narrative.story.Hk3StoryService.teamFact(level.getServer(),scope,"engineering_"+role);
            }
        }
        if(accepted)com.sirin.hk3gtl.common.easter.Hk3EggProductionData.get(level.getServer()).produced(source.owner(),"receipt:163",1);
        if(!p.experiment().isBlank())data.recordExperiment(scope,p.experiment(),receipt.getString("Facility")+"/"+receipt.getString("Recipe")+"/"+receipt.getUUID("Batch"));
        Hk3QuestEvents.recordProcess(level.getServer(),scope,p.id());
    }
}

