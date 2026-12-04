package com.sirin.hk3gtl.mixin.ae;

import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.blockentity.storage.DriveBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.sirin.hk3gtl.common.integration.ae.nexus.network.Hk3PortableCellPack;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = DriveBlockEntity.class, remap = false)
public abstract class Hk3PortableCellDriveMixin {
    @WrapOperation(method = "updateStateForSlot", at = @At(value = "INVOKE", target =
            "Lappeng/api/storage/StorageCells;getCellInventory(Lnet/minecraft/world/item/ItemStack;Lappeng/api/storage/cells/ISaveProvider;)Lappeng/api/storage/cells/StorageCell;"))
    private StorageCell hk3gtl$mountPack(ItemStack stack, ISaveProvider host, Operation<StorageCell> original) {
        return Hk3PortableCellPack.mount(stack, original.call(stack, host));
    }
}
