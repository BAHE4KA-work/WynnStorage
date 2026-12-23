package com.wynnmestorage;

import com.wynnmestorage.bank.StorageType;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.guided.GuidedOverlayRenderer;
import com.wynnmestorage.market.PassiveMarketPriceRecorder;
import com.wynnmestorage.market.WynnTradeCache;
import com.wynnmestorage.session.BankSessionManager;
import com.wynnmestorage.util.Loc;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WynnMeStorageClient implements ClientModInitializer {
    public static final String MOD_ID = "wynnmestorage";
    public static final Logger LOGGER = LoggerFactory.getLogger("WynnMEStorage");

    private static Screen pendingNextTickScreen = null;

    /**
     * Schedules a Screen to open on the next client tick (used after Cloth Config closes
     * so RiskWarningScreen is never overwritten by Cloth Config's own setScreen(parent)).
     */
    public static void scheduleScreenNextTick(Screen screen) {
        pendingNextTickScreen = screen;
    }

    @Override
    public void onInitializeClient() {
        ModConfig.get();
        WynnTradeCache.get().ensureLoaded(false);

        // Drive deferred screens, cache persistence, guided auto-completion, passive TM pricing & state machine every client tick
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingNextTickScreen != null) {
                Screen toOpen = pendingNextTickScreen;
                pendingNextTickScreen = null;
                client.gui.setScreen(toOpen);
            }
            if (client.gui.screen() instanceof ContainerScreen cs) {
                PassiveMarketPriceRecorder.onClientTickScreen(cs);
            }
            BankSessionManager.get().onClientTick(client);
        });

        // Add one-click "ME Interface" button, Esc cancel shortcut, and live Guided Mode overlay on bank ContainerScreens
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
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

                final Button[] stopBtnRef = {null};
                if (BankSessionManager.get().guidedController().isActive()) {
                    Button stopGuideButton = Button.builder(
                                    Loc.comp("wynnmestorage.button.cancel_guide"),
                                    b -> {
                                        BankSessionManager.get().guidedController().cancel();
                                        GuidedOverlayRenderer.resetCursorState();
                                        b.setVisible(false);
                                    })
                            .bounds(btnX, btnY + 23, btnW, 18)
                            .build();
                    Screens.getWidgets(screen).add(stopGuideButton);
                    stopBtnRef[0] = stopGuideButton;
                }

                // Allow pressing Esc to cancel active guide immediately without using the mouse or closing the bank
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
            }
        });

        LOGGER.info("Wynn ME Storage initialized for Minecraft 26.4.");
    }
}
