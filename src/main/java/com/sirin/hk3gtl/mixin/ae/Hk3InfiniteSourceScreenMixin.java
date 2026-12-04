package com.sirin.hk3gtl.mixin.ae;

import appeng.client.gui.me.common.MEStorageScreen;
import appeng.client.gui.me.common.RepoSlot;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.Tooltips;
import appeng.menu.me.common.GridInventoryEntry;
import com.llamalad7.mixinextras.sugar.Local;
import com.sirin.hk3gtl.common.integration.ae.Hk3InfiniteSourceMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = MEStorageScreen.class, remap = false)
public abstract class Hk3InfiniteSourceScreenMixin {
    @Unique private boolean hk3gtl$isInfinite(GridInventoryEntry entry) {
        return ((Hk3InfiniteSourceMenu) ((MEStorageScreen<?>) (Object) this).getMenu())
                .hk3gtl$infiniteSources().contains(entry.getWhat());
    }

    @ModifyArg(method = {"renderSlot", "m_280092_"}, index = 4,
            at = @At(value = "INVOKE", ordinal = 0,
            target = "Lappeng/client/gui/me/common/StackSizeRenderer;renderSizeLabel(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;FFLjava/lang/String;Z)V"))
    private String hk3gtl$infiniteAmount(String text, @Local(argsOnly = true) Slot slot) {
        return hk3gtl$isInfinite(((RepoSlot) slot).getEntry()) ? "\u221e" : text;
    }

    @ModifyArg(method = "renderGridInventoryEntryTooltip", index = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private Object hk3gtl$infiniteTooltip(Object text, @Local(argsOnly = true) GridInventoryEntry entry) {
        return hk3gtl$isInfinite(entry) ? ButtonToolTips.StoredAmount.text("\u221e").withStyle(Tooltips.MUTED_COLOR) : text;
    }
}
