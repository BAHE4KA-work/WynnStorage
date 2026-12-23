package com.wynnmestorage.mixin;

import com.wynnmestorage.session.BankSessionManager;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Gui.class)
public abstract class GuiMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen wynnmestorage$interceptScreen(Screen screen) {
        return BankSessionManager.get().interceptSetScreen(screen);
    }
}
