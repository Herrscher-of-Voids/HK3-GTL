package com.sirin.hk3gtl.common.event;

import com.sirin.hk3gtl.common.bootstrap.Hk3ModHealthReport;
import com.sirin.hk3gtl.common.constants.Hk3Constants;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configurator;

/**
 * 
 * - 公共阶段 setup：刷新模组注册健康快照（供进世界弹窗使用）。
 *
 */
@Mod.EventBusSubscriber(modid = Hk3Constants.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Hk3ForgeSetup {

    private Hk3ForgeSetup() {}

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            if (ModList.get().isLoaded("wmp")) {
                var logging = LoggerContext.getContext(false).getConfiguration();
                if (!logging.getLoggers().containsKey("wmp")
                        && logging.getRootLogger().getLevel().isLessSpecificThan(Level.DEBUG)) {
                    Configurator.setLevel("wmp", Level.INFO);
                }
            }
            Hk3ModHealthReport.refresh();
        });
    }
}
