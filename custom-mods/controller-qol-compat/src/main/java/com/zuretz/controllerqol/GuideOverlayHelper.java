package com.zuretz.controllerqol;

import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.ButtonGuidePredicate;
import dev.isxander.controlify.api.gui.font.ActionGlyphs;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.impl.controller.ControllerImpl;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

final class GuideOverlayHelper {
    private static final int PILL_BG = 0x80000000;
    private static final int BADGE_BG = 0xB0000000;
    private static final int TEXT_WHITE = 0xFFFFFFFF;

    enum BadgeSide {
        LEFT,
        RIGHT,
        ABOVE,
        BELOW,
        TOP_RIGHT_CORNER
    }

    record GuideEntry(Component glyph, Component label) {
        static GuideEntry of(ActionAccessor action, String label) {
            return new GuideEntry(ActionGlyphs.action(action), Component.literal(label));
        }

        static GuideEntry ofTwo(ActionAccessor first, ActionAccessor second, String label) {
            MutableComponent glyph = Component.empty()
                    .append(ActionGlyphs.action(first))
                    .append(Component.literal("/"))
                    .append(ActionGlyphs.action(second));
            return new GuideEntry(glyph, Component.literal(label));
        }
    }

    private GuideOverlayHelper() {
    }

    static boolean shouldRenderGuides(ScreenContext<?> context, Controller controller) {
        if (!context.inputMode().isController()) {
            return false;
        }
        if (controller instanceof ControllerImpl impl) {
            return impl.settings().generic.guide.showScreenGuides;
        }
        return true;
    }

    /**
     * Attaches a Controlify native inline glyph directly to a text button via ButtonGuideApi.
     */
    static void attachTextButtonGuide(
            ScreenContext<?> context,
            AbstractButton button,
            ActionAccessor action,
            ButtonGuidePredicate<AbstractButton> predicate) {
        if (button != null && action != null) {
            context.buttonGuide().addGuideToButton(button, action, predicate);
        }
    }

    /**
     * Draws a compact Controlify glyph badge anchored to an icon-only button or widget.
     */
    static void drawWidgetBadge(
            GuiGraphicsExtractor graphics,
            AbstractWidget widget,
            ActionAccessor action,
            BadgeSide side) {
        if (widget == null || !widget.isVisible() || !widget.isActive()) {
            return;
        }
        drawRectBadge(graphics, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight(), action, side);
    }

    /**
     * Draws a compact Controlify glyph badge anchored to an arbitrary screen rectangle (e.g. a crafting slot or REI button).
     */
    static void drawRectBadge(
            GuiGraphicsExtractor graphics,
            int rectX,
            int rectY,
            int rectW,
            int rectH,
            ActionAccessor action,
            BadgeSide side) {
        Font font = Minecraft.getInstance().font;
        Component glyph = ActionGlyphs.action(action);
        int glyphW = font.width(glyph);
        int glyphH = font.lineHeight;
        int padX = 2;
        int padY = 1;
        int boxW = glyphW + padX * 2;
        int boxH = glyphH + padY * 2;

        int x;
        int y;
        switch (side) {
            case LEFT -> {
                x = rectX - boxW - 2;
                y = rectY + (rectH - boxH) / 2;
            }
            case RIGHT -> {
                x = rectX + rectW + 2;
                y = rectY + (rectH - boxH) / 2;
            }
            case ABOVE -> {
                x = rectX + (rectW - boxW) / 2;
                y = rectY - boxH - 2;
            }
            case BELOW -> {
                x = rectX + (rectW - boxW) / 2;
                y = rectY + rectH + 2;
            }
            case TOP_RIGHT_CORNER -> {
                x = rectX + rectW - boxW / 2;
                y = rectY - boxH / 2;
            }
            default -> {
                x = rectX + rectW + 2;
                y = rectY + (rectH - boxH) / 2;
            }
        }

        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();
        x = Math.max(2, Math.min(x, screenW - boxW - 2));
        y = Math.max(2, Math.min(y, screenH - boxH - 2));

        graphics.fill(x, y, x + boxW, y + boxH, BADGE_BG);
        graphics.text(font, glyph, x + padX, y + padY, TEXT_WHITE, false);
    }

    /**
     * Draws a combined [A1/A2] badge centered directly above a widget (e.g. [LT/RT] above a dropdown).
     */
    static void drawDualAboveBadge(
            GuiGraphicsExtractor graphics,
            AbstractWidget widget,
            ActionAccessor first,
            ActionAccessor second) {
        if (widget == null || !widget.isVisible() || !widget.isActive()) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        Component glyph = Component.empty()
                .append(ActionGlyphs.action(first))
                .append(Component.literal("/"))
                .append(ActionGlyphs.action(second));
        int glyphW = font.width(glyph);
        int glyphH = font.lineHeight;
        int padX = 2;
        int padY = 1;
        int boxW = glyphW + padX * 2;
        int boxH = glyphH + padY * 2;
        int x = widget.getX() + (widget.getWidth() - boxW) / 2;
        int y = widget.getY() - boxH - 2;
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();
        x = Math.max(2, Math.min(x, screenW - boxW - 2));
        y = Math.max(2, Math.min(y, screenH - boxH - 2));
        graphics.fill(x, y, x + boxW, y + boxH, BADGE_BG);
        graphics.text(font, glyph, x + padX, y + padY, TEXT_WHITE, false);
    }

    /**
     * Draws Controlify-style bottom-left and bottom-right corner prompts for shortcuts
     * that do not have a dedicated on-screen button.
     */
    static void drawCornerGuides(
            GuiGraphicsExtractor graphics,
            List<GuideEntry> leftEntries,
            List<GuideEntry> rightEntries,
            int leftMargin,
            int rightMargin,
            int bottomMargin) {
        Font font = Minecraft.getInstance().font;
        int lineStep = font.lineHeight + 4;
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();

        if (leftEntries != null && !leftEntries.isEmpty()) {
            int y = screenH - bottomMargin - font.lineHeight - 2;
            for (int i = leftEntries.size() - 1; i >= 0; i--) {
                GuideEntry entry = leftEntries.get(i);
                Component line = Component.empty()
                        .append(entry.glyph())
                        .append(Component.literal(" "))
                        .append(entry.label());
                int textW = font.width(line);
                int x = leftMargin;
                graphics.fill(x - 2, y - 1, x + textW + 2, y + font.lineHeight + 1, PILL_BG);
                graphics.text(font, line, x, y, TEXT_WHITE, true);
                y -= lineStep;
            }
        }

        if (rightEntries != null && !rightEntries.isEmpty()) {
            int y = screenH - bottomMargin - font.lineHeight - 2;
            for (int i = rightEntries.size() - 1; i >= 0; i--) {
                GuideEntry entry = rightEntries.get(i);
                Component line = Component.empty()
                        .append(entry.label())
                        .append(Component.literal(" "))
                        .append(entry.glyph());
                int textW = font.width(line);
                int x = screenW - rightMargin - textW;
                graphics.fill(x - 2, y - 1, x + textW + 2, y + font.lineHeight + 1, PILL_BG);
                graphics.text(font, line, x, y, TEXT_WHITE, true);
                y -= lineStep;
            }
        }
    }
}
