package com.wynnmestorage.bank;

import java.util.Optional;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

public final class ComponentStyleUtil {
    private static final Pattern LEGACY_CODE_PATTERN = Pattern.compile("§(?:[0-9a-fk-orA-FK-OR]|#[0-9a-fA-F]{6,8})");

    private ComponentStyleUtil() {}

    public static String stripFormatting(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        return LEGACY_CODE_PATTERN.matcher(input).replaceAll("");
    }

    /**
     * Strips § formatting codes AND Wynncraft Unicode Private-Use-Area / custom icon glyphs
     * (BMP PUA U+E000..U+F8FF and Supplementary PUA planes 15-16 U+F0000..U+10FFFF)
     * so item names display, sort, and search cleanly.
     */
    public static String cleanDisplayText(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String stripped = stripFormatting(input);
        StringBuilder sb = new StringBuilder(stripped.length());
        for (int i = 0; i < stripped.length(); ) {
            int cp = stripped.codePointAt(i);
            i += Character.charCount(cp);
            boolean isBmpPua = cp >= 0xE000 && cp <= 0xF8FF;
            // Wynncraft resource pack uses Plane 12-16 (U+C0000..U+10FFFF, e.g. \uDAFC\uDC00, \uDAFF\uDFFF, \uDB00\uDC02)
            boolean isWynnCustomPlane = cp >= 0xC0000 && cp <= 0x10FFFF;
            if (!isBmpPua && !isWynnCustomPlane) {
                sb.appendCodePoint(cp);
            }
        }
        return sb.toString().replaceAll("\\s{2,}", " ").trim();
    }

    /**
     * Converts a Minecraft Component tree into a §-formatted string preserving both
     * legacy 16-color codes (§0..§f) and modern RGB hex colors (§#rrggbb).
     */
    public static String toLegacyString(Component component) {
        if (component == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        component.visitUnbounded(
                (style, text) -> {
                    if (text == null || text.isEmpty()) {
                        return Optional.empty();
                    }
                    appendStyleCodes(sb, style);
                    sb.append(text);
                    return Optional.empty();
                },
                Style.EMPTY);
        return sb.toString();
    }

    /**
     * Returns the first explicit RGB color found on a segment containing actual readable text
     * (ignoring Wynncraft PUA padding / unidentified icon glyphs like white \uE008\uDB00\uDC02).
     */
    public static int firstReadableRgbColor(Component component) {
        if (component == null) {
            return -1;
        }
        int[] found = {-1};
        component.visitUnbounded(
                (style, text) -> {
                    if (found[0] == -1 && text != null && hasReadableText(text)) {
                        TextColor color = style.getColor();
                        if (color != null) {
                            found[0] = color.getValue() & 0xFFFFFF;
                            return Optional.of(Boolean.TRUE);
                        }
                    }
                    return Optional.empty();
                },
                Style.EMPTY);
        return found[0];
    }

    /**
     * Extracts Wynncraft 2.1+ tooltip emblem sprite glyph (font path "tooltip/emblem/sprite"),
     * normalizing 0xF000..0xF0FF -> 0xE000..0xE0FF as Wynncraft/Wynntils does.
     * Returns 0 if no emblem glyph is present on this component.
     */
    public static char extractTooltipEmblemChar(Component component) {
        if (component == null) {
            return 0;
        }
        char[] found = {0};
        component.visitUnbounded(
                (style, text) -> {
                    if (found[0] == 0 && text != null && !text.isEmpty()) {
                        FontDescription font = style.getFont();
                        if (font instanceof FontDescription.Resource res
                                && "tooltip/emblem/sprite".equals(res.id().getPath())) {
                            char c = text.charAt(0);
                            if (c >= 0xF000 && c <= 0xF0FF) {
                                c = (char) (c - 0x1000);
                            }
                            found[0] = c;
                            return Optional.of(Boolean.TRUE);
                        }
                    }
                    return Optional.empty();
                },
                Style.EMPTY);
        return found[0];
    }

    /**
     * Scans a component for Wynncraft 2.1+ profession tier star colors (#E6E647=T1, #E647E6=T2, #47E6E6=T3)
     * attached to the \uE000 star glyph. Returns -1 if not a profession tier line, 0..3 otherwise.
     */
    public static int extractProfessionTierFromLine(Component component) {
        if (component == null) {
            return -1;
        }
        String raw = component.getString();
        if (!raw.contains("\uDB00\uDC26") || raw.indexOf('\uE000') < 0) {
            return -1;
        }
        int[] tier = {-1};
        component.visitUnbounded(
                (style, text) -> {
                    if (text != null && text.indexOf('\uE000') >= 0) {
                        TextColor color = style.getColor();
                        if (color != null) {
                            int rgb = color.getValue() & 0xFFFFFF;
                            int detected = switch (rgb) {
                                case 0xE6E647 -> 1;
                                case 0xE647E6 -> 2;
                                case 0x47E6E6 -> 3;
                                case 0x000000 -> 0;
                                default -> -1;
                            };
                            if (detected > tier[0]) {
                                tier[0] = detected;
                            }
                        }
                    }
                    return Optional.empty();
                },
                Style.EMPTY);
        return tier[0];
    }

    private static boolean hasReadableText(String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) {
                return true;
            }
        }
        return false;
    }

    private static void appendStyleCodes(StringBuilder sb, Style style) {
        if (style == null || style.isEmpty()) {
            return;
        }
        TextColor color = style.getColor();
        if (color != null) {
            int rgb = color.getValue() & 0xFFFFFF;
            char code = rgbToLegacyColorCode(rgb);
            if (code != 0) {
                sb.append('§').append(code);
            } else {
                sb.append(String.format("§#%06x", rgb));
            }
        }
        if (style.isBold()) {
            sb.append("§l");
        }
        if (style.isItalic()) {
            sb.append("§o");
        }
        if (style.isUnderlined()) {
            sb.append("§n");
        }
        if (style.isStrikethrough()) {
            sb.append("§m");
        }
        if (style.isObfuscated()) {
            sb.append("§k");
        }
    }

    public static char rgbToLegacyColorCode(int rgb) {
        return switch (rgb & 0xFFFFFF) {
            case 0x000000 -> '0';
            case 0x0000AA -> '1';
            case 0x00AA00 -> '2';
            case 0x00AAAA -> '3';
            case 0xAA0000 -> '4';
            case 0xAA00AA -> '5';
            case 0xFFAA00 -> '6';
            case 0xAAAAAA -> '7';
            case 0x555555 -> '8';
            case 0x5555FF -> '9';
            case 0x55FF55 -> 'a';
            case 0x55FFFF -> 'b';
            case 0xFF5555 -> 'c';
            case 0xFF55FF -> 'd';
            case 0xFFFF55 -> 'e';
            case 0xFFFFFF -> 'f';
            default -> 0;
        };
    }
}
