package com.wynnmestorage;

import com.mojang.blaze3d.platform.InputConstants;
import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.builds.BuildEquipController;
import com.wynnmestorage.builds.WynntilsBuildSync;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.guided.GuidedOverlayRenderer;
import com.wynnmestorage.market.PassiveMarketPriceRecorder;
import com.wynnmestorage.market.WynnTradeCache;
import com.wynnmestorage.session.BankSessionManager;
import com.wynnmestorage.ui.BuildEquipScreen;
import com.wynnmestorage.util.Loc;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WynnMeStorageClient implements ClientModInitializer {
    public static final String MOD_ID = "wynnmestorage";
    public static final Logger LOGGER = LoggerFactory.getLogger("WynnMEStorage");

    private static Screen pendingNextTickScreen = null;
    private static KeyMapping openBuildsKey;

    /**
     * Schedules a Screen to open on the next client tick (used after Cloth Config closes
     * or after closing a container so the target Screen is never overwritten).
     */
    public static void scheduleScreenNextTick(Screen screen) {
        pendingNextTickScreen = screen;
    }

    @Override
    public void onInitializeClient() {
        ModConfig.get();
        WynnTradeCache.get().ensureLoaded(false);

        // Register dedicated keybind for opening the Wynntils-synced Build Auto-Equip interface (default: N)
        KeyMapping.Category keyCategory =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openBuildsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.wynnmestorage.open_builds",
                InputConstants.KEY_N,
                keyCategory));

        // Drive deferred screens, build equip controller, keybind, cache persistence, guided mode & state machine
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingNextTickScreen != null) {
                Screen toOpen = pendingNextTickScreen;
                pendingNextTickScreen = null;
                client.gui.setScreen(toOpen);
            }
            if (openBuildsKey != null) {
                while (openBuildsKey.consumeClick()) {
                    if (client.player != null && client.gui.screen() == null) {
                        client.gui.setScreen(new BuildEquipScreen(null, null));
                    }
                }
            }
            if (client.gui.screen() instanceof ContainerScreen cs) {
                PassiveMarketPriceRecorder.onClientTickScreen(cs);
            }
            BankSessionManager.get().onClientTick(client);
            BuildEquipController.get().onClientTick(client);
        });

        // Add entry buttons, Esc cancel shortcuts, and live Guided Mode overlays
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            // 1. Bank ContainerScreen: ME Interface + Builds buttons + Bank Guided overlay
            if (screen instanceof ContainerScreen containerScreen
                    && containerScreen.getMenu().getRowCount() == 6
                    && StorageType.detectFromTitle(containerScreen.getTitle().getString()).isPresent()) {
                int btnW = 92;
                int btnH = 20;
                int btnX = Math.max(4, (scaledWidth + 176) / 2 + 12);
                int btnY = Math.max(4, (scaledHeight - 222) / 2 - 22);
                if (btnX + btnW > scaledWidth - 4) {
                    btnX = scaledWidth - btnW - 4;
                }
                Button openMeButton = Button.builder(
                                Loc.comp("wynnmestorage.button.open_me"),
                                b -> BankSessionManager.get().switchToMeScreen(containerScreen))
                        .bounds(btnX, btnY, btnW, btnH)
                        .build();
                Screens.getWidgets(screen).add(openMeButton);

                Button openBuildsFromBankBtn = Button.builder(
                                Loc.comp("wynnmestorage.button.open_builds"),
                                b -> BankSessionManager.get().openBuildsFromBank(null))
                        .bounds(btnX, btnY + 23, btnW, 18)
                        .build();
                Screens.getWidgets(screen).add(openBuildsFromBankBtn);

                final Button[] stopBtnRef = {null};
                if (BankSessionManager.get().guidedController().isActive()) {
                    Button stopGuideButton = Button.builder(
                                    Loc.comp("wynnmestorage.button.cancel_guide"),
                                    b -> {
                                        BankSessionManager.get().guidedController().cancel();
                                        GuidedOverlayRenderer.resetCursorState();
                                        b.setVisible(false);
                                    })
                            .bounds(btnX, btnY + 44, btnW, 18)
                            .build();
                    Screens.getWidgets(screen).add(stopGuideButton);
                    stopBtnRef[0] = stopGuideButton;
                }

                ScreenKeyboardEvents.allowKeyPress(screen).register((scr, keyEvent) -> {
                    if (keyEvent.isEscape() && BankSessionManager.get().guidedController().isActive()) {
                        BankSessionManager.get().guidedController().cancel();
                        GuidedOverlayRenderer.resetCursorState();
                        if (stopBtnRef[0] != null) {
                            stopBtnRef[0].setVisible(false);
                        }
                        return false;
                    }
                    return true;
                });

                ScreenEvents.afterExtract(screen)
                        .register((scr, g) -> GuidedOverlayRenderer.renderOnContainerScreen(containerScreen, g));
                return;
            }

            // 2. Player InventoryScreen: Builds button + Guided Equip overlay + Esc cancel
            if (screen instanceof InventoryScreen inventoryScreen) {
                int btnW = 66;
                int btnH = 18;
                int btnX = Math.min(scaledWidth - btnW - 4, (scaledWidth + 176) / 2 - btnW);
                int btnY = Math.max(4, (scaledHeight - 166) / 2 - btnH - 4);
                Button invBuildsBtn = Button.builder(
                                Loc.comp("wynnmestorage.button.open_builds"),
                                b -> client.gui.setScreen(new BuildEquipScreen(inventoryScreen, null)))
                        .bounds(btnX, btnY, btnW, btnH)
                        .build();
                Screens.getWidgets(screen).add(invBuildsBtn);

                final Button[] stopInvGuideRef = {null};
                if (BuildEquipController.get().isGuidedActive()) {
                    Button stopGuideBtn = Button.builder(
                                    Loc.comp("wynnmestorage.button.cancel_guide"),
                                    b -> {
                                        BuildEquipController.get()
                                                .cancel(Loc.trOr("wynnmestorage.builds.status.guide_cancelled", "Equip guide closed"));
                                        b.setVisible(false);
                                    })
                            .bounds(Math.max(4, btnX - 96), btnY, 92, btnH)
                            .build();
                    Screens.getWidgets(screen).add(stopGuideBtn);
                    stopInvGuideRef[0] = stopGuideBtn;
                }

                ScreenKeyboardEvents.allowKeyPress(screen).register((scr, keyEvent) -> {
                    if (keyEvent.isEscape() && BuildEquipController.get().isGuidedActive()) {
                        BuildEquipController.get()
                                .cancel(Loc.trOr("wynnmestorage.builds.status.guide_cancelled", "Equip guide closed"));
                        if (stopInvGuideRef[0] != null) {
                            stopInvGuideRef[0].setVisible(false);
                        }
                        return false;
                    }
                    return true;
                });

                ScreenEvents.afterExtract(screen)
                        .register((scr, g) -> GuidedOverlayRenderer.renderOnInventoryScreen(inventoryScreen, g));
                return;
            }

            // 3. Wynntils BuildLoadoutsScreen: one-click jump to our Build Auto-Equip screen preselected to current build!
            if (WynntilsBuildSync.get().isWynntilsBuildLoadoutsScreen(screen)) {
                int btnW = 104;
                int btnH = 20;
                int btnX = scaledWidth - btnW - 8;
                int btnY = 8;
                Button equipFromWynntilsBtn = Button.builder(
                                Loc.comp("wynnmestorage.builds.btn.open_from_wynntils"),
                                b -> {
                                    String sel = WynntilsBuildSync.get().getSelectedBuildNameFromWynntilsScreen(screen);
                                    client.gui.setScreen(new BuildEquipScreen(screen, sel));
                                })
                        .bounds(btnX, btnY, btnW, btnH)
                        .build();
                Screens.getWidgets(screen).add(equipFromWynntilsBtn);
            }
        });

        LOGGER.info("Wynn ME Storage initialized for Minecraft 26.4.");
    }
}
