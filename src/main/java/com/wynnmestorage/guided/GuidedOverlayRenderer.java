package com.wynnmestorage.guided;

import com.wynnmestorage.builds.BuildEquipController;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.mixin.AbstractContainerScreenAccessor;
import com.wynnmestorage.session.BankSessionManager;
import com.wynnmestorage.util.Loc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;

/**
 * Renders a Wynncraft-styled visual step-by-step instruction banner and pulsing slot beacon
 * directly over live Bank ContainerScreens and player InventoryScreens while a 100%-manual
 * guided sequence is active, and optionally glides the cursor onto each new target slot.
 */
public final class GuidedOverlayRenderer {
    private static final int COL_PANEL_BG = 0xEE3D2F24;
    private static final int COL_PANEL_BORDER = 0xFF201812;
    private static final int COL_GOLD = 0xFFF0B443;
    private static final int COL_TEXT = 0xFFF7EBD5;
    private static final int COL_SUBTEXT = 0xFFE8D4B4;

    private static final GuidedCursorMover CURSOR_MOVER = new GuidedCursorMover();

    private GuidedOverlayRenderer() {}

    public static void resetCursorState() {
        CURSOR_MOVER.reset();
    }

    public static void renderOnContainerScreen(ContainerScreen screen, GuiGraphicsExtractor g) {
        BankSessionManager mgr = BankSessionManager.get();
        GuidedActionController controller = mgr.guidedController();
        if (!controller.isActive() || !mgr.isSessionActive()) {
            CURSOR_MOVER.reset();
            return;
        }

        // Sync live ChestMenu edits immediately BEFORE evaluating so client-predicted clicks
        // advance the guide on the very next frame without ever pointing at an empty slot.
        mgr.syncLivePageIfIdle();

        GuidedActionController.Guidance guidance = controller.evaluate(
                screen.getMenu(), mgr.bankIndex(), mgr.currentPageInfo(), mgr.storageType());
        if (guidance == null) {
            CURSOR_MOVER.reset();
            return;
        }

        renderOverlayCommon(
                screen,
                g,
                guidance.headerText(),
                guidance.instructionText(),
                guidance.shortBadge(),
                guidance.highlightColor(),
                guidance.isWarning(),
                guidance.completed(),
                guidance.targetSlotIndex(),
                mgr.currentPage() + ":" + guidance.targetSlotIndex() + ":"
                        + (screen.getMenu().getCarried().isEmpty() ? 0 : 1));
    }

    public static void renderOnInventoryScreen(InventoryScreen screen, GuiGraphicsExtractor g) {
        BuildEquipController ctrl = BuildEquipController.get();
        if (!ctrl.isGuidedActive()) {
            return;
        }
        BuildEquipController.GuidedInventoryGuidance guidance = ctrl.evaluateGuidedStep(screen.getMenu());
        if (guidance == null) {
            CURSOR_MOVER.reset();
            return;
        }
        renderOverlayCommon(
                screen,
                g,
                guidance.headerText(),
                guidance.instructionText(),
                guidance.shortBadge(),
                guidance.highlightColor(),
                guidance.isWarning(),
                guidance.completed(),
                guidance.targetMenuSlot(),
                "inv:" + guidance.targetMenuSlot() + ":"
                        + (screen.getMenu().getCarried().isEmpty() ? 0 : 1));
    }

    private static void renderOverlayCommon(
            AbstractContainerScreen<?> screen,
            GuiGraphicsExtractor g,
            String headerText,
            String instructionText,
            String shortBadge,
            int highlightColor,
            boolean isWarning,
            boolean completed,
            int targetSlot,
            String cursorStepKey) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        g.nextStratum();

        // 1. Top Wynncraft-themed instruction banner
        int bannerW = Math.min(screen.width - 16, 368);
        int bannerH = 34;
        int bx = (screen.width - bannerW) / 2;
        int by = 6;

        g.fill(bx, by, bx + bannerW, by + bannerH, COL_PANEL_BG);
        g.outline(bx, by, bannerW, bannerH, highlightColor);
        g.outline(bx - 1, by - 1, bannerW + 2, bannerH + 2, COL_PANEL_BORDER);

        String headerFull = headerText + "  " + Loc.trOr("wynnmestorage.guide.esc_hint", "[Esc — cancel]");
        String headerClip = font.plainSubstrByWidth(headerFull, bannerW - 12);
        String instrClip = font.plainSubstrByWidth(instructionText, bannerW - 12);
        g.text(font, headerClip, bx + (bannerW - font.width(headerClip)) / 2, by + 5, COL_GOLD, true);
        int instrCol = isWarning ? 0xFFFF7A6B : (completed ? 0xFF7AE582 : COL_TEXT);
        g.text(font, instrClip, bx + (bannerW - font.width(instrClip)) / 2, by + 19, instrCol, true);

        // 2. Pulsing beacon + floating arrow + smooth cursor guide onto target slot
        if (targetSlot >= 0 && targetSlot < screen.getMenu().slots.size()) {
            AbstractContainerScreenAccessor acc = (AbstractContainerScreenAccessor) screen;
            Slot slot = screen.getMenu().getSlot(targetSlot);
            int sx = acc.wynnmestorage$getLeftPos() + slot.x;
            int sy = acc.wynnmestorage$getTopPos() + slot.y;

            if (ModConfig.get().guidedAutoMoveCursor && !completed) {
                CURSOR_MOVER.update(mc, cursorStepKey, sx + 8.0, sy + 8.0);
            }

            double timeSec = System.currentTimeMillis() / 1000.0;
            double pulse = 0.5 + 0.5 * Math.sin(timeSec * 7.0);
            int glowAlpha = (int) (0x38 + pulse * 0x44);
            int rgb = highlightColor & 0xFFFFFF;
            int glowColor = (glowAlpha << 24) | rgb;
            int borderColor = 0xFF000000 | rgb;

            g.fill(sx - 1, sy - 1, sx + 17, sy + 17, glowColor);
            g.outline(sx - 1, sy - 1, 18, 18, borderColor);
            g.outline(sx - 2, sy - 2, 20, 20, COL_PANEL_BORDER);

            int bobOffset = (int) Math.round(Math.sin(timeSec * 8.0) * 2.0);
            String badge = shortBadge != null && !shortBadge.isEmpty()
                    ? shortBadge + " ▼"
                    : "▼";
            int bw = font.width(badge) + 6;
            int bh = 12;
            int tagX = Math.clamp(sx + 8 - bw / 2, 2, screen.width - bw - 2);
            int tagY = sy - bh - 4 + bobOffset;
            if (tagY < by + bannerH + 2) {
                tagY = sy + 20 - bobOffset;
                badge = "▲ " + (shortBadge != null ? shortBadge : "");
                bw = font.width(badge) + 6;
                tagX = Math.clamp(sx + 8 - bw / 2, 2, screen.width - bw - 2);
            }

            g.fill(tagX, tagY, tagX + bw, tagY + bh, 0xEE241B14);
            g.outline(tagX, tagY, bw, bh, borderColor);
            g.text(font, badge, tagX + 3, tagY + 2, COL_SUBTEXT, true);
        } else {
            CURSOR_MOVER.reset();
        }
    }
}
