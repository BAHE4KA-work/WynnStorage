package com.wynnmestorage.mixin;

import com.wynnmestorage.session.BankSessionManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleContainerContent", at = @At("TAIL"))
    private void wynnmestorage$onContainerContent(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        BankSessionManager.get().onContainerContent(packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
    private void wynnmestorage$onContainerSetSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        BankSessionManager.get().onContainerSetSlot(packet);
    }

    @Inject(method = "handleContainerClose", at = @At("TAIL"))
    private void wynnmestorage$onContainerClose(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        BankSessionManager.get().onContainerClose(packet);
    }
}
