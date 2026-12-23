package com.wynnmestorage.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Optional Mod Menu entrypoint. Only exposes the Cloth Config screen when Cloth Config is installed.
 */
public final class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        FabricLoader loader = FabricLoader.getInstance();
        if (loader.isModLoaded("cloth-config") || loader.isModLoaded("cloth-config2")) {
            return ClothConfigScreenFactory::create;
        }
        return ModMenuApi.super.getModConfigScreenFactory();
    }
}
