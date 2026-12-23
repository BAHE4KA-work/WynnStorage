package com.wynnmestorage.guided;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLMouse;

/**
 * Smoothly moves the Minecraft window cursor onto the center of the current guided target slot
 * whenever the guided step transitions to a new slot/page.
 * Once the short glide (~90 ms) arrives at the target slot, movement stops immediately so the
 * user stays in full control and only presses the prompted click/key.
 */
public final class GuidedCursorMover {
    private static final long GLIDE_DURATION_MS = 90L;

    private String lastStepKey = "";
    private boolean gliding = false;
    private long glideStartMs = 0L;
    private double startGuiX, startGuiY;
    private double targetGuiX, targetGuiY;

    public void reset() {
        lastStepKey = "";
        gliding = false;
    }

    /**
     * Triggers a smooth cursor glide when {@code stepKey} changes (e.g. new target slot or page)
     * and advances any in-progress glide frame by frame.
     */
    public void update(Minecraft mc, String stepKey, double desiredGuiX, double desiredGuiY) {
        if (mc == null || !mc.isWindowActive() || mc.mouseHandler.isMouseGrabbed()) {
            gliding = false;
            return;
        }
        Window window = mc.getWindow();
        if (window == null || window.getGuiScaledWidth() <= 0 || window.getGuiScaledHeight() <= 0) {
            return;
        }

        // Start a new glide only when the guided target actually changes
        if (!stepKey.equals(lastStepKey)) {
            lastStepKey = stepKey;
            startGuiX = mc.mouseHandler.getScaledXPos(window);
            startGuiY = mc.mouseHandler.getScaledYPos(window);
            targetGuiX = desiredGuiX;
            targetGuiY = desiredGuiY;

            double dist = Math.hypot(targetGuiX - startGuiX, targetGuiY - startGuiY);
            if (dist <= 1.5) {
                gliding = false;
                return;
            }
            glideStartMs = System.currentTimeMillis();
            gliding = true;
        }

        if (!gliding) {
            return;
        }

        targetGuiX = desiredGuiX;
        targetGuiY = desiredGuiY;

        long elapsed = System.currentTimeMillis() - glideStartMs;
        double t = Math.clamp((double) elapsed / GLIDE_DURATION_MS, 0.0, 1.0);
        // Smooth cubic ease-out
        double ease = 1.0 - Math.pow(1.0 - t, 3.0);

        double nextGuiX = startGuiX + (targetGuiX - startGuiX) * ease;
        double nextGuiY = startGuiY + (targetGuiY - startGuiY) * ease;

        double rawX = nextGuiX * window.getScreenWidth() / (double) window.getGuiScaledWidth();
        double rawY = nextGuiY * window.getScreenHeight() / (double) window.getGuiScaledHeight();
        SDLMouse.SDL_WarpMouseInWindow(window.handle(), (float) rawX, (float) rawY);

        if (t >= 1.0) {
            gliding = false;
        }
    }
}
