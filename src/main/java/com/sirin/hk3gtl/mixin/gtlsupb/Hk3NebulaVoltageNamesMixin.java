package com.sirin.hk3gtl.mixin.gtlsupb;

import com.sirin.hk3gtl.common.constants.Hk3Tiers;
import com.sirin.hk3gtl.common.constants.Hk3Values;
import com.sirin.hk3gtl.common.constants.Hk3VoltagePalette;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.gtlsupb.gtlsupb.utils.NebulaVoltageTiers", remap = false)
public abstract class Hk3NebulaVoltageNamesMixin {
    @Inject(method = "getName(I)Lnet/minecraft/network/chat/MutableComponent;", at = @At("HEAD"), cancellable = true)
    private static void hk3gtl$voltageName(int tier, CallbackInfoReturnable<MutableComponent> result) {
        if (tier >= Hk3Tiers.HBV && tier <= Hk3Tiers.CEV) {
            result.setReturnValue(Component.empty().append(Component.literal(Hk3Values.getVN(tier))
                    .withStyle(style -> style.withColor(TextColor.fromRgb(Hk3VoltagePalette.text(tier))).withBold(true))));
        }
    }
}
