package com.wynnmestorage.util;

import java.util.Locale;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Lightweight client localization helper wrapping Minecraft's I18n / translatable components,
 * with a safe English fallback when invoked from headless JUnit tests.
 */
public final class Loc {
    private Loc() {}

    public static String tr(String key, Object... args) {
        try {
            String resolved = I18n.get(key, args);
            if (resolved != null && !resolved.equals(key)) {
                return resolved;
            }
        } catch (Throwable ignored) {
            // Headless unit test without Minecraft Language initialized
        }
        return key;
    }

    public static String trOr(String key, String fallback, Object... args) {
        try {
            String resolved = I18n.get(key, args);
            if (resolved != null && !resolved.equals(key)) {
                return resolved;
            }
        } catch (Throwable ignored) {
            // Headless unit test without Minecraft Language initialized
        }
        if (args.length == 0) {
            return fallback;
        }
        try {
            return String.format(Locale.ROOT, fallback, args);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    public static MutableComponent comp(String key, Object... args) {
        return Component.translatable(key, args);
    }
}
