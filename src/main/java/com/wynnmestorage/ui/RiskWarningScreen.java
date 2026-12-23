package com.wynnmestorage.ui;

import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Standalone Wynncraft-styled 3-second server-rule warning confirmation screen,
 * shown when closing Mod Menu / Cloth Config after enabling restricted settings.
 */
public final class RiskWarningScreen extends Screen {
    public static final String WARNING_TEXT_FALLBACK =
            "Warning! You are using settings that are prohibited by server rules. "
                    + "The mod author takes no responsibility for your actions. Proceed at your own risk";
    public static final long LOCK_DURATION_MS = 3000L;

    private static final int COL_BACKDROP = 0xC80D0706;
    private static final int COL_BG = 0xFF3E221E;
    private static final int COL_HI = 0xFF7D443B;
    private static final int COL_SH = 0xFF261210;
    private static final int COL_BORDER = 0xFF201812;
    private static final int COL_ERROR = 0xFFFF6B5B;
    private static final int COL_GOLD = 0xFFF0B443;
    private static final int COL_TEXT = 0xFFF7EBD5;
    private static final int COL_CHIP_BG = 0xFF564436;

    private final Screen parent;
    private final Runnable onConfirm;
    private final Runnable onCancel;
    private final long openedAtMs;

    private int boxX, boxY, boxW, boxH;
    private int[] cancelRect;
    private int[] confirmRect;
    private List<String> wrappedLines = List.of();

    public RiskWarningScreen(Screen parent, Runnable onConfirm, Runnable onCancel) {
        super(Loc.comp("wynnmestorage.warning.screen_title"));
        this.parent = parent;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
        this.openedAtMs = System.currentTimeMillis();
    }

    @Override
    protected void init() {
        super.init();
        boxW = Math.min(this.width - 24, 316);
        String warningBody = Loc.trOr("wynnmestorage.warning.body", WARNING_TEXT_FALLBACK);
        wrappedLines = wrapWords(warningBody, boxW - 24);
        boxH = Math.max(122, 30 + wrappedLines.size() * 11 + 38);
        boxX = (this.width - boxW) / 2;
        boxY = (this.height - boxH) / 2;

        int btnW = (boxW - 30) / 2;
        int btnY = boxY + boxH - 28;
        cancelRect = new int[] {boxX + 10, btnY, btnW, 19};
        confirmRect = new int[] {boxX + boxW - 10 - btnW, btnY, btnW, 19};
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        g.fill(0, 0, this.width, this.height, COL_BACKDROP);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mx = g.mouseX();
        int my = g.mouseY();

        g.fill(boxX, boxY, boxX + boxW, boxY + boxH, COL_BG);
        g.outline(boxX, boxY, boxW, boxH, COL_ERROR);
        g.outline(boxX - 1, boxY - 1, boxW + 2, boxH + 2, COL_BORDER);
        g.horizontalLine(boxX + 1, boxX + boxW - 2, boxY + 1, COL_HI);
        g.verticalLine(boxX + 1, boxY + 1, boxY + boxH - 2, COL_HI);
        g.horizontalLine(boxX + 1, boxX + boxW - 2, boxY + boxH - 2, COL_SH);
        g.verticalLine(boxX + boxW - 2, boxY + 1, boxY + boxH - 2, COL_SH);

        String title = Loc.trOr("wynnmestorage.warning.header", "⚠ WARNING");
        g.text(font, title, boxX + (boxW - font.width(title)) / 2, boxY + 10, COL_ERROR, true);
        g.horizontalLine(boxX + 10, boxX + boxW - 11, boxY + 22, 0xFF7D3A33);

        int ty = boxY + 29;
        for (String line : wrappedLines) {
            g.text(font, line, boxX + 12, ty, COL_TEXT, true);
            ty += 11;
        }

        // Cancel button (immediately clickable)
        boolean hoverCancel = inside(mx, my, cancelRect);
        g.fill(
                cancelRect[0],
                cancelRect[1],
                cancelRect[0] + cancelRect[2],
                cancelRect[1] + cancelRect[3],
                hoverCancel ? 0xFF6A5544 : COL_CHIP_BG);
        g.outline(cancelRect[0], cancelRect[1], cancelRect[2], cancelRect[3], COL_GOLD);
        String cancelTxt = Loc.trOr("wynnmestorage.warning.cancel", "Cancel");
        g.text(
                font,
                cancelTxt,
                cancelRect[0] + (cancelRect[2] - font.width(cancelTxt)) / 2,
                cancelRect[1] + 5,
                COL_TEXT,
                true);

        // Confirm button (locked for 3 seconds)
        long elapsed = System.currentTimeMillis() - openedAtMs;
        long remainingMs = Math.max(0L, LOCK_DURATION_MS - elapsed);
        boolean unlocked = remainingMs == 0L;

        boolean hoverConf = unlocked && inside(mx, my, confirmRect);
        int confBg = !unlocked ? 0xFF2E2220 : (hoverConf ? 0xFF9C382F : 0xFF7A2B24);
        int confBorder = unlocked ? COL_ERROR : 0xFF5A4340;
        g.fill(
                confirmRect[0],
                confirmRect[1],
                confirmRect[0] + confirmRect[2],
                confirmRect[1] + confirmRect[3],
                confBg);
        g.outline(confirmRect[0], confirmRect[1], confirmRect[2], confirmRect[3], confBorder);

        if (!unlocked) {
            float prog = Math.clamp((float) elapsed / LOCK_DURATION_MS, 0.0f, 1.0f);
            int barW = (int) ((confirmRect[2] - 2) * prog);
            if (barW > 0) {
                g.fill(
                        confirmRect[0] + 1,
                        confirmRect[1] + confirmRect[3] - 3,
                        confirmRect[0] + 1 + barW,
                        confirmRect[1] + confirmRect[3] - 1,
                        COL_GOLD);
            }
        }

        String confTxt = unlocked
                ? Loc.trOr("wynnmestorage.warning.confirm", "Confirm")
                : Loc.trOr("wynnmestorage.warning.confirm_wait", "Confirm (%ss)", (remainingMs + 999L) / 1000L);
        g.text(
                font,
                confTxt,
                confirmRect[0] + (confirmRect[2] - font.width(confTxt)) / 2,
                confirmRect[1] + 5,
                unlocked ? 0xFFFFFFFF : 0xFF9A8480,
                true);

        super.extractRenderState(g);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        if (event.isLeftMouse()) {
            double mx = event.x();
            double my = event.y();
            if (inside(mx, my, cancelRect)) {
                doCancel();
                return true;
            }
            if (inside(mx, my, confirmRect) && System.currentTimeMillis() - openedAtMs >= LOCK_DURATION_MS) {
                doConfirm();
                return true;
            }
        }
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            doCancel();
            return true;
        }
        return super.keyPressed(event);
    }

    private void doCancel() {
        if (onCancel != null) {
            onCancel.run();
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(parent);
        }
    }

    private void doConfirm() {
        if (onConfirm != null) {
            onConfirm.run();
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(parent);
        }
    }

    private static boolean inside(double x, double y, int[] rect) {
        return rect != null && x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[3];
    }

    private List<String> wrapWords(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split("\\s+")) {
            String cand = cur.isEmpty() ? word : cur + " " + word;
            if (font.width(cand) <= maxWidth) {
                cur.setLength(0);
                cur.append(cand);
            } else {
                if (!cur.isEmpty()) {
                    lines.add(cur.toString());
                }
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (!cur.isEmpty()) {
            lines.add(cur.toString());
        }
        return lines;
    }
}
