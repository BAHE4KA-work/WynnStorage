package com.wynnmestorage.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Wynncraft-textured Button that renders a crisp pixel icon or scaled Minecraft ItemStack icon
 * beside (or in place of) its label for cleaner visual scanning.
 */
public final class WynnIconButton extends Button {
    public enum IconKind {
        NONE,
        ITEM,
        GRID,
        LIST,
        SYNC,
        STOP,
        COMPACT,
        QUICK_STASH,
        VANILLA,
        GEAR,
        CLEAR,
        TAKE_X,
        TAKE_ALL,
        DEPOSIT_X,
        DEPOSIT_ALL,
        BUILDS
    }

    private IconKind iconKind;
    private ItemStack itemIcon = ItemStack.EMPTY;

    public WynnIconButton(
            int x,
            int y,
            int width,
            int height,
            Component message,
            IconKind iconKind,
            ItemStack itemIcon,
            OnPress onPress,
            Tooltip tooltip) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.iconKind = iconKind == null ? IconKind.NONE : iconKind;
        this.itemIcon = itemIcon == null ? ItemStack.EMPTY : itemIcon;
        if (tooltip != null) {
            setTooltip(tooltip);
        }
    }

    public void setIcon(IconKind kind) {
        this.iconKind = kind == null ? IconKind.NONE : kind;
    }

    public void setItemIcon(ItemStack stack) {
        this.iconKind = IconKind.ITEM;
        this.itemIcon = stack == null ? ItemStack.EMPTY : stack;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g) {
        this.extractDefaultSprite(g);

        Font font = Minecraft.getInstance().font;
        String label = this.getMessage().getString();
        boolean hasIcon = iconKind != IconKind.NONE && (iconKind != IconKind.ITEM || !itemIcon.isEmpty());
        boolean hasText = !label.isEmpty();

        int iconSize = iconKind == IconKind.ITEM ? 12 : 9;
        int gap = (hasIcon && hasText) ? 3 : 0;
        int maxTextW = Math.max(0, this.getWidth() - 6 - (hasIcon ? iconSize + gap : 0));
        String clipped = hasText ? font.plainSubstrByWidth(label, maxTextW) : "";
        int textW = clipped.isEmpty() ? 0 : font.width(clipped);

        int contentW = (hasIcon ? iconSize : 0) + (hasIcon && !clipped.isEmpty() ? gap : 0) + textW;
        int startX = this.getX() + (this.getWidth() - contentW) / 2;
        int centerY = this.getY() + this.getHeight() / 2;

        if (hasIcon) {
            int ix = startX;
            int iy = centerY - iconSize / 2;
            drawIcon(g, ix, iy, iconSize, this.active);
            startX += iconSize + gap;
        }

        if (!clipped.isEmpty()) {
            int textColor = this.active ? 0xFFF7EBD5 : 0xFFA09282;
            g.text(font, clipped, startX, centerY - font.lineHeight / 2 + 1, textColor, true);
        }
    }

    private void drawIcon(GuiGraphicsExtractor g, int x, int y, int size, boolean enabled) {
        if (iconKind == IconKind.ITEM && !itemIcon.isEmpty()) {
            float scale = size / 16.0f;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(scale, scale);
            g.item(itemIcon, 0, 0);
            g.pose().popMatrix();
            return;
        }

        int col = enabled ? 0xFFF7EBD5 : 0xFF8F8375;
        int gold = enabled ? 0xFFF2B84B : 0xFF8E7B57;
        int green = enabled ? 0xFF5CE070 : 0xFF5D7A62;
        int red = enabled ? 0xFFFF6B5B : 0xFF8E5B56;

        switch (iconKind) {
            case GRID -> {
                // 2x2 crisp tiles
                g.fill(x, y, x + 4, y + 4, gold);
                g.fill(x + 5, y, x + 9, y + 4, col);
                g.fill(x, y + 5, x + 4, y + 9, col);
                g.fill(x + 5, y + 5, x + 9, y + 9, gold);
            }
            case LIST -> {
                // 3 horizontal list rows with bullet dots
                for (int i = 0; i < 3; i++) {
                    int ry = y + 1 + i * 3;
                    g.fill(x, ry, x + 2, ry + 2, gold);
                    g.fill(x + 3, ry, x + 9, ry + 2, col);
                }
            }
            case SYNC -> {
                // Circular refresh arrows
                g.horizontalLine(x + 2, x + 7, y + 1, green);
                g.verticalLine(x + 7, y + 1, y + 3, green);
                g.horizontalLine(x + 6, x + 8, y + 2, green);
                g.horizontalLine(x + 1, x + 6, y + 7, green);
                g.verticalLine(x + 1, y + 5, y + 7, green);
                g.horizontalLine(x, x + 2, y + 6, green);
                g.verticalLine(x + 1, y + 2, y + 4, green);
                g.verticalLine(x + 7, y + 4, y + 6, green);
            }
            case STOP -> {
                // Red stop square
                g.fill(x + 1, y + 1, x + 8, y + 8, red);
                g.outline(x + 1, y + 1, 7, 7, 0xFF3A1210);
            }
            case COMPACT -> {
                // Two arrows pointing inward toward a center stack
                g.horizontalLine(x, x + 2, y + 4, gold);
                g.verticalLine(x + 2, y + 3, y + 5, gold);
                g.horizontalLine(x + 6, x + 8, y + 4, gold);
                g.verticalLine(x + 6, y + 3, y + 5, gold);
                g.fill(x + 4, y + 2, x + 5, y + 7, green);
                g.horizontalLine(x + 3, x + 5, y + 1, green);
                g.horizontalLine(x + 3, x + 5, y + 7, green);
            }
            case QUICK_STASH -> {
                // Wynncraft-style green arrow pointing into brown box
                g.verticalLine(x + 4, y, y + 4, green);
                g.horizontalLine(x + 2, x + 6, y + 3, green);
                g.horizontalLine(x + 3, x + 5, y + 4, green);
                g.fill(x + 1, y + 5, x + 8, y + 9, gold);
                g.fill(x + 2, y + 6, x + 7, y + 8, 0xFF5A4028);
            }
            case VANILLA -> {
                // Mini chest box
                g.fill(x + 1, y + 1, x + 8, y + 8, gold);
                g.outline(x + 1, y + 1, 7, 7, 0xFF2B1D12);
                g.horizontalLine(x + 1, x + 7, y + 4, 0xFF2B1D12);
                g.fill(x + 4, y + 3, x + 5, y + 6, col);
            }
            case GEAR -> {
                // Crisp 9x9 pixel gear
                g.fill(x + 2, y + 2, x + 7, y + 7, col);
                g.fill(x + 3, y + 3, x + 6, y + 6, 0xFF47382D);
                g.fill(x + 4, y, x + 5, y + 2, col);
                g.fill(x + 4, y + 7, x + 5, y + 9, col);
                g.fill(x, y + 4, x + 2, y + 5, col);
                g.fill(x + 7, y + 4, x + 9, y + 5, col);
                g.fill(x + 1, y + 1, x + 2, y + 2, col);
                g.fill(x + 7, y + 1, x + 8, y + 2, col);
                g.fill(x + 1, y + 7, x + 2, y + 8, col);
                g.fill(x + 7, y + 7, x + 8, y + 8, col);
            }
            case CLEAR -> {
                // Crisp X
                for (int i = 1; i < 8; i++) {
                    g.fill(x + i, y + i, x + i + 1, y + i + 1, red);
                    g.fill(x + (8 - i), y + i, x + (9 - i), y + i + 1, red);
                }
            }
            case TAKE_X -> {
                // Single green down-out arrow (from bank to player)
                g.verticalLine(x + 4, y + 1, y + 7, green);
                g.horizontalLine(x + 2, x + 6, y + 5, green);
                g.horizontalLine(x + 3, x + 5, y + 6, green);
            }
            case TAKE_ALL -> {
                // Double green chevron down (take all)
                g.horizontalLine(x + 2, x + 6, y + 1, green);
                g.horizontalLine(x + 3, x + 5, y + 2, green);
                g.fill(x + 4, y + 3, x + 5, y + 4, green);
                g.horizontalLine(x + 2, x + 6, y + 5, green);
                g.horizontalLine(x + 3, x + 5, y + 6, green);
                g.fill(x + 4, y + 7, x + 5, y + 8, green);
            }
            case DEPOSIT_X -> {
                // Single gold up-in arrow (from player to bank)
                g.verticalLine(x + 4, y + 1, y + 7, gold);
                g.horizontalLine(x + 2, x + 6, y + 3, gold);
                g.horizontalLine(x + 3, x + 5, y + 2, gold);
            }
            case DEPOSIT_ALL -> {
                // Double gold chevron up (deposit all)
                g.fill(x + 4, y + 1, x + 5, y + 2, gold);
                g.horizontalLine(x + 3, x + 5, y + 2, gold);
                g.horizontalLine(x + 2, x + 6, y + 3, gold);
                g.fill(x + 4, y + 5, x + 5, y + 6, gold);
                g.horizontalLine(x + 3, x + 5, y + 6, gold);
                g.horizontalLine(x + 2, x + 6, y + 7, gold);
            }
            case BUILDS -> {
                // Crisp heraldic shield / armor chestplate emblem
                g.horizontalLine(x + 1, x + 7, y + 1, gold);
                g.fill(x + 1, y + 2, x + 8, y + 5, gold);
                g.fill(x + 2, y + 5, x + 7, y + 7, gold);
                g.fill(x + 3, y + 7, x + 6, y + 8, gold);
                g.fill(x + 4, y + 8, x + 5, y + 9, gold);
                g.verticalLine(x + 4, y + 2, y + 6, 0xFF3A2414);
                g.horizontalLine(x + 2, x + 6, y + 3, 0xFF3A2414);
            }
            default -> {}
        }
    }
}
